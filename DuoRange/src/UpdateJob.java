package local.menglong.duorange;

import android.app.job.*;
import android.content.*;
import android.content.pm.PackageInfo;
import android.os.*;
import android.net.NetworkRequest;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import java.net.URI;
import java.util.concurrent.atomic.AtomicInteger;

/** One small metadata fetch per boot, independent of projection and PC pairing. */
public final class UpdateJob extends JobService {
    static final int ID=44901, MAX_ATTEMPTS=3;
    static final String AUTO="github.auto", CYCLE="github.cycle", TRIES="github.tries",
        DONE="github.done", KNOWN="github.available", PENDING="github.pending",
        SKIP="github.skip", LAST="github.checked", ERROR="github.failure";
    private static final AtomicInteger generation=new AtomicInteger();
    private UpdateTransport task;

    static SharedPreferences prefs(Context c){return c.getSharedPreferences(RangeService.PREF,0);}
    static boolean official(SharedPreferences p){
        return UpdateTransport.GITHUB.equals(p.getString(UpdatePage.SOURCE,UpdateTransport.GITHUB));
    }
    static boolean enabled(SharedPreferences p){return official(p)&&p.getBoolean(AUTO,true);}
    static String cycle(Context c,boolean boot){
        int count=-1;
        try{count=Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);}
        catch(RuntimeException ignored){}
        if(count>=0)return "boot-"+count;
        String last=prefs(c).getString(CYCLE,"");
        return !boot&&last.startsWith("session-")?last:"session-"+SystemClock.elapsedRealtime();
    }
    static void schedule(Context c,boolean boot){
        SharedPreferences p=prefs(c);
        if(!enabled(p))return;
        String key=cycle(c,boot);
        boolean next=!key.equals(p.getString(CYCLE,""));
        try{
            JobScheduler scheduler=c.getSystemService(JobScheduler.class);
            if(next){
                generation.incrementAndGet();
                p.edit().putString(CYCLE,key).putInt(TRIES,0).putBoolean(DONE,false)
                    .putBoolean(PENDING,false).remove(ERROR).apply();
                UpdateNotice.clear(c);
            }else if(p.getBoolean(DONE,false)||p.getInt(TRIES,0)>=MAX_ATTEMPTS||
                     scheduler.getPendingJob(ID)!=null)return;
            JobInfo work=new JobInfo.Builder(ID,new ComponentName(c,UpdateJob.class))
                // Some head units have working HTTPS but no access to Android's connectivity probe.
                .setRequiredNetwork(new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build())
                .setMinimumLatency(boot?8000L:3000L)
                .setBackoffCriteria(30000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
            if(scheduler.schedule(work)!=JobScheduler.RESULT_SUCCESS)throw new IllegalStateException();
        }catch(RuntimeException blocked){
            p.edit().putString(ERROR,"系统未安排检查，可点「检查更新」").apply();
        }
    }
    static void cancel(Context c){
        generation.incrementAndGet();
        try{c.getSystemService(JobScheduler.class).cancel(ID);}catch(RuntimeException ignored){}
    }
    static void configure(Context c,boolean on){
        cancel(c);
        prefs(c).edit().putBoolean(AUTO,on).putBoolean(PENDING,false).putInt(TRIES,0)
            .putBoolean(DONE,false).remove(ERROR).apply();
        UpdateNotice.clear(c);
        if(on)schedule(c,false);
    }
    static UpdateRelease parse(Context c,String data)throws java.io.IOException{
        return UpdateRelease.parse(data,URI.create(UpdateTransport.GITHUB),c.getPackageName());
    }
    static UpdateRelease known(Context c,PackageInfo current){
        SharedPreferences p=prefs(c);
        if(!official(p)||current==null)return null;
        String raw=p.getString(KNOWN,"");
        if(!raw.isEmpty())try{
            UpdateRelease r=parse(c,raw);
            if(r.newer(current))return r;
        }catch(Exception ignore){}
        if(!raw.isEmpty())p.edit().remove(KNOWN).putBoolean(PENDING,false).apply();
        return null;
    }
    static void remember(Context c,PackageInfo current,UpdateRelease offer,boolean automatic){
        SharedPreferences p=prefs(c);
        if(!official(p)||automatic&&!enabled(p))return;
        if(!automatic)cancel(c);
        boolean newer=offer.newer(current);
        boolean alert=automatic&&newer&&offer.code>p.getLong(SKIP,0);
        SharedPreferences.Editor e=p.edit().putString(CYCLE,cycle(c,false)).putBoolean(DONE,true)
            .putLong(LAST,System.currentTimeMillis()).remove(ERROR).putBoolean(PENDING,alert);
        if(newer)e.putString(KNOWN,offer.raw);else e.remove(KNOWN);
        e.apply();
        UpdateNotice.clear(c);
        if(alert)UpdateNotice.deliver(c,offer);
    }
    @Override public boolean onStartJob(JobParameters params){
        SharedPreferences p=prefs(this);
        if(!enabled(p)||p.getBoolean(DONE,false)||task!=null)return false;
        int attempt=p.getInt(TRIES,0)+1;
        if(attempt>MAX_ATTEMPTS)return false;
        p.edit().putInt(TRIES,attempt).apply();
        int issued=generation.get();
        UpdateTransport check=new UpdateTransport();task=check;
        Handler main=new Handler(Looper.getMainLooper());
        new Thread(()->{
            try{
                PackageInfo own=UpdateRelease.installed(this);
                UpdateRelease offer=parse(this,check.manifest(URI.create(UpdateTransport.GITHUB)));
                main.post(()->complete(params,check,issued,attempt,own,offer));
            }catch(Exception bad){
                main.post(()->complete(params,check,issued,attempt,null,null));
            }
        },"Dashboard release check").start();
        return true;
    }
    private void complete(JobParameters params,UpdateTransport check,int issued,int attempt,
                          PackageInfo own,UpdateRelease offer){
        if(task!=check)return;
        task=null;
        boolean retry=false;
        try{
            SharedPreferences p=prefs(this);
            if(issued!=generation.get()||!enabled(p)||check.cancelled())return;
            if(offer!=null)remember(this,own,offer,true);
            else{
                retry=attempt<MAX_ATTEMPTS;
                p.edit().putString(ERROR,retry?"暂时连不上 GitHub，稍后重试":"本次自动检查未完成，可手动重试").apply();
            }
        }finally{jobFinished(params,retry);}
    }
    @Override public boolean onStopJob(JobParameters params){
        UpdateTransport check=task;task=null;
        if(check!=null)check.cancel();
        SharedPreferences p=prefs(this);
        return enabled(p)&&!p.getBoolean(DONE,false)&&p.getInt(TRIES,0)<MAX_ATTEMPTS;
    }
}
