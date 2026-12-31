package main
/*
#cgo LDFLAGS: -landroid
#include <stdlib.h>
#include <android/multinetwork.h>
*/
import "C"
import (
 "errors"
 "sync"
 "syscall"
 "strconv"
 "strings"
 "time"
 "golang.zx2c4.com/wireguard/device"
 "golang.zx2c4.com/wireguard/tun"
)
var mu sync.Mutex
var current *device.Device
func bindTo(handle C.longlong)controlFn{
 return func(_, _ string, raw syscall.RawConn)error{
 var failure error
 if handle==0{return errors.New("missing network")}
 err:=raw.Control(func(fd uintptr){
 if C.android_setsocknetwork(C.net_handle_t(handle),C.int(fd))!=0{failure=errors.New("network lost")}
 })
 if err!=nil{return err};return failure
 }
}

//export LKKeys
func LKKeys()*C.char{return C.CString(keys())}

//export LKStart
func LKStart(fd C.int,handle C.longlong,address,private,peers *C.char)C.int{
 mu.Lock();defer mu.Unlock()
 if current!=nil{current.Close();current=nil}
 var err error
 if fd<0{
 current,err=serve(C.GoString(address),C.GoString(private),C.GoString(peers),uplink(bindTo(handle)))
 }else{
 t,_,e:=tun.CreateUnmonitoredTUNFromFD(int(fd))
 if e!=nil{return 0}
 current,err=start(t,&transport{control:bindTo(handle)},C.GoString(private),C.GoString(peers),C.GoString(address))
 }
 if err!=nil{return 0};return 1
}

//export LKPeer
func LKPeer(slot C.int,pub *C.char)C.int{
 mu.Lock();defer mu.Unlock()
 if current==nil||slot<2||slot>254{return 0}
 key,e:=keyHex(C.GoString(pub))
 if e!=nil{return 0}
 if current.IpcSet("public_key="+key+"\nallowed_ip=10.78.0."+strconv.Itoa(int(slot))+"/32\n")!=nil{return 0}
 return 1
}

//export LKAlive
func LKAlive()C.int{
 mu.Lock();defer mu.Unlock()
 if current==nil{return 0}
 status,err:=current.IpcGet()
 if err!=nil{return 0}
 for _,row:=range strings.Split(status,"\n"){
 if strings.HasPrefix(row,"last_handshake_time_sec="){
 ts,_:=strconv.ParseInt(strings.TrimPrefix(row,"last_handshake_time_sec="),10,64)
 if ts>0 && time.Now().Unix()-ts<180{return 1}
 }
 }
 return 0
}

//export LKStop
func LKStop(){
 mu.Lock();defer mu.Unlock()
 if current!=nil{current.Close();current=nil}
}
