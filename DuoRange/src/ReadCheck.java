package local.menglong.duorange;

import java.util.Arrays;
import static local.menglong.duorange.Signal.*;

/** A single, local, opt-in 30-second stationary diagnostic. Only bounded, aggregate values.
 * No trip history, location, odometer, serial, voice or notification content is retained. */
final class ReadCheck {
    static final long WINDOW=30_000;
    private static final Signal[] INCLUDED={SOC,SOC_ALT,TANK,EV,GAS,MODE,CHARGE,PLUG,FAST,DOWN,HV,
        SPEED,V_SPEED,GEAR,GEAR_ALT,READY,LOCK,V_MODE};
    static Signal[] fields(){return INCLUDED.clone();}
    // Aggregate availability only. Do not include the values of the trip or odometer in copied reports.
    private static final Signal[] ENERGY={TRIP,TRIP_EV,TRIP_GAS,RPM};
    private final int[] energySeen=new int[ENERGY.length];
    private int eligible,volume;
    private final int[] seen=new int[INCLUDED.length];
    private final int[][] routes=new int[INCLUDED.length][Engine.Path.ALL.length];
    private final double[] low=new double[INCLUDED.length],high=new double[INCLUDED.length];
    private long start=-1,ended=-1,last=-1,maxGap,maxAge;
    private int frames,park,levels,electric,fuel,differences,mainSoc,altSoc;
    private String ending="";
    boolean running(){return start>=0&&ended<0;}
    boolean ready(){return start>=0&&ended>=0;}
    int count(){return frames;}
    void clear(){
        start=ended=last=-1;maxGap=maxAge=0;
        frames=park=levels=electric=fuel=differences=mainSoc=altSoc=0;
        ending="";eligible=volume=0;Arrays.fill(energySeen,0);
        Arrays.fill(seen,0);
        for(int[] bins:routes)Arrays.fill(bins,0);
        Arrays.fill(low,Double.POSITIVE_INFINITY);Arrays.fill(high,Double.NEGATIVE_INFINITY);
    }
    void begin(long now){clear();start=now;}
    void stop(long now,String why){
        if(!running())return;
        ended=Math.min(start+WINDOW,Math.max(now,start));ending=why;
        maxGap=Math.max(maxGap,ended-(last<0?start:last));
    }
    void step(long now,Engine.Frame f,Engine.Pair pair,boolean locked,boolean stopped){
        if(!running())return;
        if(now<start){stop(start,"时钟变化");return;}
        if(now-start>=WINDOW){stop(now,"检查完成");return;}
        if(locked||f!=null&&f.fresh(now)&&f.moving()){stop(now,"出现行驶或挡位冲突，检查已停止");return;}
        if(f==null||!f.fresh(now)||f.time<start||f.time<=last)return;
        maxGap=Math.max(maxGap,f.time-(last<0?start:last));
        maxAge=Math.max(maxAge,now-f.time);
        last=f.time;frames++;
        if(stopped&&f.parked(now))park++;
        if(f.hasLevel())levels++;
        if(Double.isFinite(f.soc)){if(f.socField==SOC)mainSoc++;else altSoc++;}
        if(f.has(SOC)&&f.has(SOC_ALT)&&Math.abs(f.get(SOC)-f.get(SOC_ALT))>1)differences++;
        if(pair!=null){if(!pair.e.isEmpty())electric++;if(!pair.g.isEmpty())fuel++;if(!pair.liters.isEmpty())volume++;}
        boolean available=f.has(ODO)&&Double.isFinite(f.soc);
        for(int i=0;i<ENERGY.length;i++){
            if(f.has(ENERGY[i]))energySeen[i]++;else available=false;
        }
        if(available)eligible++;
        for(int n=0;n<INCLUDED.length;n++){
            double v=f.get(INCLUDED[n]);
            if(!Double.isFinite(v))continue;
            seen[n]++;routes[n][f.origin(INCLUDED[n]).ordinal()]++;low[n]=Math.min(v,low[n]);high[n]=Math.max(v,high[n]);
        }
    }
    String heading(long now){
        if(start<0)return "仅读取接下来 30 秒内的车况，汇总信号是否稳定";
        long time=(ended<0?now:ended)-start;
        return (running()?"检查中":ending)+"　"+Math.max(0,Math.min(30,time/1000))+" / 30 秒　·　"+
                frames+" 帧　·　P 挡零速 "+park+" 帧";
    }
    String advice(){
        if(start<0)return "";
        if(frames==0)return "没有收到完整样本。请核对长城服务、系统权限和连接诊断。";
        if(park==0)return "未确认 P 挡和零速。检查两路车速及挡位是否有效。";
        if(levels==0)return "没有电量或油量信号，检查主适配服务是否可用。";
        if(maxGap>Engine.TTL)return "出现长时间数据空档，检查服务连接。";
        if(differences>0)return "两路电量读数不一致，请与原车读数核对。";
        if(electric<frames||fuel<frames)return "有续航缺项，可打开计算明细查看电量、油量和能耗依据。";
        return "本段两项续航均有估算。数值精度还需与实测能耗核对。";
    }
    String report(){
        if(!ready())return "";
        StringBuilder out=new StringBuilder("自学习仪表 · 清欢定制 · 驻车读数检查\n");
        out.append(heading(ended)).append('\n').append(advice());
        out.append("\n收到油量或电量 ").append(levels).append(" 帧，纯电有估算 ").append(electric);
        out.append(" 帧，燃油有估算 ").append(fuel).append(" 帧");
        out.append("，可估算剩余升数 ").append(volume).append(" 帧");
        out.append("\n容量学习用的里程、电量、行程油电耗和转速同时可读 ").append(eligible).append('/').append(frames).append(" 帧");
        for(int i=0;i<ENERGY.length;i++)out.append("\n").append(ENERGY[i].label).append("可读 ").append(energySeen[i]).append('/').append(frames);
        out.append("\n仅检查字段是否可读，驻车不会产生纯电区段。");
        out.append("\n最长采样空档 ").append(maxGap).append(" ms，接收时最大帧龄 ").append(maxAge).append(" ms");
        out.append("\n采用主电量 ").append(mainSoc).append(" 帧，备用电量 ").append(altSoc)
            .append(" 帧，未采用 ").append(frames-mainSoc-altSoc).append(" 帧");
        out.append("\n主备电量差超过 1 个百分点 ").append(differences).append(" 帧");
        out.append("\n\n字段　有效帧 / 总帧　原始范围（状态按码值）\n");
        for(int n=0;n<INCLUDED.length;n++){
            Signal field=INCLUDED[n];
            out.append(field.label).append("　").append(seen[n]).append('/').append(frames).append("　");
            if(seen[n]==0)out.append("未获取");
            else{
                out.append(number(low[n]));
                if(high[n]!=low[n])out.append(" 至 ").append(number(high[n]));
                if(!field.unit.isEmpty())out.append(' ').append(field.unit);
                for(Engine.Path path:Engine.Path.ALL){
                    int count=routes[n][path.ordinal()];
                    if(count>0&&path!=Engine.Path.UNKNOWN)out.append("　").append(path.label).append(' ').append(count);
                }
            }
            out.append('\n');
        }
        return out.toString();
    }
}
