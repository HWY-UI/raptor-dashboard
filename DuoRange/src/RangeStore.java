package local.menglong.duorange;

import android.content.SharedPreferences;

/** Keep full precision and a compatible mirror of each legacy float. */
final class RangeStore {
    private RangeStore(){}
    private static String precision(String key){return "range64."+key;}
    static double get(SharedPreferences prefs,String key,double fallback){
        if(!prefs.contains(key))return fallback;
        final float old;
        try{old=prefs.getFloat(key,Float.NaN);}
        catch(ClassCastException bad){return fallback;}
        if(!Float.isFinite(old))return fallback;
        try{
            double exact=Double.longBitsToDouble(prefs.getLong(precision(key),Double.doubleToLongBits(Double.NaN)));
            if(Double.isFinite(exact)&&Float.compare((float)exact,old)==0)return exact;
        }catch(ClassCastException bad){/* use the decimal spelling of the old float */}
        return Engine.legacy(old);
    }
    static void put(SharedPreferences.Editor edit,String key,double value){
        if(!Double.isFinite(value))throw new IllegalArgumentException("nonfinite parameter");
        edit.putFloat(key,(float)value).putLong(precision(key),Double.doubleToLongBits(value));
    }
    static void clear(SharedPreferences.Editor edit,String key){
        edit.remove(key).remove(precision(key));
    }
    static Engine.Params restore(SharedPreferences p){
        Engine.Params a=new Engine.Params();int slot=Profiles.current(p);a.capacity=Profiles.capacity(slot);
        a.capacity=get(p,Profiles.key(slot,"kwh"),a.capacity);a.cutoff=get(p,Profiles.key(slot,"min"),a.cutoff);
        a.liters=get(p,Profiles.key(slot,"tank"),a.liters);a.userE=get(p,Profiles.key(slot,"ev"),0);a.userG=get(p,Profiles.key(slot,"gas"),0);
        a.markPct=get(p,Profiles.key(slot,"markPct"),0);a.markLiters=get(p,Profiles.key(slot,"markLiters"),0);
        if(a.legal())return a;
        a=new Engine.Params();a.capacity=Profiles.capacity(slot);return a;
    }
    static void save(SharedPreferences p,Engine.Params a){
        if(!a.legal())throw new IllegalArgumentException("range parameters");
        SharedPreferences.Editor edit=p.edit();int slot=Profiles.current(p);
        put(edit,Profiles.key(slot,"kwh"),a.capacity);put(edit,Profiles.key(slot,"min"),a.cutoff);put(edit,Profiles.key(slot,"tank"),a.liters);
        put(edit,Profiles.key(slot,"ev"),a.userE);put(edit,Profiles.key(slot,"gas"),a.userG);
        put(edit,Profiles.key(slot,"markPct"),a.markPct);put(edit,Profiles.key(slot,"markLiters"),a.markLiters);edit.apply();
    }
}
