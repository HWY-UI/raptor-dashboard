"""Create local Java stubs for Editor gesture checks. No stubs enter the Android package."""
from pathlib import Path
import sys
base=Path(sys.argv[1])
def stub(n,body):
 package,name=n.rsplit('.',1)
 path=base/(n.replace('.','/')+'.java');path.parent.mkdir(exist_ok=True,parents=True)
 path.write_text('package '+package+'; public class '+name+body)
stub('android.content.Context','{public android.content.res.Resources getResources(){return new android.content.res.Resources();}}')
stub('android.content.res.Resources','{public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}')
stub('android.util.DisplayMetrics','{public float density=1;}')
stub('android.graphics.Paint','{public Paint(int a){}}')
stub('android.graphics.RectF','''{public float left,top,right,bottom;public float width(){return right-left;} public float height(){return bottom-top;}public boolean intersects(float l,float t,float r,float b){return r>left&&b>top&&l<right&&t<bottom;}}''')
stub('android.view.View','''{public View(android.content.Context c){}public void setContentDescription(CharSequence c){}public void invalidate(){} public boolean performClick(){return true;} public android.view.ViewParent getParent(){return (ViewParent)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{ViewParent.class},(p,m,a)->null);}}''')
stub('android.view.MotionEvent','''{int a;float x,y,d;public MotionEvent(int a,float x,float y,float d){this.a=a;this.x=x;this.y=y;this.d=d;}public int getActionMasked(){return a;}public float getX(){return x;}public float getY(){return y;}public float getX(int i){return x+i*d;}public float getY(int i){return y;}public int getActionIndex(){return d==0?0:1;}public int getPointerId(int i){return i;}public int findPointerIndex(int i){return i>=0&&i<getPointerCount()?i:-1;}public int getPointerCount(){return d==0?1:2;}}''')
stub('local.menglong.duorange.HostUI','''{
static int checks;
static void near(float a,float b){if(Math.abs(a-b)>.003)throw new AssertionError(a+" expected "+b);checks++;}
static void event(Editor e,int a,float x,float y,float d){e.onTouchEvent(new android.view.MotionEvent(a,x,y,d));}
static void drag(Editor e,float x,float y,float toX,float toY){
 event(e,0,x,y,0);event(e,2,toX,toY,0);event(e,1,toX,toY,0);
}
public static void main(String[] args){
 for(int panel:new int[]{720,960,1280,1920,2560})for(float dp:new float[]{1,1.5f,2})for(int selected:new int[]{0,1,2}){
 Editor e=new Editor(new android.content.Context());
 e.pos.w=panel;e.pos.h=panel*3/8;
 e.screen.left=18;e.screen.top=12;e.screen.right=18+520*dp;e.screen.bottom=12+195*dp;
 int i=selected,b=(i+1)%3,c=(i+2)%3;
 float bx=e.pos.s[b],cx=e.cx(c),cy=e.cy(c),cs=e.pos.s[c];
 float x=e.cx(i),y=e.cy(i),oldX=e.cx(b),oldY=e.cy(b),size=e.pos.s[i];
 float toX=i==2?x+100*dp:x-25;drag(e,x,y,toX,y-35);near(e.select,i);near(e.cx(i),toX);near(e.cy(i),y-35);near(e.pos.s[i],size);
 float xx=e.cx(i),yy=e.cy(i),w=e.hw(i),h=e.hh(i);
 drag(e,xx+w,yy+h,xx+w*1.75f,yy+h*1.75f);near(e.pos.s[i],size*1.75f);
 event(e,0,xx,yy,0);event(e,5,xx,yy,100);event(e,2,xx,yy,70);event(e,6,xx,yy,70);event(e,1,xx,yy,0);near(e.pos.s[i],size*1.75f*.7f);near(e.cx(i),xx);near(e.cy(i),yy);
 String saved=e.pos.signature();drag(e,xx,yy,e.cx(b),e.cy(b));
 if(!e.pos.signature().equals(saved)||e.warning.isEmpty())throw new AssertionError("overlap must roll back");
 checks++;event(e,0,xx,yy,0);event(e,2,xx+12,yy-10,0);event(e,3,xx+12,yy-10,0);
 if(!e.pos.signature().equals(saved))throw new AssertionError("cancel must roll back");
 checks++;e.locked=true;drag(e,xx,yy,xx-35,yy-35);near(e.cx(i),xx);near(e.cy(i),yy);near(e.cx(b),oldX);near(e.cy(b),oldY);near(e.pos.s[b],bx);near(e.cx(c),cx);near(e.cy(c),cy);near(e.pos.s[c],cs);
 }
 System.out.println("Editor host simulation PASS "+checks+" tests over 5 panel sizes, 3 preview sizes, three independent digits");
}
}''')
