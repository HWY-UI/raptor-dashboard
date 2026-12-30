package local.menglong.duorange;

import java.util.*;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;

/** Test build only. All timestamps are monotonic milliseconds, with no values or device identifiers. */
final class ReadMeter {
    static final AtomicLong calls=new AtomicLong(),keys=new AtomicLong();
    static void record(int count){calls.incrementAndGet();keys.addAndGet(count);}
    static volatile boolean enabled;
    static final ArrayList<Long> periods=new ArrayList<>(),quick=new ArrayList<>(),ages=new ArrayList<>(),
        combined=new ArrayList<>(),fastAges=new ArrayList<>(),draws=new ArrayList<>(),fieldDraws=new ArrayList<>();
    static long first,last,lastFast,update,beginCpu,callsAt,keysAt;
    static int frames;
    static void reset(){
        for(ArrayList<Long> x:Arrays.asList(periods,quick,ages,fastAges,combined,draws,fieldDraws))x.clear();
        frames=0;last=lastFast=update=0;first=SystemClock.elapsedRealtime();beginCpu=android.os.Process.getElapsedCpuTime();
        callsAt=calls.get();keysAt=keys.get();enabled=true;
    }
    static void full(long source){
        if(!enabled)return;
        long now=SystemClock.elapsedRealtime();
        if(last!=0)periods.add(now-last);
        if(update!=0)combined.add(now-update);
        ages.add(now-source);last=update=now;frames++;
    }
    static void fast(long source){
        if(!enabled)return;
        long now=SystemClock.elapsedRealtime();
        if(lastFast!=0)quick.add(now-lastFast);
        if(update!=0)combined.add(now-update);
        fastAges.add(now-source);lastFast=update=now;
    }
    static void draw(int index){
        if(!enabled||update==0)return;
        long now=SystemClock.elapsedRealtime();
        if((index==0||index==1)&&last!=0)draws.add(now-last);
        if(index==Positions.FIXED)fieldDraws.add(now-update);
    }
    static long p(ArrayList<Long> values,double q){
        if(values.isEmpty())return -1;
        ArrayList<Long> sorted=new ArrayList<>(values);Collections.sort(sorted);
        return sorted.get(Math.min(sorted.size()-1,(int)Math.ceil(sorted.size()*q)-1));
    }
    static String stats(String key,ArrayList<Long> values){
        return " "+key+"="+values.size()+"/"+p(values,.5)+"/"+p(values,.95)+"/"+p(values,1);
    }
    static String result(){
        enabled=false;
        long cpu=android.os.Process.getElapsedCpuTime()-beginCpu,ms=SystemClock.elapsedRealtime()-first;
        return "frames="+frames+" elapsedMs="+ms+" appCpuMs="+cpu+" binderCalls="+(calls.get()-callsAt)+" keys="+(keys.get()-keysAt)
            +stats("period",periods)+stats("mainAge",ages)+stats("quickPeriod",quick)+stats("quickAge",fastAges)
            +stats("combined",combined)+stats("evFuelDraw",draws)+stats("customDraw",fieldDraws);
    }
}
