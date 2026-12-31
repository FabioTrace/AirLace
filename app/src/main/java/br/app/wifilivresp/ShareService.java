package br.app.wifilivresp;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Network;
import android.net.wifi.p2p.*;
import android.os.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;

public final class ShareService extends Service {
    static volatile ShareService live;
    static String last = "DIRECT-LK  ·  Ativa o monitoramento junto";
    static final int MAX = 9;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService engine = LinkCore.IO;
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private boolean closing, owned, creating, requested;
    private int band, tries, misses, bindMisses;
    private boolean gatewayReady;
    private final java.util.ArrayDeque<Long> newPeers=new java.util.ArrayDeque<>();
    private Network upstream;
    private volatile DatagramSocket socket;
    private String[] identity;
    private String summary = "";
    private boolean waiting, restarting;
    String address = "";
    private int generation;
    private String notified = "";

    @Override public IBinder onBind(Intent i) { return null; }
    @android.annotation.SuppressLint("MissingPermission")
    @Override public int onStartCommand(Intent i,int flags,int id) {
        if (i==null || "stop".equals(i.getAction())) { LinkCore.data(this).edit().putBoolean("auto_share",false).commit();finish("Compartilhamento encerrado."); return START_NOT_STICKY; }
        if (live==this)return START_NOT_STICKY;
        live=this;
        status("Preparando Wi-Fi Direct…");
        if (!LinkCore.loaded || !android.os.Process.is64Bit() || Build.VERSION.SDK_INT<29 ||
                ReceiveService.live!=null || !SettingsStore.enabled(this) || !LinkCore.data(this).getBoolean("auto_share",false)) {
            finish("Confirme o acesso no AirLace antes de compartilhar.");
            return START_NOT_STICKY;
        }
        try{identity=LinkCore.identity(this,"host");LinkCore.secret(this);}catch(RuntimeException invalid){finish("Não foi possível abrir a identidade do transmissor.");return START_NOT_STICKY;}
        band=LinkCore.data(this).getInt("band",0);
        manager=getSystemService(WifiP2pManager.class);
        try {
            if (manager==null) throw new IllegalStateException();
            channel=manager.initialize(this,getMainLooper(),()->finish("O Android encerrou o Wi-Fi Direct."));
            if (channel==null) throw new IllegalStateException();
            manager.requestGroupInfo(channel,group->{
                if (closing) return;
                if(group!=null){
                    // Resume only our own group after process death; never remove a foreign group.
                    if(group.isGroupOwner() && LinkCore.name(this).equals(group.getNetworkName())
                            && LinkCore.secret(this).equals(group.getPassphrase())){
                        owned=requested=true;group(group);return;
                    }
                    finish("Já existe outro grupo Wi-Fi Direct. Encerre-o antes de iniciar.");return;
                }
                if (AuthService.upstream==null) {
                    waiting=true;
                    status("Aguardando validação do Wi-Fi…");
                } else createGroup();
            });
            main.postDelayed(tick,1500);
        } catch (RuntimeException ex) {finish("Wi-Fi Direct indisponível. Verifique as permissões.");}
        return START_NOT_STICKY;
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void createGroup() {
        if (closing || Build.VERSION.SDK_INT<29 || !LinkCore.data(this).getBoolean("auto_share",false)) return;
        creating=true;
        requested=true;
        tries++;
        try {
            WifiP2pConfig config=new WifiP2pConfig.Builder().setNetworkName(LinkCore.name(this))
                    .setPassphrase(LinkCore.secret(this))
                    .setGroupOperatingBand(band==5 ? WifiP2pConfig.GROUP_OWNER_BAND_5GHZ :
                            band==2 ? WifiP2pConfig.GROUP_OWNER_BAND_2GHZ : WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
                    .build();
            manager.createGroup(channel,config,new WifiP2pManager.ActionListener(){
                @Override public void onSuccess() { creating=false; owned=true; }
                @Override public void onFailure(int why) {
                    creating=false;requested=false;
                    if (closing) return;
                    if (tries<3 && (why==WifiP2pManager.BUSY || band==0)) {
                        if (band==0 && why!=WifiP2pManager.BUSY) band=2;
                        creating=true;
                        main.postDelayed(ShareService.this::createGroup,1800);
                    } else finish("O Android recusou a banda ou o grupo. Tente Automático ou 2,4 GHz.");
                }
            });
        } catch(RuntimeException denied) {finish("Não foi possível criar o grupo. Confira Wi-Fi, localização e permissões.");}
    }

    private final Runnable tick=new Runnable() {
        @Override @android.annotation.SuppressLint("MissingPermission") public void run(){
            if (closing) return;
            if (!SettingsStore.enabled(ShareService.this) || !LinkCore.data(ShareService.this).getBoolean("auto_share",false)) {finish("Compartilhamento desligado.");return;}
            if (restarting) {main.postDelayed(this,1500);return;}
            if (waiting) {
                if (AuthService.upstream==null) {main.postDelayed(this,3000);return;}
                waiting=false;createGroup();
            }
            if (!address.isEmpty()) refresh();
            if (creating || !owned) {
                if (++misses>12) {finish("O Android não confirmou o grupo.");return;}
            } else {
                try {
                    manager.requestGroupInfo(channel,ShareService.this::group);
                } catch (RuntimeException e){finish("Perda de acesso ao Wi-Fi Direct.");return;}
            }
            main.postDelayed(this,address.isEmpty()&&bindMisses<8?1500L:5000L);
        }
    };

    @android.annotation.SuppressLint("MissingPermission")
    private void group(WifiP2pGroup group) {
        if (closing || !owned || restarting) return;
        if (group==null || !group.isGroupOwner()) {
            if (++misses<4) return;
            pauseGateway();
            if (!address.isEmpty() && tries<3 && AuthService.upstream!=null) {
                closeSocket();address="";owned=false;misses=0;
                status("Recriando a rede local…");createGroup();
            } else finish("O Wi-Fi Direct foi interrompido pelo Android.");
            return;
        }
        if (!LinkCore.name(this).equals(group.getNetworkName())) {
            owned=requested=false;finish("O grupo ativo pertence a outro aplicativo.");return;
        }
        misses=0;
        int mhz=Build.VERSION.SDK_INT>=29 ? group.getFrequency():0;
        summary=(mhz>0 ? mhz+" MHz" : "Frequência não informada")+" · "+group.getClientList().size()+" conectado(s)";
        if (address.isEmpty()) manager.requestConnectionInfo(channel,info->{
            if (closing || restarting || !owned || !address.isEmpty() || info==null || !info.groupFormed || !info.isGroupOwner
                    || !(info.groupOwnerAddress instanceof Inet4Address)) return;
            if(!LinkCore.data(this).getBoolean("auto_share",false))return;
            if(!listen(info.groupOwnerAddress,group.getInterface())){
                bindMisses++;
                status("Rede local criada. Aguardando interface Wi-Fi Direct…");
                if(bindMisses==1||bindMisses==8)DiagnosticLog.event(this,"SHARE_BIND","waiting_for_group_interface");
                return;
            }
            bindMisses=0;
            address=info.groupOwnerAddress.getHostAddress();
            refresh();
        });
    }

    boolean editable(){return !closing&&!creating&&!restarting&&(waiting||!address.isEmpty());}
    @android.annotation.SuppressLint("MissingPermission")
    void restartGroup(){
        if (!editable())return;
        band=LinkCore.data(this).getInt("band",0);
        if(waiting)return;
        status("Atualizando a rede…");
        restarting=true;owned=false;requested=false;
        address="";bindMisses=0;closeSocket();pauseGateway();
        try{
            manager.removeGroup(channel,new WifiP2pManager.ActionListener(){
                @Override public void onSuccess(){
                    if(closing)return;
                    restarting=false;creating=true;misses=0;tries=0;
                    main.postDelayed(ShareService.this::createGroup,750);
                }
                @Override public void onFailure(int reason){
                    finish("Desligue e ligue o Wi-Fi para aplicar a alteração.");
                }
            });
        }catch(RuntimeException e){finish("Reinicie o compartilhamento para aplicar.");}
    }
    String details(){return summary;}
    private int prefix(InetAddress local,String name){
        int observed=-1;
        try{
            NetworkInterface iface=name==null?null:NetworkInterface.getByName(name);
            if(iface==null)iface=NetworkInterface.getByInetAddress(local);
            if(iface!=null)for(InterfaceAddress ip:iface.getInterfaceAddresses())
                if(local.equals(ip.getAddress()))observed=ip.getNetworkPrefixLength();
        }catch(Exception ignored){}
        android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
        boolean conflict=true;
        try{
            if(cm!=null){
                android.net.LinkProperties uplink=AuthService.upstream==null?null:cm.getLinkProperties(AuthService.upstream);
                // Do not use the conventional fallback unless the upstream routes are known.
                if(uplink!=null){
                    conflict=false;
                    for(android.net.RouteInfo route:uplink.getRoutes())
                        if(!route.isDefaultRoute()&&route.getDestination().contains(local))conflict=true;
                }
                for(Network n:cm.getAllNetworks()){
                    android.net.LinkProperties lp=cm.getLinkProperties(n);
                    if(lp==null||name==null||!name.equals(lp.getInterfaceName()))continue;
                    for(android.net.LinkAddress a:lp.getLinkAddresses())
                        if(local.equals(a.getAddress()))observed=a.getPrefixLength();
                }
            }
        }catch(RuntimeException ignored){conflict=true;}
        return AutoLink.groupPrefix(observed,local,conflict);
    }
    private boolean listen(InetAddress local,String name){
        try {
            final int bits=prefix(local,name);
            if(bits<0)return false;
            DatagramSocket server=new DatagramSocket(new InetSocketAddress(local,LinkCore.DISCOVERY));
            socket=server;
            new Thread(()->{
                byte[] input=new byte[96];
                while(!server.isClosed()){
                    DatagramPacket packet=new DatagramPacket(input,input.length);
                    try {
                        server.receive(packet);
                        if(!AutoLink.localPeer(local,packet.getAddress(),bits))continue;
                        InetSocketAddress dest=(InetSocketAddress)packet.getSocketAddress();
                        String line=new String(input,0,packet.getLength(),StandardCharsets.US_ASCII);
                        if("LK4?".equals(line)){
                            byte[] ack=("LK4! "+identity[1]).getBytes(StandardCharsets.US_ASCII);
                            server.send(new DatagramPacket(ack,ack.length,dest));continue;
                        }
                        if("LK3?".equals(line)){
                            byte[] ack="LK3!".getBytes(StandardCharsets.US_ASCII);
                            server.send(new DatagramPacket(ack,ack.length,dest));continue;
                        }
                        boolean windows=line.startsWith("LK3W ");
                        if(!windows && !line.startsWith("LK2 "))continue;
                        String key=line.substring(windows?5:4);
                        if(!LinkCore.valid(key))continue;
                        main.post(()->reply(server,dest,key,windows));
                        Thread.sleep(60);
                    } catch(Exception e){
                        if(!server.isClosed())main.post(()->{
                            if(server==socket&&!closing){
                                closeSocket();address="";pauseGateway();
                                status("Reabrindo o pareamento local…");
                            }
                        });
                        break;
                    }
                }
            },"link-pair").start();
            return true;
        } catch(Exception ex){return false;}
    }
    private void reply(DatagramSocket server,InetSocketAddress dest,String pub,boolean windows) {
        if(closing || server!=socket || !gatewayReady || !LinkCore.data(this).getBoolean("auto_share",false))return;
        int n=find(pub);
        if(n<0){
            if(LinkCore.data(this).getStringSet("blocked",java.util.Collections.emptySet()).contains(pub))return;
            n=available();
            if(n<2)return;
            long now=SystemClock.elapsedRealtime();
            while(!newPeers.isEmpty()&&now-newPeers.peekFirst()>=60000)newPeers.removeFirst();
            if(newPeers.size()>=4)return;
            if(!approve(n,pub,(windows?"Windows ":"Android / TV ")+(n-1)))return;
            newPeers.addLast(now);
        }
        byte[] msg=("LK2 "+identity[1]+" "+n).getBytes(StandardCharsets.US_ASCII);
        engine.execute(()->{
            try{server.send(new DatagramPacket(msg,msg.length,dest));}catch(Exception ignored){}
        });
    }
    private int find(String key){
        for(int i=2;i<=MAX;i++) if(LinkCore.data(this).getString("peer"+i,"").equals(key))return i;
        return -1;
    }
    int available(){return find("");}
    boolean approve(int id,String key,String label){
        if(id<2||id>MAX||!LinkCore.valid(key))return false;
        if(!LinkCore.data(this).edit().putString("peer"+id,key).putString("label"+id,label).commit())return false;
        if(upstream!=null)engine.execute(()->{if(!LinkCore.peer(id,key))main.post(()->{pauseGateway();refresh();});});
        return true;
    }
    void remove(int i){
        SharedPreferences prefs=LinkCore.data(this);
        java.util.Set<String> blocked=new java.util.HashSet<>(prefs.getStringSet("blocked",java.util.Collections.emptySet()));
        String key=prefs.getString("peer"+i,"");
        if(!key.isEmpty())blocked.add(key);
        if(!prefs.edit().putStringSet("blocked",blocked).remove("peer"+i).remove("label"+i).commit()){finish("Não foi possível salvar a revogação.");return;}
        pauseGateway();refresh();
    }
    private void pauseGateway(){
        gatewayReady=false;
        if (upstream==null)return;
        upstream=null;generation++;
        engine.execute(LinkCore::stop);
    }
    static void changed(){
        ShareService s=live;
        if(s!=null)s.main.post(s::refresh);
    }
    private void refresh(){
        if (closing || address.isEmpty() || !LinkCore.data(this).getBoolean("auto_share",false))return;
        Network current=AuthService.upstream;
        if (current==null) {pauseGateway();status("Rede local ativa. Aguardando validação do Wi-Fi.");return;}
        if(current.equals(upstream))return;
        pauseGateway();
        upstream=current;
        int epoch=++generation;
        StringBuilder config=new StringBuilder();
        for(int i=2;i<=MAX;i++){
            String pub=LinkCore.data(this).getString("peer"+i,"");
            if(!pub.isEmpty()) config.append(i).append(':').append(pub).append(' ');
        }
        String local=address;
        engine.execute(()->{
            boolean ok=LinkCore.start(-1,current.getNetworkHandle(),local,identity[0],config.toString());
            main.post(()->{
                if(closing || epoch!=generation)return;
                if(ok){gatewayReady=true;status("Compartilhando pelo Wi-Fi validado");}
                else{
                    pauseGateway();
                    status("Falha ao iniciar o túnel. Tentando novamente…");
                    DiagnosticLog.event(this,"SHARE_TUNNEL","start_failed");
                }
            });
        });
    }
    private void status(String message){
        last=message;
        if (message.equals(notified)) return;
        notified=message;
        Notification n=ShareNotice.make(this,"sharing","Compartilhamento",message,ShareService.class);
        if(Build.VERSION.SDK_INT>=29) startForeground(4100,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(4100,n);
    }
    private void finish(String message){last=message;closing=true;stopSelf();}
    private void closeSocket(){DatagramSocket old=socket;socket=null;if(old!=null)old.close();}
    @Override public void onDestroy(){
        if(!closing && !SettingsStore.enabled(this))last="Monitoramento desligado.";
        closing=true;
        if(live==this)live=null;
        main.removeCallbacksAndMessages(null);
        closeSocket();
        pauseGateway();
        if(channel!=null){
            if(owned||requested)try{manager.removeGroup(channel,null);}catch(RuntimeException ignored){}
            if(Build.VERSION.SDK_INT>=27)channel.close();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
