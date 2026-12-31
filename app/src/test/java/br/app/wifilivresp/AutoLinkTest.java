package br.app.wifilivresp;

import java.net.InetAddress;
import org.junit.Test;
import static org.junit.Assert.*;

public class AutoLinkTest {
    @Test public void trustFirstAndPin(){
        assertTrue(AutoLink.matches("","first"));
        assertTrue(AutoLink.matches("first","first"));
        assertFalse(AutoLink.matches("first","other"));
        assertFalse(AutoLink.matches("",""));
        assertFalse(AutoLink.matches("first",null));
    }
    @Test public void onlyGroupClients() throws Exception {
        InetAddress host=InetAddress.getByName("192.168.49.1");
        assertTrue(AutoLink.localPeer(host,InetAddress.getByName("192.168.49.7"),24));
        assertFalse(AutoLink.localPeer(host,host,24));
        assertFalse(AutoLink.localPeer(host,InetAddress.getByName("192.168.50.7"),24));
        assertFalse(AutoLink.localPeer(host,InetAddress.getByName("192.168.49.7"),30));
        assertFalse(AutoLink.localPeer(host,InetAddress.getLoopbackAddress(),0));
    }
    @Test public void groupPrefixFallbackIsNarrow() throws Exception{
        InetAddress standard=InetAddress.getByName("192.168.49.1");
        assertEquals(24,AutoLink.groupPrefix(-1,standard,false));
        assertEquals(-1,AutoLink.groupPrefix(-1,standard,true));
        assertEquals(-1,AutoLink.groupPrefix(-1,InetAddress.getByName("192.168.50.1"),false));
        assertEquals(-1,AutoLink.groupPrefix(31,standard,false));
        assertEquals(25,AutoLink.groupPrefix(25,standard,false));
    }
    @Test public void slowIdleRetries(){
        assertEquals(2000,AutoLink.retry(1));
        assertEquals(8000,AutoLink.retry(3));
        assertEquals(60000,AutoLink.retry(10));
    }
}
