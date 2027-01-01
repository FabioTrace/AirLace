package br.app.wifilivresp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** Verify the exact CI output with the Java verifier shipped in the APK. */
public final class VerifyUpdateEnvelope {
    public static void main(String[] args) throws Exception {
        String payload=Files.readString(Path.of(args[0],"payload")).trim();
        String signature=Files.readString(Path.of(args[0],"signature")).trim();
        String certificate=Files.readString(Path.of(args[0],"certificate")).trim();
        byte[] valid=UpdateTrust.verify(payload,signature,certificate,UpdateTrust.PIN);
        if(valid.length==0)throw new AssertionError("empty signed data");
        valid[0]^=1;
        try{
            UpdateTrust.verify(Base64.getEncoder().encodeToString(valid),signature,certificate,UpdateTrust.PIN);
            throw new AssertionError("tampered payload accepted");
        }catch(SecurityException expected){}
        try{
            UpdateTrust.verify(payload,signature,certificate,"0".repeat(64));
            throw new AssertionError("wrong identity accepted");
        }catch(SecurityException expected){}
        System.out.println("Android verifier accepted official envelope and rejected tampering");
    }
}
