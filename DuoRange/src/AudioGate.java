package local.menglong.duorange;

import static local.menglong.duorange.Signal.*;

/** Re-check the triggering conditions at playback, not just when the item was queued. */
final class AudioGate {
    private AudioGate(){}
    static boolean allowed(String event,Engine.Frame f,long now,boolean corrected,boolean verifiedPark){
        if(f==null||!f.fresh(now)||now-f.time>2000||f.conflict||f.pluginPending||!Double.isFinite(f.speed))return false;
        switch(event){
            case "lock":return verifiedPark&&f.parked(now)&&f.get(LOCK)==1;
            case "plug":return verifiedPark&&f.parked(now)&&(f.get(PLUG)==1||f.get(FAST)==1);
            case "back":return f.resolvedGear(corrected)==1&&Engine.valid(f.speed,0,15);
            case "turn":return Engine.valid(f.speed,0,30)&&(f.get(LEFT)==1||f.get(RIGHT)==1);
            default:return false;
        }
    }
    /** Manual push-to-talk has its own press lifetime; automatic events keep their vehicle checks. */
    static boolean voiceAllowed(boolean held,long start,long now){
        return held&&start>=0&&now>=start&&now-start<30000L;
    }
}
