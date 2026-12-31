package br.app.wifilivresp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Xml;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import org.xmlpull.v1.XmlPullParser;

/** One-time transfer from the previous debuggable application on this device. */
public final class MigrationActivity extends Activity {
    static volatile WeakReference<MigrationActivity> current=new WeakReference<>(null);
    private final Map<String,String> items=new HashMap<>();
    private AlertDialog prompt;
    private int received;
    private boolean empty(){
        return !SettingsStore.enabled(this) && !SettingsStore.prefs(this).contains("phone")
                && SettingsStore.totalSuccess(this)==0 && !SettingsStore.prefs(this).getBoolean("imported",false)
                && LinkCore.data(this).getAll().isEmpty() && ShareService.live==null && ReceiveService.live==null;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(!empty()){
            Toast.makeText(this,"O novo AirLace já tem dados. Nada foi alterado.",Toast.LENGTH_LONG).show();
            finish();return;
        }
        prompt=new AlertDialog.Builder(this).setTitle("Trazer configurações do AirLace")
                .setMessage("Aguardando a cópia local…")
                .setNegativeButton("Cancelar",(d,w)->finish()).setOnCancelListener(d->finish())
                .setPositiveButton("Importar",(d,w)->applyImport()).create();
        prompt.show();
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }
    @Override protected void onResume(){
        super.onResume();
        if(!isFinishing())current=new WeakReference<>(this);
    }
    @Override protected void onPause(){
        if(current.get()==this)current.clear();
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(prompt!=null)prompt.dismiss();
        items.clear();
        super.onDestroy();
    }
    void receive(String path,ParcelFileDescriptor fd){
        boolean links="/links".equals(path);
        Map<String,String> incoming=new HashMap<>();
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd)){
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            byte[] buf=new byte[4096];
            int count;
            while((count=in.read(buf))!=-1){
                if(data.size()+count>262144)throw new IllegalArgumentException();
                data.write(buf,0,count);
            }
            if(data.size()>0){
                XmlPullParser parser=Xml.newPullParser();
                parser.setInput(new ByteArrayInputStream(data.toByteArray()),"UTF-8");
                int event;
                while((event=parser.nextToken())!=XmlPullParser.END_DOCUMENT){
                    if(event==XmlPullParser.DOCDECL)throw new IllegalArgumentException();
                    if(event!=XmlPullParser.START_TAG||parser.getDepth()!=2)continue;
                    String key=parser.getAttributeValue(null,"name");
                    if(key==null || !(links?key.matches("band|pass|host|receiver|trusted|slot|peer[2-9]|label[2-9]")
                            :key.matches("phone|preventive|interval_minutes|total_success")))continue;
                    String value="string".equals(parser.getName())?parser.nextText():parser.getAttributeValue(null,"value");
                    if(value==null||value.length()>120)throw new IllegalArgumentException();
                    incoming.put(key,value);
                }
            }
        }catch(Exception bad){
            runOnUiThread(()->{
                if(current.get()==this){Toast.makeText(this,"Falha na leitura. Nada foi importado.",Toast.LENGTH_LONG).show();finish();}
            });return;
        }
        runOnUiThread(()->{
            if(current.get()!=this || isFinishing())return;
            int bit=links?2:1;
            if((received&bit)!=0)return;
            received|=bit;
            items.putAll(incoming);
            if(received==3){
                current.clear();
                boolean ok=!items.isEmpty();
                prompt.setMessage(ok?"Copiar as preferências disponíveis, telefone, total de validações, senha e chaves dos aparelhos pareados? Os dados ficam neste dispositivo. A edição antiga será mantida.":"Não encontrei configurações para copiar. Confira a versão antiga.");
                prompt.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ok);
            }
        });
    }
    private void applyImport(){
        if(!empty()||received!=3||items.isEmpty()){finish();return;}
        SharedPreferences.Editor settings=SettingsStore.prefs(this).edit(),links=LinkCore.data(this).edit();
        for(Map.Entry<String,String> e:items.entrySet()){
            String key=e.getKey(),v=e.getValue();
            try{
                switch(key){
                    case "phone": if(v.matches("[0-9]{11}"))settings.putString(key,SecureStore.encode("settings",key,v));break;
                    case "preventive":settings.putBoolean(key,Boolean.parseBoolean(v));break;
                    case "interval_minutes":if(RecoveryPolicy.validMinutes(Integer.parseInt(v)))settings.putInt(key,Integer.parseInt(v));break;
                    case "total_success":settings.putInt(key,Math.max(0,Integer.parseInt(v)));break;
                    case "pass":if(ShareIdentity.goodPassword(v))links.putString(key,SecureStore.encode("links",key,v));break;
                    case "band":if(v.matches("[025]"))links.putInt(key,Integer.parseInt(v));break;
                    case "slot":if(v.matches("[2-9]"))links.putInt(key,Integer.parseInt(v));break;
                    case "receiver":case "host":
                        String[] parts=v.split(" ",-1);
                        if(parts.length==2&&LinkCore.valid(parts[0])&&LinkCore.valid(parts[1]))links.putString(key,SecureStore.encode("links",key,v));
                        break;
                    default:
                        if(key.startsWith("label")?v.length()<=30:LinkCore.valid(v))links.putString(key,v);
                }
            }catch(IllegalArgumentException ignored){ }
            catch(IllegalStateException unavailable){Toast.makeText(this,"Armazenamento seguro indisponível. Nada foi importado.",Toast.LENGTH_LONG).show();finish();return;}
        }
        if(!links.commit()||!settings.putBoolean("imported",true).commit()) {
            Toast.makeText(this,"Não foi possível concluir a importação; confira os dados antes de continuar.",Toast.LENGTH_LONG).show();finish();return;
        }
        Toast.makeText(this,"Configurações importadas. Confira as permissões e ative o monitoramento se desejar.",Toast.LENGTH_LONG).show();
        startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }
}
