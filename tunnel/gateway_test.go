package main
import(
 "context"
 "io"
 "net"
 "net/netip"
 "strings"
 "testing"
 "time"
 "golang.zx2c4.com/wireguard/tun/netstack"
)
func TestFilter(t *testing.T){
 for _,ip:=range []string{"127.0.0.1","0.0.0.0","10.0.0.2","192.168.0.1","100.64.0.1","169.254.2.1","224.0.0.1","::1"}{
 if public(netip.MustParseAddr(ip),80){t.Fatal(ip)}
 }
}
// Traffic stays in the runner. A virtual destination is routed to an in-memory
// echo service instead of any actual internet address, including DNS.
func TestTunnel(t *testing.T){
 server,peer:=strings.Fields(keys()),strings.Fields(keys())
 dial:=func(ctx context.Context,network,address string)(net.Conn,error){
 a,b:=net.Pipe()
 go func(){defer b.Close();io.Copy(b,b)}()
 return a,nil
 }
 d,e:=serve("127.0.0.1",server[0],"2:"+peer[1],dial)
 if e!=nil{t.Fatal(e)};defer d.Close()
 tunDev,network,e:=netstack.CreateNetTUN([]netip.Addr{netip.MustParseAddr("10.78.0.2")},nil,mtu)
 if e!=nil{t.Fatal(e)}
 client,e:=start(tunDev,&transport{local:"127.0.0.1"},peer[0],server[1],"127.0.0.1")
 if e!=nil{t.Fatal(e)};defer client.Close()
 for _,protocol:=range []string{"tcp","udp"}{
 c,err:=network.Dial(protocol,"192.0.2.33:443")
 if err!=nil{t.Fatal(err)}
 c.SetDeadline(time.Now().Add(6*time.Second))
 message:=[]byte("LinkKeep "+protocol)
 if _,err=c.Write(message);err!=nil{t.Fatal(err)}
 response:=make([]byte,len(message))
 if _,err=io.ReadFull(c,response);err!=nil||string(response)!=string(message){t.Fatalf("%s echo failed %v",protocol,err)}
 c.Close()
 }
}
