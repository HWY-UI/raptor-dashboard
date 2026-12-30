package local.menglong.transfer;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Pattern;

/** Private, bounded app diagnostics. Callers pass fixed descriptions, never user-supplied data or exception messages. */
public final class IssueLog {
    private static final String NAME="qh.local.issues";
    private static final int LIMIT=100,EXPORT=459;
    private static final Pattern PRIVATE=Pattern.compile("(?i)(?:[a-z]+://\\S+|(?:[a-f0-9]{2}:){5}[a-f0-9]{2}|(?:\\d{1,3}\\.){3}\\d{1,3}|[a-z0-9_=-]{17,}|\\d{6,}|/\\S+|(?:token|pin|password|code|bearer)\\s*[=: ]\\s*\\S+)");
    private static boolean installed;
    private static final Map<String,Long> seen=new LinkedHashMap<String,Long>(){
        @Override protected boolean removeEldestEntry(Map.Entry<String,Long> eldest){return size()>48;}
    };
    private IssueLog(){}
    public static synchronized void install(Context c){
        if(installed||c==null)return;
        final Context app=c.getApplicationContext();
        Thread.UncaughtExceptionHandler old=Thread.getDefaultUncaughtExceptionHandler();
        if(old==null||app==null)return;
        installed=true;
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{
                String position="未捕获异常";
                for(StackTraceElement frame:error.getStackTrace())if(frame.getClassName().startsWith("local.menglong.")){
                    position+=" "+frame.getFileName()+" "+frame.getMethodName()+" L"+frame.getLineNumber();break;
                }
                write(app,"应用","崩溃",position,error,true);
            }catch(Throwable ignored){}finally{old.uncaughtException(thread,error);}
        });
    }
    public static void add(Context c,String module,String step,String detail){add(c,module,step,detail,null);}
    public static void add(Context c,String module,String step,String detail,Throwable issue){
        try{write(c,module,step,detail,issue,false);}catch(RuntimeException ignored){}
    }
    private static String safe(String s){
        if(s==null)return "";
        String value=s.substring(0,Math.min(s.length(),192)).replace('\r',' ').replace('\n',' ').replace('\t',' ');
        return PRIVATE.matcher(value).replaceAll("[隐藏]");
    }
    private static synchronized void write(Context c,String module,String step,String detail,Throwable failure,boolean fatal){
        if(c==null)return;
        String key=module+" "+step+" "+detail+(failure==null?"":" "+failure.getClass().getSimpleName());
        long now=SystemClock.elapsedRealtime();Long previous=seen.get(key);
        if(!fatal&&previous!=null&&now>=previous&&now-previous<30000)return;
        seen.put(key,now);
        SharedPreferences p=c.getSharedPreferences(NAME,0);
        int head=p.getInt("head",0)%LIMIT;
        String date=new SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date());
        String line=date+"　"+safe(module)+" / "+safe(step)+"\n"+safe(detail);
        if(failure!=null)line+="  ["+safe(failure.getClass().getSimpleName())+"]";
        SharedPreferences.Editor e=p.edit().putInt("head",(head+1)%LIMIT)
            .putInt("count",Math.min(LIMIT,p.getInt("count",0)+1)).putString("r"+head,line);
        if(fatal)e.commit();else e.apply();
    }
    public static synchronized String report(Context c){
        SharedPreferences p=c.getSharedPreferences(NAME,0);
        String version="";
        try{version=c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}
        catch(Exception ignored){}
        int head=p.getInt("head",0),count=p.getInt("count",0);
        StringBuilder out=new StringBuilder("自学习仪表 · 错误日志\n").append(c.getPackageName()).append("  ").append(version)
            .append("  Android ").append(Build.VERSION.RELEASE).append("  API ").append(Build.VERSION.SDK_INT);
        if(count==0)out.append("\n\n暂无错误记录");
        for(int i=1;i<=Math.min(count,LIMIT);i++)out.append("\n\n").append(p.getString("r"+((head-i+LIMIT)%LIMIT),""));
        return out.toString();
    }
    public static synchronized void clear(Context c){
        seen.clear();c.getSharedPreferences(NAME,0).edit().clear().apply();
    }
    public static void show(Activity a){
        if(a==null||a.isFinishing()||a.isDestroyed())return;
        String text=report(a);
        TextView contents=new TextView(a);
        int pad=Math.round(18*a.getResources().getDisplayMetrics().density);
        contents.setPadding(pad,pad,pad,pad);contents.setTextSize(15);contents.setTextIsSelectable(true);
        contents.setText(text);
        ScrollView scroll=new ScrollView(a);scroll.addView(contents);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("错误日志 · 最近 100 条").setView(scroll)
            .setNegativeButton("清空",null).setNeutralButton("复制",null).setPositiveButton("导出文件",null).create();
        dialog.show();
        dialog.getButton(-2).setOnClickListener(v->new AlertDialog.Builder(a).setTitle("清空本机错误日志？")
            .setMessage("保留车辆档案、录音和学习记录。").setNegativeButton("取消",null)
            .setPositiveButton("清空",(d,k)->{clear(a);dialog.dismiss();}).show());
        dialog.getButton(-3).setOnClickListener(v->{
            ClipboardManager clipboard=a.getSystemService(ClipboardManager.class);
            if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("仪表错误日志",text));toast(a,"已复制错误日志");}
        });
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("text/plain").putExtra(Intent.EXTRA_TITLE,"Qinghuan-log.txt"),EXPORT);
            }catch(RuntimeException e){toast(a,"系统不支持保存，请使用复制");}
        });
    }
    public static boolean result(Activity a,int request,int result,Intent data){
        if(request!=EXPORT)return false;
        if(result==Activity.RESULT_OK&&data!=null&&data.getData()!=null&&"content".equals(data.getData().getScheme())){
            String value=report(a);
            new Thread(()->{
                try(OutputStream out=a.getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(out==null)throw new IOException();
                    out.write(value.getBytes(StandardCharsets.UTF_8));out.flush();
                    a.runOnUiThread(()->toast(a,"已保存错误日志"));
                }catch(Exception e){a.runOnUiThread(()->toast(a,"保存失败，请改用复制"));}
            },"QH log export").start();
        }
        return true;
    }
    private static void toast(Context c,String word){Toast.makeText(c,word,Toast.LENGTH_SHORT).show();}
}
