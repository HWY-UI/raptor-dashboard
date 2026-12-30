package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.*;
import java.security.GeneralSecurityException;
import javax.net.ssl.SSLException;
import org.json.JSONObject;
import local.menglong.transfer.IssueLog;

/** Explicit, stoppable long-poll receiver. All decisions originate in the local foreground UI. */
public final class PushService extends Service {
    static final String PAGE="local.menglong.duorange.PUSH";
    private static final String OPEN="push.open",STOP="push.stop",CHANNEL="qh.computer";
    private static final Object RECEIVER=new Object();
    private static final int NOTICE=47;
    private static PushService current;
    private static WeakReference<PushControls> listener=new WeakReference<>(null);
    static PushStore.Item pending;
    static String state="电脑接收已关闭";
    static int revision;
    private final Object signal=new Object();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean stopped;
    private volatile StationTransport active;
    private String decision;
    private PushStore store;
    private String token;
    private NotificationManager notifications;
    private Thread thread;
    static void watch(PushControls view){listener=new WeakReference<>(view);}
    static void unwatch(PushControls view){if(listener.get()==view)listener.clear();}
    private static void refresh(){
        PushControls controls=listener.get();
        if(controls!=null)controls.render();
    }
    static boolean running(){return current!=null;}
    static void start(MainActivity host){
        if(running()||!host.canEdit())return;
        state="正在启动电脑接收…";refresh();
        try{host.startForegroundService(new Intent(host,PushService.class).setAction(OPEN));}
        catch(RuntimeException e){
            state="车机未允许接收服务，请检查后台权限";IssueLog.add(host,"电脑推送","启动",state,e);refresh();
        }
    }
    static void stop(){if(current!=null)current.finish("电脑接收已关闭");}
    static void decide(PushStore.Item item,boolean accept){
        PushService svc=current;
        if(svc==null||item==null||pending!=item)return;
        synchronized(svc.signal){
            svc.decision=accept?"received":"declined";svc.signal.notifyAll();
        }
        pending=null;state=accept?"准备接收…":"已拒收，正在回复电脑…";refresh();
    }
    static String reason(Throwable e){
        if(e instanceof StationTransport.Status){
            switch(((StationTransport.Status)e).code){
                case 401:return "电脑已解除配对，请重新配对";
                case 403:return "配对码无效或已过期，请在电脑换码";
                case 404:return "文件已撤回或过期";
                case 409:return "电脑队列或已配对设备数量达到上限";
                default:return "电脑服务拒绝了请求，请查看电脑端状态";
            }
        }
        if(e instanceof SSLException||e instanceof GeneralSecurityException)return "电脑证书、地址或时间不匹配，请核对指纹并重新配对";
        if(e instanceof SocketTimeoutException)return "连接超时，请检查热点隔离、端口与防火墙";
        if(e instanceof ConnectException||e instanceof NoRouteToHostException||e instanceof UnknownHostException)
            return "连不上电脑，请检查地址、网络和服务端口";
        if(e instanceof SecurityException)return "系统不允许此操作";
        if(e instanceof org.json.JSONException)return "无法识别电脑端响应，请核对两端版本";
        return "接收中断、内容校验失败或本机空间不足";
    }
    private Notification card(String text){
        int flags=PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open=PendingIntent.getActivity(this,NOTICE,new Intent(this,MainActivity.class).setAction(PAGE)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),flags);
        PendingIntent stop=PendingIntent.getService(this,NOTICE,new Intent(this,PushService.class).setAction(STOP),flags);
        return new Notification.Builder(this,CHANNEL).setContentTitle("自学习仪表 · 电脑推送")
            .setContentText(text).setSmallIcon(android.R.drawable.stat_sys_download_done).setOnlyAlertOnce(true)
            .setContentIntent(open).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"停止接收",stop).build()).build();
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent cmd,int flags,int startId){
        if(cmd==null||!OPEN.equals(cmd.getAction())){finish("电脑接收已关闭");return START_NOT_STICKY;}
        if(current==this)return START_NOT_STICKY;
        store=new PushStore(this);token=store.token();
        if(!store.paired()){finish("请先配对电脑");return START_NOT_STICKY;}
        try{
            IssueLog.install(this);
            notifications=getSystemService(NotificationManager.class);
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"电脑推送",NotificationManager.IMPORTANCE_LOW));
            Notification notice=card("正在连接电脑…");
            if(Build.VERSION.SDK_INT>=29)startForeground(NOTICE,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTICE,notice);
            current=this;state="正在连接电脑…";pending=null;refresh();
            thread=new Thread(()->{synchronized(RECEIVER){if(!stopped)loop();}},"QH computer receive");thread.start();
        }catch(RuntimeException blocked){
            IssueLog.add(this,"电脑推送","前台服务","系统拒绝启动",blocked);
            finish("车机未允许接收服务，请检查后台权限");
        }
        return START_NOT_STICKY;
    }
    private void display(String text,PushStore.Item offer,boolean changed,boolean notify){
        main.post(()->{
            if(current!=this||stopped)return;
            if(changed)revision++;
            if(!changed&&pending==offer&&state.equals(text))return;
            state=text;pending=offer;refresh();
            if(notify)try{notifications.notify(NOTICE,card(text));}catch(RuntimeException ignored){}
        });
    }
    static void hello(StationTransport api)throws Exception{
        JSONObject data=new JSONObject(api.hello());
        if(!"QinghuanPush".equals(data.getString("service"))||data.getInt("protocol")!=1)
            throw new IOException("电脑端版本不匹配");
    }
    private void loop(){
        int failures=0;
        boolean announce=true;
        store.prune();
        while(!stopped){
            try{
                if(active==null){
                    active=store.client();if(stopped)return;
                    hello(active);
                }
                sendReceipt();
                if(announce)display("电脑已连接，等待推送",null,false,true);
                announce=false;
                String raw=active.waitForOffer(token);
                if(stopped)return;
                if(raw==null){failures=0;continue;}
                PushStore.Item item=new PushStore.Item(raw);
                if(store.item(item.id)!=null){
                    if(!item.matches(store.item(item.id)))throw new IOException("重复的文件标识");
                    receipt(item,"received");continue;
                }
                String answer=waitForDecision(item);
                if(stopped)return;
                if("declined".equals(answer)){receipt(item,answer);announce=true;continue;}
                try{
                    receive(item);
                }catch(Exception e){
                    if(stopped)return;
                    IssueLog.add(this,"电脑推送","下载或校验",reason(e),e);
                    receipt(item,"failed");
                    display("接收失败，请在电脑点击重试",null,false,true);
                    continue;
                }
                if(stopped)return;
                display("接收并校验完成，文件已暂存",null,true,true);
                receipt(item,"received");failures=0;
            }catch(Exception e){
                if(stopped||e instanceof InterruptedException)return;
                if(e instanceof StationTransport.Status&&((StationTransport.Status)e).code==404){
                    display(reason(e),null,false,true);continue;
                }
                active=null;String problem=reason(e);
                IssueLog.add(this,"电脑推送","连接或回执",problem,e);
                if(e instanceof SSLException||e instanceof GeneralSecurityException||
                   e instanceof StationTransport.Status&&((StationTransport.Status)e).code==401){
                    main.post(()->{if(current==this)finish(problem);});return;
                }
                int seconds=Math.min(60,3<<Math.min(5,failures++));
                display(problem+"，"+seconds+" 秒后重连",null,false,true);announce=true;
                try{Thread.sleep(seconds*1000L);}catch(InterruptedException interrupted){return;}
            }
        }
    }
    private String waitForDecision(PushStore.Item item)throws Exception{
        synchronized(signal){decision=null;}
        display("电脑有新文件，请停车后确认",item,false,true);
        while(!stopped){
            synchronized(signal){
                if(decision==null)signal.wait(20000);
                if(decision!=null)return decision;
            }
            if(stopped)break;
            if(!item.matches(new PushStore.Item(active.pending(token,item.id))))throw new IOException("文件信息已变更");
        }
        throw new InterruptedException();
    }
    private void receive(PushStore.Item item)throws Exception{
        File tmp=store.prepare(item);
        try{
            final long[] last={0};
            active.download(token,item.id,item.bytes,item.hash,tmp,bytes->{
                long now=SystemClock.elapsedRealtime();
                if(now-last[0]>450){last[0]=now;display("正在接收　"+(bytes*100/item.bytes)+"%",null,false,false);}
            });
            if(!stopped)store.save(item,tmp);
        }finally{tmp.delete();}
    }
    private void receipt(PushStore.Item item,String result)throws Exception{
        if(stopped||!token.equals(store.token()))return;
        store.pair.edit().putString("receipt",item.id+"."+result).apply();
        sendReceipt();
    }
    private void sendReceipt()throws Exception{
        String pending=store.pair.getString("receipt","");
        if(!pending.matches("[0-9a-f]{32}\\.(received|declined|failed)"))return;
        try{active.acknowledge(token,pending.substring(0,32),pending.substring(33));}
        catch(StationTransport.Status missing){if(missing.code!=404)throw missing;}
        if(token.equals(store.token()))store.pair.edit().remove("receipt").apply();
    }
    private void close(){
        stopped=true;
        if(thread!=null)thread.interrupt();
        StationTransport client=active;if(client!=null)client.cancel();
        main.removeCallbacksAndMessages(null);
    }
    private void finish(String result){
        close();if(current==this||current==null){current=null;state=result;pending=null;revision++;refresh();}
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onTimeout(int id,int type){finish("系统已暂停接收，可从传文件页重新开启");}
    @Override public void onDestroy(){
        if(!stopped)close();
        if(current==this){current=null;state="电脑接收已关闭";pending=null;revision++;refresh();}
        super.onDestroy();
    }
}
