package br.app.wifilivresp;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

public class UpdateTrustTest {
    @Test public void previewsByDefaultAndNumericOrder() {
        assertEquals("2.4.10",UpdateTrust.eligibleVersion("airlace-v2.4.10-preview",false,true,true,"2.4.9"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v2.4.10-preview",false,true,false,"2.4.9"));
        assertEquals("2.4.10",UpdateTrust.eligibleVersion("airlace-v2.4.10",false,false,false,"2.4.9"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v2.4.10-preview",true,true,true,"2.4.9"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v2.4.9-preview",false,true,true,"2.4.10"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v2.4.10-preview",false,true,true,"2.4.10"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v2.4.10-preview",false,false,true,"2.4.9"));
        assertNull(UpdateTrust.eligibleVersion("linkkeep-v3.0.0-preview",false,true,true,"2.4.9"));
        assertNull(UpdateTrust.eligibleVersion("airlace-v02.4.10-preview",false,true,true,"2.4.9"));
        assertEquals("3.0.0",UpdateTrust.eligibleVersion("airlace-v3.0.0-preview",false,true,true,"2.999.999"));
    }
    @Test public void redirectRestrictions() throws Exception {
        assertTrue(UpdateTrust.allowed(new URI("https://github.com/FabioTrace/AirLace/releases")));
        assertTrue(UpdateTrust.allowed(new URI("https://release-assets.githubusercontent.com/file?x=y")));
        for(String s:new String[]{"http://github.com","https://github.com:8443","https://github.com@other.invalid",
                "https://github.com.other.invalid","https://other.invalid","https://github.com/#fragment"})
            assertFalse(s,UpdateTrust.allowed(new URI(s)));
    }
    @Test public void digestAndLengths() throws Exception {
        byte[] b="abc".getBytes(StandardCharsets.UTF_8);
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",UpdateTrust.digest(b));
        assertEquals(UpdateTrust.digest(b),UpdateTrust.digest(new ByteArrayInputStream(b),3));
        try{UpdateTrust.digest(new ByteArrayInputStream(b),2);fail("oversized");}catch(SecurityException expected){}
        try{UpdateTrust.digest(new ByteArrayInputStream(b),4);fail("truncated");}catch(SecurityException expected){}
        try{UpdateTrust.compare("2.04.2","2.4.1");fail("noncanonical version");}catch(IllegalArgumentException expected){}
    }
}
