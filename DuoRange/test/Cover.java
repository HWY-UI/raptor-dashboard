package local.menglong.duorange;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

/** Test-only foreground activity. Covers the head unit so its control UI unbinds. */
public final class Cover extends Activity {
    static volatile Cover current;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);current=this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TextView t=new TextView(this);
        t.setText("模拟中控的其他应用\n\n仪表后台稳定性测试中");
        t.setGravity(Gravity.CENTER);t.setTextSize(26);
        setContentView(t);
    }
    @Override protected void onDestroy(){
        if(current==this)current=null;
        super.onDestroy();
    }
}
