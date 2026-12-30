package local.menglong.duorange;

import android.graphics.*;

/** Editor-only trace of the owner's first video frame after four-point alignment.
 * Local reference numbers are examples. Nothing in this renderer reaches Projector. */
final class ClusterGuide implements Editor.Guide {
    static final float ELECTRIC_X=1157f/1280f,FUEL_X=136f/1280f,RANGE_Y=443f/480f;
    private static final int WHITE=0xfff3f8ff,GREEN=0xff6effcd,ICE=0xff80c9ec;
    private final boolean clean;
    private final int opacity;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path shape=new Path();
    private Bitmap base;
    ClusterGuide(boolean blankNumbers,int alpha){clean=blankNumbers;opacity=alpha;}
    @Override public void draw(Canvas c,RectF area){
        if(area.width()<=0||area.height()<=0)return;
        if(base==null){base=Bitmap.createBitmap(1280,480,Bitmap.Config.ARGB_8888);build(new Canvas(base));}
        p.reset();p.setFilterBitmap(true);p.setAlpha(Math.round(opacity*2.55f));
        c.drawBitmap(base,null,area,p);
    }
    private void fill(int color){
        p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);
    }
    private void stroke(int color,float w){fill(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w);}
    private void text(Canvas c,String value,float x,float y,float z,int ink,boolean strong){
        fill(ink);p.setTypeface(strong?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
        p.setTextAlign(Paint.Align.CENTER);p.setTextSize(z);
        if(strong&&z>=38)p.setTextScaleX(1.37f);
        p.setShadowLayer(3,0,1,0x9903050a);
        c.drawText(value,x,y-(p.ascent()+p.descent())*.5f,p);p.clearShadowLayer();p.setTextScaleX(1);
    }
    private void line(Canvas c,float x,float y,float xx,float yy,int ink,float w){
        stroke(ink,w);c.drawLine(x,y,xx,yy,p);
    }
    private void polygon(Canvas c,int ink,float... v){
        shape.rewind();shape.moveTo(v[0],v[1]);
        for(int i=2;i<v.length;i+=2)shape.lineTo(v[i],v[i+1]);
        shape.close();fill(ink);c.drawPath(shape,p);
    }
    private void glow(Canvas c,float x,float y,float rx,float ry,int ink){
        int save=c.save();c.translate(x,y);c.scale(rx,ry);fill(WHITE);
        p.setShader(new RadialGradient(0,0,1,ink,ink&0xffffff,Shader.TileMode.CLAMP));
        c.drawCircle(0,0,1,p);c.restoreToCount(save);
    }
    private void build(Canvas c){
        c.drawColor(0xff030811);
        p.setShader(new LinearGradient(0,0,0,480,new int[]{0xff091228,0xff284267,0xff536986,0xff222e43,0xff152337},
            new float[]{0,.245f,.346f,.45f,1},Shader.TileMode.CLAMP));
        c.drawRect(0,0,1280,480,p);
        for(int i=0;i<153;i++){
            float x=(i*619)%1280,y=(i*367)%144;
            fill(i%3==0?0x96a9dfff:0x72f2fafb);c.drawCircle(x,y,i%6==0?1.6f:.9f,p);
        }
        for(int side=0;side<2;side++){
            int save=c.save();if(side==1)c.scale(-1,1,640,240);
            polygon(c,0xb11c3153,0,145,61,126,103,139,151,132,193,111,233,117,274,89,335,117,371,111,426,133,454,111,487,149,582,175,0,192);
            polygon(c,0xc728466a,56,168,196,112,220,131,268,118,285,101,351,120,354,138,418,142,488,167);
            polygon(c,0x5c6392b9,264,82,405,146,353,91,247,20);
            polygon(c,0x400bc8fd,270,16,367,103,467,152,340,56);
            c.restoreToCount(save);
        }
        glow(c,640,164,329,80,0xcce8fbff);
        fill(0xff1c283c);shape.rewind();shape.moveTo(0,190);shape.quadTo(640,127,1280,190);shape.lineTo(1280,480);shape.lineTo(0,480);shape.close();
        p.setShader(new LinearGradient(0,155,0,480,new int[]{0xff7f90ac,0xff25364e,0xff1b293d},new float[]{0,.15f,1},Shader.TileMode.CLAMP));
        c.drawPath(shape,p);
        glow(c,639,162,437,38,0x919acef4);
        text(c,"19:24",519,30,23,WHITE,true);text(c,"标准",643,30,23,WHITE,true);text(c,"8℃",763,30,23,WHITE,true);
        line(c,474,57,804,57,0x8ab1deff,1);glow(c,640,57,166,5,0xde99f8ff);
        text(c,"☼",344,36,31,0xff82ff37,true);text(c,"◈",310,36,20,0xff8bfa51,false);
        text(c,"↑",460,128,49,WHITE,true);
        text(c,"直行",528,119,24,WHITE,true);text(c,"路线示意",553,147,18,WHITE,false);
        line(c,751,112,751,151,WHITE,1.5f);text(c,"导航",792,128,19,WHITE,false);
        // Converging lane markings and the compact rear-view silhouette.
        polygon(c,0xff202c3c,584,187,674,187,832,480,448,480);
        line(c,583,200,479,441,0xffd9edff,3);line(c,575,204,471,439,0x90e4f8ff,2);
        for(int col=0;col<3;col++){
            float change=col==0?-45:col==1?105:154;
            float start=col==0?606:col==1?646:678;
            for(float[] interval:new float[][]{{.02f,.04f},{.07f,.10f},{.14f,.18f},{.23f,.29f},{.37f,.47f},{.68f,.85f}}){
                float t=interval[0],end=interval[1];
                line(c,start+change*t,192+289*t,start+change*end,192+289*end,col==2?WHITE:GREEN,2+4*t);
            }
        }
        fill(0xffb0dbea);c.drawRoundRect(582,236,595,246,2,2,p);
        glow(c,640,388,68,65,0x896795bd);
        polygon(c,0xffebeff5,605,409,608,357,620,342,657,342,672,357,675,410,667,424,611,424);
        fill(0xff384460);c.drawRoundRect(617,351,663,367,3,3,p);c.drawRoundRect(614,373,667,401,5,5,p);
        line(c,611,416,670,416,0xff7d89a1,6);
        for(int x:new int[]{611,669}){fill(0xfff33046);c.drawRoundRect(x-3,388,x+3,410,3,3,p);}
        fill(0xffc8d0d9);c.drawCircle(640,395,17,p);stroke(0xff828fa2,3);c.drawCircle(640,395,17,p);
        for(int k=0;k<2;k++){
            int saved=c.save();if(k==1)c.scale(-1,1,640,240);
            polygon(c,0xcffff31e,535,430,586,418,610,444,572,474,547,469);
            c.restoreToCount(saved);
        }
        for(int k=0;k<2;k++){
            int save=c.save();if(k==1)c.scale(-1,1,640,240);
            float[] yy={217,224,232,242,253,266,281,299,322,349,386};
            int ends=k==0?10:9;
            for(int j=0;j<ends;j++){
                float y=yy[j],b=yy[j+1]-2;
                float l=369-(y-217)*1.09f,r=420-(y-217)*.95f;
                float ll=369-(b-217)*1.09f,rr=420-(b-217)*.95f;
                if(j==ends-1)ll=99;
                polygon(c,j>=ends-(k==0?4:2)?0xff42dfaa:0x9398adc7,l,y,r,y,rr,b,ll,b);
            }
            line(c,408,244,270,397,0x7795bbe8,2);
            glow(c,241,350,155,43,0x9950f9c3);
            c.restoreToCount(save);
        }
        text(c,"READY",182,165,18,0xff9ffa3b,true);text(c,"115",182,210,67,WHITE,true);text(c,"km/h",182,263,21,WHITE,true);
        fill(WHITE);c.drawCircle(118,274,15,p);stroke(0xffe44745,3);c.drawCircle(118,274,16,p);
        text(c,"A",23,336,21,0xffeeb831,true);stroke(0xffeeb831,3);c.drawCircle(23,336,15,p);
        text(c,"能量输出",1094,169,17,GREEN,true);text(c,"20",1090,213,67,WHITE,true);text(c,"%",1167,231,21,WHITE,true);
        text(c,"2.5",1058,260,22,WHITE,true);text(c,"0%",1153,260,22,WHITE,true);
        text(c,"rpm×1000",1058,282,14,WHITE,false);text(c,"能量回收",1153,282,14,WHITE,false);
        text(c,"115",410,440,23,WHITE,true);text(c,"12580 km",378,461,21,WHITE,false);
        stroke(GREEN,4);c.drawArc(388,400,432,443,180,180,false,p);line(c,410,419,397,407,GREEN,4);
        text(c,"混动",870,448,20,WHITE,true);stroke(GREEN,5);c.drawCircle(870,416,18,p);line(c,851,411,889,411,GREEN,4);
        stroke(WHITE,2);c.drawRect(912,437,976,467,p);text(c,"D",944,452,24,GREEN,true);
        scale(c,false);scale(c,true);
    }
    private void scale(Canvas c,boolean ev){
        int x=ev?1134:128;
        text(c,"E",x-85,464,18,WHITE,true);text(c,"F",x+85,464,18,WHITE,true);
        for(int i=0;i<4;i++){
            fill(i<2?GREEN:0xffc8cdda);c.drawRoundRect(x-71+i*37,460,x-38+i*37,468,3,3,p);
        }
        int number=ev?1157:136;
        if(!clean)text(c,ev?"73":"413",number,443,21,WHITE,true);
        text(c,"km",number+(ev?30:37),443,17,WHITE,false);
        int left=ev?1105:87;
        stroke(WHITE,2);c.drawRoundRect(left-9,436,left+9,448,2,2,p);
        if(ev){line(c,left-4,433,left+4,433,WHITE,2);line(c,left,438,left,445,WHITE,2);}
        else{line(c,left-10,449,left+12,449,WHITE,2);line(c,left+8,436,left+14,445,WHITE,2);}
    }
}
