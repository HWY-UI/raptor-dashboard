package local.menglong.duorange;

import android.os.*;
import android.provider.Settings;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;
import local.menglong.transfer.IssueLog;

/** On-demand, read-only snapshot. Never starts collection or enables optional signals. */
final class DiagnosticReport {
    static final String HEADER="猛龙仪表盘 · 诊断报告\n";
    static final int MAX_BYTES=40000;
    private static final Pattern REDACT=Pattern.compile(
        "(?i)(?:https?://\\S+|[\\w.+-]+@[\\w.-]+|\\b[\\w-]{17,}\\b|\\d{6,}|(?:\\d{1,3}\\.){3}\\d{1,3}|(?:token|pin|password|code|bearer)\\s*[=: ]\\s*\\S+)");
    private DiagnosticReport(){}
    private static String mainState(Engine.Frame f,Signal signal,long now,boolean denied){
        if(f!=null&&(!f.fresh(now)||signal==Signal.RPM&&now-f.time>Powertrain.TTL))return "过期";
        if(f!=null&&f.has(signal))return "已读 · "+f.via(signal);
        return denied?"读取受限":"无有效返回";
    }
    private static String extension(Powertrain.Batch batch,int i,int confirmed,boolean read,long now){
        if(!read)return "试读未开启";
        if(batch==null)return "暂无有效批次";
        if(!batch.fresh(now))return "过期";
        if(!Double.isFinite(batch.sample[i]))return "无有效返回";
        return (confirmed&(1<<i))==0?"已读 · 待核对单位":"已读 · 已核对";
    }
    private static String choice(Positions p,String id){
        return p!=null&&WidgetBinding.index(p,id)>=0?"已选":"未选";
    }
    static String status(Engine.Frame f,Positions p,Powertrain.Batch batch,boolean read,int confirmed,
                         long now,boolean denied){
        StringBuilder b=new StringBuilder("投射排查 · 仅记录可用性，不含原始数值");
        for(Signal signal:new Signal[]{Signal.SLOPE,Signal.ALT,Signal.RPM,Signal.ORIG_E}){
            b.append('\n').append(signal.label).append("　").append(mainState(f,signal,now,denied))
                .append("　").append(choice(p,"main."+signal.name()));
            if(signal==Signal.RPM)b.append("（自选） / ").append(choice(p,"fixed.3")).append("（固定）");
        }
        for(int i=0;i<3;i++)b.append('\n').append(Powertrain.SIGNAL_NAMES[i]).append("（扩展）　")
            .append(extension(batch,i,confirmed,read,now)).append("　").append(choice(p,"axle."+i));
        Powertrain.Meter meter=Powertrain.read(Powertrain.ENGINE_KW,f,
            batch==null?null:batch.approved(confirmed),now,read&&confirmed!=0);
        b.append("\n发动机功率（固定）　").append(choice(p,"fixed.4")).append("　")
           .append(meter==null?"无可投射读数":meter.estimated?"同批转速与扭矩推算":"直接读数");
        b.append("\n发动机轴功率（推算）　").append(choice(p,"estimate.3"));
        return b.toString();
    }
    static String fields(MainActivity a){
        RangeService s=a.srv;long now=SystemClock.elapsedRealtime();
        Positions p=s!=null&&s.active&&!s.trial?s.layout:a.layout.pos;
        boolean read=a.pref.getBoolean(Profiles.key(a.pref,"driveRead"),false);
        return status(s==null?null:s.raw,p,s==null?null:s.driveBatch(now),read,
            s==null?0:s.confirmedDrive(),now,s!=null&&s.inputStatus(false)==ReadingBoard.DENIED);
    }
    static String create(MainActivity a){
        String version="未知";
        try{version=a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}
        catch(Exception ignored){}
        RangeService s=a.srv;
        StringBuilder b=new StringBuilder(HEADER).append("版本 ").append(version)
            .append(" · Android API ").append(Build.VERSION.SDK_INT)
            .append("\n读车　").append(s==null?"服务未连接":s.raw==null?"等待车况":
                s.raw.fresh(SystemClock.elapsedRealtime())?"有新鲜数据":"数据过期")
            .append("\n投射　").append(s==null?"未运行":s.trial?"试投":s.active?"运行中":s.waitingForScreen()?"等待恢复":"已停止")
            .append(" · ").append(a.layout.overlay?"悬浮窗":"副屏窗口")
            .append("\n开机恢复　").append(!BootReceiver.enabled(a.pref)?"已关闭":BootReceiver.used(a.pref)?"就绪":"待正式投射")
            .append("\n悬浮窗权限　").append(Settings.canDrawOverlays(a)?"已允许":"未允许")
            .append("\n\n").append(fields(a));
        if(s!=null)b.append("\n扩展状态　").append(s.driveNote(SystemClock.elapsedRealtime()));
        b.append("\n\n最近错误 · 最多 20 条\n");
        String[] logs=IssueLog.report(a).split("\n\n",22);
        for(int i=1;i<logs.length&&i<=20;i++){
            String line=REDACT.matcher(logs[i].replaceAll("[\\p{Cf}\\p{Cc}&&[^\\n]]"," ")).replaceAll("[隐藏]");
            if(b.length()+line.length()+2>12000)break;
            b.append(line).append("\n\n");
        }
        return b.toString().trim();
    }
}
