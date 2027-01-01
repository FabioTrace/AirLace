package main

import (
 "context"
 "crypto"
 "crypto/rsa"
 "crypto/sha256"
 "crypto/x509"
 "encoding/base64"
 "encoding/hex"
 "encoding/json"
 "errors"
 "fmt"
 "io"
 "net/http"
 "net/url"
 "regexp"
 "strconv"
 "strings"
 "time"
)

const updatePin="3c58862d8dbeb614f99d8db4121d5dd9d058635dff984a80f147ccfaad404b2a"
const updateRepo="https://github.com/FabioTrace/AirLace"
const updateCatalog="https://api.github.com/repos/FabioTrace/AirLace/releases?per_page=30"
const updateEnvelopeName="AirLace-update.json"
const updateExe="AirLace-Windows-x64.exe"
const maxUpdateSize int64=128*1024*1024
var versionPattern=regexp.MustCompile("^(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})$")
var digestPattern=regexp.MustCompile("^[a-f0-9]{64}$")
var errUpdateTrust=errors.New("update authenticity or version invalid")

type updateFile struct { Size int64 `json:"size"`; SHA string `json:"sha256"` }
type updateManifest struct {
 Schema int `json:"schema"`
 Tag string `json:"tag"`
 Version string `json:"version"`
 VersionCode int `json:"versionCode"`
 Notes string `json:"notes"`
 Files map[string]updateFile `json:"files"`
}
type updateEnvelope struct {
 Payload string `json:"payload"`
 Signature string `json:"signature"`
 Certificate string `json:"certificate"`
}
type releaseEntry struct {
 Tag string `json:"tag_name"`
 Draft bool `json:"draft"`
 Preview bool `json:"prerelease"`
}
func compareVersion(a,b string)(int,error){
 if !versionPattern.MatchString(a)||!versionPattern.MatchString(b){return 0,errUpdateTrust}
 x,y:=strings.Split(a,"."),strings.Split(b,".")
 for i:=0;i<3;i++{
  l,_:=strconv.Atoi(x[i]);r,_:=strconv.Atoi(y[i])
  if l<r{return -1,nil};if l>r{return 1,nil}
 }
 return 0,nil
}
func updateTag(version string,preview bool)string{
 tag:="airlace-v"+version;if preview{tag+="-preview"};return tag
}
func chooseRelease(list []releaseEntry,current string,previews bool)(version,tag string){
 best:=current
 for _,r:=range list{
  if r.Draft||r.Preview&&!previews{continue}
  v:=strings.TrimSuffix(strings.TrimPrefix(r.Tag,"airlace-v"),"-preview")
  if r.Tag!=updateTag(v,r.Preview){continue}
  cmp,e:=compareVersion(v,best)
  if e==nil&&cmp>0{best=v;tag=r.Tag}
 }
 if tag!=""{version=best};return
}
func allowedUpdateURL(u *url.URL)bool{
 if u==nil||u.Scheme!="https"||u.User!=nil||u.Fragment!=""||(u.Port()!=""&&u.Port()!="443"){return false}
 switch strings.ToLower(u.Hostname()){
 case "api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com","github-releases.githubusercontent.com":return true
 }
 return false
}
func downloadURL(tag,name string)string{return updateRepo+"/releases/download/"+tag+"/"+name}
func verifyEnvelope(raw []byte,version,tag,pin string)(updateManifest,error){
 var m updateManifest
 var env updateEnvelope
 if len(raw)>64*1024||json.Unmarshal(raw,&env)!=nil{return m,errUpdateTrust}
 cert,e:=base64.StdEncoding.DecodeString(env.Certificate);if e!=nil||len(cert)>8192{return m,errUpdateTrust}
 hash:=sha256.Sum256(cert);if hex.EncodeToString(hash[:])!=pin{return m,errUpdateTrust}
 x,e:=x509.ParseCertificate(cert);if e!=nil{return m,errUpdateTrust}
 pub,ok:=x.PublicKey.(*rsa.PublicKey);if !ok{return m,errUpdateTrust}
 data,e:=base64.StdEncoding.DecodeString(env.Payload);if e!=nil||len(data)>24000{return m,errUpdateTrust}
 sig,e:=base64.StdEncoding.DecodeString(env.Signature);if e!=nil||len(sig)>1024{return m,errUpdateTrust}
 digest:=sha256.Sum256(data)
 if rsa.VerifyPKCS1v15(pub,crypto.SHA256,digest[:],sig)!=nil||json.Unmarshal(data,&m)!=nil{return m,errUpdateTrust}
 if m.Schema!=1||m.Tag!=tag||m.Version!=version||m.VersionCode<=0||!versionPattern.MatchString(version){return m,errUpdateTrust}
 f,ok:=m.Files[updateExe]
 if !ok||f.Size<=0||f.Size>maxUpdateSize||!digestPattern.MatchString(f.SHA){return m,errUpdateTrust}
 return m,nil
}
func updateHTTP(timeout time.Duration)*http.Client{
 return &http.Client{Timeout:timeout,CheckRedirect:func(r *http.Request,via []*http.Request)error{
  if len(via)>=6||!allowedUpdateURL(r.URL){return errUpdateTrust};return nil
 }}
}
func getUpdate(ctx context.Context,client *http.Client,uri string)(*http.Response,error){
 req,e:=http.NewRequestWithContext(ctx,"GET",uri,nil);if e!=nil{return nil,e}
 if !allowedUpdateURL(req.URL){return nil,errUpdateTrust}
 req.Header.Set("User-Agent","AirLace-Updater")
 if req.URL.Hostname()=="api.github.com"{req.Header.Set("Accept","application/vnd.github+json")}
 res,e:=client.Do(req);if e!=nil{return nil,e}
 if res.StatusCode!=200{res.Body.Close();return nil,fmt.Errorf("HTTP %d",res.StatusCode)}
 return res,nil
}
func updateBytes(ctx context.Context,uri string,max int64)([]byte,error){
 res,e:=getUpdate(ctx,updateHTTP(25*time.Second),uri);if e!=nil{return nil,e};defer res.Body.Close()
 data,e:=io.ReadAll(io.LimitReader(res.Body,max+1))
 if e!=nil{return nil,e};if int64(len(data))>max{return nil,errUpdateTrust};return data,nil
}
func findUpdate(ctx context.Context,current string,previews bool)(*updateManifest,error){
 data,e:=updateBytes(ctx,updateCatalog,1024*1024);if e!=nil{return nil,e}
 var entries []releaseEntry;if json.Unmarshal(data,&entries)!=nil{return nil,errUpdateTrust}
 version,tag:=chooseRelease(entries,current,previews)
 if tag==""{return nil,nil}
 raw,e:=updateBytes(ctx,downloadURL(tag,updateEnvelopeName),64*1024);if e!=nil{return nil,e}
 m,e:=verifyEnvelope(raw,version,tag,updatePin);if e!=nil{return nil,e};return &m,nil
}
func copyVerified(dst io.Writer,src io.Reader,f updateFile,progress func(int))error{
 if f.Size<=0||f.Size>maxUpdateSize||!digestPattern.MatchString(f.SHA){return errUpdateTrust}
 hash:=sha256.New();out:=io.MultiWriter(dst,hash);buf:=make([]byte,32768);var total int64;last:=-1
 for {
  n,e:=src.Read(buf)
  if n>0{
   total+=int64(n);if total>f.Size{return errUpdateTrust}
   if _,werr:=out.Write(buf[:n]);werr!=nil{return werr}
   pct:=int(total*100/f.Size);if pct!=last{progress(pct);last=pct}
  }
  if e==io.EOF{break};if e!=nil{return e}
 }
 if total!=f.Size||hex.EncodeToString(hash.Sum(nil))!=f.SHA{return errUpdateTrust};return nil
}
