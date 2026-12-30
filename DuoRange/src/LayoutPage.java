package local.menglong.duorange;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import static local.menglong.duorange.Console.*;

/** Center-screen controls. A preview is optional and never starts live projection. */
final class LayoutPage {
    final MainActivity a;
    final SharedPreferences p;
    int displayId=-1;
    String displayName="",key="draft";
    boolean overlay;
    Positions pos;
    Editor editor;
    AlignmentEditor zoom;
    PhotoGuide photo;
    static final String[] GUIDES={"原车夜景","油电留空","对位网格","实车照片"};
    private final ClusterGuide[] guides=new ClusterGuide[2];
    private int guideIndex(){
        int index=p.getInt("alignmentGuide",0);
        if(index==3&&photo==null)return 0;
        return Math.max(0,Math.min(3,index));
    }
    Editor.Guide guide(int index){
        if(index==3)return photo;
        if(index>=2)return null;
        if(guides[index]==null)guides[index]=new ClusterGuide(index==1,65);
        return guides[index];
    }
    Editor.Guide activeGuide(){return guide(guideIndex());}
    private void chooseGuide(){
        if(!a.canEdit())return;
        String[] choices=GUIDES.clone();if(photo==null)choices[3]="导入实车照片";
        a.chooseCards("选择对位底图",choices,guideIndex(),null,chosen->{
            if(chosen==3&&photo==null){a.files.pick("alignment","image/*");return;}
            p.edit().putInt("alignmentGuide",chosen).apply();
            a.reload();
        });
    }
    private void guideTools(LinearLayout card){
        LinearLayout row=a.row(card);
        Button select=a.button(row,"底图 · "+GUIDES[guideIndex()],this::chooseGuide);
        if(!a.narrow)a.button(row,"对齐原车油电",this::matchFactory);
        select.setTag("background-choice");
        Button hold=a.button(row,"按住看底图",()->{});
        hold.setTag("background-hold");
        hold.setOnTouchListener((v,m)->{
            int op=m.getActionMasked();
            if(op==MotionEvent.ACTION_DOWN){
                editor.cancel();editor.guideOnly=true;v.setPressed(true);
                if(v.getParent()!=null)v.getParent().requestDisallowInterceptTouchEvent(true);
            }else if(op==MotionEvent.ACTION_UP||op==MotionEvent.ACTION_CANCEL||op==MotionEvent.ACTION_OUTSIDE||
                     op==MotionEvent.ACTION_MOVE&&(m.getX()<0||m.getY()<0||m.getX()>v.getWidth()||m.getY()>v.getHeight())){
                editor.guideOnly=false;v.setPressed(false);
                if(v.getParent()!=null)v.getParent().requestDisallowInterceptTouchEvent(false);
            }
            editor.invalidate();return true;
        });
        hold.setOnClickListener(v->{
            editor.guideOnly=!editor.guideOnly;editor.invalidate();
        });
    }
    private void matchFactory(){
        if(!a.canAdjust())return;
        if(!pos.electric&&!pos.fuel){a.toast("请先选择纯电或燃油续航");return;}
        a.confirm("对齐原车油电数字","按本车视频中的下方油电位置对齐已启用的公里数，并切换为原位文字。其余项目保留，可点上一步还原。请在实车核对，不要遮挡警示区域。","对齐",()->{
            if(!a.canAdjust())return;
            Positions next=new Positions(pos);
            for(int i=0;i<2;i++)if(next.shown(i)){
                next.look[i]=0;
                next.set(i,i==0?ClusterGuide.ELECTRIC_X:ClusterGuide.FUEL_X,ClusterGuide.RANGE_Y,.052f);
            }
            if(!next.safe()&&next.volume){
                if(!next.fitWidget(2,next.x[2],.806f,next.s[2])){a.toast("当前位置有其他组件，请先移开");return;}
            }
            if(!next.safe()){a.toast(next.problem());return;}
            if(guideIndex()==0)p.edit().putInt("alignmentGuide",1).apply();
            applyWidgets(next,next.first());
        });
    }
    private String photoScreen="";
    private int selected;
    private int step=1;
    private Button back,forward;
    private Button electric,fuel,volume,metric;
    private int tinted=-1;
    private TextView geo,mode;
    private Engine.Pair shownValues;
    private final Deque<Positions> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private Positions saved;
    LayoutPage(MainActivity host){
        a=host;p=a.pref;overlay=p.getBoolean("overlay",false);
        Display d=a.dm.getDisplay(p.getInt("screen",-1));
        load(Projector.eligible(d)&&d.getName().equals(p.getString("screenName",""))?d:null);
    }
    void cancel(){if(editor!=null){if(editor.guideOnly){editor.guideOnly=false;editor.invalidate();}editor.cancel();}}
    void closeZoom(){if(zoom!=null){zoom.dismiss();zoom=null;}}
    private void clearPhoto(){photo=null;photoScreen="";if(editor!=null){editor.guide=activeGuide();editor.invalidate();}}
    void align(Bitmap chosen){
        if(!a.canAdjust()||a.isFinishing()||a.isDestroyed())return;
        closeZoom();
        if(a.page!=Console.PAGE_LAYOUT)a.showPage(Console.PAGE_LAYOUT);
        PhotoGuide reference=chosen==null?(guideIndex()==3?photo:null):new PhotoGuide(chosen);
        zoom=new AlignmentEditor(this,reference,chosen!=null);zoom.show();
        zoom.getWindow().setLayout(FILL,FILL);
    }
    void applyAlignment(Positions value,int which,PhotoGuide reference){
        if(!a.canAdjust()||!value.safe()||value.w!=pos.w||value.h!=pos.h)return;
        selected=which;pos=new Positions(value);
        if(reference!=null){photo=reference.copy();photoScreen=key;p.edit().putInt("alignmentGuide",3).apply();}
        if(editor!=null){editor.set(pos);editor.guide=activeGuide();editor.select=which;}
        commit();a.showPage(Console.PAGE_LAYOUT);
        a.toast("已应用位置。对位照片不会参与投射和导出。");
    }
    void forgetBootLayout(){p.edit().remove("confirmed").apply();}
    private void load(Display d){
        Point size=d==null?new Point(1280,480):Projector.pixels(d);
        if(!Positions.validSize(size.x,size.y)){if(d!=null)load(null);return;}
        displayId=d==null?-1:d.getDisplayId();displayName=d==null?"":d.getName();
        key=RangeService.layoutKey(d,size);
        if(photo!=null&&!key.equals(photoScreen))clearPhoto();
        if(d!=null){
            if(!p.contains(key+"x0")&&p.contains("draftx0"))Positions.load(p,"draft",size.x,size.y).save(p,key);
            p.edit().putInt("screen",displayId).putString("screenName",displayName).apply();
        }
        pos=Positions.load(p,key,size.x,size.y);if(!pos.shown(selected))selected=pos.first();saved=new Positions(pos);undo.clear();redo.clear();
        if(editor!=null)editor.set(pos);
    }
    boolean canSwitchDisplay(){
        if(a.srv!=null&&a.srv.active&&!a.srv.trial){
            a.toast("当前屏幕可直接调整布局。切换目标屏或输出方式前，请先停止投射");return false;
        }
        return true;
    }
    void choose(){
        if(!a.canAdjust()||!canSwitchDisplay())return;
        ArrayList<Display> choices=new ArrayList<>();ArrayList<String> options=new ArrayList<>();
        for(Display d:a.dm.getDisplays()){
            if(!Projector.eligible(d))continue;
            Point size=Projector.pixels(d);if(!Positions.validSize(size.x,size.y))continue;
            choices.add(d);options.add("屏幕 "+d.getDisplayId()+"　"+d.getName()+"　"+size.x+" × "+size.y);
        }
        if(choices.isEmpty()){
            a.alert("未发现可用副屏","主屏不参与投射。请确认仪表已点亮且车机允许本应用访问副屏。可以在「仪表与屏幕」先编辑本地草稿。");return;
        }
        a.options("选择实际仪表屏幕",options.toArray(new String[0]),-1,i->{
            Display d=choices.get(i);
            a.options("屏幕 "+d.getDisplayId()+" · 显示方式",new String[]{"副屏窗口　·　Presentation","悬浮窗　·　需系统授权"},overlay?1:0,j->{
                if(!a.canAdjust()||!canSwitchDisplay()||!Projector.eligible(d)){a.toast("请重新选择屏幕");return;}
                if(a.srv!=null&&a.srv.trial)a.srv.end("");
                forgetBootLayout();load(d);overlay=j==1;
                p.edit().putBoolean("overlay",overlay).putInt(key+"rotation",d.getRotation()).apply();
                if(pos.safe())pos.save(p,key);
                a.showPage(Console.PAGE_LAYOUT);
                if(overlay&&!Settings.canDrawOverlays(a))a.overlays();
            });
        });
    }
    void screen(LinearLayout b){
        tinted=-1;shownValues=null;overlay=p.getBoolean("overlay",false);
        LinearLayout[] panes=a.columns(b,.595f);
        LinearLayout preview=panes[0],config=panes[1];
        if(!a.wide)outputControls(config);
        a.heading(preview,pos.styled()?"参数小组件布局":pos.demand()==0?"续航与油量布局":"读数布局与位置");
        LinearLayout card=a.card(preview);
        card.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(12));
        if(!pos.shown(selected))selected=pos.first();
        mode=a.line("",15,a.secondary);mode.setGravity(Gravity.CENTER);
        a.add(card,mode,FILL,WRAP,0,2);
        editor=new Editor(a);editor.set(pos);editor.select=selected;editor.listener=this::edited;editor.guide=activeGuide();
        int content=a.contentWidthDp();
        int pane=a.wide?Math.round((content-22)*.595f):content;
        int height=Math.round(Math.max(150,pane-48)*pos.h/(float)Math.max(1,pos.w))+22;
        a.add(card,editor,FILL,a.dp(Math.max(142,Math.min(335,height))),0,4);
        guideTools(card);
        LinearLayout picks=a.row(card);
        picks.setPadding(a.dp(4),a.dp(4),a.dp(4),a.dp(4));picks.setBackground(a.shape(a.searchBg,15));
        electric=a.button(picks,"纯电",()->select(0));fuel=a.button(picks,"燃油",()->select(1));
        volume=a.button(picks,"油量",()->select(2));volume.setVisibility(pos.volume?View.VISIBLE:View.GONE);
        electric.setVisibility(pos.electric?View.VISIBLE:View.GONE);fuel.setVisibility(pos.fuel?View.VISIBLE:View.GONE);
        if((pos.mask()&7)==0)picks.setVisibility(View.GONE);
        metric=null;
        if(pos.demand()!=0)metric=a.button(card,"选择其他读数调整位置",()->chooseMetric(pos,selected,this::select));
        LinearLayout scale=a.row(card);
        geo=a.line("",a.narrow?14:15,a.secondary);geo.setGravity(Gravity.CENTER_VERTICAL);a.add(scale,geo,0,WRAP,1,0);
        Button stride=a.button(scale,"步长 "+step+" px",()->{
            if(!a.canAdjust())return;
            a.options("移动步长",new String[]{"1 像素","5 像素","10 像素"},step==1?0:step==5?1:2,n->{
                if(a.canAdjust()){step=new int[]{1,5,10}[n];a.reload();}
            });
        });
        stride.setTextSize(14);stride.setMinimumHeight(a.dp(44));
        ((LinearLayout.LayoutParams)stride.getLayoutParams()).weight=0;
        ((LinearLayout.LayoutParams)stride.getLayoutParams()).width=WRAP;
        LinearLayout controls=a.row(card);String[] ops={"←","→","↑","↓","−","＋"};
        for(int j=0;j<ops.length;j++){
            int k=j;Button t=a.button(controls,ops[j],()->adjust(k));
            t.setTextSize(22);t.setPadding(0,0,0,0);
            t.setContentDescription(k<4&&step!=1?new String[]{"左移","右移","上移","下移"}[k]+step+"像素":
                new String[]{"左移一像素","右移一像素","上移一像素","下移一像素","字号减一","字号加一"}[k]);
        }
        a.info(card,"点选读数后可在「参数小组件」换样式。拖动移动，拉角点或双指缩放。");
        LinearLayout opsRow=a.row(preview);
        back=a.button(opsRow,"上一步",()->history(false));forward=a.button(opsRow,"重做",()->history(true));
        a.button(opsRow,"复位选中项",()->{if(!a.canAdjust())return;pos.reset(selected);commit();});
        a.button(opsRow,"精确设置",this::exact);
        a.heading(preview,"照片与对位");
        a.info(preview,"示意底图仅用于对位，不会投到副屏。建议使用本车正面照核对油电位置，避开原车速、挡位与警告灯。");
        if(a.narrow)a.button(preview,"对齐原车油电",this::matchFactory);
        a.button(preview,"全屏调整位置",()->align(null));
        a.button(preview,photo==null?"使用仪表照片对位":"更换对位照片",()->a.files.pick("alignment","image/*"));
        if(photo!=null)a.button(preview,"移除对位照片",()->{clearPhoto();a.reload();});
        a.info(preview,"可框选四角校准仪表照片。照片仅留在当前中控会话，不投射，不随布局导出。");
        LinearLayout io=a.row(preview);
        a.button(io,"导入布局",()->a.files.pick("layout","application/json"));
        a.button(io,"导出布局",()->a.files.export("layout"));
        if(a.wide)outputControls(config);
        a.heading(config,"投射项目");
        LinearLayout widgetButtons=a.row(config);
        a.highlight(a.button(widgetButtons,"参数小组件",()->a.widgets(selected)),true);
        a.button(widgetButtons,"看图选投射布局",this::visualLayout);
        a.button(config,"自定义数据投射",()->a.customize(null));
        a.button(config,"动力读数与投射选择",a::power);
        if(pos.count>0)a.slider(config,"alphaCustom","自定义数据不透明度（%）",100,20,100);
        if(pos.driveMask!=0)a.slider(config,"alphaDrive","动力数字不透明度（%）",100,20,100);
        a.heading(config,"剩余升数");
        a.toggle(config,"独立显示剩余油量（L）",()->pos.volume,show->{
            if(!a.canAdjust())return;
            editor.cancel();
            Positions candidate=new Positions(pos);
            if(show&&!candidate.placeVolume()){a.toast("请先给油量数字留出空白区域");return;}
            candidate.volume=show;
            if(!candidate.safe()){a.toast(candidate.problem());return;}
            pos=candidate;
            if(!pos.shown(selected))selected=pos.first();
            editor.set(pos);editor.select=selected;commit();a.reload();
        });
        if(pos.volume)a.slider(config,"alphaL","升数不透明度（%）",100,20,100);
        a.info(config,"按油量百分比和当前车辆的油箱标定估算，单独移动与缩放，尚无油耗时仍可显示。");
        a.heading(config,"油电里程不透明度");
        a.toggle(config,"alphaSplit","分别设置油电数字不透明度",false);
        LinearLayout fade=a.add(config,a.column(),FILL,WRAP,0,0);
        a.watch(()->{
            boolean separate=a.flag("alphaSplit",false);
            if(Boolean.valueOf(separate).equals(fade.getTag()))return;
            fade.setTag(separate);fade.removeAllViews();
            if(separate){
                a.slider(fade,"alphaE","纯电数字不透明度（%）",a.value("alpha",100),20,100);
                a.slider(fade,"alphaG","燃油数字不透明度（%）",a.value("alpha",100),20,100);
            }else a.slider(fade,"alpha","数字不透明度（%）",100,20,100);
        });
        a.info(config,"只调整油电里程，升数透明度单独设置。悬浮窗受系统透明度上限影响。");
        a.heading(config,"数据与估算");
        a.button(config,"续航计算明细和驻车状态",this::insight);
        a.button(config,"查看信号来源",a::routes);
        a.button(config,"查看自学习进度",()->a.showPage(Console.PAGE_LEARN));
        sourceChoice(config);
        a.info(config,"仪表只显示有效数字。请将数字放在原车信息和警告灯以外的空白处。");
        a.watch(this::sync);
    }
    private void outputControls(LinearLayout b){
        a.heading(b,"投射设置");
        a.selector(b,"目标仪表屏幕",displayId<1?"未选屏":"屏幕 "+displayId+"　"+pos.w+" × "+pos.h,this::choose);
        a.selector(b,"仪表输出方式",overlay?"悬浮窗":"副屏窗口",()->a.options("输出方式",
            new String[]{"副屏窗口","悬浮窗"},overlay?1:0,i->{a.switchOverlay(i==1);a.reload();}));
        LinearLayout bar=a.row(b);
        startButton(bar,"开始投射");
        a.button(bar,"试投 10 秒",this::trial);
        LinearLayout quick=a.row(b);a.button(quick,"续航参数",this::params);a.button(quick,"全屏定位",()->align(null));
        TextView status=a.status(b,()->{
            RangeService s=a.srv;
            if(s==null)return "等待读车服务";
            if(s.moving())return displayId<1?"请先停车设置副屏和位置":
                s.active?"投射中 · 行驶中已锁定位置":"可直接投射已保存的数字 · 行驶中已锁定位置";
            if(s.liveReady(displayId))return "驻车实时对位已开启 · 拖动和缩放会同步到副屏";
            if(s.trial)return "试投中　"+Math.max(0,(s.until-SystemClock.uptimeMillis()+999)/1000)+" 秒　·　检查警示灯和原车画面";
            return !s.notice.isEmpty()?s.notice:displayId<1?"当前是布局草稿 · 请选择实际副屏":"可直接开始投射，试投为可选项";
        });
        status.setTextColor(a.accent);
    }
    void sync(){
        if(editor==null||a.page!=Console.PAGE_LAYOUT)return;
        RangeService service=a.srv;Engine.Frame f=service==null?null:service.raw;
        editor.lock(p.getBoolean("driveLock",false)||service!=null&&(service.moving()||service.active&&!service.trial&&!service.liveReady(displayId)));
        if(f!=null&&!f.fresh(SystemClock.elapsedRealtime()))f=null;
        if(service!=null&&a.powerPanel==null&&a.liveSignals==null)service.previewDrive(pos.demand(),false);
        Engine.Pair pair=f==null?Engine.NONE:service.digits(pos,SystemClock.elapsedRealtime());
        boolean demo=(f==null||!f.hasLevel()&&pos.demand()==0)&&(service==null||!service.receivedLevel);
        setText(mode,demo?"布局样例 · 示例数值不会投射":!pos.hasData(pair)?"无有效读数 · 仅显示定位标记":
            pos.count>0?"实时投射 · 自选 "+pos.count+" 项":pos.driveMask!=0?"动力与续航 · 缺失项不投射":pos.volume?"实时估算 · km / L":"实时估算 · km");
        Engine.Pair visible=demo?(pos.demand()!=0||pos.styled()?Projector.placeholders(pos,true):Engine.PREVIEW):pair;
        boolean dirty=!visible.same(editor.demo);
        editor.demo=visible;
        for(int i=0;i<pos.end();i++){
            int opacity=Projector.opacity(p,i);
            if(editor.opacity[i]!=opacity){editor.opacity[i]=opacity;dirty=true;}
        }
        if(!pair.same(shownValues)){
            shownValues=pair;setText(electric,"纯电　"+km(pair.e));setText(fuel,"燃油　"+km(pair.g));
            setText(volume,"油量　"+(pair.liters.isEmpty()?"—":pair.liters));
        }
        if(zoom!=null)zoom.refresh();
        if(tinted<0)geometry();else if(dirty)editor.invalidate();
    }
    static void setText(TextView v,String message){if(!message.contentEquals(v.getText()))v.setText(message);}
    static String km(String value){return value.isEmpty()?"—":value+" km";}
    void geometry(){
        int i=selected;
        if(editor==null||a.page!=Console.PAGE_LAYOUT)return;
        editor.invalidate();
        if(back!=null&&forward!=null){
            back.setEnabled(!undo.isEmpty());back.setAlpha(undo.isEmpty()?.48f:1f);
            forward.setEnabled(!redo.isEmpty());forward.setAlpha(redo.isEmpty()?.48f:1f);
        }
        if(tinted!=i){tinted=i;
        if(metric!=null)setText(metric,i<3?"选择其他读数调整位置":"调整 · "+pos.label(i)+"　⌄");
        electric.setBackground(a.ripple(i==0?a.surface:0,12));electric.setTextColor(i==0?a.tone(0xff008761,MINT):a.secondary);electric.setSelected(i==0);
        volume.setBackground(a.ripple(i==2?a.surface:0,12));volume.setTextColor(i==2?a.tone(0xffa25600,GOLD):a.secondary);volume.setSelected(i==2);
        fuel.setBackground(a.ripple(i==1?a.surface:0,12));fuel.setTextColor(i==1?a.tone(0xffb35404,GOLD):a.secondary);fuel.setSelected(i==1);}
        String issue=!pos.safe()?pos.problem():editor.warning;
        geo.setTextColor(issue.isEmpty()?a.secondary:a.danger);
        setText(geo,!issue.isEmpty()?issue:String.format(Locale.CHINA,"%s　X %d　Y %d　字号 %d px",
            pos.label(i),Math.round(pos.x[i]*pos.w),Math.round(pos.y[i]*pos.h),Math.round(pos.s[i]*pos.h)));
    }
    void chooseMetric(Positions layout,int current,java.util.function.IntConsumer pick){
        if(!a.canAdjust())return;
        ArrayList<String> labels=new ArrayList<>();ArrayList<Integer> refs=new ArrayList<>();
        for(int i=Positions.BASE;i<layout.end();i++)if(layout.shown(i)){refs.add(i);labels.add(layout.label(i));}
        if(!refs.isEmpty())a.options("选择要调整的数字",labels.toArray(new String[0]),refs.indexOf(current),n->pick.accept(refs.get(n)));
    }
    boolean selectMetrics(int mask){
        if(!a.canAdjust()||mask<0||mask==0&&pos.count==0||mask>=(1<<Positions.FIXED))return false;
        Positions next=new Positions(pos);next.setMask(mask&pos.mask());
        for(int i=0;i<Positions.FIXED;i++)if((mask&(1<<i))!=0&&!next.shown(i)){
            if(!next.enable(i)){a.toast("没有足够的空位，请先缩小或移动已有数字");return false;}
        }
        if(!next.safe()){a.toast(next.problem());return false;}
        pos=next;if(!pos.shown(selected))selected=pos.first();
        if(editor!=null){editor.set(pos);editor.select=selected;}
        commit();return true;
    }
    void applyWidgets(Positions layout,int which){
        if(!a.canAdjust()||!layout.safe()||!layout.shown(which))return;
        if(editor!=null)editor.cancel();
        pos=new Positions(layout);selected=which;
        if(editor!=null){editor.set(pos);editor.select=which;}
        commit();a.showPage(PAGE_LAYOUT);
    }
    void visualLayout(){
        if(!a.canAdjust())return;
        Positions original=new Positions(pos);
        a.chooseCards("选择投射布局",VisualPicker.LAYOUT,-1,original,style->{
            if(!a.canAdjust()||!pos.sameGeometry(original))return;
            Positions candidate=original.template(style);
            if(candidate==null){a.toast("当前屏幕没有足够空位");return;}
            if(editor!=null)editor.cancel();
            pos=candidate;
            if(editor!=null){editor.set(pos);editor.select=selected;}
            commit();a.reload();
        });
    }
    boolean selectFields(java.util.List<CustomData.Field> items,boolean names,boolean marks,boolean align,boolean only){
        return selectFields(items,names,marks,align,only,-1);
    }
    boolean selectFields(java.util.List<CustomData.Field> items,boolean names,boolean marks,boolean align,boolean only,int style){
        if(!a.canAdjust())return false;
        if(items.isEmpty()&&only){
            a.toast("请先保留至少一项读数");return false;
        }
        Positions next=new Positions(pos);
        if(only)next.setMask(0);
        else if((pos.mask()&((1<<Positions.FIXED)-1))==0)next.setMask(7);
        next.showNames=names;next.keepMarks=marks;
        if(style>=0){next.replace(items);next=next.template(style);}
        else if(!next.arrange(items,align))next=null;
        if(next==null||!next.safe()){
            a.toast("剩余空位不足，请缩小已有读数或选择只显示自定义数据");return false;
        }
        if(editor!=null)editor.cancel();
        pos=next;selected=next.count>0?Positions.FIXED:pos.first();
        if(editor!=null){editor.set(pos);editor.select=selected;}
        commit();return true;
    }
    private void select(int i){if(a.canAdjust()&&pos.shown(i)){selected=i;editor.choose(i);}}
    private void adjusted(){
        geometry();
        if(pos.safe()&&a.srv!=null&&a.srv.target==displayId){
            if(a.srv.trial)a.srv.move(pos);else if(a.srv.active)a.srv.updateLive(displayId,pos,false);
        }
    }
    private void edited(boolean save){
        selected=editor.select;
        if(save)commit();else adjusted();
    }
    void commit(){
        if(!pos.safe()||!a.canAdjust()){
            String reason=pos.safe()?"已锁定":pos.problem();
            pos=new Positions(saved);if(editor!=null)editor.set(pos);
            a.toast(reason);adjusted();return;
        }
        if(!pos.signature().equals(saved.signature())){
            undo.addFirst(saved);if(undo.size()>30)undo.removeLast();redo.clear();save();
        }else if(a.srv!=null&&a.srv.liveDraft())a.srv.updateLive(displayId,pos,true);
        adjusted();
    }
    private void save(){
        if(editor!=null)editor.warning="";
        saved=new Positions(pos);pos.save(p,key);forgetBootLayout();
        Display d=displayId<1?null:a.dm.getDisplay(displayId);
        if(Projector.eligible(d)&&key.equals(RangeService.layoutKey(d,Projector.pixels(d))))
            p.edit().putInt(key+"rotation",d.getRotation()).apply();
        if(a.srv!=null&&a.srv.active&&!a.srv.trial)a.srv.updateLive(displayId,pos,true);
    }
    private void history(boolean forward){
        if(!a.canAdjust())return;
        Deque<Positions> from=forward?redo:undo,to=forward?undo:redo;
        editor.cancel();
        while(!from.isEmpty()){
            Positions old=from.removeFirst();
            if(old.safe()){to.addFirst(saved);boolean changed=pos.mask()!=old.mask()||pos.count>0||old.count>0;pos=old;
                if(!pos.shown(selected))selected=pos.first();
                editor.set(pos);editor.select=selected;save();adjusted();if(changed)a.reload();return;}
        }
        a.toast(forward?"没有可重做的调整":"没有可撤销的调整");
    }
    private void adjust(int j){
        if(!a.canAdjust())return;
        pos.adjust(selected,j==0?-step:j==1?step:0,j==2?-step:j==3?step:0,j==4?-1:j==5?1:0);
        commit();
    }
    // Only this non-editing action is available without the layout-edit lock.
    void startButton(LinearLayout row,String label){
        Button start=a.action(label,a.selected,a.onSelected,this::startDirect);
        start.setMinimumHeight(a.dp(49));a.add(row,start,0,WRAP,1,0);
    }
    private Display chosenDisplay(){
        Display d=displayId<1?null:a.dm.getDisplay(displayId);
        return Projector.eligible(d)&&displayName.equals(d.getName())&&
            key.equals(RangeService.layoutKey(d,Projector.pixels(d)))?d:null;
    }
    private void startDirect(){
        RangeService s=a.srv;
        if(s==null){a.toast("等待读车服务");return;}
        if(s.active&&!s.trial){a.toast("仪表正在投射");return;}
        boolean locked=s.moving();
        Display d=chosenDisplay();
        if(d==null){
            if(locked)a.toast("请停车后先选好副屏和数字位置");
            else if(displayId<1)choose();
            else{forgetBootLayout();a.toast("副屏已变化，请重新选择");}
            return;
        }
        if(overlay&&!Settings.canDrawOverlays(a)){
            if(locked)a.toast("请停车后先授权悬浮窗");else a.overlays();
            return;
        }
        if(!pos.safe()){a.toast(pos.problem());return;}
        if(!s.dataReady(SystemClock.elapsedRealtime(),pos)){
            a.toast("等待所选项目的有效读数，示例不会投射");return;
        }
        if(!s.show(d,overlay,pos,false)){a.toast(s.notice);return;}
        if(!locked)a.notifications();
    }
    private void trial(){
        if(!a.canAdjust())return;
        if(a.srv==null){a.toast("等待读车服务");return;}
        if(displayId<1){choose();return;}
        if(!pos.safe()){a.toast(pos.problem());return;}
        if(overlay&&!Settings.canDrawOverlays(a)){a.overlays();return;}
        a.confirm("停车试投","在屏幕 "+displayId+" 上显示 10 秒定位短线。请确保已停车，确认位置避开原车提示。","已停车，试投",()->{
            if(a.srv==null||!a.canAdjust())return;
            Display d=chosenDisplay();
            if(d==null){a.toast("副屏已变化，请重新选择");forgetBootLayout();return;}
            if(!a.srv.show(d,overlay,pos,true))a.toast(a.srv.notice);
        });
    }
    void sourceChoice(LinearLayout body){
        int selected=Engine.socChoice(a.value("socInput",0));
        TextView current=a.selector(body,"动力电量来源",Engine.SOC_CHOICES[selected],()->{
            if(!a.canAdjust())return;
            a.options("选择动力电量来源",Engine.SOC_CHOICES,selected,i->{
                if(i==selected)return;
                String text=i==0?"优先使用主电量。只有本次主电量无效时才选备用电量。":
                    "仅读取所选电量计算纯电续航。该路无有效读数时，纯电公里数留空。请先与原车电量核对。";
                a.confirm("改为「"+Engine.SOC_CHOICES[i]+"」？",text+"\n更改电量通道会重置当前油耗进度并清除容量样本及基准。已采用的能耗和手动参数会保留。",
                    "确认切换",()->{if(a.canAdjust()){a.change("socInput",i);a.reload();}});
            });
        });
        current.setTag("socInput");
        a.status(body,()->{
            Engine.Frame f=a.srv==null?null:a.srv.raw;
            if(f==null||!f.fresh(SystemClock.elapsedRealtime()))return "等待本次车况，同屏可对照主电量和备用电量";
            boolean conflict=f.has(Signal.SOC)&&f.has(Signal.SOC_ALT)&&Math.abs(f.get(Signal.SOC)-f.get(Signal.SOC_ALT))>1;
            return "主电量 "+f.describe(Signal.SOC,false)+"　备用电量 "+f.describe(Signal.SOC_ALT,false)+
                  "　·　"+(!Double.isFinite(f.soc)?"当前未采用":f.socField==Signal.SOC?"采用主电量":"采用备用电量")+
                  (conflict?"\n两路相差超过 1 个百分点，请与原车电量核对。":"");
        });
    }
    void insight(){
        RangeService s=a.srv;if(s==null){a.toast("读车服务未连接");return;}
        long now=SystemClock.elapsedRealtime();Engine.Frame frame=s.raw;
        String time=new java.text.SimpleDateFormat("HH:mm:ss",Locale.CHINA).format(new Date());
        String header="读数快照　"+time+"\n"+RangeInsight.parked(frame,now,s.moving()||!s.parked());
        ScrollView sc=new ScrollView(a);LinearLayout b=form();sc.addView(b);
        b.setBackgroundColor(a.panel);
        a.label(b,header,16,a.secondary);
        Engine.Pair current=frame!=null&&frame.fresh(now)?s.live:Engine.NONE;
        for(int i=0;i<Positions.BASE;i++){
            String key=i==0?"纯电续航":i==1?"燃油续航":"估算剩余油量";
            String value=i==2?(current.liters.isEmpty()?"—":current.liters):km(current.value(i));
            TextView head=a.label(b,key+"　"+value,19,a.accent);
            head.setTypeface(Typeface.DEFAULT_BOLD);
            a.label(b,RangeInsight.why(s.engine,s.params,frame,now,i),17,a.text);
        }
        a.label(b,s.engine.learning,15,a.secondary);
        a.label(b,"综合折算油耗与原车里程只供对照。公式使用实际精度运算，展示值保留最多两位小数。",14,a.secondary);
        new AlertDialog.Builder(a).setTitle("续航计算明细").setView(sc)
            .setNeutralButton("刷新",(d,k)->insight()).setNegativeButton("续航参数",(d,k)->params())
            .setPositiveButton("关闭",null).show();
    }
    String rates(){
        RangeService s=a.srv;if(s==null)return "等待读车";
        Engine.Frame f=s.raw;Engine.Params q=s.params;
        Engine.Pair current=f!=null&&f.fresh(SystemClock.elapsedRealtime())?s.live:Engine.NONE;
        return "动态纯电　"+km(current.e)+"　　动态燃油　"+km(current.g)+
            "\n电耗　"+rate(s.engine.rateE(q),q.userE,"kWh/100 km")+s.engine.grade.detail(true)+
            "\n油耗　"+rate(s.engine.rateG(q),q.userG,"L/100 km")+s.engine.grade.detail(false)+
            (!current.liters.isEmpty()?"\n剩余燃油约 "+current.liters+(q.calibrated()?"（已校准）":"（按百分比）"):"")+
            "\n"+s.engine.learning;
    }
    private static String rate(double rate,double manual,String unit){
        return Double.isFinite(rate)?Signal.number(rate)+" "+unit+(manual>0?"（手填）":"（学习记忆）"):"未获取";
    }
    private EditText[] fields(LinearLayout box,String[] titles,double[] vals,int optional){
        EditText[] fields=new EditText[vals.length];
        for(int i=0;i<vals.length;i++){
            LinearLayout row=a.row(box);a.add(row,a.line(titles[i],16,a.text),0,WRAP,1.9f,0);
            EditText t=new EditText(a);t.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            t.setTextColor(a.text);t.setSingleLine();t.setSelectAllOnFocus(true);t.setContentDescription(titles[i]);
            if(i<optional&&vals[i]==0)t.setHint("留空");else t.setText(Engine.editable(vals[i]));
            fields[i]=a.add(row,t,0,a.dp(52),1,0);
        }
        return fields;
    }
    private LinearLayout form(){LinearLayout b=a.box(true);b.setPadding(a.dp(18),a.dp(8),a.dp(18),a.dp(8));return b;}
    private void formDialog(String name,LinearLayout b,EditText[] fields,double[] min,double[] max,int optional,boolean clean,java.util.function.Predicate<double[]> accept){
        ScrollView sc=new ScrollView(a);sc.addView(b);
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(name).setView(sc)
            .setPositiveButton("保存",null).setNegativeButton("取消",null);
        if(clean)builder.setNeutralButton("清除记忆",null);
        AlertDialog d=builder.create();d.show();
        if(clean)d.getButton(-3).setOnClickListener(v->a.confirm("清除记忆","只清除本车油耗、电耗记忆及油耗进度。保留电池容量样本与手填参数。","清除",()->{
            if(a.srv!=null)a.srv.reset();d.dismiss();
        }));
        d.getButton(-1).setOnClickListener(v->{
            if(!a.canEdit())return;
            double[] data=new double[fields.length];
            for(int i=0;i<fields.length;i++){
                String t=fields[i].getText().toString().trim().replace(',','.');
                data[i]=t.isEmpty()&&i<optional?0:Engine.parseInput(t,min[i],max[i]);
                if(!Double.isFinite(data[i])){
                    fields[i].setError("范围 "+Signal.number(min[i])+"–"+Signal.number(max[i]));fields[i].requestFocus();return;
                }
            }
            if(accept.test(data))d.dismiss();
        });
    }
    private void measureFuel(EditText target){
        if(!a.canEdit())return;
        LinearLayout b=form();
        a.label(b,"两次加满之间应为稳定亏电混动，首尾电量接近，期间没有充电或额外加油。若有较长纯电路段，请勿采用这次结果。",16,a.text);
        EditText[] inputs=fields(b,new String[]{"两次加满之间的行驶里程（km）","第二次加满时补入的油量（L）"},new double[]{0,0},2);
        a.label(b,"油耗 = 补油升数 × 100 ÷ 行驶公里数。确认后填入上一个窗口，保存续航参数才会生效。",14,a.accent);
        formDialog("加满法测算亏电油耗",b,inputs,new double[]{1,.01},new double[]{5000,120},0,false,v->{
            double rate=Engine.refillRate(v[0],v[1]);
            if(!Double.isFinite(rate)){inputs[1].setError("油耗超出 2–35 L/100 km，请检查输入");return false;}
            target.setText(Signal.number(rate));
            a.toast("已填入 "+Signal.number(rate)+" L/100 km，确认后请保存参数");
            return true;
        });
    }
    void params(){
        if(!a.canEdit())return;
        final int profile=Profiles.current(p);
        Engine.Params q=RangeService.loadParams(p);LinearLayout b=form();
        EditText[] inputs=fields(b,new String[]{"实测亏电油耗（L/100 km）","固定纯电电耗（kWh/100 km）","校准点油量（%）","该点剩余燃油（L）",
            "电池容量（kWh）","纯电截止电量（%）","油箱容量（L）"},
            new double[]{q.userG,q.userE,q.markPct,q.markLiters,q.capacity,q.cutoff,q.liters},4);
        a.button(b,"用加满记录测算亏电油耗",()->measureFuel(inputs[0]));
        a.label(b,"前两项留空使用学习记忆。校准点需同时填写或同时留空。纯电截止电量与原车 5 km 学习保留点取较高值，不重复扣减。",14,a.secondary);
        a.label(b,"油耗需要累计 101 km 合格的低电量混动行程。经过核验的驻车点可以续学。首尾电量相差不超过 3 个百分点。",14,a.secondary);
        a.label(b,rates(),14,a.accent);
        formDialog("续航参数",b,inputs,new double[]{2,5,.01,.01,5,0,10},new double[]{35,80,99.99,119.99,150,60,120},4,true,v->{
            if(a.srv==null){a.toast("读车服务未就绪");return false;}
            if(profile!=Profiles.current(p)){a.toast("车辆档案已切换，请重新打开参数");return false;}
            Engine.Params x=new Engine.Params();x.userG=v[0];x.userE=v[1];x.markPct=v[2];x.markLiters=v[3];
            x.capacity=v[4];x.cutoff=v[5];x.liters=v[6];
            if(!x.legal()){inputs[3].setError("请填写完整校准点，剩余升数需小于油箱容量");return false;}
            if(a.srv.params.capacity!=x.capacity&&(a.srv.engine.reserve.hasHistory()||a.srv.engine.health.running()||a.srv.engine.health.count!=0||Double.isFinite(a.srv.engine.health.reference))){
                a.confirm("更改电池容量","当前档案的容量学习样本、对比基准和原车保留点记录会清空。油电耗记忆保留。","更改",()->{
                    if(a.srv!=null&&profile==Profiles.current(p)&&a.canEdit()){a.srv.save(x);a.reload();}
                });
                return true;
            }
            a.srv.save(x);a.reload();return true;
        });
    }
    private void exact(){
        if(!a.canAdjust())return;
        final int i=selected;LinearLayout b=form();
        EditText[] inputs=fields(b,new String[]{"中心横坐标（px）","中心纵坐标（px）","字号（px）"},
          new double[]{Math.round(pos.x[i]*pos.w),Math.round(pos.y[i]*pos.h),Math.round(pos.s[i]*pos.h)},0);
        formDialog(pos.label(i)+"位置",b,inputs,new double[]{0,0,1},new double[]{pos.w,pos.h,pos.h},0,false,v->{
            if(!a.canAdjust())return false;
            Positions next=new Positions(pos);next.set(i,(float)v[0]/pos.w,(float)v[1]/pos.h,(float)v[2]/pos.h);
            if(!next.safe()){a.toast(next.problem());return false;}
            pos.copyItem(i,next);commit();return true;
        });
    }
    String encode()throws JSONException{
        JSONArray list=new JSONArray();
        for(int i=0;i<(pos.custom()||pos.styled()?Positions.FIXED+pos.count:Positions.BASE);i++)list.put(new JSONObject().put("x",pos.x[i]).put("y",pos.y[i]).put("s",pos.s[i]));
        if(pos.styled())return new JSONObject().put("format","DuoRange.layout.5").put("mask",pos.mask()).put("items",list)
            .put("fields",pos.identifiers()).put("names",pos.showNames).put("marks",pos.keepMarks)
            .put("widgets",pos.designs()).toString(2);
        if(pos.count>0)return new JSONObject().put("format","DuoRange.layout.4").put("mask",pos.mask()).put("items",list)
            .put("fields",pos.identifiers()).put("names",pos.showNames).put("marks",pos.keepMarks).toString(2);
        if(pos.custom())return new JSONObject().put("format","DuoRange.layout.3").put("mask",pos.mask()).put("items",list).toString(2);
        return new JSONObject().put("format","DuoRange.layout.2").put("volume",pos.volume).put("items",list).toString(2);
    }
    void decode(String text)throws JSONException{
        if(!a.canAdjust())return;
        JSONObject o=LayoutJson.object(text);JSONArray list=o.getJSONArray("items");
        boolean old="DuoRange.layout.1".equals(o.getString("format"));
        boolean widgets="DuoRange.layout.5".equals(o.getString("format"));
        boolean custom=widgets||"DuoRange.layout.4".equals(o.getString("format"));
        boolean extended=custom||"DuoRange.layout.3".equals(o.getString("format"));
        Positions next=new Positions(pos);next.replace(java.util.Collections.emptyList());Arrays.fill(next.look,0);
        if(custom){
            if(!(o.get("fields") instanceof String)||!(o.get("names") instanceof Boolean)||!(o.get("marks") instanceof Boolean))
                throw new JSONException("自定义字段或显示选项无效");
            try{next.replace(CustomData.decode(o.getString("fields")));}
            catch(IllegalArgumentException bad){throw new JSONException("字段不支持或重复");}
            next.showNames=o.getBoolean("names");next.keepMarks=o.getBoolean("marks");
            if(!widgets&&next.count==0)throw new JSONException("没有自定义字段");
            if(widgets){
                if(!(o.get("widgets") instanceof String))throw new JSONException("组件格式错误");
                try{next.readDesigns(o.getString("widgets"));}catch(IllegalArgumentException invalid){throw new JSONException("未知组件");}
                if(!next.styled())throw new JSONException("没有组件样式");
            }
        }
        if(extended){
            if(o.length()!=(widgets?7:custom?6:3)||list.length()!=Positions.FIXED+next.count||!(o.get("mask") instanceof Integer)||
                o.getInt("mask")<=0||o.getInt("mask")>=(1<<(Positions.FIXED+1)))throw new JSONException("项目或位置数量不匹配");
        }else if(old?list.length()!=2||o.length()!=2:
           !"DuoRange.layout.2".equals(o.getString("format"))||o.length()!=3||list.length()!=3||!(o.get("volume") instanceof Boolean))
            throw new JSONException("位置文件不匹配");
        next.setMask(extended?o.getInt("mask"):old||o.getBoolean("volume")?7:3);
        if(extended&&next.mask()!=o.getInt("mask"))throw new JSONException("字段与启用状态不匹配");
        for(int i=0;i<list.length();i++){
            JSONObject v=list.getJSONObject(i);
            if(v.length()!=3||!(v.get("x") instanceof Number)||!(v.get("y") instanceof Number)||!(v.get("s") instanceof Number))
                throw new JSONException("位置必须是数字");
            double x=v.getDouble("x"),y=v.getDouble("y"),s=v.getDouble("s");
            if(!Engine.valid(x,0,1)||!Engine.valid(y,0,1)||!Engine.valid(s,next.minScale(i)-.000001,.180001))throw new JSONException("布局越界");
            next.set(i,(float)x,(float)y,(float)s);
        }
        if(old)next.placeVolume();
        if(!next.safe())throw new JSONException(next.problem());
        pos=next;if(!pos.shown(selected))selected=pos.first();if(editor!=null){editor.set(pos);editor.select=selected;}commit();a.showPage(Console.PAGE_LAYOUT);
    }
}
