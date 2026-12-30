package local.menglong.duorange;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

/** Two separate optional touch windows, exclusively on the center display. */
final class Dock {
    static final String[] TIMES={"8 秒","5 秒","10 秒","15 秒","30 秒","60 秒","常驻"};
    static final int[] SECONDS={8,5,10,15,30,60,0};
    static final String[] THEMES={"跟随中控外观","日间","夜间"};
    static final String[] ANIMS={"淡入","滑入","无动画"};
    static final String[] LINES={"单排","双排"};
    static final String HOME="local.menglong.duorange.CONTROL",SCREEN="local.menglong.duorange.SCREEN";
    private final RangeService service;
    private final SharedPreferences pref;
    private final Part shortcut,strip;
    private boolean enabled=true,collapsed,climateOn;
    private long expires;
    private int timer=-1;
    Dock(RangeService owner){
        service=owner;pref=owner.pref;
        shortcut=new Part(false);strip=new Part(true);
    }
    private int dp(int n){return Math.round(n*service.getResources().getDisplayMetrics().density);}
    private int duration(){return SECONDS[Math.max(0,Math.min(SECONDS.length-1,pref.getInt("dockTime",0)))];}
    private void delay(){
        timer=duration();
        expires=timer==0?0:SystemClock.elapsedRealtime()+timer*1000L;
    }
    private void hideBoth(){shortcut.hide();strip.hide();}
    void setEnabled(boolean on){
        enabled=on;
        if(!on){hideBoth();climateOn=false;collapsed=false;}
    }
    void expand(){
        if(service.moving())return;
        enabled=true;climateOn=true;collapsed=false;delay();refresh();
    }
    void collapse(){
        if(collapsed)return;
        collapsed=true;expires=0;refresh();
    }
    void resetPosition(){
        if(service.moving())return;
        SharedPreferences.Editor edit=pref.edit();
        for(String key:new String[]{"dockX","dockY","bubbleX","bubbleY","dotX","dotY"})edit.remove(key);
        edit.apply();hideBoth();refresh();
    }
    String status(){
        return "中控圆钮 "+(shortcut.ready()?"显示中":"已隐藏")+"　·　空调条 "+
            (!strip.ready()?"已隐藏":collapsed?"小圆点":"已展开");
    }
    View button(){return shortcut.view;}
    View bar(){return strip.view;}
    boolean minimized(){return collapsed;}
    void refresh(){
        boolean climate=pref.getBoolean("hvac",false),button=pref.getBoolean("bubble",false);
        // canDrawOverlays crosses into the system service on Android 11.
        // If neither dock window is requested, close any leftovers locally.
        if(!enabled||(!button&&!climate)||!Settings.canDrawOverlays(service)){
            climateOn=false;hideBoth();return;
        }
        if(climate!=climateOn){climateOn=climate;collapsed=false;delay();}
        if(timer!=duration()&&!collapsed)delay();
        if(service.moving()){
            hideBoth();if(climate)collapsed=true;
            return;
        }
        if(button)shortcut.show(false);else shortcut.hide();
        if(climate&&!collapsed&&!strip.drag&&expires>0&&SystemClock.elapsedRealtime()>=expires)collapsed=true;
        if(climate&&(!collapsed||pref.getBoolean("dockDot",true)))strip.show(collapsed);else strip.hide();
    }
    private void open(boolean screen){
        if(service.moving())return;
        Intent launch=new Intent(service,MainActivity.class).setAction(screen?SCREEN:HOME);
        try{service.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));}
        catch(RuntimeException denied){toast("系统限制打开仪表设置");}
    }
    private void original(){
        if(service.moving())return;
        try{
            Intent launch=service.getPackageManager().getLaunchIntentForPackage("com.gwm.app.hvac");
            if(launch!=null){service.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
        }catch(RuntimeException denied){/* The original climate app may not expose a launcher. */}
        toast("当前系统未开放原车空调入口");
    }
    private void toast(String word){Toast.makeText(service,word,Toast.LENGTH_SHORT).show();}
    private final class Part {
        private final boolean climate;
        private WindowManager manager;
        private WindowManager.LayoutParams layout;
        private View view;
        private boolean mini,drag,down;
        private int x0,y0,drawW,drawH,ink=-1;
        private float touchX,touchY;
        private long begin,retry;
        private final Point displaySize=new Point();
        Part(boolean isClimate){climate=isClimate;}
        boolean ready(){
            return view!=null&&view.isAttachedToWindow()&&view.getDisplay()!=null&&
                view.getDisplay().getDisplayId()==Display.DEFAULT_DISPLAY;
        }
        void hide(){
            View old=view;view=null;down=drag=false;ink=-1;
            if(old!=null)try{old.animate().cancel();old.setVisibility(View.GONE);manager.removeViewImmediate(old);}
            catch(RuntimeException ignored){}
            layout=null;manager=null;
        }
        private String prefix(){return !climate?"bubble":mini?"dot":"dock";}
        private void move(int x,int y){
            layout.x=Math.max(0,Math.min(x,displaySize.x-layout.width));
            layout.y=Math.max(0,Math.min(y,displaySize.y-layout.height));
        }
        private void store(){
            pref.edit().putInt(prefix()+"X",layout.x).putInt(prefix()+"Y",layout.y).apply();
        }
        private void update(){
            if(view==null)return;
            try{manager.updateViewLayout(view,layout);}
            catch(RuntimeException lost){hide();retry=SystemClock.elapsedRealtime()+5000;}
        }
        private void click(float x){
            if(service.moving())return;
            if(!climate){
                if(service.active||service.waitingForScreen())service.stopFromBubble();
                else open(true);
            }else if(mini)expand();
            else if(x>layout.width-dp(42)||!pref.getBoolean("dockHvac",true))collapse();
            else{collapse();original();}
        }
        private void hold(){
            if(service.moving())return;
            if(!climate){open(false);return;}
            boolean locked=!pref.getBoolean("dockLock",false);
            pref.edit().putBoolean("dockLock",locked).apply();
            toast(locked?"空调条位置已锁定":"空调条位置可拖动");
            delay();refresh();service.changed();
        }
        private boolean touch(View target,MotionEvent e){
            if(service.moving()||target!=view||layout==null)return true;
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_OUTSIDE){
                if(climate&&!mini&&pref.getBoolean("dockOutside",true))collapse();
                return false;
            }
            if(action==MotionEvent.ACTION_DOWN){
                down=true;drag=false;begin=e.getEventTime();touchX=e.getRawX();touchY=e.getRawY();
                x0=layout.x;y0=layout.y;if(climate&&!mini)delay();
                return true;
            }
            if(!down)return true;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
                down=drag=false;move(x0,y0);update();return true;
            }
            float dx=e.getRawX()-touchX,dy=e.getRawY()-touchY;
            if(Math.hypot(dx,dy)>=dp(6))drag=true;
            if(drag&&(!climate||!pref.getBoolean("dockLock",false))){
                move(x0+Math.round(dx),y0+Math.round(dy));update();if(view==null)return true;
            }
            if(action==MotionEvent.ACTION_UP){
                down=false;
                if(drag){store();drag=false;if(climate&&!mini)delay();}
                else if(e.getEventTime()-begin>=ViewConfiguration.getLongPressTimeout())target.performLongClick();
                else if(climate&&!mini)click(e.getX());
                else target.performClick();
            }
            return true;
        }
        private void animate(View v){
            int mode=pref.getInt("dockAnim",0);
            if(!climate||mini||mode==2)return;
            int speed=Math.max(40,Math.min(200,pref.getInt("dockSpeed",100)));
            v.setAlpha(0);
            if(mode==1)v.setTranslationY(dp(12));
            v.animate().alpha(1f).translationY(0f).setDuration(21000/speed).start();
        }
        private void colour(){
            TextView b=(TextView)view;
            int mode=service.calibrating?3:service.trial?2:service.active?1:0;
            if(ink==mode)return;
            ink=mode;String label=new String[]{"关","开","试","调"}[mode];
            b.setText("仪表\n"+label);b.setTextSize(12);b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextColor(0xffedfffb);b.setGravity(Gravity.CENTER);
            b.setContentDescription(mode==0?"仪表关闭，点按进入选屏与确认，长按返回设置":"点按停止仪表，长按返回设置");
            GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);
            bg.setColor(mode==0?0xe233474d:0xf0006e59);bg.setStroke(dp(1),mode==0?0xff8eb2b6:0xff82f0cb);
            b.setBackground(bg);
        }
        void show(boolean asDot){
            long now=SystemClock.elapsedRealtime();
            if(retry>now)return;
            try{
                Display display=service.dm.getDisplay(Display.DEFAULT_DISPLAY);
                if(display==null||!display.isValid()||display.getState()!=Display.STATE_ON){hide();return;}
                display.getSize(displaySize);
                if(view!=null&&(mini!=asDot||drawW!=displaySize.x||drawH!=displaySize.y))hide();
                boolean add=view==null;
                if(add){
                    mini=asDot;drawW=displaySize.x;drawH=displaySize.y;
                    Context c=service.createDisplayContext(display);
                    if(Build.VERSION.SDK_INT>=30)c=c.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
                    manager=c.getSystemService(WindowManager.class);
                    view=climate?new ClimateBar(c,pref):new TextView(c);
                    view.setVisibility(View.INVISIBLE);
                    view.setOnClickListener(v->{if(v==view&&layout!=null)click(0);});
                    view.setOnLongClickListener(v->{if(v==view)hold();return true;});
                    view.setOnTouchListener(this::touch);
                    layout=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                        PixelFormat.TRANSLUCENT);
                    layout.gravity=Gravity.TOP|Gravity.LEFT;
                }
                int width,height;
                if(climate){
                    ClimateBar bar=(ClimateBar)view;
                    Engine.Frame f=service.raw;
                    bar.refresh(f!=null&&f.fresh(now)?f:null,service.cabin(),mini);
                    width=bar.widthPx(displaySize.x);height=bar.heightPx();
                }else{colour();width=height=dp(54);}
                int flag=WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
                int before=layout.flags;
                if(climate&&!mini&&pref.getBoolean("dockOutside",true))layout.flags|=flag;
                else layout.flags&=~flag;
                if(add||width!=layout.width||height!=layout.height||layout.flags!=before){
                    layout.width=width;layout.height=height;
                    int x=climate&&!mini?(displaySize.x-width)/2:displaySize.x-width-dp(14);
                    int y=!climate?(displaySize.y-height)/2:mini?displaySize.y-height-dp(36):displaySize.y-height-dp(112);
                    move(pref.getInt(prefix()+"X",x),pref.getInt(prefix()+"Y",y));
                    if(!add){update();return;}
                    View pending=view;
                    pending.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                        @Override public void onViewAttachedToWindow(View item){
                            item.removeOnAttachStateChangeListener(this);
                            if(item!=view)return;
                            if(ready()){item.setVisibility(View.VISIBLE);animate(item);}
                            else service.ui.post(()->{if(item==view)hide();});
                        }
                        @Override public void onViewDetachedFromWindow(View item){}
                    });
                    manager.addView(view,layout);
                    service.ui.postDelayed(()->{if(view==pending&&!ready())hide();},1200);
                }
            }catch(RuntimeException denied){hide();retry=now+5000;}
        }
    }
}
