package local.menglong.duorange;

import android.app.*;
import local.menglong.transfer.IssueLog;
import android.content.*;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.provider.Settings;
import android.view.Display;
import java.util.*;

public final class RangeService extends Service implements DisplayManager.DisplayListener {
    static final String START="duo.start",BOOT="duo.boot",STOP="duo.stop",CLIMATE="duo.climate",CHANNEL="duo.live";
    static final String PREF="two.v2";
    final class Local extends Binder {RangeService service(){return RangeService.this;}}
    final Local local=new Local();
    final Handler ui=new Handler(Looper.getMainLooper());
    Engine engine=new Engine();
    final Engine.DriveLock drive=new Engine.DriveLock();
    final Projector window=new Projector(()->end("目标窗口已关闭"));
    final Runnable timeout=this::finishTrial;
    final Runnable ticker=new Runnable(){
        public void run(){
            tick();
            // Keep the 500 ms safety/watchdog interval for any live vehicle, display,
            // charge, projection or background learning. Only disconnected idle screens sleep longer.
            boolean idle=raw==null&&!active&&!awaitHigh&&!bootPending&&
                !pref.getBoolean("hvac",false)&&!pref.getBoolean("bubble",false)&&
                !pref.getBoolean("sound",false)&&!pref.getBoolean("exterior",false);
            postGuard(idle?(notifyUi==null?2000:1000):500);
        }
    };
    // A full delivery already calls tick() synchronously. In the background,
    // count that check toward the watchdog, without moving the reader's deadline.
    private void postGuard(long delay){
        if(active&&raw!=null){
            long age=SystemClock.elapsedRealtime()-raw.time;
            delay=Math.min(delay,Engine.TTL+1-age);
        }
        ui.postDelayed(ticker,Math.max(1,delay));
    }
    private CarRead link;
    private PowerReader driveReader;
    private final Powertrain.Cache driveValues=new Powertrain.Cache();
    private int foregroundMetrics,restoreMask;
    private final CustomData.Cache customValues=new CustomData.Cache();
    private boolean drivePanel,readExtra,useExtra;
    private String driveConfig="";
    private int approved;
    private Powertrain.Batch rawDrive,approvedDrive;
    Dock dock;
    SoundPlayer audio;
    Engine.Frame raw;
    Engine.Params params;
    Engine.Pair live=Engine.NONE;
    SharedPreferences pref;
    DisplayManager dm;
    Runnable notifyUi;
    String status="正在连接",notice="";
    boolean active,trial,sustained,receivedLevel,calibrating;
    private Positions liveOrigin;
    // A manual foreground-service session, never persisted or started on boot.
    boolean backgroundStudy;
    private long missingSince=-1;
    private static final long STUDY_GRACE=30000L;
    int target=-1;
    Positions layout;
    long until;
    private boolean isOverlay,awaitHigh,bootPending,started;
    private long lowSince=-1,bootDeadline,lastVoltage=-1;
    private int savedRevision,savedHealth,savedGrade,savedReserve;
    private double savedE=Engine.NA,savedG=Engine.NA;
    private static final String HEALTH_STATE="battery.capacity.1";
    private static final String SAMPLE_STATE="consumption.window.1";
    private String screenName="";
    private ProjectionUsage measuring;
    String lastProjectionUsage="";
    private int rotation;
    private boolean wasParked,fullPark,confirmLow;
    @Override public IBinder onBind(Intent i){return local;}
    @Override public void onCreate(){
        super.onCreate();pref=getSharedPreferences(PREF,0);Profiles.migrate(pref);params=loadParams(pref);
        loadMemory();
        dm=getSystemService(DisplayManager.class);dm.registerDisplayListener(this,ui);
        dock=new Dock(this);audio=new SoundPlayer(this);
        Telemetry.restore(this);
        UpdateNotice.bind(this);
        reconnect();ui.post(ticker);
    }
    private void loadMemory(){
        engine=new Engine();savedGrade=0;savedReserve=0;
        engine.reserve.enabled=pref.getBoolean(Profiles.key(pref,"reserveLearn"),true);
        if(!engine.reserve.restore(pref.getString(Profiles.key(pref,"reserveHistory"),"")))
            IssueLog.add(this,"纯电续航","读取保留点","记录格式异常，沿用手填值");
        engine.grade.enabled=pref.getBoolean(Profiles.key(pref,"gradeEnabled"),true);
        if(!engine.grade.restore(pref.getString(Profiles.key(pref,"gradeHistory"),"")))
            IssueLog.add(this,"长坡续航","读取历史","坡段记录格式异常，未采用");
        engine.lastE=RangeStore.get(pref,Profiles.key(pref,"lastE"),Engine.NA);
        engine.lastG=RangeStore.get(pref,Profiles.key(pref,"lastG"),Engine.NA);
        if(!Learning.validRate(Learning.ELECTRIC,engine.lastE))engine.lastE=Engine.NA;
        if(!Learning.validRate(Learning.FUEL,engine.lastG))engine.lastG=Engine.NA;
        savedE=engine.lastE;savedG=engine.lastG;savedRevision=savedHealth=0;
        try{
            String data=pref.getString(Profiles.key(pref,SAMPLE_STATE),"");
            if(!data.isEmpty()&&!engine.learner.restore(data))engine.learning="进度记录异常，已忽略";
        }catch(ClassCastException bad){engine.learning="进度记录异常，已忽略";}
        try{
            String data=pref.getString(Profiles.key(pref,HEALTH_STATE),"");
            if(!data.isEmpty()&&!engine.health.restore(data,params)){
                engine.health.reason=engine.health.lastRejected="容量记录异常，等待新样本";
            }
        }catch(ClassCastException bad){engine.health.reason="容量记录异常，等待新样本";}
    }
    boolean maySwitch(){
        return !active&&!backgroundStudy&&!awaitHigh&&!bootPending&&!moving()&&(raw==null||parked());
    }
    boolean switchProfile(int slot){
        if(!maySwitch()||slot<0||slot>=Profiles.COUNT)return false;
        if(Profiles.current(pref)==slot)return true;
        engine.grade.end(System.currentTimeMillis(),"切换车辆档案");
        engine.learner.disconnected("切换车辆档案",System.currentTimeMillis());persist();
        pref.edit().putInt("vehicleSlot",slot).remove("confirmed").apply();
        receivedLevel=false;fullPark=false;raw=null;live=Engine.NONE;
        params=loadParams(pref);loadMemory();reconnect();return true;
    }
    void healthChanged(){persist();tick();}
    static String layoutKey(Display d,Point size){
        return d==null?"draft":"d."+d.getDisplayId()+"."+d.getName()+"."+size.x+"x"+size.y+".";
    }
    static Engine.Params loadParams(SharedPreferences p){
        return RangeStore.restore(p);
    }
    void save(Engine.Params a){
        if(!a.legal()||moving())return;
        engine.grade.end(System.currentTimeMillis(),"续航参数已更新");
        RangeStore.save(pref,a);
        if(a.cutoff!=params.cutoff){engine.resetWindow("保留电量已更改");engine.health.pause("保留点已变更");}
        if(a.capacity!=params.capacity){engine.reserve.clear();engine.health.clear();engine.health.reason="电池容量已改变，重新采样";}
        params=a;persist();tick();
    }
    int socInput(){return Engine.socChoice(pref.getInt(Profiles.socKey(pref),0));}
    void reconnect(){
        engine.reserve.interrupt();
        engine.grade.end(System.currentTimeMillis(),"等待车辆服务连接");
        if(link!=null)link.close();
        if(driveReader!=null)driveReader.close();
        driveReader=new PowerReader(this,this::onDriveData);
        loadDriveOptions();
        engine.health.disconnected("等待读车服务");engine.learner.disconnected("重连车辆服务",System.currentTimeMillis());persist();raw=null;live=Engine.NONE;status="正在连接";
        link=new CarRead(this,this::receive,this::motion);link.socInput=socInput();link.start();tick();
    }
    void loadDriveOptions(){
        readExtra=pref.getBoolean(Profiles.key(pref,"driveRead"),false);
        approved=pref.getInt(Profiles.key(pref,"driveApproved"),0)&511;
        useExtra=readExtra&&approved!=0&&pref.getBoolean(Profiles.key(pref,"driveVerified"),false);
        rawDrive=approvedDrive=null;
        driveConfig=pref.getString(Profiles.key(pref,"driveFields"),"");
        try{driveReader.configure(driveConfig);}
        catch(IllegalArgumentException invalid){
            readExtra=useExtra=false;driveReader.configure("");
            IssueLog.add(this,"动力数据","字段","配置无效，扩展读取已关闭");
        }
        if(link!=null)readDemand();
    }
    void previewDrive(int mask,boolean panel){
        if(mask==foregroundMetrics&&panel==drivePanel)return;
        foregroundMetrics=mask;drivePanel=panel;readDemand();
    }
    private int driveDemand(){
        int mask=bootPending?restoreMask:0;
        if(layout!=null&&(active||awaitHigh)&&!trial)mask|=layout.demand();
        if(notifyUi!=null)mask|=drivePanel?Powertrain.ALL:foregroundMetrics;
        return mask;
    }
    Powertrain.Batch driveBatch(long now){return driveReader==null?null:driveReader.current(now);}
    String driveNote(long now){return driveReader==null?"等待连接":driveReader.status(now);}
    int confirmedDrive(){return useExtra?approved:0;}
    private Powertrain.Batch allowedBatch(long now){
        Powertrain.Batch current=useExtra?driveBatch(now):null;
        if(current!=rawDrive){
            rawDrive=current;approvedDrive=current==null?null:current.approved(approved);
        }
        return approvedDrive;
    }
    Engine.Pair digits(Positions pos,long now){
        if(pos==null)return live;
        if(pos.demand()==0)return addLevels(pos,live,now);
        Powertrain.Batch batch=allowedBatch(now);
        Engine.Pair base=pos.driveMask==0?live:driveValues.make(live,pos.driveMask,raw,batch,now,useExtra);
        return addLevels(pos,pos.count==0?base:customValues.make(pos,base,raw,cabin(),batch,now,useExtra,pref.getBoolean("reverse",true)),now);
    }
    private Engine.Pair addLevels(Positions p,Engine.Pair values,long now){
        if(!p.usesLevels()||raw==null||!raw.fresh(now))return values;
        return values.withLevels(raw.soc,raw.tank);
    }
    private void onDriveData(){
        if(active&&!trial&&layout!=null&&layout.demand()!=0||bootPending)tick();
        else if(notifyUi!=null)changed();
    }
    void motion(long sampleTime,String[] main,String[] plugin){
        long now=SystemClock.elapsedRealtime();
        if(raw==null||raw.time!=sampleTime||now-sampleTime>1450||!raw.fresh(now))return;
        Engine.Frame previous=raw;raw=raw.motion(main,plugin);
        // A quick poll still checks expiry above. Identical values cannot change the
        // speed lock, display or current gear. Time-based work has its own ticker.
        if(raw==previous)return;
        // Fast frames can latch driving but may never grant or restore parking.
        if(raw.moving()){
            rollbackLive();
            cancelProjectionUsage("检测到移动");
            drive.observe(raw,now);
            UpdateNotice.refresh();
            if(!pref.getBoolean("driveLock",false))pref.edit().putBoolean("driveLock",true).apply();

            if(trial){end("车辆离开驻车状态，试投已取消");return;}
        }
        if(pref.getBoolean("exterior",false))audio.tick(now);
        if(active&&!trial&&layout!=null&&layout.demand()!=0&&!confirmLow&&screenOk())draw();
        if(notifyUi!=null&&(raw.moving()||drivePanel||(foregroundMetrics&CustomData.FAST)!=0))changed();
    }
    void receive(Engine.Frame f,String message){
        long now=SystemClock.elapsedRealtime();
        if(f!=null)f=f.selectSoc(socInput());
        raw=f;status=message;fullPark=f!=null&&f.parked(now);
        if(f!=null&&f.fresh(now)){
            receivedLevel|=f.hasLevel()||f.has(Signal.SOC)||f.has(Signal.SOC_ALT);
            drive.observe(f,now);
            if(f.moving()&&!pref.getBoolean("driveLock",false))pref.edit().putBoolean("driveLock",true).apply();
            if(fullPark&&pref.getBoolean("driveLock",false))pref.edit().putBoolean("driveLock",false).apply();
            engine.observe(f,params,now,System.currentTimeMillis());
            persist();
            audio.accept(f,now);
        }else{
            engine.reserve.interrupt();
            engine.grade.end(System.currentTimeMillis(),"车况中断，已恢复日常值");
            engine.health.disconnected("车况中断或过期");engine.learner.disconnected("车况中断或过期",System.currentTimeMillis());persist();audio.disconnected();
        }
        tick();
        if(active&&sustained&&!trial&&notifyUi==null&&raw!=null&&link!=null&&link.digitsOnly()
                &&!confirmLow&&measuring==null&&!pref.getBoolean("voltage",false)
                &&!pref.getBoolean("bubble",false)){
            ui.removeCallbacks(ticker);
            postGuard(500-(SystemClock.elapsedRealtime()-now));
        }
    }
    void persist(){
        boolean rates=savedRevision!=engine.learner.revision||Double.compare(savedE,engine.lastE)!=0||
            Double.compare(savedG,engine.lastG)!=0;
        boolean health=savedHealth!=engine.health.revision;
        boolean grade=savedGrade!=engine.grade.revision;
        boolean reserve=savedReserve!=engine.reserve.revision;
        if(!rates&&!health&&!grade&&!reserve)return;
        SharedPreferences.Editor e=pref.edit();
        if(reserve){
            e.putString(Profiles.key(pref,"reserveHistory"),engine.reserve.encode());
            e.putBoolean(Profiles.key(pref,"reserveLearn"),engine.reserve.enabled);
            savedReserve=engine.reserve.revision;
        }
        if(grade){
            e.putString(Profiles.key(pref,"gradeHistory"),engine.grade.encode());
            savedGrade=engine.grade.revision;
        }
        if(rates){
            String keyE=Profiles.key(pref,"lastE"),keyG=Profiles.key(pref,"lastG");
            if(Learning.validRate(Learning.ELECTRIC,engine.lastE))RangeStore.put(e,keyE,engine.lastE);
            else RangeStore.clear(e,keyE);
            if(Learning.validRate(Learning.FUEL,engine.lastG))RangeStore.put(e,keyG,engine.lastG);
            else RangeStore.clear(e,keyG);
            e.putString(Profiles.key(pref,SAMPLE_STATE),engine.learner.encode());
            savedRevision=engine.learner.revision;savedE=engine.lastE;savedG=engine.lastG;
        }
        if(health){
            e.putString(Profiles.key(pref,HEALTH_STATE),engine.health.encode(params));
            savedHealth=engine.health.revision;
        }
        e.apply();
    }
    void changeReserve(boolean enabled,boolean clear){
        if(moving())return;
        if(clear)engine.reserve.clear();else engine.reserve.enable(enabled);
        persist();tick();
    }
    void gradeEnabled(boolean enabled){
        if(moving())return;
        engine.grade.setEnabled(enabled,System.currentTimeMillis());
        pref.edit().putBoolean(Profiles.key(pref,"gradeEnabled"),enabled).apply();
        persist();tick();
    }
    void reset(){forget(-1);}
    void forget(int kind){
        if(moving()||kind < -1||kind>1)return;
        engine.grade.end(System.currentTimeMillis(),"油电记忆已更新");engine.learner.clear(kind);persist();tick();
    }
    void changed(){if(notifyUi!=null)notifyUi.run();}
    boolean moving(){return drive.locked()||pref.getBoolean("driveLock",false);}
    boolean parked(){return !moving()&&fullPark&&raw!=null&&raw.parked(SystemClock.elapsedRealtime());}
    Cabin.Snapshot cabin(){return link==null?null:link.cabin.current(SystemClock.elapsedRealtime());}
    int inputStatus(boolean plugin){
        if(link!=null&&link.denied(plugin))return ReadingBoard.DENIED;
        return ReadingBoard.missing(status,true);
    }
    String cabinStatus(){return link==null?"等待读车服务":link.cabin.note(SystemClock.elapsedRealtime());}
    boolean waitingForScreen(){return awaitHigh||bootPending;}
    void stopFromBubble(){
        if(moving())return;
        closeWindows();bootPending=false;notice="已通过悬浮按钮停止仪表";tick();
    }
    String diagnostics(){
        return link.diagnostics()+"\n"+(raw==null?"无新鲜数据":
            "帧龄 "+(SystemClock.elapsedRealtime()-raw.time)+" ms · "+(parked()?"P 挡静止":moving()?"驾驶锁定":"停车状态未知"))+
            "\n"+(active?"屏幕 "+target+" · "+(isOverlay?"悬浮窗":"Presentation")+
            " · "+(calibrating?"位置联动":trial?"试投":"投射")+" · "+window.count()+" 个数字窗口"+window.diagnostic():"未投射")+
            (notice.isEmpty()?"":"\n"+notice)+"\n"+dock.status()+"\n"+cabinStatus();
    }
    void settingsChanged(String key){
        if(key.equals("railMode")||key.equals("railMint"))return;
        if(key.equals("boot")&&bootPending&&!BootReceiver.enabled(pref)){end("已取消开机自启");return;}
        if(key.equals("socInput")){
            int choice=socInput();
            if(link!=null)link.socInput=choice;
            if(raw!=null)raw=raw.selectSoc(choice);
            engine.reserve.interrupt();
            engine.grade.end(System.currentTimeMillis(),"电量通道已切换");
            engine.resetWindow("动力电量来源已更改");engine.health.clear();persist();
            live=engine.calc(raw,params,SystemClock.elapsedRealtime());
        }
        if(key.startsWith("alpha")&&liveReady(target)){
            try{
                window.repaintOpacity(pref);
                if(liveOrigin==null&&savedDisplay(dm.getDisplay(target),isOverlay,layout))
                    pref.edit().putString("confirmed",signature(dm.getDisplay(target),isOverlay,layout)).apply();
                changed();return;
            }catch(RuntimeException unavailable){end("副屏权限变化，已结束投射");return;}
        }
        if(key.equals("socInput")||key.equals("overlay")||key.equals("alpha")||
            key.equals("alphaSplit")||key.equals("alphaE")||key.equals("alphaG")||key.equals("alphaL")||key.equals("alphaDrive")||key.equals("alphaCustom")){

            pref.edit().remove("confirmed").apply();
            if(active||awaitHigh||bootPending)end("显示设置已变更，可重新开始投射");
        }
        if(key.equals("hvac")||key.equals("bubble"))dock.setEnabled(true);
        if(key.equals("rules")||key.equals("sound")||key.equals("exterior")||key.equals("outsidelock")||key.equals("mediaChange"))audio.reset();
        tick();
    }
    boolean dataReady(long now){return dataReady(now,layout);}
    boolean dataReady(long now,Positions candidate){
        if(raw==null||!raw.fresh(now))return false;
        return candidate==null?live.available(false):candidate.hasData(digits(candidate,now));
    }
    boolean light(){return pref.getBoolean("economy",true);}
    void readDemand(){
        if(link==null)return;
        boolean exterior=pref.getBoolean("exterior",false);
        boolean reduced=light()&&notifyUi==null&&!trial&&!exterior&&
                (active||backgroundStudy)&&
                !pref.getBoolean("sound",false)&&!pref.getBoolean("hvac",false)&&
                !pref.getBoolean("dockSignals",false)&&!Telemetry.needed(pref);
        CarRead.Scope scope=CarRead.Scope.FULL;
        int mask=driveDemand();
        if(reduced&&(mask&CustomData.FULL)==0){
            boolean road=engine.grade.enabled&&raw!=null&&raw.speed>=3&&!raw.highOff&&!raw.plugged();
            scope=road?CarRead.Scope.ROAD:mask!=0?CarRead.Scope.DRIVE:engine.health.wantsTrip(raw,params)?CarRead.Scope.CAPACITY:CarRead.Scope.DIGITS;
        }
        link.requestOriginal=reduced&&engine.reserve.needsOriginal(raw);
        link.setDemand(active&&trial||exterior||(mask&(CustomData.FAST|(1<<Powertrain.ENGINE_RPM)|(1<<Powertrain.MOTOR_KW)))!=0,scope);
        if(driveReader!=null)link.pollDrive(driveReader,readExtra&&(mask&Powertrain.OPTIONAL)!=0&&raw!=null);
    }
    boolean canMeasureProjection(){
        return active&&sustained&&!trial&&!confirmLow&&window.count()>0&&parked();
    }
    void measureProjection(){
        if(!canMeasureProjection()||notifyUi!=null)return;
        lastProjectionUsage="";
        measuring=new ProjectionUsage(SystemClock.elapsedRealtime());
    }
    boolean measuringProjection(){return measuring!=null;}
    void cancelProjectionUsage(String reason){
        if(measuring==null)return;
        measuring=null;lastProjectionUsage="已取消后台测量 · "+reason;
    }
    private void checkProjectionUsage(long now){
        if(notifyUi!=null||!canMeasureProjection()){
            cancelProjectionUsage("未保持驻车和独立数字投射");return;
        }
        if(measuring.delayed(now)){cancelProjectionUsage("系统计时中断");return;}
        if(!measuring.step(now,raw.time,link!=null&&link.compactDelivered()))return;
        final String result=measuring.result(now);
        if(result==null){cancelProjectionUsage("有效采样不足");return;}
        measuring=null;lastProjectionUsage=result;
        // Take a single PSS snapshot after the timed window. A busy file worker
        // or a return to the console must not be labelled as background memory.
        LocalFiles.background(()->{
            if(SystemClock.elapsedRealtime()-now>1400)return;
            final long kb;
            try{kb=Debug.getPss();}catch(RuntimeException unavailable){return;}
            if(kb<=0)return;
            ui.post(()->{
                if(lastProjectionUsage==result&&notifyUi==null&&canMeasureProjection()&&
                   SystemClock.elapsedRealtime()-now<=2000)
                    lastProjectionUsage=result+"\n结束时进程 PSS　"+UsagePanel.mib(kb*1024);
            });
        });
    }
    void tick(){
        long now=SystemClock.elapsedRealtime();
        if(raw!=null&&!raw.fresh(now)){
            IssueLog.add(this,"车辆读取","过期","车况超时，已清空读数");
            engine.reserve.interrupt();
            engine.grade.end(System.currentTimeMillis(),"车况过期，已恢复日常值");
            raw=null;status="数据已过期，已隐藏读数";engine.health.disconnected("车况中断或过期");engine.learner.disconnected("车况中断或过期",System.currentTimeMillis());persist();audio.disconnected();
        }
        if(backgroundStudy){
            if(raw!=null&&(raw.highOff||raw.plugged()||raw.get(Signal.PARK_CHARGE)==1||raw.get(Signal.V2L)==1)){
                stopStudy("下电、插枪、充电或对外放电，已结束本次后台学习");
            }else if(raw==null||!raw.hasLevel()||!raw.has(Signal.ODO)||raw.pluginPending){
                if(missingSince<0)missingSince=now;
                else if(now-missingSince>=STUDY_GRACE)stopStudy("车况中断超过 30 秒，已结束本次后台学习");
            }else missingSince=-1;
        }
        if(link!=null)link.pollCabin(pref.getBoolean("dockSignals",false)&&raw!=null);
        readDemand();
        Telemetry.publish(raw);
        live=engine.calc(raw,params,now);
        if(bootPending)restore(now);
        UpdateNotice.refresh();
        if(liveOrigin!=null&&(!active||!parked()||notifyUi==null))rollbackLive();
        if(active||awaitHigh){
            if(!screenOk()){end("仪表屏已断开或尺寸改变");return;}
            if(trial&&(moving()||wasParked&&!parked())){end("车辆离开驻车状态或信号失效，试投已取消");return;}
            if(!trial){
                if(raw==null){end("车辆信号中断，已停止投射");return;}
                if(voltage(now)){cancelProjectionUsage("高压状态改变");dock.refresh();audio.tick(now);changed();return;}
                if(liveOrigin==null&&!dataReady(now)&&layout.demand()==0){end("暂无可靠估算值，已停止投射");return;}
            }
            draw();
        }
        if(measuring!=null)checkProjectionUsage(now);
        dock.refresh();audio.tick(now);changed();
    }
    /** High voltage may only resume a previously confirmed session. No wake or vehicle writes. */
    private boolean voltage(long now){
        if(!pref.getBoolean("voltage",false)){
            if(awaitHigh||confirmLow){end("已取消高压联动");return true;}lowSince=-1;return false;
        }
        double v=raw.get(Signal.HV);
        boolean recent=raw.has(Signal.HV)&&now-raw.time<=2000;
        boolean low=recent&&v<100&&parked()&&raw.get(Signal.CHARGE)==0;
        if(low){
            if(lowSince<0||now-lastVoltage>2000)lowSince=now;
            lastVoltage=now;
        }else lowSince=-1;
        if(!awaitHigh&&lowSince>=0&&now-lowSince>=3000){
            awaitHigh=true;active=false;confirmLow=false;
            window.close();notice="高压下电，已暂停显示";return true;
        }
        // If only EV range was available, low HV invalidates the last number
        // immediately. Remove its window but finish confirming the voltage transition.
        if(!awaitHigh&&low&&(confirmLow||!dataReady(now))){
            if(!confirmLow){window.close();}
            confirmLow=true;notice="高压下降，已隐藏读数，等待复核";return true;
        }
        if(confirmLow){
            confirmLow=false;
            if(!recent||v<=100||!dataReady(now)){
                end("未取得稳定电压或有效数字，已停止投射");return true;
            }
            notice="已确认可用的车辆信号";
        }
        if(awaitHigh){
            if(!recent||v<=100||!dataReady(now))return true;
            awaitHigh=false;active=true;notice="已恢复已确认的仪表显示";
        }
        return false;
    }
    boolean screenOk(){
        try{
            Display d=dm.getDisplay(target);
            if(!Projector.eligible(d)||!d.getName().equals(screenName)||d.getRotation()!=rotation||
                (isOverlay&&!Settings.canDrawOverlays(this)))return false;
            Point p=Projector.pixels(d);return layout!=null&&layout.w==p.x&&layout.h==p.y&&layout.safe();
        }catch(RuntimeException bad){return false;}
    }
    void draw(){
        try{
            Engine.Pair pair=trial?Projector.placeholders(layout,false):digits(layout,SystemClock.elapsedRealtime());
            if(!layout.hasData(pair)){window.close();notice="所选读数暂不可用，恢复后继续显示";return;}
            if(window.count()==0&&!trial)notice="数字投射中";
            if(window.count()==0)window.open(this,dm.getDisplay(target),isOverlay,layout,pair,
                Projector.opacity(pref,0),Projector.opacity(pref,1),Projector.opacity(pref,2));
            else if(!window.unchanged(layout,pair))window.update(layout,pair);
        }catch(RuntimeException error){IssueLog.add(this,"投射","窗口异常","副屏或权限发生变化",error);end("显示已停止 · "+error.getClass().getSimpleName());}
    }
    /** The active, known secondary screen is the only possible live editing target. */
    boolean liveReady(int id){
        return active&&!trial&&!calibrating&&!confirmLow&&target==id&&layout!=null&&notifyUi!=null&&parked()&&screenOk();
    }
    boolean liveDraft(){return liveOrigin!=null;}
    boolean updateLive(int id,Positions p,boolean save){
        if(p==null||!liveReady(id)||!p.safe()||layout.w!=p.w||layout.h!=p.h)return false;
        boolean different=!layout.sameGeometry(p);
        if(different){
            if(!save&&liveOrigin==null)liveOrigin=layout;
            layout=new Positions(p);
            if(liveOrigin!=null&&liveOrigin.sameGeometry(p))liveOrigin=null;
            readDemand();draw();
        }
        if(!active)return false;
        if(save){
            liveOrigin=null;
            Display screen=dm.getDisplay(target);
            if(savedDisplay(screen,isOverlay,p))
                pref.edit().putString("confirmed",signature(screen,isOverlay,p)).apply();
        }
        return true;
    }
    void rollbackLive(){
        if(liveOrigin==null)return;
        layout=liveOrigin;liveOrigin=null;
        if(active&&!trial&&screenOk()){
            readDemand();
            if(raw!=null&&raw.fresh(SystemClock.elapsedRealtime()))draw();else window.close();
        }
    }
    void move(Positions p){
        if(!active||!trial||moving()||!p.safe()||p.w!=layout.w||p.h!=layout.h)return;
        if(!screenOk()){end("副屏发生变化，已撤下定位短线");return;}
        if(layout.sameGeometry(p))return;
        layout=new Positions(p);draw();
    }
    private String signature(Display d,boolean over,Positions pos){
        if(!Projector.eligible(d))return "";
        return "digits/3/"+layoutKey(d,Projector.pixels(d))+"r"+d.getRotation()+over+pos.signature()
            +"/"+Projector.opacity(pref,0)+","+Projector.opacity(pref,1)+","+Projector.opacity(pref,2)
            +(pos.demand()==0?"":"/"+Projector.opacity(pref,Positions.BASE)+"/"+confirmedDrive()+"/"+driveConfig)
            +(pos.count==0?"":"/"+Projector.opacity(pref,Positions.FIXED)+"/"+pref.getBoolean("reverse",true));
    }
    void leaveEditor(){
        rollbackLive();foregroundMetrics=0;drivePanel=false;
        if(trial)end("试投已取消");
        readDemand();
    }
    private void finishTrial(){
        if(!active||!trial)return;
        if(!screenOk()||moving()||wasParked&&!parked()||notifyUi==null){end("试投已取消");return;}
        if(calibrating){stopCalibration("联动对位已结束，应用后可直接投射");return;}
        closeWindows();
        notice="试投已结束，点「开始投射」显示实际数字";changed();
    }
    /** Alignment uses placeholders only. It never authorizes boot restoration. */
    void stopCalibration(String message){
        if(!calibrating)return;
        closeWindows();notice=message;changed();
    }
    boolean calibrate(Display d,boolean over,Positions pos){
        if(notifyUi==null){
            notice="请保持中控在前台，再联动对位";return false;
        }
        return open(d,over,pos,true,true);
    }
    boolean show(Display d,boolean over,Positions pos,boolean test){
        return open(d,over,pos,test,false);
    }
    private boolean savedDisplay(Display d,boolean over,Positions pos){
        if(pref.getInt("screen",-1)!=d.getDisplayId()||!d.getName().equals(pref.getString("screenName",""))||
           over!=pref.getBoolean("overlay",false))return false;
        Point size=Projector.pixels(d);
        if(pos.w!=size.x||pos.h!=size.y)return false;
        String key=layoutKey(d,size);
        if(pref.getInt(key+"rotation",d.getRotation())!=d.getRotation())return false;
        if(!pref.contains(key+"x0"))return signature(d,over,pos).equals(pref.getString("confirmed",""));
        Positions saved=Positions.load(pref,key,size.x,size.y);
        return saved.safe()&&pos.sameGeometry(saved);
    }
    private boolean open(Display d,boolean over,Positions pos,boolean test,boolean markers){
        if(backgroundStudy&&test){notice="请先结束本次后台学习再试投";changed();return false;}
        boolean replacing=active&&trial&&!calibrating&&!test;
        if(active&&!replacing||awaitHigh||bootPending&&test){notice="请先停止当前会话";changed();return false;}
        if(!Projector.eligible(d)||pos==null||!pos.safe()||over&&!Settings.canDrawOverlays(this)){
            notice="请核对副屏、数字位置及显示权限";changed();return false;
        }
        if(test&&moving()){notice="请停车后试投或调整位置";changed();return false;}
        if(!test&&moving()&&!savedDisplay(d,over,pos)){
            notice="行驶中仅能开启原副屏上已保存的布局";changed();return false;
        }
        if(!test&&!dataReady(SystemClock.elapsedRealtime(),pos)){
            notice="等待所选项目的有效读数";changed();return false;
        }
        if(!test)bootPending=false;
        // Optional trials never authorize, defer, or implicitly start a live session.
        if(replacing)closeWindows();
        target=d.getDisplayId();screenName=d.getName();rotation=d.getRotation();
        layout=new Positions(pos);isOverlay=over;
        if(!screenOk()){end("屏幕已改变，请重新选择");return false;}
        trial=test;calibrating=markers;wasParked=parked();active=true;
        notice="屏幕 "+target+" · "+(isOverlay?"悬浮窗":"副屏窗口")+(calibrating?" · 联动对位 10 秒":trial?" · 试投 10 秒":" · 已请求显示");
        draw();if(!active)return false;
        if(test){
            until=SystemClock.uptimeMillis()+10000;ui.postAtTime(timeout,until);
        }else{
            boolean fromStudy=backgroundStudy;
            backgroundStudy=false;missingSince=-1;
            keep();
            if(!active)return false;
            pref.edit().putString("confirmed",signature(d,over,pos)).apply();
            if(fromStudy&&sustained)try{postForeground();}catch(RuntimeException ignored){}
            readDemand();
        }
        changed();return active;
    }
    private void bootFailure(String reason){
        IssueLog.add(this,"开机恢复","自动投射",reason);
        end(reason);
    }
    private void restore(long now){
        if(!BootReceiver.enabled(pref)){end("已取消开机自启");return;}
        if(now>bootDeadline){bootFailure("开机等待副屏或有效读数超时，请检查连接");return;}
        Display d=dm.getDisplay(pref.getInt("screen",-1));
        if(!Projector.eligible(d))return;
        Point size=Projector.pixels(d);
        Positions pos=Positions.load(pref,layoutKey(d,size),size.x,size.y);
        boolean over=pref.getBoolean("overlay",false);
        if(!pos.safe()||!savedDisplay(d,over,pos)||!signature(d,over,pos).equals(pref.getString("confirmed",""))){
            bootFailure("自启布局已变化，请核对副屏后手动启动投射");return;
        }
        if(over&&!Settings.canDrawOverlays(this)){
            bootFailure("未获悬浮窗权限，请核对仪表输出方式");return;
        }
        if(restoreMask!=pos.demand()){restoreMask=pos.demand();readDemand();}
        if(!dataReady(now,pos))return;
        bootPending=false;
        if(!show(d,over,pos,false)){bootFailure("开机恢复未成功 · "+notice);return;}
        notice="已在后台恢复投射 · 屏幕 "+target;
    }
    boolean startStudy(){
        if(!maySwitch()||!parked()||!raw.hasLevel()||!raw.has(Signal.ODO)||raw.highOff||
            raw.get(Signal.CHARGE)!=0||raw.get(Signal.PLUG)!=0||raw.get(Signal.FAST)!=0||
            raw.get(Signal.PARK_CHARGE)==1||raw.get(Signal.V2L)==1)return false;
        backgroundStudy=true;missingSince=-1;
        notice="本次行程后台学习中，未投射";keep();readDemand();changed();
        return backgroundStudy&&started;
    }
    void stopStudy(String why){
        if(!backgroundStudy)return;
        backgroundStudy=false;missingSince=-1;notice=why;persist();
        releaseIfIdle();readDemand();changed();
    }
    void releaseIfIdle(){
        if(backgroundStudy||active||awaitHigh||bootPending||pref.getBoolean("sound",false)||pref.getBoolean("exterior",false)
           ||pref.getBoolean("bubble",false)||pref.getBoolean("hvac",false))return;
        if(started||sustained){
            started=sustained=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
        }
    }
    void keep(){
        dock.setEnabled(true);
        if(started)return;
        try{
            started=true;
            startForegroundService(new Intent(this,RangeService.class).setAction(START));
        }catch(RuntimeException e){started=false;end("无法持续显示 · "+e.getClass().getSimpleName());}
    }
    private void closeWindows(){
        cancelProjectionUsage("投射结束");
        ui.removeCallbacks(timeout);window.close();active=trial=calibrating=awaitHigh=confirmLow=false;
        lowSince=lastVoltage=-1;target=-1;layout=liveOrigin=null;
    }
    void end(String why){
        closeWindows();bootPending=backgroundStudy=false;missingSince=-1;notice=why;
        dock.setEnabled(false);audio.reset();
        if(started||sustained){
            started=false;sustained=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
        }
        changed();
    }
    private void postForeground(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"自学习仪表",NotificationManager.IMPORTANCE_LOW));
        int f=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),f);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,RangeService.class).setAction(STOP),f);
        Notification note=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("自学习仪表").setContentText(backgroundStudy?"本次行程后台学习中 · 未投射":"仪表服务运行中 · 点击查看连接状态")
            .setOngoing(true).setContentIntent(open).addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel,"停止服务",stop).build()).build();
        startForeground(18,note);sustained=true;
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        String action=i==null?"":i.getAction();
        if(!START.equals(action)&&!BOOT.equals(action)&&!CLIMATE.equals(action)){
            end("已停止本次投射");stopSelf();return START_NOT_STICKY;
        }
        boolean boot=BOOT.equals(action);
        boolean climate=CLIMATE.equals(action);
        if(boot){
            if(active||backgroundStudy||bootPending||awaitHigh)return START_NOT_STICKY;
            if(!BootReceiver.enabled(pref)||!BootReceiver.used(pref)){
                if(!started)stopSelf();
                return START_NOT_STICKY;
            }
        }
        if(climate&&(!pref.getBoolean("dockBoot",false)||!pref.getBoolean("hvac",false)||!Settings.canDrawOverlays(this))){
            if(!started)stopSelf();return START_NOT_STICKY;
        }
        if(boot||climate)started=true;
        try{
            postForeground();
            if(!started){end("已停止");return START_NOT_STICKY;}
            if(climate){dock.setEnabled(true);dock.expand();notice="已恢复中控空调条";}
            if(boot&&!active&&!backgroundStudy){restoreMask=0;bootPending=true;bootDeadline=SystemClock.elapsedRealtime()+90000;notice="等待已使用的副屏和有效数字";}
            changed();
        }catch(RuntimeException e){
            if(boot)IssueLog.add(this,"开机恢复","后台服务","未能持续运行",e);
            end("车机不允许持续显示 · "+e.getClass().getSimpleName());stopSelf();
        }
        return START_NOT_STICKY;
    }
    @Override public void onDisplayRemoved(int id){
        if(id==target)end("仪表屏已移除");else changed();
    }
    @Override public void onDisplayAdded(int id){changed();}
    @Override public void onDisplayChanged(int id){
        if(id==target&&!screenOk())end("屏幕状态改变，已停止投射");else changed();
    }
    @Override public void onDestroy(){
        UpdateNotice.unbind(this);
        measuring=null;lastProjectionUsage="";
        engine.grade.end(System.currentTimeMillis(),"本次行程已结束");
        Telemetry.publish(null);notifyUi=null;persist();ui.removeCallbacksAndMessages(null);
        dm.unregisterDisplayListener(this);window.close();dock.setEnabled(false);audio.close();
        if(driveReader!=null)driveReader.close();
        if(link!=null)link.close();super.onDestroy();
    }
}
