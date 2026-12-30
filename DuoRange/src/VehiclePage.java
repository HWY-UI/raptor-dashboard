package local.menglong.duorange;

import android.view.*;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.widget.*;
import java.util.*;
import static local.menglong.duorange.Console.*;
import static local.menglong.duorange.Signal.*;

/** Groups are for display only. Never combine two timestamps for a derived value. */
final class VehiclePage {
    final MainActivity a;
    final LinearLayout b;
    private final EnumMap<Signal,TextView> values=new EnumMap<>(Signal.class);
    private final TextView[] tires=new TextView[4],derived=new TextView[3];
    private boolean reverse;
    private Engine.Frame last;
    VehiclePage(MainActivity activity,LinearLayout body){a=activity;b=body;}
    private void share(LinearLayout b,int peer,String title){
        a.toggle(b,title,()->Telemetry.configured(a,peer),on->{
            if(!on){Telemetry.configure(a,peer,false);return;}
            String pkg=Telemetry.PACKAGES[peer];
            if(!a.installed(pkg)){a.toast("本机未安装对应应用");return;}
            a.confirm(title,"允许 "+pkg+" 在本机读取本应用运行时的车速、能耗、车身状态等实时车况？\n须由对方支持 R3 数据地址，可在此关闭。","允许",()->{
                if(!Telemetry.configure(a,peer,true))a.toast("系统未能授权，请检查应用身份");a.refresh();
            });
        });
    }
    private void inspect(){
        ReadCheck check=a.readCheck;
        long now=SystemClock.elapsedRealtime();
        if(check.running()){
            check.stop(now,"手动结束");a.refresh();return;
        }
        if(a.srv==null){a.toast("请等待读车服务连接");return;}
        a.confirm("驻车读数检查","请确认已停稳并挂入 P 挡。检查 30 秒，仅读取本机车况。"
            +"汇总电量、油量、能耗、挡位、车速等 18 个字段，不包含车架号、里程、位置或音乐。"
            +(check.ready()?"新检查将替换上一份汇总。":""),
            "已停车，开始",()->{
                if(a.srv==null||a.srv.moving())return;
                check.begin(SystemClock.elapsedRealtime());a.refresh();
            });
    }
    private void showCheck(){
        ReadCheck report=a.readCheck;if(!report.ready())return;
        ScrollView sc=new ScrollView(a);LinearLayout body=a.box(true);
        body.setBackgroundColor(a.panel);body.setPadding(a.dp(20),a.dp(12),a.dp(20),a.dp(12));sc.addView(body);
        String data=report.report();
        a.label(body,data,16,a.text);
        LinearLayout r=a.row(body);
        a.button(r,"复制摘要",()->a.copy("驻车读数",data));
        a.button(r,"另存为文件",()->a.files.sendDocument("readcheck","DuoRange-park-check.txt",data));
        new AlertDialog.Builder(a).setTitle("本次检查").setView(sc)
          .setNeutralButton("清空记录",(d,i)->{report.clear();a.refresh();}).setPositiveButton("完成",null).show();
    }
    private void health(LinearLayout b){
        LinearLayout r=a.row(b);ReadCheck report=a.readCheck;
        Button action=a.button(r,"驻车读数检查",this::inspect);
        Button result=a.button(r,"查看本次报告",this::showCheck);
        a.button(a.narrow?b:r,"查看信号来源",a::routes);
        TextView text=a.info(b,"");
        a.watch(()->{
            LayoutPage.setText(action,report.running()?"停止检查":report.ready()?"重新检查 30 秒":"驻车检查 30 秒");
            LayoutPage.setText(text,report.heading(SystemClock.elapsedRealtime())+(report.ready()?"\n"+report.advice():""));
            result.setAlpha(report.ready()?1:.53f);result.setEnabled(report.ready());
            int colour=report.running()?a.accent:a.secondary;
            if(text.getCurrentTextColor()!=colour)text.setTextColor(colour);
        });
    }
    void show(){
        LinearLayout access=a.row(b);
        Button readings=a.button(access,"当前可读数据",a::readings);
        a.highlight(readings,true);
        a.button(access,"自定义数据投射",()->a.customize(null));
        new RangeSnapshot(a,b);
        LinearLayout[] panes=a.columns(b,.5f);
        LinearLayout left=panes[0],right=panes[1];
        a.heading(left,"采集与诊断");
        TextView info=a.status(left,()->a.srv==null?"等待读车服务":a.srv.status+
            (a.srv.raw==null?"":"　·　"+a.srv.raw.count()+" / "+ALL.length+" 项有效"));
        info.setTextColor(a.accent);
        LinearLayout r=a.row(left);a.highlight(a.button(r,"重新读车",a::permissions),true);a.button(r,"续航参数",a.layout::params);
        health(left);
        a.toggle(left,"reverse","猛龙倒挡修正",true);
        a.button(left,"查看运行占用",a::showUsage);
        LinearLayout diag=a.row(left);
        a.button(diag,"复制车辆数据诊断",a::copyDiagnostics);
        a.button(diag,"发送诊断",a::sendDiagnostic);
        a.heading(right,"电量与计算");
        a.button(right,"动力读数与投射选择",a::power);
        a.button(right,"自学习与电池健康",()->a.showPage(Console.PAGE_LEARN));
        a.layout.sourceChoice(right);
        a.button(right,"续航计算明细和驻车状态",a.layout::insight);
        a.status(right,a.layout::rates);
        a.heading(right,"数据共享");
        share(right,0,"允许点点桌面读取车辆数据");
        share(right,1,"共享车况给语音助手");
        a.button(right,"复制共享接口地址",()->a.copy("R3 车辆数据",Telemetry.address(a).toString()));
        a.heading(b,"服务状态");
        a.watch(new DiagnosticText(a.info(b,"")));
        a.toggle(b,"仅显示已获取项",()->a.flag("availableOnly",true),on->{a.change("availableOnly",on);a.reload();});
        a.heading(b,"本帧推算");
        String[] labels={"动力电池功率（估算）","充电功率（估算）","按当前速度预计续航时间"};
        for(int i=0;i<3;i++)derived[i]=field(labels[i],i==2?"按原车剩余里程与当前时速估算。低于 5 km/h 不计算。":"动力电压乘电池电流。仅在同一帧有有效电压和电流时估算。");
        for(int i=0;i<derived.length;i++){
            final int index=i;
            ((View)derived[i].getParent()).setOnClickListener(v->{
                if(a.canEdit())LiveSignals.fieldDialog(a,labels[index],derived[index].getText()+"\n本机使用同帧信号计算",
                    CustomData.find("estimate."+index),()->{});
            });
        }
        String[] groups={"行驶","能源","动力状态","温度 / 空调","电源","本次行程","车身 / 灯光","轮胎","智驾","越野"};
        boolean filter=a.flag("availableOnly",true);
        for(String group:groups){
            TextView heading=a.heading(b,group);
            ArrayList<View> lines=new ArrayList<>();
            for(Signal s:ALL){
                if(!group.equals(Telemetry.group(s)))continue;
                String help=s.id+"\n"+(s.ordinal()<PLUGIN?"适配服务":"插件服务")+
                   "\n"+(s==EQUIV||s==ORIG_ALL||s==PHEV_ALL||s==ORIG_G||s==ORIG_E?"仅供核对，不代入双续航估算":"只读信号");
                TextView value=field(s.label,help);values.put(s,value);lines.add((View)value.getParent());
                ((View)value.getParent()).setOnClickListener(v->{
                    Engine.Frame f=a.srv==null?null:a.srv.raw;
                    String detail=f==null||!f.fresh(SystemClock.elapsedRealtime())||!f.has(s)?"暂无有效读数":
                        f.describe(s,reverse)+"  ·  "+f.via(s);
                    if(a.canEdit())LiveSignals.fieldDialog(a,s.label,detail+"\n"+help,CustomData.find("main."+s.name()),()->{});
                });
                if(s==TPMS){
                    String[] sides={"左前","右前","左后","右后"};
                    for(int i=0;i<4;i++){
                        tires[i]=field(sides[i]+"胎压 / 胎温",help);
                        lines.add((View)tires[i].getParent());
                        final int wheel=i;
                        ((View)tires[i].getParent()).setOnClickListener(v->a.options("选择单轮数据",
                            new String[]{sides[wheel]+"胎压",sides[wheel]+"胎温"},-1,kind->{
                                CustomData.Field item=CustomData.find("wheel."+(wheel*2+kind));
                                LiveSignals.fieldDialog(a,item.label,tires[wheel].getText()+"\n"+help,item,()->{});
                            }));
                    }
                }
            }
            if(filter)a.watch(()->{
                boolean any=false;
                for(View r0:lines)if(r0.getVisibility()==View.VISIBLE){any=true;break;}
                heading.setVisibility(any?View.VISIBLE:View.GONE);
                if(!lines.isEmpty()&&lines.get(0).getParent() instanceof Console.CellList)
                    ((View)lines.get(0).getParent()).setVisibility(any?View.VISIBLE:View.GONE);
            });
        }
        update(null,filter);
        a.watch(()->{
            Engine.Frame frame=a.srv==null?null:a.srv.raw;
            if(frame!=null&&!frame.fresh(SystemClock.elapsedRealtime()))frame=null;
            if(reverse!=a.flag("reverse",true)||frame!=last&&(frame==null||!frame.sameReadings(last)))update(frame,filter);
            else last=frame;
        });
    }
    /**
     * A landscape console can show just the first line. Updating the invisible
     * timestamp would otherwise remeasure the full list. Keep the visible prefix
     * live, and obtain fresh text before any deferred lines scroll into view.
     */
    private final class DiagnosticText implements Runnable,View.OnAttachStateChangeListener,ViewTreeObserver.OnScrollChangedListener {
        final TextView view;
        final android.graphics.Rect visible=new android.graphics.Rect();
        boolean pending;
        int shownBottom;
        DiagnosticText(TextView target){
            view=target;
            view.addOnAttachStateChangeListener(this);
            if(view.isAttachedToWindow())onViewAttachedToWindow(view);
        }
        @Override public void onViewAttachedToWindow(View v){
            v.getViewTreeObserver().addOnScrollChangedListener(this);
        }
        @Override public void onViewDetachedFromWindow(View v){
            ViewTreeObserver tree=v.getViewTreeObserver();
            if(tree.isAlive())tree.removeOnScrollChangedListener(this);
            pending=false;
        }
        @Override public void onScrollChanged(){
            if(pending&&view.getLocalVisibleRect(visible)&&visible.bottom>shownBottom)run();
        }
        @Override public void run(){
            CharSequence old=view.getText();
            if(old.length()>0&&!view.getLocalVisibleRect(visible)){
                shownBottom=0;pending=true;return;
            }
            String now=a.srv==null?"等待读车服务":a.srv.diagnostics();
            shownBottom=visible.bottom;pending=false;
            if(now.contentEquals(old))return;
            android.text.Layout lines=view.getLayout();
            if(lines!=null&&lines.getText()==old&&visible.bottom<view.getHeight()){
                int bottom=Math.max(0,visible.bottom-view.getTotalPaddingTop()-1);
                int end=lines.getLineEnd(lines.getLineForVertical(bottom));
                // Compare through a hard newline. A soft wrap could change after
                // an edit even if the first characters still match.
                if(end>0&&end<old.length()&&old.charAt(end-1)=='\n'&&now.length()>=end&&
                   android.text.TextUtils.regionMatches(old,0,now,0,end)){
                    pending=true;return;
                }
            }
            view.setText(now);
        }
    }
    private TextView field(String label,String help){
        LinearLayout row=a.cell(b,52);
        a.add(row,a.line(label,16,a.text),0,WRAP,1,0);
        TextView out=a.add(row,a.line("—",16,a.accent),0,WRAP,1,0);
        out.setCompoundDrawables(null,null,a.mark(SettingsArt.Mark.CHEVRON,17,a.muted),null);out.setCompoundDrawablePadding(a.dp(9));out.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        row.setOnClickListener(v->a.alert(label,help));
        return out;
    }
    private void update(Engine.Frame frame,boolean filter){
        last=frame;reverse=a.flag("reverse",true);
        for(Map.Entry<Signal,TextView> e:values.entrySet()){
            Signal s=e.getKey();boolean got=frame!=null&&frame.has(s);
            TextView v=e.getValue();String label=got?frame.describe(s,reverse):"未获取";
            if(!label.contentEquals(v.getText()))v.setText(label);
            if(filter)((View)v.getParent()).setVisibility(got?View.VISIBLE:View.GONE);
        }
        for(int i=0;i<4;i++){
            boolean got=frame!=null&&(Double.isFinite(frame.tire(2*i))||Double.isFinite(frame.tire(2*i+1)));
            String pair=got?number(frame.tire(2*i))+" kPa　"+number(frame.tire(2*i+1))+" ℃":"未获取";
            if(!pair.contentEquals(tires[i].getText()))tires[i].setText(pair);
            if(filter)((View)tires[i].getParent()).setVisibility(got?View.VISIBLE:View.GONE);
        }
        double[] estim=frame==null?null:new double[]{frame.batteryPower(),frame.chargePower(),frame.remainingMinutes()};
        for(int i=0;i<3;i++){
            boolean got=estim!=null&&Double.isFinite(estim[i]);
            String line=got?(i==2?Math.round(estim[i])+" min":number(estim[i])+" kW"):"未获取";
            if(!line.contentEquals(derived[i].getText()))derived[i].setText(line);
        }
    }
}
