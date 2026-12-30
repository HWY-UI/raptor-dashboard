package local.menglong.duorange;

import android.content.SharedPreferences;
import java.util.Locale;

/** Local driver-chosen profiles. Slot zero uses the exact legacy preference keys. */
final class Profiles {
    static final int COUNT=4;
    private static final String[] SOC={"socInput","carProfile.1.socInput","carProfile.2.socInput","carProfile.3.socInput"};
    private Profiles(){}
    static int current(SharedPreferences p){
        int n=p.getInt("vehicleSlot",0);
        return n>=0&&n<COUNT?n:0;
    }
    static String key(int n,String name){
        if(n<0||n>=COUNT)throw new IllegalArgumentException("档案编号");
        return n==0?name:"carProfile."+n+"."+name;
    }
    static String key(SharedPreferences p,String name){return key(current(p),name);}
    static String socKey(SharedPreferences p){return SOC[current(p)];}
    static double capacity(int slot){return slot==1?19.09:27.54;}
    static String model(double value){
        if(Math.abs(value-19.09)<.001)return "102 版";
        if(Math.abs(value-27.54)<.001)return "145 版";
        return "自定义";
    }
    static String name(SharedPreferences p,int slot){
        String saved=p.getString(key(slot,"carName"),"");
        return saved.isEmpty()?"车辆 "+(slot+1):saved;
    }
    static String description(SharedPreferences p,int slot){
        double c=RangeStore.get(p,key(slot,"kwh"),capacity(slot));
        return name(p,slot)+" · "+model(c)+" · "+Engine.editable(c)+" kWh";
    }
    static boolean validName(String name){
        if(name==null||name.trim().isEmpty()||name.length()>16)return false;
        for(int i=0;i<name.length();i++){
            char c=name.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)return false;
        }
        return true;
    }
    static void migrate(SharedPreferences p){
        if(p.getInt("dashboardSchema",0)>=3)return;
        SharedPreferences.Editor edit=p.edit().remove("confirmed");
        // Previous appearance option 3 followed the old instrument day/night settings.
        if(p.getInt("shellStyle",0)==3){
            int mode=p.getInt("night",2);
            edit.putInt("shellStyle",mode>=0&&mode<=3?mode:0);
        }
        for(String key:new String[]{"panel","panelLearning","panelLoose","panelBase","panelFit","chargeScreen",
             "chargeX","chargeY","gauge","night","clock","clockX","clockY","powerX","pages","page","custom",
             "pageKeys","pageLong","keyHold","center","centerVisible","plate","speedX","speedY","speedVisible",
             "speedSource","speedFix","speedSize","smooth","smoothMs","font","body","doors","accent","fuelX",
             "powerSource","infoX","infoVisible","animatePage","animateMode","avoid","motion"})edit.remove(key);
        // Only preferences are retired. Personal files selected in the past are never deleted.
        for(String k:p.getAll().keySet()){
            String id=k.toLowerCase(Locale.ROOT);
            if(id.startsWith("theme")||id.startsWith("nav")||id.startsWith("wall")||
                id.startsWith("music")||id.startsWith("lyric")||id.startsWith("hud")||id.startsWith("map")||
                id.startsWith("reserve")||id.startsWith("notify")||id.startsWith("glass")||
                k.equals("ax")||k.equals("ay")||k.equals("aw")||k.equals("ah")||k.equals("border")||
                k.equals("style")||k.equals("group")||k.equals("dayStyle")||k.equals("nightStyle"))edit.remove(k);
        }
        // User-created files, saved designs, digital layouts, calibrations and learning records stay intact.
        edit.putInt("dashboardSchema",3).apply();
    }
}
