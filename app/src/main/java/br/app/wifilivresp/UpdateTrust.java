package br.app.wifilivresp;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.regex.Pattern;

final class UpdateTrust {
    static final String PIN = "3c58862d8dbeb614f99d8db4121d5dd9d058635dff984a80f147ccfaad404b2a";
    static final String REPO = "https://github.com/FabioTrace/AirLace";
    static final String RELEASES = "https://api.github.com/repos/FabioTrace/AirLace/releases?per_page=30";
    static final String MANIFEST = "AirLace-update.json";
    static final long MAX_FILE = 128L * 1024 * 1024;
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})");

    static int compare(String a, String b) {
        if (a == null || b == null || !VERSION.matcher(a).matches() || !VERSION.matcher(b).matches())
            throw new IllegalArgumentException("invalid version");
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i=0;i<3;i++) {
            int c = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (c!=0) return c;
        }
        return 0;
    }

    static String tag(String version, boolean preview) {
        compare(version, version);
        return "airlace-v" + version + (preview ? "-preview" : "");
    }

    static String eligibleVersion(String tag,boolean draft,boolean preview,boolean previews,String current) {
        if(draft||(preview&&!previews)||tag==null||!tag.startsWith("airlace-v"))return null;
        String version=tag.substring(9);
        if(preview&&version.endsWith("-preview"))version=version.substring(0,version.length()-8);
        try{return tag.equals(tag(version,preview))&&compare(version,current)>0?version:null;}
        catch(IllegalArgumentException invalid){return null;}
    }

    static String asset(String tag, String name) {
        if (!tag.matches("airlace-v[0-9.]+(?:-preview)?") ||
                !name.matches("[A-Za-z0-9._-]{1,100}") || ".".equals(name) || "..".equals(name))
            throw new IllegalArgumentException("invalid asset");
        return REPO + "/releases/download/" + tag + "/" + name;
    }

    static boolean allowed(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo()!=null ||
                uri.getFragment()!=null || (uri.getPort()!=-1 && uri.getPort()!=443)) return false;
        String h=uri.getHost();
        return "api.github.com".equalsIgnoreCase(h) || "github.com".equalsIgnoreCase(h) ||
                "release-assets.githubusercontent.com".equalsIgnoreCase(h) ||
                "objects.githubusercontent.com".equalsIgnoreCase(h) ||
                "github-releases.githubusercontent.com".equalsIgnoreCase(h);
    }

    static String hex(byte[] bytes) {
        StringBuilder s=new StringBuilder(bytes.length*2);
        for (byte b:bytes) s.append(Character.forDigit((b & 255) >>> 4,16)).append(Character.forDigit(b & 15,16));
        return s.toString();
    }

    static String digest(byte[] bytes) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static byte[] verify(String payload, String signature, String certificate, String pin) throws Exception {
        byte[] cert=Base64.getDecoder().decode(certificate), data=Base64.getDecoder().decode(payload);
        byte[] sig=Base64.getDecoder().decode(signature);
        if (cert.length>8192 || data.length>24000 || sig.length>1024 || !digest(cert).equals(pin))
            throw new SecurityException("identity mismatch");
        X509Certificate x=(X509Certificate)CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(cert));
        Signature v=Signature.getInstance("SHA256withRSA");
        v.initVerify(x.getPublicKey()); v.update(data);
        if (!v.verify(sig)) throw new SecurityException("manifest signature mismatch");
        return data;
    }

    static String digest(InputStream in, long expected) throws Exception {
        if (expected<=0 || expected>MAX_FILE) throw new SecurityException("invalid length");
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] b=new byte[32768]; long total=0; int n;
        while ((n=in.read(b))!=-1) {
            total+=n; if(total>expected) throw new SecurityException("oversized file");
            md.update(b,0,n);
        }
        if(total!=expected) throw new SecurityException("incomplete file");
        return hex(md.digest());
    }
}
