package local.menglong.duorange;

import java.util.Random;

/** Host cross-check. The expected values use only small scaled integers, not BigDecimal. */
public final class PrecisionTest {
    private static int assertions;
    private static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        assertions++;
    }
    private static long half(long n,long d){
        if(n<0||d<=0)throw new AssertionError("test data");
        return (2*n+d)/(2*d);
    }
    private static Engine.Frame frame(int soc,int fuel){
        String[] raw=new String[12];
        raw[0]=Double.toString(soc/100.0);raw[2]=Double.toString(fuel/100.0);
        return new Engine.Frame(raw,10);
    }
    private static void example(){
        Engine e=new Engine();Engine.Params p=new Engine.Params();
        p.userG=8.8;p.userE=21.6;
        Engine.Frame f=frame(7200,5000);
        Engine.Pair now=e.calc(f,p,10);
        check("77".equals(now.e)&&"313".equals(now.g),"76.5 and 312.5");
        p.userE=Engine.legacy(21.6f);p.userG=Engine.legacy(8.8f);p.capacity=Engine.legacy(27.54f);
        Engine.Pair loaded=e.calc(f,p,10);
        check(now.e.equals(loaded.e)&&now.g.equals(loaded.g),"legacy restart consistency");
        p.userE=21.600000001;p.userG=8.800000001;
        Engine.Pair below=e.calc(f,p,10);
        check("76".equals(below.e)&&"312".equals(below.g),"below boundary is not rounded up by a tolerance");
        p.userE=21.599999999;p.userG=8.799999999;
        Engine.Pair above=e.calc(f,p,10);
        check("77".equals(above.e)&&"313".equals(above.g),"above boundary");
        p.userG=p.userE=0;e.lastE=21.6;e.lastG=8.8;
        Engine.Pair memory=e.calc(f,p,10);
        check("77".equals(memory.e)&&"313".equals(memory.g),"learned values");
        check(Engine.refillRate(400,32.5)==8.13,"refill decimal tie");
        check(Engine.refillRate(400,32.499999999)==8.12,"refill below half");
        check("8.125".equals(Engine.editable(8.125))&&"50".equals(Engine.editable(50)),"avoid display truncation");
        check(Double.isNaN(Engine.legacy(Float.NaN))&&Double.isNaN(Engine.legacy(Float.POSITIVE_INFINITY)),"bad persisted values");
        System.out.println("PASS decimal ties 77 km EV and 313 km fuel, legacy reload, precise margins and refill");
    }
    private static void sweep(){
        Engine e=new Engine();Engine.Params p=new Engine.Params();
        int changed=0,compared=0;
        for(int pct=1;pct<=100;pct++){
            Engine.Frame f=frame(pct*100,pct*100);
            for(int k=130;k<=319;k++){
                p.userE=k/10.0;
                String want=Long.toString(half(Math.max(0,pct-12)*2754L,k*10L));
                check(want.equals(e.calc(f,p,10).e),"EV "+pct+"/"+k);
                p.userE=Engine.legacy((float)p.userE);
                check(want.equals(e.calc(f,p,10).e),"reloaded EV");
                if(Math.round((pct-12)*27.54/(k/10.0))!=Math.round((pct-12)*(double)27.54f/(double)(k/10f))&&pct>12)changed++;
                compared++;
            }
            for(int k=50;k<=150;k++){
                p.userG=k/10.0;
                String want=Long.toString(half(pct*550L,k));
                check(want.equals(e.calc(f,p,10).g),"fuel "+pct+"/"+k);
                p.userG=Engine.legacy((float)p.userG);
                check(want.equals(e.calc(f,p,10).g),"reloaded oil");
                double numerator=pct*55.0/100*100;
                if(Math.round(numerator/(k/10.0))!=Math.round(numerator/(k/10f)))changed++;
                compared++;
            }
        }
        System.out.println("PASS "+compared+" percentage/rate cases with and without float reload; "+changed+" previously changed across reload");
    }
    private static void calibrated(){
        Random random=new Random(202312145);
        Engine e=new Engine();Engine.Params p=new Engine.Params();
        int below=0,above=0;
        for(int i=0;i<50000;i++){
            int pct=random.nextInt(10001), cutoff=random.nextInt(6001),soc=random.nextInt(10001);
            int liters=1000+random.nextInt(11001),cap=500+random.nextInt(5501);
            int mark=1+random.nextInt(9999),at=1+random.nextInt(liters-1);
            int er=500+random.nextInt(7501),gr=200+random.nextInt(3301);
            if(i%73==0)pct=mark;
            if(i%113==0)pct=10000;
            if(i%151==0)pct=0;
            p.userG=gr/100.0;p.userE=er/100.0;p.liters=liters/100.0;p.capacity=cap/100.0;
            p.markPct=mark/100.0;p.markLiters=at/100.0;p.cutoff=cutoff/100.0;
            long electric=half((long)Math.max(0,soc-cutoff)*cap,100L*er);
            long fuel;
            if(pct<=mark){
                below++;fuel=half(100L*pct*at,(long)mark*gr);
            }else{
                above++;long span=10000L-mark;
                fuel=half(100L*(at*span+(long)(pct-mark)*(liters-at)),span*gr);
            }
            Engine.Pair pair=e.calc(frame(soc,pct),p,10);
            check(pair.e.equals(Long.toString(electric)),"EV scaled case "+i+" "+pair.e+"/"+electric);
            check(pair.g.equals(Long.toString(fuel)),"calibrated scaled case "+i+" "+pair.g+"/"+fuel);
        }
        System.out.println("PASS "+below+" lower and "+above+" upper calibrated intervals");
    }
    private static void thousandths(){
        Random random=new Random(41155);
        Engine engine=new Engine();Engine.Params p=new Engine.Params();
        for(int i=0;i<50000;i++){
            int soc=random.nextInt(100001),pct=random.nextInt(100001),cut=random.nextInt(60001);
            int tank=10000+random.nextInt(110001),capacity=5000+random.nextInt(145001);
            int ev=5000+random.nextInt(75001),gas=2000+random.nextInt(33001);
            String[] raw=new String[12];
            raw[0]=Double.toString(soc/1000d);raw[2]=Double.toString(pct/1000d);
            p.capacity=capacity/1000d;p.userG=gas/1000d;p.userE=ev/1000d;p.liters=tank/1000d;p.cutoff=cut/1000d;
            Engine.Pair out=engine.calc(new Engine.Frame(raw,i),p,i);
            long electric=half((long)Math.max(0,soc-cut)*capacity,1000L*ev);
            long fuel=half((long)pct*tank,1000L*gas);
            long tenths=half((long)pct*tank,10000000L);
            check(out.e.equals(Long.toString(electric)),"three decimals EV");
            check(out.g.equals(Long.toString(fuel)),"three decimals fuel");
            check(out.liters.equals(tenths/10+"."+tenths%10+" L"),"three decimals liters");
        }
        for(Signal field:Signal.ALL)for(char c:"0123456789NRDPSMnrdpsm?".toCharArray()){
            double actual=field.parse(String.valueOf(c)),old=field.parse(" "+c+" ");
            check(Double.compare(actual,old)==0,"short code equivalence "+field+" "+c);
        }
        System.out.println("PASS 50000 independent three-decimal volume and range cases plus single-character signal parity");
    }
    public static void main(String[] args){
        example();sweep();calibrated();thousandths();
        System.out.println("PrecisionTest PASS ("+assertions+" assertions)");
    }
}
