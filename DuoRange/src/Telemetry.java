package local.menglong.duorange;

import android.content.*;
import android.content.pm.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import java.util.*;
import static local.menglong.duorange.Signal.*;

/** User-enabled, read-only local URI. No broadcast, remote access, persistent log or service start. */
public final class Telemetry extends ContentProvider {
    static final String[] PACKAGES={"com.menglong.diandian.home","com.shilapi.menglong.voice"};
    private static final String[] COLUMNS={"key","label","group_name","unit","formatted","number","sampled_at_ms","ttl_ms","source"};
    private static final int READ=Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static volatile Engine.Frame latest;
    static void publish(Engine.Frame data){latest=data;}
    static Uri address(Context c){return Uri.parse("content://"+c.getPackageName()+".telemetry/vehicle");}
    private static SharedPreferences pref(Context c){return c.getSharedPreferences(RangeService.PREF,0);}
    private static final String FIRST="allowed."+PACKAGES[0],SECOND="allowed."+PACKAGES[1];
    static boolean needed(SharedPreferences p){return p.contains(FIRST)||p.contains(SECOND);}
    static boolean configured(Context c,int i){return pref(c).contains("allowed."+PACKAGES[i]);}
    private static String identity(Context c,String pkg,int uid)throws PackageManager.NameNotFoundException{
        PackageManager pm=c.getPackageManager();
        PackageInfo info=pm.getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES);
        if(info.applicationInfo==null||!info.applicationInfo.enabled||info.signingInfo==null||
            uid>=0&&info.applicationInfo.uid!=uid)throw new SecurityException();
        String[] peers=pm.getPackagesForUid(info.applicationInfo.uid);
        if(peers==null||peers.length!=1||!pkg.equals(peers[0]))throw new SecurityException();
        android.content.pm.Signature[] signers=info.signingInfo.getApkContentsSigners();
        if(signers.length!=1)throw new SecurityException();
        return info.firstInstallTime+"."+signers[0].toCharsString();
    }
    static boolean configure(Context c,int i,boolean on){
        String pkg=PACKAGES[i],key="allowed."+pkg;
        if(!on){
            pref(c).edit().remove(key).apply();
            try{c.revokeUriPermission(pkg,address(c),READ);}catch(RuntimeException ignored){}
            return true;
        }
        try{
            String cert=identity(c,pkg,-1);
            c.grantUriPermission(pkg,address(c),READ);
            pref(c).edit().putString(key,cert).apply();return true;
        }catch(PackageManager.NameNotFoundException|RuntimeException absent){return false;}
    }
    static void restore(Context c){
        for(int i=0;i<PACKAGES.length;i++){
            if(!configured(c,i))continue;
            String pkg=PACKAGES[i];
            try{
                if(identity(c,pkg,-1).equals(pref(c).getString("allowed."+pkg,""))){
                    c.grantUriPermission(pkg,address(c),READ);continue;
                }
            }catch(PackageManager.NameNotFoundException|RuntimeException ignored){}
            configure(c,i,false);
        }
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return null;}
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String filter,String[] args){throw new UnsupportedOperationException();}
    @Override public Cursor query(Uri u,String[] cols,String where,String[] args,String order){
        Context c=getContext();int uid=Binder.getCallingUid();
        if(c==null||!address(c).equals(u)||where!=null||args!=null||order!=null)throw new SecurityException();
        String pkg=getCallingPackage();
        if(!Arrays.asList(PACKAGES).contains(pkg))throw new SecurityException();
        SharedPreferences p=pref(c);String key="allowed."+pkg;
        if(!p.contains(key))throw new SecurityException();
        try{if(!identity(c,pkg,uid).equals(p.getString(key,"")))throw new SecurityException();}
        catch(PackageManager.NameNotFoundException missing){throw new SecurityException();}
        return rows(latest,SystemClock.elapsedRealtime(),p.getBoolean("reverse",true),cols);
    }
    static String group(Signal s){
        switch(s){
            case SPEED:case V_SPEED:case MOTOR:case RPM:case GEAR:case GEAR_ALT:case ACCEL:case BRAKE:
            case GFORCE:case WHEEL:case WHEEL_ALT:return "行驶";
            case HVAC:case INSIDE:case OUT:case COOLANT:case TRANS:case AC:case AUTO:case CYCLE:case FAN:case FAN_FINE:return "温度 / 空调";
            case DOORS:case WINDOWS:case LOCK:case LEFT:case RIGHT:case LOW:case HIGH:case BELT:case WARN:case LAMP:return "车身 / 灯光";
            case ACC:case LDW:case FCS:case FATIGUE:return "智驾";
            case TPMS:return "轮胎";
            case ODO:case AUX:case AUX_PCT:case IVI:return "电源";
            case TRIP:case TRIP_EV:case TRIP_GAS:case TRIP_SPEED:case TRIP_TIME:return "本次行程";
            case IGNITION:case READY:case DRIVE:case MODE:case V_MODE:case V_DRIVE:case RUN:case V_RUN:
            case EPB:case HANDBRAKE:case ESP:case ESP_ALT:case AVH:case FLOW:return "动力状态";
            case ALT:case SLOPE:case COMPASS:case PRESSURE:return "越野";
            default:return "能源";
        }
    }
    static String key(Signal s){
        switch(s){
            case EV:return "avg_ev";case GAS:return "avg_fuel";case ODO:return "odo";case ORIG_ALL:return "range";
            case TANK:return "fuel";case SOC:return "soc";case ORIG_E:return "ev_range";case ORIG_G:return "fuel_range";
            case HV:return "hv_volt";case AMPS:return "batt_current";case POWER:return "motor_power";case LOCK:return "locks";
            default:return s.name().toLowerCase(Locale.ROOT);
        }
    }
    static MatrixCursor rows(Engine.Frame f,long now,boolean reverse,String[] projection){
        String[] names=projection==null?COLUMNS:projection;
        if(names.length==0||names.length>COLUMNS.length)throw new IllegalArgumentException();
        int[] index=new int[names.length];
        for(int i=0;i<index.length;i++){
            index[i]=Arrays.asList(COLUMNS).indexOf(names[i]);if(index[i]<0)throw new IllegalArgumentException();
        }
        MatrixCursor out=new MatrixCursor(names);
        if(f==null||!f.fresh(now))return out;
        for(Signal s:ALL)if(f.has(s)){
            Object[] data={key(s),s.label,group(s),s.unit,f.describe(s,reverse),f.get(s),f.time,Engine.TTL,
                s.ordinal()>=PLUGIN?"gwm-plugin":"gwm-adapter"};
            Object[] selected=new Object[names.length];
            for(int j=0;j<index.length;j++)selected[j]=data[index[j]];
            out.addRow(selected);
        }
        return out;
    }
}
