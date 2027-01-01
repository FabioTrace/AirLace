package br.app.wifilivresp;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.net.VpnService;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LinkActivity extends Activity {
    private static final int BG=0xff0b1320, SURFACE=0xff142031, TEXT=0xfff4f8ff,
            DIM=0xffa5bacf, GREEN=0xff26ddc3, BLUE=0xff245870;
    private static final int ACCESS=301, VPN=302, EXPORT=303;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService discovery=Executors.newSingleThreadExecutor();
    private TextView state, network, receivers, hint;
    private LinearLayout hostPanel, receivePanel, actions;
    private Button start, changeBand, revoke, win, search, connect, hostTab, guestTab;
    private boolean tv, receiving, looking, busy, visible;
    private int band, slot, scanEpoch, vpnEpoch=-1;
    private long discoveryEnd;
    private String server="", receiverMessage="";
    private int dp(int px){return Math.round(px*getResources().getDisplayMetrics().density);}
    static boolean television(Context c){
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)==Configuration.UI_MODE_TYPE_TELEVISION
                || c.getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")
                || Build.MODEL.startsWith("AFT");
    }
    private Button updatesButton;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        tv=television(this);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(tv?64:18),dp(tv?24:16),dp(tv?64:18),dp(28));
        scroll.addView(root);
        setContentView(scroll);
        label(root,tv?"AirLace   /   Fire TV":getIntent().getBooleanExtra("advanced",false)?"Aparelhos e opções":"Receber internet",24,TEXT);
        label(root,tv?"Receba internet pelo Wi-Fi do transmissor":"Wi-Fi Direct  ·  WireGuard  ·  IPv4",13,DIM);
        if(!LinkCore.loaded){label(root,"Esta prévia exige um aparelho ARM.",16,TEXT);return;}
        boolean canHost=getIntent().getBooleanExtra("advanced",false) && !tv && Build.VERSION.SDK_INT>=29 && android.os.Process.is64Bit()
                && getSystemService(WifiP2pManager.class)!=null;
        LinearLayout tabs=row(root);
        hostTab=button(tabs,"Compartilhar",v->select(false));
        guestTab=button(tabs,"Receber",v->select(true));
        if(!canHost)tabs.setVisibility(View.GONE);
        state=label(root,"",16,GREEN);
        hostPanel=box(root);
        LinearLayout header=row(hostPanel);
        band=LinkCore.data(this).getInt("band",0);
        changeBand=button(header,LinkCore.bandTitle(this),v->bands());
        start=button(header,"Iniciar",v->startOrStop());
        network=label(hostPanel,"",15,TEXT);
        hint=label(hostPanel,"",13,DIM);
        actions=row(hostPanel);
        win=button(actions,"Exportar .conf",v->windows());
        receivers=label(hostPanel,"",13,DIM);
        revoke=button(hostPanel,"Gerenciar acessos",v->manage());
        receivePanel=box(root);
        label(receivePanel,tv?"Entre na rede DIRECT-LK do celular. Se o Fire TV indicar que não há internet, mantenha a conexão.":"Entre na rede DIRECT-LK. Você pode usar a câmera do celular para ler o QR de Wi-Fi do transmissor.",15,TEXT);
        LinearLayout client=row(receivePanel);
        Button wifi=button(client,"Abrir Wi-Fi",v->wifi());
        search=button(client,"Trocar transmissor",v->new AlertDialog.Builder(this)
            .setMessage("Esquecer o transmissor salvo e configurar a rede atual?")
            .setNegativeButton("Cancelar",null).setPositiveButton("Trocar",(d,w)->{
                ReceiveService.disable(this);
                LinkCore.data(this).edit().remove("trusted").remove("slot").commit();scan();
            }).show());
        connect=button(receivePanel,"Conectar",v->connect());
        label(receivePanel,"Permita a VPN local uma vez. A conexão volta sozinha e pausa em outras redes. Outra VPN pode interromper a recepção.",13,DIM);
        updatesButton=button(root,"Atualizações",v->startActivity(new Intent(this,UpdateActivity.class)));
        if(!tv)button(root,"Voltar ao painel",v->finish());
        select(!canHost || ReceiveService.live!=null || (ShareService.live==null && !SettingsStore.enabled(this) && !tv &&
                LinkCore.data(this).contains("trusted")));
        if(tv)wifi.requestFocus();
        if(receiving && ReceiveService.live==null){
            if(LinkCore.data(this).getBoolean("auto_receive",false) && VpnService.prepare(this)==null)
                ReceiveService.restore(this);
            else if(!LinkCore.data(this).getBoolean("receiver_paused",false))scan();
        }
        if(!receiving && getIntent().getBooleanExtra("manage",false))manage();
    }

    private void select(boolean client){
        receiving=client;
        if(!client)looking=false;
        else if(visible && ReceiveService.live==null && !LinkCore.data(this).getBoolean("receiver_paused",false))scan();
        hostPanel.setVisibility(client?View.GONE:View.VISIBLE);
        receivePanel.setVisibility(client?View.VISIBLE:View.GONE);
        hostTab.setTextColor(!client?GREEN:TEXT);
        guestTab.setTextColor(client?GREEN:TEXT);
        render();
    }
    private void bands(){
        String[] names={"Automático","2,4 GHz","5 GHz"};
        new AlertDialog.Builder(this).setTitle("Banda do Wi-Fi Direct")
                .setItems(names,(d,i)->{band=i==1?2:i==2?5:0;LinkCore.data(this).edit().putInt("band",band).apply();changeBand.setText(names[i]);}).show();
    }
    private void startOrStop(){
        if(ShareService.live!=null){
            LinkCore.data(this).edit().putBoolean("auto_share",false).commit();
            ShareService.last="Compartilhamento desligado.";
            stopService(new Intent(this,ShareService.class));
            return;
        }
        if(ReceiveService.live!=null){message("Desligue o receptor primeiro.");return;}
        if(!SettingsStore.enabled(this)){message("No painel, ative o monitoramento.");return;}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.NEARBY_WIFI_DEVICES},ACCESS);return;
        }
        try{
            if(!LinkCore.data(this).edit().putBoolean("auto_share",true).commit())throw new IllegalStateException();
            startForegroundService(new Intent(this,ShareService.class).putExtra("band",band));
        }catch(RuntimeException e){LinkCore.data(this).edit().putBoolean("auto_share",false).commit();message("Confira as permissões e o Wi-Fi.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results){
        super.onRequestPermissionsResult(request,names,results);
        if(request==ACCESS && results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED)startOrStop();
    }
    private void wifi(){
        try{startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));}
        catch(RuntimeException e){
            try{startActivity(new Intent(Settings.ACTION_SETTINGS));}
            catch(RuntimeException ignored){message("Abra os ajustes de rede do aparelho.");}
        }
    }
    private void manage(){
        ShareService s=ShareService.live;
        if(s==null)return;
        java.util.ArrayList<String> rows=new java.util.ArrayList<>();
        java.util.ArrayList<Integer> ids=new java.util.ArrayList<>();
        for(int i=2;i<=ShareService.MAX;i++){
            String peer=LinkCore.data(this).getString("peer"+i,"");
            if(!peer.isEmpty()){
                ids.add(i);
                rows.add(LinkCore.data(this).getString("label"+i,"Aparelho "+(i-1)));
            }
        }
        if(rows.isEmpty()){message("Nenhum aparelho cadastrado ainda.");return;}
        new AlertDialog.Builder(this).setTitle("Aparelhos")
                .setItems(rows.toArray(new String[0]),(d,i)->{
                    int id=ids.get(i);
                    EditText name=new EditText(this);
                    name.setSingleLine(true);
                    name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(30)});
                    name.setText(LinkCore.data(this).getString("label"+id,""));
                    new AlertDialog.Builder(this).setTitle("Nome do usuário ou aparelho").setView(name)
                        .setPositiveButton("Salvar",(q,w)->{
                            String value=name.getText().toString().trim();
                            if(!value.isEmpty())LinkCore.data(this).edit().putString("label"+id,value).apply();
                        })
                        .setNeutralButton("Revogar",(q,w)->new AlertDialog.Builder(this)
                            .setMessage("Bloquear esta chave? Para impedir novo cadastro com outra chave, troque também a senha da rede.")
                            .setPositiveButton("Remover",(a,b)->{if(s==ShareService.live)s.remove(id);render();})
                            .setNegativeButton("Cancelar",null).show())
                        .setNegativeButton("Cancelar",null).show();
                }).show();
    }
    private void windows(){
        ShareService s=ShareService.live;
        if(s==null||s.address.isEmpty())return;
        if(s.available()<2){message("Limite de oito dispositivos.");return;}
        new AlertDialog.Builder(this).setTitle("Perfil do Windows")
                .setMessage("Salve em uma pasta privada. O arquivo contém a chave de um único computador. Transfira por USB, importe no WireGuard e apague a cópia. Nunca publique esse arquivo.")
                .setPositiveButton("Criar perfil",(d,w)->{
                    Intent file=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"AirLace"+(s.available()-1)+".conf");
                    try{startActivityForResult(file,EXPORT);}catch(Exception unavailable){message("Seletor de arquivos indisponível.");}
                }).setNegativeButton("Cancelar",null).show();
    }
    private void saveProfile(Intent result){
        ShareService s=ShareService.live;
        if(s==null || s.address.isEmpty() || result==null || result.getData()==null){message("Ative o compartilhamento e tente de novo.");return;}
        int id=s.available();
        if(id<2)return;
        String[] pair=LinkCore.keys().split(" ");
        String profile=LinkCore.profile(s.address,LinkCore.identity(this,"host")[1],id,pair[0]);
        try(OutputStream out=getContentResolver().openOutputStream(result.getData(),"wt")){
            if(out==null)throw new java.io.IOException();
            out.write(profile.getBytes(StandardCharsets.US_ASCII));
        }catch(Exception e){message("Perfil não salvo. Acesso não concedido.");return;}
        if(s.approve(id,pair[1],"Windows "+(id-1)))message("Perfil criado para o Windows.");
        else message("Não foi possível registrar o perfil. Apague o arquivo e tente novamente.");
    }

    private void scan(){
        if(ShareService.live!=null){message("Desligue o transmissor primeiro.");return;}
        if(ReceiveService.live!=null)return;
        scanEpoch=ReceiveService.epochOf(this);
        server="";slot=0;looking=true;
        discoveryEnd=SystemClock.elapsedRealtime()+90000;
        receiverMessage="Procurando na rede Wi-Fi…";render();
    }
    private void probe(){
        if(!looking||!visible)return;
        if(scanEpoch!=ReceiveService.epochOf(this)){looking=false;server="";slot=0;return;}
        if(busy)return;
        if(SystemClock.elapsedRealtime()>discoveryEnd){
            looking=false;receiverMessage="Entre na DIRECT-LK e tente novamente.";return;
        }
        busy=true;
        final int ticket=scanEpoch;
        discovery.execute(()->{
            try{
                LinkCore.Wifi link=LinkCore.wifi(this);
                if(link==null)throw new IllegalStateException();
                String key=LinkCore.identity(this,"receiver")[1];
                String[] answer=ReceiveService.request(link,key,LinkCore.data(this).getString("trusted",""));
                main.post(()->{
                    if(!looking||!visible||ticket!=scanEpoch||ticket!=ReceiveService.epochOf(this))return;
                    server=answer[1];slot=Integer.parseInt(answer[2]);
                    looking=false;
                    receiverMessage="Configurando conexão automática…";
                    render();connect();
                });
            }catch(SecurityException changed){
                main.post(()->{if(looking&&ticket==scanEpoch&&ticket==ReceiveService.epochOf(this)){looking=false;receiverMessage="Transmissor diferente. Verifique a rede antes de trocar.";render();}});
            }catch(Exception ex){main.post(()->{if(looking&&ticket==scanEpoch&&ticket==ReceiveService.epochOf(this))receiverMessage="Aguardando DIRECT-LK…";});}
            finally{main.post(()->busy=false);}
        });
    }
    private void connect(){
        if(ReceiveService.live!=null){
            looking=false;slot=0;server="";
            ReceiveService.disable(this);
            ReceiveService.last="Recepção automática desligada.";receiverMessage="";
            stopService(new Intent(this,ReceiveService.class));return;
        }
        if(slot<2||scanEpoch!=ReceiveService.epochOf(this)){scan();return;}
        vpnEpoch=scanEpoch;
        try{
            Intent intent=VpnService.prepare(this);
            if(intent==null)openTunnel();else startActivityForResult(intent,VPN);
        }catch(Exception e){message("Este sistema não oferece autorização de VPN.");}
    }
    private void openTunnel(){
        if(server.isEmpty() || slot<2 || ShareService.live!=null || vpnEpoch!=ReceiveService.epochOf(this))return;
        try{
            if(!LinkCore.data(this).edit().putString("trusted",server).putInt("slot",slot).putBoolean("auto_receive",true).remove("receiver_paused").commit())throw new IllegalStateException();
            startForegroundService(new Intent(this,ReceiveService.class));
            receiverMessage="";
        }catch(RuntimeException e){message("Não foi possível iniciar a VPN.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK){
            if(request==VPN)receiverMessage="Recepção pausada. A VPN local precisa da sua permissão.";
            return;
        }
        if(request==EXPORT)saveProfile(data);
        if(request==VPN&&vpnEpoch==ReceiveService.epochOf(this))openTunnel();
    }

    private void render(){
        if(state==null)return;
        if(receiving){
            boolean active=ReceiveService.live!=null;
            state.setText(active||receiverMessage.isEmpty()?ReceiveService.last:receiverMessage);
            search.setVisibility(!active&&!looking&&LinkCore.data(this).contains("trusted")?View.VISIBLE:View.GONE);
            connect.setVisibility(looking&&!active?View.GONE:View.VISIBLE);
            connect.setText(active?"Desconectar VPN":slot>0?"Ativar conexão automática":"Conectar");
            connect.setEnabled(active||!looking);
            return;
        }
        ShareService s=ShareService.live;
        boolean ready=s!=null&&!s.address.isEmpty();
        state.setText(s==null && AuthService.upstream!=null && ShareService.last.startsWith("Ative") ?
            "Wi-Fi validado. Pronto para compartilhar.":ShareService.last);
        start.setText(s==null?"Iniciar":"Parar");
        changeBand.setEnabled(s==null);
        actions.setVisibility(ready?View.VISIBLE:View.GONE);
        network.setVisibility(ready?View.VISIBLE:View.GONE);
        hint.setText(ready?s.details():"Escolha uma banda por vez. Compartilhe somente com autorização da rede. Se o Wi-Fi cair, o túnel pausa sem usar dados móveis do transmissor.");
        if(ready){
            try {network.setText("Rede   "+LinkCore.name(this)+"\nSenha   "+LinkCore.secret(this));}
            catch(RuntimeException unavailable){network.setText("Armazenamento seguro indisponível.");}
        }
        int count=0;
        for(int i=2;i<=ShareService.MAX;i++)if(LinkCore.data(this).contains("peer"+i)) count++;
        receivers.setText(count+" de 8 aparelhos salvos");
        receivers.setVisibility(ready?View.VISIBLE:View.GONE);
        revoke.setVisibility(ready&&count>0?View.VISIBLE:View.GONE);
    }
    private final Runnable refresh=new Runnable(){
        @Override public void run(){
            if(!visible||state==null)return;
            if(receiving)probe();
            render();main.postDelayed(this,1100);
        }
    };
    @Override protected void onResume(){
        super.onResume();visible=true;
        UpdateChecks.badge(this,updatesButton);
        if(looking)discoveryEnd=SystemClock.elapsedRealtime()+90000;
        main.post(refresh);
    }
    @Override protected void onPause(){visible=false;main.removeCallbacks(refresh);super.onPause();}
    @Override protected void onDestroy(){looking=false;discovery.shutdownNow();super.onDestroy();}
    private void message(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private LinearLayout row(LinearLayout parent){
        LinearLayout l=new LinearLayout(this);l.setGravity(Gravity.CENTER_VERTICAL);parent.addView(l,new LinearLayout.LayoutParams(-1,-2));return l;
    }
    private LinearLayout box(LinearLayout parent){
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(shape(SURFACE));l.setPadding(dp(12),dp(8),dp(12),dp(12));parent.addView(l,new LinearLayout.LayoutParams(-1,-2));return l;
    }
    private GradientDrawable shape(int color){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(12));return d;
    }
    private TextView label(LinearLayout parent,String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setPadding(dp(4),dp(6),dp(4),dp(6));if(size>=16)t.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private Button button(LinearLayout parent,String s,View.OnClickListener listener){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(14);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(48));b.setPadding(dp(4),0,dp(4),0);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{}},new int[]{DIM,TEXT}));
        StateListDrawable colors=new StateListDrawable();
        colors.addState(new int[]{android.R.attr.state_focused},shape(0xff167771));
        colors.addState(new int[]{android.R.attr.state_pressed},shape(0xff167771));
        colors.addState(new int[]{},shape(BLUE));b.setBackground(colors);b.setFocusable(true);
        boolean line=parent.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(line?0:-1,-2,line?1f:0f);
        lp.setMargins(dp(3),dp(5),dp(3),dp(5));parent.addView(b,lp);b.setOnClickListener(listener);return b;
    }
}
