package local.menglong.duorange;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.SystemClock;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static local.menglong.duorange.Console.*;

/** Recycled rows are only drawn while this local inspector is visible. */
final class LiveSignals extends Dialog {
    private static final String[] FILTERS={"当前可读","全部","未获取","未授权","过期"};
    private final MainActivity a;
    final ReadingBoard board;
    final EditText keyword;
    private final Button[] filters=new Button[FILTERS.length];
    private final Button source;
    private final ListView list;
    private final BaseAdapter adapter;
    private final TextView summary,empty;
    private final boolean slim;
    private Engine.Frame previous;
    private Powertrain.Batch extra;
    private Cabin.Snapshot cabin;
    private int signature=-1,previousApproval=-1;
    private AlertDialog detail;
    static AlertDialog fieldDialog(MainActivity a,String title,String message,CustomData.Field field,Runnable close){
        return new AlertDialog.Builder(a).setTitle(title).setMessage(message)
            .setNeutralButton("只投这一项",(d,n)->{
                if(field==null||!a.canAdjust())return;
                if(a.layout.selectFields(java.util.Collections.singletonList(field),true,false,true,true)){
                    close.run();a.showPage(PAGE_LAYOUT);
                }
            })
            .setNegativeButton("关闭",null)
            .setPositiveButton("加入投射",(d,n)->{
                if(field==null||!a.canAdjust())return;
                close.run();a.customize(field);
            }).show();
    }
    LiveSignals(MainActivity host){
        super(host,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        a=host;
        String[] fields;
        try{fields=Powertrain.keys(a.pref.getString(Profiles.key(a.pref,"driveFields"),""));}
        catch(IllegalArgumentException invalid){fields=Powertrain.KEYS;}
        board=new ReadingBoard(fields);
        int width=a.getResources().getConfiguration().screenWidthDp;
        slim=width<750||a.getResources().getConfiguration().screenHeightDp<580;
        LinearLayout root=a.box(true);root.setBackgroundColor(a.base);
        int pad=a.dp(slim?9:20);root.setPadding(pad,pad,pad,pad);
        LinearLayout top=a.row(root);
        a.add(top,a.action("返回",a.buttonColor,a.accent,this::dismiss),WRAP,a.dp(46),0,0);
        if(width>=680){
            TextView title=a.add(top,a.line(a.customPanel!=null?"添加车辆数据":"车辆实时数据",slim?19:24,a.text),0,WRAP,.8f,0);
            title.setTypeface(Typeface.DEFAULT_BOLD);title.setPadding(pad,0,0,0);
        }
        keyword=a.add(top,new EditText(a),0,a.dp(46),1,0);keyword.setHint("搜索字段名称或标识");
        keyword.setTag("reading-search");keyword.setBackground(a.shape(a.surface,14));keyword.setTextColor(a.text);
        keyword.setHintTextColor(a.muted);keyword.setSingleLine(true);keyword.setTextSize(slim?14:17);
        keyword.setPadding(a.dp(13),0,a.dp(12),0);keyword.setFilters(new InputFilter[]{new InputFilter.LengthFilter(96)});
        keyword.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);keyword.setSaveEnabled(false);
        ((LinearLayout.LayoutParams)keyword.getLayoutParams()).leftMargin=a.dp(9);
        source=a.add(top,a.action("全部来源",a.buttonColor,a.accent,()->{
            a.options("信号来源",ReadingBoard.GROUP,board.source,i->{
                if(!isShowing())return;
                chooseSource(i);
            });
        }),WRAP,a.dp(46),0,0);
        ((LinearLayout.LayoutParams)source.getLayoutParams()).leftMargin=a.dp(9);
        LinearLayout bar=a.row(root);bar.setBackground(a.shape(a.track,15));
        bar.setPadding(a.dp(3),a.dp(3),a.dp(3),a.dp(3));
        for(int i=0;i<filters.length;i++){
            final int n=i;
            Button k=a.action(FILTERS[i],0,a.text,()->select(n));
            k.setTag("reading-filter-"+i);k.setTextSize(width<520?13:16);
            k.setPadding(a.dp(2),0,a.dp(2),0);
            filters[i]=a.add(bar,k,0,a.dp(slim?42:46),i==0?1.33f:1f,0);
        }
        summary=a.label(root,"",slim?13:16,a.secondary);
        empty=a.add(root,a.line("",slim?15:18,a.secondary),FILL,0,1,0);empty.setGravity(Gravity.CENTER);
        list=a.add(root,new ListView(a),FILL,0,1,0);list.setTag("reading-list");
        list.setDivider(new ColorDrawable(a.separator));list.setDividerHeight(1);
        list.setBackground(a.shape(a.surface,18));list.setClipToOutline(true);
        list.setSelector(new ColorDrawable(a.buttonColor));list.setDrawSelectorOnTop(false);
        list.setScrollingCacheEnabled(false);
        adapter=new BaseAdapter(){
            public int getCount(){return board.visible.size();}
            public ReadingBoard.Row getItem(int i){return board.visible.get(i);}
            public long getItemId(int i){ReadingBoard.Row r=getItem(i);return r.group*1000+r.index;}
            public boolean hasStableIds(){return true;}
            public View getView(int pos,View reuse,ViewGroup parent){
                Cell cell=reuse==null?new Cell():(Cell)reuse.getTag();
                cell.fill(getItem(pos));return cell.row;
            }
        };
        list.setAdapter(adapter);list.setEmptyView(empty);
        list.setOnItemClickListener((p,v,i,id)->{
            if(i<0||i>=board.visible.size()||!a.canEdit())return;
            ReadingBoard.Row row=board.visible.get(i);
            if(a.customPanel!=null&&a.customPanel.isShowing()&&a.canAdjust()){
                if(a.customPanel.include(CustomData.from(row)))dismiss();
                return;
            }
            detail=fieldDialog(a,row.title+" · 采样快照",row.text+"\n"+row.detail+(row.sample.isEmpty()?"":"　"+row.sample)+"\n\n"+row.key+
                (row.group==4?"\n动力扩展需与本车核对来源和单位。":"")+
                (row.group==4&&row.index%3==2?"\n此项是轴端扭矩。轮边扭矩尚无已核实的独立信号。":""),
                CustomData.from(row),this::dismiss);
        });
        keyword.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable input){board.search=input.toString().trim().toLowerCase(Locale.ROOT);update(true);}
        });
        setContentView(root);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setOnDismissListener(d->{
            if(detail!=null)detail.dismiss();
            if(a.liveSignals==this){
                a.liveSignals=null;
                if(a.srv!=null)a.srv.previewDrive(a.page==PAGE_LAYOUT?a.layout.pos.demand():0,false);
            }
        });
        select(a.customPanel!=null?1:0);
    }
    private final class Cell {
        final LinearLayout row=a.box(false);
        final TextView label,meta,value,stamp;
        Cell(){
            row.setTag(this);
            int gap=a.dp(slim?12:18);row.setPadding(gap,a.dp(10),gap,a.dp(10));
            LinearLayout left=a.add(row,a.box(true),0,WRAP,1.1f,0);
            label=a.add(left,a.line("",slim?16:18,a.text),FILL,WRAP,0,2);
            meta=a.add(left,a.line("",slim?12:14,a.secondary),FILL,WRAP,0,0);
            LinearLayout right=a.add(row,a.box(true),0,WRAP,1,0);
            value=a.add(right,a.line("",slim?17:20,a.accent),FILL,WRAP,0,2);
            value.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));value.setGravity(Gravity.END);
            stamp=a.add(right,a.line("",slim?12:14,a.secondary),FILL,WRAP,0,0);stamp.setGravity(Gravity.END);
        }
        void fill(ReadingBoard.Row r){
            LayoutPage.setText(label,r.title);LayoutPage.setText(meta,r.detail);
            LayoutPage.setText(value,r.text);LayoutPage.setText(stamp,r.sample);
            stamp.setVisibility(r.sample.isEmpty()?View.GONE:View.VISIBLE);
            int ink=r.state==ReadingBoard.READY?a.accent:r.state==ReadingBoard.DENIED?a.danger:a.muted;
            if(value.getCurrentTextColor()!=ink)value.setTextColor(ink);
        }
    }
    void select(int n){
        board.filter=n;
        for(int j=0;j<filters.length;j++){
            Button k=filters[j];k.setSelected(j==n);
            k.setTextColor(j==n?a.accent:a.text);k.setBackground(a.ripple(j==n?a.surface:0,12));
        }
        update(true);
    }
    void chooseSource(int which){
        board.source=which;source.setText(ReadingBoard.GROUP[which]);update(true);
    }
    private void update(boolean reset){
        if(reset)board.collect();
        int[] n=board.hits;
        LayoutPage.setText(summary,"筛选结果 "+board.visible.size()+" 项　·　主清单 "+(n[1]+n[2])+"/99　空调 "+n[3]+
            "/18　动力 "+n[4]+"/9　单轮 "+n[6]+"　推算 "+n[5]+"　·　时间为本机采集批次");
        LayoutPage.setText(empty,!board.search.isEmpty()?"没有匹配的字段，试试其他名称或标识":
            board.filter!=0?"这组暂时没有此类信号":board.source==3?"暂无空调读数，可在空调悬浮条设置中开启补读":
            board.source==4?"暂无扩展读数，可在动力读数与投射中开启试读":"暂无可用读数，点「全部」查看字段状态");
        adapter.notifyDataSetChanged();
        if(reset)list.setSelection(0);
    }
    void refresh(){
        if(!isShowing())return;
        RangeService svc=a.srv;
        if(svc!=null&&svc.moving()){
            if(detail!=null)detail.dismiss();
            if(keyword.isEnabled()){keyword.clearFocus();keyword.setEnabled(false);}
        }else if(!keyword.isEnabled())keyword.setEnabled(true);
        if(svc!=null)svc.previewDrive(Powertrain.OPTIONAL,false);
        long now=SystemClock.elapsedRealtime();
        Engine.Frame frame=svc==null?null:svc.raw;
        Cabin.Snapshot next=svc==null?null:svc.cabin();
        Powertrain.Batch batch=svc==null?null:svc.driveBatch(now);
        boolean reverse=a.flag("reverse",true);
        int main=svc==null?ReadingBoard.WAIT:svc.inputStatus(false);
        int plugin=svc==null?ReadingBoard.WAIT:svc.inputStatus(true);
        int comfort=ReadingBoard.missing(svc==null?"":svc.cabinStatus(),a.flag("dockSignals",false));
        int engine=ReadingBoard.missing(svc==null?"":svc.driveNote(now),a.flag(Profiles.key(a.pref,"driveRead"),false));
        int confirmed=svc==null?0:svc.confirmedDrive();
        int state=(((main*5+plugin)*5+comfort)*5+engine)*8+(reverse?1:0)+(frame!=null&&frame.fresh(now)?4:0);
        if(frame==previous&&cabin==next&&batch==extra&&signature==state&&previousApproval==confirmed)return;
        signature=state;previousApproval=confirmed;previous=frame;cabin=next;extra=batch;
        board.sample(now,frame,next,batch,reverse,main,plugin,comfort,engine,confirmed);
        update(false);
    }
}
