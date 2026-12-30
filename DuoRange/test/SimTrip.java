package local.menglong.duorange;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;

/** Private probe only. A 102 km course at wall-clock speed. No real vehicle or recording. */
final class SimTrip {
    static final int TRIP=18;
    static final double RATE=8.2,START_KM=99043;
    final long begin;
    final int seconds;
    final double ramp,baseSpeed,middle,omega,distance;
    private SimTrip(long stamp,int duration){
        if(duration!=5400&&duration!=80)throw new IllegalArgumentException("trip duration");
        seconds=duration;
        begin=stamp;
        ramp=duration==5400?30:8;
        middle=seconds-2*ramp;
        omega=2*Math.PI*(duration==5400?18:1)/middle;
        distance=duration==5400?102:1.4;
        baseSpeed=distance*3600/(seconds-ramp);
    }
    private static File path(Context context){return new File(context.getFilesDir(),"sim-course.dat");}
    static SimTrip set(Context context,int length){
        SimTrip run=new SimTrip(SystemClock.elapsedRealtime()+24000,length);
        try(DataOutputStream file=new DataOutputStream(new FileOutputStream(path(context)))){
            file.writeLong(run.begin);file.writeInt(run.seconds);
        }catch(IOException e){throw new AssertionError(e);}
        return run;
    }
    static SimTrip get(Context context){
        try(DataInputStream file=new DataInputStream(new FileInputStream(path(context)))){
            return new SimTrip(file.readLong(),file.readInt());
        }catch(IOException e){throw new IllegalStateException("missing trip",e);}
    }
    static String decimal(double v,int p){
        double multiplier=p==1?10.0:p==2?100:1000;
        return Double.toString(Math.round(v*multiplier)/multiplier);
    }
    final class Data {
        final double t,speed,km,soc,fuel,gas;
        final boolean driving;
        Data(long now){
            double relative=(now-begin)/1000.0;
            t=Math.min(seconds,Math.max(0,relative));
            driving=relative>=0&&relative<seconds;
            double m=t-ramp;
            if(t<ramp){
                speed=baseSpeed*t/ramp;
                km=speed*t/7200;
            }else if(t>=seconds-ramp){
                speed=baseSpeed*(seconds-t)/ramp;
                km=distance-speed*(seconds-t)/7200;
            }else{
                speed=baseSpeed+11*Math.sin(omega*m);
                km=(baseSpeed*(m+ramp*.5)+11*(1-Math.cos(omega*m))/omega)/3600;
            }
            soc=20+1.25*Math.sin(t*2*Math.PI*7/seconds);
            fuel=(33-km*RATE/100)*100/55;
            // Prior 100 km in electric mode. Only a complete low-SOC window is representative.
            gas=RATE*Math.min(1,km/100);
        }
        String value(Signal key){
            switch(key){
                case SOC:case SOC_ALT:return decimal(soc,2);
                case TANK:return decimal(fuel,3);
                case GAS:return decimal(gas,3);
                case EV:return "24.8";
                case ODO:return decimal(START_KM+Math.floor(km),1);
                case SPEED:case V_SPEED:return decimal(speed,1);
                case GEAR:case GEAR_ALT:return driving?"D":"P";
                case CHARGE:case PLUG:case FAST:case PARK_CHARGE:case V2L:case DOWN:return "0";
                case MODE:case V_MODE:return t==0&&!driving?"3":"0";
                case TRIP:return decimal(km,3);
                case TRIP_GAS:return t>0?"8.2":"0";
                case TRIP_SPEED:return t>0?decimal(3600*km/t,1):"0";
                case HV:return "381";
                case RPM:return driving?decimal(1300+9*speed,1):"0";
                case EQUIV:return "7.2";
                case ORIG_G:return "445";
                case ORIG_E:return "19";
                case OUT:return "23";
                case READY:return "1";
                default:return null;
            }
        }
        String[] values(String[] keys){
            String[] result=new String[keys.length];
            for(int i=0;i<keys.length;i++){
                Signal field=Signal.byId(keys[i]);
                if(field==null)throw new IllegalArgumentException(keys[i]);
                result[i]=value(field);
            }
            return result;
        }
    }
    Data now(){return new Data(SystemClock.elapsedRealtime());}
    /** Independent accelerated preflight, never reported as the wall-clock run. */
    static void verify(){
        SimTrip run=new SimTrip(10000,5400);
        Engine engine=new Engine();Engine.Params params=new Engine.Params();
        double last=0;int threshold=0;
        for(int i=-1;i<=run.seconds;i++){
            long at=run.begin+i*1000L;
            Data point=run.new Data(at);
            if(point.km<last||point.speed<0||point.speed>81||point.soc>22)throw new AssertionError("curve "+i);
            last=point.km;
            Engine.Frame f=new Engine.Frame(point.values(Engine.IDS),at);
            engine.accept(f,params);
            Engine.Pair pair=engine.calc(f,params,at);
            if(pair.e.isEmpty()||f.km<START_KM+101&&!pair.g.isEmpty())throw new AssertionError("premature estimate "+i);
            if(f.km>=START_KM+101&&pair.g.isEmpty())throw new AssertionError("late estimate "+i);
            if(!pair.g.isEmpty()&&threshold==0)threshold=i;
        }
        if(Math.abs(last-102)>1e-6||engine.lastG!=RATE||threshold<5300||threshold>=5400)throw new AssertionError("trip model");
    }
}
