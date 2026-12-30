package local.menglong.duorange;

import android.content.Context;
import android.graphics.*;
import android.view.*;


final class Editor extends View {
    interface Listener {void edit(boolean done);}
    interface Guide {void draw(Canvas canvas,RectF area);}
    Guide guide;
    boolean clean,guideOnly;
    final int[] opacity=new int[Positions.SIZE];
    {java.util.Arrays.fill(opacity,100);}
    Listener listener;
    Positions pos=new Positions();
    Engine.Pair demo=Engine.PREVIEW;
    final RectF screen=new RectF();
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float downX,downY,startX,startY,startSize,refDistance;
    private boolean corner,pinching,moved,finishedPinch;
    private int primary=-1,secondary=-1;
    private Positions initial;
    String warning="";
    int select=0;
    boolean locked,onlySelected;
    final float dp;
    Editor(Context c){super(c);dp=c.getResources().getDisplayMetrics().density;
        setContentDescription("续航、油量与动力读数位置预览，拖动数字移动，拖动角点或双指缩放");}
    void set(Positions layout){cancel();pos=layout;warning="";invalidate();}
    void lock(boolean lock){if(lock)cancel();locked=lock;}
    void choose(int i){if(!pos.shown(i))return;cancel();select=i;warning="";changed(false);}
    void cancel(){
        if(initial==null)return;
        pos.copyItem(select,initial);release();changed(false);
    }
    private void release(){
        primary=secondary=-1;initial=null;pinching=false;finishedPinch=false;
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
    }
    private WidgetPainter widgets;
    float cx(int i){return screen.left+pos.x[i]*screen.width();}
    float cy(int i){return screen.top+pos.y[i]*screen.height();}
    float hw(int i){return pos.halfW(i)*screen.width()/pos.w;}
    float hh(int i){return pos.halfH(i)*screen.height()/pos.h;}
    void changed(boolean done){invalidate();if(listener!=null)listener.edit(done);}
    @Override protected void onDraw(Canvas c){
        float w=getWidth()-24*dp,h=getHeight()-22*dp;
        float factor=Math.min(w/pos.w,h/pos.h);
        if(factor<=0)return;
        screen.set((getWidth()-pos.w*factor)/2,(getHeight()-pos.h*factor)/2,
                   (getWidth()+pos.w*factor)/2,(getHeight()+pos.h*factor)/2);
        p.reset();p.setAntiAlias(true);p.setColor(0xff071017);c.drawRoundRect(screen,10*dp,10*dp,p);
        if(guide!=null)guide.draw(c,screen);
        p.setStrokeWidth(dp);p.setStyle(Paint.Style.STROKE);p.setColor(0xff375360);
        c.drawRoundRect(screen,10*dp,10*dp,p);p.setColor(0xff18303a);
        if(guide==null&&!clean)for(int i=1;i<8;i++){
            float x=screen.left+i*screen.width()/8f;c.drawLine(x,screen.top,x,screen.bottom,p);
            if(i%2==0){float y=screen.top+i*screen.height()/8f;c.drawLine(screen.left,y,screen.right,y,p);}
        }
        if(guideOnly)return;
        for(int i=0;i<pos.end();i++){
            if(!pos.shown(i))continue;
            float x=cx(i),y=cy(i),a=hw(i),b=hh(i);
            if(i==select&&!clean){
                p.reset();p.setAntiAlias(true);p.setColor(!pos.safe()?0xffff8575:Projector.color(i));
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.3f*dp);
                c.drawRoundRect(x-a,y-b,x+a,y+b,4*dp,4*dp,p);
                p.setStyle(Paint.Style.FILL);
                for(int hSign:new int[]{-1,1})for(int vSign:new int[]{-1,1})
                    c.drawCircle(x+hSign*a,y+vSign*b,4*dp,p);
            }
            String val=demo.value(i);
            if(!clean||!val.isEmpty())
            {
                String text=val.isEmpty()?Projector.marker(pos,i):val;
                if(pos.look[i]!=0){
                    if(widgets==null)widgets=new WidgetPainter();
                    int layer=opacity[i]<100?c.saveLayerAlpha(x-a,y-b,x+a,y+b,Math.round(opacity[i]*2.55f)):-1;
                    widgets.draw(c,new WidgetLook.Content(pos,i,text,demo.level(i),pos.look[i]),x,y,screen.height()*pos.s[i]);
                    if(layer>=0)c.restoreToCount(layer);
                }else Projector.paintDigit(c,p,text,i,x,y,screen.height()*pos.s[i],opacity[i]);
            }
        }
    }
    private float span(MotionEvent m,int a,int b){
        return (float)Math.hypot(m.getX(a)-m.getX(b),m.getY(a)-m.getY(b));
    }
    private boolean begin(MotionEvent m){
        cancel();
        float x=m.getX(),y=m.getY(),best=Float.MAX_VALUE;
        int hit=-1;
        for(int j=0;j<pos.end();j++){
            if(!pos.shown(j))continue;
            if(onlySelected&&j!=select)continue;
            float a=Math.abs(x-cx(j)),b=Math.abs(y-cy(j));
            float score=(a<=hw(j)&&b<=hh(j)?0:10000)+a+b;
            if(a<=hw(j)+12*dp&&b<=hh(j)+15*dp&&score<best){hit=j;best=score;}
        }
        if(hit<0)return false; // Let the page scroll from blank areas.
        select=hit;warning="";initial=new Positions(pos);primary=m.getPointerId(0);
        downX=x;downY=y;startX=pos.x[hit];startY=pos.y[hit];startSize=pos.s[hit];
        float dx=Math.abs(x-cx(hit)),dy=Math.abs(y-cy(hit));
        corner=dx>hw(hit)*.55f&&dy>hh(hit)*.35f&&Math.hypot(dx-hw(hit),dy-hh(hit))<=13*dp;
        refDistance=Math.max(dp,(float)Math.hypot(dx,dy));
        moved=pinching=finishedPinch=false;
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        changed(false);return true;
    }
    private void update(MotionEvent m){
        if(finishedPinch)return;
        int a=m.findPointerIndex(primary),i=select;
        if(a<0){cancel();return;}
        float x=m.getX(a),y=m.getY(a);
        if(pinching){
            int b=m.findPointerIndex(secondary);
            if(b<0){cancel();return;}
            pos.set(i,startX,startY,startSize*span(m,a,b)/refDistance);
        }else{
            if(!moved&&Math.hypot(x-downX,y-downY)<2*dp)return;
            if(corner){
                float refX=screen.left+startX*screen.width(),refY=screen.top+startY*screen.height();
                pos.set(i,startX,startY,startSize*(float)Math.hypot(x-refX,y-refY)/refDistance);
            }else pos.set(i,startX+(x-downX)/screen.width(),startY+(y-downY)/screen.height(),startSize);
        }
        moved=true;changed(false);
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(MotionEvent m){
        if(locked||clean||screen.width()<=0||screen.height()<=0){cancel();return false;}
        int action=m.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)return begin(m);
        if(initial==null)return false;
        switch(action){
            case MotionEvent.ACTION_POINTER_DOWN:
                if(m.getPointerCount()==2&&!finishedPinch){
                    int a=m.findPointerIndex(primary);
                    if(a<0){cancel();break;}
                    int b=1-a;
                    secondary=m.getPointerId(b);
                    refDistance=Math.max(dp,span(m,a,b));
                    startX=pos.x[select];startY=pos.y[select];startSize=pos.s[select];pinching=true;
                }
                break;
            case MotionEvent.ACTION_MOVE:update(m);break;
            case MotionEvent.ACTION_POINTER_UP:
                int lifted=m.getPointerId(m.getActionIndex());
                if(lifted==primary||lifted==secondary){update(m);pinching=false;finishedPinch=true;}
                break;
            case MotionEvent.ACTION_UP:
                update(m);
                if(initial==null)break;
                if(!pos.safe()){
                    warning=pos.problem()+"，已撤销";cancel();break;
                }
                release();
                if(!moved)performClick();
                changed(moved);break;
            case MotionEvent.ACTION_CANCEL:cancel();break;
        }
        return true;
    }
}
