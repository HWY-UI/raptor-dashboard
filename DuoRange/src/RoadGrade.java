package local.menglong.duorange;

import static local.menglong.duorange.Signal.*;
import java.util.Arrays;

/** Short-lived rate adjustments for the current road. Distinct from consumption and capacity learning. */
final class RoadGrade {
    static final int LIMIT=12;
    static final double STEP=.2, MIN_DISTANCE=.6, RECOVERY=.8;
    static final long MIN_TIME=30000;
    boolean enabled=true;
    int revision,changes,dir,blocks,count;
    String status="等待连续行程与坡度";
    double km,deltaHeight=Double.NaN,deltaSoc=Double.NaN,usedE=Double.NaN,usedG=Double.NaN;
    double factorE=1,factorG=1,decay;
    long startAt,endAt;
    final Record[] history=new Record[LIMIT];
    private final Mark start=new Mark(),previous=new Mark(),edge=new Mark(),last=new Mark();
    private boolean running,validE,validG,active,hasCombustion;
    private double integrated,angleSum,angleKm,asc,desc,fromE,fromG;
    private long until;
    private int channel;
    static final class Record {
        final int dir;
        final long wall,elapsed;
        final double km,meters,level,electric,fuel,eFactor,gFactor;
        Record(int d,long date,long duration,double length,double altitude,double soc,double e,double g,double fe,double fg){
            dir=d;wall=date;elapsed=duration;km=length;meters=altitude;level=soc;electric=e;fuel=g;eFactor=fe;gFactor=fg;
        }
    }
    static final class Mark {
        long at;
        double km,odo,altitude,soc,petrol,speed,energy,gas,rpm;
        void read(Engine.Frame frame){
            at=frame.time;km=frame.get(TRIP);odo=frame.km;soc=frame.soc;petrol=frame.tank;
            altitude=frame.get(ALT);speed=frame.speed;rpm=frame.get(RPM);
            energy=km*frame.get(TRIP_EV)/100d;
            gas=km*frame.get(TRIP_GAS)/100d;
        }
        void set(Mark m){
            at=m.at;km=m.km;odo=m.odo;soc=m.soc;petrol=m.petrol;altitude=m.altitude;
            speed=m.speed;energy=m.energy;gas=m.gas;rpm=m.rpm;
        }
    }
    boolean active(){return enabled&&active;}
    boolean protectedInterval(){return active()||enabled&&decay>0;}
    String detail(boolean electric){
        if(!enabled||!protectedInterval())return "";
        double change=((electric?factorE:factorG)-1)*100;
        return Math.abs(change)<.05?" · 该项沿用日常基准":" · "+status+"临时修正 "+(change>0?"+":"")+Signal.number(change)+"%";
    }
    boolean adjusted(){return enabled&&(factorE!=1||factorG!=1);}
    static boolean finite(double a){return Double.isFinite(a);}
    private static double clip(double x,double lo,double hi){return Math.max(lo,Math.min(hi,x));}
    double effective(double daily,boolean electric){
        if(!enabled||!finite(daily))return daily;
        double factor=electric?factorE:factorG;
        return factor==1?daily:clip(daily*factor,electric?5:2,electric?80:35);
    }
    void setEnabled(boolean on,long wall){
        if(on==enabled)return;
        end(wall,on?"等待新的坡段":"长坡修正已关闭");enabled=on;
        status=on?"等待新的坡段":"长坡修正已关闭";changes++;
    }
    private void resetBlock(){
        integrated=angleSum=angleKm=asc=desc=0;
    }
    private void close(long wall){
        if(active&&km>=MIN_DISTANCE-1e-6){
            System.arraycopy(history,0,history,1,Math.min(LIMIT-1,count));
            history[0]=new Record(dir,Math.max(0,wall),endAt-startAt,km,deltaHeight,deltaSoc,usedE,usedG,factorE,factorG);
            count=Math.min(count+1,LIMIT);revision++;
        }
        active=false;dir=blocks=0;km=0;usedE=usedG=deltaHeight=deltaSoc=Double.NaN;changes++;
    }
    void end(long wall,String reason){
        if(running||active||decay>0||adjusted()){
            close(wall);running=false;resetBlock();decay=0;factorE=factorG=1;until=0;
        }
        if(enabled&&reason!=null&&!reason.equals(status)){status=reason;changes++;}
    }
    void resetHistory(){Arrays.fill(history,null);count=0;revision++;changes++;}
    private void note(String text){if(!text.equals(status)){status=text;changes++;}}
    private void cool(double distance,long at){
        if(decay<=0)return;
        decay=at>=until?0:Math.max(0,decay-distance);
        if(decay<.0001)decay=0;
        factorE=1+(fromE-1)*decay/RECOVERY;
        factorG=1+(fromG-1)*decay/RECOVERY;
        changes++;
    }
    /** Only complete read frames enter this method. Fast overlays never add road distance. */
    void accept(Engine.Frame f,Engine.Params p,long now,long wall,double baseE,double baseG){
        if(!enabled)return;
        if(f==null||!f.fresh(now)||now-f.time>3000||f.pluginPending||f.conflict||f.highOff||
                f.plugged()||f.get(CHARGE)!=0||f.get(PLUG)!=0||f.get(FAST)!=0||
                f.get(PARK_CHARGE)==1||f.get(V2L)==1){
            end(wall,"充电、下电或车况中断，沿用日常值");return;
        }
        if(!finite(f.speed)||f.speed<3||!(f.gear==2||f.gear==5)){
            end(wall,"等待连续前进行程");return;
        }
        if(!f.has(TRIP)||!finite(f.km)){
            end(wall,"缺本次里程或总里程，沿用日常值");return;
        }
        double angle=f.get(SLOPE);
        if(!finite(angle)&&!f.has(ALT)){
            end(wall,"缺坡度和海拔，沿用日常值");return;
        }
        if(finite(angle)&&Math.abs(angle)>23){end(wall,"坡度超出可核对范围");return;}
        if(running&&f.time==previous.at)return;
        last.read(f);
        if(!running){
            channel=f.socField.ordinal();
            previous.set(last);edge.set(last);running=true;resetBlock();
            note("核对坡度与本次里程");return;
        }
        long dt=last.at-previous.at;
        double dk=last.km-previous.km,od=last.odo-previous.odo;
        if(dt<=0||dt>8000||dk<0||od<0||dk>.21+dt/12000d||od>1.1+dt/12000d||
            f.socField.ordinal()!=channel||Math.abs(last.soc-previous.soc)>2.01||last.petrol-previous.petrol>2.01){
            end(wall,"时间、里程或油电量变化异常");return;
        }
        double forward=(last.speed+previous.speed)*dt/7200000d;
        if(finite(last.altitude)&&finite(previous.altitude)&&Math.abs(last.altitude-previous.altitude)>10+forward*460){
            end(wall,"海拔跳变，沿用日常值");return;
        }
        if(dk==0&&last.at-edge.at>65000){end(wall,"本次里程更新过慢");return;}
        integrated+=forward;
        if(finite(angle)){
            angleKm+=forward;angleSum+=angle*forward;
            if(angle>=1.25)asc+=forward;else if(angle<=-1.25)desc+=forward;
        }
        if(dir!=0&&last.rpm>0)hasCombustion=true;
        previous.set(last);
        double span=last.km-edge.km;
        if(integrated>span*1.8+.27){end(wall,"车速与里程不一致");return;}
        if(span<STEP-.00001)return;
        if(integrated<Math.max(.04,span-.17)*.65||Math.abs(last.odo-edge.odo-span)>1.13){
            end(wall,"车速与里程不一致");return;
        }
        double rise=last.altitude-edge.altitude;
        if(finite(rise)&&Math.abs(rise)>span*450+6){end(wall,"海拔变化异常");return;}
        int slope=0;
        if(angleKm>=integrated*.75&&angleKm>0){
            double average=angleSum/angleKm;
            if(asc>=angleKm*.75&&average>=1.5)slope=1;
            if(desc>=angleKm*.75&&average<=-1.5)slope=-1;
            if(slope!=0&&finite(rise)&&rise*slope<-3){end(wall,"坡度与海拔方向冲突");return;}
        }else if(finite(rise)&&Math.abs(rise)>=span*30){
            slope=rise>0?1:-1;
        }
        if(slope==0){
            if(active){
                fromE=factorE;fromG=factorG;decay=RECOVERY;until=last.at+90000;
            }
            if(dir!=0)close(wall);
            cool(span,last.at);
            note(decay>0?"回到平路，逐步恢复日常值":"平缓路段 · 日常能耗");
        }else{
            if(slope!=dir){
                if(dir!=0)close(wall);
                dir=slope;start.set(edge);startAt=edge.at;
                validE=finite(start.energy);validG=finite(start.gas);
                hasCombustion=start.rpm>0||last.rpm>0;
                factorE=factorG=1;decay=0;
            }
            blocks++;endAt=last.at;km=last.km-start.km;
            deltaHeight=last.altitude-start.altitude;deltaSoc=last.soc-start.soc;
            if(Math.abs(last.odo-start.odo-km)>1.6||finite(deltaHeight)&&dir*deltaHeight< -4){
                end(wall,"坡段里程或海拔不一致");return;
            }
            if(!finite(last.energy)||!finite(edge.energy))validE=false;
            if(!finite(last.gas)||!finite(edge.gas))validG=false;
            if(last.gas<edge.gas-Math.max(.035,last.km*.001))validG=false;
            if(last.energy<edge.energy-Math.max(.25,last.km*.001)&&dir>0)validE=false;
            usedE=validE?last.energy-start.energy:Double.NaN;
            usedG=validG?last.gas-start.gas:Double.NaN;
            if(Math.abs(usedE)>km*1.7+.15||usedE< -km*.9-.15){validE=false;usedE=Double.NaN;}
            if(usedG>km*.75+.02||usedG<-.01){validG=false;usedG=Double.NaN;}
            if(finite(usedG)&&usedG<0)usedG=0;
            active=blocks>=3&&km>=MIN_DISTANCE-.00001&&endAt-startAt>=MIN_TIME;
            if(active){
                // Ignore changes below the uncertainty of two rounded trip averages.
                double epsilon=.05*(last.km+start.km)/km;
                double weight=clip(.24+.13*km,.28,.60);
                double ev=usedE*100/km,gas=usedG*100/km;
                boolean recovery=dir<0&&deltaSoc>=.5&&finite(ev)&&ev<=epsilon;
                boolean cut=dir<0&&(hasCombustion||start.gas>0)&&last.rpm==0&&finite(gas)&&gas<=epsilon;
                factorE=adjust(baseE,ev,epsilon,weight,dir,recovery);
                factorG=adjust(baseG,gas,epsilon,weight,dir,cut);
                note(dir>0?"长上坡":"长下坡");
            }else note(dir>0?"正在核对上坡":"正在核对下坡");
            changes++;
        }
        edge.set(last);resetBlock();
    }
    private static double adjust(double base,double measured,double noise,double weight,int sign,boolean reduction){
        if(!finite(base)||base<=0||!finite(measured))return 1;
        if(sign<0&&reduction)return 1-Math.min(.18,weight*.45);
        if(measured<=noise||noise>base*.45||sign*(measured-base)<=noise)return 1;
        // Never divide by zero or extrapolate an entire trip at a regenerative rate.
        return clip(1+weight*(measured/base-1),.76,1.55);
    }
    String encode(){
        StringBuilder output=new StringBuilder("G1");
        for(int i=0;i<count;i++){
            Record e=history[i];
            output.append('|').append(e.dir).append(',').append(e.wall).append(',').append(e.elapsed).append(',')
                .append(e.km).append(',').append(e.meters).append(',').append(e.level).append(',')
                .append(e.electric).append(',').append(e.fuel).append(',').append(e.eFactor).append(',').append(e.gFactor);
        }
        return output.toString();
    }
    boolean restore(String encoded){
        if(encoded==null||encoded.length()>8192)return false;
        if(encoded.isEmpty())return true;
        String[] lines=encoded.split("\\|",-1);
        if(!"G1".equals(lines[0])||lines.length>LIMIT+1)return false;
        Record[] result=new Record[LIMIT];
        try{
            for(int j=1;j<lines.length;j++){
                String[] x=lines[j].split(",",-1);if(x.length!=10)return false;
                int sign=Integer.parseInt(x[0]);long wall=Long.parseLong(x[1]),time=Long.parseLong(x[2]);
                double[] d=new double[7];for(int i=0;i<7;i++)d[i]=Double.parseDouble(x[i+3]);
                if(Math.abs(sign)!=1||wall<0||time<MIN_TIME||!Engine.valid(d[0],MIN_DISTANCE-.00001,20000)
                        ||!Engine.valid(d[5],.76,1.55)||!Engine.valid(d[6],.76,1.55))return false;
                for(double n:d)if(Double.isInfinite(n))return false;
                result[j-1]=new Record(sign,wall,time,d[0],d[1],d[2],d[3],d[4],d[5],d[6]);
            }
        }catch(NumberFormatException bad){return false;}
        count=lines.length-1;System.arraycopy(result,0,history,0,LIMIT);return true;
    }
}
