package local.menglong.duorange;

import android.view.*;
import java.util.function.BooleanSupplier;

/** The gesture, not the activity's drive state or a toggle, owns microphone lifetime. */
final class VoiceHold implements View.OnTouchListener,View.OnAttachStateChangeListener {
    private final BooleanSupplier down;
    private final Runnable up;
    private int pointer=-1;
    VoiceHold(View view,BooleanSupplier down,Runnable up){
        this.down=down;this.up=up;
        view.setOnTouchListener(this);view.addOnAttachStateChangeListener(this);
        view.setContentDescription("按住向车外喊话，松开或滑出停止");
    }
    private void release(View view){
        if(pointer==-1)return;
        pointer=-1;view.setPressed(false);up.run();
        if(view.getParent()!=null)view.getParent().requestDisallowInterceptTouchEvent(false);
    }
    @Override public boolean onTouch(View view,MotionEvent event){
        int action=event.getActionMasked();
        // Consume the cancellation ourselves even if obscured after a valid DOWN.
        if((event.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0||event.getPointerCount()!=1){
            release(view);return true;
        }
        if(action==MotionEvent.ACTION_DOWN){
            release(view);
            if(view.isEnabled()&&down.getAsBoolean()){
                pointer=event.getPointerId(0);view.setPressed(true);
                if(view.getParent()!=null)view.getParent().requestDisallowInterceptTouchEvent(true);
            }
        }else if(action!=MotionEvent.ACTION_MOVE||event.getPointerId(0)!=pointer||
            event.getX()<0||event.getY()<0||event.getX()>=view.getWidth()||event.getY()>=view.getHeight()){
            release(view);
        }
        return true;
    }
    @Override public void onViewAttachedToWindow(View view){}
    @Override public void onViewDetachedFromWindow(View view){release(view);}
}
