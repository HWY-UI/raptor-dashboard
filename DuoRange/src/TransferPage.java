package local.menglong.duorange;

import android.content.*;
import android.os.IBinder;
import local.menglong.transfer.ReceiverActivity;

/** Keep the vehicle's existing drive lock effective while the transfer screen is open. */
public final class TransferPage extends ReceiverActivity implements ServiceConnection,SharedPreferences.OnSharedPreferenceChangeListener {
    private SharedPreferences prefs;
    private boolean bound;
    @Override protected boolean supportsInstall(){return true;}
    @Override protected void openPackageFile(java.io.File source,String name,Runnable done){
        ApkHandoff.request(this,source,name,this::canOpenPackage,done);
    }
    @Override protected void onStart(){
        super.onStart();
        prefs=getSharedPreferences(RangeService.PREF,MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(this);
        if(!canTransfer()){finish();return;}
        try{bound=bindService(new Intent(this,RangeService.class),this,BIND_AUTO_CREATE);}
        catch(RuntimeException unavailable){bound=false;}
    }
    @Override protected void onStop(){
        if(prefs!=null)prefs.unregisterOnSharedPreferenceChangeListener(this);
        if(bound){unbindService(this);bound=false;}
        super.onStop();
    }
    @Override protected boolean canTransfer(){return prefs!=null&&!prefs.getBoolean("driveLock",false)&&!isFinishing();}
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){
        if("driveLock".equals(key)&&!canTransfer())finish();
    }
    @Override public void onServiceConnected(ComponentName name,IBinder binder){
        if(!canTransfer()||binder instanceof RangeService.Local&&((RangeService.Local)binder).service().moving())finish();
    }
    @Override public void onServiceDisconnected(ComponentName name){}
}
