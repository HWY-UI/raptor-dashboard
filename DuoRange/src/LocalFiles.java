package local.menglong.duorange;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.widget.LinearLayout;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Only user-selected documents reach the app. Names and sizes are controlled locally. */
final class LocalFiles {
    private static final int OPEN=41,SAVE=42;
    private static final int MB=1024*1024;
    private static final ExecutorService IO=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
        new LinkedBlockingQueue<Runnable>(),r->{
            Thread t=new Thread(r,"DuoRange file");t.setDaemon(true);return t;
        });
    private final MainActivity a;
    final PushControls push;
    private final SharedPreferences p;
    private String key="",pendingExport="";
    private volatile boolean closed;
    private boolean busy;
    LocalFiles(MainActivity host){a=host;p=host.pref;push=new PushControls(host);}
    static File local(Context c,String key){
        if(!key.matches("[a-zA-Z0-9]{1,64}"))throw new IllegalArgumentException();
        return new File(c.getFilesDir(),key);
    }
    void restore(Bundle state){
        if(state==null)return;push.restore(state);
        key=state.getString("fileKey","");
        if(key.equals("layout")||key.equals("readcheck")||key.equals("diagnostics"))
            pendingExport=state.getString("fileContents","");
        else if(!key.equals("alignment")&&!key.equals("update")&&!key.matches("rule[0-9]{1,20}|sound(lock|plug|turn|back)"))key="";
    }
    void store(Bundle b){push.store(b);b.putString("fileKey",key);b.putString("fileContents",pendingExport);}
    void pause(){push.pause();}
    void close(){closed=true;push.close();}
    static void background(Runnable r){IO.execute(r);}
    void pick(String what,String type){
        if(!a.canEdit()||busy)return;
        if((what.equals("layout")||what.equals("alignment"))&&!a.canAdjust())return;
        key=what;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        if(what.equals("layout"))i.setType("*/*");
        try{a.startActivityForResult(i,OPEN);}catch(RuntimeException e){a.toast("未找到系统文件选择器");}
    }
    void export(String what){
        if(!a.canEdit()||busy)return;
        // Capture before opening the picker. onStop() unbinds the reader while it is open.
        String title;
        try{
            switch(what){
                case "layout":title="DuoRange-layout.json";pendingExport=a.layout.encode();break;
                case "diagnostics":title="DuoRange-diagnostics.txt";pendingExport=a.diagnostics();break;
                default:return;
            }
        }catch(Exception invalid){a.toast("无法导出，请检查当前设置");return;}
        sendDocument(what,title,pendingExport);
    }
    void sendDocument(String what,String title,String text){
        if(!a.canEdit()||busy||text==null||text.isEmpty()||text.length()>96000)return;
        key=what;pendingExport=text;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
          .setType(title.endsWith(".json")?"application/json":"text/plain").putExtra(Intent.EXTRA_TITLE,title);
        try{a.startActivityForResult(i,SAVE);}catch(RuntimeException e){key=pendingExport="";a.toast("未找到系统保存位置选择器");}
    }
    void result(int request,int result,Intent data){
        if(push.result(request,result,data)||request!=OPEN&&request!=SAVE)return;
        String what=key,payload=pendingExport;key=pendingExport="";
        if(result!=Activity.RESULT_OK||data==null||busy||!a.canEdit())return;
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme())||what.isEmpty())return;
        if(request==SAVE){
            try{
                if(payload.isEmpty()){a.toast("没有可保存的数据，请重试");return;}
                byte[] bytes=payload.getBytes(StandardCharsets.UTF_8);
                busy=true;
                IO.execute(()->{
                    try(OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();out.write(bytes);
                    }catch(Exception e){finish("导出失败，请检查保存位置");return;}
                    finish("已导出");
                });
            }catch(Exception e){a.toast("无法导出当前布局");}
        }else{
            busy=true;a.toast("正在检查所选文件");
            IO.execute(()->importDocument(uri,what));
        }
    }
    private void finish(String message){
        a.runOnUiThread(()->{busy=false;if(!closed)a.toast(message);});
    }
    static int limit(String what){
        if(what.equals("layout"))return 65536;
        if(what.equals("update"))return 96*MB;
        if(what.matches("rule[0-9]{1,20}|sound(lock|plug|turn|back)"))return 16*MB;
        throw new IllegalArgumentException();
    }
    static void copy(InputStream input,File f,int limit)throws IOException{
        if(input==null)throw new IOException("无法读取该文件");
        try(InputStream in=input;FileOutputStream out=new FileOutputStream(f)){
            byte[] buf=new byte[32768];int total=0,count;
            while((count=in.read(buf))!=-1){
                if(count==0)throw new IOException("读取中断");
                if((total+=count)>limit)throw new IOException("文件超过 "+limit/1024+" KB");
                out.write(buf,0,count);
            }
            if(total==0)throw new IOException("所选文件为空");
            out.getFD().sync();
        }
    }
    private static String read(File f)throws IOException{
        return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
    }
    static void checkMedia(File f,boolean video)throws IOException{
        MediaMetadataRetriever m=new MediaMetadataRetriever();
        try{
            m.setDataSource(f.getAbsolutePath());
            int key=video?MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO:MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO;
            if(!"yes".equals(m.extractMetadata(key)))throw new IOException("文件不包含所需的音频或视频轨道");
            if(!video&&"yes".equals(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))throw new IOException("请选择纯音频");
            long duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if(duration<=0||duration>(video?600000:60000))throw new IOException(video?"视频时长须在 10 分钟内":"音效时长须在 60 秒内");
        }finally{m.release();}
    }
    private String title(Uri file){
        try(android.database.Cursor c=a.getContentResolver().query(file,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){
                String label=c.getString(0);
                if(label!=null){
                    label=label.replaceAll("[\\p{Cc}\\p{Cf}/\\\\]","").trim();
                    if(!label.isEmpty())return label.length()<=62?label:label.substring(0,60)+"…";
                }
            }
        }catch(RuntimeException ignored){}
        return "已导入音效";
    }
    void useLockClip(VoiceBank.Entry clip){
        if(!a.canEdit()||closed||busy||clip==null)return;
        busy=true;
        background(()->{
            File tmp=null;
            try{
                tmp=File.createTempFile("lock-",".wav",a.getCacheDir());
                new VoiceBank(a.getFilesDir()).copyConfirmed(clip,tmp);
                final File ready=tmp;
                a.runOnUiThread(()->apply(ready,"soundlock","常用语 · "+clip.title));tmp=null;
            }catch(Exception e){
                local.menglong.transfer.IssueLog.add(a,"锁车音效","选用常用语","录音已更改或无法读取",e);
                finish("常用语已变更或无法读取，请重新选择");
            }finally{if(tmp!=null)tmp.delete();}
        });
    }
    private String checkUpdate(File f){
        try{
            PackageInfo other=UpdateRelease.verifyFile(a,f,null);
            return "签名一致，找到更高版本 "+other.versionName+"。请使用系统安装器打开原文件完成更新。";
        }catch(IOException invalid){return invalid.getMessage();}
    }
    private void importDocument(Uri uri,String what){
        File temp=null;
        try{
            if(what.equals("alignment")){
                // The reference photo stays in memory.
                Bitmap photo;
                try{photo=PhotoGuide.decode(a.getContentResolver(),uri);}
                catch(OutOfMemoryError tooLarge){throw new IOException("照片过大，请选择较小的仪表图");}
                a.runOnUiThread(()->{
                    busy=false;
                    if(closed||a.isFinishing()||a.isDestroyed()||a.page!=Console.PAGE_LAYOUT){photo.recycle();return;}
                    a.layout.align(photo);
                });
                return;
            }
            int max=limit(what);
            temp=File.createTempFile("import-",what.equals("update")?".apk":".tmp",a.getCacheDir());
            copy(a.getContentResolver().openInputStream(uri),temp,max);
            String data="";
            if(what.equals("update"))data=checkUpdate(temp);
            else if(what.equals("layout"))data=read(temp);
            else {checkMedia(temp,false);if(what.equals("soundlock"))data=title(uri);}
            final String payload=data;final File ready=temp;
            a.runOnUiThread(()->apply(ready,what,payload));temp=null;
        }catch(Exception e){
            if("soundlock".equals(what))local.menglong.transfer.IssueLog.add(a,"锁车音效","选择音频","文件不可读或格式不符",e);
            finish(e instanceof IOException&&e.getMessage()!=null&&e.getMessage().length()<60?
            e.getMessage():"无法读取或文件格式不匹配");}
        finally{if(temp!=null)temp.delete();}
    }
    private void apply(File ready,String what,String data){
        try{
            if(closed||a.isFinishing()||!a.canEdit())return;
            if(what.equals("layout")){a.layout.decode(data);return;}
            if(what.equals("update")){a.alert("离线更新检查",data);return;}
            SharedPreferences.Editor edit=p.edit();String changed="mediaChange";
            if(what.startsWith("rule")){
                JSONArray rules=SoundPlayer.list(p);JSONObject rule=null;
                for(int i=0;i<rules.length();i++){
                    JSONObject cur=rules.optJSONObject(i);
                    if(cur!=null&&what.equals("rule"+cur.optLong("id")))rule=cur;
                }
                if(rule==null){a.toast("音效规则已变更");return;}
                rule.put("kind","file");edit.putString("rules",rules.toString());changed="rules";
            }else if(!what.matches("sound(lock|plug|turn|back)"))throw new IOException("文件类型不可用");
            Files.move(ready.toPath(),local(a,what).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            if(what.equals("soundlock"))edit.putString(LockSound.LABEL,data);
            edit.putLong("mediaChange",System.currentTimeMillis()).apply();
            a.settingsChanged(changed);a.toast("已导入");a.reload();
        }catch(JSONException invalid){a.toast("布局无法导入，请检查格式、位置和数字重叠");}
        catch(Exception bad){a.toast("保存失败，请检查可用空间");}
        finally{busy=false;ready.delete();}
    }
    private void transfer(boolean bluetooth){
        if(!a.canEdit())return;
        Intent open=new Intent(a,TransferPage.class);
        if(bluetooth)open.setAction(local.menglong.transfer.ReceiverActivity.BLUETOOTH);
        try{a.startActivity(open);}catch(RuntimeException e){a.toast("车机未允许打开传输页");}
    }
    void page(LinearLayout body){
        LinearLayout[] panes=a.columns(body,.49f);
        LinearLayout b=panes[0];
        a.heading(b,"手机与车机互传");
        LinearLayout channels=a.row(b);
        a.highlight(a.button(channels,"局域网传输",()->transfer(false)),true);
        a.button(channels,"蓝牙传输",()->transfer(true));
        a.info(b,"局域网 · 两台设备接入同一可信 Wi-Fi，或让车机连接手机热点。手机扫码或输入页面地址，再输入 8 位码，无需安装助手。");
        a.info(b,"蓝牙 · 安卓手机安装「仪表收件」1.5 并与车机配对。两端选蓝牙，车机先开始接收。手机可在文件管理器里分享 APK 到「仪表收件」。");
        a.info(b,"手机互传需一直停留在传输页，离开会关闭本次连接。每次可传一份 APK、ZIP 或其他支持的文件。");
        push.page(panes[1]);
        a.heading(b,"本机 / U 盘传文件");
        a.info(b,"只访问你选中的文件。导入的媒体保存在应用内，卸载时清除。");
        LinearLayout pair=a.row(b);
        a.button(pair,"导入数字布局",()->pick("layout","*/*"));a.button(pair,"导出数字布局",()->export("layout"));
        LinearLayout issues=a.row(b);
        a.button(issues,"错误日志",a::issues);
        a.button(issues,"发送诊断",a::sendDiagnostic);
        a.button(b,"保存本机连接诊断",()->export("diagnostics"));
        a.button(b,"车辆音效文件",()->a.showPage(Console.PAGE_SOUND));a.button(b,"车辆外放文件",()->a.showPage(Console.PAGE_EXTERIOR));
        a.info(b,"接收 APK、ZIP 可至 256 MB，支持直接保存到下载目录。布局 64 KB，音频 16 MB，照片或 PDF 32 MB。");
    }
}
