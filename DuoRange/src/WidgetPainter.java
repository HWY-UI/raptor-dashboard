package local.menglong.duorange;

import android.graphics.*;
import static local.menglong.duorange.WidgetLook.*;

/** Vector components. Normalized coordinates are shared by the picker, editor and actual display. */
final class WidgetPainter {
    private static final int WHITE=0xfff7fbff,DIM=0xffabc1d5;
    private static final Typeface BOLD=Typeface.create("sans-serif-condensed",Typeface.BOLD);
    private static final Typeface MED=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF r=new RectF();
    private final Path path=new Path();
    private Content data;
    // The marks are in normalized component coordinates. Build once, draw in three batches.
    private static final class DialTicks {
        final float[][] lines=new float[3][];
        DialTicks(boolean red){
            int divisions=red?90:60;
            float x=width(red?RACING:BLUE)*100,y=x,outer=x-7-(red?35:28);
            int[] cursor=new int[3];
            float[][] temp=new float[3][(divisions+1)*4];
            for(int i=0;i<=divisions;i++){
                double angle=Math.toRadians(135+270.0*i/divisions);
                float dx=(float)Math.cos(angle),dy=(float)Math.sin(angle);
                boolean major=i%(divisions/6)==0;
                int k=(i>divisions*.8f&&red)?2:major?1:0;
                float inner=outer-(major?23:11);
                float[] set=temp[k];int at=cursor[k];
                set[at++]=x+dx*inner;set[at++]=y+dy*inner;set[at++]=x+dx*outer;set[at++]=y+dy*outer;
                cursor[k]=at;
            }
            for(int i=0;i<3;i++)lines[i]=java.util.Arrays.copyOf(temp[i],cursor[i]);
        }
    }
    private static final class Marks {
        static final DialTicks steel=new DialTicks(false),racing=new DialTicks(true);
    }
    private static final class SegmentPath {
        final Path shape=new Path();
        final float step,slant;
        SegmentPath(float x,float y,float length,float height,int n){
            slant=height*.25f;step=(length-slant)/n;
            for(int j=0;j<n;j++){
                float left=x+j*step,right=left+step*.72f;
                shape.moveTo(left+slant,y);shape.lineTo(right+slant,y);shape.lineTo(right,y+height);shape.lineTo(left,y+height);
                shape.close();
            }
        }
    }
    private static final SegmentPath[] SEGMENTS=new SegmentPath[NAMES.length];
    private int hue;
    private boolean icon,title;
    private float w,h;
    private LinearGradient bezel;
    private int bezelInk;
    private float bezelSize;
    private static int a(int rgb,int alpha){return (rgb&0xffffff)|(alpha<<24);}
    private static final int BG=0xe90b1826;
    private void fill(int color){
        p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);
    }
    private void stroke(int color,float thickness){
        p.setShader(null);p.setStrokeWidth(thickness);p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.BUTT);p.setColor(color);
    }
    private void bar(Canvas c,float x,float y,float ww,float hh,float radius,int color){
        if(ww<=0||hh<=0)return;
        fill(color);c.drawRoundRect(x,y,x+ww,y+hh,radius,radius,p);
    }
    private void line(Canvas c,float x,float y,float X,float Y,float thickness,int color){
        stroke(color,thickness);c.drawLine(x,y,X,Y,p);
    }
    private void disk(Canvas c,float x,float y,float radius,int color){
        fill(color);c.drawCircle(x,y,radius,p);
    }
    private void arc(Canvas c,float x,float y,float radius,float start,float angle,float width,int color,boolean round){
        stroke(color,width);if(round)p.setStrokeCap(Paint.Cap.ROUND);
        r.set(x-radius,y-radius,x+radius,y+radius);c.drawArc(r,start,angle,false,p);
    }
    private void strip(Canvas c,float x,float y,float width,float height,float slant,int color){
        path.rewind();path.moveTo(x+slant,y);path.lineTo(x+width+slant,y);path.lineTo(x+width,y+height);path.lineTo(x,y+height);
        path.close();fill(color);c.drawPath(path,p);
    }
    private void steel(Canvas c,float x,float y,float X,float Y,float cut,int bg,int edge){
        path.rewind();path.moveTo(x+cut,y);path.lineTo(X,y);path.lineTo(X,Y-cut);path.lineTo(X-cut,Y);
        path.lineTo(x,Y);path.lineTo(x,y+cut);path.close();fill(bg);c.drawPath(path,p);
        if(edge!=0){stroke(edge,2.4f);c.drawPath(path,p);}
    }
    private void text(Canvas c,String word,float x,float y,float size,float max,int color,Paint.Align align,boolean bold,boolean italic){
        if(word==null||word.isEmpty()||max<1)return;
        fill(color);p.setTextAlign(align);p.setTypeface(bold?BOLD:MED);p.setTextSize(size);
        p.setTextSkewX(italic?-.15f:0);p.setTextScaleX(1);
        float width=p.measureText(word);
        if(width>max)p.setTextScaleX(max/width);
        p.setShadowLayer(3,0,2,0xce00070e);
        c.drawText(word,x,y-(p.ascent()+p.descent())*.5f,p);
        p.clearShadowLayer();p.setTextScaleX(1);p.setTextSkewX(0);
    }
    private void center(Canvas c,String t,float x,float y,float size,float max,int color,boolean strong){
        text(c,t,x,y,size,max,color,Paint.Align.CENTER,strong,false);
    }
    private void symbol(Canvas c,float x,float y,float size,int color){
        if(!icon)return;
        int save=c.save();c.translate(x-size*.5f,y-size*.5f);c.scale(size/100f,size/100f);
        stroke(color,6);p.setStrokeCap(Paint.Cap.ROUND);
        switch(data.icon){
            case BATTERY:
                c.drawRoundRect(7,24,83,76,9,9,p);
                line(c,94,39,94,61,8,color);
                bar(c,17,34,15,32,2,color);bar(c,37,34,15,32,2,color);bar(c,57,34,15,32,2,a(color,128));break;
            case FUEL:
                c.drawRoundRect(13,12,63,87,7,7,p);c.drawRoundRect(23,22,53,44,3,3,p);
                path.rewind();path.moveTo(6,88);path.lineTo(70,88);path.moveTo(64,53);path.cubicTo(83,50,64,83,83,81);
                path.cubicTo(97,79,86,54,85,35);path.lineTo(72,20);path.moveTo(86,36);path.lineTo(76,36);
                path.lineTo(76,28);c.drawPath(path,p);break;
            case ENGINE:
                path.rewind();path.moveTo(16,35);path.lineTo(29,35);path.lineTo(33,24);path.lineTo(60,24);
                path.lineTo(67,35);path.lineTo(79,35);path.lineTo(79,46);path.lineTo(92,38);
                path.lineTo(92,78);path.lineTo(79,70);path.lineTo(79,80);path.lineTo(40,80);
                path.lineTo(30,69);path.lineTo(16,69);path.close();c.drawPath(path,p);
                line(c,34,13,61,13,6,color);line(c,47,13,47,24,6,color);
                line(c,6,36,6,68,6,color);line(c,7,51,16,51,5,color);break;
            case MOTOR:
                c.drawRoundRect(15,21,79,79,17,17,p);line(c,84,37,96,37,6,color);line(c,84,64,96,64,6,color);
                line(c,4,35,4,65,7,color);center(c,"M",48,50,45,47,color,true);break;
            case FLASH:
                path.rewind();path.moveTo(53,5);path.lineTo(85,5);path.lineTo(59,40);path.lineTo(83,40);
                path.lineTo(26,97);path.lineTo(42,57);path.lineTo(17,57);path.close();fill(color);c.drawPath(path,p);break;
            case TEMP:
                c.drawRoundRect(31,8,56,68,13,13,p);c.drawCircle(43,72,20,p);
                line(c,43,40,43,75,8,color);disk(c,43,73,10,color);
                for(int i=0;i<3;i++)line(c,69,15+15*i,85-i%2*5,15+15*i,5,color);break;
            case WHEEL:
                c.drawCircle(50,50,40,p);c.drawCircle(50,50,27,p);
                for(int i=0;i<5;i++){line(c,50,47,50,25,6,color);c.rotate(72,50,50);}break;
            case GEAR:
                for(int i=0;i<3;i++){line(c,22+28*i,22,22+28*i,i==2?50:78,6,color);disk(c,22+28*i,20,7,color);}
                line(c,22,50,78,50,6,color);disk(c,22,80,7,color);disk(c,50,80,7,color);break;
            case TRIP:
                line(c,11,88,35,13,7,color);line(c,89,88,65,13,7,color);
                line(c,50,85,50,60,6,color);line(c,50,40,50,18,5,color);break;
            case SPEED:
                arc(c,50,55,41,145,250,7,color,true);
                line(c,48,56,74,26,7,color);disk(c,49,55,7,color);line(c,16,81,84,81,6,color);break;
            default:
                c.drawCircle(50,50,40,p);path.rewind();path.moveTo(22,52);path.lineTo(34,52);path.lineTo(43,33);path.lineTo(57,68);
                path.lineTo(66,47);path.lineTo(79,47);c.drawPath(path,p);
        }
        c.restoreToCount(save);
    }
    private boolean meter(){return Float.isFinite(data.ratio);}
    private int active(){return data.negative?0xff4ef3bd:hue;}
    private void ticks(Canvas c,float x,float y,float length,float height,int n,boolean slant,int live){
        int k=kind(data.spec);
        SegmentPath marks=SEGMENTS[k];
        if(marks==null)SEGMENTS[k]=marks=new SegmentPath(x,y,length,height,n);
        fill(0x99495e70);c.drawPath(marks.shape,p);
        if(!meter()||data.ratio<=0)return;
        int lit=(int)Math.ceil(data.ratio*n-.002f);
        float split=x+(data.negative?n-lit:lit)*marks.step;
        int saved=c.save();
        if(data.negative)c.clipRect(split,y-1,x+length+1,y+height+1);
        else c.clipRect(x-1,y-1,split,y+height+1);
        fill(live);c.drawPath(marks.shape,p);c.restoreToCount(saved);
    }
    void draw(Canvas c,Content d,float cx,float cy,float size){
        if(d==null||size<=0)return;
        data=d;int style=kind(d.spec);hue=d.color;
        icon=(d.spec&NO_ICON)==0;title=(d.spec&NO_TITLE)==0;
        w=width(d.spec)*200;h=height(d.spec)*200;
        int save=c.save();c.translate(cx,cy);c.scale(size/100f,size/100f);c.translate(-w/2,-h/2);
        c.clipRect(0,0,w,h);
        switch(style){
            case ICON:case LEVEL:compact(c,style==LEVEL);break;
            case STEEL:case NIGHT:case RED:case TILES:badge(c,style);break;
            case GOLD:case RACING:case BLUE:case LIGHT:ring(c,style);break;
            case ARC:curve(c);break;
            case BLOCK:block(c);break;
        }
        c.restoreToCount(save);data=null;
    }
    private void compact(Canvas c,boolean level){
        float left=icon?137:22;
        float cy=title?h*.53f:h*.39f;
        float y=level?cy-7:cy+16;
        if(!title)y=level?h*.38f:h*.5f;
        symbol(c,70,y,level?106:97,hue);
        if(title)text(c,data.title,left,36,45,w*.58f,DIM,Paint.Align.LEFT,false,false);
        if(level&&!data.secondary.isEmpty()&&title)text(c,data.secondary,w-18,34,47,174,hue,Paint.Align.RIGHT,true,false);
        float margin=data.unit.isEmpty()?0:Math.min(172,Math.max(74,35*data.unit.length()));
        text(c,data.value,left,y+7,level?104:103,w-left-32-margin,WHITE,Paint.Align.LEFT,true,false);
        if(margin>0){
            p.setTextSize(level?104:103);p.setTypeface(BOLD);p.setTextScaleX(1);
            float after=left+Math.min(p.measureText(data.value),w-left-32-margin)+17;
            text(c,data.unit,after,y+25,49,margin,hue,Paint.Align.LEFT,true,false);
        }
        if(level){
            float length=w-58;
            bar(c,28,h-36,length,15,7,0xb448596a);
            if(meter()){
                float span=length*data.ratio;
                bar(c,data.negative?w-30-span:28,h-36,span,15,7,active());
            }
        }
    }
    private void badge(Canvas c,int style){
        boolean tech=style==STEEL,night=style==NIGHT,red=style==RED;
        float x=icon?117:34,y=h*.42f;
        if(tech){
            steel(c,5,4,w-5,h-4,31,BG,0xff718da1);
            line(c,38,4,219,4,7,hue);line(c,w-218,h-4,w-36,h-4,5,a(hue,150));
        }else if(night||red){
            strip(c,6,4,w-65,h-8,52,night?0xf008192b:0xef160e1c);
            strip(c,56,4,w*.27f,7,4,hue);
            if(red)for(int i=0;i<3;i++)strip(c,11+i*21,7,12,h-14,44,hue);
            x=red?(icon?180:129):(icon?147:68);
        }else{
            line(c,19,13,w-19,13,3,a(hue,188));
            for(int i=0;i<3;i++)strip(c,w-103+i*23,5,14,18,8,hue);
        }
        float edge=tech?38:night||red?78:14;
        symbol(c,x-48,y,tech?65:70,hue);
        float unit=data.unit.isEmpty()?0:Math.min(159,Math.max(91,28*data.unit.length()));
        if(night||style==TILES){
            if(title)text(c,data.title,x,44,46,w*.44f,WHITE,Paint.Align.LEFT,true,false);
            text(c,data.unit,w-edge,44,43,198,hue,Paint.Align.RIGHT,true,false);
            text(c,data.value,x,title?112:95,title?95:112,w-edge-x-39,WHITE,Paint.Align.LEFT,true,true);
            ticks(c,45,h-38,w-105,20,34,true,active());
        }else{
            float maxLabel=title?w*.35f:0;
            if(title)text(c,data.title,x,y,47,maxLabel,WHITE,Paint.Align.LEFT,true,false);
            text(c,data.value,w-edge-unit-12,y,86,w-edge-unit-x-maxLabel-43,WHITE,Paint.Align.RIGHT,true,false);
            text(c,data.unit,w-edge,y+7,43,unit,hue,Paint.Align.RIGHT,true,false);
            ticks(c,red?114:75,h-37,w-(red?210:150),17,35,true,active());
        }
    }

    private void ring(Canvas c,int style){
        boolean gold=style==GOLD,red=style==RACING,blue=style==BLUE,light=style==LIGHT;
        float x=w*.5f,y=h*.5f,radius=Math.min(x,y)-7;
        int ink=active();float u=meter()?data.ratio:0;
        float base=135,sweep=270;
        if(!light){
            if(bezel==null||bezelSize!=radius||bezelInk!=style){
                int top=blue?0xffebf1f7:red?0xffcabfd0:0xff747366;
                bezel=new LinearGradient(0,0,w,h,new int[]{top,0xff232834,top,0xff121924,top},null,Shader.TileMode.CLAMP);
                bezelSize=radius;bezelInk=style;
            }
            fill(WHITE);p.setShader(bezel);c.drawCircle(x,y,radius,p);p.setShader(null);
            disk(c,x,y,radius-(red?4:blue?8:3),gold?0xff090b0c:0xff0b101a);
            if(blue){
                disk(c,x,y,radius-15,0xff243341);
                disk(c,x,y,radius-19,0xff121923);
                disk(c,x,y,radius*.54f,a(hue,103));arc(c,x,y,radius*.54f,0,360,2,hue,false);
            }else if(red){
                arc(c,x,y,radius-19,base,sweep,13,0xff501522,false);
                arc(c,x,y,radius-19,base,sweep,4,0xffaf243b,false);
            }
        }
        if(light){
            float ring=radius-20;
            arc(c,x,y,ring,132,276,17,0xac33495a,true);
            if(u>0)arc(c,x,y,ring,data.negative?408:132,data.negative?-276*u:276*u,18,ink,true);
            for(int i=0;i<=30;i++){
                int save=c.save();c.rotate(132+276*i/30f,x,y);
                line(c,x+ring-24,y,x+ring-(i%5==0?40:33),y,i%5==0?3.4f:2,a(WHITE,165));
                c.restoreToCount(save);
            }
        }else if(gold){
            float step=sweep/36;
            for(int i=0;i<36;i++){
                int col=(data.negative?35-i:i)<36*u-.01f?ink:0xff252c34;
                arc(c,x,y,radius-31,base+i*step+1,step-2,27,col,false);
            }
            arc(c,x,y,radius-59,base,sweep,2.3f,0xff665f41,false);
        }else{
            float outer=radius-(red?35:28);
            float[][] lines=(red?Marks.racing:Marks.steel).lines;
            stroke(0xff8995a5,2);c.drawLines(lines[0],p);
            stroke(WHITE,4);c.drawLines(lines[1],p);
            if(red){stroke(hue,2.5f);c.drawLines(lines[2],p);}
            if(u>0)arc(c,x,y,radius-(red?18:53),data.negative?base+sweep:base,data.negative?-sweep*u:sweep*u,red?8:5,ink,false);
            if(meter()){
                int save=c.save();c.rotate(base+sweep*(data.negative?1-u:u),x,y);
                path.rewind();path.moveTo(x+outer+19,y);path.lineTo(x+outer-28,y-11);path.lineTo(x+outer-39,y);
                path.lineTo(x+outer-28,y+11);path.close();fill(ink);c.drawPath(path,p);
                stroke(WHITE,2);c.drawPath(path,p);c.restoreToCount(save);
            }
        }
        if(!light&&meter()){
            for(int i=0;i<=4;i++){
                double angle=Math.toRadians(base+sweep*i/4);
                float distance=radius-(blue?70:red?74:78);
                String progress=data.subdivision(data.negative?4-i:i,4);
                center(c,progress,x+distance*(float)Math.cos(angle),y+distance*(float)Math.sin(angle),21,42,0xffadbbc6,false);
            }
        }
        symbol(c,x,y-78,54,ink);
        float shift=icon?0:-15;
        center(c,data.value,x,y+shift,blue?89:94,blue?210:239,WHITE,true);
        center(c,data.unit,x,y+64+shift,33,197,blue?WHITE:ink,true);
        if(title)center(c,data.title,x,y+radius*.63f,34,248,light?WHITE:DIM,false);
        if(red)for(int j=0;j<3;j++)strip(c,x-33+j*23,y+radius*.79f,14,17,8,hue);
        else if(light||gold||blue){
            String caption=(!data.secondary.isEmpty()&&title)?data.secondary:"";
            if(!caption.isEmpty())center(c,caption,x,y+radius*.82f,26,130,ink,true);
        }
    }
    private void curve(Canvas c){
        float bottom=h*.56f;
        float top=h*.18f;
        int n=54;float dx=(w-76)/n;
        for(int k=0;k<n;k++){
            float x=24+k*dx;float z=Math.max(0,1-k/21f);
            float y=top+(bottom-top)*z*z;
            int color=k>45?0xfff13575:0xff2b445d;
            if(meter()&&(data.negative?n-1-k:k)<n*data.ratio)color=data.negative?0xff55f4db:hue;
            strip(c,x,y,dx*.80f,49,16,color);
            if(k%9==0){
                line(c,x+17,y-17,x+14,y-2,3,WHITE);
                if(meter())center(c,data.subdivision(data.negative?n-k:k,n),x+19,y-36,29,55,DIM,true);
            }
        }
        if(meter()){
            float at=Math.min(n-1,n*(data.negative?1-data.ratio:data.ratio)),z=Math.max(0,1-at/21f);
            float x=25+at*dx,y=top+(bottom-top)*z*z;
            strip(c,x-3,y-8,8,70,19,WHITE);bar(c,x-16,y+66,34,7,1,0xffff277d);
        }
        text(c,data.value,w*.56f,h*.66f,153,w*.43f,WHITE,Paint.Align.RIGHT,true,true);
        float left=w*.63f;
        if(title||icon){
            strip(c,left-10,h*.43f,w*.31f,50,18,0xff3af1ff);
            symbol(c,left+33,h*.43f+25,39,0xff0b1c32);
            text(c,title?data.title:"",left+(icon?66:18),h*.43f+25,33,w*.23f,0xff091622,Paint.Align.LEFT,true,false);
        }
        text(c,data.unit,left,h*.73f,66,w*.31f,0xff6be9fd,Paint.Align.LEFT,true,true);
        line(c,77,h-25,w-126,h-25,3,0xff38c2d6);
        for(int i=0;i<3;i++)strip(c,w-115+27*i,h-34,18,17,9,i==2?0xffff277d:0xff62fbff);
    }
    private void block(Canvas c){
        steel(c,5,5,w-5,h-5,30,0xe8102035,0xff567497);
        strip(c,17,6,211,14,14,WHITE);
        for(int i=0;i<6;i++)strip(c,w-165+24*i,3,14,20,10,i>=4?WHITE:0xffffa456);
        symbol(c,75,73,60,hue);
        if(title)text(c,data.title,icon?124:49,72,49,w-259,WHITE,Paint.Align.LEFT,true,false);
        if(!data.secondary.isEmpty())text(c,data.secondary,w-50,73,45,152,hue,Paint.Align.RIGHT,true,false);
        line(c,47,116,w-48,116,2,0xff62819d);
        text(c,data.value,58,211,159,w*.59f,WHITE,Paint.Align.LEFT,true,false);
        text(c,data.unit,w-48,225,63,w*.28f,hue,Paint.Align.RIGHT,true,false);
        ticks(c,53,h-94,w-107,42,36,true,active());
        if(meter())for(int i=0;i<5;i++)center(c,data.subdivision(data.negative?4-i:i,4),63+(w-126)*i/4,h-28,24,67,DIM,true);
    }
}
