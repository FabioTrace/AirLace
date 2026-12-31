package br.app.wifilivresp;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** User-driven learning, only for the connected, explicitly authorized Wi-Fi. */
public final class PortalProfilesActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<Network,NetworkCapabilities> candidates=new LinkedHashMap<>();
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback observer;
    private Network current;
    private String ssid="", learningSsid="";
    private volatile int generation;
    private volatile PortalClient client;
    private boolean busy;
    private AlertDialog formDialog;
    private TextView currentText, status, listText;
    private Button authorize, learn, manage, wifi;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        cm=getSystemService(ConnectivityManager.class);
        ScrollView scroll=new ScrollView(this);
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(18),dp(18),dp(20));
        panel.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        scroll.addView(panel);
        setContentView(scroll);
        label(panel,"Redes e portais",23);
        label(panel,"Autorize apenas redes em que você pode usar e compartilhar a conexão. A autenticação automática é configurada separadamente.",14);
        currentText=label(panel,"Identificando Wi-Fi…",16);
        status=label(panel,"",14);
        authorize=button(panel,"Autorizar rede atual",v->authorize());
        learn=button(panel,"Aprender acesso do portal",v->learn());
        wifi=button(panel,"Abrir Wi-Fi / autenticação do Android",v->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        label(panel,"Redes autorizadas neste aparelho",18);
        listText=label(panel,"",14);
        manage=button(panel,"Gerenciar redes e perfis",v->manage());
        button(panel,"Voltar",v->finish());
        render();
    }
    private TextView label(LinearLayout panel,String value,int size){
        TextView text=new TextView(this);
        text.setText(value);text.setTextSize(size);text.setPadding(0,dp(8),0,dp(8));
        panel.addView(text,new LinearLayout.LayoutParams(-1,-2));return text;
    }
    private Button button(LinearLayout panel,String value,View.OnClickListener action){
        Button button=new Button(this);button.setText(value);button.setAllCaps(false);
        panel.addView(button,new LinearLayout.LayoutParams(-1,-2));button.setOnClickListener(action);return button;
    }
    @Override protected void onStart(){
        super.onStart();
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            if(Build.VERSION.SDK_INT>=31)requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},71);
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},71);
        }else observe();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==71 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)observe();
        else if(request==71)status.setText("A identificação da rede requer localização precisa.");
    }
    private final class WifiObserver extends ConnectivityManager.NetworkCallback{
        WifiObserver(){super();}
        @TargetApi(31) WifiObserver(int flags){super(flags);}
        @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){
            if(observer!=this)return;
            candidates.put(n,caps);choose();
        }
        @Override public void onLost(Network n){
            if(observer!=this)return;
            candidates.remove(n);choose();
        }
    }
    @SuppressLint("MissingPermission") private void observe(){
        if(observer!=null||cm==null)return;
        observer=Build.VERSION.SDK_INT>=31?new WifiObserver(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO):new WifiObserver();
        try{
            cm.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),observer,main);
        }catch(RuntimeException denied){observer=null;status.setText("Não foi possível identificar a rede. Verifique as permissões.");}
    }
    private static boolean usable(NetworkCapabilities caps){
        return caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                &&!caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                &&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }
    @SuppressLint("MissingPermission") private void choose(){
        Network chosen=null;int count=0;
        for(Map.Entry<Network,NetworkCapabilities> e:candidates.entrySet())if(usable(e.getValue())){chosen=e.getKey();count++;}
        Network active=cm.getActiveNetwork();
        if(count>1){chosen=usable(candidates.get(active))?active:null;}
        String name="";
        if(chosen!=null){
            NetworkCapabilities caps=candidates.get(chosen);
            if(Build.VERSION.SDK_INT>=29 && caps!=null && caps.getTransportInfo() instanceof WifiInfo)
                name=NetworkProfiles.normalize(((WifiInfo)caps.getTransportInfo()).getSSID());
            if(name.isEmpty() && Build.VERSION.SDK_INT<31 && count==1){
                try{
                    WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                    WifiInfo info=wm==null?null:wm.getConnectionInfo();
                    if(info!=null)name=NetworkProfiles.normalize(info.getSSID());
                }catch(RuntimeException ignored){}
            }
        }
        if(name.isEmpty())chosen=null;
        if(!java.util.Objects.equals(chosen,current)||!name.equals(ssid)){
            cancelLearning();current=chosen;ssid=name;
            status.setText(name.isEmpty()?"Conecte uma rede Wi-Fi identificável para configurar.":"");
        }
        render();
    }
    private void render(){
        if(currentText==null)return;
        currentText.setText(ssid.isEmpty()?"Nenhuma rede identificada":"Rede atual: "+ssid);
        boolean allowed=NetworkProfiles.allowed(this,ssid);
        boolean saved=allowed&&NetworkProfiles.hasRecipe(this,ssid);
        authorize.setEnabled(!busy&&current!=null&&!allowed);
        learn.setEnabled(!busy&&current!=null&&allowed&&!saved&&!NetworkProfiles.builtin(ssid));
        learn.setText(saved?(NetworkProfiles.paused(this,ssid)?"Perfil pausado; remova e reaprenda":"Perfil automático salvo"):"Aprender acesso do portal");
        manage.setEnabled(!busy);
        StringBuilder list=new StringBuilder();
        for(String name:NetworkProfiles.all(this)){
            if(list.length()>0)list.append('\n');
            list.append(name).append(" · ").append(NetworkProfiles.builtin(name)?"perfil integrado":
                    NetworkProfiles.paused(this,name)?"perfil pausado · configure novamente":NetworkProfiles.hasRecipe(this,name)?"perfil salvo":"monitoramento / login manual");
        }
        listText.setText(list.length()==0?"Nenhuma rede autorizada":list.toString());
    }
    private void changed(){
        if(SettingsStore.enabled(this)){
            try{AuthService.launch(this,AuthService.ACTION_NETWORKS_CHANGED);}
            catch(RuntimeException denied){Toast.makeText(this,"Reabra o monitoramento para aplicar.",Toast.LENGTH_SHORT).show();}
        }
        render();
    }
    private void authorize(){
        final Network network=current;final String name=ssid;
        if(network==null||!NetworkProfiles.validSsid(name))return;
        new AlertDialog.Builder(this).setTitle("Autorizar "+name)
                .setMessage("Permitir monitoramento desta rede e, quando ativado, compartilhamento com os receptores? Faça isso somente se a rede permitir. O nome Wi-Fi pode ser imitado; nenhum dado será enviado a um portal sem um perfil específico.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Autorizar",(d,w)->{
                    if(!network.equals(current)||!name.equals(ssid))return;
                    if(!NetworkProfiles.allow(this,name))status.setText("Não foi possível salvar a rede; limite de 24 redes.");
                    else status.setText("Rede autorizada. Ative o monitoramento no painel.");
                    changed();
                }).show();
    }
    private void manage(){
        String[] names=NetworkProfiles.all(this).toArray(new String[0]);
        if(names.length==0)return;
        new AlertDialog.Builder(this).setTitle("Escolha uma rede").setItems(names,(d,i)->{
            String name=names[i];
            new AlertDialog.Builder(this).setTitle(name)
                    .setItems(NetworkProfiles.hasRecipe(this,name)?new String[]{"Esquecer somente autenticação","Remover autorização"}:
                            new String[]{"Remover autorização"},(dd,choice)->{
                        boolean only=NetworkProfiles.hasRecipe(this,name)&&choice==0;
                        new AlertDialog.Builder(this).setMessage(only?"Remover os dados de autenticação salvos?":"Remover a autorização e os dados de autenticação desta rede?")
                                .setNegativeButton("Cancelar",null).setPositiveButton("Remover",(x,y)->{
                                    boolean ok=only?NetworkProfiles.forgetRecipe(this,name):NetworkProfiles.remove(this,name);
                                    status.setText(ok?"Configuração removida.":"Não foi possível remover.");
                                    changed();
                                }).show();
                    }).show();
        }).show();
    }
    private boolean valid(int ticket, Network network,String name){
        return generation==ticket&&!isFinishing()&&network.equals(current)&&name.equals(ssid)&&NetworkProfiles.allowed(this,name);
    }
    private void learn(){
        final Network network=current;final String name=ssid;
        if(network==null||!NetworkProfiles.allowed(this,name)||NetworkProfiles.builtin(name)||NetworkProfiles.hasRecipe(this,name))return;
        if(System.currentTimeMillis()<SettingsStore.retryAfter(this)){status.setText("O portal solicitou uma pausa. Tente novamente depois.");return;}
        busy=true;learningSsid=name;NetworkProfiles.beginLearning(name);
        final int ticket=++generation;
        final PortalClient operation=new PortalClient(network,"",this);
        client=operation;
        status.setText("Verificando o portal HTTPS desta rede…");render();
        worker.execute(()->{
            try{
                PortalRecipe recipe=operation.learn();
                main.post(()->{if(valid(ticket,network,name))showForm(ticket,network,name,operation,recipe);});
            }catch(Exception unsupported){main.post(()->{
                if(!valid(ticket,network,name))return;
                respectServerPause(operation,unsupported);
                finishLearning("Não encontrei um formulário HTTPS simples compatível. Use a autenticação do Android, ou tente quando a sessão expirar.");
            });}
        });
    }
    private void showForm(int ticket,Network network,String name,PortalClient operation,PortalRecipe recipe){
        busy=false;render();learn.setEnabled(false);manage.setEnabled(false);authorize.setEnabled(false);
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(18),dp(6),dp(18),dp(8));scroll.addView(body);
        label(body,"Destino: "+recipe.origin,16);
        label(body,"Leia as condições do portal. Confirme somente se reconhece o serviço e autoriza repetir este acesso no futuro. Não há execução de scripts.",14);
        label(body,recipe.description,13);
        Map<String,EditText> inputs=new LinkedHashMap<>();
        for(PortalRecipe.Field field:recipe.fields){
            label(body,field.label,14);
            EditText input=new EditText(this);input.setSingleLine(true);input.setSaveEnabled(false);
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PortalRecipe.MAX_VALUE)});
            input.setInputType("password".equals(field.type)?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:
                    "email".equals(field.type)?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
                    "tel".equals(field.type)?InputType.TYPE_CLASS_PHONE:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            body.addView(input);inputs.put(field.name,input);
        }
        formDialog=new AlertDialog.Builder(this).setTitle("Validar e salvar acesso")
                .setView(scroll).setNegativeButton("Cancelar",(d,w)->finishLearning("Configuração cancelada."))
                .setOnCancelListener(d->finishLearning("Configuração cancelada."))
                .setPositiveButton("Validar e salvar",null).create();
        formDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        formDialog.show();
        formDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!valid(ticket,network,name)){finishLearning("Rede alterada.");return;}
            long now=System.currentTimeMillis(), last=SettingsStore.lastAttempt(this);
            if(now<SettingsStore.retryAfter(this)||(last>0&&now>=last&&now-last<RecoveryPolicy.MIN_GAP)){
                Toast.makeText(this,"Aguarde o intervalo de segurança.",Toast.LENGTH_LONG).show();return;
            }
            Map<String,String> entered=new LinkedHashMap<>();
            for(Map.Entry<String,EditText> e:inputs.entrySet()){
                entered.put(e.getKey(),e.getValue().getText().toString());e.getValue().setText("");
            }
            formDialog.dismiss();formDialog=null;
            busy=true;render();status.setText("Validando o acesso, sem salvar a sessão…");
            SettingsStore.markAttempt(this);
            worker.execute(()->{
                try{
                    if(operation.checkAccess()!=PortalClient.Access.BLOCKED)throw new IllegalStateException("Portal changed");
                    PortalClient.LoginResult result=operation.submitGeneric(recipe.origin,recipe.pagePath,recipe.actionPath,recipe.fingerprint,entered);
                    JSONObject saved=new JSONObject().put("version",1).put("origin",recipe.origin).put("page",recipe.pagePath)
                            .put("action",recipe.actionPath).put("fingerprint",recipe.fingerprint).put("fields",new JSONObject(entered));
                    main.post(()->{
                        if(!valid(ticket,network,name))return;
                        if(result.verified&&NetworkProfiles.saveRecipe(this,name,saved)){
                            SettingsStore.markSuccess(this);finishLearning("Acesso confirmado e perfil salvo. O AirLace poderá revalidar esta rede.");
                            changed();
                        }else finishLearning(result.verified?"Acesso confirmado, mas não foi possível proteger o perfil.":"Acesso não confirmado; nenhum perfil foi salvo.");
                    });
                }catch(Exception failed){main.post(()->{
                    if(!valid(ticket,network,name))return;
                    respectServerPause(operation,failed);
                    finishLearning("Não foi possível confirmar o acesso. Nenhum perfil foi salvo.");
                });}
            });
        });
    }
    private void respectServerPause(PortalClient operation,Exception error){
        int code=error instanceof PortalClient.PortalException?((PortalClient.PortalException)error).httpCode:-1;
        long delay=operation.retryAfterMs();
        if(code==403||code==429)delay=Math.max(delay,60*RecoveryPolicy.MINUTE);
        long now=System.currentTimeMillis();
        if(delay>0)SettingsStore.deferLogin(this,now+Math.min(delay,Long.MAX_VALUE-now));
    }
    private void finishLearning(String message){cancelLearning();status.setText(message);render();}
    private void cancelLearning(){
        generation++;
        PortalClient old=client;client=null;if(old!=null)old.cancel();
        if(!learningSsid.isEmpty())NetworkProfiles.endLearning(learningSsid);
        learningSsid="";busy=false;
        if(formDialog!=null){formDialog.dismiss();formDialog=null;}
    }
    @Override protected void onStop(){
        cancelLearning();
        if(observer!=null){try{cm.unregisterNetworkCallback(observer);}catch(RuntimeException ignored){}observer=null;}
        candidates.clear();current=null;ssid="";render();
        super.onStop();
    }
    @Override protected void onDestroy(){worker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();}
}
