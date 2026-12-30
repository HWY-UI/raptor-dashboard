package local.menglong.duorange;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

/** Small vector-backed menu tiles and controls. No bitmaps or realtime blur. */
final class SettingsArt {
    private SettingsArt(){}
    static Drawable tile(Console a,int id,int size,boolean active){
        int c=SettingsDesign.COLORS[id];
        int top=active?Color.WHITE:blend(c,Color.WHITE,.12f);
        int bottom=active?0xfff2f7ff:blend(c,Color.BLACK,.09f);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{top,bottom});
        bg.setCornerRadius(a.dp(size)*.244f);
        int inset=Math.round(size*.16f);
        Drawable glyph=a.icon(id,active?a.selected:Color.WHITE,size-2*inset);
        if(glyph==null)glyph=new Mark(a,Mark.GEAR,size,active?a.selected:Color.WHITE);
        LayerDrawable out=new LayerDrawable(new Drawable[]{bg,glyph});
        int px=a.dp(inset);out.setLayerInset(1,px,px,px,px);
        out.setBounds(0,0,a.dp(size),a.dp(size));return out;
    }
    static int blend(int a,int b,float t){
        return Color.rgb(Math.round(Color.red(a)*(1-t)+Color.red(b)*t),
                Math.round(Color.green(a)*(1-t)+Color.green(b)*t),
                Math.round(Color.blue(a)*(1-t)+Color.blue(b)*t));
    }
    static final class Mark extends Drawable {
        static final int CHEVRON=0,SEARCH=1,CLEAR=2,GEAR=3,THEME=4,LIST=5,UPDOWN=6;
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final int kind;
        Mark(Console a,int type,int edge,int ink){
            kind=type;paint.setColor(ink);paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(type==CHEVRON?2.8f:2.1f);
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
            setBounds(0,0,a.dp(edge),a.dp(edge));
        }
        @Override public void draw(Canvas c){
            Rect r=getBounds();int n=c.save();c.translate(r.left,r.top);c.scale(r.width()/24f,r.height()/24f);
            switch(kind){
                case SEARCH:c.drawCircle(10,10,6.8f,paint);c.drawLine(15,15,21,21,paint);break;
                case CLEAR:c.drawCircle(12,12,9,paint);c.drawLine(9,9,15,15,paint);c.drawLine(15,9,9,15,paint);break;
                case GEAR:paint.setStyle(Paint.Style.FILL);for(int x=5;x<=19;x+=7)c.drawCircle(x,12,1.8f,paint);break;
                case THEME:
                    c.drawCircle(12,12,9,paint);paint.setStyle(Paint.Style.FILL);
                    c.drawArc(3,3,21,21,90,180,true,paint);paint.setStyle(Paint.Style.STROKE);break;
                case LIST:for(int y=5;y<=19;y+=7){c.drawPoint(3,y,paint);c.drawLine(8,y,21,y,paint);}break;
                case UPDOWN:
                    path.reset();path.moveTo(7,9);path.lineTo(12,4);path.lineTo(17,9);
                    path.moveTo(7,15);path.lineTo(12,20);path.lineTo(17,15);c.drawPath(path,paint);break;
                default:path.reset();path.moveTo(9,5);path.lineTo(16,12);path.lineTo(9,19);c.drawPath(path,paint);
            }
            c.restoreToCount(n);
        }
        @Override public void setAlpha(int a){paint.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
