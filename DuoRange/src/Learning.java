package local.menglong.duorange;

import java.io.*;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;
import static local.menglong.duorange.Signal.*;

/** A bounded, local estimator. Only full readings enter this class.
 * Petrol is the vehicle's rolling 100 km measurement, never a guessed
 * difference between coarse tank readings. A stopped car earns no distance. */
final class Learning {
    static final double TARGET=101;
    static final long MAX_STOP=72L*60*60*1000,MAX_GAP=15000L;
    static final int ELECTRIC=0,FUEL=1,PAUSE=2;
    static final int LIMIT=12;
    final Engine engine;
    Learning(Engine owner){engine=owner;}
    private static boolean finite(double x){return Double.isFinite(x);}
    static double limit(Engine.Params p){return Math.min(35,Math.max(22,p.cutoff+10));}
    static boolean validRate(int kind,double x){
        return kind==ELECTRIC?Engine.valid(x,5,80):Engine.valid(x,2,35);
    }
    static final class Entry {
        final int kind;final long date;final double input,adopted,km;
        final String message;
        Entry(int k,long stamp,double sample,double used,double distance,String note){
            kind=k;date=stamp;input=sample;adopted=used;km=distance;message=note;
        }
    }
    final Entry[] history=new Entry[LIMIT];
    int count,revision;
    private void log(int kind,long wall,double raw,double rate,double km,String note){
        System.arraycopy(history,0,history,1,Math.min(count,LIMIT-1));
        history[0]=new Entry(kind,Math.max(0,wall),raw,rate,km,note);
        count=Math.min(LIMIT,count+1);revision++;
    }
    // Decisions are based on separate km samples (electric) or complete
    // non-overlapping fuel windows, not the number of polls at one stop.
    static final class Filter {
        double previous=Engine.NA,older=Engine.NA,pending=Engine.NA;
        int accepted;
        void clear(){previous=older=pending=Engine.NA;accepted=0;}
        double apply(double input,double current){
            if(finite(current)&&Math.abs(input-current)>current*.25){
                if(!finite(pending)||Math.abs(input-pending)>pending*.10){
                    pending=input;return Engine.NA;
                }
                // Two consecutive independent observations support a changed regime.
                previous=pending;older=Engine.NA;
            }
            pending=Engine.NA;
            double base=finite(previous)?previous:current;
            double value=!finite(current)?input:!finite(older)?
                (finite(base)?(base+input)*.5:input):median(input,previous,older);
            older=base;previous=input;
            if(accepted<1000000)accepted++;
            return value;
        }
        void write(DataOutputStream out)throws IOException{
            out.writeDouble(previous);out.writeDouble(older);out.writeDouble(pending);out.writeInt(accepted);
        }
        void read(DataInputStream in,int k)throws IOException{
            previous=in.readDouble();older=in.readDouble();pending=in.readDouble();accepted=in.readInt();
            require(accepted>=0&&accepted<=1000000&&optional(k,previous)&&optional(k,older)&&optional(k,pending));
            require((accepted==0)==Double.isNaN(previous));
        }
        private static boolean optional(int k,double v){return Double.isNaN(v)||validRate(k,v);}
    }
    static double median(double a,double b,double c){return Math.max(Math.min(a,b),Math.min(Math.max(a,b),c));}
    final Filter electric=new Filter(),fuel=new Filter();
    String evStatus="等待有效纯电记录",lastStop="";
    long lastStopAt;
    private long previousStamp=-1;
    private double electricKm=Engine.NA;
    private boolean electricCleared;
    private long evStamp=-1;
    private double evOdo=Engine.NA,evSpeed,evMotion;
    private boolean active,parked,verify;
    private double startKm,lastKm,startSoc,lastSoc,lastTank,cut;
    private int source,choice,legs;
    private long lastAt,observed,parkedAt;
    private boolean lastMoving,resuming;
    private double legOdo,legPossible,legSpeed;
    private final double[] tail=new double[3];
    private int readings,marker;
    private int successfulLegs;
    private String info="等待低电量混动行程";
    private double shownKm=-1;
    private boolean renderedPark;
    private void say(String message){info=message;engine.learning=message;shownKm=-1;}
    boolean parkedCheckpoint(){return active&&parked;}
    boolean waiting(){return parkedCheckpoint()&&verify;}
    boolean running(){return active&&!parked;}
    int trips(){return active?legs:0;}
    int completedLegs(){return successfulLegs;}
    double distance(){return active?Math.max(0,lastKm-startKm):0;}
    double drift(){return active?lastSoc-startSoc:Engine.NA;}
    long stoppedAt(){return parkedCheckpoint()?parkedAt:0;}
    double startLevel(){return active?startSoc:Engine.NA;}
    private void progress(){
        double km=distance();
        if(km==shownKm&&renderedPark==parked)return;
        shownKm=km;renderedPark=parked;
        info=(parked?"驻车已保存　":"亏电油耗学习中　")+Signal.number(km)+" / 101 km";
        engine.learning=info;
    }
    private void interrupted(String why,long wall){
        if(active&&distance()>=.1){
            lastStop=why;lastStopAt=wall;
            log(PAUSE,wall,Engine.NA,Engine.NA,distance(),why);
        }else if(parkedCheckpoint())revision++;
        active=parked=verify=false;legs=0;readings=0;say(why);
    }
    void reset(String why,long wall){interrupted(why,wall);previousStamp=-1;}
    void disconnected(String why,long wall){
        previousStamp=evStamp=-1;
        if(parkedCheckpoint()){
            verify=true;say("保留驻车进度，等待新车况核对");return;
        }
        interrupted(why,wall);
    }
    void gradePause(long wall){
        evStamp=previousStamp=-1;evMotion=0;
        evStatus="长坡单独记录，保留日常电耗";
        interrupted("长坡单独记录，重新核对平路油耗",wall);
    }
    void clear(int kind){
        if(kind==ELECTRIC||kind<0){
            engine.lastE=Engine.NA;electric.clear();electricKm=Engine.NA;
            evStamp=-1;electricCleared=true;evStatus="已清除，等待新的纯电行程";
        }
        if(kind==FUEL||kind<0){
            engine.lastG=Engine.NA;fuel.clear();active=parked=verify=false;
            legs=readings=successfulLegs=0;lastStop="";lastStopAt=0;
            say("已清除，等待新的低电量混动行程");
        }
        int keep=0;
        for(int i=0;i<count;i++){
            if(kind>=0&&history[i].kind!=kind&&!(kind==FUEL&&history[i].kind==PAUSE))
                history[keep++]=history[i];
        }
        Arrays.fill(history,keep,count,null);count=keep;revision++;
    }
    private static String powerBlock(Engine.Frame f){
        if(f.plugged()||f.get(PARK_CHARGE)==1)return "插枪或充电中";
        if(f.get(V2L)==1)return "正在对外放电";
        if(f.get(CHARGE)!=0||f.get(PLUG)!=0||f.get(FAST)!=0)return "缺少充电状态或充电枪信号";
        if(f.highOff)return "高压下电";
        if(f.pluginPending)return "等待插件车况";
        if(f.conflict)return "两路挡位冲突";
        if(f.gear==3&&f.speed>0)return "P 挡与车速矛盾";
        if(!finite(f.soc))return "缺少所选动力电量";
        return null;
    }
    private void record(int kind,double candidate,long when,double distance){
        Filter filter=kind==ELECTRIC?electric:fuel;
        double old=kind==ELECTRIC?engine.lastE:engine.lastG;
        double adopted=filter.apply(candidate,old);
        if(!finite(adopted)){
            log(kind,when,candidate,old,distance,"变化超过 25%，待下一份独立样本复核");
            if(kind==ELECTRIC)evStatus="电耗变化较大，暂沿用上次记忆";
            else say("油耗变化较大，等待下一段完整行程复核");
            return;
        }
        if(kind==ELECTRIC){
            engine.lastE=adopted;
            evStatus=filter.accepted==1?"已取得首次纯电参考":"纯电电耗已更新";
        }else{
            engine.lastG=adopted;say("已更新亏电油耗");
        }
        log(kind,when,candidate,adopted,distance,filter.accepted==1?
            (kind==FUEL?"首个合格混动区间":"首次纯电参考"):"独立样本滤波后采用");
    }
    private void ev(Engine.Frame f,String blocked,long wall){
        long dt=evStamp<0?0:f.time-evStamp;double diff=f.km-evOdo;
        evStamp=-1; // An invalid sample cannot bridge a gap or grant a new vote.
        if(blocked!=null){evStatus=blocked;return;}
        if(f.gas!=0){evStatus=finite(f.gas)?"近百公里仍含燃油消耗":"缺少近百公里油耗";return;}
        if(!validRate(ELECTRIC,f.ev)){evStatus="纯电电耗缺失或超出范围";return;}
        if(!BatteryHealth.electricMode(f)){evStatus="等待纯电或纯电优先模式";return;}
        if(f.get(RPM)>0||f.get(TRIP_GAS)>0){evStatus="发动机运转或本次仍含油耗";return;}
        if(!finite(f.speed)||!finite(f.gear)){evStatus="缺少车速或挡位";return;}
        if(electricCleared&&!(f.speed>0)){evStatus="已清除，等待新行程";return;}
        boolean continuous=dt>0&&dt<=MAX_GAP&&diff>=0&&diff<=1.1+dt/12000d&&
            !(diff>0&&evSpeed==0&&f.speed==0);
        evMotion=continuous?evMotion+Math.max(evSpeed,f.speed)*dt/3600000d:0;
        evStamp=f.time;evOdo=f.km;evSpeed=f.speed;
        if(!finite(engine.lastE)){
            electricCleared=false;electricKm=f.km;
            record(ELECTRIC,f.ev,wall,0);return;
        }
        if(!finite(f.km)){evStatus="已保留记忆，等待总里程";return;}
        if(!continuous||f.km-electricKm>1.1+evMotion*1.3){
            evMotion=0;electricKm=f.km;evStatus="等待连续的有效纯电里程";return;
        }
        if(!finite(electricKm)||f.km<electricKm){electricKm=f.km;evStatus="已保留记忆，等待新里程";return;}
        // A whole-km boundary may be crossed just after setting off, but it
        // is not a second independent sample until some motion is observed.
        if(f.km-electricKm<1||evMotion<.25||!(f.speed>0)){
            evStatus=finite(electric.pending)?"电耗变化较大，等待下一公里复核":"已保留记忆，等待下一公里纯电数据";
            return;
        }
        evMotion=0;electricKm=f.km;record(ELECTRIC,f.ev,wall,1);
    }
    private void begin(Engine.Frame f,Engine.Params p){
        legOdo=f.km;legPossible=0;legSpeed=f.speed;
        active=true;parked=verify=resuming=false;observed=0;legs=1;readings=0;marker=-1;
        startKm=lastKm=f.km;startSoc=lastSoc=f.soc;lastTank=f.tank;lastAt=f.time;
        source=f.socField.ordinal();choice=f.socInput;cut=p.cutoff;lastMoving=f.speed>0;
        shownKm=-1;
    }
    private String match(Engine.Frame f,Engine.Params p,long wall){
        if(wall<parkedAt||wall-parkedAt>MAX_STOP)return "停车时间超限或系统时间异常";
        if(p.cutoff!=cut||source!=f.socField.ordinal()||choice!=f.socInput)return "保留点或电量来源已变";
        if(Math.abs(f.km-lastKm)>.00001)return "停车期间里程变化，未衔接未知路段";
        if(!finite(f.tank)||!finite(lastTank)||Math.abs(f.tank-lastTank)>2)return "停车前后油量不一致";
        if(Math.abs(f.soc-lastSoc)>2)return "停车前后电量变化超过 2 个百分点";
        if(Math.abs(f.soc-startSoc)>7)return "区间电量偏移超过 7 个百分点";
        return null;
    }
    private void finish(Engine.Frame f,long wall){
        String reason=null;
        if(Math.abs(f.soc-startSoc)>3)reason="区间首尾电量相差超过 3 个百分点";
        else if(!validRate(FUEL,f.gas)||readings<3)reason="终点油耗或交叉检查样本不足";
        double candidate=median(tail[0],tail[1],tail[2]);
        if(reason==null&&Math.abs(f.gas-candidate)>candidate*.25)reason="终点油耗跳变，未覆盖旧记忆";
        if(reason!=null){interrupted(reason,wall);return;}
        int trips=legs;
        double km=distance();
        active=parked=verify=false;readings=legs=0;successfulLegs=trips;
        record(FUEL,candidate,wall,km);
    }
    void accept(Engine.Frame f,Engine.Params p,long wall){accept(f,p,f==null?0:f.time,wall);}
    void accept(Engine.Frame f,Engine.Params p,long now,long wall){
        if(f==null||!f.fresh(now)||p==null||!p.legal()){disconnected("车况或参数无效",wall);return;}
        String blocked=powerBlock(f);
        boolean force=f.plugged()||f.get(PARK_CHARGE)==1||f.get(V2L)==1;
        if(previousStamp>=0&&f.time<=previousStamp&&!force){
            if(f.time==previousStamp)return;
            interrupted("车况时间戳倒退",wall);previousStamp=f.time;return;
        }
        previousStamp=f.time;
        ev(f,blocked,wall);
        if(parkedCheckpoint()){
            if(force){interrupted(blocked,wall);return;}
            if(blocked!=null||!finite(f.km)||!finite(f.gas)||!finite(f.tank)){
                verify=true;say("保留驻车进度，等待完整车况核对");return;
            }
            String reason=match(f,p,wall);
            if(reason!=null)interrupted(reason,wall);
            else if(!f.canLearn||f.soc>limit(p))interrupted("停车前后学习条件发生变化",wall);
            else if(f.speed==0&&f.gear==3){verify=false;progress();return;}
            else if(!finite(f.speed)||!finite(f.gear)){verify=true;say("等待车速与挡位核对");return;}
            else{
                legOdo=f.km;legPossible=0;legSpeed=f.speed;
                parked=verify=false;resuming=true;lastAt=f.time;lastMoving=f.speed>0;revision++;
                lastSoc=f.soc;lastTank=f.tank;progress();return;
            }
        }
        if(blocked!=null){interrupted(blocked,wall);return;}
        if(!f.canLearn){interrupted("等待低电量智能混动模式",wall);return;}
        if(!Engine.valid(f.soc,0,limit(p))){interrupted("电量高于学习上限",wall);return;}
        if(!finite(f.km)||!finite(f.gas)){interrupted("缺少总里程或近百公里油耗",wall);return;}
        if(!finite(f.speed)||!finite(f.gear)){interrupted("车速或挡位缺失",wall);return;}
        String error=null;
        if(active){
            long dt=f.time-lastAt;double delta=f.km-lastKm;
            if(dt<=0||dt>MAX_GAP)error="行驶中采集间隔超过 15 秒";
            else if(p.cutoff!=cut||source!=f.socField.ordinal()||choice!=f.socInput)error="电量通道或保留点改变";
            else if(delta<0||delta>1.1+dt/12000d)error="总里程倒退或突跳";
            else if(delta>0&&!lastMoving&&f.speed==0)error="静止时里程异常增加";
            else if(finite(lastTank)&&finite(f.tank)&&f.tank-lastTank>3)error="油量突然上升，可能已加油";
            else if(Math.abs(f.soc-startSoc)>7)error="区间电量偏移超过 7 个百分点";
            else{
                if(lastMoving||f.speed>0)observed+=dt;
                legPossible+=Math.max(legSpeed,f.speed)*dt/3600000d;legSpeed=f.speed;
                if(f.km-startKm>1.1+observed/12000d)error="里程增长与记录时长不符";
                else if(f.km-legOdo>1.5+legPossible*1.3)error="里程增量与实测车速不符";
            }
        }
        if(error!=null)interrupted(error,wall);
        if(!active)begin(f,p);
        if(resuming&&f.km>lastKm){resuming=false;legs++;}
        lastAt=f.time;lastKm=f.km;lastSoc=f.soc;lastTank=f.tank;lastMoving=f.speed>0;
        double km=distance();
        int bucket=(int)Math.floor(km+.000001);
        if(bucket>=98&&bucket!=marker&&validRate(FUEL,f.gas)){
            if(readings<3)tail[readings++]=f.gas;
            else{tail[0]=tail[1];tail[1]=tail[2];tail[2]=f.gas;}
            marker=bucket;
        }
        if(km>=TARGET){finish(f,wall);return;}
        if(km>0&&f.parked(now)&&finite(f.tank)){
            parked=true;if(!resuming)parkedAt=wall;resuming=false;revision++;
        }
        progress();
    }
    private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("invalid learning state");}
    String encode(){
        try{
            ByteArrayOutputStream body=new ByteArrayOutputStream(768);
            DataOutputStream out=new DataOutputStream(body);
            out.writeInt(1);out.writeDouble(electricKm);out.writeBoolean(electricCleared);
            electric.write(out);fuel.write(out);out.writeInt(successfulLegs);
            out.writeUTF(lastStop);out.writeLong(lastStopAt);
            out.writeInt(count);
            for(int i=0;i<count;i++){
                Entry e=history[i];out.writeByte(e.kind);out.writeLong(e.date);
                out.writeDouble(e.input);out.writeDouble(e.adopted);out.writeDouble(e.km);out.writeUTF(e.message);
            }
            out.writeBoolean(parkedCheckpoint());
            if(parkedCheckpoint()){
                out.writeDouble(startKm);out.writeDouble(lastKm);out.writeDouble(startSoc);out.writeDouble(lastSoc);
                out.writeDouble(lastTank);out.writeDouble(cut);out.writeInt(source);out.writeInt(choice);out.writeInt(legs);
                out.writeLong(observed);out.writeLong(parkedAt);out.writeInt(readings);out.writeInt(marker);
                for(int i=0;i<readings;i++)out.writeDouble(tail[i]);
            }
            out.flush();byte[] bytes=body.toByteArray();CRC32 crc=new CRC32();crc.update(bytes);
            out.writeLong(crc.getValue());out.flush();return Base64.getEncoder().encodeToString(body.toByteArray());
        }catch(IOException impossible){throw new IllegalStateException(impossible);}
    }
    boolean restore(String text){
        if(text==null||text.isEmpty())return false;
        try{
            require(text.length()<=8192);
            byte[] raw=Base64.getDecoder().decode(text);int n=raw.length-8;
            require(n>0);CRC32 crc=new CRC32();crc.update(raw,0,n);
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
            require(in.readInt()==1);
            Learning temp=new Learning(engine);
            temp.electricKm=in.readDouble();temp.electricCleared=in.readBoolean();
            require(Double.isNaN(temp.electricKm)||Engine.valid(temp.electricKm,0,3000000));
            temp.electric.read(in,ELECTRIC);temp.fuel.read(in,FUEL);
            temp.successfulLegs=in.readInt();temp.lastStop=in.readUTF();temp.lastStopAt=in.readLong();
            require(temp.lastStop.length()<120&&temp.lastStopAt>=0&&temp.successfulLegs>=0&&temp.successfulLegs<=1000000);
            temp.count=in.readInt();require(temp.count>=0&&temp.count<=LIMIT);
            for(int i=0;i<temp.count;i++){
                int k=in.readUnsignedByte();long stamp=in.readLong();
                double x=in.readDouble(),y=in.readDouble(),km=in.readDouble();String msg=in.readUTF();
                require(k<=PAUSE&&stamp>=0&&Engine.valid(km,0,105)&&msg.length()<120);
                require(k==PAUSE?Double.isNaN(x)&&Double.isNaN(y):validRate(k,x)&&validRate(k,y));
                temp.history[i]=new Entry(k,stamp,x,y,km,msg);
            }
            if(in.readBoolean()){
                temp.active=temp.parked=temp.verify=true;
                temp.startKm=in.readDouble();temp.lastKm=in.readDouble();temp.startSoc=in.readDouble();temp.lastSoc=in.readDouble();
                temp.lastTank=in.readDouble();temp.cut=in.readDouble();temp.source=in.readInt();temp.choice=in.readInt();temp.legs=in.readInt();
                temp.observed=in.readLong();temp.parkedAt=in.readLong();temp.readings=in.readInt();temp.marker=in.readInt();
                require(Engine.valid(temp.startKm,0,3000000)&&temp.lastKm>temp.startKm&&temp.lastKm<temp.startKm+TARGET);
                require(Engine.valid(temp.startSoc,0,35)&&Engine.valid(temp.lastSoc,0,35)&&Engine.valid(temp.lastTank,0,100));
                require(Engine.valid(temp.cut,0,60)&&(temp.source==SOC.ordinal()||temp.source==SOC_ALT.ordinal()));
                require(temp.choice>=0&&temp.choice<=2&&temp.legs>0&&temp.legs<=1000000&&temp.parkedAt>0);
                require(temp.observed>=0&&temp.distance()<=1.1+temp.observed/12000d);
                require(temp.readings>=0&&temp.readings<=3&&temp.marker>=-1&&temp.marker<=100);
                for(int i=0;i<temp.readings;i++){temp.tail[i]=in.readDouble();require(validRate(FUEL,temp.tail[i]));}
            }
            require(in.available()==8&&in.readLong()==crc.getValue());
            copy(temp);
            if(parkedCheckpoint())say("已加载驻车进度，等待新车况核对");
            return true;
        }catch(IOException|IllegalArgumentException rejected){return false;}
    }
    private void copy(Learning other){
        count=other.count;System.arraycopy(other.history,0,history,0,LIMIT);
        electricKm=other.electricKm;electricCleared=other.electricCleared;
        copyFilter(electric,other.electric);copyFilter(fuel,other.fuel);
        successfulLegs=other.successfulLegs;lastStop=other.lastStop;lastStopAt=other.lastStopAt;
        active=other.active;parked=other.parked;verify=other.verify;source=other.source;choice=other.choice;
        startKm=other.startKm;lastKm=other.lastKm;startSoc=other.startSoc;lastSoc=other.lastSoc;
        lastTank=other.lastTank;cut=other.cut;legs=other.legs;observed=other.observed;parkedAt=other.parkedAt;
        readings=other.readings;marker=other.marker;System.arraycopy(other.tail,0,tail,0,tail.length);
        previousStamp=evStamp=-1;resuming=false;shownKm=-1;
    }
    private static void copyFilter(Filter t,Filter f){
        t.previous=f.previous;t.older=f.older;t.pending=f.pending;t.accepted=f.accepted;
    }
}
