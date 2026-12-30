package local.menglong.duorange;

import java.util.Arrays;
import java.util.Locale;

/** One parked measurement. The existing service calls step when the user has
 * requested a reading. No additional clock, I/O, polling or vehicle values. */
final class ProjectionUsage {
    static final long WARMUP=2400, PERIOD=30000;
    // Bounded even during reconnects. Allocate only for this 30 s session.
    private static final int LIMIT=192;
    private final long[] gaps=new long[LIMIT],ages=new long[LIMIT];
    private final long readyAt;
    private long started=-1,cpu,lastFrame=-1,maxGap;
    private int samples,compact;
    private boolean clockError;
    ProjectionUsage(long now){readyAt=now+WARMUP;}
    boolean step(long now,long stamp,boolean small){
        if(now<readyAt)return false;
        if(started<0){
            started=now;cpu=android.os.Process.getElapsedCpuTime();
        }
        // A watchdog check can see the same frame many times. The frame that
        // anchors the window may already be old, so don't count its age.
        if(stamp<0||stamp>now||stamp<lastFrame)clockError=true;
        else if(stamp>lastFrame){
            if(lastFrame>=0){
                long gap=stamp-lastFrame;
                maxGap=Math.max(maxGap,gap);
                int i=samples-1;
                if(i<LIMIT){
                    gaps[i]=gap;
                    ages[i]=now-stamp;
                }
            }
            lastFrame=stamp;samples++;
            if(small)compact++;
        }
        return now-started>=PERIOD;
    }
    boolean delayed(long now){
        return started<0?now-readyAt>2000:now-started>PERIOD+2000;
    }
    String result(long now){
        long duration=now-started,used=android.os.Process.getElapsedCpuTime()-cpu;
        if(started<0||duration<PERIOD||delayed(now)||used<0||samples<2)return null;
        String scope=compact==samples?"精简采集":compact==0?"常规采集":"混合采集";
        String basic=String.format(Locale.ROOT,
            "上次后台测量　%.1f 秒 · %s\n进程用时 %d ms · 单核折算 %.2f%%\n%d 份车况样本 · 最长间隔 %d ms",
            duration/1000.0,scope,used,100.0*used/duration,samples,maxGap);
        int n=samples-1;
        if(clockError)return basic+"\n时间戳异常，未计算分位数";
        if(n>LIMIT)return basic+"\n样本过多，未计算分位数";
        // The CPU interval above is closed before sorting or building labels.
        Arrays.sort(gaps,0,n);Arrays.sort(ages,0,n);
        int rank=n-1-n/20; // ceil(0.95 * n) - 1
        long lower=gaps[(n-1)/2],delta=gaps[n/2]-lower;
        String middle=Long.toString(lower+delta/2)+(delta%2==0?"":".5");
        return basic+"\n采样间隔　中位 "+middle+" ms · P95 "+gaps[rank]+" ms"+
              "\n首见帧龄　P95 "+ages[rank]+" ms · 最长 "+ages[n-1]+" ms";
    }
}
