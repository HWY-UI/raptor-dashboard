package local.menglong.duorange;

import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import local.menglong.transfer.IssueLog;

/** One optional read-only job. A late, refused or mismatched reply cannot delay or change the main 99-field frame. */
final class PowerReader {
    private final Context context;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(0,1,5,TimeUnit.SECONDS,
        new ArrayBlockingQueue<Runnable>(1),r->new Thread(r,"Qinghuan axle readings"));
    private final Runnable changed;
    private Object binding;
    private volatile int generation;
    private long next;
    private boolean busy,denied,split;
    private int misses;
    private Powertrain.Batch latest;
    private String[] ids=Powertrain.KEYS.clone();
    private String status="扩展试读未开启";
    PowerReader(Context c,Runnable changed){context=c.getApplicationContext();this.changed=changed;}
    String status(long now){
        if(latest!=null&&!latest.fresh(now))return "扩展读数已过期";
        return status;
    }
    Powertrain.Batch current(long now){return latest!=null&&latest.fresh(now)?latest:null;}
    void configure(String fields){
        String[] selected=Powertrain.keys(fields);
        if(!Arrays.equals(ids,selected)){ids=selected;lastClear();split=false;}
    }
    private void lastClear(){next=0;latest=null;generation++;misses=0;}
    void close(){lastClear();binding=null;worker.shutdownNow();ui.removeCallbacksAndMessages(null);}
    void poll(IBinder remote,Object owner,boolean requested,boolean blocked){
        if(owner!=binding){
            binding=owner;lastClear();denied=split=false;
        }
        if(!requested||remote==null||blocked||denied){
            if(latest!=null||next!=0)lastClear();
            status=!requested?"按需试读已关闭":remote==null?"未连接主车辆服务": "车机拒绝扩展字段，不继续请求";
            return;
        }
        long stamp=SystemClock.elapsedRealtime();
        if(busy||stamp<next||worker.isShutdown())return;
        final int token=generation;String[] fields=ids;boolean grouped=split;
        next=stamp+940;busy=true;
        if(latest==null)status="等待扩展读数";
        try{worker.execute(()->{
            Powertrain.Batch result=null;
            boolean refused=false,useGroups=grouped;
            String note="未返回可用分轴数据";
            try{
                String[] values=null;
                if(!useGroups)try{values=Adapter.batch(remote,context.getPackageName(),fields);}
                    catch(IllegalArgumentException|TransactionTooLargeException unsupported){useGroups=true;}
                if(values==null){
                    useGroups=true;
                    values=new String[fields.length];
                    // Never combine RPM and torque from different transactions.
                    for(int start=0;start<fields.length;start+=3){
                        if(token!=generation||SystemClock.elapsedRealtime()-stamp>900)break;
                        String[] group=Arrays.copyOfRange(fields,start,start+3);
                        String[] row;
                        try{row=Adapter.batch(remote,context.getPackageName(),group);}
                        catch(IllegalArgumentException|TransactionTooLargeException unsupported){continue;}
                        if(row!=null)System.arraycopy(row,0,values,start,3);
                    }
                }
                result=new Powertrain.Batch(stamp,fields,values);
                if(result.anyExtra())note=useGroups?"已收到分组候选读数，请核对单位":"已收到候选读数，请核对单位";
            }catch(SecurityException restricted){refused=true;note="车机拒绝扩展字段，不继续请求";}
            catch(RemoteException|RuntimeException failure){note="扩展字段读取失败，稍后重试";}
            final Powertrain.Batch done=result;
            final boolean deniedNow=refused,groupedNext=useGroups;
            final String description=note;
            ui.post(()->{
                busy=false;
                if(token!=generation||worker.isShutdown())return;
                split=groupedNext;denied=deniedNow;
                long now=SystemClock.elapsedRealtime();
                latest=done!=null&&done.fresh(now)?done:null;
                status=latest==null&&done!=null?"扩展读数已超时":description;
                if(latest==null||!latest.anyExtra()){
                    misses++;next=now+(misses>=3?30000:2000);
                    IssueLog.add(context,"动力数据","扩展读取",status);
                }else misses=0;
                changed.run();
            });
        });}catch(RejectedExecutionException closed){busy=false;}
    }
}
