package local.menglong.duorange;

import static local.menglong.duorange.Signal.*;

public final class GradeTest {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static void close(double got,double expected,String why){check(Math.abs(got-expected)<1e-5,why+" "+got);}
    static final class Journey {
        final LearningTest.Trip t=new LearningTest.Trip();
        final Engine e=t.e;
        final RoadGrade g=e.grade;
        double d,net=2.4,gas=.8,level=75,alt=323;
        Engine.Frame latest;
        boolean rawAngle=true,rawFuel=true,rawPower=true,rawHeight=true,engine=true;
        Journey(){
            e.lastE=24;e.lastG=8;
            t.set(MODE,0).set(GAS,8).set(EV,24).set(SPEED,72).set(GEAR,"D");
        }
        void accept(int seconds,double angle,double power,double petrol){
            double distance=seconds*.02;
            d+=distance;net+=power*distance*.01;gas+=petrol*distance*.01;
            alt+=Math.tan(Math.toRadians(angle))*distance*1000;
            level-=power*distance/27.54;
            t.set(TRIP,10+d).set(TRIP_EV,rawPower?net*100/(10+d):null).set(TRIP_GAS,rawFuel?gas*100/(10+d):null)
                .set(ODO,86400+d).set(RPM,engine?1600:0).set(SOC,level)
                .set(ALT,rawHeight?alt:null).set(SLOPE,rawAngle?angle:null);
            t.time(seconds*1000L);latest=t.feed();
        }
        void drive(int seconds,double angle,double power,double petrol){
            for(int i=0;i<seconds;i++)accept(1,angle,power,petrol);
        }
        Engine.Pair estimate(){return e.calc(latest,t.p,t.at);}
        Engine.Pair base(){
            Engine plain=new Engine();plain.lastE=e.lastE;plain.lastG=e.lastG;
            return plain.calc(latest,t.p,t.at);
        }
    }
    public static void main(String[] args){
        Journey j=new Journey();j.accept(0,4,42,13);
        j.drive(29,4,42,13);
        check(!j.g.active()&&j.estimate().same(j.base()),"short grade stays uncorrected");
        j.drive(12,4,42,13);
        check(j.g.active()&&j.g.dir==1,"long uphill");
        check(j.e.rateE(j.t.p)>24&&j.e.rateG(j.t.p)>8,"both uphill");
        check(Integer.parseInt(j.estimate().e)<Integer.parseInt(j.base().e)&&Integer.parseInt(j.estimate().g)<Integer.parseInt(j.base().g),"both ranges shrink");
        close(j.g.usedE,.8*42/100,"net kWh");close(j.g.usedG,.8*13/100,"fuel in L");
        close(j.e.lastE,24,"retained EV baseline");close(j.e.lastG,8,"retained petrol baseline");
        double bias=j.g.factorG;
        j.drive(11,0,24,8);
        check(!j.g.active()&&j.g.count==1&&j.g.factorG>1&&j.g.factorG<bias,"smooth return to baseline");
        j.drive(40,0,24,8);check(j.estimate().same(j.base()),"baseline restored");
        j.drive(48,-4,10,4);
        check(j.g.active()&&j.g.dir==-1,"long downhill");
        check(Integer.parseInt(j.estimate().e)>Integer.parseInt(j.base().e)&&Integer.parseInt(j.estimate().g)>Integer.parseInt(j.base().g),"both downhill ranges increase");
        check(j.g.factorE>=.76&&j.g.factorG>=.76,"bounded downhill");
        j.t.stop();check(j.g.count==2&&!j.g.protectedInterval(),"closed at park");
        check(j.g.history[0].dir==-1&&j.g.history[1].dir==1,"separate signs");
        RoadGrade reload=new RoadGrade();
        check(reload.restore(j.g.encode())&&reload.count==2&&reload.encode().equals(j.g.encode()),"summary persistence");
        check(!reload.adjusted()&&!reload.active(),"no stale rate restore");
        for(String invalid:new String[]{"G0","G1|x","G1|0,1,999999,1,1,1,1,1,1,1","G1|1,1,999999,1,1,1,1,1,NaN,1"})
            check(!reload.restore(invalid)&&reload.count==2,"bad history rejected");
        reload.resetHistory();check(reload.count==0,"clear history");
        Journey downhill=new Journey();downhill.engine=false;downhill.accept(0,-5,-20,0);downhill.drive(51,-5,-20,0);
        check(downhill.g.usedE<0&&downhill.g.factorE<1&&downhill.g.factorG<1,"regen and engine off");
        check(downhill.e.rateE(downhill.t.p)>0&&downhill.e.rateG(downhill.t.p)>0,"no negative divider");
        downhill.t.set(PLUG,1).time(1000).feed();
        check(!downhill.g.adjusted()&&downhill.g.count==1,"plug reset");
        Journey isolated=new Journey();isolated.rawFuel=false;isolated.accept(0,3,51,10);isolated.drive(46,3,51,10);
        check(isolated.g.adjusted()&&isolated.g.factorG==1&&Double.isNaN(isolated.g.usedG),"electric only");
        isolated.t.set(TRIP,0).time(900).feed();check(!isolated.g.active()&&!isolated.g.adjusted(),"trip reset");
        Journey fuel=new Journey();fuel.rawPower=false;fuel.accept(0,3,51,13);fuel.drive(46,3,51,13);
        check(fuel.g.factorG>1&&fuel.g.factorE==1&&Double.isNaN(fuel.g.usedE),"fuel only");
        fuel.t.time(10000).feed();check(!fuel.g.adjusted(),"late frame discarded");
        Journey noSlope=new Journey();noSlope.rawAngle=false;noSlope.rawHeight=false;noSlope.accept(0,4,51,15);noSlope.drive(100,4,51,15);
        check(!noSlope.g.active()&&!noSlope.g.adjusted(),"missing terrain");
        Journey altitude=new Journey();altitude.rawAngle=false;altitude.accept(0,4,51,15);altitude.drive(40,4,51,15);
        check(altitude.g.active()&&altitude.g.dir==1,"height-only corroborated grade");
        altitude.g.setEnabled(false,altitude.t.wall);check(!altitude.g.adjusted()&&!altitude.g.enabled,"disabled returns to baseline");
        Journey poor=new Journey();poor.accept(0,2,24,8);poor.drive(100,2,24,8);
        check(poor.g.active()&&!poor.g.adjusted(),"slope alone is not energy");
        Journey empty=new Journey();empty.e.lastG=empty.e.lastE=Double.NaN;empty.accept(0,4,50,12);empty.drive(46,4,50,12);
        check(empty.estimate().empty(),"no invented baseline");
        Journey manual=new Journey();manual.t.p.userE=22;manual.t.p.userG=7;
        manual.accept(0,4,40,13);manual.drive(41,4,40,13);
        check(manual.e.rateE(manual.t.p)>22&&manual.e.rateG(manual.t.p)>7,"manual rates serve as baseline");
        close(manual.t.p.userE,22,"manual e unchanged");close(manual.t.p.userG,7,"manual g unchanged");
        for(int cycle=0;cycle<15;cycle++){
            Journey s=new Journey();s.rawHeight=false;s.accept(0,4,40,10);s.drive(34,4,40,10);
            check(s.g.active()&&Double.isNaN(s.g.deltaHeight),"slope without altitude");
            s.t.stop();check(s.g.history[0].elapsed>=30000,"timing");
        }
        System.out.println("GradeTest PASS "+checks+" checks, isolated Wh and fuel deltas, uphill, downhill, recovery, mixed input, invalidation and restart");
    }
}
