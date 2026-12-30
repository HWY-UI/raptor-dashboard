package local.menglong.duorange;

import android.app.*;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import static local.menglong.duorange.Console.*;

/** Independent, optional power labels. Candidate channels require explicit validation on this car. */
final class PowerPanel extends Dialog {
    private final MainActivity a;
    private final int profile;
    private int approved;
    private final Console.SwitchRow[] enabled=new Console.SwitchRow[Positions.FIXED];
    private final TextView[] values=new TextView[Positions.FIXED];
    private TextView note;
    private Console.SwitchRow read,verified;
    private Button apply;
    private Engine.Frame last;
    private Powertrain.Batch extra;
    private Engine.Pair previous;
    private boolean wasFresh;
    private String pref(String name){return Profiles.key(profile,name);}
    PowerPanel(MainActivity activity){
        super(activity,android.R.style.Theme_Material_Dialog_NoActionBar);a=activity;profile=Profiles.current(a.pref);
        ScrollView scroll=new ScrollView(a);LinearLayout body=a.column();scroll.addView(body);setContentView(scroll);
        int pad=a.dp(20);body.setPadding(pad,pad,pad,pad);body.setBackground(a.shape(a.panel,24));
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        LinearLayout title=a.row(body);
        TextView name=a.add(title,a.line("动力读数与投射",21,a.text),0,WRAP,1,0);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        a.add(title,a.action("取消",a.buttonColor,a.accent,this::dismiss),WRAP,a.dp(46),0,0);
        apply=a.add(title,a.action("应用",a.selected,a.onSelected,this::commit),WRAP,a.dp(46),0,0);
        ((LinearLayout.LayoutParams)apply.getLayoutParams()).leftMargin=a.dp(10);
        a.info(body,"打开要投射的项目。动力读数失效会单独隐藏，负号表示信号原有方向。选中项目可在数字布局中分别拖动、缩放。");
        LinearLayout[] panes=a.columns(body,.5f);LinearLayout left=panes[0],right=panes[1];
        a.heading(left,"动力项目");
        for(int slot=Positions.BASE;slot<Positions.FIXED;slot++)row(left,slot,Powertrain.LABEL[slot-Positions.BASE]);
        a.heading(right,"原有数字");row(right,0,"纯电续航");row(right,1,"燃油续航");row(right,2,"剩余油量");
        a.heading(right,"本车信号来源");
        read=mark(right,"试读扩展功率与分轴信号",a.flag(pref("driveRead"),false));
        note=a.info(right,"正在检查读数");
        approved=a.value(pref("driveApproved"),0)&511;
        verified=mark(right,"已核对扩展字段及单位，允许投射",read.isChecked()&&approved!=0&&a.flag(pref("driveVerified"),false));
        verified.setEnabled(read.isChecked());
        read.setOnClickListener(v->{
            if(!editable())return;read.toggle();
            if(!read.isChecked())verified.setChecked(false);
            verified.setEnabled(read.isChecked());
            saveChoices();
        });
        verified.setOnClickListener(v->{
            if(!editable()||!verified.isEnabled())return;verified.toggle();
            if(!verified.isChecked()){saveChoices();return;}
            verified.setChecked(false);
            Powertrain.Batch snapshot=snapshot();
            if(snapshot==null||!snapshot.anyExtra()){a.toast("尚无有效扩展读数，请先试读并核对");return;}
            StringBuilder content=new StringBuilder("请逐项核对轴端、读数和单位。只允许本次已核对的项目参与投射。");
            for(int i=0;i<snapshot.sample.length;i++)if(Double.isFinite(snapshot.sample[i]))
                content.append("\n").append(Powertrain.SIGNAL_NAMES[i]).append("　").append(Signal.number(snapshot.sample[i]))
                    .append(" ").append(Powertrain.unit(i));
            a.confirm("确认扩展数据来源",content.toString(),"已核对",()->{
                Powertrain.Batch current=snapshot();
                if(editable()&&read.isChecked()&&current!=null&&current.anyExtra()&&Arrays.equals(current.keys,snapshot.keys)){
                    approved=snapshot.validMask()&current.validMask();
                    if((approved&~1)==0){a.toast("未保留可核对的扩展项，请重新试读");return;}
                    verified.setChecked(true);saveChoices();
                }else a.toast("试读结果已变化，请重新核对");
            });
        });
        a.button(right,"查看来源与试读结果",this::report);
        a.button(right,"设置本车字段标识",this::mapping);
        a.info(right,"原版把 motor_speed 标为前电机转速，请与原车核对。未分轴功率不分摊给前后电机。标 ≈ 的轴功率由同批转速与扭矩计算。");
        a.info(right,"试读开关和字段设置立即生效，取消仅撤销本次投射选择。");
        a.info(right,"扭矩单位为 N·m，表示发动机或电机轴端。未取得独立的轮边扭矩信号，不推算各轮扭矩。");
        setOnDismissListener(d->{
            if(a.powerPanel==this)a.powerPanel=null;
            if(a.srv!=null)a.srv.previewDrive(a.page==PAGE_LAYOUT?a.layout.pos.demand():0,false);
        });
    }
    private boolean editable(){return isShowing()&&profile==Profiles.current(a.pref)&&a.canAdjust();}
    private Console.SwitchRow mark(LinearLayout parent,String label,boolean selected){
        return a.switchRow(parent,label,selected);
    }
    private void row(LinearLayout pane,int slot,String label){
        Console.SwitchRow choice=a.switchRow(pane,label,a.layout.pos.shown(slot));
        choice.setTag("power-toggle-"+slot);enabled[slot]=choice;
        values[slot]=choice.detail();values[slot].setTag("power-value-"+slot);
        choice.setOnClickListener(v->{if(editable())choice.toggle();});
    }
    private Powertrain.Batch snapshot(){return a.srv==null?null:a.srv.driveBatch(SystemClock.elapsedRealtime());}
    private void saveChoices(){
        if(!read.isChecked()||!verified.isChecked())approved=0;
        a.pref.edit().putInt(pref("driveApproved"),approved).putBoolean(pref("driveRead"),read.isChecked())
            .putBoolean(pref("driveVerified"),read.isChecked()&&verified.isChecked()).remove("confirmed").apply();
        if(a.srv!=null)a.srv.loadDriveOptions();
        last=null;refresh();
    }
    private void commit(){
        if(!editable())return;
        int mask=0;
        for(int i=0;i<enabled.length;i++)if(enabled[i].isChecked())mask|=1<<i;
        if(mask==0&&a.layout.pos.count==0){a.toast("至少打开一个项目");return;}
        if(!a.layout.selectMetrics(mask))return;
        dismiss();a.showPage(PAGE_LAYOUT);
        if(!verified.isChecked()&&((mask>>Positions.BASE)&(Powertrain.OPTIONAL&~(1<<Powertrain.FRONT_RPM)))!=0)
            a.toast("已保存选择。未经核对或缺失的扩展读数会留空。");
    }
    void refresh(){
        if(!isShowing())return;
        RangeService service=a.srv;
        if(profile!=Profiles.current(a.pref)||service!=null&&service.moving()){dismiss();return;}
        if(service!=null)service.previewDrive(a.layout.pos.demand(),true);
        long now=SystemClock.elapsedRealtime();
        Engine.Frame frame=service==null?null:service.raw;
        Powertrain.Batch batch=snapshot();
        String status=service==null?"等待读车服务":service.driveNote(now);
        boolean newFields=batch!=null&&(batch.validMask()&~approved)!=0;
        LayoutPage.setText(note,!read.isChecked()?"扩展试读已关闭":!verified.isChecked()?status+" · 待核对，不参与投射":
            newFields?"发现新字段，关闭后重新确认才能显示新项":"已核对 "+Integer.bitCount(approved)+" 项 · "+status);
        boolean fresh=frame!=null&&frame.fresh(now)&&now-frame.time<=Powertrain.TTL;
        Engine.Pair pair=service==null?Engine.NONE:service.live;
        if(frame==last&&extra==batch&&previous==pair&&fresh==wasFresh)return;
        last=frame;extra=batch;previous=pair;wasFresh=fresh;
        for(int i=0;i<values.length;i++){
            String value;
            if(i<Positions.BASE)value=pair.value(i).isEmpty()?"—":i==2?pair.value(i):pair.value(i)+" km";
            else{
                int metric=i-Positions.BASE;Powertrain.Meter m=Powertrain.read(metric,frame,batch,now,read.isChecked());
                value=m==null?"—":m.show(metric);
            }
            LayoutPage.setText(values[i],value);
        }
    }
    private void report(){
        StringBuilder out=new StringBuilder("功率和转速 · 当前读数\n");
        long now=SystemClock.elapsedRealtime();Powertrain.Batch batch=snapshot();
        for(int i=0;i<Powertrain.COUNT;i++){
            Powertrain.Meter value=Powertrain.read(i,last,batch,now,read.isChecked());
            out.append('\n').append(Powertrain.LABEL[i]).append("　").append(value==null?"未获取":value.show(i))
                .append('\n').append(value==null?"无新鲜、可核对的来源":value.source).append('\n');
        }
        out.append("\n扩展字段仅是待核对的候选标识\n");
        String[] keys=keys();
        for(int i=0;i<keys.length;i++){
            out.append("\n").append(keys[i]).append("\n").append(Powertrain.SIGNAL_NAMES[i]).append("　")
                .append(batch!=null&&Double.isFinite(batch.sample[i])?Signal.number(batch.sample[i])+" "+Powertrain.unit(i):"未获取").append('\n');
        }
        out.append("\n机械功率 kW = 扭矩 N·m × 转速 rpm × π ÷ 30000。数据不同批或缺失时不计算。");
        new AlertDialog.Builder(a).setTitle("来源与试读结果").setMessage(out.toString()).setPositiveButton("关闭",null)
            .setNeutralButton("复制",(d,w)->a.copy("动力读数",out.toString())).show();
    }
    private String[] keys(){
        try{return Powertrain.keys(a.pref.getString(pref("driveFields"),""));}
        catch(IllegalArgumentException invalid){return Powertrain.KEYS.clone();}
    }
    private void mapping(){
        ScrollView view=new ScrollView(a);LinearLayout body=a.column();view.addView(body);body.setBackgroundColor(a.panel);
        int gap=a.dp(16);body.setPadding(gap,gap,gap,gap);
        a.info(body,"仅填写车机已授权的车况信号。单位按每项标注。改动后需重新核对，设置不会改变原 99 项主清单。");
        String[] names=keys();EditText[] inputs=new EditText[names.length];
        for(int i=0;i<names.length;i++){
            a.label(body,Powertrain.SIGNAL_NAMES[i]+" · "+Powertrain.unit(i),15,a.secondary);
            EditText field=new EditText(a);field.setSingleLine(true);field.setTextSize(15);
            field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            field.setText(names[i]);field.setTextColor(a.text);
            inputs[i]=a.add(body,field,FILL,WRAP,0,6);
        }
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("本车扩展标识").setView(view)
            .setPositiveButton("保存",null).setNeutralButton("恢复候选",null).setNegativeButton("取消",null).show();
        dialog.getButton(-3).setOnClickListener(v->{for(int i=0;i<inputs.length;i++)inputs[i].setText(Powertrain.KEYS[i]);});
        dialog.getButton(-1).setOnClickListener(v->{
            if(!editable())return;
            for(int i=0;i<inputs.length;i++)names[i]=inputs[i].getText().toString().trim();
            String config=String.join("\n",names);
            try{Powertrain.keys(config);}catch(IllegalArgumentException err){a.toast(err.getMessage());return;}
            a.pref.edit().putString(pref("driveFields"),config).apply();
            verified.setChecked(false);saveChoices();dialog.dismiss();
        });
    }
}
