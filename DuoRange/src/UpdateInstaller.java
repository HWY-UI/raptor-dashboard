package local.menglong.duorange;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.os.Build;
import java.io.*;
import java.lang.ref.WeakReference;

/** Self-update only. Session is private to this application. No shared file provider or storage permission. */
public final class UpdateInstaller extends BroadcastReceiver {
    private static final String ACTION="local.menglong.duorange.UPDATE_RESULT.";
    private static WeakReference<UpdatePage> foreground=new WeakReference<>(null);

    static int stage(Context app,File apk,UpdateRelease release,UpdateTransport task)throws IOException{
        task.check();
        UpdateRelease.verifyFile(app,apk,release);
        PackageInstaller manager=app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        params.setSize(release.bytes);
        if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id=manager.createSession(params);
        boolean prepared=false;
        try{
            try(PackageInstaller.Session session=manager.openSession(id);
                FileInputStream in=new FileInputStream(apk);
                OutputStream out=session.openWrite("base.apk",0,release.bytes)){
                task.copy(in,out,release.bytes,release.bytes,release.digest,null,System.nanoTime());
                session.fsync(out);
            }
            task.check();prepared=true;return id;
        }finally{if(!prepared)discard(app,id);}
    }
    static void commit(UpdatePage page,int id)throws IOException{
        Context app=page.host;
        int flags=PendingIntent.FLAG_UPDATE_CURRENT;
        if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
        // The system supplies installation status/confirmation extras. The target and action are fixed.
        Intent result=new Intent(app,UpdateInstaller.class).setAction(ACTION+id);
        PendingIntent callback=PendingIntent.getBroadcast(app,id,result,flags);
        foreground=new WeakReference<>(page);
        try(PackageInstaller.Session session=app.getPackageManager().getPackageInstaller().openSession(id)){
            session.commit(callback.getIntentSender());
        }
    }
    static void discard(Context app,int id){
        if(id<0)return;
        try{app.getPackageManager().getPackageInstaller().abandonSession(id);}catch(RuntimeException alreadyClosed){}
    }
    @Override public void onReceive(Context context,Intent result){
        if(result==null||result.getAction()==null||!result.getAction().startsWith(ACTION))return;
        int id;
        try{id=Integer.parseInt(result.getAction().substring(ACTION.length()));}
        catch(NumberFormatException malformed){return;}
        if(id<0||result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,id)!=id)return;
        UpdatePage page=foreground.get();
        int status=result.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        if(page==null||!page.owns(id)){
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION)discard(context,id);
            return;
        }
        Intent confirm=status==PackageInstaller.STATUS_PENDING_USER_ACTION?result.getParcelableExtra(Intent.EXTRA_INTENT):null;
        page.installerResult(id,status,confirm);
    }
}
