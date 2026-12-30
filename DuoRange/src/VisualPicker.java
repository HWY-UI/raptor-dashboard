package local.menglong.duorange;

import android.app.Dialog;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;
import static local.menglong.duorange.Console.*;

/** Native previews are rendered on demand. No screenshots or image decoding in the sampling path. */
final class VisualPicker extends Dialog {
    static final String[] LAYOUT={"右侧竖列","左侧竖列","左右分栏","底部横排"};
    final Console a;
    final Positions[] previews;
    final LinearLayout[] cards;
    private final TextView[] checks;
    private final Button confirm;
    private final boolean guides;
    int chosen;
    VisualPicker(Console host,String title,String[] names,int initial,Positions layout,IntConsumer apply){
        super(host,android.R.style.Theme_Material_Dialog_NoActionBar);
        a=host;chosen=initial;guides="选择对位底图".equals(title)&&a instanceof MainActivity;
        cards=new LinearLayout[names.length];checks=new TextView[names.length];
        previews=layout==null?null:new Positions[names.length];
        int width=a.getResources().getConfiguration().screenWidthDp;
        int pad=a.dp(width<560?12:20);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        LinearLayout root=a.box(true);root.setBackground(a.shape(a.panel,26));
        root.setPadding(pad,pad,pad,pad);
        LinearLayout bar=a.row(root);
        a.add(bar,a.action("取消",0,a.accent,this::dismiss),WRAP,a.dp(46),0,0);
        TextView heading=a.add(bar,a.line(title,width<560?16:21,a.text),0,WRAP,1,0);
        heading.setGravity(Gravity.CENTER);heading.setTypeface(Typeface.DEFAULT_BOLD);
        confirm=a.add(bar,a.action("应用",a.selected,Color.WHITE,()->{
            if(chosen<0||!a.canEdit()||previews!=null&&previews[chosen]==null)return;
            dismiss();apply.accept(chosen);
        }),WRAP,a.dp(46),0,0);
        ScrollView scroll=a.add(root,new ScrollView(a),FILL,WRAP,0,0);
        LinearLayout body=a.box(true);scroll.addView(body);
        boolean appearance=layout==null&&names.length==4;
        if(guides)a.info(body,"底图只在中控显示。示意位置供参考，实车请用仪表照片对齐四角。");
        if(layout!=null)a.info(body,"预览使用示例数值，深色底仅用于对比。应用后只改变已选读数的位置和字号，仪表背景保持透明。");
        int columns=width<590?1:names.length==3&&width>=960?3:2;
        LinearLayout row=null;
        for(int i=0;i<names.length;i++){
            if(i%columns==0)row=a.row(body);
            if(layout!=null)previews[i]=layout.template(i);
            final int index=i;
            boolean available=layout==null||previews[i]!=null;
            LinearLayout card=cards[i]=a.add(row,a.box(true),0,WRAP,1,5);
            if(i%columns!=0)((LinearLayout.LayoutParams)card.getLayoutParams()).leftMargin=a.dp(12);
            int inner=a.dp(9);card.setPadding(inner,inner,inner,inner);
            card.setTag("visual-choice-"+i);card.setContentDescription(names[i]);card.setFocusable(true);
            card.setEnabled(available);card.setAlpha(available?1f:.4f);
            Picture preview=a.add(card,new Picture(i,appearance),FILL,WRAP,0,6);
            preview.setContentDescription(names[i]+"预览图");
            preview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout caption=a.add(card,a.box(false),FILL,WRAP,0,0);
            TextView name=a.add(caption,a.line(available?names[i]:"空位不足",17,a.text),0,WRAP,1,0);
            name.setPadding(a.dp(8),0,0,0);
            checks[i]=a.add(caption,a.line("✓",18,Color.WHITE),a.dp(28),a.dp(28),0,0);
            checks[i].setGravity(Gravity.CENTER);checks[i].setTypeface(Typeface.DEFAULT_BOLD);
            card.setOnClickListener(v->{if(available&&a.canEdit()){chosen=index;redraw();}});
        }
        if(names.length%columns!=0)a.add(row,new View(a),0,1,1,0);
        redraw();setContentView(root);
        setOnDismissListener(d->{if(a.visualPicker==this)a.visualPicker=null;});
    }
    private void redraw(){
        for(int i=0;i<cards.length;i++){
            boolean checked=chosen==i;
            GradientDrawable outline=a.shape(a.surface,19);
            outline.setStroke(a.dp(checked?3:1),checked?a.selected:a.separator);
            cards[i].setBackground(outline);cards[i].setSelected(checked);
            checks[i].setText(checked?"✓":"");checks[i].setBackground(a.shape(checked?a.selected:a.searchBg,14));
        }
        boolean enabled=chosen>=0&&(previews==null||previews[chosen]!=null);
        confirm.setEnabled(enabled);confirm.setAlpha(enabled?1:.45f);
    }
    private final class Picture extends View {
        final int which;
        final boolean appearance;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Engine.Pair sample;
        private final WidgetPainter widgets=new WidgetPainter();
        Picture(int i,boolean look){
            super(a);which=i;appearance=look;
            sample=previews!=null&&previews[i]!=null?Projector.placeholders(previews[i],true):null;
            setBackground(a.shape(previews==null?a.base:0xff101a28,13));setClipToOutline(true);
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            setMeasuredDimension(width,Math.max(a.dp(104),Math.min(a.dp(200),Math.round(width*(previews==null?.47f:.385f)))));
        }
        @Override protected void onDraw(Canvas c){
            if(guides){
                Editor.Guide guide=((MainActivity)a).layout.guide(which);
                float width=Math.min(getWidth(),getHeight()*1280/480f);
                float height=width*480/1280;
                float x=(getWidth()-width)*.5f,y=(getHeight()-height)*.5f;
                c.drawColor(0xff071017);
                if(guide!=null)guide.draw(c,new RectF(x,y,x+width,y+height));
                else if(which==3){
                    p.setColor(0xffaad5ff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);
                    c.drawRoundRect(x+width*.33f,y+height*.15f,x+width*.67f,y+height*.85f,13,13,p);
                    c.drawLine(getWidth()*.5f,getHeight()*.33f,getWidth()*.5f,getHeight()*.67f,p);
                    c.drawLine(getWidth()*.5f-height*.17f,getHeight()*.5f,getWidth()*.5f+height*.17f,getHeight()*.5f,p);
                    p.setStyle(Paint.Style.FILL);
                }else{
                    p.setColor(0xff294259);
                    for(int line=1;line<8;line++)c.drawLine(x+line*width/8f,y,x+line*width/8f,y+height,p);
                    for(int line=1;line<4;line++)c.drawLine(x,y+line*height/4f,x+width,y+line*height/4f,p);
                }
                return;
            }
            if(previews!=null){
                Positions l=previews[which];if(l==null)return;
                float scale=Math.min(getWidth()/(float)l.w,getHeight()/(float)l.h);
                int save=c.save();c.translate((getWidth()-l.w*scale)*.5f,(getHeight()-l.h*scale)*.5f);
                c.scale(scale,scale);
                for(int i=0;i<l.end();i++)if(l.shown(i)){
                    int opacity=Projector.opacity(a.pref,i);
                    if(l.look[i]!=0){
                        int layer=opacity<100?c.saveLayerAlpha(l.left(i),l.top(i),l.right(i),l.bottom(i),Math.round(opacity*2.55f)):-1;
                        widgets.draw(c,new WidgetLook.Content(l,i,WidgetLook.example(l,i),sample.level(i),l.look[i]),
                            l.x[i]*l.w,l.y[i]*l.h,l.s[i]*l.h);
                        if(layer>=0)c.restoreToCount(layer);
                    }else Projector.paintDigit(c,p,sample.value(i),i,l.x[i]*l.w,l.y[i]*l.h,l.s[i]*l.h,opacity);
                }
                c.restoreToCount(save);return;
            }
            int save=c.save();c.scale(getWidth()/420f,getHeight()/191f);
            boolean mix=appearance&&(which==0||which==3);
            if(mix){
                console(c,false,0);
                int corner=c.save();
                Path side=new Path();side.moveTo(250,0);side.lineTo(420,0);side.lineTo(420,191);side.lineTo(166,191);side.close();
                c.clipPath(side);console(c,true,0);c.restoreToCount(corner);
                if(which==3)badge(c);
            }else console(c,appearance?which==2:a.dark,appearance?0:which);
            c.restoreToCount(save);
        }
        void rect(Canvas c,float x,float y,float w,float h,float r,int ink){
            p.setColor(ink);c.drawRoundRect(x,y,x+w,y+h,r,r,p);
        }
        void line(Canvas c,String t,float x,float y,int size,int ink,boolean bold){
            p.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);p.setTextSize(size);p.setColor(ink);c.drawText(t,x,y,p);
        }
        void console(Canvas c,boolean dark,int spacing){
            int bg=dark?0xff09090b:0xfff2f2f7,card=dark?0xff202023:0xffffffff;
            int ink=dark?0xfffafafa:0xff19191c,sub=dark?0xffc6c6cc:0xff686872;
            c.drawColor(bg);rect(c,0,0,144,191,0,dark?0xff161618:0xfffbfbfd);
            line(c,"自学习仪表",10,21,14,ink,true);
            rect(c,9,30,125,13,6,dark?0xff2b2b30:0xffe8e8ed);
            int dy=spacing==1?21:spacing==2?38:28;
            for(int i=0;i<7;i++){
                float y=49+i*dy;
                if(i==1)rect(c,6,y,132,dy-2,7,a.selected);
                int s=spacing==1?12:spacing==2?20:16;
                rect(c,13,y+(dy-s)*.5f-1,s,s,4,i==1?Color.WHITE:i%2==0?0xff34c759:0xfffc6a4e);
                line(c,Console.MENU[i],21+s,y+dy*.5f+3,spacing==2?14:11,i==1?Color.WHITE:ink,false);
            }
            line(c,"仪表与屏幕",159,24,16,ink,true);
            rect(c,158,35,248,88,11,0xff122334);
            line(c,"388",189,93,19,Projector.FUEL,true);line(c,"33.0 L",185,110,11,Projector.FUEL,false);
            line(c,"84",351,93,19,Projector.ELECTRIC,true);
            rect(c,158,131,248,44,10,card);line(c,"独立显示剩余油量",170,158,13,sub,false);
            rect(c,355,142,39,23,12,0xff34c759);p.setColor(Color.WHITE);c.drawCircle(382,153.5f,9.5f,p);
        }
        void badge(Canvas c){
            p.setColor(a.selected);c.drawCircle(211,94,25,p);p.setColor(Color.WHITE);
            p.setStrokeWidth(3);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(211,81,211,94,p);c.drawLine(211,94,222,101,p);
        }
    }
}
