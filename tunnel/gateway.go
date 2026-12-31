//go:build !android || arm64

// A small IPv4 gateway for authorized WireGuard peers. No kernel forwarding.
// The Android build binds every outbound socket to the approved Wi-Fi Network.
package main

import (
 "context"
 "errors"
 "io"
 "net"
 "net/netip"
 "os"
 "strconv"
 "sync"
 "time"

 "golang.zx2c4.com/wireguard/tun"
 "gvisor.dev/gvisor/pkg/buffer"
 "gvisor.dev/gvisor/pkg/tcpip"
 "gvisor.dev/gvisor/pkg/tcpip/adapters/gonet"
 "gvisor.dev/gvisor/pkg/tcpip/header"
 "gvisor.dev/gvisor/pkg/tcpip/link/channel"
 "gvisor.dev/gvisor/pkg/tcpip/network/ipv4"
 "gvisor.dev/gvisor/pkg/tcpip/stack"
 "gvisor.dev/gvisor/pkg/tcpip/transport/tcp"
 "gvisor.dev/gvisor/pkg/tcpip/transport/udp"
 "gvisor.dev/gvisor/pkg/waiter"
)


type gateway struct {
 ctx context.Context
 cancel context.CancelFunc
 ep *channel.Endpoint
 stack *stack.Stack
 events chan tun.Event
 slots chan struct{}
 once sync.Once
 dial dialer
}

func newGateway(dial dialer) (*gateway,error) {
 ctx,cancel:=context.WithCancel(context.Background())
 g:=&gateway{ctx:ctx,cancel:cancel,ep:channel.New(256,mtu,""),events:make(chan tun.Event,1),slots:make(chan struct{},256),dial:dial}
 s:=stack.New(stack.Options{NetworkProtocols:[]stack.NetworkProtocolFactory{ipv4.NewProtocol},
 TransportProtocols:[]stack.TransportProtocolFactory{tcp.NewProtocol,udp.NewProtocol}})
 g.stack=s
 for _,step:=range []func()tcpip.Error{
 func()tcpip.Error{return s.CreateNIC(1,g.ep)},
 func()tcpip.Error{return s.SetPromiscuousMode(1,true)},
 func()tcpip.Error{return s.SetSpoofing(1,true)},
 } { if err:=step(); err!=nil{g.Close();return nil,errors.New(err.String())} }
 s.SetRouteTable([]tcpip.Route{{Destination:header.IPv4EmptySubnet,NIC:1}})
 t:=tcp.NewForwarder(s,0,128,g.acceptTCP)
 s.SetTransportProtocolHandler(tcp.ProtocolNumber,t.HandlePacket)
 u:=udp.NewForwarder(s,func(r *udp.ForwarderRequest){g.acceptUDP(r)})
 s.SetTransportProtocolHandler(udp.ProtocolNumber,u.HandlePacket)
 g.events<-tun.EventUp
 return g,nil
}

func public(addr netip.Addr,port uint16)bool{
 if !addr.Is4() || !addr.IsGlobalUnicast() || addr.IsPrivate() || port==0 || port==25 {return false}
 b:=addr.As4()
 return b[0]!=0 && b[0]<224 && !(b[0]==100 && b[1]&192==64) &&
 !(b[0]==198 && (b[1]==18||b[1]==19)) && !(b[0]==192 && b[1]==0 && b[2]==0)
}
func (g *gateway) reserve(id stack.TransportEndpointID)(string,bool){
 ip,ok:=netip.AddrFromSlice(id.LocalAddress.AsSlice())
 if !ok||!public(ip,id.LocalPort){return "",false}
 select{case g.slots<-struct{}{}:return net.JoinHostPort(ip.String(),strconv.Itoa(int(id.LocalPort))),true
 default:return "",false}
}

func (g *gateway) acceptTCP(r *tcp.ForwarderRequest){
 addr,ok:=g.reserve(r.ID())
 if !ok{r.Complete(true);return}
 defer func(){<-g.slots}()
 out,err:=g.dial(g.ctx,"tcp4",addr)
 if err!=nil{r.Complete(true);return}
 defer out.Close()
 var q waiter.Queue
 ep,e:=r.CreateEndpoint(&q)
 r.Complete(e!=nil)
 if e!=nil{return}
 in:=gonet.NewTCPConn(&q,ep)
 defer in.Close()
 g.bridge(in,out,false)
}
func (g *gateway) acceptUDP(r *udp.ForwarderRequest)bool{
 addr,ok:=g.reserve(r.ID())
 if !ok{return false}
 var q waiter.Queue
 ep,e:=r.CreateEndpoint(&q)
 if e!=nil{<-g.slots;return false}
 in:=gonet.NewUDPConn(&q,ep)
 go func(){
 defer func(){<-g.slots}()
 defer in.Close()
 out,err:=g.dial(g.ctx,"udp4",addr)
 if err!=nil{return}
 defer out.Close()
 g.bridge(in,out,true)
 }()
 return true
}
func (g *gateway) bridge(a,b net.Conn,datagram bool){
 stop:=context.AfterFunc(g.ctx,func(){a.Close();b.Close()})
 defer stop()
 idle,size:=5*time.Minute,16384
 if datagram{idle,size=60*time.Second,65535}
 done:=make(chan struct{},2)
 pump:=func(dst,src net.Conn){
 defer func(){done<-struct{}{}}()
 buf:=make([]byte,size)
 for{
 deadline:=time.Now().Add(idle)
 a.SetDeadline(deadline);b.SetDeadline(deadline)
 n,e:=src.Read(buf)
 if n>0 {if _,err:=dst.Write(buf[:n]);err!=nil{return}}
 if e!=nil{
 if !datagram && e==io.EOF{if w,ok:=dst.(interface{CloseWrite()error});ok{w.CloseWrite();return}}
 a.Close();b.Close();return
 }
 }
 }
 go pump(a,b)
 go pump(b,a)
 <-done
 if datagram{a.Close();b.Close()}
 <-done
}

func (g *gateway) Name()(string,error){return "linkkeep",nil}
func (g *gateway) File()*os.File{return nil}
func (g *gateway) Events()<-chan tun.Event{return g.events}
func (g *gateway) MTU()(int,error){return mtu,nil}
func (g *gateway) BatchSize()int{return 1}
func (g *gateway) Read(p [][]byte,n []int,off int)(int,error){
 pkt:=g.ep.ReadContext(g.ctx)
 if pkt==nil{return 0,os.ErrClosed}
 defer pkt.DecRef()
 v:=pkt.ToView()
 defer v.Release()
 n[0]=copy(p[0][off:],v.AsSlice())
 return 1,nil
}
func (g *gateway) Write(p [][]byte,off int)(int,error){
 for _,b:=range p{
 if len(b)<=off || b[off]>>4!=4{continue}
 pkt:=stack.NewPacketBuffer(stack.PacketBufferOptions{Payload:buffer.MakeWithData(append([]byte(nil),b[off:]...))})
 g.ep.InjectInbound(ipv4.ProtocolNumber,pkt)
 pkt.DecRef()
 }
 return len(p),nil
}
func (g *gateway) Close()error{
 g.once.Do(func(){g.cancel();close(g.events);g.stack.Close();g.ep.Close()})
 return nil
}
