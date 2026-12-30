package local.menglong.duorange;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import java.util.Calendar;

/** Console and optional climate bar only. Projected digits use their own colors. */
final class Appearance {
    private Appearance(){}
    static boolean night(Context c,SharedPreferences pref){
        switch(pref.getInt("shellStyle",0)){
            case 1:return false;
            case 2:return true;
            case 3:
                Calendar clock=Calendar.getInstance();
                int t=clock.get(Calendar.HOUR_OF_DAY)*60+clock.get(Calendar.MINUTE);
                int dawn=pref.getInt("dawn",420),dusk=pref.getInt("dusk",1140);
                return dawn<dusk?t<dawn||t>=dusk:t>=dusk&&t<dawn;
            default:return (c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        }
    }
}
