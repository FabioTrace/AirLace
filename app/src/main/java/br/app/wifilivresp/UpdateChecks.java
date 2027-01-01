package br.app.wifilivresp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Only checks while a user-facing screen is opened; no alarm, service or polling. */
final class UpdateChecks {
    private static final long DAY=86400000L, MANUAL_GAP=30000L;
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static boolean busy, runningPreviews;
    private static long lastManualElapsed=-MANUAL_GAP;
    private static Result cached;
    private static boolean cachedPreviews;
    private static final ArrayList<Listener> listeners=new ArrayList<>();

    static final class Result {
        final UpdateClient.Candidate item;final String error;
        Result(UpdateClient.Candidate item,String error){this.item=item;this.error=error;}
    }
    interface Listener{void done(Result result);}
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("update_settings",Context.MODE_PRIVATE);}
    static boolean previews(Context c){return prefs(c).getBoolean("previews",true);}
    static boolean automatic(Context c){return prefs(c).getBoolean("automatic",true);}
    static String version(Context c){
        try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}
        catch(Exception e){return "desconhecida";}
    }
    static void channel(Context c,boolean enabled){
        prefs(c).edit().putBoolean("previews",enabled).remove("last_check").remove("notice").apply();
        cached=null;
    }
    static Result current(Context c){return cachedPreviews==previews(c)?cached:null;}
    static boolean hasNotice(Context c){
        try{return UpdateTrust.compare(prefs(c).getString("notice",""),version(c))>0;}
        catch(IllegalArgumentException invalid){return false;}
    }
    private static boolean autoNetwork(Context c){
        try{
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities cap=cm.getNetworkCapabilities(cm.getActiveNetwork());
            // Metadata only; allow an active receiver VPN even before OS validation.
            return cap!=null&&(cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    || cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                    &&(cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !cm.isActiveNetworkMetered());
        }catch(RuntimeException e){return false;}
    }
    static void check(Context context,boolean manual,Listener listener){
        Context c=context.getApplicationContext(); boolean preview=previews(c);
        if(busy){
            if(runningPreviews==preview)listeners.add(listener);
            else listener.done(new Result(null,"Aguarde a verificação em andamento."));
            return;
        }
        long now=System.currentTimeMillis(), elapsed=android.os.SystemClock.elapsedRealtime(),last=prefs(c).getLong("last_check",0L);
        if(!manual&&(!automatic(c)||!autoNetwork(c)||(now>=last&&now-last<DAY))){
            listener.done(current(c));return;
        }
        if(manual&&elapsed-lastManualElapsed<MANUAL_GAP){
            Result saved=current(c);
            listener.done(saved!=null?saved:new Result(null,"Aguarde alguns segundos antes de verificar novamente."));return;
        }
        lastManualElapsed=elapsed;busy=true;runningPreviews=preview;listeners.add(listener);
        prefs(c).edit().putLong("last_check",now).apply();
        new Thread(()->{
            Result result;
            try{result=new Result(UpdateClient.find(c,preview,new AtomicBoolean()),null);}
            catch(SecurityException e){result=new Result(null,"Atualização recusada: autenticidade ou versão inválida.");}
            catch(Exception e){result=new Result(null,"Não foi possível verificar. Confira a internet e tente novamente.");}
            Result finalResult=result;
            MAIN.post(()->{
                busy=false;
                if(preview==previews(c)){
                    cached=finalResult;cachedPreviews=preview;
                    if(finalResult.error==null)prefs(c).edit().putString("notice",finalResult.item==null?"":finalResult.item.version).apply();
                }
                ArrayList<Listener> callbacks=new ArrayList<>(listeners);listeners.clear();
                for(Listener callback:callbacks)callback.done(finalResult);
            });
        },"airlace-update-check").start();
    }
    static void badge(Activity a,Button button){
        if(button==null)return;
        label(a,button);
        button.setOnClickListener(v->a.startActivity(new Intent(a,UpdateActivity.class)));
        WeakReference<Activity> activity=new WeakReference<>(a);
        WeakReference<Button> view=new WeakReference<>(button);
        check(a,false,r->{
            Activity screen=activity.get();Button b=view.get();
            if(screen!=null&&!screen.isFinishing()&&!screen.isDestroyed()&&b!=null)label(screen,b);
        });
    }
    private static void label(Context c,Button b){
        String v=prefs(c).getString("notice","");
        b.setText(hasNotice(c)?"Atualização "+v+" disponível":"Atualizações");
    }
}
