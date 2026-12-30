package local.menglong.duorange;

import android.os.*;
import java.util.Arrays;
import java.util.concurrent.*;

/** Additional, explicitly opt-in comfort signals. Never included in the standard 99 inputs,
 * the sharing provider, learning, audio rules, or the parking decision. */
enum Cabin {
    POWER("car.hvac.power_mode","空调电源",1),
    DRIVER("car.hvac.driver_temperature_stepless","主驾无级温度",10,40),
    PASSENGER("car.hvac.passenger_temperature_stepless","副驾无级温度",10,40),
    VENTS("car.hvac.blower_mode","吹风方向",3),
    FRONT("car.hvac.front_defrost_enable","前除霜",1),
    REAR("car.hvac.rear_defrost_enable","后除霜",1),
    WHEEL("car.basic.steer_wheel_heating_enable","方向盘加热",1),
    CLEAN("car.hvac.aqs_enable","空气质量系统",1),
    ION("car.hvac.anion_enable","负离子",1),
    COMFORT("car.hvac.setting.comfort_curve","舒适曲线",2),
    HEAT("car.comfort_setting.driver_seat_heating_level","主驾加热",3),
    COOL("car.comfort_setting.driver_seat_ventilation_level","主驾通风",3),
    RIGHT_HEAT("car.comfort_setting.passenger_seat_heating_level","副驾加热",3),
    RIGHT_COOL("car.comfort_setting.passenger_seat_ventilation_level","副驾通风",3),
    HEAT9("car.comfort_setting.driver_seat_heating_level_nine","主驾加热九级",9),
    COOL9("car.comfort_setting.driver_seat_ventilation_level_nine","主驾通风九级",9),
    RIGHT_HEAT9("car.comfort_setting.passenger_seat_heating_level_nine","副驾加热九级",9),
    RIGHT_COOL9("car.comfort_setting.passenger_seat_ventilation_level_nine","副驾通风九级",9);
    static final Cabin[] FIELDS=values();
    static final String[] IDS=new String[FIELDS.length];
    static {for(Cabin field:FIELDS)IDS[field.ordinal()]=field.id;}
    final String id,label;
    final int lo,hi;
    Cabin(String name,String title,int maximum){this(name,title,0,maximum);}
    Cabin(String name,String title,int min,int max){id=name;label=title;lo=min;hi=max;}
    static Cabin lookup(String id){for(Cabin field:FIELDS)if(field.id.equals(id))return field;return null;}
    double parse(String raw){
        if(raw==null||raw.length()>48)return Engine.NA;
        if(hi==1){
            String s=raw.trim();
            if("true".equalsIgnoreCase(s)||"on".equalsIgnoreCase(s))return 1;
            if("false".equalsIgnoreCase(s)||"off".equalsIgnoreCase(s))return 0;
        }
        double v=Engine.read(raw,lo,hi);
        return lo>0||Math.rint(v)==v?v:Engine.NA;
    }
    String text(double v){
        if(!Engine.valid(v,lo,hi))return "—";
        if(lo==10)return Signal.number(v)+" ℃";
        if(hi==1)return v==1?"开":"关";
        if(this==VENTS)return new String[]{"吹面","面脚","吹脚","脚部除霜"}[(int)v];
        if(this==COMFORT)return new String[]{"经济","标准","强劲"}[(int)v];
        return v==0?"关":Signal.number(v)+" 级";
    }
    static final class Snapshot {
        static final long TTL=5000;
        final long time;
        final int valid;
        private final double[] data=new double[FIELDS.length];
        Snapshot(long start,String[] values){
            time=start;int n=0;
            for(Cabin field:FIELDS){
                int i=field.ordinal();
                data[i]=values!=null&&values.length==FIELDS.length?field.parse(values[i]):Engine.NA;
                if(Double.isFinite(data[i]))n++;
            }
            valid=n;
        }
        boolean fresh(long now){return time>=0&&now>=time&&now-time<=TTL;}
        boolean sameValues(Snapshot other){return this==other||other!=null&&Arrays.equals(data,other.data);}
        double value(Cabin field){return data[field.ordinal()];}
        String show(Cabin field){return field.text(value(field));}
        String seat(Cabin normal,Cabin fine){
            double level=value(normal),other=value(fine);
            if(Double.isFinite(other)&&(!Double.isFinite(level)||level==0&&other>0))return fine.text(other);
            return normal.text(level);
        }
    }
    static String value(Snapshot s,Cabin field){return s==null?"—":s.show(field);}
    static String driver(Engine.Frame main,Snapshot extra){
        if(main!=null&&main.has(Signal.HVAC))return Signal.HVAC.text(main.get(Signal.HVAC),false);
        return value(extra,DRIVER);
    }
    static String fan(Engine.Frame main){
        if(main==null)return "—";
        if(main.has(Signal.FAN))return Signal.number(main.get(Signal.FAN))+" 档";
        return main.has(Signal.FAN_FINE)?Signal.number(main.get(Signal.FAN_FINE))+" 原始值":"—";
    }

    /** Separate budget and one outstanding call maximum. A slow comfort service never blocks the main reader. */
    static final class Reader {
        private final ExecutorService io=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"DuoRange climate");t.setDaemon(true);return t;});
        private final Handler main=new Handler(Looper.getMainLooper());
        private static final int[] CUTS={0,6,10,14,18};
        private IBinder current;
        private Object generation,refused;
        private long next,token;
        private boolean busy,closed,small;
        private Snapshot last;
        private String note="空调专用读取未开启";
        Snapshot current(long now){return last!=null&&last.fresh(now)?last:null;}
        String note(long now){
            if(last!=null&&!last.fresh(now))return "专用读数已过期";
            return note;
        }
        void close(){closed=true;last=null;current=null;io.shutdownNow();main.removeCallbacksAndMessages(null);}
        void tick(IBinder remote,Object owner,String caller,boolean wanted,boolean blocked){
            if(closed)return;
            if(generation!=owner){
                current=null;generation=owner;last=null;refused=null;small=false;next=0;token++;
            }
            if(!wanted||blocked||remote==null||owner==refused){
                if(current!=null){current=null;token++;next=0;}
                last=null;note=!wanted?"空调专用读取未开启":blocked||owner==refused?"空调专用读取未授权":"等待车辆适配服务";return;
            }
            if(current!=remote){current=remote;last=null;token++;next=0;}
            long now=SystemClock.elapsedRealtime();
            if(busy||now<next)return;
            long expected=token;boolean split=small;
            busy=true;next=now+1900;
            if(last==null)note="正在读取空调专用信号";
            try{
                io.execute(()->{
                    String[] result=null;boolean part=split,denied=false;
                    try{
                        if(!part){
                            try{result=Adapter.batch(remote,caller,IDS);}
                            catch(IllegalArgumentException|TransactionTooLargeException unsupported){result=null;}
                        }
                        if(result==null){
                            part=true;result=new String[IDS.length];
                            for(int i=1;i<CUTS.length;i++){
                                if(Thread.currentThread().isInterrupted()||SystemClock.elapsedRealtime()-now>900)break;
                                String[] list=Arrays.copyOfRange(IDS,CUTS[i-1],CUTS[i]);
                                String[] row;
                                try{row=Adapter.batch(remote,caller,list);}
                                catch(IllegalArgumentException|TransactionTooLargeException unsupported){continue;}
                                if(row!=null)System.arraycopy(row,0,result,CUTS[i-1],row.length);
                            }
                        }
                    }catch(SecurityException no){denied=true;result=null;}
                    catch(RemoteException|RuntimeException lost){result=null;}
                    final Snapshot data=result==null?null:new Snapshot(now,result);
                    final boolean deniedRead=denied,usingParts=part;
                    main.post(()->{
                        busy=false;
                        if(closed||token!=expected||current!=remote||generation!=owner)return;
                        small=usingParts;
                        if(deniedRead){refused=owner;last=null;note="空调专用读取未授权";return;}
                        long at=SystemClock.elapsedRealtime();
                        last=data!=null&&data.fresh(at)?data:null;
                        note=last==null?"专用信号未及时返回":(small?"分段":"整批")+" · 空调专用 "+last.valid+" / "+IDS.length+" 项有效";
                        if(last==null||last.valid==0)next=at+10000;
                    });
                });
            }catch(RejectedExecutionException stopped){busy=false;}
        }
    }
}
