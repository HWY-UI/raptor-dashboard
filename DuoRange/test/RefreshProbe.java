package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.Display;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Only runs under DeviceProbe on the local emulator. No release actions or live vehicle services. */
final class RefreshProbe {
    private final DeviceProbe probe;
    private final Bundle result;
    private final Context app;
    private final CountDownLatch connected=new CountDownLatch(1);
    private volatile RangeService service;
    private Display target;
    private final ServiceConnection binding=new ServiceConnection(){
        public void onServiceConnected(ComponentName component,IBinder b){
            service=((RangeService.Local)b).service();connected.countDown();
        }
        public void onServiceDisconnected(ComponentName component){service=null;}
    };
    RefreshProbe(DeviceProbe p,Bundle status){probe=p;result=status;app=p.getTargetContext();}
    interface Check {boolean ready();}
    private void await(String label,long limit,Check check)throws Exception{
        long end=SystemClock.elapsedRealtime()+limit;
        AtomicBoolean ok=new AtomicBoolean();
        do{
            probe.runOnMainSync(()->ok.set(check.ready()));
            if(ok.get())return;
            Thread.sleep(100);
        }while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError(label+" timeout "+(service==null?"unbound":service.status+" "+service.notice+" "+service.driveNote(SystemClock.elapsedRealtime())+" windows "+service.window.count()+" moving "+service.moving()));
    }
    private void measure(int mode)throws Exception{
        boolean custom=mode!=0;
        SimSource.stage(app,4);
        await("initial parking",8500,()->service!=null&&service.parked()&&service.raw!=null&&service.raw.hasLevel());
        String label=mode==2?"widgets":custom?"custom":"dual";
        Point p=Projector.pixels(target);
        Positions draft=Positions.load(app.getSharedPreferences("timing.clean",0),"test",p.x,p.y);
        draft.setMask(3);
        if(custom&&!draft.arrange(CustomData.decode("main.SPEED,main.RPM,main.MOTOR,main.POWER,axle.4,estimate.5"),true))
            throw new AssertionError("geometry");
        if(mode==2){
            draft.look[0]=WidgetLook.LIGHT;draft.look[1]=WidgetLook.LEVEL;
            int[] styles={WidgetLook.RACING,WidgetLook.NIGHT,WidgetLook.STEEL,WidgetLook.ARC,WidgetLook.ICON,WidgetLook.RED};
            for(int i=0;i<styles.length;i++)draft.look[Positions.FIXED+i]=styles[i];
        }
        final Positions positions=mode==2?draft.template(2):draft;
        if(positions==null||!positions.safe())throw new AssertionError("widget layout");
        positions.keepMarks=false;
        AtomicBoolean started=new AtomicBoolean();
        probe.runOnMainSync(()->{
            service.params.userG=8.5;service.params.userE=24.8;
            if(custom){
                service.pref.edit().putBoolean(Profiles.key(service.pref,"driveRead"),true)
                    .putBoolean(Profiles.key(service.pref,"driveVerified"),true)
                    .putInt(Profiles.key(service.pref,"driveApproved"),511).apply();
                service.loadDriveOptions();
            }
            service.live=service.engine.calc(service.raw,service.params,SystemClock.elapsedRealtime());
            started.set(service.show(target,false,positions,false));
        });
        if(!started.get())throw new AssertionError("open "+service.notice);
        SimSource.stage(app,26);
        await("moving",8500,()->service.active&&service.moving()&&service.window.count()==(custom?3:2)&&
            (!custom||service.driveBatch(SystemClock.elapsedRealtime())!=null));
        if(custom)await("all six data labels including estimated rear axle power",4800,()->{
            Engine.Pair reading=service.digits(positions,SystemClock.elapsedRealtime());
            for(int i=0;i<positions.count;i++)if(reading.value(Positions.FIXED+i).isEmpty())return false;
            return reading.value(Positions.FIXED+5).contains("≈");
        });
        Thread.sleep(1500);
        probe.runOnMainSync(ReadMeter::reset);
        Thread.sleep(18500);
        AtomicInteger count=new AtomicInteger();
        probe.runOnMainSync(()->{
            result.putString(label,ReadMeter.result());
            count.set(service.window.count());
        });
        if(ReadMeter.frames<14||ReadMeter.draws.size()<13||count.get()!=(custom?3:2)||
           custom&&(ReadMeter.fieldDraws.size()<32||ReadMeter.fastAges.size()<32))
            throw new AssertionError(label+" counters "+result.getString(label)+" windows "+count.get()+" "+service.notice);
        probe.runOnMainSync(()->service.end("completed"));
    }
    void check()throws Exception{
        PackageManager pm=app.getPackageManager();
        for(Class<?> c:new Class<?>[]{SimSource.Vehicle.class,SimSource.Plugin.class})
            pm.setComponentEnabledSetting(new ComponentName(app,c),PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        SimSource.stage(app,4);
        Intent screen=new Intent(app,Cover.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity cover=probe.startActivitySync(screen);
        boolean bound=false;
        try{
            for(Display d:app.getSystemService(DisplayManager.class).getDisplays()){
                if(Projector.eligible(d)){target=d;if(d.getDisplayId()>1)break;}
            }
            if(target==null)throw new AssertionError("missing secondary display");
            result.putString("display",Projector.pixels(target).toString());
            bound=app.bindService(new Intent(app,RangeService.class),binding,Context.BIND_AUTO_CREATE);
            if(!bound||!connected.await(8,TimeUnit.SECONDS))throw new AssertionError("connection");
            measure(0);measure(1);measure(2);
        }finally{
            ReadMeter.enabled=false;
            if(service!=null)probe.runOnMainSync(()->service.end("cleanup"));
            if(bound)app.unbindService(binding);
            probe.runOnMainSync(cover::finish);
            for(Class<?> c:new Class<?>[]{SimSource.Vehicle.class,SimSource.Plugin.class})
                pm.setComponentEnabledSetting(new ComponentName(app,c),PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP);
        }
    }
}
