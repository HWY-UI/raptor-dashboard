package local.menglong.duorange;

/** Normalized source points for an in-memory, four-corner alignment guide. */
final class PhotoQuad {
    final float[] xy=new float[8];
    int start;
    int opacity=65;
    PhotoQuad(){reset();}
    PhotoQuad(PhotoQuad source){set(source);}
    void set(PhotoQuad source){
        System.arraycopy(source.xy,0,xy,0,8);start=source.start;opacity=source.opacity;
    }
    void reset(){
        float[] defaults={0,0,1,0,1,1,0,1};
        System.arraycopy(defaults,0,xy,0,8);start=0;
    }
    void rotate(){start=(start+3)%4;}
    float x(int corner){return xy[((corner+start)%4)*2];}
    float y(int corner){return xy[((corner+start)%4)*2+1];}
    boolean valid(){
        float area=0;
        for(int i=0;i<4;i++){
            float x=x(i),y=y(i),x2=x(i+1),y2=y(i+1);
            if(!Engine.valid(x,0,1)||!Engine.valid(y,0,1))return false;
            float dx=x2-x,dy=y2-y;
            if(dx*dx+dy*dy<.0025f)return false;
            if(dx*(y(i+2)-y2)-dy*(x(i+2)-x2)<.001f)return false;
            area+=x*y2-y*x2;
        }
        return area>=.03f;
    }
    boolean move(int corner,float x,float y){
        if(corner<0||corner>3||!Float.isFinite(x)||!Float.isFinite(y))return false;
        int i=((corner+start)%4)*2;
        float ox=xy[i],oy=xy[i+1];xy[i]=Math.max(0,Math.min(1,x));xy[i+1]=Math.max(0,Math.min(1,y));
        if(valid())return true;
        xy[i]=ox;xy[i+1]=oy;return false;
    }
    void source(float width,float height,float[] result){
        for(int i=0;i<4;i++){result[2*i]=x(i)*width;result[2*i+1]=y(i)*height;}
    }
}
