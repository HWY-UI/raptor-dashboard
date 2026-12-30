package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class MainActivity extends Console implements ServiceConnection {
    RangeService srv;
    SignalSheet signalSheet;
    LiveSignals liveSignals;
    CustomPanel customPanel;
    WidgetStudio widgetStudio;
    PowerPanel powerPanel;
    UsagePanel usage;
    final ReadCheck readCheck=new ReadCheck();
    DisplayManager dm;
    boolean bound;
    LayoutPage layout;
    MediaPages media;
    LocalFiles files;
    UpdatePage updater;
    DiagnosticSend diagnostic;
    private boolean swiping;
    private float[] fingers;
    private boolean showing;
    private final Handler ui=new Handler(Looper.getMainLooper());
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        local.menglong.transfer.IssueLog.install(this);
        pref=getSharedPreferences(RangeService.PREF,0);
        Profiles.migrate(pref);
        dm=getSystemService(DisplayManager.class);
        layout=new LayoutPage(this);media=new MediaPages(this);files=new LocalFiles(this);diagnostic=new DiagnosticSend(this);
        files.restore(b);
        int start=UpdateNotice.PAGE.equals(getIntent().getAction())?PAGE_UPDATES:PushService.PAGE.equals(getIntent().getAction())?PAGE_FILES:TalkService.PAGE.equals(getIntent().getAction())?PAGE_EXTERIOR:
            Dock.SCREEN.equals(getIntent().getAction())||!pref.contains("gestureHint")?PAGE_LAYOUT:PAGE_HOME;
        frame(b==null?start:b.getInt("settingsPage42",PAGE_HOME));
        if(!pref.contains("gestureHint"))ui.post(()->{
            if(isFinishing()||isDestroyed()||!showing)return;
            introduction();
        });
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(intent!=null&&UpdateNotice.PAGE.equals(intent.getAction())){
            if(canEdit()&&(updater==null||!updater.busy()))showPage(PAGE_UPDATES);
            return;
        }
        if(intent!=null&&PushService.PAGE.equals(intent.getAction())){showPage(PAGE_FILES);return;}
        if(intent!=null&&TalkService.PAGE.equals(intent.getAction())){showPage(PAGE_EXTERIOR);return;}
        if(intent!=null&&(Dock.SCREEN.equals(intent.getAction())||Dock.HOME.equals(intent.getAction()))){
            if(canEdit())showPage(Dock.SCREEN.equals(intent.getAction())?1:0);
        }
    }
    private void introduction(){
        boolean small=compact||getResources().getConfiguration().screenHeightDp<610;
        LinearLayout content=box(true);int pad=dp(small?16:27);
        content.setPadding(pad,dp(small?12:24),pad,dp(small?10:14));
        content.setBackground(shape(surface,small?24:31));
        TextView brand=label(content,"自学习仪表",small?16:20,accent);brand.setGravity(Gravity.CENTER);
        add(content,new GestureArt(this),FILL,dp(small?99:208),0,small?4:8);
        TextView h=label(content,"三指左滑，打开数字布局",small?23:36,text);h.setGravity(Gravity.CENTER);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        TextView t=label(content,"先在「自学习」选择电池规格并核对油箱容量\n停车时设置位置，之后可随时开启显示",small?16:21,secondary);
        t.setGravity(Gravity.CENTER);t.setLineSpacing(dp(4),1);t.setPadding(0,0,0,dp(small?8:16));
        Dialog d=new Dialog(this,android.R.style.Theme_Material_Dialog_NoActionBar);
        Button setup=button(content,"选择车辆档案与电池规格",()->{if(canEdit()){d.dismiss();showPage(Console.PAGE_LEARN);}});
        setup.setTextSize(small?15:18);
        Button dismiss=button(content,"我知道了",d::dismiss);highlight(dismiss,true);
        dismiss.setTextSize(small?18:24);dismiss.setTypeface(Typeface.DEFAULT_BOLD);dismiss.setMinimumHeight(dp(small?46:66));
        dismiss.setBackground(ripple(selected,16));
        LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)dismiss.getLayoutParams();
        lp.leftMargin=lp.rightMargin=dp(small?8:32);
        ScrollView sc=new ScrollView(this);sc.addView(content);d.setContentView(sc);
        d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        d.setOnDismissListener(ignored->{
            pref.edit().putBoolean("gestureHint",true).apply();
            if(showing&&!isFinishing()&&!isDestroyed()&&UpdateJob.enabled(pref))notifications();
        });
        d.show();d.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(24),dp(764)),WRAP);
    }
    @Override protected void onSaveInstanceState(Bundle b){
        b.putInt("settingsPage42",page);files.store(b);super.onSaveInstanceState(b);
    }
    @Override protected void onStart(){
        super.onStart();showing=true;
        try{bound=bindService(new Intent(this,RangeService.class),this,BIND_AUTO_CREATE);}
        catch(RuntimeException ignored){bound=false;}
        if(!bound)toast("无法连接读车服务");
    }
    @Override protected void onResume(){
        super.onResume();if(media!=null)media.voice.resume();if(updater!=null)updater.onResume();if(files!=null){files.push.resume();refresh();}
        diagnostic.resume();
        UpdateNotice.resume(this);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus&&showing){if(diagnostic!=null)diagnostic.showResult();UpdateNotice.refresh();}
    }
    @Override protected void onPause(){
        UpdateNotice.pause(this);
        if(diagnostic!=null)diagnostic.pause();
        if(updater!=null)updater.onPause();
        if(media!=null)media.voice.pause();
        super.onPause();
    }
    @Override protected void onStop(){
        showing=false;
        boolean sample=usage!=null&&usage.armed()&&!isChangingConfigurations()&&!isFinishing();
        if(usage!=null)usage.dismiss();
        if(signalSheet!=null)signalSheet.dismiss();
        if(liveSignals!=null)liveSignals.dismiss();
        if(widgetStudio!=null)widgetStudio.dismiss();
        if(visualPicker!=null)visualPicker.dismiss();
        if(customPanel!=null)customPanel.dismiss();
        if(powerPanel!=null)powerPanel.dismiss();
        readCheck.stop(SystemClock.elapsedRealtime(),"离开中控，检查已结束");
        layout.closeZoom();layout.cancel();
        if(srv!=null){srv.notifyUi=null;srv.leaveEditor();if(sample)srv.measureProjection();}
        if(bound){unbindService(this);bound=false;}srv=null;
        media.leave();files.pause();super.onStop();
    }
    @Override protected void onDestroy(){
        ui.removeCallbacksAndMessages(null);
        if(files!=null)files.close();if(media!=null)media.release();
        super.onDestroy();
    }
    @Override public void onServiceConnected(ComponentName n,IBinder b){
        if(!showing)return;
        if(!(b instanceof RangeService.Local)){
            srv=null;refresh();return;
        }
        srv=((RangeService.Local)b).service();
        srv.cancelProjectionUsage("提前回到中控");
        if(pref.getBoolean("exterior",false)&&pref.getBoolean("outsidelock",false))srv.keep();
        srv.notifyUi=this::refresh;srv.readDemand();
        refresh();
    }
    @Override public void onServiceDisconnected(ComponentName n){
        srv=null;refresh();toast("读车服务已断开");
    }
    void showUsage(){
        if(!canEdit()||isFinishing()||isDestroyed()||usage!=null)return;
        usage=new UsagePanel(this);usage.show();
        usage.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(24),dp(770)),WRAP);
        usage.snapshot();
    }
    void power(){
        if(!canAdjust()||powerPanel!=null||isFinishing()||isDestroyed())return;
        powerPanel=new PowerPanel(this);powerPanel.show();
        powerPanel.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(18),dp(wide?1120:720)),WRAP);
        powerPanel.refresh();
    }
    void widgets(int selected){
        if(!canAdjust()||isFinishing()||isDestroyed()||widgetStudio!=null)return;
        widgetStudio=new WidgetStudio(this,selected);
        widgetStudio.show();
        int w=Math.min(getResources().getDisplayMetrics().widthPixels-dp(18),dp(1480));
        int h=Math.min(getResources().getDisplayMetrics().heightPixels-dp(16),dp(885));
        widgetStudio.getWindow().setLayout(w,h);
    }
    void customize(CustomData.Field initial){
        if(!canAdjust()||isFinishing()||isDestroyed())return;
        if(customPanel!=null&&customPanel.isShowing()){
            if(initial!=null)customPanel.include(initial);
            return;
        }
        customPanel=new CustomPanel(this);
        customPanel.show();
        customPanel.getWindow().setLayout(Math.min(getResources().getDisplayMetrics().widthPixels-dp(18),dp(wide?1120:725)),WRAP);
        if(initial!=null)customPanel.include(initial);
    }
    void readings(){
        if(!canEdit()||isFinishing()||isDestroyed()||liveSignals!=null)return;
        liveSignals=new LiveSignals(this);liveSignals.show();
        liveSignals.getWindow().setLayout(FILL,FILL);liveSignals.refresh();
    }
    void routes(){
        if(!canEdit()||isFinishing()||isDestroyed()||signalSheet!=null)return;
        signalSheet=new SignalSheet(this);signalSheet.show();
        signalSheet.getWindow().setLayout(FILL,FILL);signalSheet.refresh();
    }
    @Override void leaving(){
        if(usage!=null)usage.dismiss();
        if(signalSheet!=null)signalSheet.dismiss();
        if(liveSignals!=null)liveSignals.dismiss();
        if(widgetStudio!=null)widgetStudio.dismiss();
        if(visualPicker!=null)visualPicker.dismiss();
        if(customPanel!=null)customPanel.dismiss();
        if(powerPanel!=null)powerPanel.dismiss();
        if(layout!=null){layout.closeZoom();layout.cancel();}
        if(srv!=null){srv.rollbackLive();srv.previewDrive(0,false);}
        if(media!=null)media.leave();
        if(files!=null)files.pause();
        if(updater!=null)updater.leave();
    }
    @Override void buildPage(int id,LinearLayout body){
        if(id!=PAGE_CLIMATE)media.climateOpen=false;
        switch(id){
            case PAGE_HOME:connection(body);break;
            case PAGE_LAYOUT:layout.screen(body);break;
            case PAGE_LEARN:new LearningPage(this,body).show();break;
            case PAGE_SOUND:media.sounds(body);break;
            case PAGE_EXTERIOR:media.exterior(body);break;
            case PAGE_CLIMATE:media.climate(body);break;
            case PAGE_VEHICLE:new VehiclePage(this,body).show();break;
            case PAGE_FACTORY:factory(body);break;
            case PAGE_FILES:files.page(body);break;
            case PAGE_UPDATES:
                if(updater==null){
                    updater=new UpdatePage(this);
                    if(showing)updater.onResume();
                }
                updater.show(body);break;
            case PAGE_ABOUT:support(body);break;
        }
    }
    @Override void refresh(){
        if(isFinishing()||isDestroyed()||emergency==null)return;
        if(readCheck.running())readCheck.step(SystemClock.elapsedRealtime(),srv==null?null:srv.raw,
            srv==null?null:srv.live,srv!=null&&srv.moving(),srv!=null&&srv.parked());
        if(diagnostic!=null)diagnostic.showResult();
        displayState(srv);lockSearch(srv!=null&&srv.moving()||pref.getBoolean("driveLock",false));
        boolean output=srv!=null&&srv.active;
        emergency.setVisibility(output||srv!=null&&srv.sustained?View.VISIBLE:View.GONE);
        LayoutPage.setText(emergency,output?"停止投射":"停止后台");
        if(srv!=null&&page==PAGE_HOME&&liveSignals==null&&powerPanel==null)
            srv.previewDrive(layout.pos.demand()&Powertrain.OPTIONAL,false);
        if(signalSheet!=null)signalSheet.refresh();
        if(liveSignals!=null)liveSignals.refresh();
        if(powerPanel!=null)powerPanel.refresh();
        if(usage!=null){
            if(srv!=null&&srv.moving())usage.dismiss();else usage.refreshAvailability();
        }
        if(srv!=null&&srv.active&&!srv.trial&&!srv.liveReady(layout.displayId)){
            if(widgetStudio!=null)widgetStudio.dismiss();
            if(powerPanel!=null)powerPanel.dismiss();
            if(customPanel!=null)customPanel.dismiss();
        }
        if(srv!=null&&srv.moving()){if(diagnostic!=null)diagnostic.dismiss();if(widgetStudio!=null)widgetStudio.dismiss();if(visualPicker!=null)visualPicker.dismiss();if(customPanel!=null)customPanel.dismiss();layout.cancel();media.voice.driving();files.push.dismiss();if(updater!=null)updater.driving();}
        // A rebuilt page replaces the bindings. Stop walking the old page at that point.
        int at=0,count=bindings.size();
        while(at<count&&bindings.size()==count){
            Runnable update=bindings.get(at);update.run();
            if(bindings.size()!=count||bindings.get(at)!=update)break;
            at++;
        }
        if(showing&&dark!=shellNight())frame(page);
    }
    @Override void stopProjection(){
        if(srv!=null)srv.end("已手动停止本次投射");
    }
    @Override boolean canEdit(){
        if((srv!=null&&srv.moving())||pref.getBoolean("driveLock",false)){toast("行驶中已锁定，请停车并挂入 P 挡");return false;}
        return true;
    }
    boolean canAdjust(){
        if(!canEdit())return false;
        if(srv!=null&&srv.active&&!srv.trial&&!srv.liveReady(layout.displayId)){
            toast("实时调整需要当前副屏已连接，且车辆停稳并处于 P 挡");return false;
        }
        return true;
    }
    @Override void settingsChanged(String key){
        // A console-only preference must not revoke a confirmed external layout.
        if(key.equals("shellStyle")||key.equals("railMode")||key.equals("railMint")){
            frame(page);return;
        }
        if(srv!=null)srv.settingsChanged(key);
        if(key.equals("dusk")||key.equals("dawn"))frame(page);
        else refresh();
    }
    void sendDiagnostic(){if(diagnostic!=null)diagnostic.open();}
    void issues(){if(canEdit())local.menglong.transfer.IssueLog.show(this);}
    void copyDiagnostics(){copy("仪表输出诊断",diagnostics());}
    String diagnostics(){
        StringBuilder b=new StringBuilder("自学习仪表 · Android API ").append(Build.VERSION.SDK_INT)
          .append("\n").append(getPackageName());
        for(String p:CarRead.PERMS){
            b.append("\n").append(p).append("　");
            try{
                int protection=getPackageManager().getPermissionInfo(p,0).getProtection();
                b.append(checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED?"已授权":
                    protection==PermissionInfo.PROTECTION_DANGEROUS?"可申请":protection==PermissionInfo.PROTECTION_SIGNATURE?"系统签名权限":"未授权");
            }catch(PackageManager.NameNotFoundException|RuntimeException unknown){b.append("系统未提供");}
        }
        b.append("\n").append(DiagnosticReport.fields(this));
        if(srv!=null)b.append("\n动力读取　").append(srv.driveNote(SystemClock.elapsedRealtime()));
        b.append("\n车外音频　").append(SpeakerRoutes.summary(this));
        b.append("\n悬浮窗　").append(Settings.canDrawOverlays(this)?"已允许":"未允许");
        for(Display d:dm.getDisplays())if(d.getDisplayId()>0){
            Point p=Projector.pixels(d);b.append("\n副屏 ").append(d.getDisplayId()).append("　")
                .append(p.x).append("×").append(p.y).append(Projector.eligible(d)?" 已亮屏":" 不可用");
        }
        b.append("\n").append(srv==null?"服务未连接":srv.diagnostics());
        return b.toString();
    }
    void permissions(){
        if(!canEdit())return;
        ArrayList<String> need=new ArrayList<>();
        for(String p:CarRead.PERMS)try{
            PermissionInfo info=getPackageManager().getPermissionInfo(p,0);
            if(info.getProtection()==PermissionInfo.PROTECTION_DANGEROUS&&checkSelfPermission(p)!=0)need.add(p);
        }catch(PackageManager.NameNotFoundException|RuntimeException ignored){}
        if(!need.isEmpty())try{requestPermissions(need.toArray(new String[0]),11);return;}catch(RuntimeException ignored){}
        if(srv!=null)srv.reconnect();
    }
    void notifications(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},12);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==11&&srv!=null&&canEdit())srv.reconnect();
        if(code==12&&page==PAGE_UPDATES&&updater!=null&&!updater.busy())reload();
        if(code==13)media.voice.micResult();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(!local.menglong.transfer.IssueLog.result(this,request,result,data))files.result(request,result,data);
    }
    void launch(Intent i,String unavailable){
        if(!canEdit())return;
        try{startActivity(i);}catch(RuntimeException error){toast(unavailable);}
    }
    boolean installed(String pkg){
        try{return getPackageManager().getApplicationInfo(pkg,0).enabled;}
        catch(PackageManager.NameNotFoundException|RuntimeException bad){return false;}
    }
    void openPackage(String pkg,String label){
        Intent i=getPackageManager().getLaunchIntentForPackage(pkg);
        if(i==null){toast("未找到可打开的"+label);return;}
        launch(i,"系统未提供"+label+"入口");
    }
    void overlays(){
        if(!canEdit())return;
        launch(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())),"此车机未开放悬浮窗设置");
    }
    void switchOverlay(boolean on){
        if(!canAdjust()||!layout.canSwitchDisplay())return;
        change("overlay",on);layout.overlay=on;layout.forgetBootLayout();
        if(on&&!Settings.canDrawOverlays(this))overlays();
    }
    void connection(LinearLayout b){
        LinearLayout[] panes=columns(b,.51f);
        LinearLayout left=panes[0],right=panes[1];
        LinearLayout device=card(left);
        device.setPadding(dp(18),dp(17),dp(18),dp(13));
        LinearLayout summary=row(device);
        TextView label=line("仪表投射",21,text);label.setTypeface(Typeface.DEFAULT_BOLD);
        TextView detail=line("",14,secondary);
        TextView badge=line("",16,text);badge.setCompoundDrawables(SettingsArt.tile(this,1,50,false),null,null,null);
        add(summary,badge,dp(63),dp(53),0,0);
        LinearLayout lines=add(summary,box(true),0,WRAP,1,0);
        add(lines,label,FILL,WRAP,0,2);add(lines,detail,FILL,WRAP,0,0);
        watch(()->{
            String screen=layout.displayId<1?"未选择副屏":"屏幕 "+layout.displayId;
            String state=srv!=null&&srv.backgroundStudy?"本次行程后台学习":srv!=null&&srv.trial?"试投中":srv!=null&&srv.active?"正在投射":layout.pos.volume?"透明三数字":"透明双数字";
            LayoutPage.setText(detail,screen+"  ·  "+state);
        });
        LinearLayout controls=row(device);
        Button choose=button(controls,"选择仪表屏幕",layout::choose);highlight(choose,true);
        button(controls,"数字布局与投射",()->showPage(Console.PAGE_LAYOUT));
        LinearLayout commands=row(device);
        layout.startButton(commands,"启用仪表");
        Button stop=button(commands,"停止仪表",this::stopProjection);
        stop.setTextColor(danger);stop.setBackground(ripple(tone(0xffffeeee,0xff402025),14));
        LinearLayout source=section(left,"车辆与学习");
        button(source,"自学习 · 油耗、电耗与电池健康",()->showPage(Console.PAGE_LEARN));
        button(source,"油箱容量与校准",layout::params);
        LinearLayout performance=section(left,"运行与诊断");
        toggle(performance,"economy","轻量运行 · 适合 6 GB 车机",true);
        button(performance,"错误日志",this::issues);
        button(performance,"查看运行占用",this::showUsage);
        button(performance,"全部车辆数据（实时）",()->showPage(Console.PAGE_VEHICLE));
        button(performance,"车辆数据诊断",()->alert("独立仪表诊断",diagnostics()));
        button(performance,"复制仪表输出诊断",this::copyDiagnostics);
        info(left,"轻量模式下后台通常读 24 项，容量学习 28 项，动力投射 30 项，长坡修正 32 项。扩展试读按需另行读取。");
        status(left,()->srv==null?"等待读车服务":srv.status+(srv.notice.isEmpty()?"":"\n"+srv.notice));
        LinearLayout startup=section(right,"启动与联动");
        toggle(startup,"开机自动启动仪表",()->BootReceiver.enabled(pref),on->{
            change("boot",on);if(on)notifications();reload();
        });
        status(startup,()->BootReceiver.hint(pref));
        toggle(startup,"voltage","高压联动仪表显示",false);
        LinearLayout outputs=section(right,"窗口与权限");
        toggle(outputs,"仪表悬浮按钮",()->flag("bubble",false),on->floating("bubble",on));
        toggle(outputs,"26 款仪表兼容输出",()->flag("overlay",false),this::switchOverlay);
        button(outputs,"授予悬浮窗权限",this::overlays);
        info(right,"2023 款默认使用副屏窗口。仅在兼容输出或使用悬浮组件时需要悬浮窗权限。");
        LinearLayout appearance=section(right,"外观与布局");
        selector(appearance,"中控外观",appearanceOptions()[Math.max(0,Math.min(3,value("shellStyle",0)))],this::appearance);
        selector(appearance,"中控菜单布局",SPACING[Math.max(0,Math.min(2,value("railMode",0)))],this::navLayout);
        toggle(appearance,"railMint","中控青绿高亮配色",false);
        if(value("shellStyle",0)==3){
            schedule(appearance,"dawn","切换浅色",420);
            schedule(appearance,"dusk","切换深色",1140);
        }
        LinearLayout extra=section(right,"操作与手势");
        button(extra,"三指左滑说明",this::introduction);
        button(extra,"返回车机桌面",()->launch(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),"无法打开桌面"));
    }
    private void schedule(LinearLayout parent,String key,String title,int fallback){
        int t=value(key,fallback);
        selector(parent,title,String.format(Locale.CHINA,"%02d:%02d",t/60,t%60),()->{
            if(canEdit())new TimePickerDialog(this,(v,h,m)->{if(canEdit())change(key,h*60+m);},t/60,t%60,true).show();
        });
    }
    void floating(String key,boolean on){
        if(!canEdit())return;
        if(on&&!Settings.canDrawOverlays(this)){overlays();return;}
        change(key,on);
        if(on&&srv!=null){notifications();srv.keep();if(key.equals("hvac"))srv.dock.expand();}
        else if(srv!=null)srv.releaseIfIdle();
    }
    void factory(LinearLayout b){
        String pkg="com.gwm.engineermode";
        heading(b,"原车工程模式");
        info(b,installed(pkg)?"检测到原车工程模式应用。仅提供系统允许的公开启动入口。":"当前系统未提供长城工程模式应用。");
        Button go=button(b,"打开原车公开入口",()->{
            if(srv==null||!srv.parked()){toast("需确认零车速和 P 挡");return;}
            confirm("打开原车应用","仅供停车查看。请勿更改车辆配置或标定。","打开",()->{
                if(srv!=null&&srv.parked())openPackage(pkg,"原车工程模式");
            });
        });
        go.setEnabled(installed(pkg));if(!go.isEnabled())go.setAlpha(.55f);
        button(b,"查看只读车辆数据",()->showPage(Console.PAGE_VEHICLE));button(b,"复制仪表输出诊断",this::copyDiagnostics);
    }
    private void support(LinearLayout b){
        heading(b,"自学习仪表");
        info(b,"2023 款哈弗猛龙 · 油电自学习、剩余升数和独立透明投射。请为当前车辆选择相符的电池及油箱容量。");
        button(b,"查看学习依据与历史",()->showPage(Console.PAGE_LEARN));
        button(b,"复制本版诊断",this::copyDiagnostics);
        button(b,"返回数字布局",()->showPage(Console.PAGE_LAYOUT));
    }
    @Override public void onBackPressed(){
        if(dismissSearch())return;
        if(page==PAGE_CLIMATE&&media.climateOpen){media.climateOpen=false;showPage(Console.PAGE_CLIMATE);return;}
        super.onBackPressed();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int a=event.getActionMasked();
        if(a==MotionEvent.ACTION_DOWN){swiping=false;fingers=null;}
        if(a==MotionEvent.ACTION_POINTER_DOWN&&event.getPointerCount()==3){
            fingers=new float[]{event.getX(0),event.getX(1),event.getX(2)};
            MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);cancel.recycle();swiping=true;return true;
        }
        if(swiping){
            if(a==MotionEvent.ACTION_MOVE&&event.getPointerCount()==3&&fingers!=null&&
              fingers[0]-event.getX(0)>dp(90)&&fingers[1]-event.getX(1)>dp(90)&&fingers[2]-event.getX(2)>dp(90)){
                fingers=null;showPage(Console.PAGE_LAYOUT);if(layout.displayId<1&&canEdit())layout.choose();
            }
            if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_UP)swiping=false;
            return true;
        }
        return super.dispatchTouchEvent(event);
    }
    static final class DropIcon extends Drawable {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        DropIcon(int c,int sz){p.setColor(c);setBounds(0,0,sz,sz);}
        @Override public void draw(Canvas c){
            int w=getBounds().width();Path a=new Path();
            a.moveTo(w*.18f,w*.36f);a.lineTo(w*.82f,w*.36f);a.lineTo(w*.5f,w*.68f);a.close();c.drawPath(a,p);
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
