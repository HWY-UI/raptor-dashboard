package local.menglong.duorange;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static local.menglong.duorange.Console.*;
import static local.menglong.duorange.Signal.*;

/** Read-only while driving. All measurements come from the existing service's complete frames. */
final class LearningPage {
    private final MainActivity a;
    private final LinearLayout body;
    private TextView ev,fuel,evNote,fuelNote,evWhy,fuelWhy,remaining,progress,conditions,paused;
    private TextView percent,healthNote,healthWhy,segments,source,compare,confidence;
    private Meter distance,capacity;
    private int revision=-1,healthRevision=-1,gradeChanges=-1;
    private TextView gradeStatus;
    private boolean previousMatch;
    private double lastKm=-1,lastDrop=-1,lastTrip=-1;
    private String lastState="",evState="",batteryState="",lastVolume="",stop="";
    private Engine previous;
    private Engine.Params before;
    LearningPage(MainActivity host,LinearLayout page){a=host;body=page;}
    private static final class Meter extends View{
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int base,active;
        private float part;
        Meter(MainActivity host,int color){super(host);base=host.track;active=color;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void change(double v){
            float next=Positions.clamp((float)v,0,1);
            if(next!=part){part=next;invalidate();}
        }
        @Override protected void onDraw(Canvas c){
            float r=getHeight()/2f;paint.setColor(base);c.drawRoundRect(0,0,getWidth(),getHeight(),r,r,paint);
            if(part>0){paint.setColor(active);c.drawRoundRect(0,0,Math.max(getHeight(),getWidth()*part),getHeight(),r,r,paint);}
        }
    }
    private TextView text(LinearLayout host,String initial,int size,int color,boolean bold){
        TextView t=a.line(initial,size,color);t.setLineSpacing(a.dp(2),1f);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        a.add(host,t,FILL,WRAP,0,6);return t;
    }
    private LinearLayout card(LinearLayout parent,String title){
        LinearLayout b=a.card(parent);int pad=a.dp(a.narrow?13:18);
        b.setPadding(pad,a.dp(15),pad,a.dp(11));
        text(b,title,17,a.text,true);return b;
    }
    private static String val(double value,String unit){return Double.isFinite(value)?Signal.number(value)+" "+unit:"—";}
    private static String date(long value){
        return value>0?new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA).format(new Date(value)):"";
    }
    private static String source(double manual,double auto,String unit,int n){
        if(manual>0)return "当前采用手填值　·　自动记忆 "+val(auto,unit);
        if(!Double.isFinite(auto))return "尚无可靠记录";
        return n==0?"沿用旧版学习记忆":"自动记忆　·　已采纳 "+n+" 次";
    }
    private static void set(TextView t,String value){LayoutPage.setText(t,value);}
    void show(){
        int slot=Profiles.current(a.pref);
        LinearLayout[] pair=a.columns(body,.5f);
        LinearLayout left=pair[0],right=pair[1];
        a.heading(left,"车辆档案");
        a.selector(left,"当前车辆",Profiles.description(a.pref,slot),this::switchCar);
        LinearLayout model=a.row(left);
        a.button(model,"选择电池规格",this::batteryPreset);
        a.button(model,"续航参数",a.layout::params);
        a.button(model,"修改车名",this::rename);
        a.heading(left,"油电学习");
        int orange=a.tone(0xffb14d06,0xffffbc64);
        LinearLayout oil=card(left,"亏电油耗");
        fuel=text(oil,"—",a.narrow?23:27,orange,true);
        remaining=text(oil,"剩余油量　—",16,a.text,false);
        fuelNote=text(oil,"等待读车服务",14,a.secondary,false);
        progress=text(oil,"0 / 101 km",16,a.text,true);
        distance=a.add(oil,new Meter(a,orange),FILL,a.dp(7),0,10);
        fuelWhy=text(oil,"等待有效车况",15,a.secondary,false);
        paused=text(oil,"",14,a.secondary,false);paused.setVisibility(View.GONE);
        LinearLayout electric=card(left,"纯电电耗");
        ev=text(electric,"—",a.narrow?23:27,a.tone(0xff08774b,MINT),true);
        evNote=text(electric,"等待读车服务",14,a.secondary,false);
        evWhy=text(electric,"等待有效车况",15,a.secondary,false);
        a.heading(left,"长上坡与长下坡");
        a.toggle(left,"长坡修正当前油电续航",()->a.srv==null?a.pref.getBoolean(Profiles.key(a.pref,"gradeEnabled"),true):
            a.srv.engine.grade.enabled,on->{
                if(a.srv==null){a.toast("请等待读车服务");return;}
                a.srv.gradeEnabled(on);
            });
        gradeStatus=a.info(left,"等待读车服务");
        a.button(left,"长坡记录与修正依据",this::grades);
        a.heading(left,"原车最后 5 km");
        a.toggle(left,"学习原车纯电保留点",()->a.srv!=null?a.srv.engine.reserve.enabled:
            a.pref.getBoolean(Profiles.key(a.pref,"reserveLearn"),true),on->{
            if(a.srv!=null)a.srv.changeReserve(on,false);
        });
        a.status(left,()->a.srv==null?"等待读车服务":a.srv.engine.reserve.summary(a.srv.params,a.srv.raw));
        a.button(left,"保留电量与学习记录",this::reserveHistory);
        a.heading(left,"行程记录");
        a.toggle(left,"本次行程后台学习",()->a.srv!=null&&a.srv.backgroundStudy,this::session);
        a.info(left,"切换应用后继续学习，投射时无需另开。下电、插枪或车况中断 30 秒后自动结束，下一次需重新开启。");
        a.heading(right,"电池健康参考");
        LinearLayout battery=card(right,"容量保持率 · 行程估算");
        percent=text(battery,"等待有效区段",a.narrow?22:26,a.accent,true);
        healthNote=text(battery,"至少 3 个一致的纯电区段后显示",15,a.text,false);
        source=text(battery,"档案容量 "+Engine.editable(RangeStore.restore(a.pref).capacity)+" kWh",15,a.secondary,false);
        compare=text(battery,"",14,a.secondary,false);compare.setVisibility(View.GONE);
        confidence=text(battery,"",14,a.secondary,false);confidence.setVisibility(View.GONE);
        segments=text(battery,"一致区段 0 / 3",15,a.text,true);
        capacity=a.add(battery,new Meter(a,a.accent),FILL,a.dp(7),0,10);
        healthWhy=text(battery,"等待本次里程、油电耗和发动机转速",15,a.secondary,false);
        a.info(right,"这项参考由每趟用电量和表显电量降幅推算。未读取 BMS 健康度，气温、空调、回收和车机算法都会产生偏差。");
        a.toggle(right,"自动学习电池容量",()->a.srv!=null&&a.srv.engine.health.enabled,on->{
            RangeService s=editable();if(s==null)return;
            s.engine.health.chooseEnabled(on);s.healthChanged();
        });
        a.toggle(right,"用稳定的学习容量估算纯电续航",()->a.srv!=null&&a.srv.engine.health.useForRange,on->{
            RangeService s=editable();if(s==null)return;
            BatteryHealth h=s.engine.health;
            if(on&&(!h.enabled||!h.usable(s.params))){a.toast("先启用学习并取得可靠的容量估计");return;}
            h.chooseUse(on,s.params);s.healthChanged();
        });
        a.button(right,"设置同口径容量基准",this::reference);
        a.heading(right,"依据与记录");
        a.button(right,"本次车况与学习依据",this::evidence);
        a.button(right,"最近学习记录",this::records);
        a.button(right,"查看学习条件",this::rules);
        a.button(right,"分项清除学习记忆",this::clear);
        conditions=a.info(right,"仅在本机按车辆分别保存。");
        a.watch(this::refresh);
    }
    private void reserveHistory(){
        RangeService s=a.srv;if(s==null){a.toast("等待读车服务");return;}
        int slot=Profiles.current(a.pref);ElectricReserve r=s.engine.reserve;
        String note="学习原车纯电续航降到 5 km 时的电量。与当前截止电量取较高值，只计算一次。\n\n"+
            "直接确认边界可暂用于本轮。原车从 6 km 附近消隐时只记候选。最近 5 次中至少 3 次在中位数上下 1.5 个百分点内才作为稳定参考。原车字段不可用时不猜测。\n\n";
        new AlertDialog.Builder(a).setTitle("原车纯电保留点").setMessage(note+r.history())
            .setPositiveButton("完成",null)
            .setNegativeButton("清空记录",(d,w)->a.confirm("清空本车保留点记录？","将沿用参数中的截止电量，油电耗与电池健康记录不受影响。","清空",()->{
                if(s==a.srv&&slot==Profiles.current(a.pref)&&a.canEdit())s.changeReserve(r.enabled,true);
            })).show();
    }
    private static String change(double factor){
        double percent=(factor-1)*100;
        return Math.abs(percent)<.05?"沿用日常值":(percent>0?"+":"")+number(percent)+"%";
    }
    private static String amount(double n,String unit){
        return Double.isFinite(n)?String.format(Locale.ROOT,"%.2f",n)+" "+unit:"—";
    }
    private static String slopeSummary(RoadGrade g){
        if(!g.enabled)return "未开启长坡修正";
        String text=g.status+(g.dir==0?"":" · "+number(g.km)+" km");
        if(g.active()||g.decay>0)text+="\n电耗 "+change(g.factorE)+"　油耗 "+change(g.factorG);
        return text;
    }
    private void grades(){
        RangeService s=a.srv;if(s==null){a.toast("请等待读车服务");return;}
        RoadGrade g=s.engine.grade;Engine.Params p=s.params;
        ScrollView sc=new ScrollView(a);LinearLayout b=a.box(true);sc.addView(b);
        b.setPadding(a.dp(17),a.dp(13),a.dp(17),a.dp(10));
        a.label(b,slopeSummary(g),18,a.accent);
        a.info(b,"当前快照　日常基准 → 本次续航所用\n纯电　"+val(s.engine.baseE(p),"")+" → "+val(s.engine.rateE(p),"kWh/100 km")+
            "\n燃油　"+val(s.engine.baseG(p),"")+" → "+val(s.engine.rateG(p),"L/100 km"));
        if(g.active())a.info(b,"本段净电量变化　"+amount(g.deltaSoc,"个百分点")+
            "\n行程差分用电　"+amount(g.usedE,"kWh")+"　耗油　"+amount(g.usedG,"L"));
        a.heading(b,"已结束坡段 · 最近 12 段");
        if(g.count==0)a.info(b,"还没有已核实的长坡。没有可靠输入的项目留空。");
        SimpleDateFormat format=new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA);
        for(int j=0;j<g.count;j++){
            RoadGrade.Record r=g.history[j];
            LinearLayout card=a.card(b);
            a.label(card,(r.dir>0?"长上坡":"长下坡")+"　"+number(r.km)+" km　·　"+format.format(new Date(r.wall)),17,a.text);
            a.info(card,"用时 "+r.elapsed/1000+" 秒　海拔变化 "+amount(r.meters,"m")+"\n表显电量变化 "+amount(r.level,"个百分点")+
                "\n"+(r.electric<0?"净回收 ":"净用电 ")+amount(Math.abs(r.electric),"kWh")+"　耗油 "+amount(r.fuel,"L")+
                "\n电耗修正 "+change(r.eFactor)+"　油耗修正 "+change(r.gFactor));
        }
        a.heading(b,"如何计算");
        a.info(b,"每约 200 m 核对坡度或高度差，连续同向至少 600 m 且持续 30 秒后生效。用本次里程和平均能耗的前后累计差估算本段消耗，电耗与油耗分别判断。");
        a.info(b,"电量回升不等于负续航。用量低于仪表取整误差、缺少有效基准、里程重置或数据中断时不强行计算。修正只用于本段估算，回到平路后约 800 m 内恢复，停车结束本段。");
        a.info(b,"修正期间暂停日常能耗与容量采纳。手填值作为日常基准。长坡调整会影响显示的当前续航，不修改手填值或已采纳的长期记忆。");
        AlertDialog d=new AlertDialog.Builder(a).setTitle("长坡记录与修正依据").setView(sc)
            .setNegativeButton("清空坡段记录",null).setPositiveButton("完成",null).show();
        d.getButton(-2).setEnabled(g.count>0);
        d.getButton(-2).setOnClickListener(v->a.confirm("清空当前车辆的长坡记录？","油耗、电耗和电池容量记忆不受影响。","清空",()->{
            if(a.srv!=s||s.engine.grade!=g||s.moving())return;
            g.resetHistory();s.persist();d.dismiss();a.refresh();
        }));
    }
    private void session(boolean on){
        RangeService s=a.srv;
        if(s==null){a.toast("请等待读车服务连接");return;}
        if(!on){s.stopStudy("已结束本次后台学习");return;}
        if(!a.canEdit())return;
        if(s.active){a.toast("投射期间已在学习，无需另外开启");return;}
        if(!s.parked()){a.toast("需要新鲜的 P 挡和零车速信号");return;}
        a.notifications();
        if(!s.startStudy())a.toast("请核对总里程、油电量、充电及供电状态");
    }
    private RangeService editable(){
        if(!a.canEdit())return null;
        RangeService s=a.srv;
        if(s==null){a.toast("请等待读车服务连接");return null;}
        if(!s.maySwitch()){a.toast("请先停止投射或后台学习，并确认静止及 P 挡");return null;}
        return s;
    }
    private void refresh(){
        RangeService s=a.srv;
        if(s==null){
            if(previous!=null){
                set(gradeStatus,"等待读车服务");previous=null;before=null;lastVolume="";lastState=evState=batteryState="";
                set(ev,"—");set(fuel,"—");set(remaining,"剩余油量　—");
                set(evNote,"读车服务已断开");set(fuelNote,"读车服务已断开");
                set(fuelWhy,"等待读车服务");set(evWhy,"等待读车服务");
                set(healthWhy,"等待读车服务");set(healthNote,"等待重新核对");set(percent,"—");
                compare.setVisibility(View.GONE);confidence.setVisibility(View.GONE);
                set(source,"等待读车服务");set(progress,"进度待恢复");set(segments,"等待有效数据");
                distance.change(0);capacity.change(0);paused.setVisibility(View.GONE);
            }
            return;
        }
        Engine engine=s.engine;Engine.Params p=s.params;
        Learning l=engine.learner;BatteryHealth h=engine.health;
        boolean first=engine!=previous||p!=before;
        boolean match=h.matches(s.raw);
        if(first||gradeChanges!=engine.grade.changes){
            gradeChanges=engine.grade.changes;set(gradeStatus,slopeSummary(engine.grade));
            set(fuel,val(engine.rateG(p),"L/100 km"));set(ev,val(engine.rateE(p),"kWh/100 km"));
        }
        boolean changed=first||revision!=l.revision||healthRevision!=h.revision||previousMatch!=match;
        previousMatch=match;
        if(changed){
            previous=engine;before=p;revision=l.revision;healthRevision=h.revision;
            set(fuel,val(engine.rateG(p),"L/100 km"));
            set(fuelNote,source(p.userG,engine.lastG,"L/100 km",l.fuel.accepted));
            set(ev,val(engine.rateE(p),"kWh/100 km"));
            set(evNote,source(p.userE,engine.lastE,"kWh/100 km",l.electric.accepted));
            set(percent,h.ready()?String.format(Locale.ROOT,"约 %.1f%%",h.percent(p)):"等待有效区段");
            set(healthNote,h.ready()?"折算容量约 "+val(h.estimate,"kWh")+
                (h.percent(p)>100?" · 高于基准，请核对口径":""):"至少 3 个一致的纯电区段后显示");
            set(source,(Double.isFinite(h.reference)?"同口径基准 ":"标称容量对比 ")+val(h.base(p),"kWh")+
                (h.count==0?"":" · "+h.channel())+
                (h.useForRange?(match?" · 已用于续航":" · 待电量通道匹配"):" · 续航使用档案值"));
            confidence.setVisibility(h.ready()?View.VISIBLE:View.GONE);
            if(h.ready())set(confidence,"采纳区段的容量范围　"+Signal.number(h.minimum)+" – "+val(h.maximum,"kWh"));
            double trend=h.trend();
            compare.setVisibility(Double.isFinite(trend)?View.VISIBLE:View.GONE);
            if(Double.isFinite(trend))set(compare,"较首期 "+val(h.baseline(),"kWh")+"　"+String.format(Locale.ROOT,"%+.1f%%",trend));
            set(conditions,"低电量混动上限 "+Signal.number(Learning.limit(p))+"%。记录仅在本机按车辆保存。");
        }
        String volume=s.raw==null||!s.raw.fresh(SystemClock.elapsedRealtime())?"":s.live.liters;
        if(first||!volume.equals(lastVolume)){
            lastVolume=volume;
            set(remaining,"剩余油量　"+(volume.isEmpty()?"—":"约 "+volume));
        }
        double km=l.distance();
        if(changed||km!=lastKm){
            lastKm=km;distance.change(km/Learning.TARGET);
            set(progress,Signal.number(km)+" / 101 km"+(l.trips()>0?"　·　第 "+l.trips()+" 段":""));
        }
        if(first||!lastState.equals(engine.learning)){
            lastState=engine.learning;
            set(fuelWhy,l.parkedCheckpoint()?l.waiting()?"已保留，等待核对车辆和里程":"已保存驻车进度，可跨次续学":
                l.running()?"正在累计合格里程，首尾电量差需在 3 个百分点内":engine.learning);
        }
        if(changed||!stop.equals(l.lastStop)){
            stop=l.lastStop;paused.setVisibility(stop.isEmpty()?View.GONE:View.VISIBLE);
            if(!stop.isEmpty())set(paused,"上次中断　"+date(l.lastStopAt)+"　"+stop);
        }
        if(first||!evState.equals(l.evStatus)){evState=l.evStatus;set(evWhy,evState);}
        double d=h.observedDrop(),trip=h.observedKm();
        if(changed||lastDrop!=d||lastTrip!=trip){
            lastDrop=d;lastTrip=trip;
            capacity.change(h.running()?Math.min(d/BatteryHealth.MIN_DROP,trip/BatteryHealth.MIN_KM):h.validCount/(double)BatteryHealth.MIN_WINDOWS);
            set(segments,"一致区段 "+h.validCount+" / "+Math.max(3,h.count)+
                (h.running()?"　·　"+h.legs()+" 趟　已降 "+Signal.number(d)+" 个百分点　"+Signal.number(trip)+" km":""));
        }
        if(first||!batteryState.equals(h.reason)){batteryState=h.reason;set(healthWhy,batteryState);}
    }
    private void switchCar(){
        RangeService s=editable();if(s==null)return;
        String[] names=new String[Profiles.COUNT];
        for(int i=0;i<names.length;i++)names[i]=Profiles.description(a.pref,i);
        a.options("选择本机车辆档案",names,Profiles.current(a.pref),i->{
            if(Profiles.current(a.pref)==i)return;
            a.confirm("切换车辆档案",names[i]+"\n各车的容量、油箱、手填参数及学习状态相互独立。切换后将重新连接，核对车况后可直接投射。","切换",()->{
                if(editable()==s&&s.switchProfile(i)){a.readCheck.clear();a.showPage(Console.PAGE_LEARN);}
            });
        });
    }
    private void batteryPreset(){
        RangeService s=editable();if(s==null)return;
        int id=Profiles.current(a.pref);
        double old=s.params.capacity;
        a.options("选择电池规格",new String[]{"2023 款 102 版　19.09 kWh","2023 款 145 版　27.54 kWh","自定义容量及保留电量"},
            old==19.09?0:old==27.54?1:2,n->{
                if(n==2){a.layout.params();return;}
                double target=n==0?19.09:27.54;if(old==target)return;
                a.confirm("更改当前电池规格","将电池容量设为 "+target+" kWh，清除本档案的容量样本及对比基准。油电耗记忆保留。更换车辆请直接切换档案。","设置",()->{
                    if(editable()!=s||id!=Profiles.current(a.pref))return;
                    Engine.Params p=RangeService.loadParams(a.pref);p.capacity=target;s.save(p);a.reload();
                });
            });
    }
    private void rename(){
        RangeService s=editable();if(s==null)return;
        int id=Profiles.current(a.pref);
        EditText field=new EditText(a);field.setSingleLine();field.setTextColor(a.text);
        field.setText(Profiles.name(a.pref,id));field.selectAll();field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
        AlertDialog d=new AlertDialog.Builder(a).setTitle("本机车名").setView(field).setPositiveButton("保存",null)
            .setNegativeButton("取消",null).show();
        d.getButton(-1).setOnClickListener(v->{
            String name=field.getText().toString().trim();
            if(!Profiles.validName(name)){field.setError("请输入 1 至 16 个字符");return;}
            if(editable()==s&&id==Profiles.current(a.pref)){
                a.pref.edit().putString(Profiles.key(id,"carName"),name).apply();d.dismiss();a.reload();
            }
        });
    }
    private void reference(){
        RangeService s=editable();if(s==null)return;
        int slot=Profiles.current(a.pref);
        EditText field=new EditText(a);field.setSingleLine();field.setTextColor(a.text);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setHint("留空使用档案标称容量");
        field.setText(Engine.editable(s.engine.health.reference));field.selectAll();
        AlertDialog box=new AlertDialog.Builder(a).setTitle("容量对比基准（kWh）")
            .setMessage("可填入新车时以相同方法测得的容量。不要填充电桩电量、续航公里数或健康百分比。更换基准后需重新选择是否用于续航。")
            .setView(field).setPositiveButton("保存",null).setNegativeButton("取消",null).show();
        box.getButton(-1).setOnClickListener(v->{
            if(editable()!=s||slot!=Profiles.current(a.pref))return;
            String t=field.getText().toString().trim();
            double d=t.isEmpty()?Engine.NA:Engine.parseInput(t,s.params.capacity*.5,s.params.capacity*1.15);
            if(!t.isEmpty()&&!Double.isFinite(d)){field.setError("请核对档案容量和单位");return;}
            s.engine.health.setReference(d,s.params);s.healthChanged();box.dismiss();
        });
    }
    private void evidence(){
        RangeService service=a.srv;
        if(service==null||!a.canEdit())return;
        Engine engine=service.engine;Learning learner=engine.learner;BatteryHealth h=engine.health;
        Engine.Frame f=service.raw;Engine.Params p=service.params;
        long now=SystemClock.elapsedRealtime();
        StringBuilder b=new StringBuilder("车辆档案　").append(Profiles.description(a.pref,Profiles.current(a.pref)));
        if(f==null||!f.fresh(now))b.append("\n当前没有新鲜车况，不使用上一次行程的读数。");
        else{
            b.append("\n完整采样距今 ").append(now-f.time).append(" ms　·　电量取自").append(f.socField==SOC?"主通道":"备用通道");
            for(Signal field:new Signal[]{SOC,SOC_ALT,TANK,ODO,MODE,SPEED,GEAR,EV,GAS,TRIP,TRIP_EV,TRIP_GAS,RPM,CHARGE,PLUG,FAST,PARK_CHARGE,V2L}){
                b.append("\n").append(field.label).append("　").append(f.has(field)?f.describe(field,false):"未获取");
            }
            if(!service.live.liters.isEmpty())b.append("\n估算剩余油量　").append(service.live.liters);
        }
        b.append("\n\n纯电电耗　").append(learner.evStatus);
        if(Double.isFinite(learner.electric.pending))b.append("\n待复核　").append(val(learner.electric.pending,"kWh/100 km"));
        b.append("\n\n亏电油耗　").append(engine.learning);
        if(learner.trips()>0)b.append("\n起始电量 ").append(Signal.number(learner.startLevel())).append("%　变化 ")
            .append(Signal.number(learner.drift())).append(" 个百分点　·　").append(learner.trips()).append(" 段");
        if(Double.isFinite(learner.fuel.pending))b.append("\n待复核　").append(val(learner.fuel.pending,"L/100 km"));
        b.append("\n\n电池容量　").append(h.reason)
            .append("\n每趟用电量 =（终点本次里程 × 终点本次电耗 − 起点本次里程 × 起点本次电耗）÷ 100")
            .append("\n折算容量 = 各趟用电量合计 × 100 ÷ 表显电量下降的百分点数");
        if(h.ready())b.append("\n估计保持率　").append(Signal.number(h.estimate)).append(" ÷ ")
            .append(Signal.number(h.base(p))).append(" ≈ ").append(String.format(Locale.ROOT,"%.1f%%",h.percent(p)));
        b.append("\n新车同口径基准更适合长期对比。标称容量包含的能量范围可能不同，差额不能直接判定为电池损耗。");
        a.alert("本次车况与学习依据",b.toString());
    }
    private void records(){
        if(a.srv==null||!a.canEdit())return;
        Learning l=a.srv.engine.learner;BatteryHealth h=a.srv.engine.health;
        StringBuilder b=new StringBuilder("油电耗 · 最近 12 次判定\n");
        if(l.count==0)b.append("尚无记录\n");
        for(int i=0;i<l.count;i++){
            Learning.Entry e=l.history[i];
            b.append('\n').append(date(e.date)).append("　");
            if(e.kind==Learning.PAUSE)b.append("油耗进度中断　").append(Signal.number(e.km)).append(" km");
            else{
                String unit=e.kind==Learning.FUEL?"L/100 km":"kWh/100 km";
                b.append(e.kind==Learning.FUEL?"油耗":"电耗").append("　").append(val(e.input,unit)).append("\n记忆　").append(val(e.adopted,unit));
            }
            b.append("\n").append(e.message).append("\n");
        }
        b.append("\n电池容量 · 最近 5 个区段\n");
        if(h.count==0)b.append("尚无合格区段\n");
        for(int i=0;i<h.count;i++)b.append("\n").append(date(h.recorded[i])).append("　约 ").append(val(h.capacity[i],"kWh"))
             .append(h.inlier(i)?(h.ready()?"　采纳":"　待积累"):"　偏离中位数")
             .append("\n总里程 ").append(val(h.endOdo[i],"km")).append("　").append(Signal.number(h.startLevel[i]))
             .append("% → ").append(Signal.number(h.startLevel[i]-h.drop[i])).append("%")
             .append("\n").append(val(h.km[i],"km")).append("　用电 ").append(val(h.energy[i],"kWh"))
             .append("　下降 ").append(Signal.number(h.drop[i])).append(" 个百分点\n");
        if(Double.isFinite(h.baseline())){
            b.append("\n首期对比　").append(date(h.baselineTime())).append("　").append(val(h.baseline(),"kWh"))
              .append("\n").append(Double.isFinite(h.trend())?String.format(Locale.ROOT,"近段相对首期 %+.1f%%",h.trend()):
                    "首期之后再积累 5 个区段，近期样本一致后显示变化。")
              .append("\n首期对比只反映使用变化，不能作为新车出厂容量。\n");
        }
        if(!h.lastRejected.isEmpty())b.append("\n最近未采纳　").append(h.lastRejected);
        a.alert("学习记录 · "+Profiles.name(a.pref,Profiles.current(a.pref)),b.toString());
    }
    private void rules(){
        a.alert("自学习如何工作","油耗\n使用近百公里油耗。累计 101 km 低电量智能混动，区间首尾电量相差不超过 3 个百分点。确认 P 挡静止后保存，下次在 72 小时内、总里程相同、油电量各相差不超过 2 个百分点，且通道和状态一致才衔接。充电、插枪、对外放电或行驶中断线会中止本轮。\n\n电耗\n纯电或纯电优先模式，无充电及插枪，近百公里油耗为 0 且电耗有效时取得首次参考。本次已用油或发动机仍在运转时不采纳。后续按不同公里复核，停车重复值不累计。单次能耗变化超过 25% 时暂不替换。\n\n容量\n按纯电区段统计。使用选定通道，从高于保留点至少 20 个百分点且不超过 95% 的电量开始，排除插枪、发动机转动、对外放电和里程回退。至少行驶 10 km 且电量下降至少 20 个百分点，读数按整数或 0.1% 跳格且电量足够时，从首次向下跳格处起算，减少首格不完整的影响。每趟单独计算用电量再累加。P 挡零速时保存，72 小时内总里程、电量、通道一致，油量相差不超过 2 个百分点才接续。不同趟的里程表不会互相作差。最近 5 段中至少 3 段与中位数相差不超过 10% 才给参考。电量留存区、气温和行车电脑算法会影响结果。与车厂 SOH 的口径不同。\n\n手填能耗始终优先。清除记忆不会清除手填参数。");
    }
    private void clear(){
        RangeService s=editable();if(s==null)return;
        int id=Profiles.current(a.pref);
        String[] labels={"纯电电耗","亏电油耗与未完成进度","容量样本与基准","本车全部学习记录"};
        a.options("清除哪一项",labels,-1,i->a.confirm("清除"+labels[i],"只清除当前档案。保留手填能耗、容量、油箱标定及其他车辆的记录。","清除",()->{
            if(editable()!=s||Profiles.current(a.pref)!=id)return;
            if(i==0||i==1)s.forget(i);
            if(i==2||i==3){s.engine.health.clear();if(i==3)s.engine.learner.clear(-1);s.healthChanged();}
        }));
    }
}
