package local.menglong.duorange;
import android.app.Activity;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.FrameLayout;
/** Optional device UI test. Call run(activity) on the main thread in a device test build. */
public final class TouchTest {
  static long t=10000;
  static void touch(Editor e,int type,float x,float y){
    MotionEvent m=MotionEvent.obtain(10000,t+=100,type,x,y,0);e.onTouchEvent(m);m.recycle();
  }
  static void dual(Editor e,int type,float x,float y,float distance){
    MotionEvent.PointerCoords[] c={new MotionEvent.PointerCoords(),new MotionEvent.PointerCoords()};
    MotionEvent.PointerProperties[] prop={new MotionEvent.PointerProperties(),new MotionEvent.PointerProperties()};
    for(int i=0;i<2;i++){prop[i].id=i;prop[i].toolType=MotionEvent.TOOL_TYPE_FINGER;c[i].x=x+i*distance;c[i].y=y;}
    MotionEvent m=MotionEvent.obtain(10000,t+=100,type,2,prop,c,0,0,1,1,0,0,0,0);e.onTouchEvent(m);m.recycle();
  }
  static void assertTrue(boolean b,String what){if(!b)throw new AssertionError(what);System.out.println("PASS "+what);}
  static void near(float a,float b,String msg){assertTrue(Math.abs(a-b)<.001,msg);}
  public static void run(Activity ctx){
      if (ctx==null || Looper.myLooper()!=Looper.getMainLooper())
          throw new IllegalArgumentException("Requires an Activity on the main thread");
      Editor e=new Editor(ctx);FrameLayout parent=new FrameLayout(ctx);parent.addView(e);
      Bitmap bitmap=Bitmap.createBitmap(1280,520,Bitmap.Config.ARGB_8888);
      e.layout(0,0,1280,520);
      e.draw(new Canvas(bitmap));
      float x=e.cx(0),y=e.cy(0),s=e.pos.s[0];
      touch(e,0,x,y);touch(e,2,x-100,y-35);touch(e,1,x-100,y-35);
      near(e.cx(0),x-100,"move x");near(e.cy(0),y-35,"move y");near(e.pos.s[0],s,"move preserves scale");
      float ox=e.cx(0),oy=e.cy(0);x=e.cx(1);y=e.cy(1);
      touch(e,0,x,y);touch(e,1,x,y);
      assertTrue(e.select==1,"select fuel");
      float w=e.hw(1),h=e.hh(1);
      touch(e,0,x+w,y+h);touch(e,2,x+w*1.3f,y+h*1.3f);touch(e,1,x+w*1.3f,y+h*1.3f);
      near(e.pos.s[1],s*1.3f,"corner enlarge");near(e.pos.s[0],s,"independent scale");
      touch(e,0,x,y);dual(e,MotionEvent.ACTION_POINTER_DOWN|256,x,y,140);
      dual(e,2,x,y,105);dual(e,MotionEvent.ACTION_POINTER_UP|256,x,y,105);touch(e,1,x,y);
      near(e.pos.s[1],s*1.3f*.75f,"pinch shrink");near(e.cx(0),ox,"other x unchanged");near(e.cy(0),oy,"other y unchanged");
      e.locked=true;touch(e,0,x,y);touch(e,2,x+100,y-100);touch(e,1,x+100,y-100);
      near(e.cx(1),x,"driving lock");
      bitmap.recycle();
      System.out.println("TouchTest PASS");
  }
}
