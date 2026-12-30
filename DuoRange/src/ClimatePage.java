package local.menglong.duorange;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.*;
import static local.menglong.duorange.Console.*;

/** Settings for the application overlays only. No vehicle controls. */
final class ClimatePage {
    private final MainActivity a;
    private final LinearLayout body;
    ClimatePage(MainActivity host,LinearLayout b){a=host;body=b;}
    private String diagnostics(){
        return (Settings.canDrawOverlays(a)?"中控悬浮窗权限已授予":"尚未授予中控悬浮窗权限")+
            "\n"+(a.srv==null?"等待读车服务":a.srv.dock.status()+"\n"+a.srv.cabinStatus());
    }
    private void expand(){
        if(a.srv==null){a.toast("请等待读车服务");return;}
        a.floating("hvac",true);
    }
    private void actual(){a.openPackage("com.gwm.app.hvac","原车空调");}
    private void fold(){
        if(a.srv!=null){a.srv.dock.collapse();a.refresh();}
    }
    private void preview(){
        FrameLayout box=a.add(body,new FrameLayout(a),FILL,WRAP,0,8);
        box.setBackground(a.shape(a.surface,18));
        int inset=a.dp(12);box.setPadding(inset,inset,inset,inset);
        ClimateBar bar=new ClimateBar(a,a.pref);
        box.addView(bar,new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.CENTER));
        final int[] width={-1};
        a.watch(()->{
            Engine.Frame f=a.srv==null?null:a.srv.raw;
            boolean resize=bar.refresh(f!=null&&f.fresh(SystemClock.elapsedRealtime())?f:null,a.srv==null?null:a.srv.cabin(),false);
            int size=a.value("dockWidth",100);
            if(resize||width[0]!=size){width[0]=size;bar.requestLayout();}
        });
    }
    private void fields(){
        int[] pending={ClimateBar.mask(a.pref)};
        ScrollView sc=new ScrollView(a);
        LinearLayout list=a.column();sc.addView(list);
        list.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(6));
        for(int i=0;i<ClimateBar.NAMES.length;i++){
            final int bit=1<<i;
            Console.SwitchRow selection=a.switchRow(list,ClimateBar.NAMES[i],(pending[0]&bit)!=0);
            selection.setTag("climate-field-"+i);
            selection.setOnClickListener(v->{
                if(!a.canEdit())return;
                if(!selection.isChecked()&&Integer.bitCount(pending[0])>=10){
                    a.toast("最多选择十项，可先关闭其他项目");return;
                }
                selection.toggle();pending[0]^=bit;
            });
        }
        AlertDialog d=new AlertDialog.Builder(a).setTitle("选择空调条信息 · 1 到 10 项")
            .setView(sc).setPositiveButton("采用",null).setNegativeButton("取消",null)
            .setNeutralButton("恢复默认",(box,i)->a.change("dockFields",ClimateBar.DEFAULT)).create();
        d.show();d.getButton(-1).setOnClickListener(v->{
            if(!a.canEdit())return;
            if(pending[0]==0){a.toast("至少选一项");return;}
            a.change("dockFields",pending[0]);d.dismiss();
        });
    }
    private void clearPosition(){
        if(a.srv==null)return;
        a.srv.dock.resetPosition();a.toast("悬浮条、小圆点和仪表圆钮已恢复初始位置");
    }
    private void previewAnimation(){
        if(a.srv==null||!Settings.canDrawOverlays(a)||!a.flag("hvac",false)){
            a.toast("请先授予悬浮窗权限并启用悬浮条");return;
        }
        a.srv.dock.collapse();a.srv.dock.expand();
    }
    private void signalList(){
        Cabin.Snapshot data=a.srv==null?null:a.srv.cabin();
        StringBuilder s=new StringBuilder(a.srv==null?"等待读车服务":a.srv.cabinStatus());
        if(data!=null)s.append("　·　").append(SystemClock.elapsedRealtime()-data.time).append(" ms 前");
        for(Cabin k:Cabin.FIELDS)s.append("\n\n").append(k.label).append("　").append(Cabin.value(data,k)).append('\n').append(k.id);
        a.alert("空调专用读数快照",s.toString());
    }
    void show(){
        if(!a.media.climateOpen){
            a.heading(body,"悬浮条与权限");
            a.button(body,"打开空调悬浮条设置",()->{a.media.climateOpen=true;a.showPage(Console.PAGE_CLIMATE);});
            a.button(body,"授予仪表 App 悬浮窗权限",a::overlays);
            a.button(body,"打开原车空调",this::actual);
            a.heading(body,"中控预览 · 只读");preview();
            a.status(body,this::diagnostics);
            a.info(body,"无读数时保留短横线。悬浮条只显示本机已授权的数据，温度、风量和座椅仍由原车控制。");
            return;
        }
        LinearLayout toolbar=a.row(body);
        a.button(toolbar,"返回空调页",()->{a.media.climateOpen=false;a.showPage(Console.PAGE_CLIMATE);});
        a.button(toolbar,"立即显示悬浮条",this::expand);
        a.button(toolbar,"收起",this::fold);
        preview();
        a.status(body,this::diagnostics);
        a.toggle(body,"启用悬浮条",()->a.flag("hvac",false),on->a.floating("hvac",on));
        a.toggle(body,"开机自启动 · 仅中控空调条",()->a.flag("dockBoot",false),on->{
            if(!on){a.change("dockBoot",false);return;}
            a.confirm("开机恢复空调条","仅在已开启空调条且悬浮窗权限有效时恢复。此开关不会启用仪表投射。系统可能限制后台启动。",
                "开启",()->{a.change("dockBoot",true);a.notifications();});
        });
        a.toggle(body,"dockOutside","点击空白处收起悬浮条",true);
        a.toggle(body,"dockDot","空调条收起后保留小圆点",true);
        a.toggle(body,"dockLock","锁定小圆点与空调条位置",false);
        a.toggle(body,"dockHvac","点击悬浮条打开原车空调",true);
        a.info(body,"停车后可分别拖动空调条和小圆点，长按锁定或解锁位置。点右侧箭头收起。仪表圆钮独立拖动，短按可停投或进入确认页，长按回到设置。检测到行驶时隐藏两个浮窗。");
        a.heading(body,"样式和时长");
        a.choice(body,"dockNight","日夜模式",Dock.THEMES,0);
        a.choice(body,"dockTime","显示时长",Dock.TIMES,0);
        a.choice(body,"dockAnim","显示动画",Dock.ANIMS,0);
        a.slider(body,"dockSpeed","动画速度（%）",100,40,200);
        a.button(body,"预览动画",this::previewAnimation);
        a.choice(body,"dockRows","布局",Dock.LINES,0);
        a.slider(body,"dockSize","悬浮条字号",17,12,26);
        a.slider(body,"dockWidth","悬浮条宽度（%）",100,65,145);
        a.slider(body,"dockAlpha","悬浮条底色不透明度（%）",93,35,100);
        a.button(body,"选择空调条信息",this::fields);
        a.button(body,"恢复三个悬浮控件的位置",this::clearPosition);
        a.heading(body,"车辆读取和连接诊断");
        a.toggle(body,"补读 18 项空调和座椅状态",()->a.flag("dockSignals",false),on->{
            if(!on){a.change("dockSignals",false);return;}
            a.confirm("开启额外只读信号","读车服务运行且本次车辆数据有效时，另行读取主副驾温度、风向、除霜、座椅等字段。不会写入车辆，也不会通过车况共享接口发布这 18 项。", "开启补读",()->a.change("dockSignals",true));
        });
        a.button(body,"查看空调专用信号",this::signalList);
        a.button(body,"授予仪表 App 悬浮窗权限",a::overlays);
        a.button(body,"打开原车空调",this::actual);
        a.info(body,"不同车型开放的字段与编码可能不同。未知字段显示为 —。无级风量仅作原始读数显示。");
    }
}
