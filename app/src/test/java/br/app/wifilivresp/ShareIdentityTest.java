package br.app.wifilivresp;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.client.result.ResultParser;
import com.google.zxing.client.result.WifiParsedResult;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import org.junit.Test;
import static org.junit.Assert.*;

public class ShareIdentityTest {
    @Test public void passwords(){
        assertFalse(ShareIdentity.goodPassword("1234567"));
        assertFalse(ShareIdentity.goodPassword("        "));
        assertFalse(ShareIdentity.goodPassword("senhacomç"));
        assertFalse(ShareIdentity.goodPassword("x".repeat(64)));
        assertTrue(ShareIdentity.goodPassword("12345678"));
        assertTrue(ShareIdentity.goodPassword("z".repeat(63)));
    }
    @Test public void decodeWifiQr() throws Exception {
        for(String pass:new String[]{"a,b;c:d\\e\"fg","12345678","z".repeat(63)}){
            BitMatrix m=ShareIdentity.qr("DIRECT-LK",pass);
            RGBLuminanceSource image=new RGBLuminanceSource(m.getWidth(),m.getHeight(),ShareIdentity.pixels(m));
            WifiParsedResult wifi=(WifiParsedResult)ResultParser.parseResult(new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(image))));
            assertEquals("DIRECT-LK",wifi.getSsid());
            assertEquals(pass,wifi.getPassword());
            assertEquals("WPA",wifi.getNetworkEncryption());
        }
    }
}
