package local.menglong.duorange;
import static local.menglong.duorange.Signal.*;
/** Synthetic OEM behaviour. Zero points come only from SOC observations, never from fitted kilometres. */
public final class ReserveTest {
    static int tests;
    static void ok(boolean b,String message){tests++;if(!b)throw new AssertionError(message);}
    static void eq(double a,double b,String note){ok(Math.abs(a-b)<1e-6,note+" "+a+" vs "+b);}
    static final class Drive {
        LearningTest.Trip t=new LearningTest.Trip();
        Engine e=t.e; Engine.Params p=t.p;
        double odo=80000;
        boolean alternate;
        Engine.Frame last;
        Drive(){
            p.userE=20;p.userG=8;p.capacity=25;
            t.set(TANK,60).set(MODE,3).set(GEAR,"D").set(SPEED,72).set(RPM,0).set(TRIP_GAS,0);
        }
        void frame(double level,Object reading){
            odo+=.02;
            t.set(ODO,odo).set(TRIP,odo-80000).set(TRIP_EV,20).set(SOC,alternate?null:level)
                .set(SOC_ALT,alternate?level:null).set(ORIG_E,reading).time(1000);
            last=t.feed();
        }
        void approach(double threshold){
            frame(threshold+7,14);
            for(int i=0;i<80;i++)frame(threshold+6.4-.08*i,13-i/10);
        }
        void cross(double threshold,Object reading){
            approach(threshold);for(int i=0;i<4;i++)frame(threshold,reading);
        }
        String range(){return e.calc(last,p,t.at).e;}
        ElectricReserve.Track track(){return e.reserve.track(last);}
        void restart(){
            String memo=e.reserve.encode();
            e=t.e=new Engine();
            ok(e.reserve.restore(memo),"persist");
            ok(memo.equals(e.reserve.encode()),"exact read");
        }
    }
    public static void main(String[] args){
        Drive d=new Drive();d.frame(60,49);
        ok(d.range().equals("60"),"no arbitrary 5 km subtraction");
        d.cross(16,5);
        ok(d.track().count==1&&d.range().equals("0"),"direct crossing");
        eq(d.e.cutoff(d.p,d.last),16,"temporary floor");
        for(int i=0;i<100;i++)d.frame(16,i%2==0?6:5);
        ok(d.track().count==1,"no flicker votes");
        d.restart();d.frame(15.9,0);
        ok(d.track().count==1&&d.range().equals("0"),"no second vote on restart");
        d.cross(16.2,5);d.cross(15.9,5);d.restart();
        d.frame(60,52);
        eq(d.track().stable,16,"stable median");
        ok(d.range().equals("55"),"25 kWh, 20 kWh/100km: difference 5");
        d.p.userE=25;
        ok(d.range().equals("44"),"25 kWh, 25 kWh/100km: difference 4");
        d.p.capacity=19.09;ok(d.range().equals("34"),"capacity-dependent");
        d.p.capacity=25;
        String gas=d.e.calc(d.last,d.p,d.t.at).g;
        d.p.cutoff=18;
        eq(d.e.cutoff(d.p,d.last),18,"higher manual setting wins");
        ok(d.range().equals("42"),"do not add both floors");
        d.p.cutoff=12;
        d.e.reserve.enable(false);ok(d.range().equals("48"),"disabled immediately");
        d.e.reserve.enable(true);ok(d.range().equals("44"),"immediate cache invalidation");
        ok(gas.equals(d.e.calc(d.last,d.p,d.t.at).g),"fuel unaffected");
        d.cross(28,5);d.frame(60,48);
        eq(d.e.cutoff(d.p,d.last),16,"reject isolated large shift");
        d.alternate=true;d.frame(55,44);
        eq(d.e.cutoff(d.p,d.last),12,"separate source");
        d.cross(19,5);d.cross(19,5);d.cross(19,5);d.restart();d.frame(60,44);
        eq(d.e.cutoff(d.p,d.last),19,"alternate independent learned point");
        d.alternate=false;d.frame(65,50);
        eq(d.e.cutoff(d.p,d.last),16,"primary restored");
        d.e.reserve.clear();eq(d.e.cutoff(d.p,d.last),12,"reset");
        ok(!d.e.reserve.hasHistory(),"reset both");
        for(Object value:new Object[]{null,"0","-1"}){
            Drive v=new Drive();
            v.cross(16,value);
            ok(v.track().count==1&&!Double.isFinite(v.track().point()),"single disappearance never controls distance");
            v.cross(16.1,value);v.cross(15.9,value);v.frame(60,49);
            ok(v.range().equals("55"),"consistent disappearances");
        }
        for(int scenario=0;scenario<14;scenario++){
            Drive v=new Drive();v.approach(16);
            switch(scenario){
                case 0:v.t.set(PLUG,1);break;
                case 1:v.t.set(GEAR,"P").set(SPEED,0);break;
                case 2:v.t.set(DOWN,1);break;
                case 3:v.t.set(FAST,1);break;
                case 4:v.t.set(MODE,0);break;
                case 5:v.t.set(GEAR_ALT,"R");break;
                case 6:v.t.time(9000);break;
                case 7:v.odo+=12;break;
                case 8:v.alternate=true;break;
                case 9:v.frame(16,null);v.frame(16,7);break;
                case 10:v.e.reserve.interrupt();break;
                case 11:v.t.set(V2L,1);break;
                case 12:v.e.reserve.enable(false);break;
                case 13:v.frame(22,4);break;
            }
            for(int k=0;k<10;k++)v.frame(16,5);
            ok(!v.e.reserve.hasHistory(),"invalid sequence "+scenario);
        }
        Drive dwell=new Drive();
        for(int i=0;i<90;i++)dwell.frame(16,5);
        ok(!dwell.e.reserve.hasHistory(),"stationary original reading without approach");
        Drive shortTrip=new Drive();shortTrip.approach(16);
        shortTrip.frame(16,5);shortTrip.frame(16,null);shortTrip.frame(16,null);
        ok(shortTrip.range().equals("0")&&shortTrip.track().observed[0],"5 then blank");
        ok(RangeInsight.why(shortTrip.e,shortTrip.p,shortTrip.last,shortTrip.t.at,0).contains("5 km"),"explanation");
        for(String bad:new String[]{"","x","E1|1|0","E1|0,v90|0","E1|0,b-4|0","E1|0,vNaN|0","E1|0,u1|0","E1|0,v2,v2,v2,v2,v2,v2|0"}){
            if(bad.isEmpty())continue;
            String before=d.e.reserve.encode();ok(!d.e.reserve.restore(bad)&&before.equals(d.e.reserve.encode()),"bad state");
        }
        System.out.println("ReserveTest PASS "+tests+" checks, original 5 km SOC mapping, independent channels, disappearance, invalidations, cache and persistence");
    }
}
