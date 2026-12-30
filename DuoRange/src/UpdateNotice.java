package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;

/** A reminder never starts an install. The car screen can stay on the launcher. */
public final class UpdateNotice extends BroadcastReceiver {
    static final String PAGE="local.menglong.duorange.CHECK_RELEASE";
    private static final String LATER=PAGE+".LATER",SKIP=PAGE+".SKIP",CHANNEL="qh.releases";
    static final int NOTICE=44902;
    private static WeakReference<MainActivity> foreground=new WeakReference<>(null);
    private static WeakReference<RangeService> vehicle=new WeakReference<>(null);
    private static UpdateRelease pending;
    private static Dialog prompt;
    private static boolean overlay,posted,offeredOverlay;
    private static Handler ui;
    private static Handler ui(){if(ui==null)ui=new Handler(Looper.getMainLooper());return ui;}
    private static final Runnable timeout=()->{
        if(overlay&&prompt!=null){hide();refresh();}
    };

    static void resume(MainActivity a){
        foreground=new WeakReference<>(a);
        if(overlay)hide();
        UpdateJob.schedule(a,false);
        if(pending==null&&UpdateJob.prefs(a).getBoolean(UpdateJob.PENDING,false)){
            try{
                UpdateRelease r=UpdateJob.known(a,UpdateRelease.installed(a));
                if(r!=null&&UpdateJob.enabled(a.pref)&&r.code>a.pref.getLong(UpdateJob.SKIP,0))pending=r;
            }catch(Exception ignore){}
        }
        if(pending!=null)ui().post(UpdateNotice::refresh);
    }
    static void pause(MainActivity a){
        if(foreground.get()!=a)return;
        foreground.clear();
        if(!overlay)hide();
        if(pending!=null)ui().post(UpdateNotice::refresh);
    }
    static void bind(RangeService s){vehicle=new WeakReference<>(s);}
    static void unbind(RangeService s){
        if(vehicle.get()!=s)return;
        vehicle.clear();
        if(overlay)hide();
        if(pending!=null)notifyUser(s);
    }
    static void deliver(Context c,UpdateRelease r){
        pending=r;
        if(foreground.get()==null&&vehicle.get()==null)notifyUser(c);
        else refresh();
    }
    static void refresh(){
        if(pending==null)return;
        RangeService s=vehicle.get();
        MainActivity a=foreground.get();
        if(s!=null&&s.moving()||a!=null&&a.pref.getBoolean("driveLock",false)){
            hide();return;
        }
        if(prompt!=null){
            if(overlay&&(s==null||!s.parked()))hide();
            else return;
        }
        if(a!=null&&!a.isFinishing()&&!a.isDestroyed()){
            if(a.page==Console.PAGE_UPDATES&&a.updater!=null){
                if(a.updater.suggest(pending))answered(a,pending.code,false);
                return;
            }
            if(!a.hasWindowFocus()||!a.pref.contains("gestureHint"))return;
            if((a.page==Console.PAGE_LAYOUT||a.page==Console.PAGE_HOME)&&
                (s==null||s.parked()||s.raw==null&&!s.active&&!s.waitingForScreen())&&
                (s==null||!s.liveDraft()&&!s.trial)){
                if(pop(a,false))return;
            }
            notifyUser(a);return;
        }
        if(s!=null){
            if(!offeredOverlay&&s.parked()&&s.sustained){
                offeredOverlay=true;
                if(Settings.canDrawOverlays(s)&&pop(s,true))return;
            }
            notifyUser(s);
        }
    }
    private static void hide(){
        if(ui!=null)ui.removeCallbacks(timeout);
        Dialog d=prompt;prompt=null;overlay=false;
        if(d!=null)try{d.dismiss();}catch(RuntimeException ignored){}
    }
    static void clear(Context c){
        pending=null;hide();posted=offeredOverlay=false;
        try{c.getSystemService(NotificationManager.class).cancel(NOTICE);}catch(RuntimeException ignored){}
    }
    static void answered(Context c,long code,boolean skip){
        SharedPreferences p=UpdateJob.prefs(c);
        if(code<=0||!p.getBoolean(UpdateJob.PENDING,false))return;
        try{
            if(UpdateJob.parse(c,p.getString(UpdateJob.KNOWN,"")).code!=code)return;
        }catch(Exception stale){return;}
        SharedPreferences.Editor e=p.edit().putBoolean(UpdateJob.PENDING,false);
        if(skip)e.putLong(UpdateJob.SKIP,code);
        e.apply();clear(c);
    }
    @Override public void onReceive(Context c,Intent i){
        if(i==null||!LATER.equals(i.getAction())&&!SKIP.equals(i.getAction()))return;
        answered(c,i.getLongExtra("code",0),SKIP.equals(i.getAction()));
    }
    private static Intent view(Context c){
        return new Intent(c,MainActivity.class).setAction(PAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }
    private static PendingIntent decision(Context c,String action,long code){
        return PendingIntent.getBroadcast(c,(int)code,new Intent(c,UpdateNotice.class)
            .setAction(action).putExtra("code",code),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    static boolean noticesAllowed(Context c){
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            NotificationChannel channel=nm.getNotificationChannel(CHANNEL);
            return nm.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
        }catch(RuntimeException ignored){return false;}
    }
    private static void notifyUser(Context c){
        if(posted||pending==null)return;
        posted=true;
        if(!noticesAllowed(c)||UpdateJob.prefs(c).getBoolean("driveLock",false))return;
        try{
            NotificationManager manager=c.getSystemService(NotificationManager.class);
            NotificationChannel channel=new NotificationChannel(CHANNEL,"仪表版本更新",NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("仅在有新正式版时提醒，不自动下载");
            manager.createNotificationChannel(channel);
            PendingIntent page=PendingIntent.getActivity(c,NOTICE,view(c),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            PendingIntent later=decision(c,LATER,pending.code),skip=decision(c,SKIP,pending.code);
            Notification note=new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("自学习仪表 · 发现新版本 "+pending.name)
                .setContentText("停车后查看更新 · "+pending.sizeText()+" · 由你决定是否下载")
                .setCategory(Notification.CATEGORY_RECOMMENDATION).setOnlyAlertOnce(true)
                .setContentIntent(page).setDeleteIntent(later).setAutoCancel(true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"查看更新",page).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"下次开机",later).build())
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"跳过此版",skip).build())
                .build();
            manager.notify(NOTICE,note);
        }catch(RuntimeException ignored){/* Retain for next foreground visit. */}
    }
    private static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    private static GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radius);return g;
    }
    private static TextView line(LinearLayout parent,String msg,int size,int color,boolean bold){
        TextView t=new TextView(parent.getContext());t.setText(msg);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private static void action(LinearLayout row,String title,boolean primary,boolean dark,Runnable run){
        Context c=row.getContext();
        Button b=new Button(c);b.setText(title);b.setTextSize(15);b.setAllCaps(false);b.setMinWidth(0);
        b.setPadding(0,0,0,0);b.setSingleLine(true);
        b.setTextColor(primary?Color.WHITE:dark?0xff79baff:0xff0064c9);
        b.setBackground(shape(primary?0xff066eda:dark?0xff263345:0xffe8f2ff,dp(c,12)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,49),1);
        if(row.getChildCount()>0)lp.leftMargin=dp(c,7);
        b.setOnClickListener(v->run.run());row.addView(b,lp);
    }
    private static boolean pop(Context c,boolean floating){
        final UpdateRelease r=pending;
        if(r==null)return false;
        try{
            Dialog d=new Dialog(c,android.R.style.Theme_Material_Dialog_NoActionBar);
            Window w=d.getWindow();
            if(w==null||c.getSystemService(WindowManager.class).getDefaultDisplay().getDisplayId()!=Display.DEFAULT_DISPLAY)return false;
            boolean dark=Appearance.night(c,UpdateJob.prefs(c));
            int ink=dark?0xfff4f6fc:0xff142030,muted=dark?0xffb9c3d3:0xff536276;
            LinearLayout box=new LinearLayout(c);box.setOrientation(LinearLayout.VERTICAL);
            int pad=dp(c,18);box.setPadding(pad,pad,pad,pad);
            box.setBackground(shape(dark?0xff1b1d23:0xffffffff,dp(c,22)));
            line(box,"自学习仪表    ·    GitHub 正式版    ·    "+r.sizeText(),14,dark?0xff78bcff:0xff0068cc,true);
            TextView title=line(box,"发现新版本 "+r.name,23,ink,true);
            title.setPadding(0,dp(c,4),0,dp(c,6));
            TextView notes=line(box,r.notes.isEmpty()?"查看更新后再决定是否下载。":r.notes,16,muted,false);
            notes.setMaxLines(floating?2:4);notes.setEllipsize(android.text.TextUtils.TruncateAt.END);
            notes.setPadding(0,0,0,dp(c,15));
            LinearLayout row=new LinearLayout(c);box.addView(row,new LinearLayout.LayoutParams(-1,-2));
            action(row,"跳过此版",false,dark,()->answered(c,r.code,true));
            action(row,"下次开机",false,dark,()->answered(c,r.code,false));
            action(row,"查看更新",true,dark,()->{
                if(pending!=r)return;
                RangeService current=vehicle.get();
                if(current!=null&&current.moving()){hide();return;}
                if(c instanceof MainActivity){
                    MainActivity a=(MainActivity)c;
                    if(!a.canEdit())return;
                    hide();a.showPage(Console.PAGE_UPDATES);
                    if(a.updater!=null)a.updater.suggest(r);
                    answered(a,r.code,false);
                }else{
                    hide();
                    try{c.startActivity(view(c));}catch(RuntimeException refused){notifyUser(c);}
                }
            });
            d.setContentView(box);
            d.setOnCancelListener(ignored->answered(c,r.code,false));
            w.setBackgroundDrawableResource(android.R.color.transparent);
            if(floating){
                w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                w.setFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            }
            d.setCanceledOnTouchOutside(!floating);
            d.show();prompt=d;overlay=floating;
            int width=c.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(width-dp(c,18),dp(c,520)),WindowManager.LayoutParams.WRAP_CONTENT);
            if(floating)ui().postDelayed(timeout,18000L);
            if(posted)c.getSystemService(NotificationManager.class).cancel(NOTICE);
            posted=false;
            return true;
        }catch(RuntimeException unsupported){hide();return false;}
    }
}
