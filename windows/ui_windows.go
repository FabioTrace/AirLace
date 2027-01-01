package main

import (
 "fmt"
 "os"
 "runtime"
 "sync/atomic"
 "syscall"
 "time"
 "unsafe"

 "golang.org/x/sys/windows"
 "golang.zx2c4.com/wireguard/windows/driver"
)

var (
 ui=windows.NewLazySystemDLL("user32.dll")
 gdi=windows.NewLazySystemDLL("gdi32.dll")
 shell=windows.NewLazySystemDLL("shell32.dll")
 procDef=ui.NewProc("DefWindowProcW")
 create=ui.NewProc("CreateWindowExW")
 send=ui.NewProc("SendMessageW")
 post=ui.NewProc("PostMessageW")
 root,title,explain,pin,action,network,smallFont,bigFont,pinFont,background uintptr
 icon uintptr
 requests=make(chan string,3)
 exitSignal=make(chan struct{})
 updates=make(chan screen,8)
 closing atomic.Bool
 generation atomic.Uint64
 actionLabel="Conectar"
)
const refresh=0x8001
const done=0x8002
type screen struct{ heading,info,code,button string }
func display(view screen){
 if closing.Load(){return}
 select {case updates<-view:post.Call(root,refresh,0,0);default:}
}

func beginExit(label string){
 if closing.CompareAndSwap(false,true){generation.Add(1);put(title,label);close(exitSignal);if updateCancel!=nil{updateCancel()}}
}
func run(){
 defer post.Call(root,done,0,0)
 id,err:=loadIdentity()
 if err!=nil{display(screen{"Perfil indisponível","O Windows não conseguiu abrir a chave deste usuário.","","Fechar"});select{case <-requests:case <-exitSignal:};return}
 if len(os.Args)>1 && os.Args[1]=="--automatic" && id.trusted==""{
  display(screen{"Primeira conexão","Conecte à DIRECT-LK e clique em Conectar.","","Conectar"})
  select{case <-exitSignal:return;case request:=<-requests:if request=="exit"{return}}
 }
 var active *driver.Adapter
 var candidate offer
 var since time.Time
 connected,enabled:=false,!receiverPaused()
 reset:=func(){
  if active!=nil{active.SetAdapterState(driver.AdapterStateDown);active.Close();active=nil}
  connected=false
 }
 defer reset()
 delay:=time.NewTimer(0);defer delay.Stop()
 var previous screen
 update:=func(s screen){if previous!=s{display(s);previous=s}}
 if !enabled{update(screen{"Desconectado","Recepção pausada. Clique em Conectar para reativar.","","Conectar"})}
 for {
  select{
  case <-exitSignal:return
  case input:=<-requests:
   if input=="exit"{return}
   switch input{
   case "Trocar transmissor":
    reset();id.trusted="";if id.save()!=nil{continue};candidate=offer{};enabled=savePaused(false)==nil
   case "Desconectar","Pausar":
    reset();enabled=false;candidate=offer{};info:="O adaptador do AirLace foi desligado.";if savePaused(true)!=nil{info="Adaptador desligado; não foi possível salvar a pausa."};update(screen{"Desconectado",info,"","Conectar"});continue
   default:enabled=savePaused(false)==nil;candidate=offer{}
   }
  case <-delay.C:
  }
  if closing.Load(){return}
  if !enabled{continue}
  delay.Reset(2*time.Second)
  if active!=nil{
   onLink:=false
   for _,curr:=range nearby(){if curr==candidate.link{onLink=true;break}}
   if !onLink{reset();candidate=offer{};continue}
   if handshake(active){
    if !connected{
     if err=route(active);err!=nil{reset();enabled=false;update(screen{"Falha na rota","Confira se há outra VPN ativa e tente novamente.","","Tentar novamente"});continue}
     connected=true
    }
    update(screen{"Conectado","Internet pelo celular. Pode minimizar esta janela.","Túnel WireGuard ativo","Desconectar"})
    delay.Reset(5*time.Second)
   }else if time.Since(since)>18*time.Second{
    reset();update(screen{"Reconectando","Aguardando o Wi-Fi validado no celular.","","Pausar"})
   }
   continue
  }
  ticket:=generation.Load()
  o,e:=discover(&id)
  if closing.Load()||ticket!=generation.Load(){continue}
  if e!=nil{
   candidate=offer{}
   if e==errDifferent{
    update(screen{"Outro transmissor","A chave mudou. Troque somente se estiver na sua nova DIRECT-LK.","Conexão ignorada","Trocar transmissor"})
   }else{
    update(screen{"Aguardando DIRECT-LK","A conexão volta sozinha quando você entrar na rede do celular.","","Pausar"})
   }
   delay.Reset(5*time.Second)
   continue
  }
  candidate=o
  if id.trusted=="" {
   id.trusted=o.key
   if id.save()!=nil{id.trusted="";enabled=false;update(screen{"Falha ao salvar","Confira o acesso ao perfil do Windows.","","Tentar novamente"});continue}
  }
  update(screen{"Conectando","Aguardando a resposta do celular…","DIRECT-LK","Pausar"})
  active,e=connect(&id,o)
  if closing.Load()||ticket!=generation.Load(){reset();continue}
  if e!=nil{
   enabled=false;update(screen{"Falha no adaptador",fmt.Sprintf("Não foi possível iniciar o WireGuard. %v",e),"","Tentar novamente"});continue
  }
  since=time.Now()
 }
}

type windowClass struct{
 size,style uint32
 callback uintptr
 classExtra,windowExtra int32
 instance,icon,cursor,background uintptr
 menu,name *uint16
 smallIcon uintptr
}
type message struct{ hwnd uintptr; msg uint32; wp,lp uintptr; tick uint32; x,y int32; private uint32 }
func ptr(s string)*uint16{p,_:=windows.UTF16PtrFromString(s);return p}
func put(hwnd uintptr,s string){ui.NewProc("SetWindowTextW").Call(hwnd,uintptr(unsafe.Pointer(ptr(s))))}
func font(height int32,bold uintptr)uintptr{
 ret,_,_:=gdi.NewProc("CreateFontW").Call(uintptr(height),0,0,0,bold,0,0,0,1,0,0,5,0,uintptr(unsafe.Pointer(ptr("Segoe UI"))))
 return ret
}
func control(kind,label string,x,y,w,h,id,face uintptr)uintptr{
 style:=uintptr(0x50000000)
 if kind=="BUTTON"{style|=0x10000}
 window,_,_:=create.Call(0,uintptr(unsafe.Pointer(ptr(kind))),uintptr(unsafe.Pointer(ptr(label))),style,x,y,w,h,root,id,0,0)
 send.Call(window,0x30,face,1)
 return window
}
func callback(hwnd uintptr,msg uint32,wp,lp uintptr)uintptr{
 switch msg{
 case refresh:
  select{case s:=<-updates:put(title,s.heading);put(explain,s.info);put(pin,s.code);put(action,s.button);actionLabel=s.button;default:}
  return 0
 case updateMessage:handleUpdateEvent();return 0
 case 0x06:
  if wp&65535!=0&&updateButton!=0&&!closing.Load(){startUpdateCheck(false)}
 case 0x111:
  switch wp&65535{
  case 1:generation.Add(1);select{case requests<-actionLabel:default:}
  case 3:toggleStartup()
  case 5:popupUpdates()
  case 4:
   beginExit("Encerrando…")
  case 2:shell.NewProc("ShellExecuteW").Call(hwnd,uintptr(unsafe.Pointer(ptr("open"))),uintptr(unsafe.Pointer(ptr("ms-availablenetworks:"))),0,0,1)
  }
  return 0
 case 0x138:
  color:=uintptr(0xfdf7ef)
  if lp==pin{color=0xc3dd26}
  gdi.NewProc("SetTextColor").Call(wp,color)
  gdi.NewProc("SetBkColor").Call(wp,0x20130b)
  return background
 case 0x10:
  if autorun{ui.NewProc("ShowWindow").Call(root,6);return 0}
  beginExit("Encerrando…")
  return 0
 case done:ui.NewProc("DestroyWindow").Call(hwnd);return 0
 case 2:ui.NewProc("PostQuitMessage").Call(0);return 0
 }
 v,_,_:=procDef.Call(hwnd,uintptr(msg),wp,lp);return v
}
func main(){
 runtime.LockOSThread()
 defer runtime.UnlockOSThread()
 if !afterUpdate(){messageBox("A edição anterior ainda está aberta. Feche-a e abra o novo executável.",0x30);return}
 cls:=ptr("LinkKeepDesktop")
 existing,_,_:=ui.NewProc("FindWindowW").Call(uintptr(unsafe.Pointer(cls)),0)
 if existing!=0{ui.NewProc("ShowWindow").Call(existing,9);ui.NewProc("SetForegroundWindow").Call(existing);return}
 instance,_,_:=windows.NewLazySystemDLL("kernel32.dll").NewProc("GetModuleHandleW").Call(0)
 icon,_,_=ui.NewProc("LoadIconW").Call(instance,101)
 background,_,_=gdi.NewProc("CreateSolidBrush").Call(0x20130b)
 cursor,_,_:=ui.NewProc("LoadCursorW").Call(0,32512)
 c:=windowClass{callback:syscall.NewCallback(callback),instance:instance,icon:icon,smallIcon:icon,cursor:cursor,background:background,name:cls}
 c.size=uint32(unsafe.Sizeof(c))
 ui.NewProc("RegisterClassExW").Call(uintptr(unsafe.Pointer(&c)))
 sx,_,_:=ui.NewProc("GetSystemMetrics").Call(0);sy,_,_:=ui.NewProc("GetSystemMetrics").Call(1)
 root,_,_=create.Call(0,uintptr(unsafe.Pointer(cls)),uintptr(unsafe.Pointer(ptr("AirLace"))),0x00ca0000,(sx-476)/2,(sy-440)/2,476,440,0,0,instance,0)
 if root==0{return}
 smallFont=font(-17,400);bigFont=font(-26,650);pinFont=font(-21,600)
 control("STATIC","AIRLACE     /     RECEBER INTERNET",26,18,404,24,0,smallFont)
 title=control("STATIC","Buscando Wi-Fi…",26,53,410,40,0,bigFont)
 explain=control("STATIC","",26,96,414,75,0,smallFont)
 pin=control("STATIC","",26,172,410,32,0,pinFont)
 network=control("BUTTON","Abrir Wi-Fi",26,217,165,42,2,smallFont)
 action=control("BUTTON","Pausar",203,217,232,42,1,smallFont)
 startupButton=control("BUTTON","Iniciar com o Windows",26,269,305,40,3,smallFont)
 control("BUTTON","Sair",342,269,93,40,4,smallFont)
 updateButton=control("BUTTON","Atualizações",26,321,409,42,5,smallFont)
 updateLabel()
 autorun=installed()
 startupText()
 if len(os.Args)>1&&os.Args[1]=="--automatic"{ui.NewProc("ShowWindow").Call(root,7)}else{ui.NewProc("ShowWindow").Call(root,5);refreshStartup();startUpdateCheck(false)
  if len(os.Args)==3&&os.Args[1]=="--after-update"&&!autorun{if path,e:=os.Executable();e==nil{messageBox("AirLace atualizado. Para abrir esta edição novamente, use:\n"+path,0x40)}}
 }
 go run()
 var m message
 for{
  v,_,_:=ui.NewProc("GetMessageW").Call(uintptr(unsafe.Pointer(&m)),0,0,0)
  if int32(v)<=0{break}
  if v,_,_:=ui.NewProc("IsDialogMessageW").Call(root,uintptr(unsafe.Pointer(&m)));v==0{
   ui.NewProc("TranslateMessage").Call(uintptr(unsafe.Pointer(&m)))
   ui.NewProc("DispatchMessageW").Call(uintptr(unsafe.Pointer(&m)))
  }
 }
 if updateCancel!=nil{updateCancel()}
 launchPendingUpdate()
}
