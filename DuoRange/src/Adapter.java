package local.menglong.duorange;

import android.os.*;
import java.util.Arrays;

/** GWM read protocol as used by test148. No write or vehicle command transactions. */
final class Adapter {
    static final String DESCRIPTOR="com.gwm.android.adapter.IGwmAdapterService";
    private static final String LISTENER="com.gwm.android.adapter.IDataChangedListener";
    private static final int BATCH=1,SUBSCRIBE=3,BUNDLE=6;
    private static final String[] EMPTY_KEYS=new String[0];
    private Adapter(){}

    private static void query(Parcel q,String caller,String[] keys,boolean one){
        q.writeInterfaceToken(DESCRIPTOR);
        q.writeInt(1);q.writeString(caller);q.writeStringArray(keys);
        q.writeStringArray(EMPTY_KEYS);q.writeInt(1);q.writeBundle(one?new Bundle():null);
    }
    static String[] batch(IBinder b,String caller,String[] keys)throws RemoteException{
        Parcel q=Parcel.obtain(),r=Parcel.obtain();
        try {
            query(q,caller,keys,false);
            if(!b.transact(BATCH,q,r,0))return null;
            r.readException();
            // Do not allocate an array based on a length supplied by a remote service.
            if(r.dataAvail()<4||r.dataAvail()>262144||r.readInt()!=keys.length)return null;
            String[] values=new String[keys.length];
            for(int i=0;i<keys.length;i++){
                if(r.dataAvail()<4)return null;
                values[i]=r.readString();
                if(values[i]!=null&&values[i].length()>1024)values[i]=null;
            }
            return r.dataAvail()==0?values:null;
        }finally{q.recycle();r.recycle();}
    }
    static String unpack(Bundle z,Signal field){
        if(z==null||field==null)return null;
        for(String key:new String[]{"value","data","result",field.id}){
            Object raw=z.get(key);
            if(field.vectorSignal()){
                if(raw instanceof int[]&&((int[])raw).length<=32)raw=Arrays.toString((int[])raw);
                if(raw instanceof float[]&&((float[])raw).length<=32)raw=Arrays.toString((float[])raw);
                if(raw instanceof double[]&&((double[])raw).length<=32)raw=Arrays.toString((double[])raw);
                if(raw instanceof long[]&&((long[])raw).length<=32)raw=Arrays.toString((long[])raw);
            }
            if(raw instanceof int[]&&((int[])raw).length==1)raw=((int[])raw)[0];
            if(raw instanceof float[]&&((float[])raw).length==1)raw=((float[])raw)[0];
            if(raw instanceof double[]&&((double[])raw).length==1)raw=((double[])raw)[0];
            if(raw instanceof long[]&&((long[])raw).length==1)raw=((long[])raw)[0];
            if(raw instanceof Number||raw instanceof String||raw instanceof Boolean){
                String s=String.valueOf(raw);
                if(Double.isFinite(field.parse(s)))return s;
            }
        }
        return null;
    }
    static String single(IBinder b,String caller,String key)throws RemoteException{
        Signal field=Signal.byId(key);if(field==null)return null;
        Parcel q=Parcel.obtain(),r=Parcel.obtain();
        try{
            query(q,caller,new String[]{key},true);
            if(!b.transact(BUNDLE,q,r,0))return null;
            r.readException();
            return r.dataAvail()<4||r.dataAvail()>65536||r.readInt()!=1?null:unpack(r.readBundle(Bundle.class.getClassLoader()),field);
        }finally{q.recycle();r.recycle();}
    }
    static boolean subscribe(IBinder b,String caller,String[] keys,Push listener)throws RemoteException{
        Parcel q=Parcel.obtain(),r=Parcel.obtain();
        try{
            q.writeInterfaceToken(DESCRIPTOR);q.writeString(caller);q.writeStringArray(keys);
            q.writeStrongBinder(listener);
            if(!b.transact(SUBSCRIBE,q,r,0))return false;
            r.readException();
            return r.readInt()!=0;
        }finally{q.recycle();r.recycle();}
    }

    /** Source-bound, one-use observations. No retained Context or app callback. */
    static final class Push extends Binder {
        final boolean plugin;
        private int uid=-1;
        private final String[] values=new String[Signal.ALL.length];
        private final long[] times=new long[Signal.ALL.length];
        private volatile int accepted,rejected;
        Push(boolean plugin){this.plugin=plugin;attachInterface(null,LISTENER);}
        synchronized void bind(int peer){
            uid=peer;Arrays.fill(values,null);Arrays.fill(times,0);accepted=rejected=0;
        }
        String summary(){return "推送 "+accepted+" · 丢弃 "+rejected;}
        synchronized boolean accept(int caller,Signal f,String raw,Bundle bundle,long at){
            if(uid<0||caller!=uid||f==null||plugin!=(f.ordinal()>=Signal.PLUGIN)){
                rejected++;return false;
            }
            String s=Double.isFinite(f.parse(raw))?raw:unpack(bundle,f);
            if(s==null){rejected++;return false;}
            int n=f.ordinal();
            if(at<times[n]){rejected++;return false;}
            values[n]=s;times[n]=at;accepted++;return true;
        }
        long drain(String[] out,int start,long requestedAt,long now){
            return drain(out,start,requestedAt,now,null);
        }
        synchronized long drain(String[] out,int start,long requestedAt,long now,Engine.Path[] paths){
            long oldest=requestedAt;
            for(int i=0;i<out.length;i++){
                int n=start+i;
                String s=values[n];
                if(s==null)continue;
                values[n]=null;
                if(times[n]>now||now-times[n]>1500)continue;
                Signal f=Signal.ALL[n];
                if(!Double.isFinite(f.parse(out[i]))||times[n]>requestedAt){
                    // Do not allow a pushed "parked" value to cancel observed motion.
                    if((f==Signal.SPEED||f==Signal.V_SPEED)&&f.parse(out[i])>f.parse(s))continue;
                    if((f==Signal.GEAR||f==Signal.GEAR_ALT)&&Double.isFinite(f.parse(out[i]))&&f.parse(out[i])!=3&&f.parse(s)==3)continue;
                    out[i]=s;oldest=Math.min(oldest,times[n]);
                    if(paths!=null)paths[n]=Engine.Path.PUSH;
                }
            }
            return oldest;
        }
        @Override protected boolean onTransact(int code,Parcel in,Parcel reply,int flags)throws RemoteException{
            if(code!=FIRST_CALL_TRANSACTION)return super.onTransact(code,in,reply,flags);
            in.enforceInterface(LISTENER);
            int caller=Binder.getCallingUid();
            try{
                synchronized(this){
                    if(uid<0||uid!=caller||in.dataAvail()>16384)rejected++;
                    else{
                        Signal field=Signal.byId(in.readString());
                        String raw=in.readString();
                        Bundle bundle=in.readInt()!=0?in.readBundle(Bundle.class.getClassLoader()):null;
                        accept(caller,field,raw,bundle,SystemClock.elapsedRealtime());
                    }
                }
            }catch(RuntimeException malformed){rejected++;}
            if(reply!=null)reply.writeNoException();
            return true;
        }
    }
}
