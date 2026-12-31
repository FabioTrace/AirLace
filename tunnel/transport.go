package main
import (
 "context"
 "crypto/ecdh"
 "crypto/rand"
 "encoding/base64"
 "encoding/hex"
 "errors"
 "net"
 "net/netip"
 "strconv"
 "strings"
 "sync"
 "syscall"
 "time"

 "golang.zx2c4.com/wireguard/conn"
 "golang.zx2c4.com/wireguard/device"
 "golang.zx2c4.com/wireguard/tun"
)

const port = 51928
const mtu = 1280
type dialer func(context.Context,string,string)(net.Conn,error)
type controlFn func(string,string,syscall.RawConn)error
type transport struct{
 local string
 control controlFn
 mu sync.Mutex
 sock *net.UDPConn
}
type dest struct{remote netip.AddrPort}
func (d dest) ClearSrc(){}
func (d dest) SrcToString()string{return ""}
func (d dest) DstToString()string{return d.remote.String()}
func (d dest) DstToBytes()[]byte{b,_:=d.remote.MarshalBinary();return b}
func (d dest) DstIP()netip.Addr{return d.remote.Addr()}
func (d dest) SrcIP()netip.Addr{return netip.Addr{}}
func (b *transport) ParseEndpoint(s string)(conn.Endpoint,error){
 p,e:=netip.ParseAddrPort(s);return dest{p},e
}
func (b *transport) Open(p uint16)([]conn.ReceiveFunc,uint16,error){
 b.mu.Lock();defer b.mu.Unlock()
 if b.sock!=nil{return nil,0,conn.ErrBindAlreadyOpen}
 lc:=net.ListenConfig{Control:b.control}
 pc,e:=lc.ListenPacket(context.Background(),"udp4",net.JoinHostPort(b.local,strconv.Itoa(int(p))))
 if e!=nil{return nil,0,e}
 u:=pc.(*net.UDPConn)
 b.sock=u
 receive:=func(packets [][]byte,sizes []int,eps []conn.Endpoint)(int,error){
 n,from,err:=u.ReadFromUDPAddrPort(packets[0])
 if err!=nil{return 0,err}
 sizes[0]=n;eps[0]=dest{from};return 1,nil
 }
 return []conn.ReceiveFunc{receive},uint16(u.LocalAddr().(*net.UDPAddr).Port),nil
}
func (b *transport) Close()error{
 b.mu.Lock();defer b.mu.Unlock()
 if b.sock==nil{return nil}
 err:=b.sock.Close();b.sock=nil;return err
}
func (b *transport) BatchSize()int{return 1}
func (b *transport) SetMark(uint32)error{return nil}
func (b *transport) Send(p [][]byte,ep conn.Endpoint)error{
 b.mu.Lock();u:=b.sock;b.mu.Unlock()
 if u==nil{return net.ErrClosed}
 for _,buf:=range p{if _,err:=u.WriteToUDPAddrPort(buf,ep.(dest).remote);err!=nil{return err}}
 return nil
}

func keys()string{
 k,e:=ecdh.X25519().GenerateKey(rand.Reader)
 if e!=nil{return ""}
 raw:=k.Bytes()
 raw[0]&=248;raw[31]&=127;raw[31]|=64
 return base64.StdEncoding.EncodeToString(raw)+" "+base64.StdEncoding.EncodeToString(k.PublicKey().Bytes())
}
func keyHex(s string)(string,error){
 k,e:=base64.StdEncoding.DecodeString(s)
 if e!=nil||len(k)!=32{return "",errors.New("key")}
 return hex.EncodeToString(k),nil
}
func start(t tun.Device,b *transport,private,peers,remote string)(*device.Device,error){
 d:=device.NewDevice(t,b,device.NewLogger(device.LogLevelSilent,""))
 priv,e:=keyHex(private)
 if e!=nil{d.Close();return nil,e}
 conf:="private_key="+priv+"\n"
 if remote==""{
 conf+="listen_port="+strconv.Itoa(port)+"\n"
 for _,row:=range strings.Fields(peers){
 parts:=strings.Split(row,":")
 if len(parts)!=2{d.Close();return nil,errors.New("peer")}
 i,err:=strconv.Atoi(parts[0]);k,e:=keyHex(parts[1])
 if err!=nil||i<2||i>254||e!=nil{d.Close();return nil,errors.New("peer")}
 conf+="public_key="+k+"\nallowed_ip=10.78.0."+strconv.Itoa(i)+"/32\n"
 }
 }else{
 k,err:=keyHex(peers)
 ip,er:=netip.ParseAddr(remote)
 if er!=nil||!ip.Is4()||err!=nil{d.Close();return nil,errors.New("server")}
 conf+="public_key="+k+"\nendpoint="+ip.String()+":"+strconv.Itoa(port)+"\nallowed_ip=0.0.0.0/0\npersistent_keepalive_interval=20\n"
 }
 if err:=d.IpcSet(conf);err!=nil{d.Close();return nil,err}
 if err:=d.Up();err!=nil{d.Close();return nil,err}
 return d,nil
}
func serve(local,private,peers string,dial dialer)(*device.Device,error){
 g,e:=newGateway(dial)
 if e!=nil{return nil,e}
 return start(g,&transport{local:local},private,peers,"")
}
func uplink(control controlFn)dialer{
 d:=&net.Dialer{Timeout:9*time.Second,Control:control}
 return d.DialContext
}
func main(){}
