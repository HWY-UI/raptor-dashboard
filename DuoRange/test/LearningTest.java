package local.menglong.duorange;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Base64;
import static local.menglong.duorange.Signal.*;

/** Deterministic vehicle inputs. All distances are synthetic, all clocks explicit. */
public final class LearningTest {
    static final long WALL=1780000000000L;
    static int checks;
    static void ok(boolean good,String why){if(!good)throw new AssertionError(why);checks++;}
    static void equal(double a,double b,String why){ok(Math.abs(a-b)<.000001,why+" "+a+" vs "+b);}
    static boolean empty(double v){return Double.isNaN(v);}
    static final class Trip {
        final String[] all=new String[ALL.length];
        long at=40000,wall=WALL;
        Engine e=new Engine();
        Engine.Params p=new Engine.Params();
        int choice;
        double distanceBase=80000;
        Trip(){
            set(SOC,90);set(TANK,63);set(EV,24.8);set(GAS,0);set(ODO,80000);set(MODE,3);
            set(SPEED,72);set(GEAR,"D");set(HV,370);set(TRIP,0);set(TRIP_EV,24.8);
            set(ORIG_G,445);set(EQUIV,7.2);
            for(Signal f:new Signal[]{CHARGE,PLUG,FAST,DOWN,PARK_CHARGE,V2L,RPM,TRIP_GAS})set(f,0);
        }
        Trip set(Signal k,Object v){all[k.ordinal()]=v==null?null:v.toString();return this;}
        Trip time(long amount){at+=amount;wall+=amount;return this;}
        Engine.Frame frame(){
            return new Engine.Frame(Arrays.copyOfRange(all,0,CORE),Arrays.copyOfRange(all,CORE,PLUGIN),
                Arrays.copyOfRange(all,PLUGIN,ALL.length),at).selectSoc(choice);
        }
        Engine.Frame feed(){
            Engine.Frame f=frame();e.observe(f,p,at,wall);return f;
        }
        Trip mix(){
            set(SOC,17);set(EV,.1);set(GAS,7.8);set(TRIP_GAS,7.8);set(MODE,5);set(RPM,1500);return this;
        }
        void drive(int step){
            time(10000).set(SPEED,72).set(GEAR,"D").set(ODO,80000+step*.2).feed();
        }
        void stop(){time(1000).set(SPEED,0).set(GEAR,"P").feed();}
        void resume(){
            time(1000).set(SPEED,0).set(GEAR,"D").feed();
        }
        void restart(long interval){
            String memo=e.learner.encode(),capacity=e.health.encode(p);
            double electric=e.lastE,gas=e.lastG;
            e=new Engine();e.lastE=electric;e.lastG=gas;
            ok(e.learner.restore(memo),"read stopped progress");
            ok(e.health.restore(capacity,p),"read capacity");
            wall+=interval;at=1000;
        }
        void window(double netRate){window(netRate,0,0);}
        void window(double netRate,double priorKm,double priorEnergy){
            set(MODE,3);set(GAS,0);set(TRIP_GAS,0);set(RPM,0);set(GEAR,"D");set(SPEED,72);
            for(int j=0;j<=100;j++){
                double km=j*.2;
                set(TRIP,priorKm+km);set(ODO,distanceBase+priorKm+km);
                set(TRIP_EV,j==0&&priorKm==0?0:(priorEnergy*100+km*netRate)/(priorKm+km));
                set(SOC,90-km);time(10000).feed();
            }
            distanceBase+=20+priorKm;
        }
    }
    private static Trip saved(){
        Trip t=new Trip().mix();
        for(int j=0;j<=50;j++)t.drive(j);
        t.stop();
        ok(t.e.learner.parkedCheckpoint()&&t.e.learnedKm()==10,"P checkpoint, 10 km");
        return t;
    }
    private static void shortTrips(){
        Trip t=new Trip().mix();
        t.drive(0);
        for(int leg=1;leg<=6;leg++){
            for(int step=1+(leg-1)*100;step<=Math.min(505,leg*100);step++){
                t.drive(step);
                if(step<505)ok(empty(t.e.lastG),"short trips cannot learn prematurely");
            }
            if(leg==6)break;
            t.stop();
            int rev=t.e.learner.revision;
            for(int repeat=0;repeat<10;repeat++)t.stop();
            ok(t.e.learner.revision==rev,"unchanged parking does not dirty state");
            t.e.learner.disconnected("关闭",t.wall);
            t.restart(12L*3600*1000);
            ok(t.e.learner.waiting()&&t.e.learnedKm()==20*leg,"process restart "+leg);
            t.set(DOWN,1).feed();
            ok(t.e.learner.waiting(),"retain during HV sleep");
            t.set(DOWN,0).stop();
            ok(t.e.learner.parkedCheckpoint()&&!t.e.learner.waiting(),"parking match");
            for(int repeat=0;repeat<3;repeat++){t.resume();t.stop();}
            ok(t.e.learner.trips()==leg,"no phantom trip on D/P toggle");
            t.resume();
        }
        equal(t.e.lastG,7.8,"learn when 101 km complete");
        ok(t.e.learner.completedLegs()==6,"six trips");
        ok(t.e.learner.fuel.accepted==1&&t.e.learner.history[0].km==101,"trace a completed window");
        t.restart(1000);
        equal(t.e.lastG,7.8,"remembered after process death");
        ok(t.e.learner.completedLegs()==6&&!t.e.learner.parkedCheckpoint(),"no consumed progress resumption");
        Trip moving=new Trip().mix();
        for(int j=0;j<=56;j++)moving.drive(j);
        moving.restart(30000);
        ok(moving.e.learnedKm()==0,"never restore an unconfirmed driving interval");
        for(int caseId=0;caseId<12;caseId++){
            t=saved();t.restart(caseId==0?Learning.MAX_STOP+1:caseId==1?-1000:10000);
            switch(caseId){
                case 2:t.set(ODO,80010.01);break;
                case 3:t.set(TANK,66);break;
                case 4:t.set(SOC,20);break;
                case 5:t.set(CHARGE,1);break;
                case 6:t.set(V2L,1);break;
                case 7:t.set(PLUG,1);break;
                case 8:t.set(MODE,3);break;
                case 9:t.p.cutoff=13;break;
                case 10:t.set(SOC_ALT,17).set(SOC,null);break;
                case 11:t.choice=1;break;
            }
            t.feed();
            ok(t.e.learnedKm()==0&&!t.e.learner.lastStop.isEmpty()&&empty(t.e.lastG),"resume veto "+caseId);
        }
        t=saved();t.restart(Learning.MAX_STOP);
        t.set(TANK,61).set(SOC,19).feed();
        ok(t.e.learner.parkedCheckpoint()&&!t.e.learner.waiting(),"inclusive resume boundary");
        t=saved();t.restart(4000);
        t.set(FAST,null).feed();ok(t.e.learner.waiting(),"unknown charge state cannot confirm");
        t.set(FAST,0).set(ODO,80011).time(1000).feed();
        ok(t.e.learnedKm()==0,"unknown km during gap");
        t=saved();t.set(PLUG,1).feed();
        ok(!t.e.learner.parkedCheckpoint(),"same timestamp explicit plug wins");
        t=saved();t.resume();t.drive(51);
        t.e.learner.disconnected("断线",t.wall);
        ok(t.e.learnedKm()==0&&t.e.learner.lastStop.equals("断线"),"on-road disconnect");
    }
    private static void consumption(){
        Trip invalidDistance=new Trip();invalidDistance.feed();
        for(int i=1;i<=200;i++)invalidDistance.time(940).set(EV,58).set(ODO,80000+i).set(SPEED,3).feed();
        equal(invalidDistance.e.lastE,24.8,"impossible km cannot teach EV");
        ok(invalidDistance.e.learner.electric.accepted==1,"no repeated km votes");
        Trip tooSlow=new Trip().mix();
        for(int i=0;i<=505;i++)tooSlow.time(10000).set(SPEED,1).set(ODO,80000+i*.2).feed();
        ok(empty(tooSlow.e.lastG)&&tooSlow.e.learner.lastStop.contains("车速"),"impossible km cannot teach fuel");
        Trip t=new Trip();
        for(int i=0;i<100;i++)t.stop();
        equal(t.e.lastE,24.8,"first clean EV observation");
        ok(t.e.learner.electric.accepted==1&&t.e.learner.count==1,"no repeated parking samples");
        t.set(EV,56);for(int i=1;i<=5;i++)t.drive(i);
        equal(t.e.lastE,24.8,"hold outlier");
        ok(t.e.learner.electric.pending==56,"pending visible");
        t.restart(600);
        t.set(EV,25.2);for(int i=5;i<=10;i++)t.drive(i);
        equal(t.e.lastE,25,"second accepted EV average");
        ok(empty(t.e.learner.electric.pending),"reject transient spike");
        t.set(EV,35);for(int i=11;i<=15;i++)t.drive(i);
        t.set(EV,36);for(int i=16;i<=20;i++)t.drive(i);
        equal(t.e.lastE,35.5,"two independent agreeing changes");
        t.set(EV,22).drive(130);t.set(EV,21).drive(250);
        equal(t.e.lastE,35.5,"odometer jumps do not vote");
        t.p.userE=20;t.p.userG=6.3;
        equal(t.e.rateE(t.p),20,"manual electric precedence");equal(t.e.rateG(t.p),6.3,"manual gas precedence");
        t.e.learner.clear(Learning.ELECTRIC);t.stop();t.restart(10000);t.stop();
        ok(empty(t.e.lastE)&&t.e.learner.count==0&&t.e.rateE(t.p)==20,"clear stays clear when parked and keeps overrides");
        for(Signal invalid:new Signal[]{CHARGE,PLUG,FAST,PARK_CHARGE,V2L,DOWN,HV,RPM,TRIP_GAS,GAS,GEAR_ALT,MODE,V_MODE}){
            t=new Trip();t.set(invalid,invalid==GEAR_ALT?"P":(invalid==MODE||invalid==V_MODE?5:1)).feed();
            ok(empty(t.e.lastE),"bad EV sample "+invalid);
        }
        for(Signal missing:new Signal[]{CHARGE,PLUG,FAST,SOC,EV,GAS,SPEED,GEAR,MODE}){
            t=new Trip();t.set(missing,null).feed();
            ok(empty(t.e.lastE),"unknown EV status "+missing);
        }
        t=new Trip();t.e.observe(t.frame(),t.p,t.at+Engine.TTL+1,t.wall);
        ok(empty(t.e.lastE),"expired EV");
        t=new Trip().mix();t.e.lastG=8;
        for(int i=0;i<=505;i++){t.set(GAS,i==505?13:8);t.drive(i);}
        ok(t.e.lastG==8&&t.e.learner.lastStop.contains("终点"),"jump at fuel endpoint");
        t=new Trip().mix();for(int i=0;i<=505;i++){t.set(GAS,i==500?22:8.1);t.drive(i);}
        equal(t.e.lastG,8.1,"reject one noisy late reading");
        for(int j=0;j<2;j++){
            t.set(GAS,j==0?12:12.2);
            for(int i=0;i<=505;i++)t.drive(505+j*505+i);
            equal(t.e.lastG,j==0?8.1:12.1,"fuel regime change "+j);
            t.restart(2000);
        }
        ok(t.e.learner.fuel.accepted==2,"pending fuel excluded from accepted count");
        t.e.learner.clear(Learning.FUEL);ok(empty(t.e.lastG)&&t.e.learner.count==0,"clear fuel");
        t=new Trip();for(int i=0;i<180;i++)t.drive(i);
        ok(t.e.learner.count==Learning.LIMIT&&t.e.learner.encode().length()<4096,"bounded history");
        t.e.learner.clear(-1);ok(t.e.learner.count==0&&empty(t.e.lastE),"clear all");
    }
    private static String broken(String encoded,int i){
        byte[] b=Base64.getDecoder().decode(encoded);b[i]^=1;
        return Base64.getEncoder().encodeToString(b);
    }
    private static void persistence(){
        Trip t=saved();String memo=t.e.learner.encode();
        for(int i=0;i<Base64.getDecoder().decode(memo).length;i++){
            ok(!t.e.learner.restore(broken(memo,i))&&memo.equals(t.e.learner.encode()),"reject corruption "+i);
        }
        for(String invalid:new String[]{null,"","XXX","{bad-json}","Zm9v",new String(new char[9000])}){
            ok(!t.e.learner.restore(invalid),"invalid progress");
            ok(!t.e.health.restore(invalid,t.p),"invalid capacities");
        }
        t.window(23);t.window(23);t.window(23);
        String health=t.e.health.encode(t.p);
        for(int i=0;i<Base64.getDecoder().decode(health).length;i++){
            ok(!t.e.health.restore(broken(health,i),t.p)&&health.equals(t.e.health.encode(t.p)),"reject corrupt battery state "+i);
        }
        t.p.capacity=19.09;ok(!new BatteryHealth().restore(health,t.p),"do not load another battery size");
    }
    private static void capacities(){
        for(double[] profile:new double[][]{{27.54,24.8},{19.09,17.2},{36.3,33.8},{55,50},{9.6,9.1}}){
            Trip t=new Trip();t.p.capacity=profile[0];t.p.userE=21;t.p.userG=9;
            for(int j=0;j<3;j++){
                t.window(profile[1],12,1.8);
                BatteryHealth h=t.e.health;
                ok(h.count==j+1&&h.ready()==(j==2),"three non-overlapping windows "+profile[0]+" "+h.reason);
                equal(h.energy[0],profile[1]*.2,"delta kWh");
                equal(h.km[0],20,"segment, not trip total");equal(h.drop[0],20,"SOC delta");
                equal(h.capacity[0],profile[1],"independent of manual EV rate");
                if(j<2){ok(empty(h.percent(t.p)),"not ready");h.chooseUse(true,t.p);ok(!h.useForRange,"premature opt-in");}
                equal(t.e.capacity(t.p,t.frame()),t.p.capacity,"learning does not change range by default");
                t.restart(60000);
            }
            BatteryHealth h=t.e.health;
            equal(h.percent(t.p),profile[1]*100/profile[0],"nominal comparison");
            h.setReference(profile[0]*.95,t.p);
            equal(h.percent(t.p),profile[1]*100/(profile[0]*.95),"same-method baseline");
            h.setReference(Engine.NA,t.p);
            Engine.Frame f=t.frame();
            String prior=t.e.calc(f,t.p,t.at).e;
            h.chooseUse(true,t.p);
            equal(t.e.capacity(t.p,f),profile[1],"opt in");
            ok(!prior.equals(t.e.calc(f,t.p,t.at).e),"capacity participates in cache key");
            t.restart(999);h=t.e.health;
            ok(h.useForRange&&h.enabled&&h.ready(),"explicit choice survives");
            t.set(SOC_ALT,70).set(SOC,null);
            t.feed();
            equal(t.e.capacity(t.p,t.frame()),profile[0],"do not use main-channel estimate for alternate SOC");
            ok(!h.matches(t.frame())&&!h.running(),"do not mix channels");
            t.set(SOC_ALT,null).set(SOC,70);
            h.chooseEnabled(false);t.window(profile[1]);
            ok(!h.useForRange&&h.count==3&&!h.running(),"disabled");
            h.chooseEnabled(true);h.clear();ok(!h.ready()&&h.count==0&&empty(h.reference),"clear capacity");
        }
        Trip t=new Trip();t.window(24.7);t.window(24.8);t.window(15.2);
        ok(!t.e.health.ready(),"outlier is not a third consistent observation");
        t.window(24.9);t.window(24.8);equal(t.e.health.estimate,24.8,"robust capacity");
        ok(t.e.health.validCount==4&&t.e.health.count==5,"four inliers");
        t.window(24.6);ok(t.e.health.count==5,"ring bounded");
        t=new Trip();for(int i=0;i<3;i++)t.window(28.2);
        ok(t.e.health.percent(t.p)>100&&!t.e.health.usable(t.p),"do not clip implausible optimistic value or apply to range");
        t.e.health.chooseUse(true,t.p);ok(!t.e.health.useForRange,"block optimistic use");
        t=new Trip();t.window(10);ok(t.e.health.count==0,"implausibly low capacity");
        t=new Trip();t.window(33);ok(t.e.health.count==0,"implausibly high capacity");
    }
    private static Trip electricStop(){
        Trip t=new Trip();
        for(int i=0;i<=25;i++)t.time(10000).set(TRIP,i*.2).set(SOC,90-i*.2).set(ODO,80000+i*.2).feed();
        t.stop();
        ok(t.e.health.parkedCheckpoint(),"verified EV stop "+t.e.health.reason);
        return t;
    }
    private static void batteryShortTrips(){
        Trip t=electricStop();
        for(int leg=1;leg<4;leg++){
            BatteryHealth h=t.e.health;
            equal(h.observedDrop(),5*leg,"saved SOC movement");
            equal(h.observedKm(),5*leg,"saved net distance");
            ok(h.legs()==leg&&h.count==0,"independent EV trips "+leg);
            int revision=h.revision;
            for(int i=0;i<10;i++)t.stop();
            ok(h.revision==revision,"no writes on stationary repeats");
            t.set(DOWN,1).time(1500).feed();h.disconnected("关闭");
            ok(h.parkedCheckpoint(),"EV save during HV sleep");
            t.restart(3*3600000);
            h=t.e.health;
            ok(h.parkedCheckpoint()&&h.legs()==leg,"EV resume after reboot");
            t.set(DOWN,0).set(TRIP,0).set(TRIP_EV,0).stop();
            ok(h.parkedCheckpoint()&&!h.wantsTrip(t.frame(),t.p),"no optional read at rest");
            t.set(TRIP_EV,24.8).set(GEAR,"D").set(SPEED,72).time(1000).feed();
            ok(!h.parkedCheckpoint()&&h.legs()==leg+1,"restart with zero trip");
            for(int i=1;i<=25;i++){
                t.time(10000).set(TRIP,i*.2).set(SOC,90-5*leg-i*.2).set(ODO,80000+leg*5+i*.2).feed();
            }
            t.stop();
        }
        BatteryHealth h=t.e.health;
        ok(h.count==1&&!h.running(),"four short drives yield one, not four capacity observations");
        equal(h.km[0],20,"total EV km");equal(h.energy[0],4.96,"combined kWh");equal(h.drop[0],20,"exact matched SOC");
        equal(h.capacity[0],24.8,"capacity from independent within-trip deltas");
        t.restart(1000);ok(t.e.health.count==1&&!t.e.health.parkedCheckpoint(),"no duplicate bank");
        for(int veto=0;veto<15;veto++){
            t=electricStop();t.restart(veto==0?Learning.MAX_STOP+1:veto==1?-10:3000);
            switch(veto){
                case 2:t.set(SOC,85.01);break;
                case 3:t.set(TANK,66);break;
                case 4:t.set(ODO,80005.1);break;
                case 5:t.set(CHARGE,1);break;
                case 6:t.set(FAST,1);break;
                case 7:t.set(V2L,1);break;
                case 8:t.set(SOC_ALT,85).set(SOC,null);break;
                case 9:t.choice=1;break;
                case 10:t.set(RPM,900);break;
                case 11:t.set(TRIP_GAS,.2);break;
                case 12:t.set(MODE,0);break;
                case 13:t.set(PARK_CHARGE,1);break;
                default:if(veto==14)t.p.cutoff=13;
            }
            t.feed();ok(!t.e.health.parkedCheckpoint()&&t.e.health.observedKm()==0&&t.e.health.count==0,"EV checkpoint veto "+veto);
            ok(!t.e.health.lastRejected.isEmpty(),"rejection history "+veto);
        }
        t=electricStop();t.resume();
        ok(!t.e.health.parkedCheckpoint(),"departure discards disk checkpoint");
        t.restart(1500);ok(!t.e.health.running(),"never silently resume a moving leg");
        t=electricStop();h=t.e.health;
        String encoded=h.encode(t.p);
        for(int i=0;i<Base64.getDecoder().decode(encoded).length;i++)
            ok(!h.restore(broken(encoded,i),t.p)&&h.parkedCheckpoint(),"corrupt bank rejected "+i);
        t.e.health.chooseEnabled(false);ok(!t.e.health.parkedCheckpoint(),"opt-out clears incomplete trips");
    }
    private static void firstStep(){
        for(double step:new double[]{1,.1}){
            Trip t=new Trip();
            for(int j=0;j<3;j++)t.time(10000).set(TRIP,.2*j).set(ODO,80000+.2*j).feed();
            t.time(10000).set(SOC,90-step).set(TRIP,.6).set(ODO,80000.6).feed();
            BatteryHealth h=t.e.health;
            ok(h.reason.contains("跳格")&&h.observedKm()==0,"ignore partial first step");
            for(int j=1;j<=100;j++){
                double km=.2*j;
                t.time(10000).set(SOC,90-step-(step==1?Math.floor(km):km)).set(TRIP,.6+km).set(ODO,80000.6+km).feed();
                if(j<100)ok(!h.ready()&&h.count==0,"no extrapolating before 20 points");
            }
            ok(h.count==1,"single anchor followed by complete interval");
            equal(h.capacity[0],24.8,"same-phase endpoints");
            equal(h.startLevel[0],90-step,"recorded actual start level");
        }
        Trip t=new Trip();t.set(SOC,32).feed();
        t.time(10000).set(TRIP,.2).set(ODO,80000.2).set(SOC,31).feed();
        equal(t.e.health.observedDrop(),1,"do not discard last feasible interval");
    }
    private static void batteryEvidence(){
        Trip t=new Trip();t.window(25);
        t.restart(6000);t.distanceBase=80000;t.window(25);
        ok(t.e.health.count==1&&!t.e.health.ready(),"an odometer interval cannot be counted twice after a restart");
        t.time(20000).set(PLUG,1).feed();t.set(PLUG,0);
        t.window(25);t.window(25);
        BatteryHealth h=t.e.health;
        equal(h.baseline(),25,"first stable comparison");
        ok(h.baselineTime()>0&&empty(h.trend()),"no change before independent windows");
        for(int i=0;i<5;i++){
            t.window(23);t.restart(20000);h=t.e.health;
            if(i<4)ok(empty(h.trend()),"no overlapping trend");
        }
        equal(h.trend(),-8,"disjoint trend");equal(h.minimum,23,"observed lower");equal(h.maximum,23,"observed upper");
        ok(h.inlier(4)&&!h.inlier(-1)&&!h.inlier(5),"classify windows");
        t.window(15);ok(!h.inlier(0)&&h.inlier(1),"outlier marked in evidence");
        h.clear();ok(empty(h.baseline())&&empty(h.trend()),"clear baseline too");
        t=new Trip();t.p.capacity=19.09;
        for(int i=0;i<=100;i++)t.time(5000).set(TRIP,i*.1).set(ODO,80000+i*.1)
            .set(TRIP_EV,39.6).set(SOC,90-i*.22).feed();
        ok(t.e.health.count==1,"high consumption can reach 10 km after 20 percentage points");
        equal(t.e.health.capacity[0],18,"high-consumption sample");
    }
    private static void capacityVetoes(){
        for(Signal k:new Signal[]{RPM,TRIP,TRIP_EV,TRIP_GAS,ODO,SPEED,GEAR,PLUG,FAST,CHARGE,SOC,MODE}){
            Trip t=new Trip();t.set(k,null).feed();
            ok(!t.e.health.running(),"missing "+k);
        }
        for(int kind=0;kind<21;kind++){
            Trip t=new Trip();
            for(int i=0;i<=100;i++){
                t.time(10000).set(TRIP,i*.2).set(ODO,80000+i*.2).set(SOC,90-i*.2);
                if(i==55)switch(kind){
                    case 0:t.set(PLUG,1);break;
                    case 1:t.set(PARK_CHARGE,1);break;
                    case 2:t.set(V2L,1);break;
                    case 3:t.set(TRIP_GAS,.1);break;
                    case 4:t.set(RPM,100);break;
                    case 5:t.set(FAST,1);break;
                    case 6:t.set(TRIP,0);break;
                    case 7:t.set(ODO,80004);break;
                    case 8:t.set(SOC,65);break;
                    case 9:t.time(5001);break;
                    case 10:t.set(MODE,5);break;
                    case 11:t.choice=1;break;
                    case 12:t.set(TRIP_EV,77);break;
                    case 13:t.set(SOC,84);break;
                    case 14:t.set(SOC_ALT,79).set(SOC,null);break;
                    case 15:t.set(CHARGE,1);break;
                    case 16:t.p.cutoff=13;break;
                    case 17:t.set(GEAR_ALT,"P");break;
                    case 18:t.set(V_MODE,5);break;
                    case 19:t.set(HV,0);break;
                    case 20:t.set(GEAR,"P");break;
                }
                t.feed();
            }
            ok(t.e.health.count==0,"contaminated segment "+kind);
        }
        for(double speed:new double[]{0,.2}){
            Trip t=new Trip();for(int i=0;i<=200;i++)t.time(5000).set(TRIP,i*.1).set(ODO,80000+i*.1)
                .set(SPEED,speed).set(SOC,90-i*.1).feed();
            ok(t.e.health.count==0,"stationary or implausible speed "+speed);
        }
        Trip t=new Trip();for(int i=0;i<=100;i++)t.time(5000).set(TRIP,i*.09).set(ODO,80000+i*.09)
            .set(SPEED,65).set(SOC,90-i*.2).set(TRIP_EV,48).feed();
        ok(t.e.health.count==0,"minimum distance");
        t=new Trip();for(int i=0;i<=99;i++)t.time(10000).set(TRIP,i*.2).set(ODO,80000+i*.2).set(SOC,90-i*.2).feed();
        ok(t.e.health.running()&&t.e.health.count==0,"19.8 points insufficient");
        t.restart(1000);
        ok(!t.e.health.running()&&t.e.health.count==0,"partial trip energy cannot survive a trip reset");
    }
    private static void liters(){
        Trip t=new Trip();
        Engine.Frame f=t.frame();
        Engine.Pair pair=t.e.calc(f,t.p,f.time);
        ok(pair.empty()&&pair.available(true)&&!pair.available(false)&&pair.value(2).equals("34.7 L"),"L without learned rates");
        ok(t.e.calc(f,t.p,f.time+Engine.TTL+1)==Engine.NONE,"expiry removes volume");
        ok(t.e.calc(t.set(TANK,null).frame(),t.p,t.at).liters.isEmpty(),"no fuel data");
        ok(t.e.calc(t.set(TANK,0).frame(),t.p,t.at).liters.equals("0.0 L"),"empty is different from unknown");
        t.p.userG=8.5;t.p.userE=24.8;
        t.set(TANK,60);
        pair=t.e.calc(t.frame(),t.p,t.at);
        ok(pair.liters.equals("33.0 L")&&pair.g.equals("388"),"exact uncalibrated oil");
        ok(pair==t.e.calc(t.set(SPEED,81).frame(),t.p,t.at),"stable pair on speed-only update");
        t.p.markPct=60;t.p.markLiters=29.65;
        Engine.Pair edited=t.e.calc(t.frame(),t.p,t.at);
        ok(edited.liters.equals("29.7 L")&&edited.g.equals("349")&&edited.e==pair.e,"calibrated edit invalidates only fuel");
        ok(t.p.volumeText(30).equals("14.8 L")&&t.p.volumeText(80).equals("42.3 L"),"both calibrated branches");
        for(int nominal:new int[]{10,55,120})for(int anchor:new int[]{0,10,50,90}){
            Engine.Params p=new Engine.Params();p.liters=nominal;
            p.markPct=anchor;p.markLiters=anchor==0?0:nominal*.4;
            for(int i=0;i<=1000;i++){
                BigDecimal level=BigDecimal.valueOf(i,1),max=BigDecimal.valueOf(nominal);
                BigDecimal x=BigDecimal.valueOf(anchor),y=BigDecimal.valueOf(p.markLiters);
                BigDecimal n,d;
                if(anchor>0&&level.compareTo(x)<=0){n=level.multiply(y);d=x;}
                else{d=BigDecimal.valueOf(100).subtract(x);n=max.multiply(d).subtract(BigDecimal.valueOf(100).subtract(level).multiply(max.subtract(y)));}
                String actual=n.divide(d,1,RoundingMode.HALF_UP).toPlainString()+" L";
                ok(p.volumeText(i/10d).equals(actual),"calibrated liters "+actual);
            }
        }
    }
    public static void main(String[] args){
        checks=0;shortTrips();consumption();persistence();capacities();firstStep();batteryShortTrips();batteryEvidence();capacityVetoes();liters();
        System.out.println("LearningTest PASS ("+checks+" checks: six-leg restart, outliers, source isolation, five battery sizes, calibrated liters)");
    }
}
