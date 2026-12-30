package local.menglong.duorange;

import android.app.Dialog;
import android.content.Context;
import android.os.*;
import android.widget.*;
import java.io.File;
import java.util.Locale;
import static local.menglong.duorange.Console.*;

/** On demand only: read local accounting once or sample process CPU twice. No monitor service. */
final class UsagePanel extends Dialog {
    private final MainActivity a;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final TextView memory,storage,pace,cost,projected;
    private final Button measure,prepare;
    private long armedUntil;
    private final Runnable expires=()->disarm("等待超时 · 未开始后台测量");
    private int ticket;
    private boolean measuring;
    private long began,cpu;
    private final Runnable finish=this::report;
    static final long WINDOW=15000;
    private static final java.util.regex.Pattern MEDIA=java.util.regex.Pattern.compile(
        "(?:fixed|night|day)(?:Image|Video)|theme[0-9]{1,2}Gif|rule[0-9]{1,20}|sound(?:lock|plug|turn|back)");
    UsagePanel(MainActivity host){
        super(host,android.R.style.Theme_Material_Dialog_NoActionBar);
        a=host;
        ScrollView scroll=new ScrollView(host);
        LinearLayout sheet=a.column();scroll.addView(sheet);
        sheet.setPadding(a.dp(19),a.dp(15),a.dp(19),a.dp(14));sheet.setBackground(a.shape(a.panel,24));
        scroll.setBackground(a.shape(a.panel,24));scroll.setClipToOutline(true);
        getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        LinearLayout head=a.row(sheet);
        a.add(head,a.line("运行占用",23,a.text),0,WRAP,1,0);
        a.add(head,a.action("关闭",a.buttonColor,a.accent,this::dismiss),WRAP,a.dp(45),0,0);
        pace=a.label(sheet,"",17,a.accent);
        a.heading(sheet,"本次快照");
        LinearLayout values=a.card(sheet);
        memory=a.label(values,"正在读取内存…",17,a.text);
        storage=a.label(values,"正在读取可用空间…",16,a.secondary);
        a.button(sheet,"刷新快照",this::snapshot);
        a.heading(sheet,"前台 CPU 用时");
        LinearLayout current=a.card(sheet);
        cost=a.label(current,"点击后采样 15 秒。仅测量本应用进程。",16,a.text);
        measure=a.button(current,"测量 15 秒",this::toggle);
        a.info(sheet,"CPU 按单核折算，多个线程并行时可超过 100%。数据受当前页面和系统状态影响。退出此页或检测到行驶即结束前台测量。");
        a.heading(sheet,"后台数字 · 驻车测量");
        LinearLayout background=a.card(sheet);
        projected=a.label(background,"",16,a.accent);
        prepare=a.button(background,"准备后台测量",this::arm);
        a.info(sheet,"需要 P 挡静止且正在持续投射独立数字。点准备后请在 20 秒内按桌面键，保持停车 35 秒后返回本页。计时 30 秒，提前返回、检测到移动或投射结束将取消。仅在本次服务内保留上次结果。");
        a.info(sheet,"采样间隔按相邻车况的时间戳计算。首见帧龄是从车况时间戳到应用首次检查该帧的用时，不含屏幕绘制。首帧仅作起点。P95 表示至少 95% 的记录不超过该值。");
        a.info(sheet,"内存为进程的比例分摊内存（PSS）。存储统计只含安装包和本应用导入的文件，不扫描 U 盘、相册或其他应用。");
        refreshAvailability();
        setContentView(scroll);
        setOnDismissListener(d->{cancelCheck();if(a.usage==this)a.usage=null;});
    }
    static String mib(long n){return String.format(Locale.ROOT,"%.1f MiB",n/1048576.0);}
    private void mode(){
        boolean lean=a.flag("economy",true);
        String screen=a.srv==null?"等待读车服务":a.srv.active?"透明数字":"尚未投射";
        LayoutPage.setText(pace,(lean?"轻量运行已开启":"常规运行")+"　·　"+screen+
            (lean?"\n中控当前使用常规采集。仅在后台单独投射数字时精简字段。":""));
    }
    void snapshot(){
        mode();
        final int version=++ticket;
        Context app=a.getApplicationContext();
        LocalFiles.background(()->{
            String ram,files;
            try{
                Runtime vm=Runtime.getRuntime();
                ram="进程 PSS　"+mib(Debug.getPss()*1024)+"\nJava 堆已用　"+mib(vm.totalMemory()-vm.freeMemory());
                File dir=app.getFilesDir();File[] list=dir.listFiles();int n=0;long bytes=0;
                if(list!=null)for(File f:list){
                    if(!f.isFile())continue;
                    if(MEDIA.matcher(f.getName()).matches()){bytes+=f.length();n++;}
                }
                int saved=0;long audio=0;
                for(VoiceBank.Entry clip:new VoiceBank(dir).list())if(clip!=null){saved++;audio+=clip.size+VoiceBank.HEADER;}
                long available=new StatFs(dir.getPath()).getAvailableBytes();
                files="安装包　"+mib(new File(app.getApplicationInfo().sourceDir).length())+
                    "\n本机导入文件　"+n+" 个  ·  "+mib(bytes)+
                    "\n本机常用语　"+saved+" 条  ·  "+mib(audio)+
                    "\n设备可用空间　"+String.format(Locale.ROOT,"%.2f GiB",available/1073741824.0);
            }catch(RuntimeException denied){ram="系统未提供本次数据";files="";}
            final String m=ram,t=files;
            ui.post(()->{
                if(version==ticket&&isShowing()){memory.setText(m);storage.setText(t);}
            });
        });
    }
    void refreshAvailability(){
        RangeService service=a.srv;
        boolean available=service!=null&&service.canMeasureProjection();
        prepare.setEnabled(available&&!measuring);
        if(armedUntil>0&&!available)disarm("驻车或投射状态已改变");
        if(armedUntil==0&&projected.getText().length()==0&&service!=null&&!service.lastProjectionUsage.isEmpty())
            projected.setText(service.lastProjectionUsage);
    }
    private void disarm(String status){
        armedUntil=0;ui.removeCallbacks(expires);projected.setText(status);
        prepare.setText("准备后台测量");measure.setEnabled(true);
    }
    private void arm(){
        if(armedUntil>0){disarm("已取消本次后台测量");return;}
        if(measuring||!isShowing()||!a.canEdit()||a.srv==null||!a.srv.canMeasureProjection())return;
        armedUntil=SystemClock.elapsedRealtime()+20000;ui.postDelayed(expires,20000);
        projected.setText("现在按桌面键，保持停车 35 秒。再回本页查看结果。");
        measure.setEnabled(false);prepare.setText("取消后台测量");
    }
    boolean armed(){return isShowing()&&armedUntil>SystemClock.elapsedRealtime();}
    String backgroundSummary(){return projected.getText().toString();}
    private void cancelCheck(){
        ticket++;measuring=false;armedUntil=0;ui.removeCallbacksAndMessages(null);
    }
    private void toggle(){
        if(measuring){
            measuring=false;ui.removeCallbacks(finish);cost.setText("已取消本次测量");measure.setText("测量 15 秒");refreshAvailability();return;
        }
        if(!a.canEdit()||!isShowing()||armed())return;
        measuring=true;prepare.setEnabled(false);measure.setText("取消测量");cost.setText("正在计时，请保持当前页面。15 秒后显示结果。");
        began=SystemClock.elapsedRealtime();cpu=android.os.Process.getElapsedCpuTime();
        ui.postDelayed(finish,WINDOW);
    }
    private void report(){
        if(!measuring||!isShowing())return;
        measuring=false;measure.setText("测量 15 秒");refreshAvailability();
        if(a.srv!=null&&a.srv.moving()){dismiss();return;}
        long duration=SystemClock.elapsedRealtime()-began;
        long elapsed=android.os.Process.getElapsedCpuTime()-cpu;
        if(duration<WINDOW||duration>WINDOW+3000||elapsed<0){cost.setText("系统状态变化，请重新测量");return;}
        cost.setText(String.format(Locale.ROOT,"%.1f 秒内用时 %d ms　·　单核折算 %.2f%%",duration/1000.0,elapsed,100.0*elapsed/duration));
        snapshot();
    }
    boolean running(){return measuring;}
    String summary(){return cost.getText()+"\n"+memory.getText()+"\n"+storage.getText();}
}
