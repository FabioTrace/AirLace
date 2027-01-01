package main

import (
 "context"
 "crypto/rand"
 "encoding/hex"
 "encoding/xml"
 _ "embed"
 "errors"
 "fmt"
 "os"
 "os/exec"
 "path/filepath"
 "strings"
 "strconv"
 "sync"
 "time"
 "unsafe"

 "golang.org/x/sys/windows"
 "golang.org/x/sys/windows/registry"
)

//go:embed app.manifest
var appManifest []byte
func installedVersion()string{
 var v struct{Identity struct{Version string `xml:"version,attr"`} `xml:"assemblyIdentity"`}
 if xml.Unmarshal(appManifest,&v)!=nil{return ""}
 version:=strings.TrimSuffix(v.Identity.Version,".0")
 if _,e:=compareVersion(version,version);e!=nil{return ""};return version
}
const updateMessage=0x8003
var updateButton uintptr
var updateEvents=make(chan updateEvent,128)
var updateRunning,updateCancelled bool
var updateCancel context.CancelFunc
var latestUpdate *updateManifest
var pendingUpdate *stagedUpdate
var updateLock sync.Mutex
var updateLast time.Time
type stagedUpdate struct{ path,dir,hash string }
type updateEvent struct{kind int;manifest *updateManifest;file *stagedUpdate;err error;percent int}
func sendUpdate(e updateEvent){
 if e.kind==2{select{case updateEvents<-e:default:return}}else{updateEvents<-e}
 post.Call(root,updateMessage,0,0)
}
func updateFlag(name string)bool{
 k,e:=registry.OpenKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.QUERY_VALUE)
 if e!=nil{return true};defer k.Close()
 v,_,e:=k.GetIntegerValue(name);return e!=nil||v!=0
}
func writeUpdateFlag(name string,value bool)bool{
 k,_,e:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.SET_VALUE)
 if e!=nil{return false};defer k.Close()
 var v uint32;if value{v=1};return k.SetDWordValue(name,v)==nil
}
func lastUpdateCheck()int64{
 k,e:=registry.OpenKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.QUERY_VALUE)
 if e!=nil{return 0};defer k.Close();v,_,_:=k.GetIntegerValue("UpdateChecked");return int64(v)
}
func markUpdateCheck(){
 k,_,e:=registry.CreateKey(registry.CURRENT_USER,`Software\LinkKeep`,registry.SET_VALUE)
 if e==nil{defer k.Close();_ = k.SetQWordValue("UpdateChecked",uint64(time.Now().Unix()))}
}
func updateLabel(){
 if latestUpdate!=nil{put(updateButton,"Atualização "+latestUpdate.Version+" disponível")}else{put(updateButton,"Atualizações · "+installedVersion())}
}
func startUpdateCheck(manual bool){
 if updateRunning||closing.Load()||updateButton==0{return}
 if installedVersion()==""{if manual{messageBox("Versão instalada inválida.",0x30)};return}
 if !manual{
  last,now:=lastUpdateCheck(),time.Now().Unix()
  if !updateFlag("UpdateAuto")||(last<=now&&now-last<86400){return}
 }
 updateLock.Lock()
 if !updateLast.IsZero()&&time.Since(updateLast)<30*time.Second{
  updateLock.Unlock();if manual{messageBox("Aguarde alguns segundos antes de verificar novamente.",0x40)};return
 }
 updateLast=time.Now();updateLock.Unlock()
 markUpdateCheck();updateRunning=true;updateCancelled=false
 ctx,cancel:=context.WithCancel(context.Background());updateCancel=cancel
 put(updateButton,"Verificando… (cancelar)")
 previews:=updateFlag("UpdatePreviews")
 go func(){m,e:=findUpdate(ctx,installedVersion(),previews);sendUpdate(updateEvent{kind:0,manifest:m,err:e,percent:boolInt(manual)})}()
}
func boolInt(b bool)int{if b{return 1};return 0}
func popupUpdates(){
 if updateRunning{updateCancelled=true;if updateCancel!=nil{updateCancel()};put(updateButton,"Cancelando…");return}
 menu,_,_:=ui.NewProc("CreatePopupMenu").Call();if menu==0{return}
 defer ui.NewProc("DestroyMenu").Call(menu)
 add:=func(flags,id uintptr,text string){ui.NewProc("AppendMenuW").Call(menu,flags,id,uintptr(unsafe.Pointer(ptr(text))))}
 if latestUpdate!=nil{add(0,1,"Baixar e instalar "+latestUpdate.Version)}
 add(0,2,"Verificar agora")
 a,p:=uintptr(0),uintptr(0);if updateFlag("UpdateAuto"){a=8};if updateFlag("UpdatePreviews"){p=8}
 add(a,3,"Verificar ao abrir (uma vez ao dia)");add(p,4,"Receber versões prévias")
 var point struct{X,Y int32}
 ui.NewProc("GetCursorPos").Call(uintptr(unsafe.Pointer(&point)))
 // TPM_RETURNCMD | TPM_NONOTIFY; keyboard users can open with the focused button.
 id,_,_:=ui.NewProc("TrackPopupMenu").Call(menu,0x100|0x80,uintptr(point.X),uintptr(point.Y),0,root,0)
 switch id{
 case 1:confirmWindowsUpdate()
 case 2:startUpdateCheck(true)
 case 3:if !writeUpdateFlag("UpdateAuto",!updateFlag("UpdateAuto")){messageBox("Não foi possível salvar o ajuste.",0x30)}
 case 4:if writeUpdateFlag("UpdatePreviews",!updateFlag("UpdatePreviews")){latestUpdate=nil;updateLabel()}else{messageBox("Não foi possível salvar o ajuste.",0x30)}
 }
}
func confirmWindowsUpdate(){
 m:=latestUpdate;if m==nil||updateRunning{return}
 notes:=[]rune(m.Notes);if len(notes)>1500{notes=notes[:1500]}
 f:=m.Files[updateExe]
 if messageBox(fmt.Sprintf("AirLace %s · %.1f MB\n\n%s\n\nBaixar a atualização assinada? A recepção não será interrompida durante o download.",m.Version,float64(f.Size)/1000000,string(notes)),0x24)!=6{return}
 updateRunning=true;updateCancelled=false;ctx,cancel:=context.WithCancel(context.Background());updateCancel=cancel
 put(updateButton,"Baixando… (cancelar)")
 go func(){stage,e:=stageWindowsUpdate(ctx,*m);if closing.Load(){discardStage(stage);return};sendUpdate(updateEvent{kind:1,file:stage,err:e})}()
}
// Explicit protected ACL: only administrators and SYSTEM may write the staged executable.
// A random new directory under Program Files avoids user-controlled names and junctions.
func protectedStageDir()(string,error){
 root,e:=windows.KnownFolderPath(windows.FOLDERID_ProgramFiles,0);if e!=nil{return "",e}
 path,e:=windows.UTF16PtrFromString(root);if e!=nil{return "",e}
 attrs,e:=windows.GetFileAttributes(path)
 if e!=nil||attrs&windows.FILE_ATTRIBUTE_DIRECTORY==0||attrs&windows.FILE_ATTRIBUTE_REPARSE_POINT!=0{return "",errors.New("unsafe program directory")}
 sd,e:=windows.SecurityDescriptorFromString("O:BAG:BAD:P(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)(A;OICI;GRGX;;;BU)");if e!=nil{return "",e}
 sa:=windows.SecurityAttributes{Length:uint32(unsafe.Sizeof(windows.SecurityAttributes{})),SecurityDescriptor:sd}
 for i:=0;i<3;i++{
  var b [16]byte;if _,e=rand.Read(b[:]);e!=nil{return "",e}
  dir:=filepath.Join(root,"AirLace-update-"+hex.EncodeToString(b[:]))
  p,e:=windows.UTF16PtrFromString(dir);if e!=nil{return "",e}
  if e=windows.CreateDirectory(p,&sa);e==nil{return dir,nil}
  if e!=windows.ERROR_ALREADY_EXISTS{return "",e}
 }
 return "",errors.New("cannot create update directory")
}
func stageWindowsUpdate(ctx context.Context,m updateManifest)(*stagedUpdate,error){
 f:=m.Files[updateExe];dir,e:=protectedStageDir();if e!=nil{return nil,e}
 stage:=&stagedUpdate{filepath.Join(dir,updateExe),dir,f.SHA};ok:=false
 defer func(){if !ok{os.Remove(stage.path);os.Remove(dir)}}()
 res,e:=getUpdate(ctx,updateHTTP(3*time.Minute),downloadURL(m.Tag,updateExe));if e!=nil{return nil,e};defer res.Body.Close()
 if res.ContentLength>=0&&res.ContentLength!=f.Size{return nil,errUpdateTrust}
 // Explicit owner and DACL; do not inherit an untrusted user default ACL.
 sd,e:=windows.SecurityDescriptorFromString("O:BAG:BAD:P(A;;FA;;;SY)(A;;FA;;;BA)(A;;GRGX;;;BU)");if e!=nil{return nil,e}
 sa:=windows.SecurityAttributes{Length:uint32(unsafe.Sizeof(windows.SecurityAttributes{})),SecurityDescriptor:sd}
 path,e:=windows.UTF16PtrFromString(stage.path);if e!=nil{return nil,e}
 handle,e:=windows.CreateFile(path,windows.GENERIC_WRITE,0,&sa,windows.CREATE_NEW,windows.FILE_ATTRIBUTE_NORMAL,0);if e!=nil{return nil,e}
 dst:=os.NewFile(uintptr(handle),stage.path)
 if dst==nil{windows.CloseHandle(handle);return nil,errors.New("cannot open protected update file")}
 e=copyVerified(dst,res.Body,f,func(p int){sendUpdate(updateEvent{kind:2,percent:p})})
 if e==nil{e=dst.Sync()};c:=dst.Close();if e==nil{e=c};if e!=nil{return nil,e}
 if ctx.Err()!=nil{return nil,ctx.Err()}
 ok=true;return stage,nil
}
func discardStage(s *stagedUpdate){if s!=nil{os.Remove(s.path);os.Remove(s.dir)}}
func handleUpdateEvent(){
 select{
 case e:=<-updateEvents:
  if e.kind==2{if updateRunning{put(updateButton,fmt.Sprintf("Baixando %d%% (cancelar)",e.percent))};return}
  updateRunning=false;if updateCancel!=nil{updateCancel();updateCancel=nil}
  if closing.Load(){discardStage(e.file);return}
  if updateCancelled{discardStage(e.file);updateLabel();return}
  if e.err!=nil{
   updateLabel()
   if e.kind==1||e.percent==1{
    text:="Não foi possível verificar ou baixar. Confira a conexão."
    if errors.Is(e.err,errUpdateTrust){text="Atualização recusada: autenticidade ou integridade inválida."}
    if errors.Is(e.err,context.Canceled){text="Operação cancelada."}
    messageBox(text,0x30)
   };return
  }
  if e.kind==0{
   latestUpdate=e.manifest;updateLabel()
   if e.percent==1{
    if latestUpdate==nil{messageBox("Você está na versão mais recente deste canal.",0x40)}else{confirmWindowsUpdate()}
   };return
  }
  updateLabel()
  if e.file==nil{return}
  if messageBox("Arquivo autenticado e verificado. Encerrar a edição atual e abrir a nova? Seus dados e o estado de pausa serão mantidos. Se usa início automático, confirme a atualização da cópia na nova edição.",0x24)!=6{discardStage(e.file);return}
  pendingUpdate=e.file
  beginExit("Atualizando…");
 default:
 }
}
func launchPendingUpdate(){
 s:=pendingUpdate;if s==nil{return}
 sum,e:=fileDigest(s.path)
 if e!=nil||hex.EncodeToString(sum[:])!=s.hash{discardStage(s);messageBox("Arquivo alterado. A atualização foi recusada.",0x30);return}
 // Launch only after the old receiver has closed its adapter and destroyed its window.
 // The executable is inside a fresh protected directory, not Downloads or TEMP.
 cmd:=exec.Command(s.path,"--after-update",strconv.Itoa(os.Getpid()));cmd.Dir=s.dir
 if e=cmd.Start();e!=nil{discardStage(s);messageBox("Não foi possível abrir a nova edição. Abra a release oficial manualmente.",0x30);return}
 _=cmd.Process.Release()
}

func afterUpdate()bool{
 if len(os.Args)!=3||os.Args[1]!="--after-update"{return true}
 pid,e:=strconv.ParseUint(os.Args[2],10,32);if e!=nil||pid==0{return false}
 h,e:=windows.OpenProcess(windows.SYNCHRONIZE,false,uint32(pid))
 if e!=nil{if errors.Is(e,windows.ERROR_INVALID_PARAMETER){return true};return false}
 defer windows.CloseHandle(h)
 r,e:=windows.WaitForSingleObject(h,20000)
 return e==nil&&r==windows.WAIT_OBJECT_0
}
