package local.menglong.duorange;

import android.app.AlertDialog;
import android.content.*;
import android.graphics.Typeface;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** Exactly one manually approved upload, with no background queue or forwarding. */
final class DiagnosticSend {
    static final String HOST="raptor-diagnostics.lightoatmeal4096.chatgpt.site";
    private final MainActivity a;
    private final PushStore store;
    private AlertDialog preview;
    private boolean sending,resumed;
    private String pendingResult;
    private static final String RECEIPT="diagnostics.receipt";
    DiagnosticSend(MainActivity owner){a=owner;store=new PushStore(a);}
    void dismiss(){if(preview!=null){preview.dismiss();preview=null;}}
    void resume(){resumed=true;showResult();}
    void pause(){resumed=false;dismiss();}
    void showResult(){
        if(pendingResult==null||!resumed||preview!=null||a.isFinishing()||a.isDestroyed()||
            !a.hasWindowFocus()||a.pref.getBoolean("driveLock",false)||a.srv!=null&&a.srv.moving())return;
        AlertDialog d=new AlertDialog.Builder(a).setTitle("发送诊断").setMessage(pendingResult)
            .setPositiveButton("知道了",null).create();
        pendingResult=null;preview=d;d.setOnDismissListener(ignored->{if(preview==d)preview=null;});d.show();
    }
    void open(){
        if(!a.canEdit()||preview!=null||a.isFinishing()||a.isDestroyed())return;
        if(sending){a.toast("一份诊断正在发送，请稍候");return;}
        String report=DiagnosticReport.create(a);
        String peer=store.paired()?store.id():"";
        String address=peer.isEmpty()?"":store.address();
        LinearLayout body=a.box(true);int pad=a.dp(18);
        body.setPadding(pad,a.dp(4),pad,a.dp(10));
        TextView heading=a.line("发送诊断",21,a.text);heading.setTypeface(Typeface.DEFAULT_BOLD);
        a.add(body,heading,-1,-2,0,0);
        a.info(body,"请核对下方完整报告。仅发送一次，不含车辆位置、油电量、行程、账号或配对密钥。不会提交到 GitHub。");
        ScrollView scroll=new ScrollView(a);
        TextView text=a.line(report,15,a.text);text.setTextIsSelectable(true);
        text.setPadding(pad,pad,pad,pad);scroll.addView(text);scroll.setBackground(a.shape(a.searchBg,14));
        a.add(body,scroll,-1,a.dp(Math.max(126,Math.min(270,a.getResources().getConfiguration().screenHeightDp/3))),0,8);
        a.info(body,"云端收件箱 · 仅维护者可查看，30 天后不可访问。\n"+HOST);
        EditText input=new EditText(a);input.setHint("向维护者索取 12 位收件码");input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);input.setSaveEnabled(false);input.setTextColor(a.text);
        input.setHintTextColor(a.secondary);input.setTextSize(17);
        a.add(body,input,-1,a.dp(50),0,0);
        Button cloud=a.button(body,"确认发送到云端",()->{
            if(!a.canEdit()||preview==null||sending)return;
            String code=input.getText().toString();
            if(!code.matches("[0-9]{12}")){input.setError("请输入 12 位数字收件码");return;}
            input.setText("");dismiss();submit(report,code,"","");
        });
        a.highlight(cloud,true);
        if(!peer.isEmpty()){
            a.info(body,"也可以只发到已配对电脑 · "+address+" · 编号 "+peer+"\n电脑端仅保留在本次会话，无需云端收件码。");
            a.button(body,"确认发送到已配对电脑",()->{
                if(!a.canEdit()||preview==null||sending)return;
                if(!peer.equals(store.id())||!address.equals(store.address())){dismiss();a.toast("配对有变化，请重新核对");return;}
                input.setText("");dismiss();submit(report,null,peer,address);
            });
        }
        String last=a.pref.getString(RECEIPT,"");
        if(!last.isEmpty())a.info(body,"最近成功发送　"+last);
        LinearLayout choices=a.row(body);
        a.button(choices,"仅保存本机",()->{
            if(!a.canEdit()||preview==null)return;
            dismiss();a.files.sendDocument("diagnostics","Raptor-diagnostic.txt",report);
        });
        a.button(choices,"取消",this::dismiss);
        ScrollView wrapper=new ScrollView(a);wrapper.addView(body);
        AlertDialog d=new AlertDialog.Builder(a).setView(wrapper).create();preview=d;
        d.setOnDismissListener(ignored->{if(preview==d)preview=null;});
        d.show();d.getWindow().setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels-a.dp(18),a.dp(665)),-2);
    }
    private static String receipt(String result)throws Exception{
        JSONObject obj=new JSONObject(result);
        String id=obj.getString("id");
        if(!obj.getBoolean("ok")||!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
            throw new IOException("invalid receipt");
        return id.substring(0,8).toUpperCase(Locale.ROOT);
    }
    private void submit(String report,String code,String peer,String address){
        if(sending)return;
        sending=true;a.toast("正在发送已确认的诊断…");
        new Thread(()->{
            boolean cloud=code!=null;
            String result;
            try{
                if(report.getBytes(StandardCharsets.UTF_8).length>DiagnosticReport.MAX_BYTES)throw new IOException();
                JSONObject body=new JSONObject().put("report",report);
                String response;
                if(cloud)response=sendCloud(body.put("code",code).toString());
                else{
                    String token=store.token();StationTransport client=store.client();
                    if(!peer.equals(store.id())||!address.equals(store.address())||!token.equals(store.token()))throw new IOException();
                    response=client.sendReport(token,body.toString());
                }
                String id=receipt(response);
                a.pref.edit().putString(RECEIPT,(cloud?"云端":"电脑")+" · "+id).apply();
                result=(cloud?"云端收件箱":"已配对电脑")+"已收到诊断\n回执编号　"+id+"\n请把编号告知维护者。";
            }catch(StationTransport.Status error){
                if(cloud&&error.code==403)result="收件码已失效、已使用或不正确。请核对或索取新的收件码。";
                else if(!cloud&&error.code==404)result="电脑助手不支持收件，请升级电脑助手。";
                else if(!cloud&&error.code==401)result="电脑配对已失效，请重新配对。";
                else if(!cloud&&error.code==409)result="电脑诊断收件箱已满，请先清理。";
                else result="提交未确认，服务返回 "+error.code+"。可先保存到本机。";
            }catch(Exception e){result="未收到回执，请核对网络并联系维护者确认。不会自动重发。";}
            String message=result;
            a.runOnUiThread(()->{
                sending=false;pendingResult=message;
                showResult();
            });
        },"Send approved report").start();
    }
    static String sendCloud(String json)throws IOException{
        byte[] bytes=json.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>49152)throw new IOException("report too large");
        HttpsURLConnection c=(HttpsURLConnection)new URL("https://"+HOST+"/api/submit").openConnection();
        try{
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setConnectTimeout(9000);c.setReadTimeout(12000);
            c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(bytes.length);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("User-Agent","RaptorDiagnostics/1");
            try(OutputStream out=c.getOutputStream()){out.write(bytes);}
            int status=c.getResponseCode();if(status!=200)throw new StationTransport.Status(status);
            ByteArrayOutputStream answer=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){
                new UpdateTransport().copy(in,answer,1024,-1,null,null,System.nanoTime());
            }
            return answer.toString("UTF-8");
        }finally{c.disconnect();}
    }
}
