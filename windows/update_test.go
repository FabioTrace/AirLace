package main

import (
 "bytes"
 "crypto"
 "crypto/rand"
 "crypto/rsa"
 "crypto/sha256"
 "crypto/x509"
 "encoding/base64"
 "encoding/hex"
 "encoding/json"
 "io"
 "math/big"
 "net/url"
 "os"
 "path/filepath"
 "strconv"
 "testing"
 "time"
)
func TestUpdateSelection(t *testing.T){
 list:=[]releaseEntry{{"airlace-v2.4.10-preview",false,true},{"airlace-v2.4.9",false,false},{"airlace-v9.0.0-preview",true,true},{"bad",false,false}}
 v,_:=chooseRelease(list,"2.4.2",true);if v!="2.4.10"{t.Fatal(v)}
 v,_=chooseRelease(list,"2.4.2",false);if v!="2.4.9"{t.Fatal(v)}
 v,_=chooseRelease(list,"3.0.0",true);if v!=""{t.Fatal("downgrade")}
 for _,s:=range []string{"https://evil.invalid","http://github.com","https://github.com@evil.invalid","https://github.com:8443","https://github.com.evil.invalid"}{
  u,_:=url.Parse(s);if allowedUpdateURL(u){t.Fatal(s)}
 }
}
func TestUpdateSignatureAndFile(t *testing.T){
 key,e:=rsa.GenerateKey(rand.Reader,2048);if e!=nil{t.Fatal(e)}
 now:=time.Now();cert:=&x509.Certificate{SerialNumber:big.NewInt(1),NotBefore:now,NotAfter:now.Add(time.Hour)}
 der,e:=x509.CreateCertificate(rand.Reader,cert,cert,&key.PublicKey,key);if e!=nil{t.Fatal(e)}
 body:=[]byte("fixture");h:=sha256.Sum256(body)
 m:=updateManifest{Schema:1,Tag:"airlace-v2.4.3-preview",Version:"2.4.3",VersionCode:20,Files:map[string]updateFile{updateExe:{int64(len(body)),hex.EncodeToString(h[:])}}}
 raw,_:=json.Marshal(m);digest:=sha256.Sum256(raw);signature,e:=rsa.SignPKCS1v15(rand.Reader,key,crypto.SHA256,digest[:]);if e!=nil{t.Fatal(e)}
 env:=updateEnvelope{base64.StdEncoding.EncodeToString(raw),base64.StdEncoding.EncodeToString(signature),base64.StdEncoding.EncodeToString(der)}
 envelope,_:=json.Marshal(env);pin:=sha256.Sum256(der)
 if _,e=verifyEnvelope(envelope,m.Version,m.Tag,hex.EncodeToString(pin[:]));e!=nil{t.Fatal(e)}
 if _,e=verifyEnvelope(envelope,"2.4.4","airlace-v2.4.4-preview",hex.EncodeToString(pin[:]));e==nil{t.Fatal("wrong version")}
 if _,e=verifyEnvelope(envelope,m.Version,m.Tag,updatePin);e==nil{t.Fatal("wrong pin")}
 raw[2]^=1;env.Payload=base64.StdEncoding.EncodeToString(raw);tampered,_:=json.Marshal(env)
 if _,e=verifyEnvelope(tampered,m.Version,m.Tag,hex.EncodeToString(pin[:]));e==nil{t.Fatal("tampered manifest")}
 var out bytes.Buffer;if e=copyVerified(&out,bytes.NewReader(body),m.Files[updateExe],func(int){});e!=nil{t.Fatal(e)}
 if e=copyVerified(&out,bytes.NewReader([]byte("forged!")),m.Files[updateExe],func(int){});e==nil{t.Fatal("tampered file")}
 if e=copyVerified(&out,bytes.NewReader(body[:3]),m.Files[updateExe],func(int){});e==nil{t.Fatal("truncated file")}
}

func TestOfficialEnvelope(t *testing.T){
 dir:=os.Getenv("AIRLACE_RELEASE_DIR");if dir==""{t.Skip("production envelope checked by signing job")}
 version:=os.Getenv("AIRLACE_RELEASE_VERSION")
 code,e:=strconv.Atoi(os.Getenv("AIRLACE_RELEASE_CODE"));if e!=nil{t.Fatal(e)}
 raw,e:=os.ReadFile(filepath.Join(dir,updateEnvelopeName));if e!=nil{t.Fatal(e)}
 tag:=updateTag(version,true)
 m,e:=verifyEnvelope(raw,version,tag,updatePin);if e!=nil{t.Fatal(e)}
 if m.VersionCode!=code||len(m.Files)!=2{t.Fatal("metadata mismatch")}
 for _,name:=range []string{updateExe,"AirLace-v"+version+"-release.apk"}{
  expected,ok:=m.Files[name];if !ok{t.Fatal("missing artifact",name)}
  in,e:=os.Open(filepath.Join(dir,name));if e!=nil{t.Fatal(e)}
  e=copyVerified(io.Discard,in,expected,func(int){});in.Close();if e!=nil{t.Fatal(name,e)}
 }
 t.Log("Windows verifier accepted official envelope and both verified binaries")
}
