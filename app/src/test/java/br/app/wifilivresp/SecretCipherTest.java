package br.app.wifilivresp;
import org.junit.Test;
import static org.junit.Assert.*;
import javax.crypto.spec.SecretKeySpec;
public class SecretCipherTest {
    @Test public void authenticatedRoundTripAndUniqueIv() throws Exception {
        SecretKeySpec key=new SecretKeySpec(new byte[32],"AES");
        String a=SecretCipher.seal(key,"profiles:test","value"), b=SecretCipher.seal(key,"profiles:test","value");
        assertNotEquals(a,b);assertEquals("value",SecretCipher.open(key,"profiles:test",a));
        try {SecretCipher.open(key,"profiles:other",a);fail();}catch(java.security.GeneralSecurityException expected){}
        String[] parts=a.split(":");byte[] body=java.util.Base64.getDecoder().decode(parts[2]);body[0]^=1;
        try {SecretCipher.open(key,"profiles:test",parts[0]+":"+parts[1]+":"+java.util.Base64.getEncoder().encodeToString(body));fail();}
        catch(java.security.GeneralSecurityException expected){}
    }
}
