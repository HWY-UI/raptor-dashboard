package local.menglong.duorange;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

/** Isolated local checks for --probe. This class and all fixtures are excluded from release builds. */
public final class DeviceProbe extends Instrumentation {
    static Engine.Frame data(int soc,int fuel,int v,String gear,int age){
        return new Engine.Frame(new String[]{""+soc,null,""+fuel,"24.8","0","99043","0","0","0","3",""+v,gear},
            SystemClock.elapsedRealtime()-age);
    }
    private boolean timing;
    @Override public void onCreate(Bundle args){super.onCreate(args);timing=args!=null&&"yes".equals(args.getString("timing"));start();}
    @Override public void onStart(){
        Bundle status=new Bundle();
        try{
            if(!"local.menglong.duorange.probe".equals(getTargetContext().getPackageName())||
                !(Build.PRODUCT.startsWith("sdk")||Build.HARDWARE.contains("ranchu")||Build.HARDWARE.contains("goldfish")))
                throw new IllegalStateException("Isolated emulator test only");
            DuoTest.main(new String[0]);
            LearningTest.main(new String[0]);
            SimTrip.verify();
            status.putInt("binderAssertions",ReadTest.run());
            if(timing)new RefreshProbe(this,status).check();
            status.putString("result","PASS");
        }catch(Throwable failed){
            android.util.Log.e("QH44Probe","Local test failure",failed);
            status.putString("result",failed.toString());
            finish(Activity.RESULT_CANCELED,status);return;
        }
        finish(Activity.RESULT_OK,status);
    }
}
