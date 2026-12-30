package local.menglong.duorange;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static local.menglong.duorange.Console.*;
import static local.menglong.duorange.WidgetLook.*;

/** Apply commits a design. A parked live session can show a reversible draft. */
final class WidgetStudio extends Dialog {
    private static final int[] ORDER={ICON,LEVEL,STEEL,WidgetLook.GOLD,RACING,BLUE,NIGHT,RED,TILES,LIGHT,ARC,BLOCK,TEXT};
    private static final String[] QUICK={"fixed.9","fixed.4","fixed.6","fixed.8","estimate.0","fixed.3","fixed.5","fixed.7",
        "main.SPEED","main.SOC","main.TANK","main.EV","main.GAS","main.TRIP_EV","main.TRIP_GAS","main.SLOPE","main.ALT",
        "main.HV","main.AMPS","main.AUX","main.ACCEL","main.OUT","fixed.0","fixed.1","fixed.2"};
    private final MainActivity a;
    private Positions draft;
    private final String origin;
    private final int profile;
    private final boolean wide;
    private final int cols;
    private final LinearLayout chips,grid,swatches;
    private final Button[] filters=new Button[FILTERS.length];
    private final Console.SwitchRow unit,caption,icon;
    private final TextView current,tip;
    private final Button remove;
    private final Sample hero;
    private final ScrollView sc;
    private final int thumbHeight;
    private final HorizontalScrollView rail;
    private AlertDialog listDialog;
    private int slot,filter;
    private int requested;
    private boolean changed;
    WidgetStudio(MainActivity owner,int focus){
        super(owner,android.R.style.Theme_Material_Dialog_NoActionBar);
        a=owner;profile=Profiles.current(a.pref);origin=a.layout.key;
        draft=new Positions(a.layout.pos);
        slot=draft.shown(focus)?focus:draft.first();
        requested=draft.look[slot];
        int w=a.getResources().getConfiguration().screenWidthDp,ht=a.getResources().getConfiguration().screenHeightDp;
        wide=w>=900;cols=w>=1250?3:w>=520?2:1;
        int pad=a.dp(wide?20:12);
        thumbHeight=ht>=770?100:ht>=600?82:74;
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        LinearLayout root=a.box(true);root.setBackground(a.shape(a.panel,26));root.setPadding(pad,pad,pad,pad);
        LinearLayout bar=a.row(root);
        a.add(bar,a.action("取消",0,a.accent,this::dismiss),WRAP,a.dp(46),0,0);
        TextView heading=a.add(bar,a.line("参数小组件",a.narrow?19:23,a.text),0,WRAP,1,0);
        heading.setGravity(Gravity.CENTER);heading.setTypeface(Typeface.DEFAULT_BOLD);
        Button apply=a.add(bar,a.action("应用",a.selected,Color.WHITE,this::apply),WRAP,a.dp(46),0,0);
        apply.setTag("widget-apply");
        LinearLayout strip=a.row(root);strip.setGravity(Gravity.CENTER_VERTICAL);
        rail=a.add(strip,new HorizontalScrollView(a),0,WRAP,1,0);rail.setHorizontalScrollBarEnabled(true);
        chips=a.box(false);rail.addView(chips);
        a.add(strip,a.action("＋ 添加",a.buttonColor,a.accent,()->choose(true)),WRAP,a.dp(45),0,0).setTag("widget-add");
        LinearLayout left,right;
        if(wide){
            LinearLayout columns=a.add(root,a.box(false),FILL,0,1,0);columns.setGravity(Gravity.TOP);
            ScrollView main=a.add(columns,new ScrollView(a),0,FILL,.348f,0);
            left=a.column();main.addView(left);
            right=a.add(columns,a.box(true),0,FILL,.652f,0);
            ((LinearLayout.LayoutParams)right.getLayoutParams()).leftMargin=a.dp(18);
            sc=new ScrollView(a);
        }else{
            sc=a.add(root,new ScrollView(a),FILL,0,1,0);
            left=a.column();sc.addView(left);right=left;
        }
        LinearLayout card=a.card(left);card.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(12));
        LinearLayout title=a.row(card);
        current=a.add(title,a.line("",18,a.text),0,WRAP,1,0);current.setTypeface(Typeface.DEFAULT_BOLD);
        a.add(title,a.action("更换数据",0,a.accent,()->choose(false)),WRAP,a.dp(42),0,0).setTag("widget-data");
        hero=a.add(card,new Sample(-1),FILL,a.dp(wide?Math.min(218,Math.max(150,ht/4)):142),0,0);
        hero.setContentDescription("选中的组件预览");
        tip=a.info(card,"");tip.setTextSize(14);tip.setPadding(a.dp(5),a.dp(7),a.dp(5),0);
        a.heading(left,"强调色");
        HorizontalScrollView colors=a.add(left,new HorizontalScrollView(a),FILL,WRAP,0,0);
        colors.setHorizontalScrollBarEnabled(false);
        swatches=a.box(false);colors.addView(swatches);
        for(int i=0;i<COLORS.length;i++){
            final int key=i;
            Swatch button=a.add(swatches,new Swatch(i),a.dp(49),a.dp(52),0,0);
            button.setContentDescription("颜色 · "+COLORS[i]);button.setTag("widget-color-"+i);
            button.setOnClickListener(v->{if(editable()&&requested!=0){requested=(requested&~240)|(key<<4);setStyle();}});
        }
        caption=a.switchRow(left,"显示名称",true);
        icon=a.switchRow(left,"显示图标",true);
        unit=a.switchRow(left,"显示单位",true);
        bind(caption,NO_TITLE);bind(icon,NO_ICON);bind(unit,NO_UNIT);
        remove=a.button(left,"移除当前组件",this::remove);remove.setTextColor(a.danger);
        LinearLayout tabs=a.add(right,a.box(false),FILL,WRAP,0,10);
        tabs.setBackground(a.shape(a.searchBg,15));tabs.setPadding(a.dp(3),a.dp(3),a.dp(3),a.dp(3));
        for(int i=0;i<FILTERS.length;i++){
            final int n=i;
            filters[i]=a.add(tabs,a.action(FILTERS[i],0,a.text,()->{filter=n;buildGrid();}),0,a.dp(43),i==1?1.38f:1,0);
            filters[i].setPadding(0,0,0,0);filters[i].setTextSize(w<600?12:15);filters[i].setTag("widget-group-"+i);
        }
        if(wide){a.add(right,sc,FILL,0,1,0);grid=a.box(true);sc.addView(grid);}
        else grid=a.add(right,a.box(true),FILL,WRAP,0,0);
        setContentView(root);
        setOnDismissListener(d->{if(listDialog!=null)listDialog.dismiss();if(a.widgetStudio==this){a.widgetStudio=null;if(a.srv!=null)a.srv.rollbackLive();}});
        buildGrid();select(slot);
    }
    private boolean editable(){return isShowing()&&a.canAdjust()&&profile==Profiles.current(a.pref)&&origin.equals(a.layout.key);}
    private void bind(Console.SwitchRow row,int flag){
        row.setOnClickListener(v->{if(row.isEnabled()&&editable()){requested^=flag;setStyle();}});
    }
    private void select(int item){
        slot=item;requested=draft.look[item];chips.removeAllViews();
        for(int i=0;i<draft.end();i++)if(draft.shown(i)){
            final int index=i;
            boolean active=i==item;
            Button b=a.add(chips,a.action(WidgetLook.title(draft,i),active?a.selected:a.surface,active?Color.WHITE:a.text,()->select(index)),WRAP,a.dp(45),0,0);
            b.setSelected(active);b.setTag("widget-slot-"+index);
            ((LinearLayout.LayoutParams)b.getLayoutParams()).rightMargin=a.dp(7);
            if(active)b.post(()->{if(b.getParent()==chips)rail.smoothScrollTo(Math.max(0,b.getLeft()-a.dp(15)),0);});
        }
        for(String id:QUICK)if(WidgetBinding.index(draft,id)<0){
            String label=id.equals("fixed.9")?"电机功率":WidgetBinding.title(id);
            Button b=a.add(chips,a.action("＋ "+label,a.buttonColor,a.accent,()->quick(id)),WRAP,a.dp(45),0,0);
            b.setContentDescription("快捷添加 "+label);b.setTag("quick-"+id);
            ((LinearLayout.LayoutParams)b.getLayoutParams()).rightMargin=a.dp(7);
        }
        refresh();
    }
    private void quick(String id){
        if(!editable())return;
        int style;
        switch(id){
            case "fixed.9":case "estimate.0":style=BLOCK;break;
            case "fixed.4":case "fixed.3":style=NIGHT;break;
            case "fixed.6":case "fixed.5":style=STEEL;break;
            case "fixed.8":case "fixed.7":style=RED;break;
            case "main.SPEED":style=RACING;break;
            case "main.SOC":case "main.TANK":style=LIGHT;break;
            case "main.TRIP_EV":case "main.TRIP_GAS":case "main.EV":case "main.GAS":style=LEVEL;break;
            default:style=ICON;
        }
        Positions attempt=new Positions(draft);
        try{
            int item=WidgetBinding.assign(attempt,-1,id,style);
            draft=attempt;changed=true;select(item);
        }catch(IllegalArgumentException full){a.toast(full.getMessage());}
    }
    private void change(int kind){
        if(!editable())return;
        requested=kind==TEXT?0:kind|(requested&~15);setStyle();
    }
    private void setStyle(){
        Positions temp=new Positions(draft);
        try{
            WidgetBinding.assign(temp,slot,WidgetBinding.id(draft,slot),requested);
            draft.copyItem(slot,temp);changed=true;
        }catch(IllegalArgumentException full){requested=draft.look[slot];a.toast(full.getMessage());}
        refresh();
    }
    private void remove(){
        if(!editable())return;
        if(Integer.bitCount(draft.mask()&1023)+draft.count<=1){a.toast("至少保留一项读数");return;}
        WidgetBinding.remove(draft,slot);changed=true;select(draft.first());
    }
    private void apply(){
        if(!editable())return;
        if(!draft.safe()){a.toast(draft.problem());return;}
        if(changed)a.layout.applyWidgets(draft,slot);
        dismiss();
    }
    private void refresh(){
        if(changed&&isShowing()&&a.srv!=null&&a.srv.active&&!a.srv.trial)
            a.srv.updateLive(a.layout.displayId,draft,false);
        current.setText(WidgetLook.title(draft,slot));
        hero.invalidate();
        int picked=kind(requested);
        tip.setText("示例预览 · "+NAMES[picked]+(picked==TEXT?"":" · "+COLORS[tint(requested)])+
            (slot<3&&picked>=LEVEL?"　刻度为余量 %":""));
        int unverified=slot==4||slot==6||slot==7||slot==8?1:0;
        if(slot>=Positions.FIXED&&draft.fields[slot-Positions.FIXED].group==4)unverified=1;
        if(unverified>0&&!a.flag(Profiles.key(a.pref,"driveVerified"),false))
            tip.append("\n请在「动力读数与投射选择」试读并核对单位，缺少信号时不显示真实数值。");
        boolean has=picked!=TEXT;
        for(int i=0;i<swatches.getChildCount();i++){
            View b=swatches.getChildAt(i);b.setSelected(tint(requested)==i);b.setAlpha(has?1:.45f);b.setEnabled(has);b.invalidate();
        }
        caption.setEnabled(has);icon.setEnabled(has);unit.setEnabled(has);
        caption.setChecked(has&&(requested&NO_TITLE)==0);icon.setChecked(has&&(requested&NO_ICON)==0);unit.setChecked(has&&(requested&NO_UNIT)==0);
        remove.setEnabled(Integer.bitCount(draft.mask()&1023)+draft.count>1);remove.setAlpha(remove.isEnabled()?1f:.42f);
        for(int j=0;j<grid.getChildCount();j++){
            LinearLayout r=(LinearLayout)grid.getChildAt(j);
            for(int k=0;k<r.getChildCount();k++)if(r.getChildAt(k) instanceof Tile)
                ((Tile)r.getChildAt(k)).sync();
        }
    }
    private void buildGrid(){
        for(int i=0;i<filters.length;i++){
            Button b=filters[i];b.setSelected(i==filter);b.setTextColor(i==filter?a.accent:a.secondary);
            b.setBackground(a.ripple(i==filter?a.surface:0,12));
        }
        grid.removeAllViews();LinearLayout row=null;int n=0;
        for(int style:ORDER){
            if(filter!=0&&FAMILY[style]!=filter)continue;
            if(n%cols==0)row=a.add(grid,a.box(false),FILL,WRAP,0,11);
            Tile tile=a.add(row,new Tile(style),0,WRAP,1,0);
            if(n%cols!=0)((LinearLayout.LayoutParams)tile.getLayoutParams()).leftMargin=a.dp(10);
            n++;
        }
        if(n%cols!=0)a.add(row,new View(a),0,1,cols-n%cols,0);
        if(wide)sc.scrollTo(0,0);
    }

    private final class Swatch extends View {
        final int i;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Swatch(int index){super(WidgetStudio.this.a);i=index;setFocusable(true);}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f;
            paint.setStyle(Paint.Style.FILL);
            if(i==0){
                paint.setShader(new SweepGradient(x,y,new int[]{0xffff6655,0xffffca58,0xff58eb9a,0xff29c5ff,0xff8365f8,0xffff6655},null));
                c.drawCircle(x,y,a.dp(15),paint);paint.setShader(null);
            }else{paint.setColor(INK[i]);c.drawCircle(x,y,a.dp(15),paint);}
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(a.dp(isSelected()?3:1));
            paint.setColor(isSelected()?a.accent:0x40808080);c.drawCircle(x,y,a.dp(isSelected()?19:15),paint);
        }
    }
    private final class Sample extends View {
        private final WidgetPainter renderer=new WidgetPainter();
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int style;
        Sample(int k){
            super(WidgetStudio.this.a);style=k;
            setBackground(a.shape(0xff08111e,14));setClipToOutline(true);
        }
        @Override protected void onDraw(Canvas c){
            float cx=getWidth()/2f,cy=getHeight()/2f;
            int spec=style<0?requested:style==TEXT?0:style|(tint(requested)<<4);
            if(style<0){
                ink.setStrokeWidth(1);ink.setColor(0xff132336);
                for(int i=1;i<8;i++)c.drawLine(getWidth()*i/8f,0,getWidth()*i/8f,getHeight(),ink);
                for(int j=1;j<5;j++)c.drawLine(0,getHeight()*j/5f,getWidth(),getHeight()*j/5f,ink);
            }
            String text=WidgetLook.example(draft,slot);
            if(spec==TEXT){
                float size=Math.min((cx-a.dp(12))/Positions.widthFactor(slot),cy*.68f);
                Projector.paintDigit(c,ink,text,slot,cx,cy,size);return;
            }
            float unit=Math.min((cx-a.dp(10))/WidgetLook.width(spec),(cy-a.dp(6))/WidgetLook.height(spec));
            renderer.draw(c,new Content(draft,slot,text,slot==0?720:slot<=2?600:-1,spec),cx,cy,unit);
        }
    }
    private final class Tile extends LinearLayout {
        final int choice;
        final Sample image;
        final TextView name,check;
        Tile(int i){
            super(WidgetStudio.this.a);choice=i;
            setOrientation(VERTICAL);int pad=a.dp(7);setPadding(pad,pad,pad,pad);
            image=a.add(this,new Sample(i),FILL,a.dp(thumbHeight),0,3);
            LinearLayout label=a.add(this,a.box(false),FILL,a.dp(29),0,0);
            name=a.add(label,a.line(NAMES[choice],15,a.text),0,WRAP,1,0);name.setPadding(a.dp(6),0,0,0);
            check=a.add(label,a.line("",15,Color.WHITE),a.dp(23),a.dp(23),0,0);
            check.setGravity(Gravity.CENTER);check.setTypeface(Typeface.DEFAULT_BOLD);
            setContentDescription(NAMES[i]);setTag("widget-look-"+i);setFocusable(true);
            setOnClickListener(v->change(choice));sync();
        }
        void sync(){
            boolean yes=kind(requested)==choice;
            GradientDrawable border=a.shape(a.surface,18);
            border.setStroke(a.dp(yes?3:1),yes?a.selected:a.separator);setBackground(border);
            setSelected(yes);name.setTextColor(yes?a.accent:a.text);
            check.setText(yes?"✓":"");check.setBackground(a.shape(yes?a.selected:a.searchBg,13));
            image.invalidate();
        }
    }
    private void choose(boolean adding){
        if(!editable())return;
        LinearLayout root=a.box(true);
        root.setPadding(a.dp(16),a.dp(12),a.dp(16),a.dp(4));
        EditText search=a.add(root,new EditText(a),FILL,a.dp(50),0,8);
        search.setTextColor(a.text);search.setHint("搜索车速、电量、转速、胎压…");search.setHintTextColor(a.muted);
        search.setTag("widget-search");search.setSingleLine();search.setTextSize(17);
        search.setBackground(a.shape(a.searchBg,15));search.setPadding(a.dp(13),0,a.dp(13),0);
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(62)});
        ArrayList<String> values=new ArrayList<>(),all=new ArrayList<>();
        for(int i=0;i<Positions.FIXED;i++)all.add("fixed."+i);
        for(CustomData.Field f:CustomData.catalog())all.add(f.id);
        ListView options=a.add(root,new ListView(a),FILL,a.dp(Math.max(138,Math.min(495,a.getResources().getConfiguration().screenHeightDp-290))),0,0);
        options.setTag("widget-sources");options.setDivider(new ColorDrawable(a.separator));options.setDividerHeight(1);
        BaseAdapter adapter=new BaseAdapter(){
            @Override public int getCount(){return values.size();}
            @Override public String getItem(int i){return values.get(i);}
            @Override public long getItemId(int i){return i;}
            @Override public boolean isEnabled(int i){return WidgetBinding.index(draft,getItem(i))<0;}
            @Override public boolean areAllItemsEnabled(){return false;}
            @Override public View getView(int i,View reuse,ViewGroup parent){
                String key=getItem(i);
                CustomData.Field item=CustomData.find(key);
                LinearLayout line=a.box(false);line.setMinimumHeight(a.dp(58));
                line.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));line.setAlpha(isEnabled(i)?1:.53f);
                a.add(line,a.line(WidgetBinding.title(key),17,a.text),0,WRAP,1,0);
                String hint=!isEnabled(i)?"已显示":item==null?"固定读数":ReadingBoard.GROUP[item.group];
                TextView sub=a.add(line,a.line(hint,15,a.secondary),WRAP,WRAP,0,0);sub.setGravity(Gravity.END);
                return line;
            }
        };
        values.addAll(all);options.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int old,int n){}
            public void onTextChanged(CharSequence s,int i,int old,int n){}
            public void afterTextChanged(Editable word){
                String q=SettingsDesign.normalized(word.toString());values.clear();
                for(String id:all){
                    CustomData.Field item=CustomData.find(id);
                    String group=item==null?"固定读数":ReadingBoard.GROUP[item.group];
                    if(SettingsDesign.normalized(WidgetBinding.title(id)+" "+id+" "+group).contains(q))values.add(id);
                }
                adapter.notifyDataSetChanged();
            }
        });
        listDialog=new AlertDialog.Builder(a).setTitle(adding?"添加参数组件":"选择替换数据").setView(root)
            .setNegativeButton("取消",null).show();
        listDialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        options.setOnItemClickListener((parent,v,i,key)->{
            if(!editable()||!adapter.isEnabled(i))return;
            String id=values.get(i);
            Positions attempt=new Positions(draft);
            int n;
            try{n=WidgetBinding.assign(attempt,adding?-1:slot,id,adding||requested==0?ICON:requested);}
            catch(IllegalArgumentException failure){a.toast(failure.getMessage());return;}
            draft=attempt;changed=true;select(n);listDialog.dismiss();listDialog=null;
            if(id.startsWith("axle.")||id.startsWith("estimate.")&&id.charAt(id.length()-1)>='3')
                a.toast("扩展数据须先在动力读数中核对单位");
        });
    }
}
