package local.menglong.duorange;

import android.database.MatrixCursor;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.Arrays;
import java.util.HashSet;
import org.json.*;

/** Runs only in a test package with local fixtures. */
final class FeatureTest {
    private static int count;
    private static void check(boolean value,String msg){
        if(!value)throw new AssertionError(msg);
        count++;
    }
    private static void layout(MainActivity a)throws JSONException{
        LayoutPage l=a.layout;
        String first=l.encode();
        JSONObject data=new JSONObject(first);
        JSONArray pair=data.getJSONArray("items");
        check(pair.length()==3&&data.getBoolean("volume")&&data.getString("format").equals("DuoRange.layout.2"),"schema");
        pair.getJSONObject(0).put("x",.77).put("y",.67).put("s",.1);
        pair.getJSONObject(1).put("x",.20).put("y",.45).put("s",.054);
        l.decode(data.toString());
        String valid=l.encode();
        check(l.pos.safe()&&l.pos.x[0]==.77f&&l.pos.y[1]==.45f&&l.pos.s[1]==.054f,"roundtrip");
        check(Positions.load(a.pref,l.key,l.pos.w,l.pos.h).signature().equals(l.pos.signature()),"saved layout");
        check(Positions.load(a.pref,l.key+".other",l.pos.w,l.pos.h).x[0]==.84f,"screen independence");
        for(int i=0;i<6;i++){
            JSONObject bad=new JSONObject(valid);
            JSONArray items=bad.getJSONArray("items");
            switch(i){
                case 0:items.put(1,items.getJSONObject(0));break;
                case 1:items.getJSONObject(0).put("x",1.5);break;
                case 2:items.getJSONObject(1).put("s",.01);break;
                case 3:items.put(new JSONObject());break;
                case 4:bad.put("format","unrecognized");break;
                case 5:
                    items.put(2,items.getJSONObject(1));break;
            }
            try{l.decode(bad.toString());throw new AssertionError("accepted bad layout "+i);}
            catch(JSONException expected){check(l.encode().equals(valid),"failed import atomic");}
        }
        l.decode(first);
        check(l.encode().equals(first),"restore baseline");
    }
    private static void fast(MainActivity a,RangeService s){
        a.showPage(1);
        s.params.userG=8.5;
        s.receive(DeviceProbe.data(88,60,0,"P",0),"模拟");
        check(s.parked()&&"388".equals(a.layout.editor.demo.g),"parked sample");
        long base=s.raw.time;
        String[] change=new String[Signal.FAST_FIELDS.length];change[0]="22";
        s.motion(base-1,change,null);
        check(s.parked()&&s.raw.speed==0,"ignore old fast result");
        s.motion(base,change,null);
        check(!s.parked()&&s.raw.speed==22&&s.moving()&&s.raw.time==base,"fast veto");
        check(a.layout.editor.locked,"editor locked");
        change[0]="0";s.motion(base,change,new String[]{"0"});
        check(!s.parked()&&s.moving(),"fast zero cannot release lock");
        s.receive(null,"失联");
        check(s.moving()&&s.live.empty()&&a.layout.editor.demo.empty(),"loss keeps lock, hides both, no demo reset");
        s.receive(DeviceProbe.data(88,60,0,"P",0),"恢复");
        check(s.parked()&&!s.moving()&&!a.layout.editor.locked,"full fresh park unlock");
        s.motion(s.raw.time,null,new String[]{"11.5"});
        check(s.moving()&&s.raw.speed==11.5,"plugin veto");
        s.receive(DeviceProbe.data(88,60,0,"P",2100),"模拟");
        s.motion(s.raw.time,change,new String[]{"86"});
        check(!s.moving()&&s.raw.speed==0,"cannot revive old base");
        s.receive(DeviceProbe.data(10,0,0,"P",0),"模拟");
        check("0".equals(s.live.g)&&"0".equals(s.live.e),"zero is a real value");
        s.receive(DeviceProbe.data(88,60,0,"P",8300),"模拟");
        check(s.raw==null&&a.layout.editor.demo.empty(),"stale editor stays blank");
        s.receive(DeviceProbe.data(88,60,0,"P",0),"模拟");
    }
    private static void rows(RangeService s){
        long now=SystemClock.elapsedRealtime();
        try(MatrixCursor live=Telemetry.rows(s.raw,now,true,new String[]{"key","number","source"})){
            check(live.getCount()==s.raw.count(),"valid signals only");
            HashSet<String> names=new HashSet<>();
            while(live.moveToNext()){
                check(names.add(live.getString(0)),"unique keys");
                check(Double.isFinite(live.getDouble(1))&&"gwm-adapter".equals(live.getString(2)),"data source");
            }
            check(names.containsAll(Arrays.asList("soc","fuel","speed")),"readable snapshot");
        }
        try(MatrixCursor old=Telemetry.rows(s.raw,now+Engine.TTL+1,true,null)){
            check(old.getCount()==0,"do not share stale signals");
        }
        try{Telemetry.rows(s.raw,now,true,new String[]{"unknown"});throw new AssertionError("invalid projection");}
        catch(IllegalArgumentException ok){count++;}
    }
    private static void gesture(MainActivity a,int act,int n,int delta){
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[n];
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[n];
        for(int i=0;i<n;i++){
            props[i]=new MotionEvent.PointerProperties();props[i].id=i;
            props[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            coords[i]=new MotionEvent.PointerCoords();coords[i].x=a.dp(610+42*i-delta);
            coords[i].y=a.dp(60);coords[i].pressure=1;
        }
        long now=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(now-150,now,act,n,props,coords,0,0,1,1,0,0,0,0);
        a.dispatchTouchEvent(e);e.recycle();
    }
    static int run(MainActivity a,RangeService s){
        count=0;
        for(int i=0;i<Console.MENU.length;i++){
            a.showPage(i);check(a.page==i&&!s.active,"open menu "+i);
        }
        a.showPage(1);
        try{layout(a);}catch(JSONException e){throw new AssertionError(e);}
        fast(a,s);rows(s);
        a.showPage(0);
        gesture(a,0,1,0);gesture(a,5|256,2,0);gesture(a,5|512,3,0);
        gesture(a,2,3,40);check(a.page==0,"short swipe ignored");
        gesture(a,2,3,142);gesture(a,3,3,142);
        check(a.page==1&&!s.active,"three-finger left opens screen setup without unconfirmed projection");
        return count;
    }
}
