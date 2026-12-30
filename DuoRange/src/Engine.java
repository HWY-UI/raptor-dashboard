package local.menglong.duorange;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;
import static local.menglong.duorange.Signal.*;

/** No Android state, no guessed range, no interpolation of the OEM's kilometres. */
final class Engine {
    static final String[] IDS=Signal.ids(0,Signal.CORE);
    static final long TTL=8000, PARK_TTL=3000;
    static final double NA=Double.NaN;
    private static final Pattern DECIMAL=Pattern.compile("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][-+]?\\d{1,2})?");
    static boolean valid(double v,double lo,double hi){return v>=lo&&v<=hi;}
    // UI pixel coordinates may legitimately be 1023. Only sensor frames use sentinels.
    static double read(String s,double lo,double hi){
        double value=parseInput(s,lo,hi);
        return value==1023||value==-100||value==-1001?NA:value;
    }
    static double parseInput(String s,double lo,double hi){
        if(s==null||s.length()>48)return NA;
        String t=s.trim();
        // Short whole numbers and fixed-point sensor readings dominate polling.
        // Both operands fit exactly in a double. Use one correctly-rounded division
        // and keep the original grammar/parser for exponents and longer strings.
        int length=t.length();
        if(length==0)return NA;
        if(length<=9){
            boolean minus=t.charAt(0)=='-';
            int i=minus||t.charAt(0)=='+'?1:0;
            if(i==length)return NA;
            int n=0,scale=1,digits=0;
            boolean dot=false;
            for(;i<length;i++){
                char c=t.charAt(i);
                if(c=='.'&&!dot){dot=true;continue;}
                if(c<'0'||c>'9')break;
                n=n*10+(c-'0');digits++;
                if(dot)scale*=10;
            }
            if(i==length&&digits>0){
                double value=minus?-(double)n:n;
                if(scale!=1)value/=scale;
                return valid(value,lo,hi)?value:NA;
            }
        }
        if(!DECIMAL.matcher(t).matches())return NA;
        try{
            double v=Double.parseDouble(t);
            return valid(v,lo,hi)?v:NA;
        }catch(NumberFormatException bad){return NA;}
    }
    static double refillRate(double km,double litres){
        if(!valid(km,1,5000)||!valid(litres,.01,120))return NA;
        BigDecimal n=decimal(litres).movePointRight(2),d=decimal(km);
        if(n.compareTo(d.multiply(decimal(2)))<0||n.compareTo(d.multiply(decimal(35)))>0)return NA;
        return n.divide(d,2,RoundingMode.HALF_UP).doubleValue();
    }
    private static BigDecimal decimal(double number){return BigDecimal.valueOf(number);}
    static String editable(double value){
        return Double.isFinite(value)?decimal(value).stripTrailingZeros().toPlainString():"";
    }
    // Earlier installations saved these decimal settings as SharedPreferences floats.
    static double legacy(float n){return Float.isFinite(n)?Double.parseDouble(Float.toString(n)):NA;}
    private static String kilometers(BigDecimal amount,BigDecimal rate){
        if(amount.signum()<0||rate.signum()<=0||amount.compareTo(rate.multiply(decimal(9999)))>0)return "";
        return amount.divide(rate,0,RoundingMode.HALF_UP).toPlainString();
    }
    // Exact thousandths for common sensor/configuration decimals. The caller's
    // bounds cap the product at 15,000,000,000. Non-matching inputs (including
    // learned rates with more digits) retain the arbitrary-precision path.
    private static long milli(double v){
        long n=Math.round(v*1000);
        return v>=0&&v<=150&&n/1000d==v?n:-1;
    }
    private static String fixedKm(double level,double reserve,double size,double rate){
        long a=milli(level),b=milli(reserve),c=milli(size),d=milli(rate);
        if(a<0||b<0||c<0||d<=0)return null;
        long numerator=(a-b)*c,denominator=d*1000;
        return numerator<0||numerator>9999*denominator?"":Long.toString((numerator+denominator/2)/denominator);
    }
    static boolean hybrid(double mode){return mode==0||mode==2||mode==5;}
    static double first(double a,double b){return Double.isFinite(a)?a:b;}
    /** Exact transport for each value, never inferred just from the field name. */
    enum Path {
        EMPTY("未获取"), UNKNOWN("未记录来源"), BATCH("整批"), SPLIT("分段"),
        PUSH("订阅推送"), SINGLE("单项补读"), QUICK("快读");
        final String label;
        Path(String text){label=text;}
        static final Path[] ALL=values();
    }
    static final String[] SOC_CHOICES={"自动 · 主电量优先","仅主电量","仅备用电量"};
    static int socChoice(int value){return value>=0&&value<SOC_CHOICES.length?value:0;}
    static final class Frame {
        final long time;
        final double soc,tank,ev,gas,km,speed,gear,mode;
        final int socInput;
        final Signal socField;
        final boolean canLearn, conflict, highOff,pluginPending;
        private final double[] samples;
        private final Path[] origins;
        // The adapter can send a literal S or a numeric 4. Only numeric 4 is
        // eligible for the model-specific reverse setting, never the letter.
        private final int sportLetters;
        private static boolean sport(String s){return s!=null&&"S".equalsIgnoreCase(s.trim());}
        private static int letters(String[] raw,String[] extra){
            int main=raw!=null&&raw.length==Signal.CORE&&sport(raw[GEAR.ordinal()])?1:0;
            int other=extra!=null&&extra.length==Signal.EXTRA_IDS.length&&sport(extra[GEAR_ALT.ordinal()-Signal.CORE])?2:0;
            return main|other;
        }
        private static final double[] NO_TIRES=Signal.tires(null);
        private static final Path[] NO_PATHS=new Path[Signal.ALL.length];
        private final double[] tires;
        double tire(int i){return tires[i];}
        Frame(String[] raw,long at){this(raw,null,null,at);}
        Frame(String[] raw,String[] extra,String[] plugin,long at){this(raw,extra,plugin,at,false);}
        Frame(String[] raw,String[] extra,String[] plugin,long at,boolean pending){
            this(raw,extra,plugin,at,pending,null);
        }
        Frame(String[] raw,String[] extra,String[] plugin,long at,boolean pending,Path[] paths){
            this(raw,extra,plugin,at,pending,paths,decodeTires(extra));
        }
        private static double[] decodeTires(String[] extra){
            String data=extra!=null&&extra.length==Signal.EXTRA_IDS.length?extra[TPMS.ordinal()-Signal.CORE]:null;
            return data==null?NO_TIRES:Signal.tires(data);
        }
        private Frame(String[] raw,String[] extra,String[] plugin,long at,boolean pending,Path[] paths,double[] wheels){
            this(Signal.decode(raw,extra,plugin,wheels),wheels,at,letters(raw,extra),pending,
                paths==null||paths.length!=Signal.ALL.length?NO_PATHS:paths.clone(),0);
        }
        private Frame(double[] input,double[] wheelData,long at,int asLetters,boolean pending,Path[] paths,int selection){
            samples=input;tires=wheelData;time=at;sportLetters=asLetters;pluginPending=pending;origins=paths;
            socInput=socChoice(selection);
            socField=socInput==2||socInput==0&&!has(SOC)&&has(SOC_ALT)?SOC_ALT:SOC;
            soc=get(socField);tank=get(TANK);ev=get(EV);gas=get(GAS);km=get(ODO);
            double s=get(SPEED),v=get(V_SPEED),a=get(GEAR),b=get(GEAR_ALT);
            // A moving signal from either source always vetoes parking.
            speed=Double.isFinite(s)&&Double.isFinite(v)?Math.max(s,v):first(s,v);
            gear=first(a,b);
            conflict=Double.isFinite(a)&&Double.isFinite(b)&&a!=b;
            // test148 excludes vehicle.* power_model when mapping hybrid mode.
            // Keep that optional reading as a veto, never a source of permission to learn.
            mode=get(MODE);
            highOff=get(DOWN)==1||get(HV)<=60;
            canLearn=!pluginPending&&!highOff&&hybrid(mode)&&(!has(V_MODE)||hybrid(get(V_MODE)))
                &&get(CHARGE)==0&&get(PLUG)==0&&get(FAST)==0
                &&get(PARK_CHARGE)!=1&&get(V2L)!=1;
        }
        // A strict choice may suppress a range but may never borrow the other reading.
        // The original signals and their provenance remain available to diagnostics.
        Frame selectSoc(int choice){
            choice=socChoice(choice);
            return choice==socInput?this:new Frame(samples,tires,time,sportLetters,pluginPending,origins,choice);
        }
        /** Fast readings may refine a fresh complete sample, never advance its clock. */
        Frame motion(String[] main,String[] addon){
            double[] copy=samples;int sport=sportLetters;Path[] paths=origins;
            if(main!=null&&main.length==Signal.FAST_FIELDS.length)
                for(int i=0;i<main.length;i++){
                    Signal field=Signal.FAST_FIELDS[i];
                    double value=field.parse(main[i]);
                    if(Double.isFinite(value)){
                        int n=field.ordinal();
                        if(Double.compare(copy[n],value)!=0){
                            if(copy==samples)copy=samples.clone();
                            copy[n]=value;
                        }
                        if(paths[n]!=Path.QUICK){
                            if(paths==origins)paths=origins.clone();
                            paths[n]=Path.QUICK;
                        }
                        int bit=field==GEAR?1:field==GEAR_ALT?2:0;
                        if(bit!=0)sport=sport(main[i])?sport|bit:sport&~bit;
                    }
                }
            if(addon!=null&&addon.length==1){
                double v=V_SPEED.parse(addon[0]);
                if(Double.isFinite(v)){
                    int n=V_SPEED.ordinal();
                    if(Double.compare(copy[n],v)!=0){
                        if(copy==samples)copy=samples.clone();copy[n]=v;
                    }
                    if(paths[n]!=Path.QUICK){
                        if(paths==origins)paths=origins.clone();paths[n]=Path.QUICK;
                    }
                }
            }
            if(copy==samples&&sport==sportLetters&&paths==origins)return this;
            return new Frame(copy,tires,time,sport,pluginPending,paths,socInput);
        }
        // For presentation only. Freshness, parking and learning always use the new timestamp.
        boolean sameReadings(Frame other){
            return this==other||other!=null&&sportLetters==other.sportLetters&&socInput==other.socInput&&
                pluginPending==other.pluginPending&&java.util.Arrays.equals(samples,other.samples)&&
                java.util.Arrays.equals(tires,other.tires);
        }
        Path origin(Signal s){
            if(!has(s))return Path.EMPTY;
            Path p=origins[s.ordinal()];
            return p==null||p==Path.EMPTY?Path.UNKNOWN:p;
        }
        String via(Signal s){
            return (s.ordinal()<Signal.PLUGIN?"适配服务":"插件服务")+" · "+origin(s).label;
        }
        String describe(Signal field,boolean reverse){
            int bit=field==GEAR?1:field==GEAR_ALT?2:0;
            return field.text(get(field),reverse&&(sportLetters&bit)==0);
        }
        double resolvedGear(boolean reverse){
            if(conflict||!Double.isFinite(gear))return NA;
            if(gear==4&&reverse&&sportLetters==0)return 1;
            return gear;
        }
        String displayGear(boolean reverse){
            return GEAR.text(resolvedGear(reverse),false);
        }
        // A display preference can never relax the motion veto above.
        double displaySpeed(int choice,long now){
            if(!fresh(now)||now-time>5000)return NA;
            switch(choice){
                case 1:return get(SPEED);
                case 2:return get(V_SPEED);
                default:return first(get(SPEED),get(V_SPEED));
            }
        }
        double get(Signal field){return samples[field.ordinal()];}
        boolean has(Signal field){return Double.isFinite(get(field));}
        int count(){return count(0,samples.length);}
        int count(int start,int end){int n=0;for(int i=start;i<end;i++)if(Double.isFinite(samples[i]))n++;return n;}
        boolean hasLevel(){return Double.isFinite(soc)||Double.isFinite(tank);}
        boolean moving(){return speed>0||conflict||(Double.isFinite(gear)&&gear!=3);}
        boolean parked(long now){return !pluginPending&&fresh(now)&&now-time<=PARK_TTL&&speed==0&&gear==3&&!conflict;}
        boolean fresh(long now){return time>=0&&now>=time&&now-time<=TTL;}
        double batteryPower(){
            double kw=get(HV)*get(AMPS)/1000;
            return get(HV)>60&&valid(kw,-500,500)?kw:NA;
        }
        boolean powerIsMotor(int selection){
            return selection==2||selection!=1&&!Double.isFinite(batteryPower())&&has(POWER);
        }
        double gaugePower(int selection){
            return powerIsMotor(selection)?get(POWER):batteryPower();
        }
        double chargePower(){
            return plugged()&&get(AMPS)>=.2?batteryPower():NA;
        }
        double remainingMinutes(){
            double distance=first(get(ORIG_ALL),first(get(PHEV_ALL),get(ORIG_E)));
            double mins=distance*60/speed;
            return speed>=5&&mins>0&&mins<2880?mins:NA;
        }
        boolean plugged(){return get(PLUG)==1||get(FAST)==1||get(CHARGE)==1;}
        boolean chargingLocked(long now){return parked(now)&&get(CHARGE)==1&&get(LOCK)==1&&Double.isFinite(soc);}
    }

    /** Latch a known drive across signal loss until a fresh, consistent stop. */
    static final class DriveLock {
        private boolean locked;
        void observe(Frame f,long now){
            if(f==null||!f.fresh(now))return;
            if(f.moving())locked=true;
            else if(f.parked(now))locked=false;
        }
        boolean locked(){return locked;}
    }
    static final class Params {
        double capacity=27.54,cutoff=12,liters=55,userE=0,userG=0;
        // Optional known (gauge %, remaining litres) point. Both zero disables it.
        double markPct,markLiters;
        boolean calibrated(){return markPct>0&&markPct<100&&markLiters>0&&markLiters<liters;}
        boolean legal(){
            return valid(capacity,5,150)&&valid(cutoff,0,60)&&valid(liters,10,120)
                &&(userE==0||valid(userE,5,80))&&(userG==0||valid(userG,2,35))
                &&((markPct==0&&markLiters==0)||calibrated());
        }
        String fuelDistance(double pct,double perHundred){
            if(!calibrated()){
                String exact=fixedKm(pct,0,liters,perHundred);if(exact!=null)return exact;
            }
            BigDecimal volume=decimal(liters),level=decimal(pct),use=decimal(perHundred);
            if(!calibrated())return kilometers(level.multiply(volume),use);
            BigDecimal point=decimal(markPct),known=decimal(markLiters);
            // Retain the rational value through both calibration branches. Never round litres first.
            if(pct<=markPct)return kilometers(level.multiply(known).movePointRight(2),point.multiply(use));
            BigDecimal span=decimal(100).subtract(point);
            BigDecimal numerator=known.multiply(span).add(level.subtract(point).multiply(volume.subtract(known)));
            return kilometers(numerator.movePointRight(2),span.multiply(use));
        }
        // Show a single decimal place. Round the calibrated volume only for
        // display, never before computing kilometres.
        String volumeText(double pct){
            if(!legal()||!valid(pct,0,100))return "";
            if(!calibrated()){
                long a=milli(pct),b=milli(liters);
                if(a>=0&&b>=0){
                    long tenths=(a*b+5000000)/10000000;
                    return tenths/10+"."+tenths%10+" L";
                }
            }
            BigDecimal level=decimal(pct),total=decimal(liters),n,d;
            if(!calibrated()){n=level.multiply(total);d=decimal(100);}
            else{
                BigDecimal point=decimal(markPct),known=decimal(markLiters);
                if(pct<=markPct){n=level.multiply(known);d=point;}
                else{
                    d=decimal(100).subtract(point);
                    n=known.multiply(d).add(level.subtract(point).multiply(total.subtract(known)));
                }
            }
            return n.divide(d,1,RoundingMode.HALF_UP).toPlainString()+" L";
        }
        double remaining(double pct){
            if(!valid(pct,0,100)||!legal())return NA;
            if(!calibrated())return pct*liters/100;
            if(pct<=markPct)return pct*markLiters/markPct;
            return markLiters+(pct-markPct)*(liters-markLiters)/(100-markPct);
        }
    }
    static final class Pair {
        final String e,g,liters;
        Pair(String a,String b){this(a,b,"");}
        private final String[] extra;
        final int levels;
        private Pair(Pair p,int packed){e=p.e;g=p.g;liters=p.liters;extra=p.extra;levels=packed;}
        private static int tenths(double pct){return valid(pct,0,100)?1+(int)Math.round(pct*10):0;}
        Pair withLevels(double electric,double fuel){
            int packed=tenths(electric)|(tenths(fuel)<<10);
            return levels==packed?this:new Pair(this,packed);
        }
        int level(int slot){return slot>=3?-1:((levels>>(slot==0?0:10))&1023)-1;}
        Pair(String a,String b,String l){this(a,b,l,null);}
        Pair(String a,String b,String l,String[] drive){e=a;g=b;liters=l;extra=drive;levels=0;}
        String value(int slot){
            if(slot<3)return slot==0?e:slot==1?g:liters;
            return extra!=null&&slot-3<extra.length&&extra[slot-3]!=null?extra[slot-3]:"";
        }
        boolean empty(){return e.isEmpty()&&g.isEmpty();}
        boolean available(boolean showLiters){return !empty()||showLiters&&!liters.isEmpty();}
        boolean same(Pair other){return this==other||other!=null&&levels==other.levels&&e.equals(other.e)&&g.equals(other.g)&&liters.equals(other.liters)&&java.util.Arrays.equals(extra,other.extra);}
    }
    static final Pair NONE=new Pair("","");
    static final Pair PREVIEW=new Pair("84","388","33.0 L");
    static final Frame NO_SAMPLE=new Frame(null,-1);
    private Pair previousResult;
    private double previousSoc,previousTank,previousE,previousG,previousCut,previousCapacity,previousLiters,previousPoint,previousVolume;
    private boolean previousOff;
    private static boolean sameValue(double a,double b){return Double.compare(a,b)==0;}
    double lastE=NA,lastG=NA;
    String learning="等待低电量混动行程";
    final Learning learner=new Learning(this);
    final BatteryHealth health=new BatteryHealth();
    final RoadGrade grade=new RoadGrade();
    final ElectricReserve reserve=new ElectricReserve();
    void observe(Frame f,Params p,long now,long wall){
        boolean protectedBefore=grade.protectedInterval();
        grade.accept(f,p,now,wall,baseE(p),baseG(p));
        reserve.accept(f,now,grade.protectedInterval());
        if(grade.protectedInterval()){
            if(!protectedBefore){
                learner.gradePause(wall);
                if(health.enabled)health.pause("长坡能量变化单独记录，等待平路");
            }
            return;
        }
        learner.accept(f,p,now,wall);health.accept(f,p,now,wall);
    }
    double capacity(Params p,Frame f){return health.effective(p,f);}
    void resetWindow(){resetWindow("等待低电量混动行程");}
    void resetWindow(String why){learner.reset(why,System.currentTimeMillis());}
    double learnedKm(){return learner.distance();}
    void accept(Frame f,Params p){observe(f,p,f==null?0:f.time,System.currentTimeMillis());}
    double cutoff(Params p,Frame f){return reserve.cutoff(p,f);}
    double baseE(Params p){return p.userE>0?p.userE:lastE;}
    double baseG(Params p){return p.userG>0?p.userG:lastG;}
    double rateE(Params p){return grade.effective(baseE(p),true);}
    double rateG(Params p){return grade.effective(baseG(p),false);}
    Pair calc(Frame f,Params p,long now){
        if(f==null||!f.fresh(now)||p==null||!p.legal())return NONE;
        double er=rateE(p),gr=rateG(p),usableCapacity=capacity(p,f),floor=cutoff(p,f);
        // Check current freshness above, even when none of the numeric inputs changed.
        boolean keepE=previousResult!=null&&f.highOff==previousOff&&sameValue(f.soc,previousSoc)&&
            sameValue(er,previousE)&&usableCapacity==previousCapacity&&floor==previousCut;
        boolean keepVolume=previousResult!=null&&sameValue(f.tank,previousTank)&&
            p.liters==previousLiters&&p.markPct==previousPoint&&p.markLiters==previousVolume;
        boolean keepG=keepVolume&&sameValue(gr,previousG);
        if(keepE&&keepG)return previousResult;
        String volume=keepVolume?previousResult.liters:p.volumeText(f.tank);
        String e=keepE?previousResult.e:"",g=keepG?previousResult.g:"";
        if(!keepE&&Double.isFinite(f.soc)&&!f.highOff){
            if(f.soc<=floor)e="0";
            else if(valid(er,5,80)){
                e=fixedKm(f.soc,floor,usableCapacity,er);
                if(e==null){
                    BigDecimal usable=decimal(f.soc).subtract(decimal(floor)).multiply(decimal(usableCapacity));
                    e=kilometers(usable,decimal(er));
                }
            }
        }
        if(!keepG){
            if(f.tank==0)g="0";
            else if(Double.isFinite(f.tank)&&valid(gr,2,35))g=p.fuelDistance(f.tank,gr);
        }
        previousSoc=f.soc;previousTank=f.tank;previousOff=f.highOff;previousE=er;previousG=gr;
        previousCut=floor;previousCapacity=usableCapacity;previousLiters=p.liters;
        previousPoint=p.markPct;previousVolume=p.markLiters;
        if(previousResult!=null&&previousResult.e.equals(e)&&previousResult.g.equals(g)&&previousResult.liters.equals(volume))return previousResult;
        previousResult=e.isEmpty()&&g.isEmpty()&&volume.isEmpty()?NONE:new Pair(e,g,volume);
        return previousResult;
    }
}
