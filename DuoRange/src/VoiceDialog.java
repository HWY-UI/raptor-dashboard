package local.menglong.duorange;

import android.app.*;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.widget.*;
import static local.menglong.duorange.Console.*;

/** Explicit recording editor. Live speech never enters this draft. */
final class VoiceDialog extends Dialog {
    private final VoiceControls controls;
    private final VoiceHub hub;
    private final MainActivity a;
    private final int slot;
    private final VoiceBank.Entry original;
    private final Runnable changes=this::refresh;
    private EditText title;
    private TextView status;
    private Button record,preview,save,delete;
    private VoiceBank.Audio draft;
    private boolean writing,finishing,wasPreview;
    private AlertDialog confirm;
    VoiceDialog(VoiceControls controls,int slot){
        super(controls.host,android.R.style.Theme_Material_Dialog_NoActionBar);
        this.controls=controls;this.slot=slot;this.a=controls.host;this.hub=controls.hub;
        original=hub.entries()[slot];setCanceledOnTouchOutside(false);
    }
    @Override protected void onCreate(android.os.Bundle bundle){
        super.onCreate(bundle);
        ScrollView scroll=new ScrollView(a);scroll.setBackgroundColor(a.panel);
        LinearLayout panel=a.box(true);int pad=a.dp(21);panel.setPadding(pad,pad,pad,pad);
        scroll.addView(panel);setContentView(scroll);
        TextView header=a.label(panel,original==null?"录制常用语":"编辑常用语",22,a.text);header.setTypeface(Typeface.DEFAULT_BOLD);
        title=new EditText(a);title.setTextColor(a.text);title.setHintTextColor(a.muted);title.setSingleLine(true);
        title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        title.setHint("给常用语起名");title.setText(original==null?"常用语 "+(slot+1):original.title);
        title.selectAll();title.setSelectAllOnFocus(true);title.setTextSize(18);
        a.add(panel,title,FILL,a.dp(57),0,8);
        status=a.label(panel,"",16,a.accent);status.setGravity(Gravity.CENTER);
        record=a.button(panel,"开始录音",this::capture);
        preview=a.button(panel,"车内试听",()->hub.audition(this,slot,draft));
        a.info(panel,"录制时不会外放，最长 30 秒。试听使用车内媒体通道。点保存后留在本机，取消会放弃此次更改。");
        if(original!=null){
            delete=a.button(panel,"删除常用语",()->{
                if(!a.canEdit()||writing||hub.recording())return;
                hub.stop(this);
                confirm=new AlertDialog.Builder(a).setTitle("删除这条常用语？").setMessage(original.title)
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,b)->write(true)).show();
            });
            delete.setTextColor(a.danger);
        }
        LinearLayout buttons=a.row(panel);
        Button cancel=a.action("取消",a.buttonColor,a.accent,this::dismiss);
        a.add(buttons,cancel,0,a.dp(53),1,0);
        save=a.button(buttons,"保存",()->write(false));a.highlight(save,true);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    @Override public void show(){
        super.show();
        getWindow().setLayout(Math.min(a.dp(534),a.getResources().getDisplayMetrics().widthPixels-a.dp(24)),WRAP);
        hub.listen(changes);refresh();
    }
    private void capture(){
        if(!a.canEdit()||writing||finishing||hub.live())return;
        if(hub.owns(this)&&hub.recording()){
            finishing=true;hub.finishRecording(this);refresh();return;
        }
        if(!controls.requireMic())return;
        hub.record(this,(result,why)->{
            finishing=false;
            if(!isShowing())return;
            if(result!=null)draft=result;
            refresh();if(result==null)status.setText(why);
        });
    }
    private void refresh(){
        if(!isShowing()||record==null)return;
        boolean active=hub.owns(this),recording=active&&hub.recording(),listening=active&&hub.preview();
        boolean voice=original!=null||draft!=null,free=!recording&&!writing&&!hub.live();
        String label=original==null?"点击开始录音":"已保存　"+original.seconds()+" 秒";
        if(draft!=null)label="待保存　"+draft.seconds()+" 秒";
        if(wasPreview&&!active&&!"已停止".equals(hub.status)&&!"播放结束".equals(hub.status))label=hub.status;
        wasPreview=listening;
        status.setText(writing?"正在保存…":finishing?"正在结束录音…":active?hub.status:label);
        LayoutPage.setText(record,recording?"结束录音":voice?"重新录音":"开始录音");
        record.setEnabled(!writing&&!finishing&&!hub.live());
        record.setTextColor(recording?0xffffffff:a.accent);
        record.setBackground(a.ripple(recording?a.danger:a.buttonColor,14));
        LayoutPage.setText(preview,listening?"停止试听":"车内试听");
        preview.setEnabled(free&&voice);preview.setAlpha(preview.isEnabled()?1:.45f);
        save.setEnabled(free&&voice);save.setAlpha(save.isEnabled()?1:.45f);
        title.setEnabled(free);if(delete!=null)delete.setEnabled(free);
    }
    private void write(boolean removing){
        if(!a.canEdit()||writing||hub.recording()||hub.live())return;
        String name=title.getText().toString().trim();
        if(!removing&&!VoiceBank.validTitle(name)){title.setError("请输入 1 至 16 个有效字符");return;}
        if(!removing&&original==null&&draft==null)return;
        hub.stop(this);writing=true;refresh();
        hub.write(slot,name,draft,removing,ok->{
            writing=false;
            if(!isShowing())return;
            if(ok)dismiss();else{refresh();status.setText("操作未完成，原录音仍保留");}
        });
    }
    void interrupt(){finishing=false;hub.stop(this);refresh();}
    @Override public void dismiss(){
        hub.unlisten(changes);hub.stop(this);
        if(confirm!=null)confirm.dismiss();
        draft=null;controls.closed(this);super.dismiss();
    }
}
