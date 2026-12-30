package local.menglong.duorange;

import android.content.*;
import local.menglong.transfer.IssueLog;

/** Restore only a real, previously used display. No activity or transfer service is launched. */
public final class BootReceiver extends BroadcastReceiver {
    static boolean enabled(SharedPreferences p){return p.getBoolean("boot",true);}
    static boolean used(SharedPreferences p){
        return p.getInt("screen",-1)>0&&!p.getString("screenName","").isEmpty()
            &&p.getString("confirmed","").startsWith("digits/3/");
    }
    static String hint(SharedPreferences p){
        if(!enabled(p))return "已关闭开机恢复，仍可手动投射。";
        if(!used(p))return "首次请选好副屏并点一次「开始投射」。以后开机将在后台恢复，中控保留桌面。";
        return "已就绪 · 开机后在后台恢复投射，不打开设置页。停止本次投射不影响下次开机。";
    }
    @Override public void onReceive(Context c,Intent event){
        if(event==null||!Intent.ACTION_BOOT_COMPLETED.equals(event.getAction()))return;
        SharedPreferences p=c.getSharedPreferences(RangeService.PREF,0);
        Profiles.migrate(p);
        boolean screen=enabled(p)&&used(p);
        boolean climate=p.getBoolean("dockBoot",false)&&p.getBoolean("hvac",false)&&android.provider.Settings.canDrawOverlays(c);
        UpdateJob.schedule(c,true);
        if(!screen&&!climate)return;
        try{c.startForegroundService(new Intent(c,RangeService.class).setAction(screen?RangeService.BOOT:RangeService.CLIMATE));}
        catch(RuntimeException blocked){IssueLog.add(c,"开机恢复","启动仪表","系统未允许后台启动，请核对车机自启权限",blocked);}
    }
}
