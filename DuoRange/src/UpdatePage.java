package local.menglong.duorange;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.Locale;
import javax.net.ssl.SSLException;
import static local.menglong.duorange.Console.*;

/** Checks may run on boot. Download and installation always require separate user actions. */
final class UpdatePage {
    static final String SOURCE="update.source",CACHED="update.download",FROM_PC="update.frompc";
    final MainActivity host;
    private final SharedPreferences pref;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final File cached;
    private final PackageInfo current;
    private String address,message;
    private UpdateRelease offer;
    private UpdateTransport task;
    private boolean verified,visible,resumed;
    private int session=-1;
    private TextView status,details,source,transfer;
    private ProgressBar progress;
    private Button check,download,install,stop,remove,configure;
    private AlertDialog prompt;
    private interface Work {void run(UpdateTransport job)throws Exception;}

    UpdatePage(MainActivity activity){
        host=activity;pref=host.pref;
        cached=new File(host.getCacheDir(),"dashboard-update.apk");
        address=pref.getString(SOURCE,UpdateTransport.GITHUB);
        PackageInfo own=null;
        try{own=UpdateRelease.installed(host);}catch(PackageManager.NameNotFoundException|RuntimeException error){}
        current=own;message=initial();
        restore();
        if(!verified)offer=UpdateJob.known(host,current);
        if(offer!=null&&!verified)message="发现新版本";
    }
    private String initial(){
        if(current==null)return "无法读取本机版本，暂不能更新";
        return UpdateJob.official(pref)?"点「检查更新」查询 GitHub 正式版":address.isEmpty()?"请先设置 HTTPS 更新清单地址":"点「检查更新」获取可用版本";
    }
    private void restore(){
        String data=pref.getString(CACHED,"");
        if(!data.isEmpty()&&current!=null)try{
            UpdateRelease candidate=UpdateRelease.parse(data,pref.getBoolean(FROM_PC,false)?null:UpdateTransport.address(address),host.getPackageName());
            if(candidate.newer(current)&&cached.isFile()&&cached.length()==candidate.bytes){
                offer=candidate;verified=true;message="安装包已保存，安装前会再次校验";return;
            }
        }catch(IOException ignored){}
        if(!data.isEmpty()||cached.exists())clearCached();
    }
    private void clearCached(){
        verified=false;pref.edit().remove(CACHED).remove(FROM_PC).apply();
        if(cached.isFile())cached.delete();
    }
    boolean busy(){return task!=null||session>=0;}
    boolean suggest(UpdateRelease available){
        if(!open()||busy()||!UpdateJob.official(pref)||!available.newer(current))return false;
        if(!verified){offer=available;message="发现新版本";}
        else if(offer!=null&&offer.code<available.code)message="新版本 "+available.name+" 可用，点「检查更新」替换已保存的旧包";
        render();return true;
    }
    private void autoSettings(LinearLayout pane){
        MainActivity a=host;
        a.heading(pane,"开机提醒");
        if(!UpdateJob.official(pref)){
            a.info(pane,"当前使用自定义来源，开机不访问 GitHub。");
            a.button(pane,"切回 GitHub 正式版",()->{
                if(editable())a.confirm("恢复 GitHub 更新","切换后会清除已下载的更新包。","恢复",()->{
                    if(editable())setAddress(UpdateTransport.GITHUB);
                });
            });
            return;
        }
        a.toggle(pane,"开机检查 GitHub 正式版",()->UpdateJob.enabled(pref),on->{
            if(!editable())return;
            UpdateJob.configure(host,on);if(on)host.notifications();host.reload();
        });
        a.info(pane,"联网后只检查版本。可选择下次开机再提醒，或跳过当前版本。不会自动下载安装包。");
        if(UpdateJob.enabled(pref)){
            a.status(pane,()->{
                if(!pref.getString(UpdateJob.ERROR,"").isEmpty())return pref.getString(UpdateJob.ERROR,"");
                if(!pref.getBoolean(UpdateJob.DONE,false))return "等待联网检查 · 不影响仪表投射";
                return "本次开机已检查 · "+android.text.format.DateFormat.format("MM-dd HH:mm",pref.getLong(UpdateJob.LAST,0));
            });
            if(!UpdateNotice.noticesAllowed(a)){
                a.info(pane,"系统通知未开启，可能只能在应用内看到版本提醒。");
                a.button(pane,"设置更新通知",()->{
                    if(editable())a.launch(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName()),"请在系统设置中开启应用通知");
                });
            }
        }
    }
    void show(LinearLayout body){
        visible=true;
        MainActivity a=host;
        LinearLayout[] panes=a.columns(body,.53f);
        LinearLayout left=panes[0],right=panes[1];
        a.heading(left,"在线更新");
        LinearLayout card=a.card(left);
        int inset=a.dp(18);card.setPadding(inset,a.dp(16),inset,a.dp(12));
        TextView title=a.label(card,"自学习仪表",21,a.text);title.setTypeface(Typeface.DEFAULT_BOLD);
        a.label(card,current==null?"本机版本未知":"当前版本　"+current.versionName+"  ("+current.getLongVersionCode()+")",16,a.secondary);
        status=a.label(card,"",17,a.accent);
        progress=a.add(card,new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal),FILL,a.dp(14),0,8);
        progress.setMax(100);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));
        transfer=a.label(card,"",15,a.secondary);
        transfer.setVisibility(View.GONE);
        details=a.label(card,"",15,a.secondary);
        LinearLayout row=a.row(card);
        check=a.button(row,"检查更新",this::checkForUpdate);
        download=a.button(row,"下载安装包",this::download);
        install=a.button(row,"确认安装",this::install);
        stop=a.button(row,"取消",()->cancel("操作已取消"));
        remove=a.button(left,"删除已下载安装包",()->{
            if(!editable()||!verified)return;
            clearCached();offer=null;message="已清除本机安装包";render();
        });
        autoSettings(left);
        a.heading(left,"更新来源");
        source=a.info(left,"");
        configure=a.button(left,"设置更新地址",this::configure);
        a.heading(right,"本地文件");
        a.button(right,"电脑推送与暂存文件",()->a.showPage(PAGE_FILES));
        a.button(right,"选择 APK 检查更新",()->{
            if(editable())a.files.pick("update","application/vnd.android.package-archive");
        });
        a.button(right,"导出当前布局",()->a.files.export("layout"));
        a.button(right,"复制本机诊断",a::copyDiagnostics);
        a.button(right,"错误日志",a::issues);
        a.heading(right,"更新说明");
        a.info(right,"开机检查使用 GitHub。自定义 HTTPS 来源仅在手动检查时访问。不会上传车辆数据、行程或学习记录。");
        a.info(right,"下载完成后核对文件大小、SHA-256、包名、版本和签名。请停稳车辆、结束投射和后台学习后再交给系统确认安装。");
        a.info(right,"如果车机限制在线安装，可用原有的离线 APK 检查功能。");
        render();
        UpdateRelease available=UpdateJob.known(host,current);
        if(available!=null&&suggest(available))UpdateNotice.answered(host,available.code,false);
    }
    private void render(){
        if(!visible)return;
        boolean busy=task!=null||session>=0;
        boolean ready=offer!=null&&verified;
        source.setText(UpdateJob.official(pref)?"GitHub · HWY-UI/raptor-dashboard":address.isEmpty()?"尚未配置更新站点":"更新站点　"+Uri.parse(address).getHost());
        status.setText(message);details.setVisibility(offer==null?View.GONE:View.VISIBLE);
        if(offer!=null)details.setText("可用版本　"+offer.name+"  ("+offer.code+")　·　"+offer.sizeText()+
            (offer.notes.isEmpty()?"":"\n"+offer.notes));
        check.setVisibility(busy?View.GONE:View.VISIBLE);
        check.setEnabled(current!=null);check.setAlpha(current==null?.5f:1f);
        download.setVisibility(!busy&&offer!=null&&!ready?View.VISIBLE:View.GONE);
        install.setVisibility(!busy&&ready?View.VISIBLE:View.GONE);
        remove.setVisibility(ready&&!busy?View.VISIBLE:View.GONE);
        stop.setVisibility(task!=null?View.VISIBLE:View.GONE);
        progress.setVisibility(task!=null||ready?View.VISIBLE:View.GONE);
        if(task==null){
            transfer.setVisibility(ready?View.VISIBLE:View.GONE);
            if(ready){
                progress.setIndeterminate(false);progress.setProgress(100);
                transfer.setText(progressText(offer.bytes,offer.bytes));
            }
        }
        configure.setEnabled(!busy);configure.setAlpha(busy?.5f:1);
        host.highlight(check,offer==null);host.highlight(download,true);host.highlight(install,true);
    }
    private boolean open(){return visible&&resumed&&!host.isFinishing()&&!host.isDestroyed();}
    private boolean editable(){return open()&&task==null&&session<0&&host.canEdit();}
    void onResume(){resumed=true;}
    void onPause(){
        resumed=false;
        if(task!=null)cancel("已离开更新页面，操作已取消");
    }
    void leave(){
        if(!visible)return;
        visible=false;
        if(prompt!=null){prompt.dismiss();prompt=null;}
        if(task!=null)cancel("已离开更新页面，操作已取消");
        status=source=details=transfer=null;progress=null;
        check=download=install=remove=configure=stop=null;
    }
    void driving(){
        if(!visible)return;
        if(prompt!=null){prompt.dismiss();prompt=null;}
        if(task!=null)cancel("检测到行驶，已取消本次操作");
    }
    private void configure(){
        if(!editable())return;
        EditText text=new EditText(host);
        text.setSingleLine(true);text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        text.setHint("https://…/latest.json");text.setText(address);text.selectAll();
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        text.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog d=new AlertDialog.Builder(host).setTitle("设置更新地址")
            .setMessage("填写可信的 HTTPS 清单地址。自定义来源仅手动检查。留空会禁用在线来源。切换后清除旧安装包。")
            .setView(text).setPositiveButton("保存",null).setNegativeButton("取消",null).show();
        prompt=d;d.getButton(-1).setOnClickListener(v->{
            if(!editable())return;
            String value=text.getText().toString().trim();
            if(!value.isEmpty())try{value=UpdateTransport.address(value).toASCIIString();}
            catch(IOException invalid){text.setError(invalid.getMessage());return;}
            d.dismiss();prompt=null;
            if(!value.equals(address))setAddress(value);
        });
    }
    private void setAddress(String value){
        clearCached();address=value;offer=null;
        UpdateJob.cancel(host);UpdateNotice.clear(host);
        pref.edit().putString(SOURCE,value).remove(UpdateJob.KNOWN).remove(UpdateJob.ERROR)
            .remove(UpdateJob.PENDING).remove(UpdateJob.DONE).remove(UpdateJob.TRIES).apply();
        message=initial();UpdateJob.schedule(host,false);host.reload();
    }
    private void cancel(String reason){
        UpdateTransport previous=task;task=null;
        if(previous!=null)previous.cancel();
        message=reason;render();
    }
    private void run(String label,boolean showPercent,Work work){
        UpdateTransport job=new UpdateTransport();task=job;message=label;
        progress.setIndeterminate(!showPercent);
        transfer.setVisibility(showPercent?View.VISIBLE:View.GONE);
        if(showPercent){
            progress.setProgress(0);
            transfer.setText(progressText(0,offer.bytes));
        }
        render();
        new Thread(()->{
            try{work.run(job);}
            catch(Exception error){
                String result=error instanceof SSLException?"站点证书或 HTTPS 连接未通过验证":
                    error instanceof SocketTimeoutException?"连接超时，请稍后重试":
                    error instanceof UnknownHostException||error instanceof ConnectException?"无法连接更新站点，请核对网络和地址":
                    error instanceof SocketException||error instanceof EOFException?"下载连接已中断，请在网络稳定后重试":
                    error instanceof SecurityException?"车机限制了此操作，请检查系统权限":
                    error instanceof IOException&&error.getClass()==IOException.class&&isFriendly(error.getMessage())?
                    error.getMessage():"操作未完成，请核对站点、文件和可用空间后重试";
                if(!job.cancelled())local.menglong.transfer.IssueLog.add(host,"软件更新","传输或校验",result,error);
                main.post(()->{if(task==job){task=null;message=result;render();}});
            }
        },"Self update").start();
    }
    private static boolean isFriendly(String text){
        return text!=null&&text.length()<90&&text.matches("[\\p{IsHan}A-Za-z0-9 ，、。.%()\\-]+");
    }
    private void checkForUpdate(){
        if(!editable()||current==null)return;
        if(address.isEmpty()){configure();return;}
        String url=address;
        run("正在检查更新…",false,job->{
            URI uri=UpdateTransport.address(url);
            UpdateRelease result=UpdateRelease.parse(job.manifest(uri),uri,host.getPackageName());
            main.post(()->{
                if(task!=job)return;
                task=null;
                if(!open())return;
                if(UpdateTransport.GITHUB.equals(url))UpdateJob.remember(host,current,result,false);
                if(!result.newer(current)){
                    clearCached();offer=null;message="当前已是最新版本";
                }else{
                    if(!verified||offer==null||!result.digest.equals(offer.digest)||result.code!=offer.code||
                        !result.name.equals(offer.name)||result.bytes!=offer.bytes)clearCached();
                    offer=result;
                    message=verified?"新版本已下载，可确认安装":"发现新版本";
                }
                render();
            });
        });
    }
    static String progressText(long bytes,long size){
        long done=Math.max(0,Math.min(bytes,size));
        if(size<1024)return String.format(Locale.ROOT,"%d%%　·　%d / %d B",done*100/size,done,size);
        long unit=size>=1048576?1048576:1024;
        return String.format(Locale.ROOT,"%d%%　·　%.1f / %.1f %s",done*100/size,
            done/(double)unit,size/(double)unit,unit==1024?"KiB":"MiB");
    }
    private void download(){
        if(!editable()||offer==null||offer.apk==null||verified)return;
        UpdateRelease candidate=offer;
        run("正在下载 "+candidate.name,true,job->{
            File temp=File.createTempFile("qh-install-",".part",host.getCacheDir());
            boolean sent=false;
            try{
                if(temp.getParentFile().getUsableSpace()<candidate.bytes+1024*1024)
                    throw new IOException("车机存储空间不足");
                java.util.concurrent.atomic.AtomicLong received=new java.util.concurrent.atomic.AtomicLong();
                java.util.concurrent.atomic.AtomicBoolean queued=new java.util.concurrent.atomic.AtomicBoolean();
                Runnable flush=()->{
                    queued.set(false);
                    if(task!=job||!visible)return;
                    long bytes=received.get();
                    int percent=(int)(bytes*100/candidate.bytes);
                    progress.setProgress(percent);
                    transfer.setText(progressText(bytes,candidate.bytes));
                    if(bytes==candidate.bytes)status.setText("下载完成，正在校验文件和签名…");
                };
                job.download(candidate.apk,temp,candidate.bytes,candidate.digest,bytes->{
                    received.set(bytes);
                    if(bytes==0||bytes==candidate.bytes)main.post(flush);
                    else if(queued.compareAndSet(false,true))main.postDelayed(flush,80);
                });
                job.check();
                UpdateRelease.verifyFile(host,temp,candidate);
                job.check();
                sent=main.post(()->{
                    if(task!=job||!open()||!host.canEdit()){
                        temp.delete();if(task==job)cancel("操作已取消");return;
                    }
                    task=null;
                    if(!temp.renameTo(cached)){
                        temp.delete();message="无法保存安装包，请核对存储空间";
                    }else{
                        pref.edit().putString(CACHED,candidate.raw).remove(FROM_PC).apply();
                        verified=true;message="已下载，完整性和签名校验通过";
                    }
                    render();
                });
            }finally{if(!sent)temp.delete();}
        });
    }
    void receive(File source,String hash){
        if(!editable()||current==null)return;
        run("正在核对电脑推送的安装包…",false,job->{
            long size=source.length();
            if(size<1||size>UpdateTransport.APK_MAX||!source.isFile())throw new IOException("安装包过大或已移除");
            File copy=File.createTempFile("qh-push-",".apk",host.getCacheDir());
            boolean sent=false;
            try{
                try(InputStream in=new FileInputStream(source);FileOutputStream out=new FileOutputStream(copy)){
                    job.copy(in,out,UpdateTransport.APK_MAX,size,hash,null,System.nanoTime());
                    out.getFD().sync();
                }
                job.check();
                PackageInfo other=UpdateRelease.verifyFile(host,copy,null);
                org.json.JSONObject data=new org.json.JSONObject().put("packageName",other.packageName)
                    .put("versionCode",other.getLongVersionCode()).put("versionName",other.versionName)
                    .put("file","inbox.apk").put("size",size).put("sha256",hash).put("notes","来自已配对电脑，已核对本机签名");
                UpdateRelease release=UpdateRelease.parse(data.toString(),null,host.getPackageName());
                job.check();
                sent=main.post(()->{
                    if(task!=job||!open()||!host.canEdit()){
                        copy.delete();if(task==job)cancel("已取消本次验证");return;
                    }
                    task=null;
                    if(!copy.renameTo(cached)){copy.delete();message="无法保存已验证的安装包";}
                    else{
                        offer=release;verified=true;
                        pref.edit().putString(CACHED,release.raw).putBoolean(FROM_PC,true).apply();
                        message="校验通过，仍需在本机确认安装";
                    }
                    render();
                });
            }finally{if(!sent)copy.delete();}
        });
    }
    private boolean safeToInstall(){
        if(!open()||!host.canEdit())return false;
        RangeService s=host.srv;
        if(s!=null&&(s.active||s.waitingForScreen()||s.backgroundStudy)){
            host.toast("请先停止投射和本次后台学习");return false;
        }
        return true;
    }
    private void install(){
        if(!editable()||offer==null||!verified||!safeToInstall())return;
        if(!cached.isFile()||cached.length()!=offer.bytes){
            clearCached();message="安装包已被清理，请重新下载";render();return;
        }
        try{
            if(!host.getPackageManager().canRequestPackageInstalls()){
                prompt=new AlertDialog.Builder(host).setTitle("允许本应用请求安装")
                    .setMessage("在系统中允许本应用请求安装后返回，再次点击「确认安装」。若车机限制该权限，请使用车机提供的更新方式。")
                    .setNegativeButton("取消",null).setPositiveButton("打开设置",(d,b)->{
                        if(!safeToInstall())return;
                        try{host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:"+host.getPackageName())));}
                        catch(RuntimeException unavailable){host.toast("车机未提供此设置");}
                    }).show();
                return;
            }
        }catch(RuntimeException blocked){host.toast("无法核对安装权限");return;}
        final UpdateRelease release=offer;
        String parked=host.srv!=null&&host.srv.parked()?"":"当前无法确认 P 挡和零车速。";
        prompt=new AlertDialog.Builder(host).setTitle("更新到 "+release.name)
            .setMessage(parked+"请确认已停车并挂入 P 挡。系统安装时将关闭本应用，原有本机档案和数字位置保留。")
            .setNegativeButton("取消",null).setPositiveButton("已停车，继续",(d,b)->{
                if(!editable()||offer!=release||!verified||!safeToInstall())return;
                run("正在复核安装包…",false,job->{
                    int id=UpdateInstaller.stage(host,cached,release,job);
                    if(!main.post(()->submit(job,id)))UpdateInstaller.discard(host,id);
                });
            }).show();
    }
    private void submit(UpdateTransport job,int id){
        if(task!=job||!safeToInstall()){
            UpdateInstaller.discard(host,id);if(task==job)cancel("已取消安装");return;
        }
        task=null;session=id;
        try{
            UpdateInstaller.commit(this,id);
            message="等待系统确认安装";
        }catch(IOException|RuntimeException blocked){
            session=-1;UpdateInstaller.discard(host,id);message="无法请求安装，请检查车机权限";
        }
        render();
    }
    boolean owns(int id){return session==id&&id>=0;}
    void installerResult(int id,int code,Intent confirmation){
        if(!owns(id))return;
        if(code==PackageInstaller.STATUS_PENDING_USER_ACTION){
            if(confirmation!=null&&safeToInstall())try{
                host.startActivity(confirmation);return;
            }catch(RuntimeException unavailable){/* OEM does not expose installer */}
            UpdateInstaller.discard(host,id);message="安装未启动，请在驻车后重新确认";
        }else if(code==PackageInstaller.STATUS_SUCCESS){
            clearCached();offer=null;message="安装完成";
        }else if(code==PackageInstaller.STATUS_FAILURE_ABORTED)message="已取消安装";
        else if(code==PackageInstaller.STATUS_FAILURE_STORAGE)message="存储空间不足";
        else message="系统未完成安装，请核对车机权限和版本兼容性";
        session=-1;render();
    }
}
