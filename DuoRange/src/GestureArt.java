package local.menglong.duorange;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Native instruction artwork, scaled as one unit on compact displays. */
final class GestureArt extends View {
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    GestureArt(Context c){super(c);setContentDescription("三指向左滑动，进入数字布局");}
    private void paint(int color,float width){
        p.reset();p.setAntiAlias(true);p.setColor(color);p.setStrokeCap(Paint.Cap.ROUND);
        if(width!=0){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);}
    }
    private void hand(Canvas c){
        c.save();c.translate(590,45);
        Path h=new Path();
        h.moveTo(-18,207);h.lineTo(-38,184);h.cubicTo(-61,162,-56,121,-39,112);
        h.lineTo(-34,111);h.lineTo(-34,92);h.lineTo(36,89);
        h.cubicTo(61,71,77,101,73,136);h.cubicTo(69,168,64,179,70,207);h.close();
        paint(0xffddc6a9,0);c.drawPath(h,p);
        c.translate(0,-4);paint(0xffffe8cf,0);c.drawPath(h,p);
        for(int j=0;j<3;j++){
            int x=(j-1)*36,y=j==1?4:12,base=x+(2-j)*5;
            paint(0xff173b37,28);c.drawLine(x,y,base,91,p);
            paint(0xffffe8cf,25);c.drawLine(x,y,base,109,p);
            paint(0xffe9c9a5,0);c.drawOval(x-5,y+41,x+9,y+49,p);
        }
        paint(0xffffe8cf,0);c.drawRoundRect(-37,96,52,156,15,15,p);
        for(int j=0;j<3;j++){
            int x=(j-1)*36,y=j==1?4:12;
            for(int k=3;k>0;k--){paint(0x334caaff,0);c.drawCircle(x,y,k*10+5,p);}
            paint(0xff1a427c,0);c.drawCircle(x,y,11,p);paint(0xff87c7ff,0);c.drawCircle(x,y,9,p);
        }
        c.restore();
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();
        c.save();
        Path clip=new Path();clip.addRoundRect(0,0,w,h,h*.16f,h*.16f,Path.Direction.CW);c.clipPath(clip);
        paint(Color.WHITE,0);p.setShader(new LinearGradient(0,0,0,h,0xff2155a5,0xff101f46,Shader.TileMode.CLAMP));
        c.drawRect(0,0,w,h,p);
        float scale=Math.min(w/710,h/245);c.translate((w-710*scale)/2,(h-245*scale)/2);c.scale(scale,scale);
        // Match the only instrument output: two km readings and optional remaining litres.
        paint(0xff081625,0);c.drawRoundRect(22,49,326,196,19,19,p);
        paint(0xff3e6aa0,2);c.drawRoundRect(22,49,326,196,19,19,p);
        Projector.paintDigit(c,p,Engine.PREVIEW.g,1,91,100,43);
        Projector.paintDigit(c,p,Engine.PREVIEW.liters,2,91,152,25);
        Projector.paintDigit(c,p,Engine.PREVIEW.e,0,255,100,43);
        Path arrow=new Path();arrow.moveTo(350,119);arrow.lineTo(394,88);arrow.lineTo(387,109);
        arrow.lineTo(535,109);arrow.lineTo(535,130);arrow.lineTo(387,130);arrow.lineTo(394,150);arrow.close();
        paint(Color.WHITE,0);p.setShader(new LinearGradient(415,0,535,0,0xff009e8d,0x00009e8d,Shader.TileMode.CLAMP));
        c.drawPath(arrow,p);hand(c);c.restore();
    }
}
