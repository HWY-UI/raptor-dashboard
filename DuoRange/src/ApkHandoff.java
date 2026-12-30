package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;
import java.io.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import local.menglong.transfer.*;

/** Save the user-selected APK first. Only the system package installer receives a temporary read grant. */
final class ApkHandoff {
    static Intent installer(Context host,Uri uri){
        if(uri==null||!"content".equals(uri.getScheme()))return null;
        Intent open=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        List<ResolveInfo> candidates=host.getPackageManager().queryIntentActivities(open,
            PackageManager.MATCH_DEFAULT_ONLY|PackageManager.MATCH_SYSTEM_ONLY);
        for(ResolveInfo info:candidates){
            ActivityInfo activity=info.activityInfo;
            if(activity==null||!activity.exported||activity.applicationInfo==null||
                (activity.applicationInfo.flags&ApplicationInfo.FLAG_SYSTEM)==0)continue;
            return open.setClassName(activity.packageName,activity.name);
        }
        return null;
    }
    private static boolean allowed(Activity host,BooleanSupplier ready){
        return !host.isFinishing()&&!host.isDestroyed()&&ready.getAsBoolean();
    }
    static void request(Activity host,File source,String name,BooleanSupplier ready,Runnable finished){
        if(source==null||!source.isFile()||source.length()==0||source.length()>ReceivedFile.limit(name)||!ReceivedFile.apk(name)||Build.VERSION.SDK_INT<29||!ready.getAsBoolean()){finished.run();return;}
        LocalFiles.background(()->{
            String text;boolean permit=false;
            try{
                PackageInfo apk=host.getPackageManager().getPackageArchiveInfo(source.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
                if(apk==null||apk.packageName==null||apk.signingInfo==null||apk.applicationInfo==null||
                    apk.signingInfo.getApkContentsSigners().length==0)throw new IOException("签名或 APK 格式无效");
                if(apk.applicationInfo.minSdkVersion>Build.VERSION.SDK_INT)throw new IOException("此安装包不支持当前安卓版本");
                if(host.getPackageName().equals(apk.packageName))UpdateRelease.verify(UpdateRelease.installed(host),apk,null);
                permit=true;
                text="应用包名　"+apk.packageName+"\n版本号　"+apk.getLongVersionCode()+
                    "\n\n请确认文件来自可信来源且车辆已停稳。将先保存到 Download/Qinghuan，再由系统核对并询问是否安装。";
            }catch(Exception fail){
                text=fail instanceof IOException?fail.getMessage():"无法核验安装包，仍可另存为文件";
                IssueLog.add(host,"文件安装","检查 APK","安装包信息、签名或版本不满足条件",fail);
            }
            boolean ok=permit;String body=text;
            host.runOnUiThread(()->{
                if(!allowed(host,ready)){finished.run();return;}
                AlertDialog.Builder prompt=new AlertDialog.Builder(host).setTitle(ok?"交给系统安装？":"无法启动安装").setMessage(body)
                    .setNegativeButton(ok?"取消":"关闭",(d,n)->finished.run()).setOnCancelListener(d->finished.run());
                if(ok)prompt.setPositiveButton("已停车，继续",(d,n)->{
                    if(!ready.getAsBoolean()){finished.run();return;}
                    LocalFiles.background(()->{
                        Uri saved=null;
                        try{saved=ReceivedFile.downloads(host,source,name);}
                        catch(Exception e){IssueLog.add(host,"文件安装","保存","写入下载目录失败",e);}
                        Uri file=saved;
                        host.runOnUiThread(()->{
                            finished.run();
                            if(!allowed(host,ready))return;
                            if(file==null){Toast.makeText(host,"保存失败，请检查可用空间",Toast.LENGTH_LONG).show();return;}
                            try{
                                Intent action=installer(host,file);
                                if(action==null)throw new ActivityNotFoundException();
                                host.startActivity(action);
                            }catch(RuntimeException unavailable){
                                IssueLog.add(host,"文件安装","打开安装器","系统未开放安装器或未允许此来源",unavailable);
                                Toast.makeText(host,"已保存至 Download/Qinghuan，请在系统文件管理器打开",Toast.LENGTH_LONG).show();
                            }
                        });
                    });
                });
                prompt.show();
            });
        });
    }
}
