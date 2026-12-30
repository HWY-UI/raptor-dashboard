package local.menglong.duorange;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import static local.menglong.duorange.Console.*;

/** Live speech and saved phrase playback are manual actions, never drive-lock edits. */
final class VoiceControls {
    private static final int MIC=13;
    final MainActivity host;
    final VoiceHub hub;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AudioManager audio;
    private Button hold;
    private Console.SwitchRow floating;
    private TextView state,device;
    private LinearLayout clips;
    private VoiceDialog editing;
    private boolean visible,waitingOverlay,waitingSettings,waitingMic,resumed,monitoring;
    private int revision=-1;
    private final Runnable changes=this::update;
    private final AudioDeviceCallback devices=new AudioDeviceCallback(){
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added){updateDevice();}
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] lost){updateDevice();}
    };
    VoiceControls(MainActivity a){
        host=a;hub=VoiceHub.get(a);audio=a.getSystemService(AudioManager.class);
    }
    void show(LinearLayout left,LinearLayout right){
        MainActivity a=host;
        visible=true;revision=-1;
        a.heading(left,"车外喊话");
        LinearLayout live=a.card(left);int pad=a.dp(15);live.setPadding(pad,pad,pad,a.dp(10));
        hold=a.action("按住喊话",a.selected,Color.WHITE,()->a.toast("按住说话，松开停止"));
        hold.setTypeface(Typeface.DEFAULT_BOLD);hold.setTextSize(a.narrow?20:23);
        int rid=a.getResources().getIdentifier("microphone","drawable",a.getPackageName());
        if(rid!=0){
            android.graphics.drawable.Drawable glyph=a.getDrawable(rid);
            int edge=a.dp(43);glyph.setBounds(0,0,edge,edge);
            hold.setCompoundDrawables(null,glyph,null,null);hold.setCompoundDrawablePadding(a.dp(5));
        }
        a.add(live,hold,FILL,a.dp(112),0,8);
        new VoiceHold(hold,this::press,()->hub.release(this));
        state=a.label(live,"",15,a.secondary);state.setGravity(Gravity.CENTER);
        a.label(live,"所有挡位可用，单次最多 30 秒。松开或滑出即停，不保存临时喊话。",14,a.secondary);
        device=a.selector(left,"车外扬声器","正在检查",this::chooseDevice);
        LinearLayout ops=a.row(left);
        a.button(ops,"输出诊断",this::audioReport);a.button(ops,"错误日志",a::issues);
        floating=a.switchRow(left,"喊话悬浮键",TalkService.running());
        floating.setOnClickListener(v->toggle());
        a.info(left,"在桌面或导航上按住说话，点「常用语」快速播放。首次开启请在中控授权麦克风和悬浮窗。");
        a.heading(right,"常用语");
        clips=a.add(right,a.box(true),FILL,WRAP,0,6);
        a.info(right,"点名称向车外播放，再点停止。编辑可重录、改名、车内试听或删除。最多 6 条，每条最长 30 秒。");
        hub.listen(changes);
        if(audio!=null)try{audio.registerAudioDeviceCallback(devices,main);monitoring=true;}catch(RuntimeException unavailable){}
        updateDevice();update();
    }
    private boolean press(){
        if(!visible||!resumed||editing!=null||hub.writing())return false;
        if(SoundPlayer.manualRoute(host,host.pref)==null){
            local.menglong.transfer.IssueLog.add(host,"车外喊话","路由不可用",SpeakerRoutes.summary(host));
            hub.message("请点车外扬声器选择设备，或查看输出诊断");return false;
        }
        if(!requireMic())return false;
        return hub.press(this);
    }
    boolean requireMic(){
        if(TalkService.microphone(host))return true;
        if(!resumed||waitingMic)return false;
        waitingMic=true;
        try{host.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);}
        catch(RuntimeException blocked){waitingMic=waitingOverlay=false;host.toast("系统不允许申请麦克风权限");}
        return false;
    }
    void micResult(){
        waitingMic=false;
        if(!TalkService.microphone(host)){
            local.menglong.transfer.IssueLog.add(host,"车外喊话","授权","未授予麦克风权限");
            waitingSettings=waitingOverlay=false;hub.message("麦克风未授权，可在应用权限设置中开启");
            host.toast("麦克风未授权");return;
        }
        if(waitingOverlay)main.post(this::resumeOverlay);
        else host.toast("已授权，请重新按住喊话或点开始录音");
    }
    private void toggle(){
        if(TalkService.running()||host.flag(TalkService.ENABLED,false)){
            waitingOverlay=false;TalkService.disable(host);update();return;
        }
        if(!resumed)return;
        waitingOverlay=true;
        if(!requireMic())return;
        requestOverlay();
    }
    private void requestOverlay(){
        if(!Settings.canDrawOverlays(host)){
            if(!host.canEdit()){waitingOverlay=false;return;}
            try{
                waitingSettings=true;host.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"+host.getPackageName())));
            }catch(RuntimeException denied){
                waitingOverlay=false;host.toast("系统未开放悬浮窗授权入口");
            }
            return;
        }
        waitingSettings=waitingOverlay=false;TalkService.enable(host);
        try{host.notifications();}catch(RuntimeException ignored){}
    }
    void resume(){
        resumed=true;
        if(!visible&&host.page==PAGE_EXTERIOR)host.reload();
        if(waitingOverlay&&!waitingMic)resumeOverlay();
        else if(host.flag(TalkService.ENABLED,false)&&!TalkService.running()){
            if(TalkService.authorized(host))TalkService.enable(host);
            else host.pref.edit().remove(TalkService.ENABLED).apply();
        }
        update();
    }
    private void resumeOverlay(){
        if(!waitingOverlay||!resumed||waitingMic)return;
        if(!TalkService.microphone(host)){waitingOverlay=false;return;}
        if(!Settings.canDrawOverlays(host)){
            if(!waitingSettings){requestOverlay();return;}
            waitingSettings=waitingOverlay=false;hub.message("需要允许悬浮窗，请重新开启喊话键");return;
        }
        requestOverlay();
    }
    void pause(){
        resumed=false;hub.stop(this);
        if(editing!=null)editing.interrupt();
    }
    void leave(){
        if(!visible)return;
        visible=false;hub.unlisten(changes);
        if(monitoring&&audio!=null)try{audio.unregisterAudioDeviceCallback(devices);}catch(RuntimeException ignored){}
        monitoring=false;hub.stop(this);
        if(editing!=null)editing.dismiss();
        state=device=null;hold=null;floating=null;clips=null;
    }
    void destroy(){leave();main.removeCallbacksAndMessages(null);}
    void driving(){if(editing!=null)editing.dismiss();if(hub.testing())hub.stop(this);}
    void closed(VoiceDialog editor){if(editing==editor)editing=null;}
    private void audioReport(){
        String summary=SpeakerRoutes.summary(host);
        local.menglong.transfer.IssueLog.add(host,"车外音频","输出诊断",summary);
        host.alert("输出诊断",SpeakerRoutes.explain(host));
    }
    private void chooseDevice(){
        ArrayList<AudioDeviceInfo> choices=new ArrayList<>();
        for(AudioDeviceInfo d:SpeakerRoutes.all(host))if(SpeakerRoutes.candidate(d))choices.add(d);
        if(choices.isEmpty()){audioReport();return;}
        String[] labels=new String[choices.size()+1];labels[0]="恢复自动识别（仅明确标明车外的单一路由）";
        for(int i=0;i<choices.size();i++){
            AudioDeviceInfo d=choices.get(i);
            labels[i+1]="#"+d.getId()+" · "+SpeakerRoutes.type(d)+" · "+SpeakerRoutes.label(d)+
                (SpeakerRoutes.identifiable(d)?"　车外":"　待试听");
        }
        host.options("选择车外扬声器",labels,-1,i->{
            if(hub.busy()){host.toast("请先停止当前语音");return;}
            if(i==0){
                host.pref.edit().remove("outsideDevice").apply();updateDevice();hub.message("已恢复自动识别");return;
            }
            AudioDeviceInfo selected=choices.get(i-1);
            host.confirm("低音量测试","仅在停车后测试。先静音核对通路，然后播放半秒短音，不会使用麦克风。若从车内发声，请勿选用。","测试这一路",()->{
                if(!resumed||!visible||!host.canEdit())return;
                hub.probe(this,selected,(ok,why)->{
                    if(!resumed||!visible||!host.canEdit())return;
                    if(!ok){host.alert("未接通",why);return;}
                    host.confirm("请核对实际声音","只有确认声音从车外扬声器或专用扩音器传出时，才保存该设备。车内响或没有声音请取消。","确认车外发声",()->{
                        if(!visible||!host.canEdit())return;
                        String saved=SpeakerRoutes.key(selected);int matches=0;
                        boolean same=false;
                        for(AudioDeviceInfo d:SpeakerRoutes.all(host))if(SpeakerRoutes.candidate(d)&&saved.equals(SpeakerRoutes.key(d))){
                            matches++;same|=SpeakerRoutes.same(selected,d);
                        }
                        if(!same||matches!=1){host.toast("设备有变化或标识重复，请重新测试");return;}
                        host.pref.edit().putString("outsideDevice",saved).apply();updateDevice();
                        hub.message(SpeakerRoutes.address(selected).isEmpty()?"本次进程内已确认，重新启动后请再次核对":"已保存实测车外设备");
                    });
                });
            });
        });
    }
    private void updateDevice(){
        if(!visible||device==null)return;
        String key=host.pref.getString("outsideDevice","");
        AudioDeviceInfo route=SoundPlayer.manualRoute(host,host.pref);
        int options=0;
        if(route==null)for(AudioDeviceInfo d:SpeakerRoutes.all(host))if(SpeakerRoutes.candidate(d))options++;
        if(route==null&&options==0)local.menglong.transfer.IssueLog.add(host,"车外音频","没有可用输出",SpeakerRoutes.summary(host));
        String label=route==null?(options==0?"没有可用通道 · 查看诊断":options+" 路候选 · 点此核对"):
            (key.isEmpty()?"自动 · ":"已选 · ")+SpeakerRoutes.label(route);
        LayoutPage.setText(device,label);
        if(route==null&&(hub.live()||hub.phraseActive())){
            hub.stop();hub.message("外放设备已断开，已停止");
            local.menglong.transfer.IssueLog.add(host,"车外喊话","掉线",SpeakerRoutes.summary(host));
        }
    }
    private void update(){
        if(!visible||state==null)return;
        MainActivity a=host;boolean live=hub.live();
        floating.setChecked(TalkService.running());
        String label=live?"松开停止":"按住喊话";
        if(!label.contentEquals(hold.getText())){
            hold.setText(label);hold.setBackground(a.ripple(live?a.danger:a.selected,14));
        }
        LayoutPage.setText(state,hub.status);
        if(revision!=hub.revision){
            revision=hub.revision;
            clips.removeAllViews();int free=-1;VoiceBank.Entry[] all=hub.entries();
            for(int i=0;i<VoiceBank.SLOTS;i++){
                final int slot=i;VoiceBank.Entry clip=all[i];
                if(clip==null){if(free<0)free=i;continue;}
                LinearLayout row=a.row(clips);
                Button send=a.action("",a.surface,a.text,()->{
                    if(resumed&&visible)hub.quick(this,slot);
                });
                send.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);send.setFilterTouchesWhenObscured(true);
                a.add(row,send,0,a.dp(58),1,0);send.setTag("phrase-"+slot);
                Button edit=a.button(row,"编辑",()->open(slot));
                LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(a.dp(68),a.dp(58));ep.leftMargin=a.dp(7);
                edit.setLayoutParams(ep);
            }
            if(free>=0){
                int slot=free;
                a.highlight(a.button(clips,"录制常用语",()->open(slot)),true);
            }
        }
        for(VoiceBank.Entry entry:hub.entries()){
            if(entry==null)continue;
            Button send=clips.findViewWithTag("phrase-"+entry.slot);
            if(send==null)continue;
            boolean playing=hub.playing(entry.slot);
            LayoutPage.setText(send,(playing?"■ 停止　":"▶　")+entry.title+"　·　"+entry.seconds()+" 秒");
            send.setTextColor(playing?a.danger:a.accent);
            send.setContentDescription((playing?"停止播放":"车外播放")+entry.title);
        }
    }
    private void open(int slot){
        if(!host.canEdit()||hub.writing()||hub.recording()||hub.live()||editing!=null)return;
        if(!resumed)return;
        hub.stop();editing=new VoiceDialog(this,slot);editing.show();
    }
}
