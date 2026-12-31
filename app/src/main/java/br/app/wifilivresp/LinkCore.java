package br.app.wifilivresp;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiManager;
import android.util.Base64;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

final class LinkCore {
    private LinkCore() {}
    static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    static final int DISCOVERY = 51927;
    static final boolean loaded;
    static {
        boolean available = false;
        try { System.loadLibrary("linkkeep"); available = true; }
        catch (UnsatisfiedLinkError ignored) { }
        loaded = available;
    }
    static native String keys();
    static native boolean start(int fd, long network, String ip, String privateKey, String peerConfig);
    static native boolean peer(int slot, String publicKey);
    static native boolean alive();
    static native void stop();

    static SharedPreferences data(Context c) {
        return c.getSharedPreferences("local_links", Context.MODE_PRIVATE);
    }
    static synchronized String[] identity(Context c, String role) {
        String pair = SecureStore.read(data(c), "links", role, "");
        if (pair.isEmpty()) {
            pair = keys();
            if (pair.length() != 89) throw new IllegalStateException("Chave indisponível");
            if (!SecureStore.put(data(c), "links", role, pair)) throw new IllegalStateException("Não foi possível proteger a chave");
        }
        return pair.split(" ");
    }
    static synchronized String secret(Context c) {
        String pass = SecureStore.read(data(c), "links", "pass", "");
        if (pass.isEmpty()) {
            String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
            SecureRandom random = new SecureRandom();
            StringBuilder entry = new StringBuilder();
            for (int i=0; i<16; i++) entry.append(alphabet.charAt(random.nextInt(alphabet.length())));
            pass = entry.toString();
            if (!setSecret(c, pass)) throw new IllegalStateException("Não foi possível proteger a senha");
        }
        return pass;
    }
    static boolean setSecret(Context c,String value) { return SecureStore.put(data(c),"links","pass",value); }
    static String name(Context c) {return "DIRECT-LK";}
    static String bandTitle(Context c) {
        int band=data(c).getInt("band",0);
        return band==2?"2,4 GHz":band==5?"5 GHz":"Automático";
    }
    static boolean valid(String key) {
        if (!key.matches("[A-Za-z0-9+/]{43}=")) return false;
        byte[] raw = Base64.decode(key, Base64.NO_WRAP);
        int flag = 0;
        for (byte part : raw) flag |= part;
        return flag != 0 && Base64.encodeToString(raw,Base64.NO_WRAP).equals(key);
    }
    static String code(String server, String client) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(
                    (server + "|" + client).getBytes(StandardCharsets.US_ASCII));
            return String.format(Locale.ROOT,"%02X%02X-%02X%02X-%02X%02X",
                    hash[0],hash[1],hash[2],hash[3],hash[4],hash[5]);
        } catch (Exception unavailable) { throw new IllegalStateException(unavailable); }
    }
    static String profile(String ip, String server, int slot, String privateKey) {
        return "[Interface]\nPrivateKey = "+privateKey+"\nAddress = 10.78.0."+slot+"/32\n"
                +"DNS = 1.1.1.1, 9.9.9.9\nMTU = 1280\n\n[Peer]\nPublicKey = "+server
                +"\nEndpoint = "+ip+":51928\nAllowedIPs = 0.0.0.0/0\nPersistentKeepalive = 20\n";
    }

    static final class Wifi {
        final Network network;
        final InetAddress gateway;
        Wifi(Network n, InetAddress ip) { network=n; gateway=ip; }
    }

    static Wifi wifi(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities cap=cm.getNetworkCapabilities(n);
            if (cap==null || !cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties lp=cm.getLinkProperties(n);
            if (lp==null) continue;
            for (RouteInfo r:lp.getRoutes()) {
                InetAddress ip=r.getGateway();
                if (r.isDefaultRoute() && ip instanceof Inet4Address && ip.isSiteLocalAddress())
                    return new Wifi(n, ip);
            }
            // Some local-only groups advertise DHCP without a default route.
            // Only try a DHCP server that belongs to this Wi-Fi link.
            try {
                WifiManager wm=(WifiManager)c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                android.net.DhcpInfo lease=wm==null?null:wm.getDhcpInfo();
                if(lease==null)continue;
                int a=lease.serverAddress;
                InetAddress server=InetAddress.getByAddress(new byte[]{
                        (byte)a,(byte)(a>>>8),(byte)(a>>>16),(byte)(a>>>24)});
                for (RouteInfo route:lp.getRoutes())
                    if(!route.isDefaultRoute() && route.getDestination().contains(server)
                            && server.isSiteLocalAddress())return new Wifi(n,server);
            } catch(Exception ignored) { }
        }
        return null;
    }
}
