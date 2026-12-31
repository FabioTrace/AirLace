package main
import("encoding/xml";"strings";"unicode/utf16";"testing";"net/netip";"net";"bytes";"time";"golang.org/x/sys/windows")
func TestLocalPair(t *testing.T){
 s,err:=net.ListenUDP("udp4",&net.UDPAddr{IP:net.IPv4(127,0,0,1)});if err!=nil{t.Fatal(err)};defer s.Close()
 s.SetDeadline(time.Now().Add(4*time.Second))
 client,err:=net.DialUDP("udp4",nil,s.LocalAddr().(*net.UDPAddr));if err!=nil{t.Fatal(err)};defer client.Close()
 pub:=b64.EncodeToString(bytes.Repeat([]byte{5},32));peer:=b64.EncodeToString(bytes.Repeat([]byte{7},32))
 go func(){
  var buf [80]byte
  n,a,e:=s.ReadFromUDP(buf[:]);if e!=nil||string(buf[:n])!="LK4?"{return}
  s.WriteToUDP([]byte("LK4! "+peer),a)
  n,a,e=s.ReadFromUDP(buf[:]);if e!=nil||string(buf[:n])!="LK3W "+pub{return}
  s.WriteToUDP([]byte("LK2 "+peer+" 3"),a)
 }()
 l:=link{netip.MustParseAddr("192.168.88.5"),netip.MustParseAddr("192.168.88.1")}
 o,e:=exchange(client,l,pub,"");if e!=nil||o.slot!=3||o.key!=peer{t.Fatal("exchange",e)}
 if o.code(pub)!="9936-8910-C171"{t.Fatal("pair code",o.code(pub))}
 b,e:=config(&identity{},o);if e!=nil{t.Fatal(e)}
 c,_:=b.Interface();p:=c.FirstPeer()
 if p.Endpoint.Port()!=51928||p.Endpoint.Addr()!=l.host||p.FirstAllowedIP().AddressFamily!=windows.AF_INET{t.Fatal("configuration")}
 for _,bad:=range []string{"LK2 "+peer+" 1","LK2 !! 2","LK2 "+peer+" 20"}{if _,e:=parse(bad,l);e==nil{t.Fatal("bad slot")}}
}
func TestKeyStorage(t *testing.T){
 k:=[]byte("test data");x,e:=profile(k,true);if e!=nil{t.Fatal(e)}
 y,e:=profile(x,false);if e!=nil||!bytes.Equal(y,k){t.Fatal("dpapi",e)}
}
func TestEmbeddedDriver(t *testing.T){
 for _,r:=range []struct{name,kind windows.ResourceIDOrString}{
  {"wireguard.dll",windows.RT_RCDATA},
 }{
  handle,e:=windows.FindResource(0,r.name,r.kind);if e!=nil{t.Fatal(e)}
  raw,e:=windows.LoadResourceData(0,handle);if e!=nil||len(raw)<300{t.Fatal("resource",e)}
 }
}

func TestLoginTask(t *testing.T){
 doc:=string(utf16.Decode(taskXML("S-1-5-21-42", "C:/Program Files/A&B/app.exe")[1:]))
 var root struct{ XMLName xml.Name }
 if e:=xml.Unmarshal([]byte(doc[strings.Index(doc,"<Task "):]),&root);e!=nil{t.Fatal(e)}
 for _,s:=range []string{"InteractiveToken","HighestAvailable","--automatic","A&amp;B","LogonTrigger","PT0S"}{if !strings.Contains(doc,s){t.Fatal(s)}}
}
func TestRejectUnknownHost(t *testing.T){
 s,e:=net.ListenUDP("udp4",&net.UDPAddr{IP:net.IPv4(127,0,0,1)});if e!=nil{t.Fatal(e)};defer s.Close()
 c,e:=net.DialUDP("udp4",nil,s.LocalAddr().(*net.UDPAddr));if e!=nil{t.Fatal(e)};defer c.Close()
 key:=b64.EncodeToString(bytes.Repeat([]byte{8},32))
 go func(){
  var buf [64]byte
  _,a,e:=s.ReadFromUDP(buf[:]);if e==nil{s.WriteToUDP([]byte("LK4! "+key),a)}
 }()
 if _,e=exchange(c,link{},"ignored","different");e!=errDifferent{t.Fatal(e)}
}
