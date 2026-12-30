package local.menglong.duorange;

import android.content.ContentResolver;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import java.io.IOException;

/** Local reference layer. No file or bitmap reference is exposed to projected digits or exports. */
final class PhotoGuide implements Editor.Guide {
    final Bitmap bitmap;
    final PhotoQuad corners;
    private final float[] from=new float[8],to=new float[8];
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix=new Matrix();
    private final Path clip=new Path();
    PhotoGuide(Bitmap image){this(image,new PhotoQuad());}
    PhotoGuide(Bitmap image,PhotoQuad points){bitmap=image;corners=points;}
    PhotoGuide copy(){return new PhotoGuide(bitmap,new PhotoQuad(corners));}
    static Bitmap decode(ContentResolver resolver,Uri uri)throws IOException{
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri),(decoder,info,source)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            if(w<100||h<80||w>20000||h>20000||info.isAnimated())
                throw new IllegalArgumentException("请选择清晰的静态照片");
            float k=Math.min(1f,Math.min(2560f/w,Math.min(1800f/h,
                    (float)Math.sqrt(2073600.0/((long)w*h)))));
            if(k<1)decoder.setTargetSize(Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
    boolean fit(RectF screen){
        if(bitmap==null||bitmap.isRecycled()||!corners.valid()||screen.width()<=0||screen.height()<=0)return false;
        corners.source(bitmap.getWidth(),bitmap.getHeight(),from);
        to[0]=to[6]=screen.left;to[2]=to[4]=screen.right;
        to[1]=to[3]=screen.top;to[5]=to[7]=screen.bottom;
        return matrix.setPolyToPoly(from,0,to,0,4);
    }
    @Override public void draw(Canvas c,RectF screen){
        if(!fit(screen))return;
        int depth=c.save();
        clip.rewind();clip.addRoundRect(screen,7,7,Path.Direction.CW);c.clipPath(clip);
        pen.setAlpha(Math.round(corners.opacity*2.55f));c.drawBitmap(bitmap,matrix,pen);
        c.restoreToCount(depth);
    }

    static final class Corners extends View {
        private final MainActivity host;
        private final PhotoGuide guide;
        private final RectF image=new RectF();
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Path shade=new Path(),shape=new Path();
        private final String[] titles={"左上","右上","右下","左下"};
        private final float[] xy=new float[8];
        private int selected=-1;
        private final PhotoQuad before=new PhotoQuad();
        private final float dp;
        Corners(MainActivity owner,PhotoGuide source){
            super(owner);host=owner;guide=source;dp=getResources().getDisplayMetrics().density;
            setContentDescription("拖动左上、右上、右下和左下四个角点，对齐仪表的四个边角");
        }
        private void style(int color,float weight){
            ink.reset();ink.setColor(color);ink.setAntiAlias(true);
            if(weight>0){ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(weight*dp);}
        }
        @Override protected void onDraw(Canvas c){
            Bitmap bmp=guide.bitmap;float inset=22*dp;
            float k=Math.min((getWidth()-2*inset)/bmp.getWidth(),(getHeight()-2*inset)/bmp.getHeight());
            if(k<=0||bmp.isRecycled())return;
            float dx=(getWidth()-k*bmp.getWidth())*.5f,dy=(getHeight()-k*bmp.getHeight())*.5f;
            image.set(dx,dy,getWidth()-dx,getHeight()-dy);
            style(Color.WHITE,0);ink.setFilterBitmap(true);c.drawBitmap(bmp,null,image,ink);
            guide.corners.source(image.width(),image.height(),xy);
            shape.rewind();
            for(int i=0;i<4;i++){
                float x=xy[i*2]+=dx,y=xy[i*2+1]+=dy;
                if(i==0)shape.moveTo(x,y);else shape.lineTo(x,y);
            }
            shape.close();
            shade.rewind();shade.setFillType(Path.FillType.EVEN_ODD);
            shade.addRect(image,Path.Direction.CW);shade.addPath(shape);
            style(0xad030a0c,0);c.drawPath(shade,ink);
            style(0xff70ead0,2);c.drawPath(shape,ink);
            for(int i=0;i<4;i++){
                float x=xy[2*i],y=xy[2*i+1],sz=i==selected?13:9;
                int tint=i==selected?0xffffbf6b:0xff88eed3;
                style(0xff0b1d24,0);c.drawCircle(x,y,(sz+2)*dp,ink);
                style(tint,0);c.drawCircle(x,y,sz*dp,ink);
                style(0xff112f37,0);c.drawCircle(x,y,3*dp,ink);
                float x1=x+(x<getWidth()*.5f?40:-40)*dp,y1=y+(y<getHeight()*.5f?20:-20)*dp;
                style(0xee111e24,0);c.drawRoundRect(x1-23*dp,y1-14*dp,x1+23*dp,y1+14*dp,7*dp,7*dp,ink);
                style(tint,0);ink.setTextAlign(Paint.Align.CENTER);ink.setTextSize(15*dp);
                c.drawText(titles[i],x1,y1-(ink.ascent()+ink.descent())*.5f,ink);
            }
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(host.srv!=null&&host.srv.moving())return false;
            int action=e.getActionMasked();
            float x=e.getX(),y=e.getY();
            if(action==MotionEvent.ACTION_DOWN){
                float best=42*dp;selected=-1;
                for(int j=0;j<4;j++){
                    float d=(float)Math.hypot(x-xy[j*2],y-xy[2*j+1]);
                    if(d<best){best=d;selected=j;}
                }
                if(selected>=0)before.set(guide.corners);invalidate();return true;
            }
            if(selected<0)return true;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
                guide.corners.set(before);selected=-1;
            }else if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
                boolean ok=guide.corners.move(selected,(x-image.left)/image.width(),(y-image.top)/image.height());
                if(action==MotionEvent.ACTION_UP){if(!ok)host.toast("请保持四角顺序，避免边线交叉");selected=-1;}
            }
            invalidate();return true;
        }
    }
}
