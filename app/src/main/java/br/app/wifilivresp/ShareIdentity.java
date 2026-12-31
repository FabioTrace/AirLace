package br.app.wifilivresp;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;


final class ShareIdentity {
    private ShareIdentity(){}
    static int[] pixels(BitMatrix m){
        int[] p=new int[m.getWidth()*m.getHeight()];
        for(int y=0;y<m.getHeight();y++)for(int x=0;x<m.getWidth();x++)
            p[y*m.getWidth()+x]=m.get(x,y)?0xff000000:0xffffffff;
        return p;
    }
    static boolean goodPassword(String s){return s!=null && s.matches("[ -~]{8,63}") && !s.trim().isEmpty();}
    private static String escape(String s){
        return s.replace("\\","\\\\").replace(";","\\;").replace(",","\\,").replace(":","\\:").replace("\"","\\\"");
    }
    static String content(String ssid, String pass){
        return "WIFI:T:WPA;S:"+escape(ssid)+";P:"+escape(pass)+";;";
    }
    static BitMatrix qr(String ssid,String pass) throws WriterException{
        return new QRCodeWriter().encode(content(ssid,pass),BarcodeFormat.QR_CODE,360,360,
                java.util.Collections.singletonMap(com.google.zxing.EncodeHintType.CHARACTER_SET,"UTF-8"));
    }
}
