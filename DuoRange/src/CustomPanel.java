package local.menglong.duorange;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static local.menglong.duorange.Console.*;

/** A draft belongs to the dialog. Only Apply changes the stored screen layout. */
final class CustomPanel extends Dialog {
    private final MainActivity a;
    private final int profile;
    final ArrayList<CustomData.Field> items=new ArrayList<>();
    private final LinearLayout rows;
    private final TextView title,note;
    private final Button add,layout;
    private int style=-1;
    private final Console.SwitchRow names,marks,align,only;
    private final Example example;
    CustomPanel(MainActivity host){
        super(host,android.R.style.Theme_Material_Dialog_NoActionBar);a=host;
        profile=Profiles.current(a.pref);Positions pos=a.layout.pos;
        for(int i=0;i<pos.count;i++)items.add(pos.fields[i]);
        LinearLayout root=a.box(true);
        int pad=a.dp(a.narrow?12:20);
        root.setPadding(pad,pad,pad,pad);root.setBackground(a.shape(a.panel,24));
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        LinearLayout top=a.row(root);
        a.add(top,a.action("取消",0,a.accent,this::dismiss),WRAP,a.dp(48),0,0);
        title=a.add(top,a.line("",a.narrow?16:21,a.text),0,WRAP,1,0);
        title.setGravity(Gravity.CENTER);title.setTypeface(Typeface.DEFAULT_BOLD);
        a.add(top,a.action("应用",a.selected,a.onSelected,this::apply),WRAP,a.dp(48),0,0);
        ScrollView sc=a.add(root,new ScrollView(a),FILL,WRAP,0,0);
        LinearLayout body=a.column();sc.addView(body);
        LinearLayout[] panes=a.columns(body,.53f);
        LinearLayout left=panes[0],right=panes[1];
        a.heading(left,"投射顺序");
        rows=a.add(left,a.column(),FILL,WRAP,0,0);
        add=a.button(left,"添加数据",()->{if(editable())a.readings();});
        a.button(left,"使用原版四项",this::defaults);
        a.info(left,"保存后点「参数小组件」选择圆环、信息条或图标，分别设置样式和位置。");
        a.heading(right,"文字样式 · 仅供预览");
        example=a.add(right,new Example(),FILL,a.dp(192),0,8);
        layout=a.button(right,"看图选投射布局",this::chooseLayout);
        names=a.switchRow(right,"左侧显示名称",pos.showNames);
        marks=a.switchRow(right,"缺少读数时显示短横线",pos.keepMarks);
        align=a.switchRow(right,"自动排布位置",pos.count==0);
        only=a.switchRow(right,"只投射自定义数据",(pos.mask()&((1<<Positions.FIXED)-1))==0);
        for(Console.SwitchRow key:new Console.SwitchRow[]{names,marks,align,only})
            key.setOnClickListener(v->{if(editable()){key.toggle();if(key==align){style=-1;layout.setText("看图选投射布局");}example.invalidate();}});
        note=a.info(right,"");setContentView(root);render();
        setOnDismissListener(d->{if(a.customPanel==this)a.customPanel=null;});
    }
    private boolean editable(){return isShowing()&&profile==Profiles.current(a.pref)&&a.canAdjust();}
    private void chooseLayout(){
        if(!editable())return;
        Positions preview=new Positions(a.layout.pos);
        preview.replace(items);preview.showNames=names.isChecked();
        if(only.isChecked())preview.setMask(0);
        else if((preview.mask()&1023)==0)preview.setMask(7);
        if(preview.mask()==0){a.toast("请先添加数据");return;}
        a.chooseCards("选择投射布局",VisualPicker.LAYOUT,style,preview,i->{
            if(!editable())return;
            style=i;align.setChecked(true);layout.setText("排布 · "+VisualPicker.LAYOUT[i]);
        });
    }
    private void defaults(){
        if(!editable())return;
        Runnable set=()->{
            if(!editable())return;
            items.clear();items.addAll(CustomData.decode("main.SOC,main.ORIG_E,main.AUX,main.OUT"));
            align.setChecked(true);render();
        };
        if(items.isEmpty())set.run();
        else a.confirm("替换这次选择？","将使用动力电量、原车电续航、低压电池和车外温度。","替换",set);
    }
    boolean include(CustomData.Field field){
        if(field==null||!editable())return false;
        if(items.contains(field)){a.toast("已选择这项数据");return false;}
        if(items.size()>=CustomData.MAX){a.toast("已添加全部可选数据");return false;}
        items.add(field);render();return true;
    }
    private void reorder(int from,int to){
        if(!editable()||from==to||from<0||from>=items.size()||to>=items.size())return;
        CustomData.Field item=items.remove(from);
        if(to>=0)items.add(to,item);
        render();
    }
    private Button move(LinearLayout parent,String symbol,String description,boolean enabled,int from,int to){
        Button b=a.action(symbol,a.searchBg,to<0?a.danger:a.accent,()->reorder(from,to));
        b.setContentDescription(description);b.setEnabled(enabled);b.setAlpha(enabled?1f:.3f);
        b.setPadding(0,0,0,0);b.setTextSize(to<0?15:21);
        a.add(parent,b,a.dp(to<0?55:42),a.dp(44),0,0);
        ((LinearLayout.LayoutParams)b.getLayoutParams()).leftMargin=a.dp(5);
        return b;
    }
    private void render(){
        title.setText((a.narrow?"自定义":"自定义数据投射")+"　"+items.size()+" 项");
        rows.removeAllViews();
        if(items.isEmpty())a.info(rows,"可以从当前已读到的数据或全部字段中添加。");
        boolean pending=false,climate=false;
        for(int i=0;i<items.size();i++){
            CustomData.Field field=items.get(i);
            pending|=field.group==4||field.group==5&&field.index>=3;climate|=field.group==3;
            LinearLayout r=a.cell(rows,58);
            TextView name=a.add(r,a.line((i+1)+"　"+field.label,a.narrow?15:16,a.text),0,WRAP,1,0);
            name.setTag("custom-field-"+i);
            move(r,"↑","上移 "+field.label,i>0,i,i-1);
            move(r,"↓","下移 "+field.label,i<items.size()-1,i,i+1);
            move(r,"移除","移除 "+field.label,true,i,-1);
        }
        add.setEnabled(items.size()<CustomData.MAX);add.setAlpha(add.isEnabled()?1:.45f);
        String hint=(items.size()>6?"这里预览前六项。":"")+"按可用空间自动分列。每项均可单独移动和缩放。";
        if(climate&&!a.flag("dockSignals",false))hint+="\n空调补读尚未开启。";
        if(pending&&!a.flag(Profiles.key(a.pref,"driveVerified"),false))hint+="\n请先在「动力读数与投射选择」核对扩展信号与单位。";
        note.setText(hint);example.invalidate();
    }
    private void apply(){
        if(!editable())return;
        if(!a.layout.selectFields(items,names.isChecked(),marks.isChecked(),align.isChecked(),only.isChecked(),style))return;
        dismiss();a.showPage(PAGE_LAYOUT);
    }
    private final class Example extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Example(){
            super(CustomPanel.this.a);
            setBackground(a.shape(0xff101a28,18));setContentDescription("自定义行示例，应用后可在仪表与屏幕独立调整");
        }
        @Override protected void onDraw(Canvas c){
            int count=Math.min(6,items.size());
            if(count==0){
                paint.setTextSize(a.dp(17));paint.setTextAlign(Paint.Align.CENTER);paint.setColor(0xffb4c0ce);
                c.drawText("添加后在这里预览",getWidth()/2f,getHeight()/2f,paint);return;
            }
            float spacing=Math.min(a.dp(38),(getHeight()-a.dp(18))/(float)count);
            float size=Math.min(Math.min(spacing*.65f,a.dp(19)),(getWidth()-a.dp(26))/15.9f);
            for(int i=0;i<count;i++){
                CustomData.Field field=items.get(i);
                String value=CustomData.text(field,field.preview(),names.isChecked());
                Projector.paintDigit(c,paint,value,Positions.FIXED+i,getWidth()/2f,getHeight()*.5f+(i-(count-1)*.5f)*spacing,size);
            }
        }
    }
}
