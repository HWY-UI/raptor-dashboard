package local.menglong.duorange;

import java.util.Arrays;
import java.util.Locale;

/** Optional read-only drive data. The original 99 slots and learning inputs remain unchanged. */
final class Powertrain {
    static final int ENGINE_RPM=0,ENGINE_KW=1,FRONT_RPM=2,FRONT_KW=3,REAR_RPM=4,REAR_KW=5,MOTOR_KW=6,COUNT=7;
    static final int ALL=(1<<COUNT)-1;
    static final int OPTIONAL=(1<<ENGINE_KW)|(1<<FRONT_RPM)|(1<<FRONT_KW)|(1<<REAR_RPM)|(1<<REAR_KW);
    static final long TTL=2500;
    static final String[] LABEL={"发动机转速","发动机功率","前电机转速","前电机功率","后电机转速","后电机功率","电机功率（未分轴）"};
    static final String[] TAG={"机","机","前","前","后","后","电机"};
    static final String[] UNIT={"rpm","kW","rpm","kW","rpm","kW","kW"};
    static final String[] DEMO={"机 1860 rpm","机 42.3 kW","前 3250 rpm","前 18.2 kW","后 2740 rpm","后 -6.8 kW","电机 11.4 kW"};
    // The five new quantities are candidates, not proven properties of this firmware.
    // One deliberately selected family per attempt. Never infer an axle from total power.
    static final String[] KEYS={
        "car.basic.engine_speed","car.basic.engine_power","car.basic.engine_torque",
        "car.ev_info.front_motor_speed","car.ev_info.front_motor_power","car.ev_info.front_motor_torque",
        "car.ev_info.rear_motor_speed","car.ev_info.rear_motor_power","car.ev_info.rear_motor_torque"
    };
    static final String[] SIGNAL_NAMES={"发动机转速","发动机功率","发动机扭矩","前电机转速","前电机功率","前电机扭矩","后电机转速","后电机功率","后电机扭矩"};
    static String[] keys(String override){
        String[] fields=KEYS.clone();
        if(override==null||override.isEmpty())return fields;
        String[] tokens=override.split("\n",-1);
        if(tokens.length!=fields.length)throw new IllegalArgumentException("字段数不正确");
        for(int i=0;i<tokens.length;i++){
            String group=i<3?"(?:engine|ice)":i<6?"(?:front|front_drive|frt)_motor":"(?:rear|rear_drive|rr)_motor";
            String quantity=i%3==0?"(?:speed|rpm)":i%3==1?"(?:power|power_kw)":"(?:torque|torque_nm)";
            if(!tokens[i].matches("car\\.(?:ev_info|basic)\\."+group+"_(?:actual_)?"+quantity))
                throw new IllegalArgumentException("第 "+(i+1)+" 项应为 "+SIGNAL_NAMES[i]+" 的只读标识");
            fields[i]=tokens[i];
        }
        return fields;
    }
    static String unit(int i){return i%3==0?"rpm":i%3==1?"kW":"N·m";}
    static final class Batch {
        final long time;
        final double[] sample=new double[9];
        final String[] keys;
        Batch(long stamp,String[] ids,String[] raw){
            time=stamp;keys=ids.clone();Arrays.fill(sample,Engine.NA);
            if(ids.length!=9||raw==null||raw.length!=9)return;
            for(int i=0;i<9;i++){
                double max=i%3==0?(i==0?12000:30000):i%3==1?500:3000;
                double v=Engine.read(raw[i],i==0?0:-max,max);
                if(v!=-1)sample[i]=v;
            }
        }
        boolean fresh(long now){return time>=0&&time<=now&&now-time<=TTL;}
        boolean anyExtra(){return (validMask()&~1)!=0;}
        int validMask(){
            int bits=0;
            for(int i=0;i<sample.length;i++)if(Double.isFinite(sample[i]))bits|=1<<i;
            return bits;
        }
        private Batch(Batch raw,int allowed){
            time=raw.time;keys=raw.keys;
            for(int i=0;i<sample.length;i++)sample[i]=(allowed&(1<<i))==0?Engine.NA:raw.sample[i];
        }
        Batch approved(int allowed){
            int live=validMask();
            if((allowed&live)==0)return null;
            return (live&~allowed)==0?this:new Batch(this,allowed);
        }
    }
    static final class Meter {
        final double value;
        final String source;
        final boolean estimated;
        Meter(double v,String from,boolean derived){value=v;source=from;estimated=derived;}
        String show(int metric){return formatted(metric,value,estimated);}
    }
    static String formatted(int index,double v,boolean estimated){
        if(!Double.isFinite(v))return "";
        String value;
        if(index==ENGINE_RPM||index==FRONT_RPM||index==REAR_RPM)value=Long.toString(Math.round(v));
        else{
            long tenths=Math.round(Math.abs(v)*10);
            value=(v<0&&tenths>0?"-":"")+(tenths/10)+"."+(tenths%10);
        }
        return TAG[index]+" "+(estimated?"≈":"")+value+" "+UNIT[index];
    }
    static boolean valid(int i,String text){
        if(i<0||i>=COUNT||text==null||text.length()>24||!text.startsWith(TAG[i]+" ")||!text.endsWith(" "+UNIT[i]))return false;
        int from=TAG[i].length()+1,until=text.length()-1-UNIT[i].length();
        if(until<=from)return false;
        if(text.charAt(from)=='≈'&&i%2==1)from++;
        if(until<=from)return false;
        boolean rpm=i==ENGINE_RPM||i==FRONT_RPM||i==REAR_RPM;
        int dot=-1,first=from;
        if(text.charAt(first)=='-'&&i!=ENGINE_RPM)first++;
        if(first>=until)return false;
        for(int n=first;n<until;n++){
            char c=text.charAt(n);
            if(c=='.'&&!rpm&&dot==-1&&n>first){dot=n;continue;}
            if(c<'0'||c>'9')return false;
        }
        if(!rpm&&dot!=until-2)return false;
        double limit=rpm?(i==ENGINE_RPM?12000:30000):500;
        return Double.isFinite(Engine.parseInput(text.substring(from,until),-limit,limit));
    }
    static Meter read(int index,Engine.Frame f,Batch optional,long now,boolean allowExtra){
        if(index<0||index>=COUNT)return null;
        boolean fresh=f!=null&&f.fresh(now)&&now-f.time<=TTL;
        Batch batch=allowExtra&&optional!=null&&optional.fresh(now)&&fresh?optional:null;
        if(index==ENGINE_RPM&&fresh&&f.has(Signal.RPM))return new Meter(f.get(Signal.RPM),Signal.RPM.id,false);
        if(index==MOTOR_KW){
            if(fresh&&f.has(Signal.POWER))return new Meter(f.get(Signal.POWER),Signal.POWER.id,false);
            return null;
        }
        int k=(index/2)*3;
        if((index&1)==0){
            if(batch!=null&&Double.isFinite(batch.sample[k]))return new Meter(batch.sample[k],batch.keys[k],false);
            if(index==FRONT_RPM&&fresh&&f.has(Signal.MOTOR))
                return new Meter(f.get(Signal.MOTOR),Signal.MOTOR.id+" · 原版前轴映射",false);
            return null;
        }
        if(batch==null)return null;
        double direct=batch.sample[k+1];
        if(Double.isFinite(direct))return new Meter(direct,batch.keys[k+1],false);
        return estimate(batch,k);
    }
    static Meter estimate(Batch batch,int k){
        if(batch==null||k<0||k>6||k%3!=0)return null;
        double rpm=batch.sample[k],torque=batch.sample[k+2];
        if(!Double.isFinite(rpm)||!Double.isFinite(torque))return null;
        double kw=rpm*torque*(Math.PI/30000.0);
        if(!Engine.valid(kw,-500,500))return null;
        return new Meter(kw,batch.keys[k]+" × "+batch.keys[k+2]+" · 同批轴功率估算",true);
    }
    /** One cached rendering per input. Each display label is recomputed only if its source changes. */
    static final class Cache {
        Engine.Frame frame;
        Batch batch;
        Engine.Pair base,output;
        int mask;
        boolean fresh,extra;
        Engine.Pair make(Engine.Pair pair,int selected,Engine.Frame f,Batch values,long now,boolean confirmed){
            if(selected==0)return pair;
            boolean good=f!=null&&f.fresh(now)&&now-f.time<=TTL;
            boolean enabled=confirmed&&values!=null&&values.fresh(now);
            if(pair==base&&frame==f&&batch==values&&fresh==good&&extra==enabled&&mask==selected)return output;
            String[] data=new String[COUNT];
            for(int i=0;i<COUNT;i++)if((selected&(1<<i))!=0){
                Meter m=read(i,f,values,now,enabled);if(m!=null)data[i]=m.show(i);
            }
            base=pair;mask=selected;frame=f;batch=values;fresh=good;extra=enabled;
            output=new Engine.Pair(pair.e,pair.g,pair.liters,data);return output;
        }
    }
}
