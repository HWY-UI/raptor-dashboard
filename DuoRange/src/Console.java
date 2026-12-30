package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.*;

/** Native head-unit settings shell. Only this activity has controls. */
abstract class Console extends Activity {
    static final int PAGE_HOME=0,PAGE_LAYOUT=1,PAGE_LEARN=2,PAGE_SOUND=3,PAGE_EXTERIOR=4,PAGE_CLIMATE=5,
        PAGE_VEHICLE=6,PAGE_FACTORY=7,PAGE_FILES=8,PAGE_UPDATES=9,PAGE_ABOUT=10;
    static final String[] MENU={"运行与连接","仪表与屏幕","自学习","自定义音效","车辆外放",
            "空调悬浮条","车辆数据","长城工厂模式","传文件","软件更新","关于与支持"};
    static final int FILL=-1,WRAP=-2;
    static final int MINT=Projector.ELECTRIC,GOLD=Projector.FUEL;
    int base,panel,surface,text,secondary,accent,onAccent,selected,onSelected,buttonColor,muted,track,danger;
    boolean dark,compact,narrow;
    private int navIcon;
    
    static final String[] SPACING={"标准","紧凑总览","大号触控"};
    VisualPicker visualPicker;
    void chooseCards(String title,String[] names,int selected,Positions pos,java.util.function.IntConsumer apply){
        if(!canEdit()||visualPicker!=null||isFinishing()||isDestroyed())return;
        visualPicker=new VisualPicker(this,title,names,selected,pos,apply);
        visualPicker.show();
        visualPicker.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(20),dp(1050)),WRAP);
    }
    void navLayout(){chooseCards("中控菜单布局",SPACING,value("railMode",0),null,i->change("railMode",i));}
    private final Button[] tabs=new Button[MENU.length];
    private TextView title,brand;
    private ScrollView pageScroll;
    private LinearLayout container;
    Button emergency;
    SharedPreferences pref;
    int page;
    final List<Runnable> bindings=new ArrayList<>();
    abstract void buildPage(int id,LinearLayout body);
    abstract void stopProjection();
    abstract boolean canEdit();
    abstract void refresh();
    abstract void settingsChanged(String key);
    void leaving(){}
    int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    int tone(int day,int night){return dark?night:day;}
    int railColor,separator,searchBg,positive;
    boolean wide;
    private int railPx;
    int contentWidthDp(){
        int width=getResources().getConfiguration().screenWidthDp;
        return width-Math.round(railPx/getResources().getDisplayMetrics().density)-2*SettingsDesign.gutters(width);
    }
    boolean shellNight(){return Appearance.night(this,pref);}
    void palette(){
        dark=shellNight();
        int theme=getResources().getIdentifier(dark?"Duo":"DuoLight","style",getPackageName());
        if(theme!=0)setTheme(theme);
        boolean green=flag("railMint",false);
        base=tone(0xfff2f2f7,0xff060608);
        railColor=tone(0xfffafafc,0xff141416);
        panel=tone(0xfff2f2f7,0xff111113);surface=tone(0xffffffff,0xff1c1c1e);
        text=tone(0xff101014,0xfff7f7fa);secondary=tone(0xff62626b,0xffb5b5bf);
        accent=green?tone(0xff007664,0xff62dec4):tone(0xff0069de,0xff53a7ff);
        selected=green?0xff008674:0xff0876ed;
        onAccent=onSelected=Color.WHITE;
        muted=tone(0xff797981,0xff9999a2);track=tone(0xffd8d8dd,0xff414144);
        buttonColor=green?tone(0xffdff6ef,0xff193731):tone(0xffe2efff,0xff132d4c);
        danger=tone(0xffcb292d,0xffff6961);positive=tone(0xff168645,0xff45dc7b);
        separator=tone(0xffdddde2,0xff38383a);searchBg=tone(0xffebebef,0xff272729);
        getWindow().setStatusBarColor(base);getWindow().setNavigationBarColor(base);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    Drawable mark(int kind,int edge,int ink){return new SettingsArt.Mark(this,kind,edge,ink);}
    final class Column extends LinearLayout{
        Column(){super(Console.this);setOrientation(VERTICAL);}
    }
    LinearLayout column(){return new Column();}
    final class CellList extends LinearLayout {
        private final Paint rule=new Paint();
        CellList(){
            super(Console.this);setOrientation(VERTICAL);setBackground(shape(surface,18));
            setClipToOutline(true);rule.setColor(separator);rule.setStrokeWidth(1);
        }
        @Override protected void dispatchDraw(Canvas c){
            super.dispatchDraw(c);
            boolean first=true;
            for(int i=0;i<getChildCount();i++){
                View v=getChildAt(i);if(v.getVisibility()==GONE)continue;
                if(!first)c.drawLine(dp(18),v.getTop()+.5f,getWidth(),v.getTop()+.5f,rule);
                first=false;
            }
        }
    }
    LinearLayout list(LinearLayout parent){
        if(!(parent instanceof Column))return parent;
        int n=parent.getChildCount();
        if(n>0&&parent.getChildAt(n-1) instanceof CellList)return (LinearLayout)parent.getChildAt(n-1);
        return add(parent,new CellList(),FILL,WRAP,0,10);
    }
    LinearLayout section(LinearLayout parent,String label){
        heading(parent,label);return add(parent,new CellList(),FILL,WRAP,0,10);
    }
    LinearLayout[] columns(LinearLayout parent,float start){
        if(!wide)return new LinearLayout[]{parent,parent};
        LinearLayout r=add(parent,box(false),FILL,WRAP,0,4);r.setGravity(Gravity.TOP);
        LinearLayout first=add(r,column(),0,WRAP,start,0);
        LinearLayout last=add(r,column(),0,WRAP,1-start,0);
        ((LinearLayout.LayoutParams)last.getLayoutParams()).leftMargin=dp(22);
        return new LinearLayout[]{first,last};
    }
    GradientDrawable shape(int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));return d;
    }
    Drawable ripple(int color,int r){
        return new RippleDrawable(ColorStateList.valueOf(tone(0x16263041,0x27ffffff)),shape(color,r),shape(Color.WHITE,r));
    }
    LinearLayout box(boolean vertical){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(vertical?Gravity.TOP:Gravity.CENTER_VERTICAL);return l;
    }
    <T extends View>T add(LinearLayout parent,T child,int w,int h,float weight,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(w,h,weight);
        lp.bottomMargin=dp(gap);parent.addView(child,lp);return child;
    }
    LinearLayout row(LinearLayout parent){return add(parent,box(false),FILL,WRAP,0,6);}
    LinearLayout card(LinearLayout parent){
        LinearLayout b=add(parent,box(true),FILL,WRAP,0,6);
        b.setBackground(shape(surface,18));b.setPadding(dp(14),dp(12),dp(14),dp(10));return b;
    }
    TextView line(String s,float size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(1),1);return t;
    }
    TextView label(LinearLayout parent,String s,int size,int color){
        TextView t=line(s,size,color);
        t.setPadding(dp(12),dp(8),dp(12),dp(6));t.setTextIsSelectable(false);
        add(parent,t,FILL,WRAP,0,0);return t;
    }
    TextView info(LinearLayout b,String s){return label(b,s,15,secondary);}
    TextView heading(LinearLayout b,String s){
        TextView t=label(b,s,15,secondary);
        t.setPadding(dp(14),dp(10),dp(10),dp(8));t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    void watch(Runnable r){bindings.add(r);r.run();}
    TextView status(LinearLayout parent,Supplier<String> source){
        TextView t=info(parent,"");watch(()->{String s=source.get();if(!s.contentEquals(t.getText()))t.setText(s);});return t;
    }
    Button action(String title,int color,int ink,Runnable click){
        Button v=new Button(this);v.setAllCaps(false);v.setStateListAnimator(null);v.setElevation(0);
        v.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        v.setMinWidth(0);v.setMinimumWidth(0);v.setMinHeight(0);v.setMinimumHeight(0);
        v.setTextSize(16);v.setText(title);v.setTextColor(ink);v.setLetterSpacing(0);
        v.setTypeface(Typeface.create("sans-serif-medium",0));v.setGravity(Gravity.CENTER);
        v.setBackgroundTintList(null);v.setBackground(ripple(color,14));v.setPadding(dp(12),dp(8),dp(12),dp(8));
        v.setOnClickListener(view->click.run());return v;
    }
    Button button(LinearLayout parent,String s,Runnable f){
        boolean vertical=parent.getOrientation()==LinearLayout.VERTICAL;
        LinearLayout host=vertical?list(parent):parent;
        boolean cell=host instanceof CellList;
        Button b=action(s,cell?0:buttonColor,accent,()->{
            if(s.equals("停止仪表")||s.equals("我知道了")||canEdit())f.run();
        });
        b.setMinimumHeight(dp(cell?(narrow?53:58):49));
        if(cell){
            b.setTextSize(narrow?16:17);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            b.setCompoundDrawablePadding(dp(10));b.setPadding(dp(18),dp(9),dp(14),dp(9));
            b.setCompoundDrawables(null,null,mark(SettingsArt.Mark.CHEVRON,18,muted),null);
            b.setBackground(ripple(0,0));
        }else if(!vertical){
            b.setPadding(dp(narrow?5:10),dp(8),dp(narrow?5:10),dp(8));
        }
        if(vertical)add(host,b,FILL,WRAP,0,cell?0:8);
        else{
            add(host,b,0,WRAP,1,0);
            if(host.getChildCount()>1)((LinearLayout.LayoutParams)b.getLayoutParams()).leftMargin=dp(narrow?4:8);
        }
        return b;
    }
    void highlight(Button b,boolean primary){
        boolean row=b.getParent() instanceof CellList;
        b.setBackground(ripple(primary?selected:buttonColor,row?0:14));
        b.setTextColor(primary?onSelected:accent);
        if(row)b.setCompoundDrawables(null,null,mark(SettingsArt.Mark.CHEVRON,18,primary?Color.WHITE:secondary),null);
    }
    Drawable icon(int id,int color,int edge){
        int rid=getResources().getIdentifier("menu"+id,"drawable",getPackageName());
        if(rid==0)return null;
        Drawable im=getDrawable(rid).mutate();im.setTint(color);im.setBounds(0,0,dp(edge),dp(edge));return im;
    }
    private View[] spaces;
    private EditText search;
    private TextView emptySearch;
    private ImageButton resetSearch;
    private ScrollView sideScroll;
    private TextView signal;
    private int shownState=-1;
    private final String[] states={"未接入车况","已连接车辆","已驻车","行驶中","正在试投","正在投射"};
    void displayState(RangeService service){
        if(signal==null)return;
        int index=service==null?0:service.trial?4:service.active?5:service.moving()?3:
            service.parked()?2:service.raw!=null&&service.raw.fresh(SystemClock.elapsedRealtime())?1:0;
        if(index==shownState)return;
        shownState=index;
        int color=index==0?muted:index==3||index==4?tone(0xffbf6500,0xffff9f0a):positive;
        GradientDrawable d=shape(color,6);d.setBounds(0,0,dp(9),dp(9));
        signal.setCompoundDrawables(d,null,null,null);signal.setText(states[index]);
    }
    String[] appearanceOptions(){return new String[]{"跟随车机系统","浅色","深色","按时间切换"};}
    void appearance(){chooseCards("中控外观",appearanceOptions(),value("shellStyle",0),null,i->change("shellStyle",i));}
    private void configureSearch(LinearLayout rail){
        LinearLayout field=add(rail,box(false),FILL,dp(44),0,10);
        field.setPadding(dp(11),0,dp(3),0);field.setBackground(shape(searchBg,13));
        search=new EditText(this);
        search.setTextSize(16);search.setTextColor(text);search.setHint("搜索设置");
        search.setHintTextColor(muted);search.setBackground(null);search.setSingleLine(true);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setPadding(0,0,0,0);
        search.setCompoundDrawables(mark(SettingsArt.Mark.SEARCH,19,secondary),null,null,null);
        search.setCompoundDrawablePadding(dp(7));add(field,search,0,FILL,1,0);
        resetSearch=iconButton(SettingsArt.Mark.CLEAR,"清除搜索",()->{search.setText("");endSearch();},false);
        resetSearch.setVisibility(View.GONE);add(field,resetSearch,dp(42),FILL,0,0);
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence t,int start,int count,int after){}
            public void onTextChanged(CharSequence t,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable value){filterMenu(value.toString());}
        });
        search.setOnEditorActionListener((v,action,event)->{
            for(int i=0;i<tabs.length;i++)if(tabs[i].getVisibility()==View.VISIBLE){showPage(i);return true;}
            return false;
        });
    }
    private void filterMenu(String input){
        if(search==null||emptySearch==null)return;
        String q=SettingsDesign.normalized(input);
        boolean filtering=!q.isEmpty();
        resetSearch.setVisibility(input.length()>0?View.VISIBLE:View.GONE);
        int matches=0;
        for(int i=0;i<tabs.length;i++){
            boolean hit=SettingsDesign.matches(i,MENU[i],q);
            if(hit)matches++;
            tabs[i].setVisibility(hit?View.VISIBLE:View.GONE);
            if(spaces[i]!=null)spaces[i].setVisibility(filtering?View.GONE:View.VISIBLE);
        }
        emptySearch.setVisibility(matches==0?View.VISIBLE:View.GONE);
        if(sideScroll!=null)sideScroll.scrollTo(0,0);
    }
    boolean dismissSearch(){
        if(search==null||(!search.hasFocus()&&search.length()==0))return false;
        endSearch();return true;
    }
    private void endSearch(){
        if(search==null)return;
        if(search.hasFocus()){
            android.view.inputmethod.InputMethodManager input=getSystemService(android.view.inputmethod.InputMethodManager.class);
            if(input!=null)input.hideSoftInputFromWindow(search.getWindowToken(),0);
            search.clearFocus();
        }
        if(search.length()>0)search.setText("");
    }
    void lockSearch(boolean locked){
        if(search==null||search.isEnabled()!=locked)return;
        if(locked)endSearch();
        search.setEnabled(!locked);search.setAlpha(locked?.55f:1);
    }
    ImageButton iconButton(int type,String description,Runnable click,boolean fill){
        ImageButton im=new ImageButton(this);
        im.setImageDrawable(mark(type,22,type==SettingsArt.Mark.CLEAR?secondary:accent));
        im.setBackground(ripple(fill?surface:0,22));im.setContentDescription(description);
        im.setScaleType(ImageView.ScaleType.FIT_CENTER);im.setPadding(dp(10),dp(10),dp(10),dp(10));
        im.setOnClickListener(v->click.run());return im;
    }
    final class SidebarScroll extends ScrollView {
        private final boolean fit;
        private int last=-1;
        SidebarScroll(boolean compactRows){super(Console.this);fit=compactRows;}
        @Override protected void onMeasure(int width,int height){
            if(fit&&MeasureSpec.getMode(height)!=MeasureSpec.UNSPECIFIED){
                int room=MeasureSpec.getSize(height);
                int row=Math.max(dp(40),Math.min(dp(57),(room-3*dp(8)-tabs.length*dp(1))/tabs.length));
                if(last!=row){
                    last=row;
                    for(Button item:tabs){
                        if(item!=null&&item.getLayoutParams()!=null)item.getLayoutParams().height=row;
                    }
                }
            }
            super.onMeasure(width,height);
        }
    }
    void frame(int initial){
        palette();shownState=-1;
        Configuration c=getResources().getConfiguration();
        int width=c.screenWidthDp,height=c.screenHeightDp;
        compact=width<620;narrow=width<840;
        int spacing=Math.max(0,Math.min(2,value("railMode",0)));
        boolean tight=spacing==1,large=spacing==2;
        railPx=dp(SettingsDesign.sidebar(width,spacing));
        wide=SettingsDesign.columns(width,c.fontScale);
        int rowDp=SettingsDesign.rowHeight(spacing,height);
        navIcon=compact?24:large?36:tight?27:31;
        search=null;emptySearch=null;sideScroll=null;spaces=new View[MENU.length];
        LinearLayout root=box(compact),rail=box(true),categories=box(!compact),pane=box(true);
        root.setBackgroundColor(base);root.setFocusableInTouchMode(true);root.requestFocus();
        rail.setBackgroundColor(railColor);int navPad=dp(compact?10:width<840?10:16);
        rail.setPadding(navPad,dp(compact?4:8),navPad,dp(compact?4:10));
        LinearLayout top=add(rail,box(false),FILL,dp(compact?48:tight?54:64),0,compact?4:5);
        brand=line("自学习仪表",compact?20:narrow?18:24,text);
        brand.setTypeface(Typeface.DEFAULT_BOLD);brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(dp(7),0,0,0);brand.setSingleLine(true);brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        brand.setContentDescription("自学习仪表，点按切换中控菜单布局");
        brand.setOnClickListener(v->navLayout());
        LinearLayout identity=add(top,box(true),0,FILL,1,0);identity.setGravity(Gravity.CENTER_VERTICAL);
        add(identity,brand,FILL,WRAP,0,0);
        TextView custom=line("清欢定制",compact?11:12,secondary);
        custom.setPadding(dp(8),0,0,0);
        add(identity,custom,FILL,WRAP,0,0);
        add(top,iconButton(SettingsArt.Mark.GEAR,"中控菜单布局",this::navLayout,true),dp(44),dp(44),0,0);
        if(!compact)configureSearch(rail);
        int widest=0;
        int available=dp(Math.max(193,Math.min(width-352,Math.round(width*.40f))));
        for(int i=0;i<MENU.length;i++){
            final int j=i;
            if(!compact&&SettingsDesign.groupStart(i)){
                LinearLayout gap=add(categories,box(true),FILL,dp(tight?8:16),0,0);
                spaces[i]=gap;
                View hr=new View(this);hr.setBackgroundColor(separator);gap.setGravity(Gravity.CENTER);
                add(gap,hr,FILL,1,0,0);
            }
            Button b=action(MENU[i],0,text,()->showPage(j));tabs[i]=b;
            b.setSingleLine(true);b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setTextSize(compact?15:narrow?15.5f:large?20:tight?16.5f:17.5f);
            b.setCompoundDrawablePadding(dp(narrow?8:12));
            b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            int pad=dp(compact?12:narrow?7:12);b.setPadding(pad,0,pad,0);
            if(!compact){
                // Reserve room for the longest localised title at the user's font scale.
                int fixed=2*(navPad+pad)+dp(navIcon)+b.getCompoundDrawablePadding()+dp(7);
                float label=b.getPaint().measureText(MENU[i]);
                if(label>available-fixed)b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    Math.max(dp(13),b.getTextSize()*(available-fixed)/label));
                widest=Math.max(widest,fixed+(int)Math.ceil(b.getPaint().measureText(MENU[i])));
            }
            add(categories,b,compact?WRAP:FILL,dp(compact?46:rowDp),0,compact?0:1);
        }
        if(compact){
            add(top,iconButton(SettingsArt.Mark.LIST,"全部菜单",()->options("选择设置",MENU,page,this::showPage),false),dp(44),dp(44),0,0);
            HorizontalScrollView sc=new HorizontalScrollView(this);sc.setHorizontalScrollBarEnabled(false);
            sc.addView(categories);add(rail,sc,FILL,WRAP,0,4);add(root,rail,FILL,WRAP,0,0);
            add(root,pane,FILL,0,1,0);
        }else{
            emptySearch=line("未找到相关设置",15,secondary);
            emptySearch.setGravity(Gravity.CENTER);emptySearch.setVisibility(View.GONE);
            add(categories,emptySearch,FILL,dp(66),0,0);
            sideScroll=new SidebarScroll(tight);sideScroll.setVerticalScrollBarEnabled(true);sideScroll.addView(categories);
            add(rail,sideScroll,FILL,0,1,0);
            railPx=Math.min(available,Math.max(railPx,widest));
            wide=wide&&contentWidthDp()>=715;
            add(root,rail,railPx,FILL,0,0);
            View divider=new View(this);divider.setBackgroundColor(separator);add(root,divider,1,FILL,0,0);
            add(root,pane,0,FILL,1,0);
        }
        pane.setBackgroundColor(base);
        int pad=dp(SettingsDesign.gutters(width));
        LinearLayout bar=add(pane,box(false),FILL,dp(compact?61:narrow?68:82),0,0);
        bar.setPadding(pad,0,pad,0);
        title=line("",compact?22:narrow?25:31,text);title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(bar,title,0,FILL,1,0);title.setGravity(Gravity.CENTER_VERTICAL);
        signal=line("",14,secondary);signal.setCompoundDrawablePadding(dp(7));
        signal.setGravity(Gravity.CENTER);signal.setPadding(dp(10),0,dp(13),0);
        add(bar,signal,WRAP,dp(44),0,0);if(narrow||c.fontScale>1.2f&&width<1080)signal.setVisibility(View.GONE);
        emergency=action("停止投射",tone(0xffffe8e6,0xff481d22),danger,this::stopProjection);
        add(bar,emergency,WRAP,dp(44),0,0);emergency.setVisibility(View.GONE);
        ((LinearLayout.LayoutParams)emergency.getLayoutParams()).rightMargin=dp(12);
        add(bar,iconButton(SettingsArt.Mark.THEME,"中控外观",this::appearance,true),dp(44),dp(44),0,0);
        pageScroll=add(pane,new ScrollView(this),FILL,0,1,0);pageScroll.setFillViewport(true);
        pageScroll.setClipToPadding(false);pageScroll.setVerticalScrollBarEnabled(true);
        container=column();container.setPadding(pad,0,pad,dp(35));pageScroll.addView(container);
        setContentView(root);showPage(initial);
    }
    void showPage(int id){
        endSearch();leaving();page=Math.max(0,Math.min(MENU.length-1,id));title.setText(MENU[page]);
        for(int i=0;i<tabs.length;i++){
            Button b=tabs[i];boolean on=i==page;
            if(b.getTag()!=null&&b.isSelected()==on)continue;
            b.setSelected(on);b.setTag(Boolean.TRUE);
            b.setBackground(ripple(on?selected:0,13));b.setTextColor(on?Color.WHITE:text);
            b.setTypeface(on?Typeface.create("sans-serif-medium",0):Typeface.DEFAULT);
            b.setCompoundDrawables(SettingsArt.tile(this,i,navIcon,on),null,null,null);
        }
        bindings.clear();container.removeAllViews();pageScroll.scrollTo(0,0);
        buildPage(page,container);refresh();
        Button chosen=tabs[page];
        chosen.post(()->{if(chosen==tabs[page]&&chosen.isAttachedToWindow())
            chosen.requestRectangleOnScreen(new Rect(0,0,chosen.getWidth(),chosen.getHeight()),true);});
    }
    void reload(){
        int offset=pageScroll.getScrollY();
        showPage(page);pageScroll.post(()->pageScroll.scrollTo(0,offset));
    }
    void toast(String m){Toast.makeText(this,m,Toast.LENGTH_SHORT).show();}
    void alert(String title,String msg){new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("关闭",null).show();}
    void confirm(String title,String msg,String ok,Runnable task){
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setNegativeButton("取消",null)
            .setPositiveButton(ok,(box,k)->{if(canEdit())task.run();}).show();
    }
    private BaseAdapter choices(String[] items,int current){
        return new BaseAdapter(){
            @Override public int getCount(){return items.length;}
            @Override public Object getItem(int i){return items[i];}
            @Override public long getItemId(int i){return i;}
            @Override public View getView(int index,View reusable,ViewGroup parent){
                boolean isCurrent=index==current;
                LinearLayout row=box(false);
                row.setMinimumHeight(dp(55));row.setPadding(dp(18),dp(11),dp(18),dp(11));
                row.setBackground(ripple(surface,0));
                TextView title=add(row,line(items[index],17,text),0,WRAP,1,0);
                title.setPadding(0,0,dp(12),0);
                TextView mark=add(row,line(isCurrent?"✓":"",22,accent),dp(31),WRAP,0,0);
                mark.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);mark.setTypeface(Typeface.DEFAULT_BOLD);
                row.setContentDescription(items[index]+(isCurrent?"，当前选项":""));row.setSelected(isCurrent);
                return row;
            }
        };
    }
    void popup(TextView anchor,String[] items,int selected,IntConsumer accept){
        if(!canEdit())return;
        ListPopupWindow window=new ListPopupWindow(this);
        window.setAnchorView(anchor);window.setAdapter(choices(items,selected));window.setModal(true);
        window.setWidth(Math.min(getResources().getDisplayMetrics().widthPixels-dp(24),Math.max(anchor.getWidth(),dp(236))));
        window.setBackgroundDrawable(shape(surface,16));
        window.setOnItemClickListener((parent,view,i,id)->{
            window.dismiss();if(canEdit())accept.accept(i);
        });
        window.show();
        if(window.getListView()!=null){
            window.getListView().setDivider(new ColorDrawable(separator));window.getListView().setDividerHeight(1);
            if(selected>=0&&selected<items.length)window.setSelection(selected);
        }
    }
    void options(String title,String[] entries,int selected,IntConsumer accept){
        if(!canEdit())return;
        AlertDialog box=new AlertDialog.Builder(this).setTitle(title).setAdapter(choices(entries,selected),(d,i)->{
            d.dismiss();if(canEdit())accept.accept(i);
        }).setNegativeButton("取消",null).show();
        ListView list=box.getListView();
        if(list!=null){
            list.setDivider(new ColorDrawable(separator));list.setDividerHeight(1);
            if(selected>=0&&selected<entries.length)list.setSelection(selected);
        }
    }
    void copy(String title,String details){
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(title,details));toast(title+"已复制");
    }
    boolean flag(String key,boolean def){return pref.getBoolean(key,def);}
    int value(String key,int def){return pref.getInt(key.equals("socInput")?Profiles.socKey(pref):key,def);}
    void change(String key,int val){
        if(!canEdit())return;
        pref.edit().putInt(key.equals("socInput")?Profiles.socKey(pref):key,val).apply();settingsChanged(key);
    }
    void change(String key,boolean val){
        if(!canEdit())return;
        pref.edit().putBoolean(key,val).apply();settingsChanged(key);
    }
    final class Thumb extends View {
        private boolean checked;
        private float offset;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private android.animation.ValueAnimator slide;
        Thumb(){super(Console.this);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void show(boolean on){
            if(checked==on)return;
            checked=on;
            if(slide!=null)slide.cancel();
            float end=on?1f:0f;
            if(!isLaidOut()||!isShown()||!android.animation.ValueAnimator.areAnimatorsEnabled()){
                offset=end;invalidate();return;
            }
            slide=android.animation.ValueAnimator.ofFloat(offset,end);
            slide.setDuration(150);
            slide.addUpdateListener(v->{offset=(float)v.getAnimatedValue();invalidate();});
            slide.start();
        }
        @Override protected void onDetachedFromWindow(){
            if(slide!=null)slide.cancel();
            offset=checked?1:0;super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas c){
            float r=getHeight()/2f,x=r+(getWidth()-2*r)*offset;
            p.setStyle(Paint.Style.FILL);p.setColor(checked?(dark?0xff30d158:0xff34c759):track);
            c.drawRoundRect(0,0,getWidth(),getHeight(),r,r,p);
            p.setColor(0x26000000);c.drawCircle(x,r+dp(1),r-dp(1),p);
            p.setColor(Color.WHITE);c.drawCircle(x,r,r-dp(2),p);
        }
    }
    final class SwitchRow extends LinearLayout implements Checkable {
        final TextView title;
        final Thumb thumb;
        SwitchRow(String label,boolean on){
            super(Console.this);setGravity(Gravity.CENTER_VERTICAL);setOrientation(HORIZONTAL);
            title=add(this,line(label,narrow?16:17,text),0,WRAP,1,0);
            title.setPadding(0,0,dp(10),0);
            thumb=add(this,new Thumb(),dp(51),dp(31),0,0);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            setFocusable(true);setChecked(on);
        }
        TextView detail(){
            TextView value=line("—",15,accent);
            value.setGravity(Gravity.END);value.setPadding(0,0,dp(12),0);
            addView(value,1,new LinearLayout.LayoutParams(WRAP,WRAP));return value;
        }
        @Override public boolean isChecked(){return isSelected();}
        @Override public void toggle(){setChecked(!isChecked());}
        @Override public void setChecked(boolean on){
            if(isSelected()==on&&getContentDescription()!=null)return;
            thumb.show(on);setSelected(on);
            setContentDescription(title.getText()+(on?"，已开启":"，已关闭"));
        }
        @Override public void setEnabled(boolean on){super.setEnabled(on);setAlpha(on?1f:.48f);}
        @Override public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(info);info.setClassName("android.widget.Switch");
            info.setCheckable(true);info.setChecked(isChecked());
        }
    }
    SwitchRow switchRow(LinearLayout parent,String title,boolean on){
        LinearLayout host=list(parent);boolean grouped=host instanceof CellList;
        SwitchRow r=add(host,new SwitchRow(title,on),FILL,WRAP,0,grouped?0:7);
        r.setMinimumHeight(dp(narrow?54:59));r.setPadding(dp(narrow?13:18),dp(8),dp(narrow?13:17),dp(8));
        r.setBackground(ripple(grouped?0:surface,grouped?0:16));return r;
    }
    LinearLayout cell(LinearLayout parent,int min){
        LinearLayout host=list(parent);
        boolean inside=host instanceof CellList;
        LinearLayout r=add(host,box(false),FILL,WRAP,0,inside?0:7);
        r.setMinimumHeight(dp(narrow?Math.max(50,min-5):min));
        r.setPadding(dp(narrow?13:18),dp(8),dp(narrow?13:17),dp(8));
        r.setBackground(ripple(inside?0:surface,inside?0:16));return r;
    }
    LinearLayout toggle(LinearLayout b,String title,BooleanSupplier state,Consumer<Boolean> update){
        SwitchRow r=switchRow(b,title,state.getAsBoolean());
        Runnable sync=()->r.setChecked(state.getAsBoolean());
        watch(sync);r.setOnClickListener(v->{
            if(r.isEnabled()&&canEdit())update.accept(!state.getAsBoolean());
            sync.run();
        });
        return r;
    }
    LinearLayout toggle(LinearLayout b,String key,String title,boolean def){
        return toggle(b,title,()->flag(key,def),on->change(key,on));
    }
    TextView selector(LinearLayout b,String name,String current,Runnable click){
        LinearLayout r=cell(b,59);
        r.setOnClickListener(v->{if(canEdit())click.run();});
        add(r,line(name,narrow?16:17,text),0,WRAP,.46f,0);
        TextView value=add(r,line(current,16,secondary),0,WRAP,.54f,0);
        value.setPadding(dp(8),0,0,0);value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setCompoundDrawablePadding(dp(7));
        value.setCompoundDrawables(null,null,mark(SettingsArt.Mark.CHEVRON,18,muted),null);
        return value;
    }
    void choice(LinearLayout b,String key,String title,String[] items,int def){
        int i=Math.max(0,Math.min(items.length-1,value(key,def)));
        TextView v=selector(b,title,items[i],()->options(title,items,value(key,def),j->{change(key,j);reload();}));
        v.setTag(key);
    }
    // Keep native seek accessibility and touch semantics on older head-unit skins.
    private final class ValueBar extends SeekBar {
        private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        ValueBar(){super(Console.this);setThumb(null);setProgressDrawable(null);}
        @Override protected synchronized void onDraw(Canvas c){
            float start=getPaddingLeft(),end=getWidth()-getPaddingRight(),y=getHeight()*.5f;
            float at=start+(end-start)*getProgress()/Math.max(1f,(float)getMax());
            brush.setColor(track);c.drawRoundRect(start,y-dp(2),end,y+dp(2),dp(2),dp(2),brush);
            brush.setColor(accent);c.drawRoundRect(start,y-dp(2),at,y+dp(2),dp(2),dp(2),brush);
            brush.setColor(0x24000000);c.drawCircle(at,y+dp(1),dp(14),brush);
            brush.setColor(Color.WHITE);c.drawCircle(at,y,dp(13),brush);
        }
    }
    void slider(LinearLayout b,String key,String title,int def,int lo,int hi){
        LinearLayout host=list(b);boolean grouped=host instanceof CellList;
        LinearLayout group=add(host,box(true),FILL,WRAP,0,grouped?0:7);
        group.setPadding(dp(17),dp(12),dp(17),dp(3));if(!grouped)group.setBackground(shape(surface,16));
        int start=Math.max(lo,Math.min(hi,value(key,def)));
        LinearLayout top=add(group,box(false),FILL,WRAP,0,0);
        add(top,line(title,narrow?16:17,text),0,WRAP,1,0);
        String unit=title.contains("（%")||key.equals("ax")||key.equals("ay")||key.equals("aw")||key.equals("ah")?"%":"";
        TextView amount=add(top,line(start+unit,16,accent),WRAP,WRAP,0,0);
        amount.setPadding(dp(9),0,0,0);amount.setTypeface(Typeface.create("sans-serif-medium",0));
        SeekBar bar=add(group,new ValueBar(),FILL,dp(46),0,0);
        bar.setContentDescription(title);bar.setMax(hi-lo);bar.setProgress(start-lo);
        bar.setPadding(dp(16),0,dp(16),0);bar.setSplitTrack(false);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar v,int progress,boolean user){
                if(user&&!canEdit()){v.setProgress(value(key,def)-lo);return;}
                amount.setText((progress+lo)+unit);v.invalidate();if(user)change(key,progress+lo);
            }
            public void onStartTrackingTouch(SeekBar v){}
            public void onStopTrackingTouch(SeekBar v){}
        });
    }
}
