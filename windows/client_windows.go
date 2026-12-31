package main

import (
 "crypto/ecdh"
 "crypto/rand"
 "crypto/sha256"
 "encoding/base64"
 "errors"
 "fmt"
 "net"
 "net/netip"
 "strings"
 "time"
 "unsafe"

 "golang.org/x/sys/windows"
 "golang.org/x/sys/windows/registry"
 "golang.zx2c4.com/wireguard/windows/driver"
 "golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

type identity struct { private, public [32]byte; trusted string }
var b64 = base64.StdEncoding

// The user's deliberate pause is independent of the encrypted identity.
func receiverPaused() bool {
 k,_,e:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.QUERY_VALUE)
 if e!=nil{return true};defer k.Close()
 v,_,e:=k.GetIntegerValue("ReceiverPaused")
 if e==registry.ErrNotExist{return false}
 return e!=nil||v!=0
}
func savePaused(paused bool) error {
 k,_,e:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.SET_VALUE)
 if e!=nil{return e};defer k.Close()
 var v uint32
 if paused{v=1}
 return k.SetDWordValue("ReceiverPaused",v)
}

func profile(in []byte, encrypt bool)([]byte,error){
 if len(in)==0{return nil,errors.New("empty")}
 a:=windows.DataBlob{Size:uint32(len(in)),Data:&in[0]}
 var out windows.DataBlob
 var err error
 if encrypt{err=windows.CryptProtectData(&a,nil,nil,0,nil,1,&out)}else{err=windows.CryptUnprotectData(&a,nil,nil,0,nil,1,&out)}
 if err!=nil{return nil,err}
 defer windows.LocalFree(windows.Handle(unsafe.Pointer(out.Data)))
 return append([]byte(nil),unsafe.Slice(out.Data,out.Size)...),nil
}
func (id *identity) save()error{
 data,err:=profile(append(id.private[:],[]byte(id.trusted)...),true)
 if err!=nil{return err}
 k,_,err:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.SET_VALUE)
 if err!=nil{return err}; defer k.Close()
 return k.SetBinaryValue("Pair",data)
}
func loadIdentity()(id identity, err error){
 k,_,err:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.QUERY_VALUE)
 if err!=nil{return id,err}
 raw,_,e:=k.GetBinaryValue("Pair"); k.Close()
 if e==nil{
  data,e:=profile(raw,false)
  if e!=nil||(len(data)!=32&&len(data)!=76){return id,errors.New("profile")}
  copy(id.private[:],data[:32]);id.trusted=string(data[32:])
 }else if e==registry.ErrNotExist {
  if _,e=rand.Read(id.private[:]);e!=nil{return id,e}
  id.private[0]&=248;id.private[31]&=127;id.private[31]|=64
  if e=id.save();e!=nil{return id,e}
 }else{return id,e}
 priv,e:=ecdh.X25519().NewPrivateKey(id.private[:]);if e!=nil{return id,e}
 copy(id.public[:],priv.PublicKey().Bytes());return id,nil
}

type link struct{ local,host netip.Addr }
type offer struct { link; key string; slot int }
func (o offer) code(pub string)string{
 sum:=sha256.Sum256([]byte(o.key+"|"+pub))
 return fmt.Sprintf("%X-%X-%X",sum[:2],sum[2:4],sum[4:6])
}
func parse(s string, l link)(offer,error){
 fields:=strings.Fields(s)
 if len(fields)!=3||fields[0]!="LK2"||len(fields[2])!=1{return offer{},errors.New("reply")}
 k,err:=b64.DecodeString(fields[1])
 n:=int(fields[2][0])-'0'
 if err!=nil||len(k)!=32||b64.EncodeToString(k)!=fields[1]||n<0||n==1||n>9{return offer{},errors.New("key or slot")}
 return offer{l,fields[1],n},nil
}
func nearby() []link{
 cards,_:=winipcfg.GetAdaptersAddresses(windows.AF_INET,winipcfg.GAAFlagIncludeGateways)
 var list []link
 for _,c:=range cards{
  if c.IfType!=winipcfg.IfTypeIEEE80211 || c.OperStatus!=winipcfg.IfOperStatusUp{continue}
  for un:=c.FirstUnicastAddress;un!=nil;un=un.Next{
   ip,ok:=netip.AddrFromSlice(un.Address.IP().To4())
   if !ok||!ip.IsPrivate()||un.OnLinkPrefixLength<8{continue}
   subnet:=netip.PrefixFrom(ip,int(un.OnLinkPrefixLength))
   candidates:=[]net.IP{c.DHCPv4Server.IP()}
   if c.FirstGatewayAddress!=nil{candidates=append([]net.IP{c.FirstGatewayAddress.Address.IP()},candidates...)}
   for _,addr:=range candidates{
    host,ok:=netip.AddrFromSlice(addr.To4())
    if ok&&host!=ip&&subnet.Contains(host){list=append(list,link{ip,host});break}
   }
  }
 }
 return list
}
func discover(id *identity)(offer,error){
 for _,l:=range nearby(){
  c,e:=net.DialUDP("udp4",net.UDPAddrFromAddrPort(netip.AddrPortFrom(l.local,0)),net.UDPAddrFromAddrPort(netip.AddrPortFrom(l.host,51927)))
  if e!=nil{continue}
  o,e:=exchange(c,l,b64.EncodeToString(id.public[:]),id.trusted)
  c.Close()
  if e==nil||errors.Is(e,errDifferent){return o,e}
 }
 return offer{},errors.New("no AirLace host")
}
var errDifferent=errors.New("different host")
func exchange(c *net.UDPConn,l link,pub,trusted string)(offer,error){
 var buf [128]byte
 c.SetDeadline(time.Now().Add(1100*time.Millisecond))
 if _,e:=c.Write([]byte("LK4?"));e!=nil{return offer{},e}
 n,e:=c.Read(buf[:]); if e!=nil||n!=49||string(buf[:5])!="LK4! "{return offer{},errors.New("missing host")}
 host:=string(buf[5:n])
 raw,e:=b64.DecodeString(host)
 if e!=nil||len(raw)!=32||b64.EncodeToString(raw)!=host||host==b64.EncodeToString(make([]byte,32)){return offer{},errors.New("invalid host")}
 if trusted!="" && trusted!=host{return offer{},errDifferent}
 if _,e=c.Write([]byte("LK3W "+pub));e!=nil{return offer{},e}
 n,e=c.Read(buf[:]);if e!=nil{return offer{},e}
 reply,e:=parse(string(buf[:n]),l)
 if e!=nil||reply.key!=host||reply.slot<2{return offer{},errors.New("rejected")}
 return reply,nil
}
func config(id *identity,o offer)(*driver.ConfigBuilder,error){
 k,e:=b64.DecodeString(o.key)
 if e!=nil||len(k)!=32||o.slot<2||o.slot>9||!o.host.Is4()||!o.host.IsPrivate(){return nil,errors.New("profile")}
 var builder driver.ConfigBuilder
 builder.AppendInterface(&driver.Interface{Flags:driver.InterfaceHasPrivateKey|driver.InterfaceReplacePeers,PrivateKey:id.private,PeerCount:1})
 p:=driver.Peer{Flags:driver.PeerHasPublicKey|driver.PeerHasPersistentKeepalive|driver.PeerHasEndpoint|driver.PeerReplaceAllowedIPs,PersistentKeepalive:20,AllowedIPsCount:1}
 copy(p.PublicKey[:],k)
 if e=p.Endpoint.SetAddrPort(netip.AddrPortFrom(o.host,51928));e!=nil{return nil,e}
 builder.AppendPeer(&p)
 builder.AppendAllowedIP(&driver.AllowedIP{AddressFamily:windows.AF_INET,Cidr:0})
 return &builder,nil
}

func connect(id *identity,o offer)(*driver.Adapter,error){
 builder,e:=config(id,o);if e!=nil{return nil,e}
 a,e:=driver.CreateAdapter("LinkKeep","LinkKeep",nil)
 if e!=nil{return nil,e}
 ready:=false
 defer func(){if !ready{a.Close()}}()
 if e=a.SetConfiguration(builder.Interface());e!=nil{return nil,e}
 if e=a.SetAdapterState(driver.AdapterStateUp);e!=nil{return nil,e}
 local:=netip.AddrFrom4([4]byte{10,78,0,byte(o.slot)})
 luid:=a.LUID()
 var iface *winipcfg.MibIPInterfaceRow
 for i:=0;i<25;i++{
  iface,e=luid.IPInterface(windows.AF_INET);if e==nil{break};time.Sleep(120*time.Millisecond)
 }
 if e!=nil{return nil,e}
 iface.NLMTU=1280;iface.UseAutomaticMetric=false;iface.Metric=2
 if e=iface.Set();e!=nil{return nil,e}
 if e=luid.SetIPAddressesForFamily(windows.AF_INET,[]netip.Prefix{netip.PrefixFrom(local,32)});e!=nil{return nil,e}
 ready=true
 return a,nil
}
func route(a *driver.Adapter) error {
 luid:=a.LUID()
 // The directly connected Wi-Fi subnet remains more specific than these routes.
 for _,cidr:=range []string{"0.0.0.0/1","128.0.0.0/1"}{
  if err:=luid.AddRoute(netip.MustParsePrefix(cidr),netip.IPv4Unspecified(),0);err!=nil{return err}
 }
 return luid.SetDNS(windows.AF_INET,[]netip.Addr{netip.MustParseAddr("1.1.1.1"),netip.MustParseAddr("9.9.9.9")},nil)
}
func handshake(a *driver.Adapter)bool{
 cfg,e:=a.Configuration()
 if e!=nil||cfg.PeerCount!=1{return false}
 t:=cfg.FirstPeer().LastHandshake
 if t==0{return false}
 timestamp:=int64(t/10000000)-11644473600
 return time.Now().Unix()-timestamp<185
}
