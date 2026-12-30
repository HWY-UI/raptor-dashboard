package local.menglong.duorange;

import android.content.*;
import android.os.*;
import java.util.concurrent.*;

/** Bind only to the two named components, with this APK's real identity. */
final class CarRead {
    interface Motion {void update(long baseTime,String[] main,String[] addon);}
    interface Callback {void data(Engine.Frame f,String status);}
    static final String PKG="com.gwm.android.adapter.server", PLUGIN="com.gwm.gwmpluginserver";
    static final String START="gwm.android.intent.action.START_ADAPTER_SERVICE";
    static final String[] PERMS={"com.gwm.android.adapter.permission.GET_DATA",
        "com.gwm.app.vehicle.provider.READ","android.car.permission.CAR_VENDOR_EXTENSION"};
    void pollDrive(PowerReader reader,boolean wanted){
        reader.poll(primary.remote,primary.push,wanted&&!closed,primary.plan.blocked);
    }
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Context app;
    private final Callback callback;
    private final Motion motion;
    enum Scope { FULL, DIGITS, CAPACITY, DRIVE, ROAD }
    private volatile boolean fast;
    private volatile Scope demand=Scope.FULL;
    private Scope previousDemand=Scope.FULL;
    private ScheduledFuture<?> pending;
    private long due,ticket;
    volatile int socInput;
    volatile boolean requestOriginal;
    final Cabin.Reader cabin=new Cabin.Reader();
    void pollCabin(boolean selected){
        if(!closed)cabin.tick(primary.remote,primary.push,app.getPackageName(),selected,primary.plan.blocked);
    }
    private long nextFull,lastFast,baseTime=-1;
    private IBinder previousPrimary,previousPlugin;
    private static final String[] PLUGIN_SPEED={Signal.V_SPEED.id};
    private int fastCount;
    private final Endpoint primary=new Endpoint(false),plugin=new Endpoint(true);
    private volatile boolean closed;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(r->{
        Thread thread=new Thread(r,"DuoRange read");thread.setDaemon(true);return thread;
    });
    // Plugin transactions use a separate, bounded queue. An unavailable optional
    // peer may never prevent primary polling or accumulate a backlog of old frames.
    private final ThreadPoolExecutor peerWorker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<Runnable>(1),r->{Thread t=new Thread(r,"DuoRange plugin");t.setDaemon(true);return t;});
    private final java.util.concurrent.atomic.AtomicBoolean peerBusy=new java.util.concurrent.atomic.AtomicBoolean();
    private int slowCount;
    private volatile QueryStats stats;
    private boolean compactDelivered;
    boolean compactDelivered(){return compactDelivered;}
    boolean digitsOnly(){return demand!=Scope.FULL;}
    // A full frame arrives around once per second. Format the detailed report
    // only on demand, without keeping the raw strings or another vehicle frame.
    private static final class QueryStats {
        final int primaryCount,peerCount,hits,attempts,assist,assistAttempts,quick,late;
        final String plan;
        final boolean mismatch,pending;
        final long elapsed;
        private String report;
        QueryStats(Engine.Frame f,Sample s,String state,int quickReads,int timeouts,long took){
            primaryCount=f.count(0,Signal.PLUGIN);peerCount=f.count(Signal.PLUGIN,Signal.ALL.length);
            hits=s.singles;attempts=s.requests;assist=s.supplements;assistAttempts=s.supplementRequests;
            mismatch=s.mismatch;pending=f.pluginPending;plan=state;quick=quickReads;late=timeouts;elapsed=took;
        }
        String details(){
            if(report==null)report="有效字段 "+(primaryCount+peerCount)+"/"+Signal.ALL.length+" · 耗时 "+elapsed+" ms"+
                "\n主批次 "+(plan==null?"未连接":mismatch?"空或长度错误":"完整")+
                " · 扩展 "+(plan==null?"未连接":plan)+
                " · 单项补读 "+hits+"/"+attempts+" · 快读 "+quick+
                (assistAttempts>0?" · 辅助补读 "+assist+"/"+assistAttempts:"")+
                "\n车辆服务 "+primaryCount+" / "+Signal.PLUGIN+"　插件 "+peerCount+" / "+Signal.PLUGIN_IDS.length+
                (late==0?"":"　未及时返回 "+late+" 次")+(pending?"　等待插件车速":"");
            return report;
        }
    }
    CarRead(Context c,Callback cb,Motion listener){app=c.getApplicationContext();callback=cb;motion=listener;}
    void start(){
        callback.data(null,"连接长城车辆服务中");
        primary.bind();plugin.bind();
    }
    private static boolean digitSample(Scope scope){return scope!=Scope.FULL;}
    static boolean refreshImmediately(Scope old,Scope next){
        // The four trip fields travel with the next normal batch. Changing solely
        // their presence must not trigger a second read of all the core values.
        return old!=next&&!(digitSample(old)&&digitSample(next));
    }
    void setDemand(boolean frequent,Scope next){
        if(fast==frequent&&demand==next)return;
        boolean wake=(frequent&&!fast)||refreshImmediately(demand,next);
        fast=frequent;demand=next;
        if(wake)request(0);
    }
    // Time fast reads from their start. Never let four Binder costs push a full frame past its target.
    static long nextDelay(boolean quick,long start,long end,long fullAt){
        long remaining=fullAt-end;
        if(!quick||remaining<=0)return Math.max(188,remaining);
        long gap=188-Math.max(0,end-start);
        // Skip a missed fast slot rather than issuing a burst of catch-up calls on a slow head unit.
        return Math.min(remaining,gap<24?188:gap);
    }
    static boolean inDriveScope(Signal field){
        if(field.ordinal()<Signal.CORE||field.ordinal()>=Signal.PLUGIN)return true;
        for(String key:ReadPlan.DRIVE_KEYS)if(field.id.equals(key))return true;
        return false;
    }
    // Use the next required sample's deadline instead of waking five times a second
    // with no active endpoint. A binding or UI change can advance the deadline.
    private synchronized void request(long delay){
        if(closed||primary.remote==null&&plugin.remote==null)return;
        long at=SystemClock.elapsedRealtime()+delay;
        if(pending!=null){
            if(due<=at)return;
            pending.cancel(false);
        }
        due=at;final long id=++ticket;
        try{
            pending=worker.schedule(()->{
                synchronized(CarRead.this){
                    if(closed||ticket!=id)return;
                    pending=null;
                }
                long start=SystemClock.elapsedRealtime();
                try{poll();}
                finally{request(nextDelay(fast,start,SystemClock.elapsedRealtime(),nextFull));}
            },delay,TimeUnit.MILLISECONDS);
        }catch(RejectedExecutionException closing){pending=null;}
    }
    void close(){
        closed=true;cabin.close();primary.release();plugin.release();
        worker.shutdownNow();peerWorker.shutdownNow();ui.removeCallbacksAndMessages(null);
    }
    boolean denied(boolean peer){
        Endpoint link=peer?plugin:primary;
        return link.note.contains("未授权")||link.note.contains("拒绝")||link.plan.blocked;
    }
    String diagnostics(){
        QueryStats current=stats;
        return "适配服务　"+primary.note+"\n"+primary.push.summary()+
          "\n插件服务　"+plugin.note+"\n"+plugin.push.summary()+"\n"+(current==null?"等待首帧":current.details());
    }
    private final class Endpoint {
        final boolean isPlugin;
        final String pkg;
        volatile Adapter.Push push;
        final ReadPlan plan=new ReadPlan();
        volatile IBinder remote;
        volatile String note="未连接";
        int attempts;
        private volatile ServiceConnection binding;
        final Runnable retry=this::bind,expire=()->fail(binding,"连接超时",true);
        Endpoint(boolean secondary){
            isPlugin=secondary;pkg=secondary?PLUGIN:PKG;push=new Adapter.Push(secondary);
        }
        void bind(){
            if(closed||binding!=null)return;
            note="正在绑定";
            // Never re-enable an old binder callback if the same peer UID connects again.
            final Adapter.Push observer=new Adapter.Push(isPlugin);push=observer;
            ServiceConnection conn=new ServiceConnection(){
                @Override public void onServiceConnected(ComponentName name,IBinder b){
                    if(closed||this!=binding)return;
                    if(name==null||b==null||!pkg.equals(name.getPackageName())||!(PKG+".GwmAdapterService").equals(name.getClassName())){
                        fail(this,"服务组件不匹配",false);return;
                    }
                    Executor executor=isPlugin?peerWorker:worker;
                    try{executor.execute(()->verify(this,b,observer));}
                    catch(RejectedExecutionException unavailable){fail(this,"读取线程忙",true);}
                }
                @Override public void onServiceDisconnected(ComponentName n){fail(this,"连接中断",true);}
                @Override public void onBindingDied(ComponentName n){fail(this,"绑定失效",true);}
                @Override public void onNullBinding(ComponentName n){fail(this,"未提供接口",true);}
            };
            binding=conn;
            try{
                Intent intent=new Intent(START).setClassName(pkg,PKG+".GwmAdapterService");
                if(!app.bindService(intent,conn,Context.BIND_AUTO_CREATE)){fail(conn,"未找到可用服务",true);return;}
                ui.postDelayed(expire,8000);
            }catch(SecurityException denied){fail(conn,"车机未授权",false);}
            catch(RuntimeException problem){fail(conn,"绑定失败 · "+problem.getClass().getSimpleName(),true);}
        }
        void verify(ServiceConnection conn,IBinder b,Adapter.Push observer){
            if(closed||binding!=conn)return;
            try{
                if(!Adapter.DESCRIPTOR.equals(b.getInterfaceDescriptor())){
                    postFailure(conn,"接口描述不匹配",false);return;
                }
                plan.reset();
                String mode="仅轮询";
                try{
                    int uid=app.getPackageManager().getApplicationInfo(pkg,0).uid;
                    if(closed||binding!=conn)return;
                    observer.bind(uid);
                    if(closed||binding!=conn){observer.bind(-1);return;}
                    if(Adapter.subscribe(b,app.getPackageName(),isPlugin?Signal.PLUGIN_IDS:
                            Signal.ids(0,Signal.PLUGIN),observer))mode="轮询和订阅";
                    else observer.bind(-1);
                }catch(Exception unsupported){observer.bind(-1);mode="仅轮询 · 订阅不可用";}
                if(closed||binding!=conn){observer.bind(-1);return;}
                String finalMode=mode;
                ui.post(()->{
                    if(closed||binding!=conn)return;
                    ui.removeCallbacks(expire);attempts=0;note="已连接 · "+finalMode;remote=b;request(0);
                });
            }catch(SecurityException denied){postFailure(conn,"车机未授权",false);}
            catch(RemoteException|RuntimeException err){postFailure(conn,"校验连接失败",true);}
        }
        void postFailure(ServiceConnection conn,String why,boolean again){
            if(!closed)ui.post(()->fail(conn,why,again));
        }
        void error(IBinder b,Exception e){
            if(b==null||remote!=b)return;
            boolean denied=e instanceof SecurityException;
            postFailure(binding,denied?"车机拒绝读取":"通信断开 · "+e.getClass().getSimpleName(),!denied);
        }
        void fail(ServiceConnection conn,String why,boolean again){
            if(closed||binding!=conn||conn==null)return;
            release();
            local.menglong.transfer.IssueLog.add(app,"车辆读取",isPlugin?"插件连接":"主服务连接",why);
            int sec=Math.min(60,2<<Math.min(attempts++,5));
            note=why+(again?" · "+sec+" 秒后重试":"");
            if(!isPlugin)callback.data(null,note);
            if(again)ui.postDelayed(retry,sec*1000L);
        }
        void release(){
            ServiceConnection old=binding;binding=null;remote=null;push.bind(-1);
            ui.removeCallbacks(retry);ui.removeCallbacks(expire);
            if(old!=null)try{app.unbindService(old);}catch(RuntimeException ignored){}
        }
    }
    static String[] read(IBinder b,String pkg)throws RemoteException{return Adapter.batch(b,pkg,Engine.IDS);}
    static String single(IBinder b,String pkg,String key)throws RemoteException{return Adapter.single(b,pkg,key);}


    /** Settles on the supported batch size for this connection. Never retries denied
     * optional requests until reconnect. Slot boundaries stay fixed on partial replies. */
    static final class ReadPlan {
        static final int STEP=12;
        static final int CHUNKS=(Signal.EXTRA_IDS.length+STEP-1)/STEP;
        static final String[][] KEYS=new String[CHUNKS][];
        static {
            for(int i=0;i<CHUNKS;i++)KEYS[i]=java.util.Arrays.copyOfRange(
                Signal.EXTRA_IDS,i*STEP,Math.min((i+1)*STEP,Signal.EXTRA_IDS.length));
        }
        // During confirmed digit projection or manual learning without a foreground
        // consumer. All twelve core and four plugin fields remain in their usual slots.
        static final Signal[] ENERGY={Signal.GEAR_ALT,Signal.HV,Signal.DOWN,Signal.READY,Signal.LOCK,
                                    Signal.CHARGE_MIN,Signal.PARK_CHARGE,Signal.V2L};
        static final String[] ENERGY_KEYS=new String[ENERGY.length];
        static final Signal[] HEALTH_FIELDS={Signal.TRIP,Signal.TRIP_EV,Signal.TRIP_GAS,Signal.RPM};
        static final String[] DRIVE_KEYS=new String[ENERGY.length+HEALTH_FIELDS.length+2];
        static final String[] ROAD_KEYS=new String[DRIVE_KEYS.length+2];
        static final String[] HEALTH_KEYS=new String[ENERGY.length+HEALTH_FIELDS.length];
        static {
            for(int i=0;i<ENERGY.length;i++)ENERGY_KEYS[i]=ENERGY[i].id;
            System.arraycopy(ENERGY_KEYS,0,HEALTH_KEYS,0,ENERGY.length);
            for(int i=0;i<HEALTH_FIELDS.length;i++)HEALTH_KEYS[i+ENERGY.length]=HEALTH_FIELDS[i].id;
            System.arraycopy(HEALTH_KEYS,0,DRIVE_KEYS,0,HEALTH_KEYS.length);
            DRIVE_KEYS[HEALTH_KEYS.length]=Signal.MOTOR.id;
            DRIVE_KEYS[HEALTH_KEYS.length+1]=Signal.POWER.id;
            System.arraycopy(DRIVE_KEYS,0,ROAD_KEYS,0,DRIVE_KEYS.length);
            ROAD_KEYS[DRIVE_KEYS.length]=Signal.SLOPE.id;
            ROAD_KEYS[DRIVE_KEYS.length+1]=Signal.ALT.id;
        }
        private boolean drive,noDrive,road,noRoad;
        private boolean noOriginal,withOriginal;
        boolean requestOriginal;
        private static final String[][] ORIGINAL=new String[Scope.values().length][];
        static {
            addOriginal(Scope.DIGITS,ENERGY_KEYS);addOriginal(Scope.CAPACITY,HEALTH_KEYS);
            addOriginal(Scope.DRIVE,DRIVE_KEYS);addOriginal(Scope.ROAD,ROAD_KEYS);
        }
        private static void addOriginal(Scope scope,String[] base){
            String[] extended=java.util.Arrays.copyOf(base,base.length+1);
            extended[base.length]=Signal.ORIG_E.id;ORIGINAL[scope.ordinal()]=extended;
        }
        private boolean small,noSingle,noFast,noSupport,noNarrow,narrow,health,noHealth;
        private volatile boolean blocked;
        // Try the documented single-field Bundle as a bounded fallback for missing readings.
        // Never infer them from dashboard pixels, mirror values or an earlier sample.
        static final Signal[] SUPPORT={Signal.GEAR_ALT,Signal.HV,Signal.DOWN,Signal.READY,Signal.LOCK};
        private final long[] missingUntil=new long[SUPPORT.length];
        private int skipMask,previous,knownEnergy;
        long retryAfter;
        void reset(){
            drive=noDrive=road=noRoad=noOriginal=withOriginal=false;
            small=blocked=noSingle=noFast=noSupport=noNarrow=narrow=health=noHealth=false;skipMask=previous=knownEnergy=0;retryAfter=0;
            java.util.Arrays.fill(missingUntil,0);
        }
        void supplement(Sample s,IBinder remote,String caller)throws RemoteException{
            if(blocked||noSingle||noSupport)return;
            for(int i=0;i<SUPPORT.length;i++){
                Signal field=SUPPORT[i];
                int n=field.ordinal()-Signal.CORE;
                if(Double.isFinite(field.parse(s.extra[n]))){missingUntil[i]=0;continue;}
                long now=SystemClock.elapsedRealtime();
                if(now-s.time>650||Thread.currentThread().isInterrupted())break;
                if(now<missingUntil[i])continue;
                s.supplementRequests++;
                try{
                    String value=single(remote,caller,field.id);
                    if(value==null){missingUntil[i]=now+15000;continue;}
                    s.extra[n]=value;s.paths[field.ordinal()]=Engine.Path.SINGLE;s.supplements++;
                    missingUntil[i]=0;
                }catch(DeadObjectException lost){throw lost;}
                catch(SecurityException denied){noSupport=true;break;}
                catch(RemoteException|RuntimeException unsupported){missingUntil[i]=now+15000;}
            }
        }
        String[] select(IBinder remote,String caller,long started,Scope scope)throws RemoteException{
            if(scope==Scope.ROAD&&noRoad)scope=Scope.DRIVE;
            road=scope==Scope.ROAD&&!noDrive;
            withOriginal=requestOriginal&&!noOriginal&&scope!=Scope.FULL;
            narrow=false;drive=road||scope==Scope.DRIVE&&!noDrive;health=drive||scope==Scope.CAPACITY&&!noHealth;
            if(scope!=Scope.FULL&&!((scope==Scope.DRIVE||scope==Scope.ROAD)&&noDrive)&&!noNarrow&&!blocked){
                String[] subset=null;
                try{subset=Adapter.batch(remote,caller,withOriginal?ORIGINAL[scope.ordinal()]:road?ROAD_KEYS:drive?DRIVE_KEYS:health?HEALTH_KEYS:ENERGY_KEYS);}
                catch(SecurityException denied){blocked=true;return null;}
                catch(IllegalArgumentException|TransactionTooLargeException bad){/* unsupported size */}
                if(subset!=null){
                    String[] out=new String[Signal.EXTRA_IDS.length];
                    if(withOriginal)out[Signal.ORIG_E.ordinal()-Signal.CORE]=subset[subset.length-1];
                    int present=0;
                    for(int i=0;i<ENERGY.length;i++){
                        Signal field=ENERGY[i];
                        out[field.ordinal()-Signal.CORE]=subset[i];
                        if(Double.isFinite(field.parse(subset[i])))present|=1<<i;
                    }
                    if(health)for(int i=0;i<HEALTH_FIELDS.length;i++)
                        out[HEALTH_FIELDS[i].ordinal()-Signal.CORE]=subset[ENERGY.length+i];
                    if(drive){
                        out[Signal.MOTOR.ordinal()-Signal.CORE]=subset[HEALTH_KEYS.length];
                        out[Signal.POWER.ordinal()-Signal.CORE]=subset[HEALTH_KEYS.length+1];
                    }
                    if(road){
                        out[Signal.SLOPE.ordinal()-Signal.CORE]=subset[DRIVE_KEYS.length];
                        out[Signal.ALT.ordinal()-Signal.CORE]=subset[DRIVE_KEYS.length+1];
                    }
                    if(present!=0&&(present&knownEnergy)==knownEnergy){
                        knownEnergy|=present;narrow=true;return out;
                    }
                }
                // Some firmware only implements the original full batch. Remember a
                // short / empty response and restore that path on this same binding.
                if(withOriginal){noOriginal=true;return select(remote,caller,started,scope);}
                if(road){noRoad=true;return select(remote,caller,started,Scope.DRIVE);}
                if(drive){
                    noDrive=true;drive=health=false;
                    return select(remote,caller,started,Scope.FULL);
                }
                if(health){
                    noHealth=true;health=false;
                    return select(remote,caller,started,Scope.DIGITS);
                }
                noNarrow=true;
            }
            String[] normal=extended(remote,caller,started);
            if(normal!=null){
                for(int i=0;i<ENERGY.length;i++){
                    Signal field=ENERGY[i];
                    if(Double.isFinite(field.parse(normal[field.ordinal()-Signal.CORE])))knownEnergy|=1<<i;
                }
            }
            return normal;
        }
        String[] extended(IBinder remote,String caller,long started)throws RemoteException{
            if(blocked)return null;
            if(!small){
                try{
                    String[] values=Adapter.batch(remote,caller,Signal.EXTRA_IDS);
                    if(values!=null)return values;
                }catch(SecurityException denied){blocked=true;return null;}
                catch(IllegalArgumentException|TransactionTooLargeException tooBig){/* try smaller batches */}
                small=true;
            }
            if(SystemClock.elapsedRealtime()>=retryAfter){skipMask=0;retryAfter=SystemClock.elapsedRealtime()+30000;}
            String[] result=new String[Signal.EXTRA_IDS.length];
            previous=0;
            for(int section=0;section<KEYS.length;section++){
                int bit=1<<section;
                if(Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()-started>900)break;
                if((skipMask&bit)!=0)continue;
                String[] values=null;
                try{values=Adapter.batch(remote,caller,KEYS[section]);}
                catch(SecurityException denied){blocked=true;break;}
                catch(IllegalArgumentException|TransactionTooLargeException unsupported){/* leave only this part empty */}
                if(values==null){skipMask|=bit;continue;}
                System.arraycopy(values,0,result,section*STEP,values.length);
                previous++;
            }
            return previous>0?result:null;
        }
        String state(){
            if(blocked)return "扩展读取未授权";
            return narrow?"后台精简 · "+((road?ROAD_KEYS:drive?DRIVE_KEYS:health?HEALTH_KEYS:ENERGY_KEYS).length+(withOriginal?1:0))+" 项":small?"分段 "+previous+"/"+CHUNKS:"整批";
        }
        String[] fastBatch(IBinder b,String caller,String[] keys)throws RemoteException{
            if(noFast||blocked||b==null)return null;
            try{
                String[] data=Adapter.batch(b,caller,keys);
                if(data==null)noFast=true;
                return data;
            }catch(SecurityException|IllegalArgumentException unsupported){noFast=true;return null;}
        }
    }

    // The production path is also exercised by the Android test binder.
    static final class Sample {
        String[] core,extra,vehicle;
        int singles,requests,supplements,supplementRequests;
        final Engine.Path[] paths=new Engine.Path[Signal.ALL.length];
        boolean mismatch,optionalMismatch,peerPending;
        Scope scope=Scope.FULL;
        int selectedSoc;
        static final int[] PRIORITY={10,11,0,2,3,4,1,5,6,7,8,9};
        long time;
        Sample(long at){time=at;}
        void main(IBinder b,String caller,Adapter.Push push,ReadPlan plan)throws RemoteException{
            try{core=read(b,caller);}
            catch(IllegalArgumentException malformed){core=null;}
            mismatch=core==null;
            if(mismatch)core=new String[Engine.IDS.length];
            else java.util.Arrays.fill(paths,0,Signal.CORE,Engine.Path.BATCH);
            extra=plan.select(b,caller,time,scope);
            optionalMismatch=extra==null;
            if(extra==null)extra=new String[Signal.EXTRA_IDS.length];
            else java.util.Arrays.fill(paths,Signal.CORE,Signal.PLUGIN,plan.small&&!plan.narrow?Engine.Path.SPLIT:Engine.Path.BATCH);
            long now=SystemClock.elapsedRealtime();
            time=Math.min(push.drain(core,0,time,now,paths),push.drain(extra,Signal.CORE,time,now,paths));
            for(int i:PRIORITY){
                if(plan.noSingle)break;
                if(Double.isFinite(Signal.ALL[i].parse(core[i])))continue;
                if(i==1&&selectedSoc!=2&&Double.isFinite(Signal.SOC.parse(core[0])))continue;
                if(i==0&&selectedSoc!=1&&Double.isFinite(Signal.SOC_ALT.parse(core[1])))continue;
                if(Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()-time>1500)break;
                requests++;
                try{
                    String value=single(b,caller,Engine.IDS[i]);
                    if(value!=null){core[i]=value;singles++;paths[i]=Engine.Path.SINGLE;}
                }catch(DeadObjectException dead){throw dead;}
                catch(SecurityException denied){if(mismatch)throw denied;plan.noSingle=true;break;}
                catch(RemoteException|RuntimeException malformed){/* skip this unsupported field */}
            }
            plan.supplement(this,b,caller);
        }
        void plugin(IBinder b,String caller,Adapter.Push push)throws RemoteException{
            vehicle=Adapter.batch(b,caller,Signal.PLUGIN_IDS);
            if(vehicle==null)vehicle=new String[Signal.PLUGIN_IDS.length];
            else java.util.Arrays.fill(paths,Signal.PLUGIN,paths.length,Engine.Path.BATCH);
            time=push.drain(vehicle,Signal.PLUGIN,time,SystemClock.elapsedRealtime(),paths);
            if(!Double.isFinite(Signal.V_SPEED.parse(vehicle[0]))&&SystemClock.elapsedRealtime()-time<1500){
                vehicle[0]=single(b,caller,Signal.V_SPEED.id);
                if(vehicle[0]!=null)paths[Signal.PLUGIN]=Engine.Path.SINGLE;
            }
        }
        void include(Sample peer){
            vehicle=peer.vehicle;time=Math.min(time,peer.time);
            System.arraycopy(peer.paths,Signal.PLUGIN,paths,Signal.PLUGIN,Signal.PLUGIN_IDS.length);
        }
        Engine.Frame frame(){return new Engine.Frame(core,extra,vehicle,time,peerPending,paths);}
    }
    private Future<Sample> requestPeer(IBinder b,long at,boolean quick){
        if(b==null||closed||!peerBusy.compareAndSet(false,true))return null;
        final Adapter.Push observer=plugin.push;
        try{
            return peerWorker.submit(()->{
                try{
                    if(closed||plugin.remote!=b||plugin.push!=observer)return null;
                    Sample peer=new Sample(at);
                    if(quick)peer.vehicle=plugin.plan.fastBatch(b,app.getPackageName(),PLUGIN_SPEED);
                    else peer.plugin(b,app.getPackageName(),observer);
                    return closed||plugin.remote!=b||plugin.push!=observer?null:peer;
                }catch(Exception error){if(plugin.push==observer)plugin.error(b,error);return null;}
                finally{peerBusy.set(false);}
            });
        }catch(RejectedExecutionException rejected){peerBusy.set(false);return null;}
    }
    private static Sample takePeer(Future<Sample> job,long started,int budget){
        if(job==null)return null;
        long left=Math.max(0,budget-(SystemClock.elapsedRealtime()-started));
        try{return job.get(left,TimeUnit.MILLISECONDS);}
        catch(InterruptedException stop){Thread.currentThread().interrupt();return null;}
        catch(TimeoutException|ExecutionException|CancellationException unavailable){return null;}
    }
    private void motion(IBinder a,IBinder b,long now){
        if(!fast||baseTime<0||a!=previousPrimary||b!=previousPlugin||now-baseTime>1450||now-lastFast<175)return;
        lastFast=now;
        String caller=app.getPackageName();
        final Adapter.Push first=primary.push,second=plugin.push;
        Future<Sample> job=requestPeer(b,now,true);
        String[] main;
        try{main=primary.plan.fastBatch(a,caller,Signal.FAST_IDS);}
        catch(Exception e){if(first==primary.push)primary.error(a,e);return;}
        Sample peer=takePeer(job,now,55);
        String[] addon=peer==null?null:peer.vehicle;
        if(main==null&&addon==null)return;
        final long base=baseTime;
        fastCount++;
        ui.post(()->{
            if(!closed&&a==primary.remote&&first==primary.push&&SystemClock.elapsedRealtime()-now<=450)
                motion.update(base,main,b==plugin.remote&&second==plugin.push?addon:null);
        });
    }
    private void poll(){
        if(closed)return;
        IBinder a=primary.remote,b=plugin.remote;
        if(a==null&&b==null)return;
        long at=SystemClock.elapsedRealtime();
        Scope requested=demand;
        if(at<nextFull&&a==previousPrimary&&b==previousPlugin&&!refreshImmediately(previousDemand,requested)){motion(a,b,at);return;}
        previousDemand=requested;
        nextFull=at+940;
        previousPrimary=a;previousPlugin=b;baseTime=-1;
        final Adapter.Push first=primary.push,second=plugin.push;
        Future<Sample> job=requestPeer(b,at,false);
        Sample sample=new Sample(at);sample.selectedSoc=socInput;sample.scope=requested;
        primary.plan.requestOriginal=requestOriginal;
        if(a!=null){
            try{sample.main(a,app.getPackageName(),first,primary.plan);}
            catch(Exception err){if(first==primary.push)primary.error(a,err);return;}
        }
        if(closed||a!=primary.remote||first!=primary.push)return;
        if(b!=null){
            Sample peer=takePeer(job,at,420);
            if(peer!=null)sample.include(peer);
            else{sample.peerPending=true;slowCount++;}
        }
        if(closed)return;
        long elapsed=SystemClock.elapsedRealtime()-at;
        baseTime=sample.time;
        final int fastReads=fastCount,late=slowCount;
        final String plan=a==null?null:primary.plan.state();
        final boolean sampledCompact=a!=null&&primary.plan.narrow;
        // Decode 99 fields and vectors on the polling worker. Do not delay
        // timestamp/UID checks at delivery or use a superseded plugin sample.
        final Engine.Frame parsed=sample.frame();
        final QueryStats report=new QueryStats(parsed,sample,plan,fastReads,late,elapsed);
        ui.post(()->{
            if(closed||a!=primary.remote||first!=primary.push)return;
            Engine.Frame frame=parsed;
            if(b!=plugin.remote||second!=plugin.push){
                sample.vehicle=null;
                sample.peerPending=plugin.remote!=null;
                frame=sample.frame();
                stats=new QueryStats(frame,sample,plan,fastReads,late,elapsed);
            }else stats=report;
            String status=a==null?primary.note:frame.hasLevel()?"已读取车辆数据":
                sample.mismatch?"批量返回异常，补读未取得油电量":"未收到有效电量或油量";
            compactDelivered=sampledCompact;
            callback.data(frame,status);
        });
    }
}
