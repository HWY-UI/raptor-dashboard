package local.menglong.duorange;

import java.util.Arrays;
import static local.menglong.duorange.Signal.*;

/** Learn the SOC at the original car's 5 km boundary. Never use our own distances as observations. */
final class ElectricReserve {
    static final double EDGE=5.0, REGION=40;
    static final int NEED=3,LIMIT=5;
    boolean enabled=true;
    int revision;
    String state="等待原车电续航接近 5 km";
    private final Track[] tracks={new Track(),new Track()};
    private int channel=-1;
    private long last=-1,since,firstLow;
    private double beginSoc,prevSoc,prevKm,startKm,speed,distance,prevRange,mode,edgeSoc;
    private int near,low;
    private boolean direct;
    static final class Track {
        int count,agree;
        final double[] samples=new double[LIMIT];
        final boolean[] observed=new boolean[LIMIT];
        boolean locked;
        double stable=Double.NaN;
        void add(double point,boolean direct){
            System.arraycopy(samples,0,samples,1,LIMIT-1);
            System.arraycopy(observed,0,observed,1,LIMIT-1);
            samples[0]=point;observed[0]=direct;count=Math.min(count+1,LIMIT);locked=true;
            summarize();
        }
        void summarize(){
            double[] values=Arrays.copyOf(samples,count);
            Arrays.sort(values);stable=Double.NaN;agree=0;
            if(count==0)return;
            double mid=(values[count/2]+values[(count-1)/2])*.5;
            for(double n:values)if(Math.abs(n-mid)<=1.5)values[agree++]=n;
            if(agree>=NEED)stable=(values[agree/2]+values[(agree-1)/2])*.5;
        }
        double point(){
            if(locked&&observed[0]&&(!Double.isFinite(stable)||Math.abs(stable-samples[0])<=1.5))
                return Double.isFinite(stable)?Math.max(stable,samples[0]):samples[0];
            return stable;
        }
    }
    Track track(Engine.Frame f){return tracks[f!=null&&f.socField==SOC_ALT?1:0];}
    double cutoff(Engine.Params p,Engine.Frame f){
        if(!enabled||f==null||!Double.isFinite(f.soc))return p.cutoff;
        double learned=track(f).point();
        return Double.isFinite(learned)?Math.max(p.cutoff,learned):p.cutoff;
    }
    void interrupt(){
        last=-1;channel=-1;distance=0;near=low=0;direct=false;
    }
    boolean hasHistory(){return tracks[0].count>0||tracks[1].count>0;}
    void clear(){
        tracks[0]=new Track();tracks[1]=new Track();revision++;interrupt();
        state="已清空，等待原车电续航接近 5 km";
    }
    void enable(boolean on){
        enabled=on;interrupt();state=on?"等待新的完整行程":"已停用原车保留电量学习";
        revision++;
    }
    private void stop(String why){interrupt();state=why;}
    boolean needsOriginal(Engine.Frame f){
        return enabled&&f!=null&&f.soc<=REGION&&!f.highOff&&!f.plugged()&&!track(f).locked;
    }
    void accept(Engine.Frame f,long now,boolean onGrade){
        if(!enabled)return;
        if(f==null||!f.fresh(now)||now-f.time>3000||f.pluginPending||f.conflict||!Double.isFinite(f.soc)){
            stop("等待完整电量与行驶状态");return;
        }
        if(f.time==last)return;
        Track t=track(f);
        if(t.locked){
            // Only rearm after a substantial recovery, never on a service restart or dashboard flicker.
            if(f.soc<t.samples[0]+5){stop("本次已记录，等待电量恢复后再学习");return;}
            t.locked=false;revision++;interrupt();
        }
        if(f.soc>REGION){stop("等待电量进入低电量区间");return;}
        if(f.highOff||f.plugged()||f.get(CHARGE)!=0||f.get(PLUG)!=0||f.get(FAST)!=0||
            f.get(PARK_CHARGE)==1||f.get(V2L)==1||onGrade||!f.has(MODE)||
            !f.has(ODO)||!Double.isFinite(f.speed)||f.speed<3||!(f.gear==2||f.gear==5)){
            stop("等待连续前进，充电、长坡或停车时不采纳");return;
        }
        double range=f.get(ORIG_E);
        int source=f.socField.ordinal();
        if(last>=0){
            long dt=f.time-last;
            if(dt<=0||dt>5500||channel!=source||mode!=f.mode||f.km<prevKm||f.km-prevKm>1.1+dt/12000d||
                f.soc-prevSoc>.51||prevSoc-f.soc>1.51||f.soc>beginSoc+.51||f.time-since>3600000L){
                stop("车况、里程或电量通道有变化，重新观察");return;
            }
            distance+=(speed+f.speed)*dt/7200000d;
        }
        if(last<0){
            if(!(range>=7&&range<=25)){
                state=f.has(ORIG_E)?"等待原车从 7 km 以上逐步下降":"原车电续航不可用，沿用已有保留点";
                return;
            }
            since=f.time;channel=source;beginSoc=f.soc;mode=f.mode;startKm=f.km;
        }else if(range>EDGE){
            if(low>0||range>prevRange+1.01||range<prevRange-2.01){stop("原车续航跳变，重新观察");return;}
            near=range<=6.1?near+1:0;
        }else{
            // A blank or zero alone is not a boundary. Require multiple well-formed
            // approach frames, actual travel and an SOC decrease first.
            if(low==0){
                if(near<2||!(prevRange>EDGE&&prevRange<=6.1)||beginSoc-f.soc<.4||
                    distance<.45||f.time-since<15000||Math.abs((f.km-startKm)-distance)>1.5){
                    stop("接近 5 km 的连续样本不足");return;
                }
                direct=range>=4&&range<=EDGE;
                if(!direct&&Double.isFinite(range)&&range!=0){stop("原车余量变化过快");return;}
                edgeSoc=f.soc;firstLow=f.time;
            }
            if(!direct&&range>=4&&range<=EDGE){
                direct=true;edgeSoc=f.soc;firstLow=f.time;low=0;
            }
            if(Math.abs(f.soc-edgeSoc)>1.01){stop("边界电量不稳定，未采纳");return;}
            low++;
            if(low>=3&&f.time-firstLow>=1500){
                t.add(edgeSoc,direct);revision++;
                stop(direct?"已记录原车 5 km 附近的电量":"已记录原车末端消隐候选，需多次核对");
                return;
            }
        }
        last=f.time;prevSoc=f.soc;prevKm=f.km;prevRange=range;speed=f.speed;
        state=low>0?"核对原车 5 km 边界":"正在观察原车续航下降";
    }
    String summary(Engine.Params p,Engine.Frame f){
        if(!enabled)return "已关闭 · 使用手填截止电量 "+Signal.number(p.cutoff)+"%";
        if(f==null||!Double.isFinite(f.soc))return "等待有效电量通道";
        Track t=track(f);
        String via=Double.isFinite(t.stable)?"已稳定":Double.isFinite(t.point())?"本轮暂用":"等待复核";
        return (f.socField==SOC?"主电量":"备用电量")+" · "+via+" · 一致样本 "+t.agree+" / "+NEED+
            "\n实际截止 "+Signal.number(cutoff(p,f))+"%　手填 "+Signal.number(p.cutoff)+"%\n"+state;
    }
    String history(){
        StringBuilder b=new StringBuilder();
        for(int k=0;k<2;k++){
            Track t=tracks[k];
            b.append(k==0?"主电量":"备用电量").append(" · ");
            b.append(Double.isFinite(t.stable)?"稳定保留点 "+Signal.number(t.stable)+"%":"尚无稳定保留点");
            for(int i=0;i<t.count;i++)b.append("\n").append(i==0?"最近 · ":"").append(Signal.number(t.samples[i]))
                .append(t.observed[i]?"%　原车临界读数":"%　连续消隐候选");
            b.append("\n\n");
        }
        return b.toString();
    }
    String encode(){
        StringBuilder out=new StringBuilder("E1");
        for(Track t:tracks){
            out.append('|').append(t.locked?'1':'0');
            for(int i=0;i<t.count;i++)out.append(',').append(t.observed[i]?'v':'b').append(t.samples[i]);
        }
        return out.toString();
    }
    boolean restore(String data){
        if(data==null||data.isEmpty())return true;
        if(data.length()>512)return false;
        String[] parts=data.split("\\|",-1);
        if(parts.length!=3||!"E1".equals(parts[0]))return false;
        Track[] parsed={new Track(),new Track()};
        for(int i=0;i<2;i++){
            String[] items=parts[i+1].split(",",-1);Track t=parsed[i];
            if(items.length>LIMIT+1||!items[0].matches("[01]"))return false;
            t.count=items.length-1;t.locked="1".equals(items[0]);if(t.locked&&t.count==0)return false;
            for(int j=0;j<t.count;j++){
                String value=items[j+1];
                if(value.length()<2||"vb".indexOf(value.charAt(0))<0)return false;
                t.observed[j]=value.charAt(0)=='v';t.samples[j]=Engine.parseInput(value.substring(1),0,REGION);
                if(!Double.isFinite(t.samples[j]))return false;
            }
            t.summarize();
        }
        tracks[0]=parsed[0];tracks[1]=parsed[1];interrupt();return true;
    }
}
