package local.menglong.duorange;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.List;

/** Target-display relative coordinates; each reading owns its own window. */
final class Positions {
    static final int BASE=3,FIXED=BASE+Powertrain.COUNT,SIZE=FIXED+CustomData.MAX,LITERS=2;
    static final float MIN=.032f,MIN_FIELD=.018f,MAX=.18f;
    static final String[] LABELS={"纯电","燃油","油量","发动机转速","发动机功率","前电机转速","前电机功率","后电机转速","后电机功率","未分轴功率"};
    private static final float[] DEFAULT_X=Arrays.copyOf(new float[]{.84f,.16f,.16f,.17f,.83f,.17f,.83f,.17f,.83f,.83f},SIZE);
    private static final float[] DEFAULT_Y=Arrays.copyOf(new float[]{.76f,.76f,.875f,.17f,.17f,.29f,.29f,.41f,.41f,.53f},SIZE);
    private static final float[] DEFAULT_S=Arrays.copyOf(new float[]{.075f,.075f,.052f,.046f,.046f,.046f,.046f,.046f,.046f,.046f},SIZE);
    private static final float[] STEPS={.043f,.038f,.032f,.028f,.024f,.022f,.020f,.019f,MIN_FIELD};
    static {
        float[] columns={.835f,.165f,.50f};
        for(int i=FIXED;i<SIZE;i++){
            int slot=i-FIXED;
            DEFAULT_X[i]=columns[(slot/6)%3];
            DEFAULT_Y[i]=.155f+.095f*(slot%6);DEFAULT_S[i]=.043f;
        }
    }
    final float[] x=DEFAULT_X.clone(),y=DEFAULT_Y.clone(),s=DEFAULT_S.clone();
    final int[] look=new int[SIZE];
    int w=1280,h=480,driveMask;
    float halfWidthScale(int slot){return look[slot]==0?widthFactor(slot):WidgetLook.width(look[slot]);}
    float halfHeightScale(int slot){return look[slot]==0?.63f:WidgetLook.height(look[slot]);}
    float minScale(int slot){return look[slot]!=0?.026f:slot>=FIXED?MIN_FIELD:MIN;}
    boolean styled(){
        for(int i=0;i<FIXED+count;i++)if(look[i]!=0)return true;
        return false;
    }
    boolean usesLevels(){return electric&&look[0]!=0||fuel&&look[1]!=0||volume&&look[2]!=0;}
    String designs(){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<FIXED+count;i++){if(i>0)out.append(',');out.append(look[i]);}
        return out.toString();
    }
    void readDesigns(String encoded){
        Arrays.fill(look,0);
        if(encoded==null||encoded.isEmpty())return;
        String[] fields=encoded.split(",",-1);
        if(fields.length!=FIXED+count)throw new IllegalArgumentException("组件数量不匹配");
        for(int i=0;i<fields.length;i++){
            if(!fields[i].matches("0|[1-9][0-9]{0,3}"))throw new IllegalArgumentException("组件编号无效");
            int code=Integer.parseInt(fields[i]);
            if(!WidgetLook.legal(code))throw new IllegalArgumentException("不支持的组件样式");
            look[i]=code;
        }
    }
    boolean volume=true,electric=true,fuel=true;
    final CustomData.Field[] fields=new CustomData.Field[CustomData.MAX];
    int count;
    boolean showNames=true,keepMarks;
    String label(int slot){return slot<FIXED?LABELS[slot]:slot<FIXED+count?fields[slot-FIXED].label:"自定义数据";}
    String identifiers(){
        StringBuilder value=new StringBuilder();
        for(int i=0;i<count;i++){if(i>0)value.append(',');value.append(fields[i].id);}
        return value.toString();
    }
    int demand(){
        int flags=driveMask;
        for(int i=0;i<count;i++)flags|=fields[i].flags;
        return flags;
    }
    // A single flag records that an ordered catalog is present. Its length is independent of int width.
    int additional(){return count==0?0:1<<FIXED;}
    void replace(List<CustomData.Field> items){
        if(items.size()>fields.length)throw new IllegalArgumentException();
        if(count>0){
            int[] previous=Arrays.copyOfRange(look,FIXED,FIXED+count);
            Arrays.fill(look,FIXED,look.length,0);
            for(int n=0;n<items.size();n++)for(int j=0;j<count;j++)
                if(items.get(n)==fields[j]){look[FIXED+n]=previous[j];break;}
        }
        Arrays.fill(fields,null);count=items.size();
        for(int i=0;i<count;i++){
            CustomData.Field field=items.get(i);
            if(field==null||items.indexOf(field)!=i)throw new IllegalArgumentException();
            fields[i]=field;
        }
    }
    boolean arrange(List<CustomData.Field> items,boolean align){
        int before=count;
        replace(items);
        if(align&&count>0){
            if(styled())return pack(0);
            if(count<=6)for(float column:new float[]{.835f,.165f,.50f,.34f,.66f})
                for(float size:new float[]{.043f,.038f,MIN}){
                    for(int n=0;n<count;n++)set(FIXED+n,column,DEFAULT_Y[FIXED+n],size);
                    if(safe())return true;
                }
            return pack(0);
        }
        if(count<=before)return safe();
        int needed=count;
        for(int j=before;j<needed;j++)reset(FIXED+j);
        return safe()||pack(before);
    }
    private boolean overlapsBefore(int i){
        for(int j=0;j<i;j++)if(shown(j)&&intersects(i,j))return true;
        return false;
    }
    private boolean pack(int from){
        for(float scale:STEPS){
            float maxW=0,maxH=0;
            for(int i=FIXED+from;i<FIXED+count;i++){
                float actual=Math.max(scale,minScale(i));maxW=Math.max(maxW,actual*halfWidthScale(i));
                maxH=Math.max(maxH,actual*halfHeightScale(i));
            }
            int columns=(int)(w/(h*maxW*2+10));
            int lines=(int)(h/(h*maxH*2+10));
            if(columns*lines<count-from)continue;
            int index=from;
            for(int col=0;col<columns&&index<count;col++)for(int row=0;row<lines&&index<count;row++){
                int i=FIXED+index;
                set(i,1-(col+.5f)/columns,(row+.5f)/lines,scale);
                if(!overlapsBefore(i))index++;
            }
            if(index==count&&safe())return true;
        }
        return false;
    }
    /** Reflow selected data only. The same position object is used to render and apply a thumbnail. */
    Positions template(int style){
        if(style<0||style>3||mask()==0)return null;
        int n=count+Integer.bitCount(mask()&((1<<FIXED)-1));
        int initial=style==3?Math.min(3,n):style==2?Math.min(2,n):1;
        int[] indices=new int[n];
        for(int slot=0,k=0;slot<end();slot++)if(shown(slot))indices[k++]=slot;
        for(int columns=initial;columns<=Math.min(n,Math.max(12,w/64));columns++){
            int lines=(n+columns-1)/columns;
            float dx=.96f/columns;
            float spacing=style==3?.152f:.148f;
            if(styled())for(int i:indices)if(look[i]!=0)
                spacing=Math.max(spacing,2*halfHeightScale(i)*WidgetLook.initial(look[i])+.035f);
            float dy=Math.min(spacing,.94f/lines);
            float top=style==3?.97f-lines*dy:(1-lines*dy)*.5f;
            Positions trial=new Positions(this);
            boolean fit=true;
            for(int k=0;k<n;k++){
                int slot=indices[k];
                int col=style==3?k%columns:k/lines;
                int row=style==3?k/columns:k%lines;
                float nominal=look[slot]==0?DEFAULT_S[slot]:WidgetLook.initial(look[slot]);
                float size=Math.min(nominal,Math.min((dx*w-9)/(2*halfWidthScale(slot)*h),(dy*h-9)/(2*halfHeightScale(slot)*h)));
                if(size<minScale(slot)){fit=false;break;}
                float horizontal=.02f+dx*(col+.5f);
                if(style==0)horizontal=1-horizontal;
                if(columns==1&&style<2)horizontal=style==0?.835f:.165f;
                if(columns==2&&style==2)horizontal=col==0?.205f:.795f;
                trial.set(slot,horizontal,top+(row+.5f)*dy,size);
            }
            if(fit&&trial.safe())return trial;
        }
        return null;
    }
    Positions(){}
    Positions(Positions other){
        w=other.w;h=other.h;setMask(other.mask());
        showNames=other.showNames;keepMarks=other.keepMarks;count=other.count;
        System.arraycopy(other.fields,0,fields,0,fields.length);
        for(int i=0;i<FIXED+count;i++)copyItem(i,other);
    }
    boolean custom(){return count>0||driveMask!=0||!electric||!fuel;}
    int mask(){return (electric?1:0)|(fuel?2:0)|(volume?4:0)|(driveMask<<BASE)|additional();}
    void setMask(int bits){
        electric=(bits&1)!=0;fuel=(bits&2)!=0;volume=(bits&4)!=0;driveMask=(bits>>>BASE)&Powertrain.ALL;
    }
    boolean shown(int i){return i>=FIXED?i<FIXED+count:i>=0&&(mask()&(1<<i))!=0;}
    int first(){int n=Integer.numberOfTrailingZeros(mask());return n<SIZE?n:0;}
    int end(){return count>0?FIXED+count:driveMask==0?BASE:FIXED;}
    boolean hasData(Engine.Pair data){
        if(data==null)return false;
        if(electric&&!data.e.isEmpty()||fuel&&!data.g.isEmpty()||volume&&!data.liters.isEmpty())return true;
        for(int i=BASE;i<end();i++)if(shown(i)&&!data.value(i).isEmpty())return true;
        return false;
    }
    void copyItem(int i,Positions other){x[i]=other.x[i];y[i]=other.y[i];s[i]=other.s[i];look[i]=other.look[i];}
    void reset(int i){set(i,DEFAULT_X[i],DEFAULT_Y[i],look[i]!=0?WidgetLook.initial(look[i]):i>=FIXED?.043f:i>=BASE?.046f:i==LITERS?.052f:.075f);}
    static float clamp(float n,float lo,float hi){return Math.max(lo,Math.min(hi,n));}
    static boolean validSize(int width,int height){return width>=100&&height>=80&&width<=16384&&height<=16384;}
    static float widthFactor(int i){return i>=FIXED?7.95f:i>=BASE?3.55f:i==LITERS?2.17f:1.39f;}
    void set(int i,float left,float top,float size){
        if(!Float.isFinite(left)||!Float.isFinite(top)||!Float.isFinite(size)){reset(i);return;}
        float max=Math.min(MAX,Math.min((w-8)/(2*halfWidthScale(i)*h),(h-8)/(2*halfHeightScale(i)*h)));
        s[i]=clamp(size,Math.min(minScale(i),max),max);
        float dx=halfW(i)/w,dy=halfH(i)/h;
        x[i]=clamp(left,dx,1-dx);y[i]=clamp(top,dy,1-dy);
    }
    void adjust(int i,int dx,int dy,int ds){
        set(i,x[i]+dx/(float)w,y[i]+dy/(float)h,s[i]+ds/(float)h);
    }
    float halfW(int i){return h*s[i]*halfWidthScale(i)+3;}
    float halfH(int i){return h*s[i]*halfHeightScale(i)+3;}
    int left(int i){return Math.max(0,(int)Math.floor(x[i]*w-halfW(i)));}
    int right(int i){return Math.min(w,(int)Math.ceil(x[i]*w+halfW(i)));}
    int top(int i){return Math.max(0,(int)Math.floor(y[i]*h-halfH(i)));}
    int bottom(int i){return Math.min(h,(int)Math.ceil(y[i]*h+halfH(i)));}
    boolean sameGeometry(Positions b){
        return this==b||b!=null&&w==b.w&&h==b.h&&mask()==b.mask()&&
            (count==0||showNames==b.showNames&&keepMarks==b.keepMarks&&Arrays.equals(fields,b.fields))&&
            coordinatesEqual(b);
    }
    private boolean coordinatesEqual(Positions b){
        for(int i=0;i<FIXED+count;i++)if(look[i]!=b.look[i]||x[i]!=b.x[i]||y[i]!=b.y[i]||s[i]!=b.s[i])return false;
        return true;
    }
    boolean intersects(int i,int j){
        return left(i)<right(j)&&left(j)<right(i)&&top(i)<bottom(j)&&top(j)<bottom(i);
    }
    boolean collide(){
        for(int i=0;i<end();i++)if(shown(i)&&overlapsBefore(i))return true;
        return false;
    }
    boolean enable(int i){
        if(i<0||i>=FIXED)return false;
        int old=mask();setMask(old|(1<<i));
        if(safe()||place(i))return true;
        setMask(old);return false;
    }
    private boolean place(int i){
        float ox=x[i],oy=y[i],os=s[i];
        for(float scale:new float[]{os,MIN})for(float y:new float[]{.17f,.29f,.41f,.53f,.65f,.8f,.91f,.07f})
            for(float x:new float[]{.17f,.83f,.36f,.64f,.5f}){
                set(i,x,y,scale);if(safe())return true;
            }
        x[i]=ox;y[i]=oy;s[i]=os;return false;
    }
    boolean fitWidget(int i,float centerX,float centerY,float size){
        set(i,centerX,centerY,size);
        if(safe())return true;
        for(float ratio:new float[]{1f,.85f,.70f,.55f,.4f}){
            float best=Float.MAX_VALUE,bx=centerX,by=centerY;
            set(i,centerX,centerY,size*ratio);
            float dx=halfW(i)/w,dy=halfH(i)/h;
            for(int column=0;column<=20;column++)for(int row=0;row<=18;row++){
                x[i]=dx+(1-2*dx)*column/20f;y[i]=dy+(1-2*dy)*row/18f;
                float cost=(x[i]-centerX)*(x[i]-centerX)+(y[i]-centerY)*(y[i]-centerY);
                if(cost>=best)continue;
                boolean ok=true;
                for(int j=0;j<end();j++)if(i!=j&&shown(j)&&intersects(i,j)){ok=false;break;}
                if(ok){best=cost;bx=x[i];by=y[i];}
            }
            if(best<Float.MAX_VALUE){set(i,bx,by,size*ratio);return safe();}
        }
        return false;
    }
    boolean safe(){
        if(!validSize(w,h)||mask()==0||collide())return false;
        for(int i=0;i<end();i++){
            if(!shown(i))continue;
            if(!Float.isFinite(x[i]+y[i]+s[i])||s[i]<=0||s[i]>MAX||
                x[i]*w<halfW(i)-.01||x[i]*w>w-halfW(i)+.01||
                y[i]*h<halfH(i)-.01||y[i]*h>h-halfH(i)+.01)return false;
        }
        return true;
    }
    String problem(){
        if(mask()==0)return "至少保留一项投射读数";
        for(int i=0;i<end();i++)if(shown(i))
            for(int j=0;j<i;j++)if(shown(j)&&intersects(i,j))return label(i)+"与"+label(j)+"位置重叠";
        return "屏幕尺寸或布局不合法";
    }
    String signature(){
        if(styled())return "v5/"+w+"x"+h+Arrays.toString(Arrays.copyOf(x,FIXED+count))+
            Arrays.toString(Arrays.copyOf(y,FIXED+count))+Arrays.toString(Arrays.copyOf(s,FIXED+count))+
            "/"+mask()+"/"+identifiers()+"/"+showNames+"/"+keepMarks+"/"+designs();
        if(!custom())return "v2/"+w+"x"+h+Arrays.toString(Arrays.copyOf(x,BASE))+
            Arrays.toString(Arrays.copyOf(y,BASE))+Arrays.toString(Arrays.copyOf(s,BASE))+"/"+volume;
        if(count==0)return "v3/"+w+"x"+h+Arrays.toString(Arrays.copyOf(x,FIXED))+
            Arrays.toString(Arrays.copyOf(y,FIXED))+Arrays.toString(Arrays.copyOf(s,FIXED))+"/"+mask();
        return "v4/"+w+"x"+h+Arrays.toString(Arrays.copyOf(x,end()))+
            Arrays.toString(Arrays.copyOf(y,end()))+Arrays.toString(Arrays.copyOf(s,end()))+"/"+mask()+
            "/"+identifiers()+"/"+showNames+"/"+keepMarks;
    }
    /** Only place the new slot. Do not disturb either calibrated position. */
    boolean placeVolume(){
        volume=true;
        if(safe())return true;
        for(float size:new float[]{s[2],.052f,MIN}){
            float offset=(halfH(1)+h*size*.63f+10)/h;
            for(float py:new float[]{y[1]+offset,y[1]-offset,.89f,.64f,.25f,.12f,.48f}){
                for(float px:new float[]{x[1],.16f,.84f,.35f,.65f,.5f}){
                    set(2,px,py,size);if(safe())return true;
                }
            }
        }
        volume=false;reset(2);return false;
    }
    void save(SharedPreferences p,String key){
        if(!safe())return;
        SharedPreferences.Editor e=p.edit();
        for(int i=0;i<FIXED+count;i++)e.putFloat(key+"x"+i,x[i]).putFloat(key+"y"+i,y[i]).putFloat(key+"s"+i,s[i]);
        e.putString(key+"widgets",styled()?designs():"").putBoolean(key+"volume",volume).putInt(key+"mask",mask()).putString(key+"fields",identifiers())
            .putBoolean(key+"names",showNames).putBoolean(key+"marks",keepMarks).apply();
    }
    static Positions load(SharedPreferences p,String key,int width,int height){
        Positions l=new Positions();
        if(!validSize(width,height))return l;
        l.w=width;l.h=height;
        try{
            l.replace(CustomData.decode(p.getString(key+"fields","")));
            l.showNames=p.getBoolean(key+"names",true);l.keepMarks=p.getBoolean(key+"marks",false);
        }catch(IllegalArgumentException|ClassCastException invalid){l.replace(java.util.Collections.emptyList());}
        try{l.readDesigns(p.getString(key+"widgets",""));}
        catch(IllegalArgumentException|ClassCastException invalid){Arrays.fill(l.look,0);}
        for(int i=0;i<FIXED+l.count;i++){
            try{l.set(i,p.getFloat(key+"x"+i,l.x[i]),p.getFloat(key+"y"+i,l.y[i]),p.getFloat(key+"s"+i,l.s[i]));}
            catch(ClassCastException bad){l.reset(i);}
        }
        int mask=p.getInt(key+"mask",-1);
        if(mask>0&&mask<(1<<(FIXED+1)))l.setMask(mask);
        else l.volume=p.getBoolean(key+"volume",true);
        if(l.volume&&!p.contains(key+"x2"))l.placeVolume();
        return l;
    }
}
