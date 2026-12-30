package local.menglong.duorange;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.*;

/** A user-enabled control on the center display. It is independent of projection and car polling. */
public final class TalkService extends Service implements DisplayManager.DisplayListener {
    static final String ENABLED="talkOverlayEnabled",PAGE="local.menglong.duorange.TALK";
    static final String OPEN="talk.open",CLOSE="talk.close";
    private static final String CHANNEL="talk.control";
    private static final int NOTICE=26;
    private static TalkService current;
    static boolean running(){return current!=null&&current.started;}
    static boolean microphone(Context c){
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
    }
    static boolean authorized(Context c){return Settings.canDrawOverlays(c)&&microphone(c);}
    static void enable(MainActivity a){
        if(running()||!authorized(a)||a.isFinishing()||a.isDestroyed())return;
        try{a.startForegroundService(new Intent(a,TalkService.class).setAction(OPEN));}
        catch(RuntimeException denied){
            a.pref.edit().remove(ENABLED).apply();
            a.toast("系统未允许开启喊话悬浮键，请保持应用在前台并核对权限");
        }
    }
    static void disable(Context context){
        context.getSharedPreferences(RangeService.PREF,0).edit().remove(ENABLED).apply();
        if(current!=null)current.shutdown(null);
        else context.stopService(new Intent(context,TalkService.class));
    }

    private final Handler ui=new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private VoiceHub hub;
    private WindowManager manager;
    private DisplayManager displays;
    private AppOpsManager ops;
    private LinearLayout root,shelf,bar;
    private TextView hold,quick,indicator;
    private WindowManager.LayoutParams params;
    private final TextView[] play=new TextView[VoiceBank.SLOTS];
    private boolean started,expanded,listening;
    private int width,height,version=-1,noticeMode=-1;
    private final Runnable changed=this::render;
    private final Runnable rebuild=()->{if(started){hide();refresh();}};
    private final AppOpsManager.OnOpChangedListener permissions=(op,pkg)->ui.post(()->{
        if(started&&!authorized(this))shutdown("授权已关闭，已收起喊话键");
    });
    private final BroadcastReceiver power=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent event){
            if(Intent.ACTION_SCREEN_OFF.equals(event.getAction()))hide();
            else refresh();
        }
    };
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){
        super.onCreate();prefs=getSharedPreferences(RangeService.PREF,0);hub=VoiceHub.get(this);
        displays=getSystemService(DisplayManager.class);ops=getSystemService(AppOpsManager.class);
    }
    @Override public int onStartCommand(Intent command,int flags,int id){
        if(command==null||!OPEN.equals(command.getAction())||!authorized(this)){
            shutdown(null);return START_NOT_STICKY;
        }
        if(started){refresh();return START_NOT_STICKY;}
        try{
            NotificationManager notifications=getSystemService(NotificationManager.class);
            notifications.createNotificationChannel(new NotificationChannel(CHANNEL,"车外喊话",NotificationManager.IMPORTANCE_LOW));
            Notification card=notification(0);
            if(Build.VERSION.SDK_INT>=30)startForeground(NOTICE,card,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE|ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTICE,card);
            started=true;current=this;noticeMode=0;
            hub.listen(changed);
            displays.registerDisplayListener(this,ui);
            IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_USER_PRESENT);
            if(Build.VERSION.SDK_INT>=33)registerReceiver(power,filter,Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(power,filter);
            listening=true;
            if(ops!=null){
                ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,getPackageName(),permissions);
                ops.startWatchingMode(AppOpsManager.OPSTR_RECORD_AUDIO,getPackageName(),permissions);
            }
            prefs.edit().putBoolean(ENABLED,true).apply();
            refresh();
            if(started)hub.message("喊话悬浮键已开启");
        }catch(RuntimeException denied){shutdown("系统未允许使用麦克风前台服务或悬浮窗");}
        return START_NOT_STICKY;
    }
    private Notification notification(int mode){
        int f=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,NOTICE,new Intent(this,MainActivity.class)
            .setAction(PAGE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP),f);
        PendingIntent close=PendingIntent.getService(this,NOTICE,new Intent(this,TalkService.class).setAction(CLOSE),f);
        String title=mode==1?"按住喊话中":mode==2?"正在录制常用语":mode==3?"常用语播放中":"车外喊话键已开启";
        String note=mode==1?"松开或滑出按键即停止":mode==2?"在应用中结束录音后可试听、保存":
            mode==3?"点击常用语可停止播放":"待命中，未采集麦克风声音";
        return new Notification.Builder(this,CHANNEL).setContentTitle(title).setContentText(note)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(open).addAction(new Notification.Action.Builder(
                android.R.drawable.ic_menu_close_clear_cancel,"关闭悬浮键",close).build()).build();
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable shape(int c,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(radius));bg.setColor(c);return bg;
    }
    private TextView item(LinearLayout parent,String label,int wide,int color){
        TextView v=new TextView(parent.getContext());v.setText(label);v.setTextSize(15);
        v.setTextColor(Color.WHITE);v.setTypeface(Typeface.DEFAULT_BOLD);v.setGravity(Gravity.CENTER);
        v.setBackground(shape(color,14));v.setSingleLine();v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(wide<=0?0:dp(wide),dp(48),wide<=0?1:0);
        if(parent.getChildCount()>0)layout.leftMargin=dp(4);
        parent.addView(v,layout);return v;
    }
    private void create(Context context){
        root=new LinearLayout(context);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(5),dp(5),dp(5),dp(5));root.setBackground(shape(0xf21c2029,18));
        bar=new LinearLayout(context);root.addView(bar,-1,-2);
        TextView drag=item(bar,"⠿",32,0x001c2029);drag.setTextSize(20);drag.setContentDescription("停车时拖动喊话键");
        drag.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int left,top;boolean held;
            @Override public boolean onTouch(View v,MotionEvent event){
                if(params==null||hub.live()||prefs.getBoolean("driveLock",false)){held=false;return true;}
                switch(event.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=event.getRawX();y=event.getRawY();left=params.x;top=params.y;held=true;break;
                    case MotionEvent.ACTION_MOVE:
                        if(held){params.x=left+Math.round(event.getRawX()-x);params.y=top+Math.round(event.getRawY()-y);resize();}
                        break;
                    case MotionEvent.ACTION_UP:
                        if(held)prefs.edit().putInt("talkX",params.x).putInt("talkY",params.y).apply();
                        held=false;break;
                    default:held=false;
                }
                return true;
            }
        });
        hold=item(bar,"按住喊话",0,0xff136fdf);
        new VoiceHold(hold,()->{
            if(!available())return false;
            if(hub.recording()){toast("请先结束常用语录音");return false;}
            return hub.press(this);
        },()->hub.release(this));
        quick=item(bar,"常用语",70,0xff36485e);
        quick.setFilterTouchesWhenObscured(true);
        quick.setOnClickListener(v->{
            if(!available()||hub.live())return;
            if(hub.owns(this)&&!expanded){hub.stop(this);return;}
            expanded=!expanded;render();
        });
        TextView exit=item(bar,"×",38,0xff303640);exit.setTextSize(23);exit.setContentDescription("关闭喊话悬浮键");
        exit.setOnClickListener(v->shutdown(null));
        shelf=new LinearLayout(context);shelf.setOrientation(LinearLayout.VERTICAL);
        root.addView(shelf,-1,-2);
        indicator=new TextView(context);indicator.setTextColor(0xffd2e4ff);indicator.setTextSize(13);
        indicator.setGravity(Gravity.CENTER);indicator.setMaxLines(2);indicator.setEllipsize(android.text.TextUtils.TruncateAt.END);
        indicator.setPadding(dp(4),dp(4),dp(4),dp(4));shelf.addView(indicator,-1,-2);
        for(int i=0;i<VoiceBank.SLOTS;i+=2){
            LinearLayout row=new LinearLayout(context);
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,dp(48));line.bottomMargin=dp(4);
            shelf.addView(row,line);
            for(int j=i;j<i+2;j++){
                final int id=j;
                TextView b=item(row,"",0,0xff344052);play[j]=b;
                b.setPadding(dp(6),0,dp(6),0);b.setFilterTouchesWhenObscured(true);
                b.setOnClickListener(v->{
                    if(!available()||hub.live()||hub.recording())return;
                    hub.quick(this,id);
                });
            }
        }
    }
    private boolean interactive(){
        PowerManager power=getSystemService(PowerManager.class);
        KeyguardManager guard=getSystemService(KeyguardManager.class);
        return power!=null&&power.isInteractive()&&(guard==null||!guard.isKeyguardLocked());
    }
    private boolean available(){
        return started&&root!=null&&root.isAttachedToWindow()&&interactive()&&authorized(this);
    }
    private void refresh(){
        if(!started)return;
        if(!authorized(this)){shutdown("权限已关闭，已停止喊话");return;}
        Display display=displays.getDisplay(Display.DEFAULT_DISPLAY);
        if(display==null||display.getState()!=Display.STATE_ON||!interactive()){hide();return;}
        try{
            Point size=new Point();display.getSize(size);
            if(root!=null&&width==size.x&&height==size.y)return;
            hide();width=size.x;height=size.y;
            Context c=createDisplayContext(display);
            if(Build.VERSION.SDK_INT>=30)c=c.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
            manager=c.getSystemService(WindowManager.class);
            create(c);
            params=new WindowManager.LayoutParams(Math.min(width,dp(272)),WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
            params.setTitle("自学习仪表 · 车外喊话");params.gravity=Gravity.TOP|Gravity.LEFT;
            params.x=prefs.getInt("talkX",width-params.width-dp(16));
            params.y=prefs.getInt("talkY",dp(88));
            render();resize();
            View shown=root;
            shown.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                @Override public void onViewAttachedToWindow(View v){
                    if(v.getDisplay()==null||v.getDisplay().getDisplayId()!=Display.DEFAULT_DISPLAY){
                        v.setVisibility(View.INVISIBLE);
                        ui.post(()->{if(root==v)shutdown("喊话键只能在中控显示");});
                    }
                }
                @Override public void onViewDetachedFromWindow(View v){
                    if(root==v&&started){hub.stop(TalkService.this);ui.post(()->{if(root==v)shutdown(null);});}
                }
            });
            manager.addView(root,params);
        }catch(RuntimeException denied){shutdown("车机没有允许显示喊话悬浮键");}
    }
    private void resize(){
        if(root==null||params==null)return;
        int available=height-dp(20);
        int wanted=expanded?dp(262):dp(58);
        params.x=Math.max(0,Math.min(width-params.width,params.x));
        params.y=Math.max(0,Math.min(available-wanted,params.y));
        if(root.isAttachedToWindow())try{manager.updateViewLayout(root,params);}
        catch(RuntimeException gone){shutdown("悬浮窗已关闭");}
    }
    private boolean lastOwned;
    private void render(){
        if(!started)return;
        int mode=hub.live()?1:hub.recording()?2:hub.busy()?3:0;
        if(mode!=noticeMode){
            noticeMode=mode;
            try{getSystemService(NotificationManager.class).notify(NOTICE,notification(mode));}
            catch(RuntimeException ignored){}
        }
        if(root==null)return;
        boolean owned=hub.owns(this);
        if(lastOwned&&!owned&&!hub.busy()&&!expanded&&!hub.status.equals("已停止")&&!hub.status.equals("播放结束"))
            toast(hub.status);
        lastOwned=owned;
        boolean speaking=owned&&hub.live();
        hold.setText(speaking?"松开停止":"按住喊话");
        hold.setBackground(shape(speaking?0xffca2c3d:0xff136fdf,14));
        quick.setText(expanded?"收起":owned&&!speaking?"停止":"常用语");
        boolean wasExpanded=shelf.getVisibility()==View.VISIBLE;
        shelf.setVisibility(expanded?View.VISIBLE:View.GONE);
        if(expanded){
            VoiceBank.Entry[] list=hub.entries();
            int count=0;
            for(int i=0;i<list.length;i++){
                VoiceBank.Entry entry=list[i];
                TextView b=play[i];
                b.setVisibility(entry==null?View.INVISIBLE:View.VISIBLE);
                if(entry!=null){
                    count++;boolean active=hub.playing(i);
                    b.setText(active?"停止播放":entry.title);
                    b.setBackground(shape(active?0xffc83445:0xff344052,14));
                }
            }
            for(int i=0;i<list.length;i+=2)((View)play[i].getParent()).setVisibility(
                list[i]!=null||list[i+1]!=null?View.VISIBLE:View.GONE);
            indicator.setText(count==0?"在「车辆外放」中录制常用语":hub.status);
        }
        if(wasExpanded!=expanded||version!=hub.revision){
            version=hub.revision;
            if(!expanded&&params!=null)params.y=prefs.getInt("talkY",dp(88));
            resize();
        }
    }
    private void hide(){
        LinearLayout previous=root;root=null;params=null;expanded=lastOwned=false;
        hub.stop(this);
        if(previous!=null)try{manager.removeViewImmediate(previous);}catch(RuntimeException ignored){}
        manager=null;hold=quick=indicator=null;shelf=bar=null;Arrays.fill(play,null);
    }
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    private void shutdown(String reason){
        started=false;hide();prefs.edit().remove(ENABLED).apply();
        if(current==this)current=null;
        if(reason!=null)toast(reason);
        hub.message(reason==null?"已关闭喊话悬浮键":reason);
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDisplayChanged(int id){if(id==Display.DEFAULT_DISPLAY)refresh();}
    @Override public void onDisplayAdded(int id){if(id==Display.DEFAULT_DISPLAY)refresh();}
    @Override public void onDisplayRemoved(int id){if(id==Display.DEFAULT_DISPLAY)hide();}
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);ui.removeCallbacks(rebuild);ui.post(rebuild);
    }
    @Override public void onDestroy(){
        started=false;hub.unlisten(changed);hide();ui.removeCallbacksAndMessages(null);
        if(current==this)current=null;
        if(listening)try{unregisterReceiver(power);}catch(RuntimeException ignored){}
        if(displays!=null)displays.unregisterDisplayListener(this);
        if(ops!=null)try{ops.stopWatchingMode(permissions);}catch(RuntimeException ignored){}
        super.onDestroy();
    }
}
