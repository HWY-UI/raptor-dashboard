package local.menglong.duorange;

import android.content.*;
import android.graphics.*;
import android.view.*;
import java.util.ArrayList;
import static local.menglong.duorange.Signal.*;

/** The inline preview and the display-0 floating strip draw the same measurements. */
final class ClimateBar extends View {
    static final String[] NAMES={"主驾","风量","制冷","自动","循环","车内","副驾","电源","风向","前除霜","后除霜",
        "方向盘加热","空气质量","负离子","舒适曲线","主驾加热","主驾通风","副驾加热","副驾通风","车外"};
    static final int DEFAULT=(1<<6)-1;
    private final SharedPreferences settings;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds=new RectF();
    private final float density;
    private int size,opacity,mask,rows,columns;
    private boolean day,dot,locked,drawn;
    private static final Signal[] USED={HVAC,FAN,FAN_FINE,AC,AUTO,CYCLE,INSIDE,OUT};
    private Engine.Frame lastFrame;
    private Cabin.Snapshot lastExtra;
    private boolean equalReadings(Engine.Frame now){
        if(lastFrame==now)return true;
        if(lastFrame==null||now==null)return false;
        for(Signal s:USED)if(Double.compare(lastFrame.get(s),now.get(s))!=0)return false;
        return true;
    }
    private final ArrayList<Integer> shown=new ArrayList<>();
    private final String[] values=new String[NAMES.length];
    ClimateBar(Context context,SharedPreferences p){
        super(context);settings=p;density=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        refresh(null,null,false);
    }
    private int dp(float n){return Math.round(density*n);}
    static int mask(SharedPreferences p){
        int m=p.getInt("dockFields",DEFAULT)&((1<<NAMES.length)-1);
        return m==0||Integer.bitCount(m)>10?DEFAULT:m;
    }
    private static String field(Engine.Frame f,Signal signal){
        return f!=null&&f.has(signal)?f.describe(signal,false):"—";
    }
    static String read(int k,Engine.Frame f,Cabin.Snapshot extra){
        switch(k){
            case 0:return Cabin.driver(f,extra);
            case 1:return Cabin.fan(f);
            case 2:return field(f,AC);
            case 3:return field(f,AUTO);
            case 4:return field(f,CYCLE);
            case 5:return field(f,INSIDE);
            case 6:return Cabin.value(extra,Cabin.PASSENGER);
            case 7:return Cabin.value(extra,Cabin.POWER);
            case 8:return Cabin.value(extra,Cabin.VENTS);
            case 9:return Cabin.value(extra,Cabin.FRONT);
            case 10:return Cabin.value(extra,Cabin.REAR);
            case 11:return Cabin.value(extra,Cabin.WHEEL);
            case 12:return Cabin.value(extra,Cabin.CLEAN);
            case 13:return Cabin.value(extra,Cabin.ION);
            case 14:return Cabin.value(extra,Cabin.COMFORT);
            case 15:return extra==null?"—":extra.seat(Cabin.HEAT,Cabin.HEAT9);
            case 16:return extra==null?"—":extra.seat(Cabin.COOL,Cabin.COOL9);
            case 17:return extra==null?"—":extra.seat(Cabin.RIGHT_HEAT,Cabin.RIGHT_HEAT9);
            case 18:return extra==null?"—":extra.seat(Cabin.RIGHT_COOL,Cabin.RIGHT_COOL9);
            case 19:return field(f,OUT);
            default:return "—";
        }
    }
    boolean refresh(Engine.Frame f,Cabin.Snapshot extra,boolean minimized){
        boolean oldDot=dot,oldLock=locked,oldDay=day;
        int oldSize=size,oldOpacity=opacity,oldMask=mask,oldRows=rows;
        dot=minimized;locked=settings.getBoolean("dockLock",false);
        size=Math.max(12,Math.min(26,settings.getInt("dockSize",17)));
        opacity=Math.max(35,Math.min(100,settings.getInt("dockAlpha",93)));
        int theme=settings.getInt("dockNight",0);
        day=theme==1||theme==0&&!Appearance.night(getContext(),settings);
        int choice=mask(settings);
        if(choice!=mask){
            shown.clear();mask=choice;
            for(int i=0;i<NAMES.length;i++)if((mask&(1<<i))!=0)shown.add(i);
        }
        rows=settings.getInt("dockRows",0)==1&&shown.size()>1?2:1;
        columns=(shown.size()+rows-1)/rows;
        boolean resize=oldSize!=size||oldRows!=rows||oldMask!=mask||oldDot!=dot;
        if(drawn&&!resize&&oldDay==day&&oldLock==locked&&oldOpacity==opacity&&
            equalReadings(f)&&(extra==lastExtra||extra!=null&&extra.sameValues(lastExtra)))return false;
        drawn=true;lastFrame=f;lastExtra=extra;
        StringBuilder speech=new StringBuilder("空调");
        for(int k:shown){
            values[k]=read(k,f,extra);speech.append(' ').append(NAMES[k]).append(' ').append(values[k]);
        }
        String description=dot?"空调条已收起，点按展开":speech.toString();
        if(!description.contentEquals(getContentDescription()==null?"":getContentDescription()))setContentDescription(description);
        invalidate();return resize;
    }
    int widthPx(int width){
        if(dot)return dp(46);
        int scale=Math.max(65,Math.min(145,settings.getInt("dockWidth",100)));
        return Math.min(Math.max(1,width-dp(18)),dp((columns*(size*5.15f+22)+44)*scale/100));
    }
    int heightPx(){return dot?dp(46):dp(rows*(size*2.55f+20)+12);}
    @Override protected void onMeasure(int w,int h){
        setMeasuredDimension(resolveSize(widthPx(getResources().getDisplayMetrics().widthPixels),w),resolveSize(heightPx(),h));
    }
    private void text(Canvas c,String word,float x,float y,float px,float max,int tint,boolean emph){
        brush.setColor(tint);brush.setStyle(Paint.Style.FILL);
        brush.setTypeface(emph?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);brush.setTextAlign(Paint.Align.CENTER);
        brush.setTextSize(px);float line=brush.measureText(word);
        if(line>max)brush.setTextSize(Math.max(1,px*max/line));
        c.drawText(word,x,y-(brush.ascent()+brush.descent())/2,brush);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        int w=getWidth(),h=getHeight();
        brush.setStyle(Paint.Style.FILL);
        int ink=day?0xff102e33:0xfff3fcfa;
        int soft=day?0xff456165:0xffa5c4c6;
        int accent=day?0xff007963:0xff7cf0ca;
        if(dot){
            brush.setColor(0xaa193137);c.drawCircle(w*.5f,h*.5f,dp(18),brush);
            brush.setColor(locked?0xffffcf80:0xfff6fffe);c.drawCircle(w*.5f,h*.5f,dp(9),brush);return;
        }
        brush.setColor(day?0xffeffaf8:0xff10272e);brush.setAlpha(Math.round(255*opacity/100f));
        bounds.set(0,0,w,h);c.drawRoundRect(bounds,dp(23),dp(23),brush);
        brush.setColor(day?0x41689f98:0x4567b5ad);brush.setStyle(Paint.Style.STROKE);brush.setStrokeWidth(density);
        bounds.inset(density*.6f,density*.6f);c.drawRoundRect(bounds,dp(23),dp(23),brush);
        brush.setStyle(Paint.Style.FILL);brush.setColor(locked?0xffffba6a:soft);
        bounds.set(dp(11),h*.5f-dp(10),dp(14),h*.5f+dp(10));c.drawRoundRect(bounds,dp(2),dp(2),brush);
        float left=dp(21),right=w-dp(33),rh=(h-dp(12))/(float)rows;
        for(int i=0;i<shown.size();i++){
            int row=i/columns,col=i%columns;
            int n=Math.min(columns,shown.size()-row*columns);
            float width=Math.max(1,(right-left)/n),x=left+width*(col+.5f),y=dp(6)+rh*row;
            int key=shown.get(i);String val=values[key];
            if(col>0){
                brush.setColor(day?0x28578478:0x3053afa2);
                c.drawRect(x-width/2,y+rh*.24f,x-width/2+density,y+rh*.76f,brush);
            }
            text(c,NAMES[key],x,y+rh*.27f,Math.max(dp(12),dp(size*.8f)),width*.91f,soft,false);
            text(c,val,x,y+rh*.68f,dp(size+2),width*.91f,
                val.equals("—")?soft:key==0||key==6||val.equals("开")?accent:ink,true);
        }
        brush.setStyle(Paint.Style.STROKE);brush.setStrokeCap(Paint.Cap.ROUND);brush.setColor(soft);brush.setStrokeWidth(dp(2));
        float xc=w-dp(20),yc=h/2f;
        c.drawLine(xc-dp(5),yc-dp(2),xc,yc+dp(3),brush);c.drawLine(xc,yc+dp(3),xc+dp(5),yc-dp(2),brush);
    }
}
