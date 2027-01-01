package br.app.wifilivresp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UpdateActivity extends Activity {
    private static final int BG=0xff0b1320,TEXT=0xfff4f8ff,MUTED=0xffa5bacf,ACCENT=0xff26ddc3;
    private Button checkButton,downloadButton,cancelButton;
    private Switch auto,preview;
    private TextView status,notes;
    private ProgressBar progress;
    private UpdateClient.Candidate candidate;
    private File staged;
    private AtomicBoolean cancel;
    private boolean working,handedOff,visible;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        int pad=dp(LinkActivity.television(this)?48:20);root.setPadding(pad,dp(18),pad,dp(24));
        scroll.addView(root);setContentView(scroll);
        text(root,"Atualizações",24,TEXT);
        text(root,"AirLace "+UpdateChecks.version(this),14,MUTED);
        auto=toggle(root,"Verificar ao abrir (uma vez ao dia)",UpdateChecks.automatic(this));
        preview=toggle(root,"Receber versões prévias",UpdateChecks.previews(this));
        auto.setOnCheckedChangeListener((v,on)->UpdateChecks.prefs(this).edit().putBoolean("automatic",on).apply());
        preview.setOnCheckedChangeListener((v,on)->{
            UpdateChecks.channel(this,on);clearDownload();candidate=null;show(null);
        });
        status=text(root,"Verifique as versões publicadas no GitHub.",16,ACCENT);
        notes=text(root,"",14,TEXT);notes.setTextIsSelectable(false);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);progress.setVisibility(View.GONE);root.addView(progress);
        checkButton=button(root,"Verificar agora",v->startCheck(true));
        downloadButton=button(root,"Baixar atualização",v->{
            if(staged!=null)install();else if(candidate!=null)confirmDownload();
        });downloadButton.setVisibility(View.GONE);
        cancelButton=button(root,"Cancelar download",v->{
            if(cancel!=null){cancel.set(true);cancelButton.setEnabled(false);status.setText("Cancelando…");}
        });cancelButton.setVisibility(View.GONE);
        button(root,"Voltar",v->finish());
        text(root,"Somente versões assinadas pela identidade oficial. Nenhuma instalação sem confirmação do sistema.",12,MUTED);
        show(UpdateChecks.current(this));checkButton.requestFocus();
    }
    @Override protected void onResume(){
        super.onResume();visible=true;
        if(!working&&staged==null&&candidate==null)
            startCheck(UpdateChecks.current(this)==null&&UpdateChecks.hasNotice(this));
    }
    @Override protected void onPause(){visible=false;super.onPause();}
    @Override protected void onDestroy(){
        if(cancel!=null)cancel.set(true);
        if(!handedOff)clearDownload();
        super.onDestroy();
    }
    private boolean live(){return !isFinishing()&&!isDestroyed();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(LinearLayout root,String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setPadding(dp(4),dp(8),dp(4),dp(8));root.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private Button button(LinearLayout root,String s,View.OnClickListener listener){
        Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextColor(TEXT);b.setFocusable(true);
        b.setMinHeight(dp(48));b.setOnClickListener(listener);root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;
    }
    private Switch toggle(LinearLayout root,String s,boolean checked){
        Switch b=new Switch(this);b.setText(s);b.setTextColor(TEXT);b.setTextSize(15);b.setChecked(checked);
        b.setFocusable(true);b.setMinHeight(dp(48));root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;
    }
    private void controls(boolean busy){
        working=busy;checkButton.setEnabled(!busy);preview.setEnabled(!busy);auto.setEnabled(!busy);downloadButton.setEnabled(!busy);
    }
    private void clearDownload(){
        if(staged!=null&&!handedOff)staged.delete();
        staged=null;handedOff=false;
    }
    private void show(UpdateChecks.Result r){
        if(!live())return;
        candidate=r==null?null:r.item;
        notes.setText("");downloadButton.setVisibility(View.GONE);
        if(r==null){status.setText("Verifique as versões publicadas no GitHub.");return;}
        if(r.error!=null){status.setText(r.error);return;}
        if(candidate==null){status.setText("Você está na versão mais recente deste canal.");return;}
        status.setText("AirLace "+candidate.version+" disponível");
        notes.setText(String.format(Locale.forLanguageTag("pt-BR"),"%.1f MB · %s\n\n%s",
                candidate.size/1000000d,candidate.tag.endsWith("-preview")?"Prévia":"Estável",candidate.notes));
        downloadButton.setText("Baixar e instalar");downloadButton.setVisibility(View.VISIBLE);
    }
    private void startCheck(boolean manual){
        if(working)return;
        if(manual){clearDownload();candidate=null;downloadButton.setVisibility(View.GONE);}
        controls(true);status.setText("Verificando atualizações…");
        UpdateChecks.check(this,manual,r->{if(live()){controls(false);show(r);}});
    }
    private void confirmDownload(){
        if(working||candidate==null)return;
        new AlertDialog.Builder(this).setTitle("Atualizar para "+candidate.version)
                .setMessage("O download utiliza a conexão atual. Seus dados e pareamentos serão preservados. O Android solicitará confirmação para instalar.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Baixar",(d,w)->download()).show();
    }
    private void download(){
        UpdateClient.Candidate item=candidate;clearDownload();controls(true);
        cancel=new AtomicBoolean();AtomicBoolean token=cancel;
        progress.setProgress(0);progress.setVisibility(View.VISIBLE);
        cancelButton.setEnabled(true);cancelButton.setVisibility(View.VISIBLE);status.setText("Baixando…");
        new Thread(()->{
            File file=null;String error=null;
            try{file=UpdateClient.download(getApplicationContext(),item,token,percent->runOnUiThread(()->{
                if(live()&&cancel==token&&!token.get()){progress.setProgress(percent);status.setText("Baixando · "+percent+"%");}
            }));}
            catch(UpdateClient.Cancelled e){error="Download cancelado.";}
            catch(SecurityException e){error="Arquivo recusado: integridade ou assinatura inválida.";}
            catch(Exception e){error=token.get()?"Download cancelado.":"Falha no download. Tente novamente.";}
            File completed=file;String message=error;
            runOnUiThread(()->{
                if(!live()||token.get()){if(completed!=null)completed.delete();if(!live())return;}
                cancel=null;controls(false);progress.setVisibility(View.GONE);cancelButton.setVisibility(View.GONE);
                if(completed==null||token.get()){status.setText(message==null?"Download cancelado.":message);return;}
                staged=completed;downloadButton.setText("Instalar atualização");status.setText("Integridade e assinatura verificadas.");
                if(visible)downloadButton.requestFocus();
            });
        },"airlace-update-download").start();
    }
    private void install(){
        if(working||staged==null||candidate==null)return;
        if(!getPackageManager().canRequestPackageInstalls()){
            try{
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
                status.setText("Autorize a instalação pelo AirLace e volte para instalar.");
            }catch(RuntimeException e){status.setText("O sistema bloqueou a instalação. Use a release oficial pelo ADB.");}
            return;
        }
        File f=staged;UpdateClient.Candidate item=candidate;controls(true);status.setText("Conferindo arquivo…");
        new Thread(()->{
            boolean valid=false;
            try(FileInputStream in=new FileInputStream(f)){
                valid=item.hash.equals(UpdateTrust.digest(in,item.size));
                if(valid)UpdateClient.verifyApk(getApplicationContext(),f,item);
            }catch(Exception e){valid=false;}
            boolean ok=valid;runOnUiThread(()->{
                if(!live())return;
                controls(false);
                if(!ok){clearDownload();downloadButton.setText("Baixar e instalar");status.setText("Arquivo recusado. Baixe novamente.");return;}
                if(!visible){status.setText("Arquivo conferido. Toque em Instalar atualização.");return;}
                Uri uri=Uri.parse("content://"+getPackageName()+".updates/"+f.getName());
                Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("AirLace",uri));
                try{startActivity(intent);handedOff=true;status.setText("Confirme a instalação no sistema.");}
                catch(RuntimeException e){status.setText("Instalador indisponível neste firmware. Use o ADB.");}
            });
        },"airlace-update-install").start();
    }
}
