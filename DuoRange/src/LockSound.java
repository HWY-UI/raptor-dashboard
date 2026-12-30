package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import local.menglong.transfer.IssueLog;

/** Trigger only a fresh unlocked-to-locked edge. Unknown states must establish a new baseline. */
final class LockSound {
    static final String LAST="lock.last",STAMP="lock.at",LABEL="lock.source";
    private long previousTime=-1,lastPlayed=-1;
    private boolean unlocked;
    void reset(){unlocked=false;previousTime=-1;}
    boolean edge(Engine.Frame f,long now){
        if(f==null||!f.fresh(now)||now-f.time>2000||f.pluginPending||f.conflict){reset();return false;}
        double state=f.get(Signal.LOCK);
        if(state!=0&&state!=1){reset();return false;}
        if(previousTime==f.time)return false;
        boolean play=previousTime>=0&&unlocked&&state==1&&f.time>previousTime&&f.time-previousTime<=4000;
        previousTime=f.time;unlocked=state==0;
        if(!play||lastPlayed>=0&&now-lastPlayed<8000)return false;
        lastPlayed=now;return true;
    }
    static void result(Context c,SharedPreferences p,String reason,boolean fail){
        p.edit().putLong(STAMP,System.currentTimeMillis()).putString(LAST,reason).apply();
        if(fail)IssueLog.add(c,"锁车音效","自动提示",reason);
    }
    static String name(Context a,SharedPreferences p){
        if(!LocalFiles.local(a,"soundlock").isFile())return "内置音效";
        String note=p.getString(LABEL,"已导入音效");
        return note==null||note.isEmpty()?"已导入音效":note;
    }
    static String report(MainActivity a){
        SharedPreferences p=a.pref;Engine.Frame f=a.srv==null?null:a.srv.raw;
        long at=p.getLong(STAMP,0),now=SystemClock.elapsedRealtime();
        String recent=at<=0?"尚未记录到自动锁车音":
            new SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(at))+"　"+p.getString(LAST,"");
        String lock=f!=null&&f.fresh(now)&&now-f.time<=2000&&f.has(Signal.LOCK)?f.describe(Signal.LOCK,false):"暂无新鲜信号";
        return "锁车提示　"+(p.getBoolean("outsidelock",false)?"开":"关")+
            "　·　自动总开关　"+(p.getBoolean("exterior",false)?"开":"关")+
            "\n文件　"+name(a,p)+"\n车外音量　"+p.getInt("outVolume",15)+"%"+
            "\n门锁　"+lock+"\n车外路由　"+(SoundPlayer.route(a,p)==null?"请先选择并确认车外扬声器":"已选设备可用")+
            "\n最近一次　"+recent;
    }
    static void show(MainActivity a){
        if(!a.canEdit())return;
        LinearLayout root=a.column();int pad=a.dp(16);root.setPadding(pad,pad,pad,pad);
        root.setBackgroundColor(a.panel);ScrollView sc=new ScrollView(a);sc.addView(root);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("锁车自定义音效").setView(sc)
            .setPositiveButton("完成",null).create();
        a.label(root,name(a,a.pref),18,a.text);
        LinearLayout actions=a.row(root);
        a.highlight(a.button(actions,"选择音频",()->{d.dismiss();a.files.pick("soundlock","audio/*");}),true);
        a.button(actions,"车内试听",()->{if(a.srv!=null)a.srv.audio.testOutside("lock",true);});
        a.button(actions,"停止试听",()->{if(a.srv!=null)a.srv.audio.stopPreview();});
        a.button(root,"选用已录常用语",()->select(a,d));
        Button reset=a.button(root,"恢复内置",()->a.confirm("恢复内置锁车提示？","只移除本应用中的锁车音副本，保留原文件和常用语。","恢复",()->{
            File local=LocalFiles.local(a,"soundlock");
            if(local.exists()&&!local.delete()){a.toast("无法移除已导入的副本");return;}
            a.pref.edit().remove(LABEL).apply();if(a.srv!=null)a.srv.audio.stopPreview();
            d.dismiss();a.reload();a.toast("已恢复内置锁车音");
        }));
        reset.setEnabled(LocalFiles.local(a,"soundlock").isFile());reset.setAlpha(reset.isEnabled()?1f:.45f);
        a.heading(root,"锁车时播放");
        Console.SwitchRow master=a.switchRow(root,"自动提示总开关",a.flag("exterior",false));
        master.setOnClickListener(v->{
            if(!a.canEdit())return;
            boolean enable=!a.flag("exterior",false);
            if(enable&&SoundPlayer.route(a,a.pref)==null){
                a.alert("未选定车外扬声器","请在「车辆外放 → 车外扬声器」先试听并确认外放设备。本机不使用车内扬声器代替自动外放。");return;
            }
            a.change("exterior",enable);master.setChecked(enable);
            if(enable&&a.srv!=null){a.srv.keep();a.notifications();}
        });
        Console.SwitchRow lock=a.switchRow(root,"锁车提示",a.flag("outsidelock",false));
        lock.setOnClickListener(v->{
            if(!a.canEdit())return;
            boolean enable=!a.flag("outsidelock",false);
            a.change("outsidelock",enable);lock.setChecked(enable);
        });
        a.slider(root,"outVolume","车外提示音量（%）",15,1,60);
        a.button(root,"查看锁车诊断",()->a.alert("锁车诊断",report(a)));
        a.info(root,"支持 16 MiB、60 秒内的本地音频。仅在后台服务运行、P 挡静止、已解锁变为上锁且路由核对通过时自动播放一次。首次连接、重连后已上锁和重复上报不播。");
        d.setOnDismissListener(dialog->{if(a.srv!=null)a.srv.audio.stopPreview();if(a.page==Console.PAGE_EXTERIOR&&!a.isFinishing()&&!a.isDestroyed())a.refresh();});
        d.show();
    }
    private static void select(MainActivity a,AlertDialog panel){
        VoiceBank.Entry[] clips=VoiceHub.get(a).entries();ArrayList<String> labels=new ArrayList<>();ArrayList<VoiceBank.Entry> choices=new ArrayList<>();
        for(VoiceBank.Entry clip:clips)if(clip!=null){labels.add(clip.title);choices.add(clip);}
        if(labels.isEmpty()){a.toast("请先录制并保存一条常用语");return;}
        a.options("选择常用语",labels.toArray(new String[0]),-1,i->{
            VoiceBank.Entry clip=choices.get(i);
            a.confirm("使用「"+clip.title+"」作为锁车提示？","会替换当前锁车音副本，原录音保留。","使用",()->{
                panel.dismiss();a.files.useLockClip(clip);
            });
        });
    }
}
