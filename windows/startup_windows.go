package main

import (
 "crypto/sha256"
 "encoding/binary"
 "encoding/xml"
 "errors"
 "fmt"
 "io"
 "os"
 "os/exec"
 "path/filepath"
 "strings"
 "syscall"
 "unicode/utf16"
 "unsafe"

 "golang.org/x/sys/windows"
)

// The user opts in from the visible window. Register only for this interactive
// administrator and launch only a protected copy under Program Files.
func taskInfo()(string,string,error){
 u,e:=windows.GetCurrentProcessToken().GetTokenUser()
 if e!=nil{return "","",e}
 sid:=u.User.Sid.String()
 return "LinkKeep-"+sid,sid,nil
}
func scheduler(args ...string)error{
 dir,e:=windows.GetSystemDirectory();if e!=nil{return e}
 cmd:=exec.Command(filepath.Join(dir,"schtasks.exe"),args...)
 cmd.SysProcAttr=&syscall.SysProcAttr{HideWindow:true}
 return cmd.Run()
}
func installed()bool{
 task,_,e:=taskInfo()
 return e==nil && scheduler("/Query","/TN",task)==nil
}
func taskXML(sid,exe string)[]uint16{
 var escaped strings.Builder
 xml.EscapeText(&escaped,[]byte(exe))
 s:=fmt.Sprintf(`<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
<RegistrationInfo><Description>AirLace - Conexão automática à rede DIRECT-LK</Description></RegistrationInfo>
<Triggers><LogonTrigger><Enabled>true</Enabled><UserId>%s</UserId></LogonTrigger></Triggers>
<Principals><Principal id="User"><UserId>%s</UserId><LogonType>InteractiveToken</LogonType><RunLevel>HighestAvailable</RunLevel></Principal></Principals>
<Settings><MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries><StopIfGoingOnBatteries>false</StopIfGoingOnBatteries><StartWhenAvailable>true</StartWhenAvailable><ExecutionTimeLimit>PT0S</ExecutionTimeLimit></Settings>
<Actions Context="User"><Exec><Command>%s</Command><Arguments>--automatic</Arguments></Exec></Actions>
</Task>`,sid,sid,escaped.String())
 return utf16.Encode([]rune("\ufeff"+s))
}
// Keep the registered task, old path and registry identity for in-place upgrades.
func installedCopy()(string,error){
 _,sid,e:=taskInfo();if e!=nil{return "",e}
 dir,e:=windows.KnownFolderPath(windows.FOLDERID_ProgramFiles,0);if e!=nil{return "",e}
 return filepath.Join(dir,"LinkKeep","LinkKeep-"+sid+".exe"),nil
}
func fileDigest(path string)([32]byte,error){
 var sum [32]byte
 f,e:=os.Open(path);if e!=nil{return sum,e};defer f.Close()
 h:=sha256.New();if _,e=io.Copy(h,f);e!=nil{return sum,e}
 copy(sum[:],h.Sum(nil));return sum,nil
}
func startupNeedsUpdate()bool{
 dest,e:=installedCopy();if e!=nil{return false}
 src,e:=os.Executable();if e!=nil||strings.EqualFold(src,dest){return false}
 a,e:=fileDigest(src);if e!=nil{return false}
 b,e:=fileDigest(dest);return e!=nil||a!=b
}
func refreshStartup(){
 if !autorun||!startupNeedsUpdate(){return}
 if messageBox("Atualizar a cópia usada no início automático para esta versão do AirLace? O pareamento e a pausa serão preservados.",0x24)!=6{return}
 if setStartup(true)!=nil{messageBox("Não foi possível atualizar a cópia automática. Desative e reative o início com o Windows após encerrar a edição anterior.",0x30)}
}
func setStartup(on bool)error{
 task,sid,e:=taskInfo();if e!=nil{return e}
 if !on{return scheduler("/Delete","/TN",task,"/F")}
 rootDir,e:=windows.KnownFolderPath(windows.FOLDERID_ProgramFiles,0);if e!=nil{return e}
 dir:=filepath.Join(rootDir,"LinkKeep")
 if e=os.Mkdir(dir,0755);e!=nil&&!os.IsExist(e){return e}
 path,e:=windows.UTF16PtrFromString(dir);if e!=nil{return e}
 attrs,e:=windows.GetFileAttributes(path)
 if e!=nil||attrs&windows.FILE_ATTRIBUTE_REPARSE_POINT!=0||attrs&windows.FILE_ATTRIBUTE_DIRECTORY==0{return errors.New("unsafe destination")}
 src,e:=os.Executable();if e!=nil{return e}
 exe,e:=installedCopy();if e!=nil{return e}
 if !strings.EqualFold(src,exe){
  in,e:=os.Open(src);if e!=nil{return e};defer in.Close()
  out,e:=os.CreateTemp(dir,"update-*.tmp");if e!=nil{return e}
  defer os.Remove(out.Name())
  _,e=io.Copy(out,in);c:=out.Close();if e!=nil{return e};if c!=nil{return c}
  if e=os.Rename(out.Name(),exe);e!=nil{return e}
 }
 f,e:=os.CreateTemp(dir,"startup-*.xml");if e!=nil{return e}
 defer os.Remove(f.Name())
 e=binary.Write(f,binary.LittleEndian,taskXML(sid,exe));c:=f.Close()
 if e!=nil{return e};if c!=nil{return c}
 return scheduler("/Create","/TN",task,"/XML",f.Name(),"/F")
}
func messageBox(body string,flags uintptr)uintptr{
 r,_,_:=ui.NewProc("MessageBoxW").Call(root,uintptr(unsafe.Pointer(ptr(body))),uintptr(unsafe.Pointer(ptr("AirLace"))),flags)
 return r
}
var startupButton uintptr
var autorun bool
func startupText(){
 if autorun{put(startupButton,"Desativar início com o Windows")}else{put(startupButton,"Iniciar com o Windows")}
}
func toggleStartup(){
 if !autorun && messageBox("Copiar o AirLace para Arquivos de Programas e iniciá-lo minimizado como administrador ao entrar nesta conta? Você pode desativar aqui.",0x24)!=6{return}
 if setStartup(!autorun)!=nil{messageBox("Não foi possível alterar o início automático. Verifique o Agendador de Tarefas e a conta de administrador.",0x30);return}
 autorun=!autorun;startupText()
}
