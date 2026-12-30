package local.menglong.duorange;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;
import static local.menglong.duorange.Console.*;

/** Full-screen reversible draft. An explicitly requested link sends only temporary markers. */
final class AlignmentEditor extends Dialog {
    private final MainActivity a;
    private final LayoutPage page;
    private final String original;
    private final int w,h;
    private final ArrayDeque<Positions> back=new ArrayDeque<>(),forward=new ArrayDeque<>();
    private Positions saved;
    final Editor digits;
    private final PhotoGuide photo;
    final PhotoGuide.Corners corners;
    private final boolean small;
    private TextView message,header;
    private Button electric,fuel,volume,undo,redo,alignment,preview,link,solo;
    private LinearLayout pad,imagePad;
    private boolean mapping,previousTrial;
    private int tinted=-1;
    AlignmentEditor(LayoutPage source,PhotoGuide selected,boolean newImage){
        super(source.a,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        page=source;a=source.a;original=page.key;w=page.pos.w;h=page.pos.h;
        small=a.getResources().getConfiguration().screenHeightDp<612||a.narrow;
        digits=new Editor(a);digits.set(new Positions(page.pos));digits.select=page.editor==null?0:page.editor.select;
        if(!digits.pos.shown(digits.select))digits.select=digits.pos.first();
        saved=new Positions(digits.pos);
        digits.listener=done->{if(done)commit();else geometry();};
        photo=selected==null?null:selected.copy();digits.guide=photo==null?source.activeGuide():photo;
        corners=photo==null?null:new PhotoGuide.Corners(a,photo);
        build();
        switchMode(newImage&&photo!=null);
        setCanceledOnTouchOutside(false);
        setOnDismissListener(d->{if(page.zoom==this)page.zoom=null;stopLink();digits.cancel();if(a.srv!=null)a.srv.rollbackLive();});
        refresh();
    }
    private boolean allowed(){return isShowing()&&a.canAdjust()&&original.equals(page.key)&&page.pos.w==w&&page.pos.h==h;}
    private LinearLayout scroll(LinearLayout parent){
        HorizontalScrollView area=new HorizontalScrollView(a);a.add(parent,area,FILL,WRAP,0,0);
        area.setHorizontalScrollBarEnabled(true);area.setFillViewport(true);
        LinearLayout row=a.box(false);row.setGravity(Gravity.CENTER);area.addView(row);
        return row;
    }
    private Button button(LinearLayout row,String label,Runnable press,boolean fill){
        Button b=a.action(label,a.buttonColor,a.accent,press);
        b.setSingleLine();b.setTextSize(small?14:17);
        b.setPadding(a.dp(small?8:15),0,a.dp(small?8:15),0);
        a.add(row,b,fill?0:WRAP,a.dp(small?42:51),fill?1:0,0);
        ((LinearLayout.LayoutParams)b.getLayoutParams()).leftMargin=a.dp(5);
        return b;
    }
    private void tone(Button b,boolean on){
        b.setBackground(a.ripple(on?a.selected:a.surface,15));
        b.setTextColor(on?a.onSelected:a.text);
    }
    private void build(){
        LinearLayout root=a.box(true);root.setBackgroundColor(a.base);
        int gap=a.dp(small?7:13);root.setPadding(gap,gap,gap,gap);
        LinearLayout top=a.add(root,a.box(false),FILL,WRAP,0,small?4:8);
        button(top,"取消",this::dismiss,false);
        header=a.add(top,a.line(digits.guide instanceof ClusterGuide?"全屏对位 · 原车布局示意":"油电与油量全屏定位",small?16:21,a.text),0,WRAP,1,0);
        header.setGravity(Gravity.CENTER);header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setSingleLine();
        if(a.compact)header.setVisibility(View.GONE);
        if(photo!=null)alignment=button(top,"对齐四角",()->switchMode(!mapping),a.compact);
        preview=button(top,"预览",()->{
            if(mapping)switchMode(false);
            digits.cancel();digits.clean=!digits.clean;updatePreview();
        },a.compact);
        if(page.displayId>0)link=button(top,a.compact?"联动":"联动对位",this::link,a.compact);
        Button ok=button(top,"应用位置",this::apply,a.compact);
        ok.setBackground(a.ripple(a.selected,20));ok.setTextColor(a.onSelected);
        FrameLayout square=new FrameLayout(a);square.setBackground(a.shape(0xff071115,12));
        a.add(root,square,FILL,0,1,0);
        square.addView(digits,new FrameLayout.LayoutParams(-1,-1));
        if(corners!=null)square.addView(corners,new FrameLayout.LayoutParams(-1,-1));
        message=a.line("",small?14:16,a.secondary);message.setGravity(Gravity.CENTER);
        a.add(root,message,FILL,a.dp(small?46:52),0,2);

        pad=a.add(root,a.box(true),FILL,WRAP,0,0);
        LinearLayout row=scroll(pad);
        electric=button(row,"纯电",()->digits.choose(0),false);
        fuel=button(row,"燃油",()->digits.choose(1),false);
        if(digits.pos.volume)volume=button(row,"油量",()->digits.choose(2),false);
        if(!digits.pos.electric)electric.setVisibility(View.GONE);
        if(!digits.pos.fuel)fuel.setVisibility(View.GONE);
        if(digits.pos.demand()!=0)button(row,"更多",()->page.chooseMetric(digits.pos,digits.select,digits::choose),false);
        String[] actions={"←","→","↑","↓","−","＋"};
        String[] names={"左移一像素","右移一像素","上移一像素","下移一像素","减小字号","增大字号"};
        for(int i=0;i<6;i++){
            int id=i;Button b=button(row,actions[i],()->adjust(id),false);
            b.setContentDescription(names[i]);b.setTextSize(20);b.setMinimumWidth(a.dp(43));
        }
        undo=button(row,"上一步",()->history(false),false);
        redo=button(row,"重做",()->history(true),false);
        solo=button(row,"只调选中项",()->{
            digits.cancel();digits.onlySelected=!digits.onlySelected;tone(solo,digits.onlySelected);
            solo.setText(digits.onlySelected?"仅调选中项 ✓":"只调选中项");geometry();
        },false);
        button(row,"复位此项",()->{if(allowed()){digits.pos.reset(digits.select);commit();}},false);
        imagePad=a.add(root,a.box(true),FILL,WRAP,0,0);
        if(photo!=null){
            LinearLayout alignRow=scroll(imagePad);
            button(alignRow,"旋转 90°",()->{photo.corners.rotate();corners.invalidate();},false);
            button(alignRow,"重置四角",()->{photo.corners.reset();corners.invalidate();},false);
            button(alignRow,"下一步 · 调位置",()->switchMode(false),false);
            LinearLayout brightness=a.add(pad,a.box(false),FILL,WRAP,0,0);
            TextView amount=a.add(brightness,a.line("照片亮度 "+photo.corners.opacity+"%",14,a.secondary),WRAP,WRAP,0,0);
            amount.setPadding(a.dp(8),0,0,0);
            SeekBar bar=new SeekBar(a);bar.setMax(85);bar.setProgress(photo.corners.opacity-15);
            a.add(brightness,bar,0,a.dp(small?35:44),1,0);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int v,boolean user){
                    if(user){photo.corners.opacity=15+v;amount.setText("照片亮度 "+(15+v)+"%");digits.invalidate();}
                }
                public void onStartTrackingTouch(SeekBar s){}
                public void onStopTrackingTouch(SeekBar s){}
            });
        }
        setContentView(root);
    }
    private void switchMode(boolean crop){
        if(crop)stopLink();
        digits.cancel();mapping=crop&&photo!=null;digits.clean=false;
        if(corners!=null)corners.setVisibility(mapping?View.VISIBLE:View.GONE);
        if(alignment!=null){alignment.setText(mapping?"移动数字":"对齐四角");tone(alignment,mapping);}
        digits.setVisibility(mapping?View.GONE:View.VISIBLE);
        header.setText(mapping?"仪表照片 · 四角对位":"油电与油量全屏定位");
        updatePreview();
    }
    private void updatePreview(){
        if(link!=null)link.setVisibility(mapping?View.GONE:View.VISIBLE);
        preview.setVisibility(mapping?View.GONE:View.VISIBLE);
        preview.setText(digits.clean?"编辑":"预览");tone(preview,digits.clean);
        pad.setVisibility(mapping||digits.clean?View.GONE:View.VISIBLE);
        imagePad.setVisibility(mapping?View.VISIBLE:View.GONE);
        geometry();
    }
    void refresh(){
        if(a.srv!=null&&(a.srv.moving()||a.srv.active&&!a.srv.trial&&!a.srv.liveReady(page.displayId))||!original.equals(page.key)){
            dismiss();return;
        }
        Engine.Pair fresh=page.editor==null?digits.demo:page.editor.demo;
        boolean update=!fresh.same(digits.demo);
        digits.demo=fresh;
        for(int i=0;i<digits.pos.end();i++){
            int next=Projector.opacity(a.pref,i);
            if(next!=digits.opacity[i]){digits.opacity[i]=next;update=true;}
        }
        boolean timer=a.srv!=null&&a.srv.trial;
        if(update||timer||previousTrial!=timer){previousTrial=timer;geometry();}
    }
    private void stopLink(){
        RangeService s=a.srv;
        if(s!=null&&s.calibrating&&s.target==page.displayId)s.stopCalibration("已撤下对位短线");
    }
    private void link(){
        RangeService s=a.srv;
        if(s==null){a.toast("等待读车服务");return;}
        if(s.calibrating){stopLink();return;}
        if(s.active&&!s.trial){a.toast("实际投射已联动，点应用位置保存");return;}
        if(s.active){a.stopProjection();return;}
        if(!allowed()||mapping)return;
        if(!digits.pos.safe()){a.toast(digits.pos.problem());return;}
        a.confirm("联动对位 10 秒","请确认已停车并挂入 P 挡。屏幕 "+page.displayId+
            " 仅显示定位短线，跟随本页的移动和缩放，10 秒后撤下。照片不发送。应用位置后可直接投射。",
            "已停车，联动",this::startLink);
    }
    void startLink(){
        if(!allowed()||mapping||page.zoom!=this||a.srv==null)return;
        Display target=a.dm.getDisplay(page.displayId);
        if(!Projector.eligible(target)||!target.getName().equals(page.displayName)||
           !original.equals(RangeService.layoutKey(target,Projector.pixels(target)))){
            a.toast("副屏发生变化，请重新选屏");return;
        }
        
        if(!digits.pos.safe()){a.toast(digits.pos.problem());return;}
        if(!a.srv.calibrate(target,page.overlay,digits.pos))a.toast(a.srv.notice);
    }
    private void geometry(){
        if(message==null)return;
        int n=digits.select;
        Positions l=digits.pos;
        if(isShowing()&&!mapping&&a.srv!=null&&a.srv.active&&!a.srv.trial&&l.safe())
            a.srv.updateLive(page.displayId,l,false);
        String extra=a.srv==null||!a.srv.receivedLevel?"中控示例":!l.hasData(a.srv.digits(l,android.os.SystemClock.elapsedRealtime()))?(digits.clean?"暂缺读数":"定位线"):"实时估算";
        String label=extra+"　·　"+l.label(n)+"　X "+Math.round(l.x[n]*w)+"　Y "+Math.round(l.y[n]*h)+"　字号 "+Math.round(l.s[n]*h)+" px";
        if(!mapping&&digits.opacity[n]<100)label+="　"+digits.opacity[n]+"%";
        if(mapping)label="拖动四个角点，框出仪表的实际显示区域。照片只在本次中控对位中使用。";
        else if(!digits.pos.safe())label=digits.pos.problem();
        else if(!digits.warning.isEmpty())label=digits.warning;
        RangeService service=a.srv;
        boolean linked=service!=null&&service.calibrating&&service.target==page.displayId;
        if(link!=null){
            String action=linked?"停止联动":service!=null&&service.active&&!service.trial?"实时联动":service!=null&&service.active?"停止试投":a.compact?"联动":"联动对位";
            if(!action.contentEquals(link.getText())){
                link.setText(action);link.setTextColor(linked?a.tone(0xffa95500,0xffffd4ac):a.accent);
            }
        }
        if(linked&&isShowing()&&page.zoom==this&&!mapping){
            long left=Math.max(0,(service.until-android.os.SystemClock.uptimeMillis()+999)/1000);
            label="对位 "+left+" 秒　·　"+label;
            if(l.safe())service.move(l);
        }
        LayoutPage.setText(message,label);
        message.setTextColor(l.safe()?a.secondary:a.danger);
        if(tinted!=n){tinted=n;tone(electric,n==0);tone(fuel,n==1);if(volume!=null)tone(volume,n==2);}
        undo.setEnabled(!back.isEmpty());undo.setAlpha(back.isEmpty()?.4f:1);
        redo.setEnabled(!forward.isEmpty());redo.setAlpha(forward.isEmpty()?.4f:1);
        digits.invalidate();
    }
    private void adjust(int which){
        if(!allowed())return;
        digits.pos.adjust(digits.select,which==0?-1:which==1?1:0,which==2?-1:which==3?1:0,which==4?-1:which==5?1:0);
        commit();
    }
    private void commit(){
        if(!allowed())return;
        if(!digits.pos.safe()){
            String warn=digits.pos.problem();
            digits.set(new Positions(saved));digits.warning=warn;
        }else if(!saved.signature().equals(digits.pos.signature())){
            back.addLast(saved);forward.clear();if(back.size()>32)back.removeFirst();
            saved=new Positions(digits.pos);digits.warning="";
        }
        geometry();
    }
    private void history(boolean again){
        ArrayDeque<Positions> from=again?forward:back,to=again?back:forward;
        if(!allowed()||from.isEmpty())return;
        digits.cancel();to.addLast(saved);saved=from.removeLast();
        digits.set(new Positions(saved));digits.warning="";geometry();
    }
    private void apply(){
        if(!allowed())return;
        if(mapping){switchMode(false);a.toast("请核对数字位置后再应用");return;}
        digits.cancel();
        if(!digits.pos.safe()){a.toast(digits.pos.problem());return;}
        stopLink();page.applyAlignment(digits.pos,digits.select,photo);
        dismiss();
    }
    @Override public void onBackPressed(){if(digits.clean) {digits.clean=false;updatePreview();}else dismiss();}
}
