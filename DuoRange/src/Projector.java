package local.menglong.duorange;

import android.app.Dialog;
import android.app.Presentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.hardware.input.InputManager;
import android.os.Build;
import android.provider.Settings;
import android.view.*;
import android.view.WindowManager.LayoutParams;

/** Tight windows for preset digits and one transparent layer for custom rows. All operations on main. */
final class Projector {
    static final int ELECTRIC=0xff64f5cf,FUEL=0xffffc16c;
    static final String[] MARK={"––","–––","–.– L","机 –– rpm","机 –– kW","前 –– rpm","前 –– kW","后 –– rpm","后 –– kW","电机 –– kW"};
    static final Engine.Pair SAMPLE=new Engine.Pair("84","388","33.0 L",Powertrain.DEMO);
    static int color(int i){return i<Positions.BASE?(i==0?ELECTRIC:FUEL):i<5?0xfff9f9ff:i<7?0xff8ad8ff:i<9?0xffc7afff:0xff76ece4;}
    static final Engine.Pair TRIAL=new Engine.Pair(MARK[0],MARK[1],MARK[2],java.util.Arrays.copyOfRange(MARK,Positions.BASE,Positions.FIXED));
    private final Runnable lost;
    private Slot[] slots={new Slot(),new Slot(),new Slot()};
    private Context owner;
    private Display display;
    private boolean overlay;
    private final int[] alpha=new int[Positions.FIXED];
    private int customOpacity=100;
    private Dialog customHost;
    private FieldLayer custom;
    {java.util.Arrays.fill(alpha,100);}
    private Positions previousLayout;
    private Engine.Pair previousPair;
    static int opacity(SharedPreferences p,int index){
        if(index>=Positions.FIXED)return Math.max(20,Math.min(100,p.getInt("alphaCustom",100)));
        if(index>=Positions.BASE)return Math.max(20,Math.min(100,p.getInt("alphaDrive",100)));
        int common=p.getInt("alpha",100);
        int raw=index==2?p.getInt("alphaL",100):p.getBoolean("alphaSplit",false)?p.getInt(index==0?"alphaE":"alphaG",common):common;
        return Math.max(20,Math.min(100,raw));
    }
    Projector(Runnable lost){this.lost=lost;}
    static boolean eligible(Display d){
        return d!=null&&d.getDisplayId()>Display.DEFAULT_DISPLAY&&d.isValid()&&d.getState()==Display.STATE_ON;
    }
    static Point pixels(Display d){Point p=new Point();d.getSize(p);return p;}
    static final class Digit extends View {
        final int index;
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private WidgetPainter painter;
        WidgetLook.Content widget;
        String value="";
        float cx,cy,size;
        Digit(Context ctx,int i){
            super(ctx);index=i;
            setBackgroundColor(Color.TRANSPARENT);setLayerType(LAYER_TYPE_SOFTWARE,null);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c){
            c.drawColor(Color.TRANSPARENT,PorterDuff.Mode.CLEAR);
            if(widget!=null)painter.draw(c,widget,cx,cy,size);
            else if(!value.isEmpty())paintDigit(c,paint,value,index,cx,cy,size);
        }
        void style(Positions l,String next,int level){
            int spec=l.look[index];
            if(spec==0){if(widget!=null){widget=null;invalidate();}return;}
            if(widget!=null&&widget.level==level&&widget.spec==spec&&next.equals(widget.raw))return;
            if(painter==null)painter=new WidgetPainter();
            widget=new WidgetLook.Content(l,index,next,level,spec);invalidate();
        }
        void set(String text,float x,float y,float px){
            if(value.equals(text)&&cx==x&&cy==y&&size==px)return;
            value=text;cx=x;cy=y;size=px;invalidate();
        }
    }
    static String marker(Positions pos,int index){
        return index<Positions.FIXED?MARK[index]:CustomData.text(pos.fields[index-Positions.FIXED],"—",pos.showNames);
    }
    static Engine.Pair placeholders(Positions pos,boolean demo){
        Engine.Pair pair=CustomData.merge(pos,demo?SAMPLE:TRIAL,null,null,null,0,false,false,demo?1:2);
        return demo&&pos.usesLevels()?pair.withLevels(72,60):pair;
    }
    private static void paintField(Canvas c,Paint p,String text,float cx,float cy,float size){
        int tab=text.indexOf('\t');
        float extent=size*7.65f;
        p.reset();p.setAntiAlias(true);p.setTextSize(size);p.setShadowLayer(Math.max(1f,size*.07f),0,1,0xf0000000);
        float baseline=cy-(p.ascent()+p.descent())*.5f;
        if(tab>=0){
            p.setColor(0xffc8d7ea);p.setTextAlign(Paint.Align.LEFT);
            float measured=p.measureText(text,0,tab);
            if(measured>extent*.98f)p.setTextScaleX(extent*.98f/measured);
            c.drawText(text,0,tab,cx-extent,baseline,p);
        }
        p.setTypeface(Typeface.DEFAULT_BOLD);p.setColor(Color.WHITE);p.setTextScaleX(1);
        p.setTextAlign(tab>=0?Paint.Align.RIGHT:Paint.Align.CENTER);
        float width=p.measureText(text,tab+1,text.length()),limit=extent*(tab>=0?.95f:2f);
        if(width>limit)p.setTextScaleX(limit/width);
        c.drawText(text,tab+1,text.length(),tab>=0?cx+extent:cx,baseline,p);
    }
    static void paintDigit(Canvas c,Paint p,String value,int index,float cx,float cy,float size){
        if(index>=Positions.FIXED){paintField(c,p,value,cx,cy,size);return;}
        p.reset();p.setAntiAlias(true);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setColor(color(index));p.setTextSize(size);
        // Bound wider OEM fonts to the four-digit envelope used by the editor.
        float width=p.measureText(value);
        float limit=size*(index>=Positions.BASE?6.7f:index==2?4.00f:2.48f);
        if(width>limit)p.setTextScaleX(limit/width);
        p.setShadowLayer(Math.max(1f,size*.06f),0,1,0xe0000000);
        Rect bounds=new Rect();p.getTextBounds(value,0,value.length(),bounds);
        c.drawText(value,cx,cy-bounds.exactCenterY(),p);
    }
    /** In a preview or a shared panel, fade only the tight text area including its shadow. */
    static void paintDigit(Canvas c,Paint p,String value,int index,float x,float y,float size,int opacity){
        if(opacity>=100){paintDigit(c,p,value,index,x,y,size);return;}
        float rx=size*Positions.widthFactor(index)+3,ry=size*.63f+3;
        int layer=c.saveLayerAlpha(x-rx,y-ry,x+rx,y+ry,Math.round(255f*Math.max(0,opacity)/100f));
        paintDigit(c,p,value,index,x,y,size);
        c.restoreToCount(layer);
    }
    static Dialog create(Context c,Display d,boolean overlay,int opacity){
        if(!eligible(d))throw new IllegalArgumentException("目标屏幕未就绪");
        int theme=android.R.style.Theme_Translucent_NoTitleBar;
        Dialog dialog;
        if(overlay){
            if(!Settings.canDrawOverlays(c))throw new SecurityException("悬浮窗未授权");
            Context ctx=c.getApplicationContext().createDisplayContext(d);
            if(Build.VERSION.SDK_INT>=30)ctx=ctx.createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY,null);
            dialog=new Dialog(ctx,theme);
            dialog.getWindow().setType(LayoutParams.TYPE_APPLICATION_OVERLAY);
        }else dialog=new Presentation(c,d,theme);
        Window window=dialog.getWindow();
        window.clearFlags(LayoutParams.FLAG_DIM_BEHIND|LayoutParams.FLAG_KEEP_SCREEN_ON|LayoutParams.FLAG_FULLSCREEN
                         |LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.addFlags(LayoutParams.FLAG_NOT_FOCUSABLE|LayoutParams.FLAG_NOT_TOUCHABLE|LayoutParams.FLAG_NOT_TOUCH_MODAL);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0);window.setFormat(PixelFormat.TRANSLUCENT);window.setWindowAnimations(0);
        window.getDecorView().setPadding(0,0,0,0);
        LayoutParams a=window.getAttributes();
        a.alpha=Positions.clamp(opacity/100f,.1f,1);
        if(overlay&&Build.VERSION.SDK_INT>=31)
            a.alpha=Math.min(a.alpha,c.getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch());
        window.setAttributes(a);
        return dialog;
    }
    static void bounds(Dialog d,int x,int y,int width,int height){
        Window w=d.getWindow();
        LayoutParams a=w.getAttributes();
        int gr=Gravity.TOP|Gravity.LEFT;
        if(a.gravity==gr&&a.x==x&&a.y==y&&a.width==width&&a.height==height)return;
        a.gravity=gr;a.x=x;a.y=y;a.width=width;a.height=height;
        w.setAttributes(a);
    }
    // A just-shown Dialog may not be attached until the first traversal. Never paint
    // until both the window context and the actual attached view identify the target.
    static void present(Dialog host,View root,Display expected){
        Display intended=host.getContext().getSystemService(WindowManager.class).getDefaultDisplay();
        if(!eligible(expected)||intended==null||intended.getDisplayId()!=expected.getDisplayId())
            throw new IllegalStateException("窗口上下文屏幕不匹配");
        root.setVisibility(View.INVISIBLE);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            @Override public void onViewAttachedToWindow(View v){
                v.removeOnAttachStateChangeListener(this);
                Display actual=v.getDisplay();
                if(eligible(expected)&&actual!=null&&actual.getDisplayId()==expected.getDisplayId())
                    v.setVisibility(View.VISIBLE);
                else v.post(host::dismiss);
            }
            @Override public void onViewDetachedFromWindow(View v){}
        });
        host.show();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            if(host.isShowing()&&(!root.isAttachedToWindow()||root.getVisibility()!=View.VISIBLE))host.dismiss();
        },1500);
    }
    static void verify(Dialog host,View view,Display expected){
        if(host.isShowing()&&!view.isAttachedToWindow()&&view.getVisibility()==View.INVISIBLE)return;
        Display actual=view.getDisplay();
        if(!host.isShowing()||actual==null||actual.getDisplayId()!=expected.getDisplayId())
            throw new IllegalStateException("实际屏幕不匹配");
    }
    static boolean validLiters(String text){
        if(text==null||text.length()<5||text.length()>7||!text.endsWith(" L"))return false;
        int dot=text.length()-4;
        if(text.charAt(dot)!='.'||dot>1&&text.charAt(0)=='0')return false;
        int deciliters=0;
        for(int k=0;k<text.length()-2;k++){
            if(k==dot)continue;
            int digit=text.charAt(k)-'0';if(digit<0||digit>9)return false;
            deciliters=10*deciliters+digit;
        }
        return deciliters<=1200;
    }
    private final class Slot {
        Dialog dialog;
        Digit digit;
        void show(int i,Positions l,String text,int level){
            if(text.isEmpty()){hide();return;}
            if(i>=Positions.FIXED){
                if(!CustomData.valid(l.fields[i-Positions.FIXED],text,l.showNames))throw new IllegalArgumentException("自定义读数格式无效");
            }else if(i>=Positions.BASE){
                if(!text.equals(MARK[i])&&!Powertrain.valid(i-Positions.BASE,text))throw new IllegalArgumentException("动力读数格式错误");
            }else if(i==2&&!text.equals(MARK[i])){
                if(!validLiters(text))throw new IllegalArgumentException("油量格式错误");
            }else if(!text.equals(MARK[i])){
                if(text.length()>4)throw new IllegalArgumentException("数字长度错误");
                for(int k=0;k<text.length();k++)if(text.charAt(k)<'0'||text.charAt(k)>'9')throw new IllegalArgumentException("数字格式错误");
            }
            boolean first=dialog==null;
            if(first){
                final Dialog owned=create(owner,display,overlay,alpha[i]);
                dialog=owned;
                owned.setOnDismissListener(ignored->{if(dialog==owned)lost.run();});
                digit=new Digit(owned.getContext(),i);
                owned.setContentView(digit);
            }
            int left=l.left(i),top=l.top(i),width=l.right(i)-left,height=l.bottom(i)-top;
            digit.style(l,text,level);
            digit.set(text,l.x[i]*l.w-left,l.y[i]*l.h-top,l.s[i]*l.h);
            bounds(dialog,left,top,width,height);
            if(first){present(dialog,digit,display);bounds(dialog,left,top,width,height);}
            verify(dialog,digit,display);
        }
        void hide(){
            Dialog old=dialog;dialog=null;
            if(digit!=null)digit.setVisibility(View.GONE);
            digit=null;
            if(old!=null)try{old.setOnDismissListener(null);old.dismiss();}catch(RuntimeException ignored){}
        }
    }
    void open(Context c,Display d,boolean over,Positions l,Engine.Pair values){
        open(c,d,over,l,values,100);
    }
    void open(Context c,Display d,boolean over,Positions l,Engine.Pair values,int opacity){
        open(c,d,over,l,values,opacity,opacity,opacity);
    }
    void open(Context c,Display d,boolean over,Positions l,Engine.Pair values,int electric,int gas){
        open(c,d,over,l,values,electric,gas,gas);
    }
    void open(Context c,Display d,boolean over,Positions l,Engine.Pair values,int electric,int gas,int liters){
        close();
        if(!eligible(d)||!l.safe()||!l.hasData(values))throw new IllegalArgumentException("未就绪");
        Point size=pixels(d);
        if(size.x!=l.w||size.y!=l.h)throw new IllegalArgumentException("副屏尺寸改变");
        if(l.driveMask!=0){
            expand();
            int a=opacity(c.getSharedPreferences(RangeService.PREF,0),Positions.BASE);
            java.util.Arrays.fill(alpha,Positions.BASE,Positions.FIXED,a);

        }
        SharedPreferences settings=c.getSharedPreferences(RangeService.PREF,0);
        customOpacity=opacity(settings,Positions.FIXED);
        if(l.driveMask==0)java.util.Arrays.fill(alpha,Positions.BASE,Positions.FIXED,opacity(settings,Positions.BASE));
        owner=c;display=d;overlay=over;alpha[0]=electric;alpha[1]=gas;alpha[2]=liters;
        try{update(l,values);}catch(RuntimeException e){close();throw e;}
    }
    private void expand(){
        if(slots.length==Positions.FIXED)return;
        slots=java.util.Arrays.copyOf(slots,Positions.FIXED);
        for(int i=Positions.BASE;i<slots.length;i++)slots[i]=new Slot();
    }
    /** API 29+ can retain a single independent draw list for each small component. */
    @android.annotation.TargetApi(29)
    private static final class RecordedWidget {
        private final RenderNode node=new RenderNode("QH component");
        private WidgetLook.Content previous;
        void draw(Canvas canvas,Positions layout,int i,WidgetLook.Content content,WidgetPainter painter){
            if(content!=previous||!node.hasDisplayList()){
                int x=layout.left(i),y=layout.top(i);
                node.setPosition(x,y,layout.right(i),layout.bottom(i));
                Canvas layer=node.beginRecording();
                try{painter.draw(layer,content,layout.x[i]*layout.w-x,layout.y[i]*layout.h-y,layout.s[i]*layout.h);}
                finally{node.endRecording();}
                previous=content;
            }
            canvas.drawRenderNode(node);
        }
        void clear(){node.discardDisplayList();previous=null;}
    }
    /** Reuse one non-touchable display surface even when dozens of independent values are chosen. */
    static final class FieldLayer extends View {
        private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        Positions layout;
        Engine.Pair data;
        final Rect area=new Rect();
        private WidgetPainter painter;
        private WidgetLook.Content[] widgets;
        private RecordedWidget[] recordings;
        private void refreshWidget(int i){
            if(widgets==null)return;
            String v=data.value(i);int style=layout.look[i];
            int index=i-Positions.FIXED;
            widgets[index]=style==0||v.isEmpty()?null:new WidgetLook.Content(layout,i,v,-1,style);
            if(Build.VERSION.SDK_INT>=29&&widgets[index]==null&&recordings!=null&&recordings[index]!=null)
                recordings[index].clear();
        }
        FieldLayer(Context context){
            super(context);setBackgroundColor(Color.TRANSPARENT);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void bind(Positions position,Engine.Pair next,boolean moved){
            if(moved||layout==null){
                layout=new Positions(position);
                area.setEmpty();
                for(int i=Positions.FIXED;i<layout.end();i++)area.union(layout.left(i),layout.top(i),layout.right(i),layout.bottom(i));
                data=next;
                widgets=layout.styled()?new WidgetLook.Content[layout.count]:null;
                recordings=Build.VERSION.SDK_INT>=29&&widgets!=null?new RecordedWidget[layout.count]:null;
                if(widgets!=null){
                    if(painter==null)painter=new WidgetPainter();
                    for(int i=Positions.FIXED;i<layout.end();i++)refreshWidget(i);
                }
                invalidate();return;
            }
            Engine.Pair old=data;data=next;
            for(int i=Positions.FIXED;i<position.end();i++){
                if(!next.value(i).equals(old.value(i))){
                    refreshWidget(i);
                    invalidate(layout.left(i)-area.left,layout.top(i)-area.top,layout.right(i)-area.left,layout.bottom(i)-area.top);
                }
            }
        }
        @Override protected void onDraw(Canvas canvas){
            if(layout==null||data==null)return;
            int saved=canvas.save();canvas.translate(-area.left,-area.top);
            for(int i=Positions.FIXED;i<layout.end();i++){
                String value=data.value(i);
                if(value.isEmpty())continue;
                int n=i-Positions.FIXED;
                if(widgets!=null&&widgets[n]!=null){
                    if(Build.VERSION.SDK_INT>=29&&recordings!=null&&canvas.isHardwareAccelerated()){
                        if(recordings[n]==null)recordings[n]=new RecordedWidget();
                        recordings[n].draw(canvas,layout,i,widgets[n],painter);
                    }else painter.draw(canvas,widgets[n],layout.x[i]*layout.w,layout.y[i]*layout.h,layout.s[i]*layout.h);
                }else paintField(canvas,brush,value,layout.x[i]*layout.w,layout.y[i]*layout.h,layout.s[i]*layout.h);
            }
            canvas.restoreToCount(saved);
        }
    }
    private void customRows(Positions l,Engine.Pair data,boolean placed){
        boolean hasValue=false;
        for(int i=Positions.FIXED;i<l.end();i++){
            String value=data.value(i);
            if(value.isEmpty())continue;
            hasValue=true;
            if(!CustomData.valid(l.fields[i-Positions.FIXED],value,l.showNames))throw new IllegalArgumentException("自定义读数格式无效");
        }
        if(!hasValue){hideCustom();return;}
        boolean first=customHost==null;
        if(first){
            Dialog dialog=create(owner,display,overlay,customOpacity);
            customHost=dialog;
            dialog.setOnDismissListener(ignored->{if(customHost==dialog)lost.run();});
            custom=new FieldLayer(dialog.getContext());
            dialog.setContentView(custom);
        }
        custom.bind(l,data,!placed);
        if(first||!placed){
            Rect frame=custom.area;
            bounds(customHost,frame.left,frame.top,frame.width(),frame.height());
            if(first){present(customHost,custom,display);bounds(customHost,frame.left,frame.top,frame.width(),frame.height());}
        }
        verify(customHost,custom,display);
    }
    private void hideCustom(){
        Dialog old=customHost;customHost=null;
        if(custom!=null){custom.setVisibility(View.GONE);custom=null;}
        if(old!=null)try{old.setOnDismissListener(null);old.dismiss();}catch(RuntimeException ignored){}
    }
    boolean unchanged(Positions l,Engine.Pair values){
        if(owner==null||!values.same(previousPair)||!l.sameGeometry(previousLayout))return false;
        for(Slot slot:slots)if(slot.dialog!=null)verify(slot.dialog,slot.digit,display);
        if(customHost!=null)verify(customHost,custom,display);
        return true;
    }
    void update(Positions l,Engine.Pair values){
        if(owner==null)return;
        if(!eligible(display)||!l.safe()||(overlay&&!Settings.canDrawOverlays(owner))){
            close();throw new IllegalStateException("显示条件已改变");
        }
        try{
            if(l.driveMask!=0)expand();
            boolean placed=l.sameGeometry(previousLayout);
            for(int i=0;i<slots.length;i++){
                String text=l.shown(i)?values.value(i):"";
                Slot slot=slots[i];
                if(placed&&slot.digit!=null&&slot.dialog!=null&&text.equals(slot.digit.value)&&
                        (slot.digit.widget==null||slot.digit.widget.level==values.level(i))){
                    verify(slot.dialog,slot.digit,display);
                }else slot.show(i,l,text,values.level(i));
            }
            if(l.count>0||customHost!=null)customRows(l,values,placed);
            if(!placed)previousLayout=new Positions(l);
            previousPair=values;
        }catch(RuntimeException failure){close();throw failure;}
    }
    private void opacityNow(Dialog d,int percent){
        if(d==null)return;
        Window window=d.getWindow();
        LayoutParams attrs=window.getAttributes();
        float alpha=Positions.clamp(percent/100f,.1f,1);
        if(overlay&&Build.VERSION.SDK_INT>=31)
            alpha=Math.min(alpha,owner.getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch());
        if(attrs.alpha!=alpha){attrs.alpha=alpha;window.setAttributes(attrs);}
    }
    void repaintOpacity(SharedPreferences pref){
        if(owner==null)return;
        for(int i=0;i<alpha.length;i++){
            alpha[i]=opacity(pref,i);
            if(i<slots.length)opacityNow(slots[i].dialog,alpha[i]);
        }
        customOpacity=opacity(pref,Positions.FIXED);
        opacityNow(customHost,customOpacity);
    }
    int count(){int n=customHost==null?0:1;for(Slot s:slots)if(s.dialog!=null)n++;return n;}
    String diagnostic(){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<slots.length;i++){
            if(i>=Positions.BASE&&slots[i].dialog==null)continue;
            s.append("\n").append(previousLayout==null?"数字":previousLayout.label(i)).append("窗　");
            if(slots[i].dialog==null){s.append("未显示");continue;}
            LayoutParams a=slots[i].dialog.getWindow().getAttributes();
            s.append(a.width).append("×").append(a.height).append(" @ ").append(a.x).append(", ").append(a.y)
             .append(" · α ").append(Signal.number(a.alpha));
        }
        if(custom!=null)s.append("\n自定义数据　").append(custom.layout.count).append(" 项，共用透明窗口");
        return s.toString();
    }
    void close(){
        hideCustom();
        for(Slot s:slots)s.hide();
        owner=null;display=null;previousPair=null;previousLayout=null;
    }
}
