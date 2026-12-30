package local.menglong.duorange;

/** Standalone tests with simulated vehicle signals. No Android runtime required. */
public final class EngineTest {
    private static int checks;
    private static final long START = 10_000L;

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }

    private static void pair(Engine.Pair actual, String e, String g, String description) {
        check(e.equals(actual.e) && g.equals(actual.g),
                description + " expected [" + e + ", " + g + "] but got ["
                        + actual.e + ", " + actual.g + "]");
    }

    private static String[] parked() {
        return new String[]{"88", null, "60", "24.8", "0.0", "99043",
                "0", "0", "0", "3", "0", "3"};
    }

    private static void screenshotAndOverrides() {
        Engine engine = new Engine();
        Engine.Params params = new Engine.Params();
        Engine.Frame frame = new Engine.Frame(parked(), START);
        check(params.legal(), "default parameters");
        check(frame.hasLevel() && !frame.moving(), "parked screenshot");
        engine.accept(frame, params);
        pair(engine.calc(frame, params, START), "84", "", "screenshot without a fuel rate");
        check(engine.lastE == 24.8 && Double.isNaN(engine.lastG), "pure EV sample");
        params.userG = 8.5;
        pair(engine.calc(frame, params, START), "84", "388", "manual fuel rate");
        params.userE = 20;
        pair(engine.calc(frame, params, START), "105", "388", "manual EV rate");
        params.userE = 0;
        params.userG = 0;
        engine.lastG = 7.5;
        String[] raw = parked();
        raw[3] = "10";
        raw[4] = "4.1";
        Engine.Frame mixed = new Engine.Frame(raw, START + 1000);
        engine.accept(mixed, params);
        pair(engine.calc(mixed, params, mixed.time), "84", "440", "mixed sample keeps history");
        engine.accept(new Engine.Frame(parked(), START + 2000), params);
        check(engine.lastG == 7.5, "pure EV never overwrites learned fuel rate with zero");
    }

    private static void missingAndInvalid() {
        Engine engine = new Engine();
        Engine.Params params = new Engine.Params();
        params.userE = 24.8;
        params.userG = 8.5;
        check(engine.calc(null, params, START).empty(), "null frame");
        for (String[] raw : new String[][]{null, new String[0], new String[]{"88"},
                new String[Engine.IDS.length]}) {
            Engine.Frame frame = new Engine.Frame(raw, START);
            check(!frame.hasLevel() && engine.calc(frame, params, START).empty(),
                    "incomplete packet");
        }
        String[] raw = parked();
        raw[0] = "1023";
        raw[1] = " 88.0 ";
        raw[2] = "n/a";
        pair(engine.calc(new Engine.Frame(raw, START), params, START), "84", "", "fallback SOC");
        raw[1] = "101";
        raw[2] = "60";
        pair(engine.calc(new Engine.Frame(raw, START), params, START), "", "388", "fuel only");
        for (String s : new String[]{"", "null", "--", "NaN", "Infinity", "-1", "-100",
                "-1001", "1023", "1e999", "24.8 kWh", "unavailable"}) {
            check(Double.isNaN(Engine.read(s, 0, 3_000_000)), "invalid raw sample " + s);
        }
        Engine.Frame frame = new Engine.Frame(parked(), START);
        check(frame.fresh(START + 8000), "last fresh millisecond");
        check(engine.calc(frame, params, START + 8001).empty(), "stale sample");
        check(engine.calc(frame, params, START - 1).empty(), "future sample");
        params.userG = Double.NaN;
        check(!params.legal() && engine.calc(frame, params, START).empty(), "invalid rate");
        params.userG = 0;
        params.capacity = 0;
        check(!params.legal(), "invalid battery capacity");
        params.capacity = 27.54;
        params.liters = 121;
        check(!params.legal(), "invalid tank capacity");
    }

    private static void motionAndCutoff() {
        Engine engine = new Engine();
        Engine.Params params = new Engine.Params();
        String[] raw = parked();
        raw[10] = "1";
        check(new Engine.Frame(raw, START).moving(), "speed overrides P");
        raw[10] = "0";
        for (String gear : new String[]{"1", "2", "4"}) {
            raw[11] = gear;
            check(new Engine.Frame(raw, START).moving(), "non-P gear " + gear);
        }
        raw[0] = "12";
        raw[2] = "0";
        pair(engine.calc(new Engine.Frame(raw, START), params, START), "0", "0", "empty at cutoff");
        raw[0] = "8";
        params.userE = 24.8;
        pair(engine.calc(new Engine.Frame(raw, START), params, START), "0", "0", "below cutoff");
        params.cutoff = 0;
        pair(engine.calc(new Engine.Frame(raw, START), params, START), "9", "0", "custom cutoff");
    }

    // 72 km/h, a fresh sample every 10 seconds, 505 intervals over 101 km.
    private static String[] hybrid(int step) {
        return new String[]{"16", null, "60", "0.2", "8.5",
                Double.toString(99043 + step / 5.0), "0", "off", "false", "5", "72", "2"};
    }

    private static void drive(Engine engine, Engine.Params params, int first, int last) {
        for (int i = first; i <= last; i++) {
            engine.accept(new Engine.Frame(hybrid(i), START + 10_000L * i), params);
        }
    }

    private static void fuelLearning() {
        Engine engine = new Engine();
        Engine.Params params = new Engine.Params();
        drive(engine, params, 0, 504);
        check(Double.isNaN(engine.lastG), "window not yet complete");
        drive(engine, params, 505, 505);
        check(engine.lastG == 8.5, "learn from a full stable low-SOC window");
        check(Double.isNaN(engine.lastE), "fuel segment cannot provide EV rate");
        for (String mode : new String[]{"0", "2", "5", "1", "3", "6", "unknown"}) {
            String[] raw = hybrid(0);
            raw[9] = mode;
            boolean allowed = mode.equals("0") || mode.equals("2") || mode.equals("5");
            check(new Engine.Frame(raw, START).canLearn == allowed, "mode " + mode);
        }
        // A single event halfway through the window must invalidate the entire sample.
        int[] positions = {6, 7, 8, 8, 9, 0, 5, 5, 4};
        String[] values = {"1", "on", "true", null, "3", "29", "98000", "99999", "--"};
        for (int i = 0; i < positions.length; i++) {
            Engine interrupted = new Engine();
            interrupted.lastG = 7.1;
            drive(interrupted, params, 0, 249);
            String[] raw = hybrid(250);
            raw[positions[i]] = values[i];
            interrupted.accept(new Engine.Frame(raw, START + 2_500_000L), params);
            drive(interrupted, params, 251, 505);
            check(interrupted.lastG == 7.1, "interrupted by " + Engine.IDS[positions[i]]);
        }
        Engine gap = new Engine();
        drive(gap, params, 0, 249);
        drive(gap, params, 251, 505);
        check(Double.isNaN(gap.lastG), "20 second gap resets the window");
        drive(gap, params, 506, 756);
        check(gap.lastG == 8.5, "learning resumes after a new complete window");
        Engine drift = new Engine();
        drive(drift, params, 0, 504);
        String[] end = hybrid(505);
        end[0] = "20";
        drift.accept(new Engine.Frame(end, START + 5_050_000L), params);
        check(Double.isNaN(drift.lastG), "reject SOC drift over three points");
    }


    private static void additionalReadings(){
        java.util.HashSet<String> names=new java.util.HashSet<>();
        check(Signal.ALL.length==99&&Signal.CORE==12&&Signal.PLUGIN==95,"wire boundaries");
        for(Signal f:Signal.ALL){
            check(f==Signal.byId(f.id)&&names.add(f.id),"unique signal "+f);
            check(f.id.startsWith("vehicle.")==(f.ordinal()>=Signal.PLUGIN),"service "+f);
            check(Double.isNaN(f.parse(null))&&Double.isNaN(f.parse("NaN")),"invalid raw "+f);
        }
        String[] main=parked(),extra=new String[Signal.EXTRA_IDS.length],plugin={"2.1","3",null,"1"};
        java.util.function.BiConsumer<Signal,String> set=(id,value)->extra[id.ordinal()-Signal.CORE]=value;
        set.accept(Signal.GEAR_ALT,"D");set.accept(Signal.HV,"370");set.accept(Signal.AMPS,"10");
        set.accept(Signal.EQUIV,"7.2");set.accept(Signal.ORIG_G,"445");
        set.accept(Signal.OUT,"-1");set.accept(Signal.TPMS,"[2.45,-1,250,25,113,28,1023,1023]");
        Engine.Frame f=new Engine.Frame(main,extra,plugin,START);
        check(f.speed==2.1&&f.moving()&&!f.parked(START)&&f.conflict,"plugin and gear veto");
        check(f.get(Signal.OUT)==-1&&f.tire(0)>244.99&&f.tire(1)==-1&&f.tire(2)==250&&
            Double.isNaN(f.tire(6))&&Double.isNaN(f.tire(7)),"per-tire units, below freezing, invalid pair");
        check(f.batteryPower()==3.7&&Double.isNaN(f.chargePower()),"battery and charging power distinct");
        check(f.count()==f.count(0,95)+f.count(95,99)&&f.count(95,99)==3,"per-source counts");
        Engine e=new Engine();Engine.Params p=new Engine.Params();
        e.accept(f,p);pair(e.calc(f,p,START),"","","gear conflict cannot teach a rate");
        set.accept(Signal.GEAR_ALT,"P");
        e.accept(new Engine.Frame(main,extra,plugin,START+5),p);
        check(Double.isNaN(e.lastE),"moving plugin cannot teach while both gears say P");
        plugin[0]="0";
        Engine.Frame consistent=new Engine.Frame(main,extra,plugin,START+10);
        e.accept(consistent,p);pair(e.calc(consistent,p,START+10),"84","","never substitute PHEV rate or stock mileage");
        set.accept(Signal.GEAR_ALT,"P");set.accept(Signal.LOCK,"1");
        main[6]="充电中";main[7]="已连接";main[11]="p";plugin[0]="0";
        f=new Engine.Frame(main,extra,plugin,START);
        check(f.parked(START+3000)&&!f.parked(START+3001),"park ttl");
        check(f.chargingLocked(START)&&!f.canLearn&&f.chargePower()==3.7,"lock + charge gating");
        set.accept(Signal.LOCK,"0");
        check(!new Engine.Frame(main,extra,plugin,START).chargingLocked(START),"no charging panel when unlocked");
        Engine.DriveLock lock=new Engine.DriveLock();
        String[] fast=new String[Signal.FAST_FIELDS.length];fast[0]="34.6";fast[1]="D";fast[3]="3100";
        Engine.Frame updated=f.motion(fast,null);lock.observe(updated,START+620);
        check(updated.moving()&&updated.time==START&&updated.speed==34.6&&updated.soc==88,"fast update");
        check(!updated.fresh(START+8001)&&updated.get(Signal.RPM)==3100,"motion cannot refresh fuel age");
        check(f.speed==0&&!f.has(Signal.RPM),"immutable old frame");
        lock.observe(null,START+700);lock.observe(f,START+8300);check(lock.locked(),"missing or stale park cannot unlock");
        lock.observe(f,START+800);check(!lock.locked(),"fresh park");
        check(f.motion(new String[]{"99"},new String[]{"7"}).speed==7,"short fast frame ignored");
        check(Double.isNaN(Signal.GEAR.parse("3.4"))&&Double.isNaN(Signal.SPEED.parse("12 km/h")),"strict units and gear");
        check(Signal.DOORS.parse("[1,0,0,1,0,0]")==9&&Signal.WINDOWS.parse("[1,0,1,1]")==2,"door and window vectors");
        check(Double.isNaN(Signal.DOORS.parse("[1,0,0]"))&&Double.isNaN(Signal.DOORS.parse("[2,0,0,1,1023,1]")),"no guessed door state");
        check(Signal.CONSUME.parse("[12, 0, 7.2, 1023, -1]")==3,"unverified energy vectors count only");
        check(Signal.GEAR.text(4,true).equals("R")&&Signal.GEAR.text(4,false).equals("S"),"reverse mapping");
        check(Engine.parseInput("1023",1,3840)==1023&&Double.isNaN(Engine.read("1023",0,3840)),"UI is independent of sentinels");
        check(Double.isNaN(Engine.parseInput("NaN",0,100))&&Double.isNaN(Engine.parseInput("1e5",0,100)),"finite inputs");
        main=parked();set.accept(Signal.DOWN,"1");p.userG=8.5;
        Engine.Frame off=new Engine.Frame(main,extra,null,START);
        pair(e.calc(off,p,START),"","388","high voltage off");
        check(!off.canLearn&&off.highOff,"no low voltage learning");
        check(Double.isNaN(new Engine.Frame(new String[13],extra,plugin,START).soc),"wrong core count");
        check(new Engine.Frame(main,new String[3],plugin,START).count(12,95)==0,"bad extras cannot shift data");
        check(new Engine.Frame(main,extra,new String[]{"3"},START).speed==0,"bad plugin cannot replace speed");
    }

    private static void efficiency(){
        Engine engine=new Engine();Engine.Params p=new Engine.Params();
        p.markPct=60;p.markLiters=30;p.userG=8.5;p.userE=24.8;
        check(p.legal()&&p.remaining(0)==0&&p.remaining(30)==15&&p.remaining(60)==30&&p.remaining(80)==42.5&&p.remaining(100)==55,"tank calibration anchors");
        double previous=-1;
        for(int i=0;i<=100;i++){
            double n=p.remaining(i);
            check(n>previous&&n<=55,"monotonic remaining "+i);previous=n;
        }
        pair(engine.calc(new Engine.Frame(parked(),START),p,START),"84","353","calibrated tank");
        p.markLiters=55;check(!p.legal(),"invalid calibration point");
        p.markLiters=0;check(!p.legal(),"one missing value");p.markPct=0;
        Engine.Frame last=null;
        for(int i=0;i<=110;i++){
            String[] values=hybrid(0);values[5]=""+(1000+i);
            last=new Engine.Frame(values,START+i*1000L);engine.accept(last,p);
        }
        check(Double.isNaN(engine.lastG)&&engine.learnedKm()<2,"odometer jumps each second do not fake distance");
        String[] h=hybrid(0),extra=new String[Signal.EXTRA_IDS.length];
        for(Signal sig:new Signal[]{Signal.V2L,Signal.PARK_CHARGE,Signal.DOWN}){
            java.util.Arrays.fill(extra,null);extra[sig.ordinal()-Signal.CORE]="1";
            check(!new Engine.Frame(h,extra,null,START).canLearn,"veto "+sig);
        }
        check(!new Engine.Frame(h,null,new String[]{null,"3",null,null},START).canLearn,"plugin EV veto");
        java.util.Arrays.fill(extra,null);extra[Signal.HV.ordinal()-Signal.CORE]="42";
        check(!new Engine.Frame(h,extra,null,START).canLearn,"no high voltage");
    }

    private static Engine.Frame rateFrame(String level,long time){
        String[] data=parked();data[0]=level;
        return new Engine.Frame(data,time);
    }
    private static void stationaryCheck(){
        Engine e=new Engine();Engine.Params p=new Engine.Params();
        Engine.Frame f=new Engine.Frame(parked(),START);e.accept(f,p);
        check(RangeInsight.why(e,p,f,START,0).contains("84 km"),"EV formula evidence");
        check(RangeInsight.why(e,p,f,START,1).contains("缺少亏电油耗"),"no fuel estimate explained");
        p.userG=8.5;check(RangeInsight.why(e,p,f,START,1).contains("388 km"),"manual fuel formula");
        p.markPct=60;p.markLiters=30;
        check(RangeInsight.why(e,p,f,START,1).contains("353 km"),"calibrated explanation");
        check(RangeInsight.why(e,p,null,START,0).contains("新鲜"),"missing");
        check(RangeInsight.why(e,p,f,START+8001,1).contains("新鲜"),"expired");
        check(RangeInsight.parked(f,START,false).contains("已确认"),"parked explanation");
        for(int i=0;i<3;i++){
            String[] raw=parked();raw[10]=i==0?null:i==1?"31":"0";raw[11]=i==2?null:"P";
            check(!RangeInsight.parked(new Engine.Frame(raw,START),START,false).contains("已确认"),"invalid parked evidence");
        }
        ReadCheck run=new ReadCheck();
        check(!run.ready()&&!run.running()&&run.report().isEmpty(),"not started");
        run.begin(START);
        for(int i=0;i<=30;i++){
            long now=START+i*1000L;
            String[] raw=parked();
            if(i>10&&i<15)raw[2]=null;
            if(i>17)raw[1]="84";
            f=new Engine.Frame(raw,now);
            Engine.Pair values=e.calc(f,p,now);
            run.step(now,f,values,false,true);
            run.step(now+188,f.motion(null,new String[]{"0"}),values,false,true);
        }
        String report=run.report();
        check(run.ready()&&run.count()==30&&report.contains("检查完成"),"timed completion and fast sample deduplication");
        check(report.contains("燃油有估算 26 帧")&&report.contains("电量差超过 1 个百分点 12 帧"),"aggregate coverage");
        check(!report.contains("99043")&&!report.contains("ODO")&&!report.contains("VIN")&&!report.contains("总里程"),"privacy exclusions");
        check(report.contains("可估算剩余升数 26 帧")&&report.contains("转速同时可读 0/30 帧"),"volume and missing capacity inputs");
        check(report.contains("最长采样空档 1000 ms"),"sampling gap");
        run.clear();check(!run.ready()&&run.report().isEmpty(),"manual clear");
        run.begin(START);run.step(START+30000,null,Engine.NONE,false,false);
        check(run.ready()&&run.count()==0&&run.report().contains("没有收到完整样本"),"no service result");
        run.begin(START);run.step(START,f,Engine.NONE,true,false);
        check(run.ready()&&run.count()==0&&run.report().contains("已停止"),"driving interrupts capture");
        run.begin(START);run.step(START-1,f,Engine.NONE,false,false);
        check(run.report().contains("时钟变化"),"clock before baseline");
        run.begin(START);run.step(START+8500,new Engine.Frame(parked(),START),Engine.NONE,false,false);
        run.step(START+9600,new Engine.Frame(parked(),START+9300),Engine.NONE,false,true);
        run.step(START+9700,new Engine.Frame(parked(),START+9000),Engine.NONE,false,true);
        run.stop(START+11000,"终止");
        check(run.count()==1&&run.report().contains("长时间数据空档"),"stale and out-of-order frames");
    }
    private static void gearAndAuthority(){
        String[] source=parked(),other=new String[Signal.EXTRA_IDS.length];
        source[11]=" S ";
        Engine.Frame f=new Engine.Frame(source,other,null,START);
        check(f.gear==4&&f.displayGear(true).equals("S")&&f.resolvedGear(true)!=1,"keep explicit sport marker");
        check(f.describe(Signal.GEAR,true).equals("S")&&f.moving(),"raw status text");
        String[] fast=new String[Signal.FAST_FIELDS.length];fast[1]="4.0";
        f=f.motion(fast,null);
        check(f.displayGear(true).equals("R")&&f.displayGear(false).equals("S"),"numeric code and correction");
        check(f.gear==4&&f.moving()&&!f.parked(START),"correction never affects parking evidence");
        fast[1]="s";f=f.motion(fast,null);check(f.displayGear(true).equals("S"),"fast sport");
        fast[1]=null;f=f.motion(fast,null);check(f.displayGear(true).equals("S"),"no loss of raw marker");
        source[11]=null;other[Signal.GEAR_ALT.ordinal()-Signal.CORE]="S";
        f=new Engine.Frame(source,other,null,START);check(f.displayGear(true).equals("S"),"alternate sport");
        other[Signal.GEAR_ALT.ordinal()-Signal.CORE]="4";
        f=new Engine.Frame(source,other,null,START);check(f.displayGear(true).equals("R"),"alternate numeric 4");
        source[11]="P";f=new Engine.Frame(source,other,null,START);
        check(f.conflict&&f.moving()&&f.displayGear(true).equals("—")&&Double.isNaN(f.resolvedGear(true)),"conflicting states no gear cues");
        source=hybrid(0);source[9]=null;
        f=new Engine.Frame(source,null,new String[]{null,"0",null,null},START);
        check(!f.canLearn&&Double.isNaN(f.mode)&&f.has(Signal.V_MODE),"plugin cannot authorize learning alone");
        check(Signal.MODE.text(5,false).equals("智能混动")&&Signal.MODE.text(6,false).equals("纯电优先"),"verified primary extended codes");
        check(Signal.V_MODE.text(5,false).equals("原始码 5"),"plugin retained without mode inference");
        check(Signal.DRIVE.text(0,false).equals("标准")&&Signal.V_DRIVE.text(1,false).equals("运动"),"drive labels");
        check(Signal.driving(31).equals("低速涉水")&&Signal.driving(17).equals("模式码 17"),"sparse drive code mapping");
    }
    private static void speedAndFuel(){
        String[] data=parked(),plugin={"29.5",null,null,null};
        data[10]="18";
        Engine.Frame t=new Engine.Frame(data,null,plugin,START);
        check(t.speed==29.5&&t.moving(),"driving veto always uses both sources");
        check(t.displaySpeed(0,START)==18&&t.displaySpeed(1,START)==18,"automatic and primary");
        check(t.displaySpeed(2,START)==29.5&&t.displaySpeed(2,START+5000)==29.5,"plugin through final fresh sample");
        check(Double.isNaN(t.displaySpeed(2,START+5001))&&Double.isNaN(t.displaySpeed(0,START-1)),"stale speed blank");
        data[10]=null;t=new Engine.Frame(data,null,plugin,START);
        check(t.displaySpeed(0,START)==29.5&&Double.isNaN(t.displaySpeed(1,START)),"auto fallback without changing manual mode");
        check(Double.isNaN(new Engine.Frame(parked(),START).displaySpeed(2,START)),"missing selected source remains empty");
        check(Engine.refillRate(400,34)==8.5&&Engine.refillRate(300,20)==6.67,"refill rate and rounding");
        check(Engine.refillRate(500,10)==2&&Engine.refillRate(100,35)==35,"refill limits");
        for(double km:new double[]{-1,0,Double.NaN,Double.POSITIVE_INFINITY,1,5000,9000})
            check(Double.isNaN(Engine.refillRate(km,26)),"invalid refill distance "+km);
        for(double litres:new double[]{0,Double.NaN,-1,Double.POSITIVE_INFINITY,2,119,121})
            check(Double.isNaN(Engine.refillRate(300,litres)),"invalid refill volume "+litres);
    }
    private static void outside(){
        String[] main=parked(),extras=new String[Signal.EXTRA_IDS.length];
        extras[Signal.LOCK.ordinal()-Signal.CORE]="1";
        Engine.Frame f=new Engine.Frame(main,extras,null,START);
        check(AudioGate.allowed("lock",f,START,true,true),"parked and locked");
        check(!AudioGate.allowed("lock",f,START,true,false),"locked but park unverified");
        check(!AudioGate.allowed("lock",f,START+2001,true,true),"stale queued lock");
        check(!AudioGate.allowed("plug",f,START,true,true),"no gun");
        main[8]="1";f=new Engine.Frame(main,extras,null,START);
        check(AudioGate.allowed("plug",f,START,true,true),"fast charging gun connected");
        main[11]="4";main[10]="5";f=new Engine.Frame(main,extras,null,START);
        check(AudioGate.allowed("back",f,START,true,false),"slow corrected reverse");
        check(!AudioGate.allowed("back",f,START,false,false),"reverse setting disabled");
        main[11]="S";f=new Engine.Frame(main,extras,null,START);
        check(!AudioGate.allowed("back",f,START,true,false),"real sport is never reverse");
        main[11]="R";main[10]="15";extras[Signal.LEFT.ordinal()-Signal.CORE]="1";
        f=new Engine.Frame(main,extras,null,START);
        check(AudioGate.allowed("back",f,START,true,false)&&AudioGate.allowed("turn",f,START,true,false),"slow reverse and turn");
        main[10]="30";f=new Engine.Frame(main,extras,null,START);
        check(!AudioGate.allowed("back",f,START,true,false)&&AudioGate.allowed("turn",f,START,true,false),"turn only");
        f=new Engine.Frame(main,extras,new String[]{"31",null,null,null},START);
        check(!AudioGate.allowed("turn",f,START,true,false),"plugin speed over threshold");
        extras[Signal.GEAR_ALT.ordinal()-Signal.CORE]="P";f=new Engine.Frame(main,extras,null,START);
        check(!AudioGate.allowed("turn",f,START,true,false),"conflicting gear");
        check(!AudioGate.allowed("turn",null,START,true,false),"lost signal");
        check(AudioGate.voiceAllowed(true,START,START),"manual voice independent of vehicle samples");
        check(!AudioGate.voiceAllowed(false,START,START),"release");
        check(AudioGate.voiceAllowed(true,START,START+29999),"no parking sample required");
        check(!AudioGate.voiceAllowed(true,START,START+30000),"speech limit");
        check(!AudioGate.voiceAllowed(true,START,START-1),"timestamp reversal");
    }
    private static void powerSource(){
        String[] extra=new String[Signal.EXTRA_IDS.length];
        extra[Signal.POWER.ordinal()-Signal.CORE]="19.5";
        Engine.Frame f=new Engine.Frame(parked(),extra,null,START);
        check(f.powerIsMotor(0)&&f.gaugePower(0)==19.5,"explicit motor fallback");
        check(Double.isNaN(f.gaugePower(1))&&!f.powerIsMotor(1),"manual battery source never substitutes");
        extra[Signal.HV.ordinal()-Signal.CORE]="400";extra[Signal.AMPS.ordinal()-Signal.CORE]="60";
        f=new Engine.Frame(parked(),extra,null,START);
        check(!f.powerIsMotor(0)&&f.gaugePower(0)==24&&f.gaugePower(1)==24,"battery first with both sources");
        check(f.powerIsMotor(2)&&f.gaugePower(2)==19.5,"manual motor");
        extra[Signal.AMPS.ordinal()-Signal.CORE]="-20";extra[Signal.POWER.ordinal()-Signal.CORE]=null;
        f=new Engine.Frame(parked(),extra,null,START);
        check(f.gaugePower(0)==-8&&Double.isNaN(f.gaugePower(2)),"signed power");
    }
    private static void guide(){
        PhotoQuad photo=new PhotoQuad();
        check(photo.valid()&&photo.x(0)==0&&photo.y(2)==1,"default corners");
        float[] points=new float[8];photo.source(1600,600,points);
        check(points[0]==0&&points[2]==1600&&points[5]==600,"physical source points");
        check(photo.move(0,.15f,.25f)&&photo.move(1,.9f,.1f)&&photo.move(2,.85f,.95f)&&photo.move(3,.18f,.85f),"non-square crop");
        PhotoQuad copy=new PhotoQuad(photo);
        check(!photo.move(0,.91f,.94f)&&photo.x(0)==copy.x(0)&&photo.y(0)==copy.y(0),"reject crossed edges atomically");
        check(!photo.move(1,photo.x(0),photo.y(0))&&!photo.move(-1,0,0)&&!photo.move(0,Float.NaN,.4f),"reject degenerate points");
        photo.rotate();check(photo.x(0)==copy.x(3)&&photo.valid(),"rotation order");
        for(int i=0;i<3;i++)photo.rotate();
        check(photo.x(0)==copy.x(0)&&photo.start==0,"four turns");
        java.util.Random random=new java.util.Random(20231203L);
        int good=0,rejected=0;
        for(int i=0;i<10000;i++){
            if(i%57==0)photo.rotate();
            if(i%71==0)photo.reset();
            if(photo.move(i%4,random.nextFloat()*1.4f-.2f,random.nextFloat()*1.4f-.2f))good++;else rejected++;
            if(!photo.valid())throw new AssertionError("bad guide "+i);
        }
        check(good>100&&rejected>100,"random corner order stability");
    }
    private static void cues(){
        for(int op=0;op<4;op++){
            Rule rule=new Rule(Signal.SOC,op,50,3);
            String low=op==Rule.DOWN?"51":"49";
            check(!rule.observe(rateFrame(low,START),START),"baseline");
            check(rule.observe(rateFrame("50",START+100),START+100),"threshold "+op);
            check(!rule.observe(rateFrame("50",START+100),START+120),"duplicate");
            rule.observe(rateFrame(low,START+500),START+500);
            check(!rule.observe(rateFrame("50",START+600),START+600),"rate limit "+op);
            check(!rule.observe(null,START+1000),"disconnect");
            check(!rule.observe(rateFrame(low,START+3900),START+3900),"fresh baseline");
            check(rule.observe(rateFrame("50",START+4000),START+4000),"rate expires "+op);
            check(!rule.observe(rateFrame(low,START+11000),START+11000),"gap");
            check(!rule.observe(rateFrame("50",START+10900),START+11000),"old frame");
            check(!rule.observe(rateFrame(low,START+12000),START+30000),"stale samples");
        }
        try{new Rule(Signal.GEAR,Rule.EQUAL,2.3,3);throw new AssertionError("gear enum");}
        catch(IllegalArgumentException ok){checks++;}
    }

    private static void sourceSelection() {
        Engine engine=new Engine(); Engine.Params p=new Engine.Params();
        p.userE=24.8;p.userG=8.5;
        String[] raw=parked();raw[1]="77";
        Engine.Frame automatic=new Engine.Frame(raw,START),backup=automatic.selectSoc(2);
        pair(engine.calc(automatic,p,START),"84","388","main preferred");
        pair(engine.calc(backup,p,START),"72","388","strict backup");
        check(backup.socField==Signal.SOC_ALT&&backup.get(Signal.SOC)==88&&backup.soc==77&&
              backup.time==automatic.time&&backup.parked(START),"metadata and park isolation");
        check(RangeInsight.why(engine,p,backup,START,0).contains("备用电量"),"source accurately named");
        check(backup.selectSoc(17).soc==88&&backup.selectSoc(-1).socInput==0,"bad input defaults to auto");
        Engine.Frame quick=backup.motion(null,new String[]{"13"});
        check(quick.socInput==2&&quick.soc==77&&quick.moving()&&quick.time==START,"motion preserves channel choice");
        raw[0]=null;
        Engine.Frame alt=new Engine.Frame(raw,START);
        pair(engine.calc(alt,p,START),"72","388","automatic backup when primary absent");
        pair(engine.calc(alt.selectSoc(1),p,START),"","388","never substitute omitted main");
        check(RangeInsight.why(engine,p,alt.selectSoc(1),START,0).contains("仅主电量"),"specific missing cause");
        pair(engine.calc(new Engine.Frame(parked(),START).selectSoc(2),p,START),"","388","never guess missing alternate");
        pair(engine.calc(backup,p,START+Engine.TTL+1),"","","no timestamp gain from choosing");
        engine=new Engine();p=new Engine.Params();drive(engine,p,0,504);
        String[] low=hybrid(505);
        low[1]=low[0];low[0]=null;
        engine.accept(new Engine.Frame(low,START+5050000),p);
        check(Double.isNaN(engine.lastG)&&engine.learnedKm()==0,"source switch restarts window");
        for(int i=506;i<=1010;i++){
            low=hybrid(i);low[1]=low[0];low[0]=null;
            engine.accept(new Engine.Frame(low,START+10000L*i),p);
        }
        check(engine.lastG==8.5,"stable alternate can complete a new window");
        ReadCheck report=new ReadCheck();report.begin(START);
        report.step(START,automatic,Engine.NONE,false,true);
        report.step(START+1000,new Engine.Frame(raw,START+1000),Engine.NONE,false,true);
        report.step(START+2000,new Engine.Frame(raw,START+2000).selectSoc(1),Engine.NONE,false,true);
        report.stop(START+2700,"手动结束");
        check(report.report().contains("主电量 1 帧，备用电量 1 帧，未采用 1 帧"),"source breakdown");
        check(report.report().contains("主备电量差超过 1 个百分点 1 帧"),"mismatch count");
    }
    private static void lowLoad(){
        Engine engine=new Engine();Engine.Params p=new Engine.Params();
        p.userE=24.8;p.userG=8.5;
        String[] a=parked();
        Engine.Frame f=new Engine.Frame(a,START),next=new Engine.Frame(a,START+8000);
        Engine.Pair one=engine.calc(f,p,START);
        check(one==engine.calc(next,p,next.time),"reuse unchanged estimates only");
        check(engine.calc(f,p,START+8001).empty(),"expiry takes precedence over cache");
        check(one==engine.calc(next,p,next.time+50),"new full frame remains valid");
        p.userG=10;pair(engine.calc(next,p,next.time),"84","330","changed gas rate");
        p.liters=60;pair(engine.calc(next,p,next.time),"84","360","capacity invalidates");
        p.markPct=60;p.markLiters=29;pair(engine.calc(next,p,next.time),"84","290","calibration invalidates");
        p.markLiters=26;pair(engine.calc(next,p,next.time),"84","260","marked volume invalidates");
        p.markPct=50;pair(engine.calc(next,p,next.time),"84","328","marked percentage invalidates");
        p.capacity=25;p.cutoff=13;p.userE=25;pair(engine.calc(next,p,next.time),"75","328","rate and cutoff");
        p.userG=0;engine.lastG=Double.NaN;pair(engine.calc(next,p,next.time),"75","","empty learned");
        String[] ex=new String[Signal.EXTRA_IDS.length];
        ex[Signal.HV.ordinal()-Signal.CORE]="35";
        Engine.Frame off=new Engine.Frame(a,ex,null,START);
        check(engine.calc(off,p,START).empty(),"HV invalidation");
        check(f.sameReadings(next)&&!f.sameReadings(off),"compare presentation independently of time");
        a[0]="79";check(!next.sameReadings(new Engine.Frame(a,START)),"new data invalidates");
        String[] quick=new String[Signal.FAST_FIELDS.length];quick[0]="0";quick[1]="P";
        Engine.Frame observed=f.motion(quick,null);
        check(observed.sameReadings(f)&&observed.origin(Signal.SPEED)==Engine.Path.QUICK,"provenance kept without extra rendering");
        check(observed.motion(quick,null)==observed,"unchanged motion avoids copies");
        quick[0]="14";Engine.Frame drive=observed.motion(quick,null);
        check(drive.moving()&&!observed.moving()&&drive.time==f.time&&!drive.sameReadings(observed),"changed quick is independent");
        quick[1]="S";Engine.Frame sport=drive.motion(quick,null);
        quick[1]="4";Engine.Frame rev=sport.motion(quick,null);
        check(!sport.sameReadings(rev)&&sport.displayGear(true).equals("S")&&rev.displayGear(true).equals("R"),"same numeric code preserves textual semantics");
        for(String value:new String[]{"+","-","", "01","-0","+99999999","000123456","-99999999","  +12345  ","0.02","17e+2","1E-2","NaN","1.0f","0x12","9999999999"}){
            boolean legal=value.trim().matches("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][-+]?[0-9]{1,2})?");
            double expected=legal?Double.parseDouble(value.trim()):Double.NaN;
            check(Double.compare(expected,Engine.parseInput(value,-1e10,1e10))==0,"fast decimal path "+value);
        }
    }
    private static void decimalAndDigitIsolation(){
        java.util.Random rnd=new java.util.Random(20231206L);
        java.util.regex.Pattern grammar=java.util.regex.Pattern.compile("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)(?:[eE][+-]?[0-9]{1,2})?");
        String[] special={".","-.","-0.","+.0",".1","1..1","1.2e0","0x1p0","NaN","1d","1f","１.２","1.0\n","  -0.0  ","-1001.0","1023.0"};
        for(int i=0;i<30000;i++){
            String raw=Integer.toString(rnd.nextInt(100000000));
            int at=rnd.nextInt(raw.length()+1);
            String input=(i%3==0?"-":i%3==1?"+":"")+raw.substring(0,at)+"."+raw.substring(at);
            if(i<special.length)input=special[i];
            if(i%17==0)input+="e-2";
            String trimmed=input.trim();
            double expected=grammar.matcher(trimmed).matches()?Double.parseDouble(trimmed):Double.NaN;
            double actual=Engine.parseInput(input,-1e12,1e12);
            check(Double.doubleToLongBits(expected)==Double.doubleToLongBits(actual),"decimal parity "+input);
        }
        check(Double.isNaN(Engine.read("1023.0",0,5000))&&Double.isNaN(Engine.read("-100.00",-200,200)),"decimal sentinels");
        Engine cache=new Engine();Engine.Params p=new Engine.Params();
        p.userE=24.8;p.userG=8.5;
        String[] data=parked();
        Engine.Pair last=cache.calc(new Engine.Frame(data,START),p,START);
        data[0]="75";
        Engine.Pair ev=cache.calc(new Engine.Frame(data,START+1),p,START+1);
        check(ev.g==last.g&&ev.e.equals("70"),"EV change preserves fuel");
        data[2]="52";
        Engine.Pair tank=cache.calc(new Engine.Frame(data,START+2),p,START+2);
        check(tank.e==ev.e&&tank.g.equals("336"),"fuel change preserves EV");
        for(int i=0;i<5000;i++){
            int n=i%2==0?0:2;
            data[n]=i%29==0?null:Double.toString(rnd.nextInt(10001)/100.0);
            if(i%7==0)p.userG=i%14==0?0:8.2;
            if(i%11==0)p.cutoff=rnd.nextInt(20);
            if(i%31==0)p.capacity=15+rnd.nextInt(40);
            if(i%43==0){p.markPct=(i%86==0?0:58);p.markLiters=p.markPct==0?0:25;}
            long t=START+i*940L;
            String[] auxiliary=new String[Signal.EXTRA_IDS.length];
            auxiliary[Signal.HV.ordinal()-Signal.CORE]=i%9==0?"33":"378";
            Engine.Frame f=new Engine.Frame(data,auxiliary,null,t);
            Engine direct=new Engine();
            direct.lastG=cache.lastG=i%13==0?8.8:Engine.NA;
            check(cache.calc(f,p,t).same(direct.calc(f,p,t)),"single channel against uncached "+i);
            check(cache.calc(f,p,t+Engine.TTL+1).empty(),"no stale cached channel "+i);
        }
    }
    public static void main(String[] args) {
        decimalAndDigitIsolation();
        lowLoad();
        sourceSelection();
        cues();speedAndFuel();gearAndAuthority();stationaryCheck();outside();guide();powerSource();
        additionalReadings();
        efficiency();
        screenshotAndOverrides();
        missingAndInvalid();
        motionAndCutoff();
        fuelLearning();
        System.out.println("EngineTest PASS (" + checks + " checks)");
    }
}
