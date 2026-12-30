package local.menglong.duorange;

import android.app.Dialog;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import static local.menglong.duorange.Console.*;
import static local.menglong.duorange.Signal.*;

/** Read-only display of this sample. No binding, file, query, saved copy or projection here. */
final class SignalSheet extends Dialog {
    private static final String[] FILTERS={"续航与驻车","全部","有读数","未获取"};
    private final MainActivity a;
    private final boolean slim,wide;
    private final Button[] filters=new Button[FILTERS.length];
    private final ArrayList<Cell> cells=new ArrayList<>();
    private final TextView heading,status,details,hint;
    private final TextView[] digits=new TextView[2],reason=new TextView[2];
    private final LinearLayout list;
    private final ScrollView sc;
    private final Button stop;
    private int filter;
    private Signal chosen;
    private Engine.Frame frame;
    private boolean reverse;

    SignalSheet(MainActivity host){
        super(host,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        a=host;
        int w=a.getResources().getConfiguration().screenWidthDp;
        slim=w<760||a.getResources().getConfiguration().screenHeightDp<565;
        wide=w>=1110;
        LinearLayout root=a.box(true);root.setBackgroundColor(a.base);
        int inset=a.dp(slim?8:18);root.setPadding(inset,inset,inset,inset);
        LinearLayout top=a.add(root,a.box(false),FILL,WRAP,0,slim?4:12);
        key(top,"返回",this::dismiss);
        heading=a.add(top,a.line("信号来源",slim?18:24,a.text),0,WRAP,1,0);
        heading.setTypeface(Typeface.DEFAULT_BOLD);heading.setPadding(a.dp(13),0,0,0);
        stop=key(top,"停止投射",a::stopProjection);stop.setTextColor(a.danger);
        status=a.add(root,a.line("",slim?14:16,a.secondary),FILL,WRAP,0,slim?4:12);
        sc=a.add(root,new ScrollView(a),FILL,0,1,0);
        sc.setFillViewport(true);LinearLayout content=a.box(true);sc.addView(content);
        LinearLayout stats=a.add(content,a.box(w<710),FILL,WRAP,0,slim?6:12);
        for(int i=0;i<2;i++){
            LinearLayout card=a.add(stats,a.box(true),w<710?FILL:0,WRAP,w<710?0:1,w<710?5:0);
            if(i==1&&w>=710)((LinearLayout.LayoutParams)card.getLayoutParams()).leftMargin=a.dp(12);
            card.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(11));card.setBackground(a.shape(a.surface,18));
            int tint=i==0?(a.dark?MINT:0xff00735b):(a.dark?GOLD:0xff90520d);
            digits[i]=a.add(card,a.line("",slim?19:23,tint),FILL,WRAP,0,4);
            digits[i].setTypeface(Typeface.DEFAULT_BOLD);
            reason[i]=a.add(card,a.line("",slim?14:16,a.secondary),FILL,WRAP,0,0);
        }
        LinearLayout bar=a.add(content,a.box(false),FILL,WRAP,0,10);
        for(int i=0;i<filters.length;i++){
            final int which=i;
            Button k=key(bar,FILTERS[i],()->choose(which));
            filters[i]=k;
            if(w<605){
                LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)k.getLayoutParams();
                p.width=0;p.weight=i==0?1.5f:1;
            }
        }
        hint=a.line("",15,a.secondary);
        if(!slim){
            a.add(bar,hint,0,WRAP,1,0);hint.setGravity(Gravity.END);
        }else a.add(content,hint,FILL,WRAP,0,5);
        list=a.add(content,a.box(true),FILL,WRAP,0,8);
        details=a.add(root,a.line("",slim?13:16,a.secondary),FILL,WRAP,0,0);
        details.setPadding(a.dp(7),a.dp(7),a.dp(7),a.dp(3));
        setContentView(root);
        setOnDismissListener(d->{if(a.signalSheet==this)a.signalSheet=null;});
        choose(0);
    }
    private Button key(LinearLayout row,String name,Runnable go){
        Button k=a.action(name,a.buttonColor,a.accent,go);k.setTextSize(slim?14:16);
        k.setPadding(a.dp(slim?9:19),0,a.dp(slim?9:19),0);
        a.add(row,k,WRAP,a.dp(slim?42:48),0,0);
        if(row.getChildCount()>1)((LinearLayout.LayoutParams)k.getLayoutParams()).leftMargin=a.dp(5);
        return k;
    }
    private final class Cell {
        final LinearLayout row;
        final TextView name,value,source;
        Signal field;
        Cell(LinearLayout line,boolean right){
            row=a.add(line,a.box(false),0,WRAP,1,0);
            if(right)((LinearLayout.LayoutParams)row.getLayoutParams()).leftMargin=a.dp(12);
            row.setMinimumHeight(a.dp(slim?44:49));row.setPadding(a.dp(12),a.dp(3),a.dp(12),a.dp(3));
            name=a.add(row,a.line("",slim?14:16,a.text),0,WRAP,1,0);
            value=a.add(row,a.line("",slim?14:17,a.accent),0,WRAP,1.15f,0);
            source=a.add(row,a.line("",slim?13:15,a.secondary),0,WRAP,1.12f,0);
            source.setGravity(Gravity.END);
            row.setOnClickListener(v->{chosen=field;bindValues();});
        }
        void render(Signal s){
            boolean selected=chosen==s;
            if(field!=s||row.isSelected()!=selected){
                row.setBackground(a.ripple(selected?a.selected:a.surface,13));row.setSelected(selected);
                field=s;name.setText(s.label);
            }
            boolean present=frame!=null&&frame.has(s);
            value.setTextColor(present?a.accent:a.muted);
            LayoutPage.setText(value,present?frame.describe(s,reverse):"未获取");
            LayoutPage.setText(source,present?frame.via(s):s.ordinal()<PLUGIN?"适配服务":"插件服务");
        }
    }
    void choose(int which){
        filter=which;chosen=null;
        for(int n=0;n<filters.length;n++){
            Button k=filters[n];a.highlight(k,n==which);k.setSelected(n==which);
        }
        bindValues();sc.scrollTo(0,0);
    }
    int shown(){return cells.size();}
    private void bindValues(){
        Signal[] fields=filter==0?ReadCheck.fields():Signal.ALL;
        ArrayList<Signal> show=new ArrayList<>();
        for(Signal s:fields){
            boolean got=frame!=null&&frame.has(s);
            if(filter==2&&!got||filter==3&&got)continue;
            show.add(s);
        }
        if(cells.size()!=show.size()){
            cells.clear();list.removeAllViews();
            LinearLayout line=null;
            for(int i=0;i<show.size();i++){
                boolean right=wide&&i%2!=0;
                if(!right)line=a.add(list,a.box(false),FILL,WRAP,0,6);
                cells.add(new Cell(line,right));
            }
            if(wide&&line!=null&&show.size()%2!=0)a.add(line,new Space(a),0,WRAP,1,0);
        }
        for(int i=0;i<show.size();i++)cells.get(i).render(show.get(i));
        LayoutPage.setText(hint,show.isEmpty()?(filter==3?"本帧全部有值":"当前没有有效读数"):
            show.size()+" 项　·　点任一行查看标识符");
        String text="整批、分段、订阅、补读和快读标注本帧来源。无效或过期的读数不会沿用。";
        if(chosen!=null){
            text=chosen.label+"　"+chosen.id+"　·　"+(frame==null?"未获取":frame.via(chosen));
            if(chosen==ORIG_G||chosen==ORIG_E||chosen==ORIG_ALL||chosen==EQUIV||chosen==PHEV_ALL)
                text+="　仅供对照";
        }
        LayoutPage.setText(details,text);
    }
    void refresh(){
        RangeService s=a.srv;
        if(!isShowing())return;
        if(a.isFinishing()||a.isDestroyed()||s!=null&&s.moving()){dismiss();return;}
        long now=SystemClock.elapsedRealtime();
        Engine.Frame f=s==null?null:s.raw;
        frame=f!=null&&f.fresh(now)?f:null;
        reverse=a.flag("reverse",true);
        stop.setVisibility(s!=null&&(s.active||s.sustained)?View.VISIBLE:View.GONE);
        LayoutPage.setText(heading,"信号来源　"+(frame==null?0:frame.count())+" / "+ALL.length);
        LayoutPage.setText(status,frame==null?(s==null?"等待读车服务":s.status):
            "完整帧 "+(now-frame.time)+" ms 前　·　"+RangeInsight.parked(frame,now,!s.parked())+
            "　·　适配服务 "+frame.count(0,PLUGIN)+" / "+PLUGIN+"　·　插件 "+frame.count(PLUGIN,ALL.length)+" / "+PLUGIN_IDS.length);
        Engine.Pair pair=frame==null?Engine.NONE:s.engine.calc(frame,s.params,now);
        for(int n=0;n<2;n++){
            String val=n==0?pair.e:pair.g;
            LayoutPage.setText(digits[n],(n==0?"纯电续航　":"燃油续航　")+(val.isEmpty()?"—":val+" km"));
            LayoutPage.setText(reason[n],s==null?"等待读车服务":RangeInsight.why(s.engine,s.params,frame,now,n));
        }
        bindValues();
    }
}
