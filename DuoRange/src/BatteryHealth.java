package local.menglong.duorange;

import java.io.*;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.CRC32;
import static local.menglong.duorange.Signal.*;

/**
 * Road-use capacity estimate on the displayed SOC scale, not a BMS SOH.
 * The observation is the change in this trip's km * kWh/100 km / 100.
 * Never feed our own range, configured rate or charger-side kWh back into it.
 */
final class BatteryHealth {
    static final int MIN_WINDOWS=3,SIZE=5;
    static final double MIN_DROP=20,MIN_KM=10;
    final double[] capacity=new double[SIZE],km=new double[SIZE],drop=new double[SIZE],energy=new double[SIZE];
    final long[] recorded=new long[SIZE];
    final double[] endOdo=new double[SIZE],startLevel=new double[SIZE];
    private double clusterCenter=Engine.NA,firstStable=Engine.NA;
    private int sinceFirst;
    private long firstStableAt;
    double minimum=Engine.NA,maximum=Engine.NA;
    boolean inlier(int i){return i>=0&&i<count&&Math.abs(capacity[i]-clusterCenter)<=clusterCenter*.10+1e-8;}
    double baseline(){return firstStable;}
    long baselineTime(){return firstStableAt;}
    // Compare only after the five-slot buffer is independent of the initial estimates.
    double trend(){return ready()&&finite(firstStable)&&sinceFirst>=SIZE?(estimate-firstStable)*100/firstStable:Engine.NA;}
    int count,validCount,revision;
    double estimate=Engine.NA,reference=Engine.NA;
    private double firstSoc,firstTrip,firstOdo,firstEnergy,lastSoc,lowSoc,lastOdo,lastTrip,lastEnergy;
    private long lastAt,movingTime;
    private double lastSpeed,possibleKm;
    private int poolSource=-1;
    private int source,selected;
    private double nominal,cutoff;
    /** A checked P/zero-speed endpoint. Energy is a sum of deltas within
     * journeys only; a vehicle reset of its trip counter is never subtracted
     * across ignition cycles. No wall-clock distance or parked kWh is credited. */
    private static final class Checkpoint {
        double km,net,startOdo,odo,level,startLevel,tank,cutoff;
        long at;
        int channel,selection,legs;
        double drop(){return startLevel-level;}
        void write(DataOutputStream out)throws IOException{
            out.writeDouble(km);out.writeDouble(net);out.writeDouble(startOdo);out.writeDouble(odo);
            out.writeDouble(level);out.writeDouble(startLevel);out.writeDouble(tank);out.writeDouble(cutoff);
            out.writeLong(at);out.writeInt(channel);out.writeInt(selection);out.writeInt(legs);
        }
        static Checkpoint read(DataInputStream in,Engine.Params p)throws IOException{
            Checkpoint t=new Checkpoint();
            t.km=in.readDouble();t.net=in.readDouble();t.startOdo=in.readDouble();t.odo=in.readDouble();
            t.level=in.readDouble();t.startLevel=in.readDouble();t.tank=in.readDouble();t.cutoff=in.readDouble();
            t.at=in.readLong();t.channel=in.readInt();t.selection=in.readInt();t.legs=in.readInt();
            if(!Engine.valid(t.km,.099999,20000)||!Engine.valid(t.net*100/t.km,5,80)||
               !Engine.valid(t.startOdo,0,3000000)||!Engine.valid(t.odo,t.startOdo,3000000)||
               Math.abs(t.odo-t.startOdo-t.km)>1.500001||!Engine.valid(t.tank,0,100)||t.at<=0||
               !Engine.valid(t.level,Math.max(10,p.cutoff),95)||!Engine.valid(t.startLevel,t.level,95)||
               t.cutoff!=p.cutoff||t.legs<1||t.legs>200000||t.selection<0||t.selection>2||
               t.channel!=SOC.ordinal()&&t.channel!=SOC_ALT.ordinal()||
               t.drop()+1e-7>=MIN_DROP&&t.km+1e-7>=MIN_KM)throw new IOException("invalid checkpoint");
            return t;
        }
    }
    private Checkpoint saved;
    boolean parkedCheckpoint(){return saved!=null&&!open;}
    int legs(){return (saved==null?0:saved.legs)+(open?1:0);}
    private double totalStart(){return saved==null?firstOdo:saved.startOdo;}
    private double totalLevel(){return saved==null?firstSoc:saved.startLevel;}
    private double totalEnergy(){return (saved==null?0:saved.net)+(open?lastEnergy-firstEnergy:0);}
    private void park(Engine.Frame f,Engine.Params p,long wall){
        if(!finite(f.tank)||wall<=0){stop("驻车油量或系统时间不可用");return;}
        double leg=lastTrip-firstTrip;
        if(leg<.099999){
            if(saved!=null&&Math.abs(saved.odo-f.km)<.00001&&saved.level==f.soc){
                open=false;revision++;reason="驻车已保存，等候后续纯电行程";
            }else pause("等待纯电起步");
            return;
        }
        if(movingTime<=0||lastSoc>firstSoc||!Engine.valid((lastEnergy-firstEnergy)*100/leg,5,80)||
            !Engine.valid(totalEnergy()*100/observedKm(),5,80)){
            reject("本趟电量回升或用电量无法核对");return;
        }
        Checkpoint t=new Checkpoint();
        t.km=observedKm();t.net=totalEnergy();t.startOdo=totalStart();t.odo=f.km;
        t.startLevel=totalLevel();t.level=f.soc;t.tank=f.tank;t.cutoff=p.cutoff;
        t.at=wall;t.channel=source;t.selection=selected;t.legs=legs();
        saved=t;open=false;reason="驻车已保存，等候后续纯电行程";revision++;
    }
    private boolean hold(Engine.Frame f,Engine.Params p,long wall){
        Checkpoint t=saved;
        if(wall<t.at||wall-t.at>Learning.MAX_STOP){reject("停车超过 72 小时或系统时间异常");return true;}
        if(p.cutoff!=t.cutoff||f.socInput!=t.selection){reject("保留点或电量选择已变更");return true;}
        if(f.highOff||f.pluginPending||!finite(f.km)||!finite(f.soc)||!finite(f.tank)||!finite(f.gear)||
            !finite(f.speed)||!f.has(CHARGE)||!f.has(PLUG)||!f.has(FAST)||!f.has(MODE)){
            reason="已保存纯电进度，等待完整车况核对";return true;
        }
        if(f.socField.ordinal()!=t.channel||f.soc!=t.level||Math.abs(f.km-t.odo)>.00001||
            Math.abs(f.tank-t.tank)>2){
            reject("停车前后里程、电量、油量或电量来源不一致");return true;
        }
        if(!electricMode(f)||f.conflict||f.get(CHARGE)!=0||f.get(RPM)>0||f.get(TRIP_GAS)>0){
            reject("驻车后纯电条件已改变");return true;
        }
        if(f.speed==0&&f.gear==3){reason="驻车已保存，等候后续纯电行程";return true;}
        if(!f.has(TRIP)||!f.has(TRIP_EV)||!f.has(TRIP_GAS)||!f.has(RPM)){
            reason="等待本次行程读数核对";return true;
        }
        return false;
    }
    void disconnected(String why){
        if(parkedCheckpoint()){reason="已保存纯电进度，等待完整车况核对";return;}
        stop(why);
    }
    private boolean open,anchored;
    boolean enabled=true,useForRange;
    String reason="等待纯电行驶",lastRejected="";
    double observedDrop(){return open?Math.max(0,totalLevel()-lastSoc):saved==null?0:saved.drop();}
    double observedKm(){return (saved==null?0:saved.km)+(open?Math.max(0,lastTrip-firstTrip):0);}
    boolean running(){return open||saved!=null;}
    boolean ready(){return validCount>=MIN_WINDOWS&&Double.isFinite(estimate);}
    double base(Engine.Params p){return Double.isFinite(reference)?reference:p.capacity;}
    double percent(Engine.Params p){return ready()?estimate*100/base(p):Engine.NA;}
    boolean usable(Engine.Params p){
        return ready()&&estimate>=p.capacity*.5&&estimate<=p.capacity&&estimate<=base(p)*1.05;
    }
    boolean matches(Engine.Frame f){return f!=null&&finite(f.soc)&&(count==0||poolSource==f.socField.ordinal());}
    String channel(){return count==0?"":poolSource==SOC.ordinal()?"主电量":"备用电量";}
    double effective(Engine.Params p,Engine.Frame f){
        return enabled&&useForRange&&usable(p)&&matches(f)?estimate:p.capacity;
    }
    void chooseUse(boolean on,Engine.Params p){
        if(on&&(!enabled||!usable(p)))return;
        useForRange=on;revision++;
    }
    void chooseEnabled(boolean on){
        if(enabled==on)return;
        enabled=on;if(!on)useForRange=false;
        pause(on?"等待纯电行驶":"容量学习已暂停");revision++;
    }
    void setReference(double value,Engine.Params p){
        if(!Double.isNaN(value)&&!Engine.valid(value,p.capacity*.5,p.capacity*1.15))
            throw new IllegalArgumentException("基准超出范围");
        reference=value;useForRange=false;revision++;
    }
    void pause(String why){
        if(parkedCheckpoint())revision++;
        saved=null;open=false;reason=why;
    }
    private void stop(String why){
        if(running()&&observedKm()>=.1&&!lastRejected.equals(why)){lastRejected=why;revision++;}
        pause(why);
    }
    void clear(){
        Arrays.fill(capacity,0);Arrays.fill(km,0);Arrays.fill(drop,0);Arrays.fill(energy,0);Arrays.fill(recorded,0);
        Arrays.fill(endOdo,0);Arrays.fill(startLevel,0);
        clusterCenter=minimum=maximum=firstStable=Engine.NA;firstStableAt=0;sinceFirst=0;
        count=validCount=0;poolSource=-1;estimate=reference=Engine.NA;useForRange=false;
        lastRejected="";pause("已清除容量记录，等待新行程");revision++;
    }
    static boolean electricMode(Engine.Frame f){
        return (f.mode==3||f.mode==1||f.mode==6)&&(!f.has(V_MODE)||!Engine.hybrid(f.get(V_MODE)));
    }
    static boolean request(Engine.Frame f,Engine.Params p){
        return f!=null&&electricMode(f)&&!f.highOff&&!f.plugged()&&f.get(CHARGE)==0&&
            f.get(PLUG)==0&&f.get(FAST)==0&&f.get(PARK_CHARGE)!=1&&f.get(V2L)!=1&&
            f.soc>=Math.max(10,p.cutoff)&&f.soc<=96;
    }
    boolean wantsTrip(Engine.Frame f,Engine.Params p){
        return enabled&&request(f,p)&&matches(f)&&f.soc<=95&&
            (running()||f.soc>=Math.max(10,p.cutoff)+MIN_DROP)&&f.has(ODO)&&!f.conflict&&
            (open||f.speed>0||f.gear!=3)&&
            (count==0||f.km>=endOdo[0]);
    }
    private static boolean finite(double v){return Double.isFinite(v);}
    private void begin(Engine.Frame f,double journey,double used,Engine.Params p){
        if(parkedCheckpoint())revision++; // Never persist the active leg as a parking checkpoint.
        anchored=false;open=true;firstSoc=lastSoc=lowSoc=f.soc;firstTrip=lastTrip=journey;firstOdo=lastOdo=f.km;
        firstEnergy=lastEnergy=used;lastAt=f.time;movingTime=0;possibleKm=0;lastSpeed=f.speed;
        source=f.socField.ordinal();selected=f.socInput;
        nominal=p.capacity;cutoff=p.cutoff;reason="正在采集纯电区段";
    }
    private boolean plausible(double v,Engine.Params p){return Engine.valid(v,p.capacity*.40,p.capacity*1.15);}
    private void reject(String why){
        if(!lastRejected.equals(why)){lastRejected=why;revision++;}
        pause(why);
    }
    void accept(Engine.Frame f,Engine.Params p,long now,long wall){
        if(!enabled){pause("容量学习已暂停");return;}
        if(f==null||p==null||!p.legal()||!f.fresh(now)){disconnected("等待新鲜完整车况");return;}
        if(f.plugged()||f.get(PARK_CHARGE)==1||f.get(V2L)==1){stop("充电、插枪或对外放电，区段已结束");return;}
        if(parkedCheckpoint()&&hold(f,p,wall))return;
        if(!electricMode(f)){stop("等待纯电或纯电优先模式");return;}
        if(!request(f,p)||f.soc>95){stop("等待电量进入观察区间或恢复供电");return;}
        if(!matches(f)){stop("电量来源与已有区段不一致，等待原通道");return;}
        if(f.pluginPending||f.conflict||!finite(f.speed)||!finite(f.gear)||!finite(f.km)||f.speed>0&&f.gear==3){
            stop("等待可核对的里程、车速与挡位");return;
        }
        if(!open&&f.speed==0&&f.gear==3){pause("等待纯电起步");return;}
        double trip=f.get(TRIP),ev=f.get(TRIP_EV),gas=f.get(TRIP_GAS),rpm=f.get(RPM);
        if(!finite(trip)||!finite(ev)||!finite(gas)||!finite(rpm)){
            stop("缺少本次里程、电耗、油耗或发动机转速");return;
        }
        if(gas!=0||rpm!=0){stop("本次行程含燃油动力，不能推算纯电容量");return;}
        if(trip>0&&!Engine.valid(ev,5,80)){stop("本次电耗不可用");return;}
        double used=trip*ev/100;
        if(!open){
            if(count>0&&f.km<endOdo[0]){
                pause("总里程低于已记录区段，核对车辆档案");return;
            }
            begin(f,trip,used,p);return;
        }
        if(f.time==lastAt)return;
        long dt=f.time-lastAt;
        if(dt<0||dt>Learning.MAX_GAP){reject("采样不连续，等待新区段");return;}
        if(nominal!=p.capacity||cutoff!=p.cutoff||source!=f.socField.ordinal()||selected!=f.socInput){
            reject("参数或电量通道发生变化");return;
        }
        // Allow for a whole-kilometre odometer and staggered source updates.
        if(f.speed>0||lastSpeed>0){
            movingTime+=dt;
            possibleKm+=Math.max(f.speed,lastSpeed)*dt/3600000d;
        }
        if(trip<lastTrip||f.km<lastOdo||trip-lastTrip>1.1+dt/12000d||f.km-lastOdo>1.1+dt/12000d||
           Math.abs((f.km-firstOdo)-(trip-firstTrip))>1.5||trip-firstTrip>1.1+movingTime/12000d||
           trip-firstTrip>1.5+possibleKm*1.3||lastSpeed==0&&f.speed==0&&trip-lastTrip>.1){
            reject("行程重置或里程不一致");return;
        }
        if(Math.abs(f.soc-lastSoc)>2.01||f.soc-lowSoc>2.01){reject("电量跳变或持续回升");return;}
        if(used<lastEnergy-.25||used-lastEnergy>1+(trip-lastTrip)*.9){
            reject("本次能耗不连续");return;
        }
        // The first reading can be anywhere inside a rounded SOC step.
        // Align once to its first descending edge when at least 20 full points
        // remain. This neither subtracts data across trips nor shifts a saved leg.
        if(!anchored&&saved==null&&firstSoc==lastSoc&&firstSoc==lowSoc&&f.speed>0&&
           f.soc>=Math.max(10,p.cutoff)+MIN_DROP&&f.soc<firstSoc){
            double step=firstSoc-f.soc;
            boolean whole=firstSoc==Math.rint(firstSoc)&&step==1;
            boolean tenth=Math.abs(firstSoc*10-Math.rint(firstSoc*10))<1e-7&&Math.abs(step-.1)<1e-7;
            if(whole||tenth){
                begin(f,trip,used,p);anchored=true;reason="已从电量首次跳格处起算，正在采集纯电区段";return;
            }
        }
        lastAt=f.time;lastSpeed=f.speed;lastSoc=f.soc;lastTrip=trip;lastOdo=f.km;lastEnergy=used;lowSoc=Math.min(lowSoc,f.soc);
        double d=observedDrop(),dist=observedKm(),net=totalEnergy();
        if(dist>20000||Math.abs(f.km-totalStart()-dist)>1.500001){
            reject("跨次总里程与本次里程累计不符");return;
        }
        if(d+1e-7<MIN_DROP||dist+1e-7<MIN_KM){
            if(f.parked(now))park(f,p,wall);
            return;
        }
        if(movingTime<=0||net<=0||!Engine.valid(net*100/dist,5,80)){
            reject("区段太短或净用电量异常");return;
        }
        double value=net*100/d;
        if(!plausible(value,p)){reject("容量与档案差异过大，核对电池和读数单位");return;}
        for(int i=SIZE-1;i>0;i--){
            endOdo[i]=endOdo[i-1];startLevel[i]=startLevel[i-1];
            capacity[i]=capacity[i-1];km[i]=km[i-1];drop[i]=drop[i-1];energy[i]=energy[i-1];recorded[i]=recorded[i-1];
        }
        endOdo[0]=lastOdo;startLevel[0]=totalLevel();
        capacity[0]=value;km[0]=dist;drop[0]=d;energy[0]=net;recorded[0]=Math.max(0,wall);
        poolSource=source;count=Math.min(SIZE,count+1);revision++;
        pause("已记录一个独立区段");summarize();
        if(finite(firstStable))sinceFirst=Math.min(SIZE,sinceFirst+1);
        else if(ready()){firstStable=estimate;firstStableAt=recorded[0];sinceFirst=0;}
        if(!usable(p))useForRange=false;
    }
    private void summarize(){
        estimate=clusterCenter=minimum=maximum=Engine.NA;validCount=0;
        if(count==0)return;
        double[] values=Arrays.copyOf(capacity,count);Arrays.sort(values);
        double middle=clusterCenter=(values[(count-1)/2]+values[count/2])*.5;
        for(double v:values)if(Math.abs(v-middle)<=middle*.10+1e-8)values[validCount++]=v;
        if(validCount>0){minimum=values[0];maximum=values[validCount-1];}
        if(validCount>=MIN_WINDOWS)estimate=(values[(validCount-1)/2]+values[validCount/2])*.5;
        else if(count>=MIN_WINDOWS)reason="样本分散，等待更多一致区段";
    }
    String encode(Engine.Params p){
        try{
            ByteArrayOutputStream buf=new ByteArrayOutputStream(384);
            DataOutputStream out=new DataOutputStream(buf);
            out.writeInt(4);out.writeDouble(p.capacity);out.writeInt(poolSource);out.writeBoolean(enabled);out.writeBoolean(useForRange);
            out.writeDouble(reference);out.writeInt(count);
            out.writeDouble(firstStable);out.writeLong(firstStableAt);out.writeInt(sinceFirst);out.writeUTF(lastRejected);
            for(int i=0;i<count;i++){
                out.writeDouble(endOdo[i]);out.writeDouble(startLevel[i]);
                out.writeDouble(capacity[i]);out.writeDouble(km[i]);out.writeDouble(drop[i]);
                out.writeDouble(energy[i]);out.writeLong(recorded[i]);
            }
            out.writeBoolean(parkedCheckpoint());if(parkedCheckpoint())saved.write(out);
            out.flush();CRC32 crc=new CRC32();crc.update(buf.toByteArray());out.writeLong(crc.getValue());out.flush();
            return Base64.getEncoder().encodeToString(buf.toByteArray());
        }catch(IOException impossible){throw new IllegalStateException(impossible);}
    }
    boolean restore(String data,Engine.Params p){
        if(data==null||data.isEmpty()||data.length()>1024)return false;
        try{
            byte[] raw=Base64.getDecoder().decode(data);if(raw.length<34)return false;
            CRC32 crc=new CRC32();crc.update(raw,0,raw.length-8);
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
            if(in.readInt()!=4||in.readDouble()!=p.capacity)return false;
            int origin=in.readInt();
            boolean on=in.readBoolean(),apply=in.readBoolean();
            double ref=in.readDouble();int n=in.readInt();
            if(n==0?origin!=-1:origin!=SOC.ordinal()&&origin!=SOC_ALT.ordinal())return false;
            if(n<0||n>SIZE||!Double.isNaN(ref)&&!Engine.valid(ref,p.capacity*.5,p.capacity*1.15))return false;
            double initial=in.readDouble();long first=in.readLong();int later=in.readInt();
            String rejected=in.readUTF();
            if(rejected.length()>100||first<0||later<0||later>SIZE)return false;
            if(Double.isNaN(initial)?first!=0||later!=0:n<MIN_WINDOWS||!plausible(initial,p))return false;
            BatteryHealth restored=new BatteryHealth();
            for(int i=0;i<n;i++){
                double odo=in.readDouble(),level=in.readDouble();
                double c=in.readDouble(),k=in.readDouble(),d=in.readDouble(),e=in.readDouble();long t=in.readLong();
                if(!plausible(c,p)||!Engine.valid(k,MIN_KM-1e-7,20000)||!Engine.valid(d,MIN_DROP-1e-7,100)||
                   !Engine.valid(e*100/k,5,80)||!finite(e)||Math.abs(c-e*100/d)>1e-6||t<0)return false;
                if(!Engine.valid(level,10,95)||level<d+10-1e-7||!Engine.valid(odo,k-1.500001,3000000)||
                   i>0&&odo>restored.endOdo[i-1]-restored.km[i-1]+1.500001)return false;
                restored.endOdo[i]=odo;restored.startLevel[i]=level;
                restored.capacity[i]=c;restored.km[i]=k;restored.drop[i]=d;restored.energy[i]=e;restored.recorded[i]=t;
            }
            Checkpoint checkpoint=in.readBoolean()?Checkpoint.read(in,p):null;
            if(checkpoint!=null&&(!on||n>0&&(checkpoint.channel!=origin||checkpoint.startOdo<restored.endOdo[0])))return false;
            if(in.available()!=8||in.readLong()!=crc.getValue())return false;
            firstStable=initial;firstStableAt=first;sinceFirst=later;lastRejected=rejected;
            System.arraycopy(restored.endOdo,0,endOdo,0,SIZE);System.arraycopy(restored.startLevel,0,startLevel,0,SIZE);
            System.arraycopy(restored.capacity,0,capacity,0,SIZE);System.arraycopy(restored.energy,0,energy,0,SIZE);
            System.arraycopy(restored.km,0,km,0,SIZE);System.arraycopy(restored.drop,0,drop,0,SIZE);
            System.arraycopy(restored.recorded,0,recorded,0,SIZE);count=n;poolSource=origin;reference=ref;enabled=on;
            open=false;saved=checkpoint;reason=on?"等待纯电行驶":"容量学习已暂停";
            summarize();if(checkpoint!=null)reason="已保存纯电进度，等待完整车况核对";
            useForRange=on&&apply&&usable(p);
            return true;
        }catch(IllegalArgumentException|IOException invalid){return false;}
    }
}
