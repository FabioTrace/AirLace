package br.app.wifilivresp;

import android.app.Notification;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public final class ReceiveService extends VpnService {
    static volatile ReceiveService live;
    static String last="Entre na rede DIRECT-LK do transmissor para receber internet.";
    private final Handler main=new Handler(Looper.getMainLooper());
    private ParcelFileDescriptor vpn;
    private String server;
    private int slot, epoch;
    private volatile int linkEpoch;
    private Network active;
    private long since;
    private volatile boolean closed;
    private String notified="";

    // Ask the gateway for its public identity before disclosing our public key.
    static String[] request(LinkCore.Wifi link,String pub,String trusted) throws Exception {
        byte[] bytes=("LK2 "+pub).getBytes(StandardCharsets.US_ASCII);
        try(DatagramSocket socket=new DatagramSocket()){
            link.network.bindSocket(socket);
            socket.connect(new InetSocketAddress(link.gateway,LinkCore.DISCOVERY));
            socket.setSoTimeout(1700);
            // Send no stable identity until the local gateway speaks our protocol.
            byte[] hello="LK4?".getBytes(StandardCharsets.US_ASCII);
            socket.send(new DatagramPacket(hello,hello.length));
            DatagramPacket ack=new DatagramPacket(new byte[80],80);
            socket.receive(ack);
            String intro=new String(ack.getData(),0,ack.getLength(),StandardCharsets.US_ASCII);
            if(!intro.startsWith("LK4! ")||!LinkCore.valid(intro.substring(5)))throw new IllegalArgumentException();
            String offered=intro.substring(5);
            if(!AutoLink.matches(trusted,offered))throw new SecurityException();
            socket.send(new DatagramPacket(bytes,bytes.length));
            DatagramPacket reply=new DatagramPacket(new byte[100],100);
            socket.receive(reply);
            String[] parts=new String(reply.getData(),0,reply.getLength(),StandardCharsets.US_ASCII).split(" ");
            if(parts.length==3 && parts[0].equals("LK2") && offered.equals(parts[1])
                    && parts[2].matches("[2-9]")) return parts;
            throw new IllegalArgumentException();
        }
    }

    static int epochOf(android.content.Context c){return LinkCore.data(c).getInt("receiver_epoch",0);}
    static boolean enabled(android.content.Context c){
        return LinkCore.data(c).getBoolean("auto_receive",false)&&!LinkCore.data(c).getBoolean("receiver_paused",false);
    }
    private boolean stillEnabled(){return !closed&&epoch==epochOf(this)&&enabled(this);}
    static void disable(android.content.Context c){
        if(!LinkCore.data(c).edit().putBoolean("auto_receive",false).putBoolean("receiver_paused",true)
                .putInt("receiver_epoch",epochOf(c)+1).commit())
            DiagnosticLog.event(c,"RECEIVER_STOP","persistence_failed");
        ReceiveService service=live;
        if(service!=null)service.finish("Recepção automática desligada.");
    }
    static void restore(android.content.Context c){
        if(!enabled(c)||ShareService.live!=null||live!=null)return;
        try{
            if(prepare(c)==null)c.startForegroundService(new Intent(c,ReceiveService.class));
        }catch(RuntimeException ignored){ }
    }
    private final android.net.ConnectivityManager.NetworkCallback changes=new android.net.ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network n){wake();}
        @Override public void onLinkPropertiesChanged(Network n,android.net.LinkProperties p){wake();}
        @Override public void onLost(Network n){
            if(n.equals(active))releaseLink();
            wake();
        }
    };
    private android.net.ConnectivityManager manager;
    private boolean busy,again;
    private int misses;
    private void wake(){
        if(closed)return;
        if(!stillEnabled()){finish("Recepção automática desligada.");return;}
        misses=0;
        if(busy){again=true;return;}
        schedule(150);
    }
    private void schedule(long delay){
        main.removeCallbacks(check);
        if(!closed)main.postDelayed(check,delay);
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null&&"stop".equals(intent.getAction())){
            disable(this);if(!closed)finish("Recepção automática desligada.");return START_NOT_STICKY;
        }
        if(live==this)return START_STICKY;
        live=this;
        epoch=epochOf(this);
        status("Preparando a conexão automática…");
        server=LinkCore.data(this).getString("trusted","");
        if(!enabled(this)||ShareService.live!=null
                || !LinkCore.loaded || !LinkCore.valid(server) || prepare(this)!=null){
            finish("Abra o AirLace para configurar a recepção.");return START_NOT_STICKY;
        }
        try{
            manager=getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkRequest request=new android.net.NetworkRequest.Builder()
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
            manager.registerNetworkCallback(request,changes,main);
            wake();
        }catch(RuntimeException error){finish("Verifique o Wi-Fi e reative a recepção.");return START_NOT_STICKY;}
        return START_STICKY;
    }

    private void releaseLink(){
        linkEpoch++;
        active=null;
        if(vpn!=null){
            try{vpn.close();}catch(Exception ignored){}
            vpn=null;
            LinkCore.IO.execute(LinkCore::stop);
        }
    }
    private boolean sameNetwork(LinkCore.Wifi original){
        LinkCore.Wifi current=LinkCore.wifi(this);
        return current!=null&&current.network.equals(original.network)&&current.gateway.equals(original.gateway);
    }
    private void begin(LinkCore.Wifi link,int id,String secret){
        if(!stillEnabled()){finish("Recepção automática desligada.");return;}
        try{
            if(prepare(this)!=null){disable(this);finish("Permita a VPN novamente.");return;}
            // Establish routes only after the local gateway and pinned identity match.
            Builder b=new Builder().setSession("AirLace").setMtu(1280)
                    .addAddress("10.78.0."+id,32)
                    .addRoute("0.0.0.0",0).addDnsServer("1.1.1.1").addDnsServer("9.9.9.9")
                    .setUnderlyingNetworks(new Network[]{link.network})
                    .addDisallowedApplication(getPackageName());
            vpn=b.establish();
            if(vpn==null)throw new IllegalStateException();
            if(!stillEnabled()){releaseLink();finish("Recepção automática desligada.");return;}
            final int ticket=++linkEpoch;
            int fd=vpn.dup().detachFd();
            active=link.network;
            slot=id;
            since=SystemClock.elapsedRealtime();
            LinkCore.data(this).edit().putInt("slot",slot).apply();
            status("Conectando à DIRECT-LK…");
            LinkCore.IO.execute(()->{
                if(!stillEnabled()||ticket!=linkEpoch){
                    // Ownership was not transferred to the native tunnel.
                    try{ParcelFileDescriptor.adoptFd(fd).close();}catch(Exception ignored){}
                    main.post(()->{if(!closed)complete(150);});
                    return;
                }
                boolean ok=LinkCore.start(fd,link.network.getNetworkHandle(),link.gateway.getHostAddress(),secret,server);
                main.post(()->{
                    if(closed)return;
                    if(!stillEnabled()){finish("Recepção automática desligada.");return;}
                    if(ticket!=linkEpoch){complete(150);return;}
                    if(!ok||!sameNetwork(link))releaseLink();
                    complete(ok?2000:5000);
                });
            });
        }catch(Exception e){releaseLink();finish("O Android não permitiu iniciar a VPN.");}
    }
    private void complete(int delay){
        busy=false;
        schedule(again?100:delay);
        again=false;
    }
    private final Runnable check=new Runnable(){
        @Override public void run(){
            if(closed||busy)return;
            if(!stillEnabled()){finish("Recepção automática desligada.");return;}
            LinkCore.Wifi link=LinkCore.wifi(ReceiveService.this);
            if(active!=null&&(link==null||!active.equals(link.network)))releaseLink();
            if(link==null){
                status("Automático · aguardando Wi-Fi");
                return; // The network callback wakes us when Wi-Fi comes back.
            }
            busy=true;
            if(active!=null){
                LinkCore.IO.execute(()->{
                    boolean alive=LinkCore.alive();
                    main.post(()->{
                        if(closed)return;
                        if(!stillEnabled()){finish("Recepção automática desligada.");return;}
                        if(active==null||!sameNetwork(link)){releaseLink();complete(200);return;}
                        if(alive){
                            since=SystemClock.elapsedRealtime();
                            status("Conectado · DIRECT-LK");
                        }else if(SystemClock.elapsedRealtime()-since>18000){
                            releaseLink();status("Reconectando…");
                        }
                        complete(alive?15000:3000);
                    });
                });
                return;
            }
            LinkCore.IO.execute(()->{
                try{
                    if(!stillEnabled())throw new IllegalStateException();
                    String[] keys=LinkCore.identity(ReceiveService.this,"receiver");
                    String[] reply=request(link,keys[1],server);
                    int assigned=Integer.parseInt(reply[2]);
                    main.post(()->{
                        if(closed)return;
                        if(!stillEnabled()){finish("Recepção automática desligada.");return;}
                        if(!sameNetwork(link)){complete(150);return;}
                        misses=0;
                        begin(link,assigned,keys[0]);
                    });
                }catch(Exception absent){
                    main.post(()->{
                        if(closed)return;
                        if(!stillEnabled()){finish("Recepção automática desligada.");return;}
                        status(absent instanceof SecurityException?"Outro transmissor · conexão ignorada":"Automático · aguardando DIRECT-LK");
                        complete(AutoLink.retry(++misses));
                    });
                }
            });
        }
    };
    private void status(String value){
        if(notified.equals(value))return;
        notified=last=value;
        Notification n=ShareNotice.make(this,"receiver","Receber internet",value,ReceiveService.class);
        if(Build.VERSION.SDK_INT>=34)startForeground(4101,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(4101,n);
    }
    private void finish(String reason){
        if(closed)return;
        closed=true;
        last=reason;
        main.removeCallbacksAndMessages(null);
        releaseLink();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }
    @Override public void onRevoke(){main.post(()->{disable(this);finish("VPN revogada pelo sistema.");});}
    @Override public void onDestroy(){
        closed=true;
        main.removeCallbacksAndMessages(null);
        if(live==this)live=null;
        if(manager!=null)try{manager.unregisterNetworkCallback(changes);}catch(RuntimeException ignored){}
        releaseLink();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
