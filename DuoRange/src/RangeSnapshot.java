package local.menglong.duorange;

import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import static local.menglong.duorange.Console.*;

/** Read-only view of the service estimate. Never asks for an additional vehicle read. */
final class RangeSnapshot implements Runnable {
    private final MainActivity app;
    private final TextView[] distance=new TextView[2],level=new TextView[2];
    private final double[] seen={Double.NaN,Double.NaN};
    private final String[] values={"",""};
    private String liters="";
    RangeSnapshot(MainActivity a,LinearLayout body){
        app=a;
        LinearLayout row=a.add(body,a.box(false),FILL,WRAP,0,10);
        for(int i=0;i<2;i++){
            final int slot=i;
            int tint=i==0?a.tone(0xff087a4b,0xff50db96):a.tone(0xffb35603,0xffffb348);
            LinearLayout cell=a.add(row,a.box(true),0,WRAP,1,0);
            if(i>0)((LinearLayout.LayoutParams)cell.getLayoutParams()).leftMargin=a.dp(a.narrow?10:18);
            cell.setBackground(a.ripple(a.surface,18));
            int pad=a.dp(a.narrow?12:18);cell.setPadding(pad,a.dp(14),pad,a.dp(14));
            TextView title=a.add(cell,a.line(i==0?"纯电续航":"燃油续航",16,a.text),FILL,WRAP,0,6);
            title.setCompoundDrawablePadding(a.dp(6));title.setGravity(Gravity.CENTER_VERTICAL);
            title.setCompoundDrawables(null,null,a.mark(SettingsArt.Mark.CHEVRON,17,a.muted),null);
            TextView amount=a.line("— km",a.compact?23:a.narrow?27:34,tint);
            amount.setTypeface(Typeface.DEFAULT_BOLD);distance[i]=a.add(cell,amount,FILL,WRAP,0,3);
            level[i]=a.add(cell,a.line(i==0?"动力电量　—":"剩余油量　—",a.narrow?14:15,a.secondary),FILL,WRAP,0,0);
            level[i].setTag(i==0?"level-electric":"level-fuel");
            cell.setOnClickListener(v->{if(a.canEdit())a.layout.insight();});
            amount.setTag(slot==0?"range-electric":"range-fuel");
        }
        a.watch(this);
    }
    @Override public void run(){
        RangeService service=app.srv;
        Engine.Frame f=service==null?null:service.raw;
        if(f!=null&&!f.fresh(SystemClock.elapsedRealtime()))f=null;
        Engine.Pair pair=f==null?Engine.NONE:service.live;
        for(int i=0;i<2;i++){
            String km=i==0?pair.e:pair.g;
            if(!values[i].equals(km)){
                values[i]=km;
                distance[i].setText((km.isEmpty()?"—":km)+" km");
            }
            double v=f==null?Double.NaN:i==0?f.soc:f.tank;
            if(Double.compare(seen[i],v)==0&&(i==0||liters.equals(pair.liters)))continue;
            if(i==1)liters=pair.liters;
            seen[i]=v;
            level[i].setText((i==0?"动力电量　":"剩余油量　")+(Double.isFinite(v)?Signal.number(v)+"%":"—")+(i==1&&!liters.isEmpty()?" · 约 "+liters:""));
        }
    }
}
