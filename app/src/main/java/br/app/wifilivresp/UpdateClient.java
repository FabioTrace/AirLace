package br.app.wifilivresp;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;

final class UpdateClient {
    private static final int MAX_CATALOG=1024*1024, MAX_ENVELOPE=64*1024;
    static final class Candidate {
        final String version, tag, name, hash, notes; final int code; final long size;
        Candidate(String version,String tag,int code,String name,long size,String hash,String notes){
            this.version=version;this.tag=tag;this.code=code;this.name=name;this.size=size;this.hash=hash;this.notes=notes;
        }
    }
    interface Progress { void changed(int percent); }
    static final class Cancelled extends java.io.IOException {}
    private static void check(AtomicBoolean cancel) throws Cancelled {
        if (cancel.get() || Thread.currentThread().isInterrupted()) throw new Cancelled();
    }

    private static HttpsURLConnection connect(String url, AtomicBoolean cancel) throws Exception {
        URI uri=new URI(url);
        for(int i=0;i<6;i++){
            check(cancel);
            if(!UpdateTrust.allowed(uri)) throw new SecurityException("invalid redirect");
            HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(10000); c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent","AirLace-Updater"); c.setRequestProperty("Accept","application/octet-stream");
            if("api.github.com".equalsIgnoreCase(uri.getHost())) c.setRequestProperty("Accept","application/vnd.github+json");
            int code;
            try {code=c.getResponseCode();}catch(Exception e){c.disconnect();throw e;}
            if(code==301||code==302||code==303||code==307||code==308){
                String loc=c.getHeaderField("Location"); c.disconnect();
                if(loc==null) throw new java.io.IOException("missing redirect");
                uri=uri.resolve(loc);continue;
            }
            if(code!=HttpURLConnection.HTTP_OK){c.disconnect();throw new java.io.IOException("HTTP "+code);}
            return c;
        }
        throw new java.io.IOException("too many redirects");
    }
    private static String read(String url,int max,AtomicBoolean cancel) throws Exception{
        HttpsURLConnection c=connect(url,cancel);
        try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;long deadline=android.os.SystemClock.elapsedRealtime()+30000;
            while((n=in.read(buf))!=-1){
                check(cancel);
                if(out.size()+n>max || android.os.SystemClock.elapsedRealtime()>deadline) throw new java.io.IOException("response limit");
                out.write(buf,0,n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }finally{c.disconnect();}
    }
    static Candidate find(Context context,boolean previews,AtomicBoolean cancel)throws Exception{
        PackageInfo installed=context.getPackageManager().getPackageInfo(context.getPackageName(),0);
        String current=installed.versionName;
        long currentCode=versionCode(installed);
        JSONArray releases=new JSONArray(read(UpdateTrust.RELEASES,MAX_CATALOG,cancel));
        String bestVersion=current,bestTag=null;
        for(int i=0;i<releases.length();i++){
            JSONObject release=releases.optJSONObject(i);
            if(release==null)continue;
            String tag=release.optString("tag_name");
            String version=UpdateTrust.eligibleVersion(tag,release.optBoolean("draft",true),
                    release.optBoolean("prerelease",false),previews,bestVersion);
            if(version==null)continue;
            // Select the newest eligible published tag. Never fall back from an invalid newer signature.
            bestVersion=version;bestTag=tag;
        }
        if(bestTag==null)return null;
        JSONObject envelope=new JSONObject(read(UpdateTrust.asset(bestTag,UpdateTrust.MANIFEST),MAX_ENVELOPE,cancel));
        JSONObject m=new JSONObject(new String(UpdateTrust.verify(envelope.getString("payload"),envelope.getString("signature"),
                envelope.getString("certificate"),UpdateTrust.PIN),StandardCharsets.UTF_8));
        int code=m.getInt("versionCode");
        if(m.getInt("schema")!=1||!m.getString("tag").equals(bestTag)||!m.getString("version").equals(bestVersion)
                ||code<=currentCode)throw new SecurityException("release version mismatch");
        String name="AirLace-v"+bestVersion+"-release.apk";
        JSONObject file=m.getJSONObject("files").getJSONObject(name);
        long size=file.getLong("size");String hash=file.getString("sha256");
        if(size<=0||size>UpdateTrust.MAX_FILE||!hash.matches("[a-f0-9]{64}"))throw new SecurityException("invalid file metadata");
        String notes=m.optString("notes","");
        return new Candidate(bestVersion,bestTag,code,name,size,hash,notes.length()>8000?notes.substring(0,8000):notes);
    }

    static File directory(Context c)throws java.io.IOException {
        File dir=new File(c.getCacheDir(),"updates");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException("cache unavailable");
        return dir;
    }
    static File download(Context c,Candidate item,AtomicBoolean cancel,Progress progress)throws Exception{
        File dir=directory(c),out=new File(dir,UUID.randomUUID().toString()+".apk");
        // Old installer grants may still be active. Keep recent complete files, remove stale cache only.
        File[] old=dir.listFiles();
        if(old!=null)for(File f:old)if(f.getName().matches("[a-f0-9-]{36}\\.apk")&&
                System.currentTimeMillis()-f.lastModified()>48*3600000L)f.delete();
        HttpsURLConnection conn=connect(UpdateTrust.asset(item.tag,item.name),cancel);
        boolean valid=false;
        try{
            long reported=conn.getContentLengthLong();
            if(reported>=0&&reported!=item.size)throw new SecurityException("length mismatch");
            long count=0,deadline=android.os.SystemClock.elapsedRealtime()+180000;int last=-1,n;
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(InputStream in=conn.getInputStream();FileOutputStream dst=new FileOutputStream(out)){
                byte[] buffer=new byte[32768];
                while((n=in.read(buffer))!=-1){
                    check(cancel);count+=n;
                    if(count>item.size||android.os.SystemClock.elapsedRealtime()>deadline)throw new java.io.IOException("download limit");
                    hash.update(buffer,0,n);dst.write(buffer,0,n);
                    int percent=(int)(count*100/item.size);
                    if(percent!=last){last=percent;progress.changed(percent);}
                }
                dst.getFD().sync();
            }
            check(cancel);
            if(count!=item.size||!item.hash.equals(UpdateTrust.hex(hash.digest())))throw new SecurityException("file digest mismatch");
            verifyApk(c,out,item);
            check(cancel);valid=true;return out;
        }finally{conn.disconnect();if(!valid)out.delete();}
    }
    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo p){
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }
    @SuppressWarnings("deprecation")
    static void verifyApk(Context c,File file,Candidate item)throws Exception{
        PackageManager pm=c.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        PackageInfo old=pm.getPackageInfo(c.getPackageName(),flags);
        PackageInfo apk=pm.getPackageArchiveInfo(file.getAbsolutePath(),flags);
        if(!"br.app.linkkeep".equals(c.getPackageName())||apk==null||!c.getPackageName().equals(apk.packageName)||
                !item.version.equals(apk.versionName)||versionCode(apk)!=item.code||versionCode(apk)<=versionCode(old)||
                apk.applicationInfo==null||(apk.applicationInfo.flags&ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            throw new SecurityException("APK package or version mismatch");
        Signature[] a=Build.VERSION.SDK_INT>=28?(apk.signingInfo==null?null:apk.signingInfo.getApkContentsSigners()):apk.signatures;
        Signature[] b=Build.VERSION.SDK_INT>=28?(old.signingInfo==null?null:old.signingInfo.getApkContentsSigners()):old.signatures;
        if(a==null||b==null||a.length!=1||b.length!=1||
                !UpdateTrust.PIN.equals(UpdateTrust.digest(a[0].toByteArray()))||
                !UpdateTrust.PIN.equals(UpdateTrust.digest(b[0].toByteArray())))
            throw new SecurityException("APK certificate mismatch");
    }
}
