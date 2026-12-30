package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.URI;
import java.security.cert.X509Certificate;
import local.menglong.transfer.IssueLog;
import local.menglong.transfer.ReceivedFile;

final class PushControls {
    private static final int SAVE=461;
    private final MainActivity a;
    private final PushStore store;
    private LinearLayout inbox;
    private TextView status,offer;
    private Button pair,forget;
    private Console.SwitchRow toggle;
    private View decisions;
    private AlertDialog prompt;
    private volatile boolean pairing,saving,closed;
    private boolean visible;
    private int revision=-1;
    private String choosing="",message="";
    private PushStore.Item presented;
    PushControls(MainActivity host){a=host;store=new PushStore(host);}
    void restore(Bundle b){if(b!=null)choosing=b.getString("pc.save","");}
    void store(Bundle out){out.putString("pc.save",choosing);}
    void resume(){
        if(a.page==Console.PAGE_FILES&&status!=null){
            visible=true;PushService.watch(this);revision=-1;render();
        }
    }
    void pause(){visible=false;PushService.unwatch(this);dismiss();}
    void close(){closed=true;pause();}
    void dismiss(){if(prompt!=null){prompt.dismiss();prompt=null;}}
    private boolean editable(){return !closed&&visible&&a.page==Console.PAGE_FILES&&!a.isFinishing()&&!a.isDestroyed()&&a.canEdit();}
    void page(LinearLayout b){
        a.heading(b,"电脑推送");
        LinearLayout card=a.card(b);
        status=a.label(card,"",16,a.secondary);
        LinearLayout row=a.row(card);
        pair=a.button(row,"配对电脑",this::pair);
        toggle=a.switchRow(card,"接收电脑推送",PushService.running());
        toggle.setOnClickListener(view->{
            if(!editable()||pairing)return;
            message="";
            if(PushService.running())PushService.stop();else PushService.start(a);
        });
        forget=a.button(row,"解除配对",()->a.confirm("解除这台电脑的配对？",
            "本机将停止接收并移除配对信息。已收文件保留。在电脑端解除设备可同时撤回待发任务。","解除",()->{
            PushService.stop();store.forget();message="";render();
        }));
        offer=a.label(card,"",16,a.text);
        LinearLayout actions=a.row(card);decisions=actions;
        a.highlight(a.button(actions,"接收文件",()->respond(true)),true);
        a.button(actions,"拒收",()->respond(false));
        inbox=a.add(b,a.column(),Console.FILL,Console.WRAP,0,0);
        a.info(b,"电脑打开「启动仪表推送」，在这里配对。支持同一 Wi-Fi、手机热点和可互通的跨网 HTTPS 地址。开启后切到桌面也能收提示。");
        a.info(b,"收到提示后停车确认。文件先在应用内校验，保存到下载目录后可用系统文件管理器打开。不会自动安装。");
        resume();
    }
    void render(){
        if(!visible||closed||status==null||a.page!=Console.PAGE_FILES)return;
        boolean linked=store.paired(),on=PushService.running();
        pair.setVisibility(linked?View.GONE:View.VISIBLE);
        pair.setEnabled(!pairing);a.highlight(pair,!pairing);
        toggle.setVisibility(linked?View.VISIBLE:View.GONE);toggle.setChecked(on);
        forget.setVisibility(linked?View.VISIBLE:View.GONE);
        status.setText(!message.isEmpty()&&!linked?message:linked?"本机编号　"+store.id()+"\n"+PushService.state:"尚未配对 · 仅接收已配对电脑的文件");
        presented=PushService.pending;
        decisions.setVisibility(presented==null?View.GONE:View.VISIBLE);
        offer.setVisibility(presented==null?View.GONE:View.VISIBLE);
        if(presented!=null)offer.setText(presented.description());
        if(revision!=PushService.revision){revision=PushService.revision;drawFiles();}
    }
    private void respond(boolean yes){
        if(!editable()||presented==null||presented!=PushService.pending)return;
        if(yes&&!store.room(presented)){a.toast("暂存已满，请先移除不用的暂存文件");return;}
        PushService.decide(presented,yes);
    }
    private void pair(){
        if(!editable()||pairing||store.paired())return;
        EditText host=new EditText(a);
        host.setHint("例如 192.168.1.10:8743");
        host.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);host.setSingleLine(true);
        host.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        host.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("配对电脑")
            .setMessage("输入电脑推送页的 HTTPS 地址。只填主机名或 IP 时，默认端口为 8743。")
            .setView(host).setPositiveButton("读取指纹",null).setNegativeButton("取消",null).show();
        prompt=d;d.getButton(-1).setOnClickListener(v->{
            if(!editable()||pairing)return;
            URI uri;
            try{uri=StationTransport.address(host.getText().toString());}
            catch(IOException bad){host.setError(bad.getMessage());return;}
            dismiss();pairing=true;message="正在读取电脑证书…";render();
            new Thread(()->{
                try{
                    X509Certificate cert=StationTransport.inspect(uri);
                    String fp=StationTransport.fingerprint(cert);
                    StationTransport client=new StationTransport(uri,cert);
                    PushService.hello(client);
                    a.runOnUiThread(()->{
                        pairing=false;message="";render();
                        if(editable()&&!store.paired())verify(uri,cert,client,fp);
                    });
                }catch(Exception fail){failure("读取指纹",fail);}
            },"QH certificate").start();
        });
    }
    static String grouped(String fp){return fp.substring(0,4)+" "+fp.substring(4,8)+" "+fp.substring(8,12);}
    private void verify(URI uri,X509Certificate cert,StationTransport client,String fp){
        EditText code=new EditText(a);
        code.setSingleLine(true);code.setHint("电脑显示的 8 位配对码");
        code.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);code.setSaveEnabled(false);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("核对指纹　"+grouped(fp))
            .setMessage("请与电脑页面逐组核对，完全一致才输入配对码。配对成功后开启接收，可从通知栏停止。")
            .setView(code).setNegativeButton("取消",null).setNeutralButton("完整指纹",null).setPositiveButton("一致，配对",null).show();
        prompt=d;
        d.getButton(-3).setOnClickListener(v->a.alert("SHA-256",fp));
        d.getButton(-1).setOnClickListener(v->{
            if(!editable()||pairing||store.paired())return;
            String pin=code.getText().toString();
            if(!pin.matches("[0-9]{8}")){code.setError("请输入八位数字");return;}
            code.setText("");dismiss();pairing=true;message="正在配对…";render();
            new Thread(()->{
                try{
                    store.remember(uri,cert,client.pair(pin));
                    a.runOnUiThread(()->{
                        pairing=false;message="";render();
                        if(editable())PushService.start(a);
                    });
                }catch(Exception fail){failure("配对",fail);}
            },"QH pairing").start();
        });
    }
    private void failure(String step,Exception cause){
        String reason=PushService.reason(cause);
        IssueLog.add(a,"电脑推送",step,reason,cause);
        a.runOnUiThread(()->{pairing=false;message=reason;render();});
    }

    private void drawFiles(){
        inbox.removeAllViews();
        java.util.List<PushStore.Item> items=store.items();
        if(items.isEmpty())return;
        a.heading(inbox,"已校验的暂存文件　"+items.size()+" / "+PushStore.MAX);
        for(PushStore.Item item:items){
            LinearLayout card=a.card(inbox);
            a.label(card,item.description(),16,a.text);
            LinearLayout row=a.row(card);
            if(Build.VERSION.SDK_INT>=29)a.button(row,"保存到下载目录",()->save(item,null));
            a.button(row,"选择保存位置",()->choose(item));
            if(ReceivedFile.apk(item.name)&&!item.kind.equals("update")&&Build.VERSION.SDK_INT>=29)
                a.button(card,"保存并打开安装器",()->{
                    if(saving||!editable())return;
                    saving=true;ApkHandoff.request(a,store.file(item),item.name,this::editable,()->saving=false);
                });
            LinearLayout manage=a.row(card);
            if(ReceivedFile.apk(item.name))a.button(manage,"检查仪表更新",()->{
                if(saving||!editable())return;
                a.showPage(Console.PAGE_UPDATES);a.updater.receive(store.file(item),item.hash);
            });
            a.button(manage,"移除暂存",()->{
                if(saving||!editable())return;
                a.confirm("移除应用内暂存？","已保存到下载目录或其他位置的副本会保留。","移除",()->{
                    if(saving)return;
                    if(!store.delete(item))a.toast("移除失败，请稍后再试");
                    revision=-1;render();
                });
            });
        }
    }
    private void choose(PushStore.Item item){
        if(saving||!editable())return;
        choosing=item.id;
        try{
            a.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(ReceivedFile.mime(item.name)).putExtra(Intent.EXTRA_TITLE,item.name),SAVE);
        }catch(RuntimeException blocked){
            choosing="";a.toast("系统没有保存位置选择器，可直接保存到下载目录");
            IssueLog.add(a,"电脑推送","保存","系统未提供保存器",blocked);
        }
    }
    boolean result(int request,int result,Intent data){
        if(request!=SAVE)return false;
        PushStore.Item item=store.item(choosing);choosing="";
        if(item!=null&&result==Activity.RESULT_OK&&data!=null&&data.getData()!=null&&a.canEdit())save(item,data.getData());
        return true;
    }
    private void save(PushStore.Item item,Uri uri){
        if(saving||closed||!a.canEdit())return;
        saving=true;a.toast("正在保存…");
        LocalFiles.background(()->{
            String result;
            try{
                if(uri==null)ReceivedFile.downloads(a,store.file(item),item.name);
                else ReceivedFile.copy(a,store.file(item),uri);
                result=uri==null?"已保存至 Download/Qinghuan":"文件已保存";
            }catch(Exception error){
                result="保存失败，请检查空间或更换保存方式";
                IssueLog.add(a,"电脑推送","保存",result,error);
            }
            String text=result;
            a.runOnUiThread(()->{saving=false;if(!closed)a.toast(text);});
        });
    }
}
