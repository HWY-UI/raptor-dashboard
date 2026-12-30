package local.menglong.transfer;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

/** Shared by the head unit and the Android phone helper. Nothing starts on launch. */
public class ReceiverActivity extends Activity {
    public static final String BLUETOOTH="local.menglong.transfer.BLUETOOTH";
    private static final int OPEN=91,SAVE=92,CONNECT=93;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private int text,sub,mint,tile;
    private LinearLayout body;
    private TextView state,address,details,guide,privacy;
    private Button primary,offer,stop,lan,bt,settings,networks,downloads,logs,install;
    private java.net.InetAddress selectedLocal;
    private ProgressBar progress;
    private TransferJob session;
    private Runnable timeout;
    private File pending;
    private String suggested;
    private BluetoothDevice selected;
    private BluetoothAdapter radio;
    private Uri picked,shared;
    private AddressView qr;
    private final class AddressView extends View {
        final Paint pen=new Paint();
        boolean[][] modules;
        AddressView(){
            super(ReceiverActivity.this);pen.setColor(Color.BLACK);setBackgroundColor(Color.WHITE);
            setContentDescription("扫码打开本次局域网地址，接收码单独输入");setVisibility(GONE);
        }
        void update(String url){
            modules=null;
            if(url!=null)try{modules=AddressCode.encode(url);}catch(IllegalArgumentException ignored){}
            setVisibility(modules==null?GONE:VISIBLE);invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            if(modules==null)return;
            int pitch=Math.max(1,Math.min(getWidth(),getHeight())/(AddressCode.N+8));
            int left=(getWidth()-pitch*AddressCode.N)/2,top=(getHeight()-pitch*AddressCode.N)/2;
            for(int y=0;y<AddressCode.N;y++)for(int x=0;x<AddressCode.N;x++)if(modules[y][x]){
                int l=left+pitch*x,t=top+pitch*y;
                canvas.drawRect(l,t,l+pitch,t+pitch,pen);
            }
        }
    }
    private Uri sharedFile(Intent action){
        if(action==null||!Intent.ACTION_SEND.equals(action.getAction())||
                (action.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)return null;
        try{
            Parcelable stream=action.getParcelableExtra(Intent.EXTRA_STREAM);
            ClipData clip=action.getClipData();
            if(clip!=null&&clip.getItemCount()!=1)return null;
            Uri file=stream instanceof Uri?(Uri)stream:clip==null?null:clip.getItemAt(0).getUri();
            if(clip!=null&&clip.getItemAt(0).getUri()!=null&&!clip.getItemAt(0).getUri().equals(file))return null;
            if(file==null||!"content".equals(file.getScheme())||file.getAuthority()==null||
               file.getAuthority().startsWith(getPackageName()))return null;
            return checkUriPermission(file,android.os.Process.myPid(),android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED?file:null;
        }catch(RuntimeException malformed){return null;}
    }
    private boolean saving,picking,foreground,bluetooth,wantSend,afterPermission;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private <V extends View> V put(V view,int height,int gap){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height);
        lp.bottomMargin=dp(gap);body.addView(view,lp);return view;
    }
    private TextView label(String s,int size,int color,int gap){
        TextView v=put(new TextView(this),-2,gap);v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setLineSpacing(dp(3),1f);return v;
    }
    private void style(Button v,boolean strong){
        GradientDrawable bg=new GradientDrawable();bg.setColor(strong?0xff0876ed:tile);bg.setCornerRadius(dp(15));
        v.setBackgroundTintList(null);v.setBackground(bg);v.setTextColor(strong?0xffffffff:mint);v.setStateListAnimator(null);
        v.setElevation(0);v.setAllCaps(false);v.setTextSize(16);
    }
    private Button button(LinearLayout row,String label,boolean strong,View.OnClickListener click){
        Button v=new Button(this);style(v,strong);v.setText(label);v.setOnClickListener(click);
        if(row==body)put(v,dp(53),10);
        else{
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(54),1);
            if(row.getChildCount()!=0)lp.leftMargin=dp(8);
            row.addView(v,lp);
        }
        return v;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);IssueLog.install(this);
        boolean dark=(getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK)==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int base=dark?0xff060608:0xfff2f2f7;
        text=dark?0xfff7f7fa:0xff101014;sub=dark?0xffb5b5bf:0xff62626b;
        tile=dark?0xff1c1c1e:0xffffffff;mint=dark?0xff53a7ff:0xff0069de;
        getWindow().setStatusBarColor(base);getWindow().setNavigationBarColor(base);
        if(!dark)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView page=new ScrollView(this);page.setBackgroundColor(base);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int x=Math.max(dp(18),(getResources().getDisplayMetrics().widthPixels-dp(812))/2);
        body.setPadding(x,dp(21),x,dp(20));page.addView(body);
        label("自学习仪表　·　清欢定制",15,mint,4);
        label("文件传输",29,text,12).setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout modes=put(new LinearLayout(this),-2,12);
        lan=button(modes,"局域网",true,v->mode(false));
        bt=button(modes,"蓝牙",false,v->mode(true));
        guide=label("",16,sub,14);
        LinearLayout outer=body;
        body=put(new LinearLayout(this),-2,12);body.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rounded=new GradientDrawable();rounded.setColor(tile);rounded.setCornerRadius(dp(18));
        body.setBackground(rounded);body.setPadding(dp(18),dp(14),dp(18),dp(3));
        LinearLayout card=body;
        boolean narrow=getResources().getConfiguration().screenWidthDp<620;
        LinearLayout detailRow=put(new LinearLayout(this),-2,0);detailRow.setGravity(Gravity.CENTER_VERTICAL);
        detailRow.setOrientation(narrow?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        qr=new AddressView();
        LinearLayout.LayoutParams icon=new LinearLayout.LayoutParams(dp(165),dp(165));
        icon.gravity=Gravity.CENTER;icon.rightMargin=narrow?0:dp(18);icon.bottomMargin=dp(8);
        detailRow.addView(qr,icon);
        body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        detailRow.addView(body,new LinearLayout.LayoutParams(narrow?-1:0,-2,narrow?0:1));
        state=label("",19,text,5);address=label("",21,mint,5);details=label("",16,sub,7);
        body=card;
        shared=sharedFile(getIntent());
        progress=put(new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),dp(8),8);
        body=outer;
        LinearLayout actions=put(new LinearLayout(this),-2,9);
        primary=button(actions,"开始接收",true,v->{if(pending!=null)save();else choose(false);});
        offer=button(actions,shared==null?"选择文件发送":"发送分享文件",false,v->choose(true));
        if(shared!=null){
            TextView sharedHint=label("已收到系统分享的一份文件。选择局域网或蓝牙，点「发送分享文件」才开始处理。",15,sub,7);
            button(body,"取消本次分享，重新选文件",false,v->{
                if(session!=null||picking||saving)return;
                shared=null;offer.setText("选择文件发送");sharedHint.setVisibility(View.GONE);v.setVisibility(View.GONE);
            });
        }
        install=button(body,"保存并打开安装器",false,v->{
            if(pending==null||saving||picking||!canTransfer()||!foreground)return;
            saving=true;controls(false);stop.setEnabled(false);
            File source=pending;
            openPackageFile(source,suggested,()->{
                saving=false;
                if(isDestroyed()){source.delete();return;}
                controls(false);stop.setEnabled(true);
            });
        });
        downloads=button(body,"保存到下载目录",true,v->saveToDownloads());
        networks=button(body,"选择局域网地址 · 自动",false,v->selectNetwork());
        settings=button(body,"系统蓝牙设置",false,v->{
            try{startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));}
            catch(RuntimeException blocked){state.setText("请在系统设置中完成蓝牙配对");}
        });
        stop=button(body,"返回",false,v->{
            if(session!=null)closeSession("已停止传输");
            else if(pending!=null)discard("已丢弃");else finish();
        });
        logs=button(body,"错误日志",false,v->IssueLog.show(this));
        privacy=label("",14,sub,7);
        label("支持 APK / ZIP（256 MB）、照片或 PDF（32 MB）、音频（16 MB）、TXT（2 MB）和 JSON（64 KB）。每次一份，收到后自行选择保存位置。不会自动打开或安装文件。",14,sub,0);
        setContentView(page);
        mode(BLUETOOTH.equals(getIntent().getAction()));
        File[] cache=getCacheDir().listFiles();
        if(cache!=null)for(File f:cache)if(f.getName().startsWith("qh-transfer-")&&f.lastModified()<System.currentTimeMillis()-3600000)f.delete();
    }
    private void mode(boolean useBluetooth){
        if(session!=null||saving||pending!=null||picking)return;
        bluetooth=useBluetooth;style(lan,!bluetooth);style(bt,bluetooth);
        lan.setSelected(!bluetooth);bt.setSelected(bluetooth);
        guide.setText(bluetooth?"安卓手机安装「清欢收件」，与车机完成系统蓝牙配对。两端都选「蓝牙」，接收端先点开始接收并选发送设备，发送端再选文件和对应设备。":
            "停车后让车机连上手机热点或同一 Wi-Fi。在本机选择收发方向，对方用手机扫码或在浏览器输入地址，再输入 8 位码。");
        privacy.setText(bluetooth?"需要已配对设备支持经典蓝牙文件连接。若车机只支持蓝牙音频，请改用局域网。离开本页或 10 分钟后关闭连接。":
            "仅在可信的局域网使用。HTTP 传输未加密，请勿传输敏感文件。离开本页或 10 分钟后关闭连接。");
        networks.setVisibility(bluetooth?View.GONE:View.VISIBLE);
        settings.setVisibility(bluetooth?View.VISIBLE:View.GONE);
        idle("尚未开启传输");
    }
    private void controls(boolean available){
        lan.setEnabled(available);bt.setEnabled(available);
        settings.setEnabled(available);networks.setEnabled(available);logs.setEnabled(available);
        downloads.setVisibility(pending!=null&&Build.VERSION.SDK_INT>=29?View.VISIBLE:View.GONE);
        downloads.setEnabled(pending!=null&&!saving);
        install.setVisibility(supportsInstall()&&pending!=null&&ReceivedFile.apk(suggested)&&Build.VERSION.SDK_INT>=29?View.VISIBLE:View.GONE);
        install.setEnabled(!saving);
        offer.setVisibility(available?View.VISIBLE:View.GONE);
        primary.setEnabled(available||pending!=null&&!saving);
    }
    private void idle(String note){
        if(note.contains("未获得")||note.contains("没有已配对")||note.contains("未开启或")||
            note.contains("不允许")||note.contains("未开放")||note.contains("未找到系统")||note.contains("超时"))
            IssueLog.add(this,bluetooth?"蓝牙":"局域网","准备连接",note);
        qr.update(null);state.setText(note);address.setText("");address.setVisibility(View.GONE);
        details.setText("连接已关闭，不会共享未选择的文件。");
        progress.setVisibility(View.INVISIBLE);primary.setText("开始接收");stop.setEnabled(true);stop.setText("返回");
        controls(true);selected=null;radio=null;picked=null;
    }
    private void choose(boolean sending){
        if(!foreground||session!=null||pending!=null||picking||!canTransfer())return;
        wantSend=sending;selected=null;radio=null;
        if(!bluetooth){if(wantSend)pick();else begin(null);return;}
        if(Build.VERSION.SDK_INT>=31&&checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            try{requestPermissions(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT},CONNECT);}
            catch(RuntimeException problem){idle("车机不允许申请蓝牙连接权限");}
            return;
        }
        choosePeer();
    }
    protected boolean canTransfer(){return true;}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grant){
        super.onRequestPermissionsResult(code,permissions,grant);
        if(code!=CONNECT)return;
        if(grant.length!=1||grant[0]!=PackageManager.PERMISSION_GRANTED){idle("未获得蓝牙连接权限，可改用局域网");return;}
        if(foreground)choosePeer();else afterPermission=true;
    }
    private void choosePeer(){
        if(!foreground||!bluetooth||!canTransfer())return;
        try{
            BluetoothManager manager=getSystemService(BluetoothManager.class);
            radio=manager==null?null:manager.getAdapter();
            if(radio==null||!radio.isEnabled()){idle("蓝牙未开启或此设备不支持，请查看系统蓝牙设置");return;}
            List<BluetoothDevice> peers=new ArrayList<>(radio.getBondedDevices());
            if(peers.isEmpty()){idle("没有已配对设备，请先打开系统蓝牙设置完成配对");return;}
            String[] labels=new String[peers.size()];
            for(int i=0;i<peers.size();i++){
                BluetoothDevice peer=peers.get(i);String name=peer.getName(),id=peer.getAddress();
                labels[i]=(name==null?"已配对设备":name)+"　"+id.substring(Math.max(0,id.length()-5));
            }
            new AlertDialog.Builder(this).setTitle(wantSend?"选择接收设备":"只接收哪台设备的文件").setItems(labels,(dialog,i)->{
                if(!foreground||!canTransfer())return;
                selected=peers.get(i);if(wantSend)pick();else begin(null);
            }).setNegativeButton("取消",null).show();
        }catch(RuntimeException denied){idle("系统未开放已配对设备列表，请使用局域网");}
    }
    private void pick(){
        if(shared!=null){
            new AlertDialog.Builder(this).setTitle("发送这次分享的文件？")
                .setMessage(bluetooth?"请确保对方已开始接收，并核对已选择的蓝牙设备。":"只开放这一次的取件地址。局域网传输使用 HTTP，请选择可信网络。")
                .setPositiveButton("发送",(d,k)->{if(shared!=null&&canTransfer()&&foreground)begin(shared);})
                .setNegativeButton("取消",null).show();
            return;
        }
        try{
            picking=true;
            try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN);}
            catch(ActivityNotFoundException absent){startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN);}
        }catch(RuntimeException missing){picking=false;idle("未找到系统文件选择器");}
    }
    private void begin(Uri from){
        if(session!=null||!foreground||saving||!canTransfer())return;
        if(bluetooth&&(selected==null||radio==null)){idle("请重新选择已配对设备");return;}
        TransferCallbacks events=new TransferCallbacks();
        TransferJob created=new TransferJob(this,events,from,radio,selected,selectedLocal);
        events.owner=session=created;
        qr.update(null);controls(false);progress.setVisibility(View.INVISIBLE);progress.setProgress(0);
        state.setText(from!=null?"正在准备所选文件…":"正在准备接收…");details.setText("");address.setVisibility(View.GONE);
        stop.setText("停止传输");primary.setText("准备中");
        timeout=()->{if(session==created)closeSession("传输超时，已关闭");};
        ui.postDelayed(timeout,600000);created.start();
    }
    private final class TransferCallbacks implements TransferJob.Listener {
        TransferJob owner;
        public void waiting(String title,String location,String help){
            ui.post(()->{
                if(session!=owner)return;
                qr.update(bluetooth?null:location);
                state.setText(title);address.setVisibility(View.VISIBLE);address.setText(location);details.setText(help);
                primary.setText(owner.sending()?"等待接收":"等待发送");
            });
        }
        public void progress(int percent){
            ui.post(()->{
                if(session!=owner)return;
                progress.setVisibility(View.VISIBLE);progress.setProgress(percent);
                primary.setText("传输中");state.setText((owner.sending()?"正在发送　":"正在接收　")+percent+"%");
            });
        }
        public void done(File received,String name,String failure){
            ui.post(()->{
                if(session!=owner||isDestroyed()||!foreground){if(received!=null)received.delete();return;}
                ui.removeCallbacks(timeout);timeout=null;session=null;qr.update(null);
                if(failure!=null){if(received!=null)received.delete();idle(failure);return;}
                if(owner.sending()){idle("发送完成，连接已关闭");return;}
                if(received==null){idle("没有收到完整文件");return;}
                pending=received;suggested=name;state.setText("接收完成，连接已关闭");
                address.setVisibility(View.VISIBLE);address.setText(suggested);
                details.setText(ReceivedFile.apk(name)?"APK 暂存在本机，请先保存。请仅安装你信任来源的安装包。":"文件暂存在本机。请确认文件名并选择保存位置。");
                controls(false);primary.setText("选择保存位置");stop.setText("丢弃文件");
            });
        }
    }
    private void closeSession(String message){
        TransferJob previous=session;session=null;
        if(timeout!=null)ui.removeCallbacks(timeout);timeout=null;
        if(previous!=null)previous.cancelJob();idle(message);
    }
    private void discard(String message){
        if(pending!=null)pending.delete();pending=null;suggested=null;idle(message);
    }
    private void selectNetwork(){
        if(!canTransfer()||session!=null)return;
        new Thread(()->{
            List<java.net.InetAddress> list=LanAddresses.list(this);
            ui.post(()->{
                if(!foreground||isFinishing()||session!=null||bluetooth||!canTransfer())return;
                if(list.isEmpty()){idle("未找到系统可用的局域网地址，请先连接手机热点");return;}
                String[] choices=new String[list.size()+1];choices[0]="自动选择";
                for(int i=0;i<list.size();i++)choices[i+1]=list.get(i).getHostAddress();
                new AlertDialog.Builder(this).setTitle("选择与对方同网段的地址").setItems(choices,(d,i)->{
                    selectedLocal=i==0?null:list.get(i-1);networks.setText("选择局域网地址 · "+choices[i]);
                }).setNegativeButton("取消",null).show();
            });
        },"Local interface list").start();
    }
    protected boolean supportsInstall(){return false;}
    protected boolean canOpenPackage(){return canTransfer()&&foreground&&pending!=null;}
    protected void openPackageFile(File file,String name,Runnable done){done.run();}
    private void saveToDownloads(){
        if(pending==null||saving||picking||!canTransfer())return;
        saveFile(null);
    }
    private void save(){
        if(pending==null||saving||picking||!canTransfer())return;
        try{
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(ReceivedFile.mime(suggested))
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,suggested);
            picking=true;startActivityForResult(intent,SAVE);
        }catch(RuntimeException e){picking=false;state.setText("系统未提供文件保存器");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(IssueLog.result(this,code,result,data))return;
        if(code!=OPEN&&code!=SAVE)return;
        if(!picking)return;
        picking=false;
        if(result!=RESULT_OK||data==null||data.getData()==null||!canTransfer())return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){state.setText("请使用系统文件选择器");return;}
        if(code==OPEN){
            if(foreground)begin(uri);else picked=uri;return;
        }
        if(pending!=null)saveFile(uri);
    }
    private void saveFile(Uri uri){
        saving=true;controls(false);stop.setEnabled(false);state.setText("正在保存…");
        File source=pending;String label=suggested;
        new Thread(()->{
            boolean ok=false;
            try{
                if(uri==null)ReceivedFile.downloads(this,source,label);else ReceivedFile.copy(this,source,uri);
                ok=true;
            }catch(Exception problem){IssueLog.add(this,"文件","保存","系统拒绝写入或存储空间不足",problem);}
            boolean done=ok;
            ui.post(()->{
                saving=false;if(isDestroyed()){source.delete();return;}
                controls(false);stop.setEnabled(true);
                if(done)discard(uri==null?"已保存至 Download/Qinghuan":"保存成功");
                else state.setText("保存失败，可改用另一种保存方式");
            });
        },"Save selected file").start();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;
        if(!canTransfer()){finish();return;}
        if(afterPermission){afterPermission=false;choosePeer();}
        if(picked!=null){Uri uri=picked;picked=null;begin(uri);}
    }
    @Override protected void onPause(){foreground=false;if(session!=null)closeSession("离开页面，已停止传输");super.onPause();}
    @Override protected void onStop(){if(!picking&&!saving&&pending!=null)discard("离开页面，已丢弃临时文件");super.onStop();}
    @Override protected void onDestroy(){
        if(session!=null)closeSession("已停止传输");if(!saving&&pending!=null)pending.delete();super.onDestroy();
    }
}
