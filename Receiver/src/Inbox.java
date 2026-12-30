package local.menglong.transfer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

/** Foreground, one file, one direction. Only a user-selected snapshot can be retrieved. */
final class Inbox {
    private static final String HEADER="<!doctype html><html lang=zh-CN><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"+
        "<title>清欢收件</title><style>*{box-sizing:border-box}body{margin:8vh auto;padding:18px;max-width:520px;color:#e5f6f4;background:#10191a;font:17px/1.65 system-ui}"+
        "small{color:#8cdec9}input,button{display:block;width:100%;padding:15px;font:inherit;color:inherit;background:#223236;border:0;border-radius:14px;margin:8px 0 23px}"+
        "button{background:#87e6cc;color:#082724;font-weight:bold}p{color:#b5c6c9}#pin{font-size:23px;letter-spacing:.27em}progress{width:100%;accent-color:#83dfc8}</style>"+
        "<small>自学习仪表　·　清欢定制</small>";
    static final String PAGE=HEADER+"<h1>发送到车机</h1><p>仅在可信的个人局域网使用。单次接收一个文件，传输未加密，请勿发送隐私资料。</p>"+
        "<label>输入车机显示的 8 位接收码<input id=pin type=password inputmode=numeric maxlength=8 autocomplete=off></label>"+
        "<label>选择 APK、布局、照片、音频或文档<input id=f type=file></label>"+
        "<p>APK / ZIP 至多 256 MB，照片或 PDF 32 MB，音频 16 MB，TXT 2 MB，布局 64 KB。</p><button id=send>发送文件</button><progress id=bar value=0 max=100></progress><p id=result role=status>请保持车机接收页面在前台。</p>"+
        "<script>const el=id=>document.getElementById(id),r=el('result'),b=el('send');b.onclick=()=>{const f=el('f').files[0],pin=el('pin').value;"+
        "if(!/^\\d{8}$/.test(pin)||!f||!f.size||f.size>268435456){r.textContent='请提供 8 位接收码和支持的文件';return}"+
        "b.disabled=true;r.textContent='文件传输中';const x=new XMLHttpRequest();x.open('POST','/receive');x.setRequestHeader('X-Code',pin);"+
        "x.setRequestHeader('X-Name',encodeURIComponent(f.name));x.upload.onprogress=e=>{if(e.lengthComputable)el('bar').value=e.loaded/e.total*100};"+
        "x.onload=()=>{r.textContent=x.responseText;b.disabled=x.status===200;if(x.status===200)el('pin').value=''};"+
        "x.onerror=()=>{r.textContent='连接结束，请检查车机接收状态';b.disabled=false};x.send(f)}</script></html>";
    static final String PICKUP=HEADER+"<h1>接收文件</h1><p>只可获取对方本次选中的一个文件。请使用可信的局域网，传输未加密。</p>"+
        "<label>输入发送端显示的 8 位取件码<input id=pin type=password inputmode=numeric maxlength=8 autocomplete=off></label>"+
        "<button id=get>下载文件</button><p id=result role=status>请保持发送端页面在前台。</p>"+
        "<script>const el=id=>document.getElementById(id),r=el('result'),b=el('get');b.onclick=async()=>{const pin=el('pin').value;"+
        "if(!/^\\d{8}$/.test(pin)){r.textContent='请输入 8 位取件码';return}b.disabled=true;r.textContent='正在接收…';"+
        "try{const resp=await fetch('/take',{method:'POST',headers:{'X-Code':pin},body:''});"+
        "if(!resp.ok){r.textContent=await resp.text();b.disabled=false;return}"+
        "const data=await resp.blob(),a=document.createElement('a');a.href=URL.createObjectURL(data);"+
        "a.download=decodeURIComponent(resp.headers.get('X-Name'));a.textContent='保存 '+a.download;"+
        "el('pin').value='';r.textContent='已接收。若没有自动下载，请点击 ';r.append(a);a.click()}"+
        "catch(e){b.disabled=false;r.textContent='接收未完成，请重新建立传输'}};</script></html>";
    interface Sink {void progress(int percent);}
    final String pin,host,sendName;
    final File temp;
    interface Feedback {void error(String event);}
    Feedback feedback;
    private void issue(String event){if(feedback!=null)feedback.error(event);}
    private int errors;
    volatile boolean stopped;
    volatile String accepted;
    Inbox(File destination,String host){this(destination,host,null);}
    Inbox(File destination,String host,String name){
        temp=destination;this.host=host;this.sendName=name;
        if(name!=null&&(destination.length()<1||destination.length()>limit(name)))throw new IllegalArgumentException();
        pin=String.format(Locale.ROOT,"%08d",new SecureRandom().nextInt(100000000));
    }
    static boolean privateIp(InetAddress addr){
        return addr instanceof Inet4Address&&addr.isSiteLocalAddress()&&!addr.isLoopbackAddress()&&!addr.isAnyLocalAddress();
    }
    // WeChat and desktop browsers sometimes append a numeric duplicate suffix to an APK.
    static String receivedName(String name){
        if(name==null||name.length()>154)return name;
        if(name.matches("(?i).+\\.apk\\.[0-9]{1,3}"))return name.substring(0,name.lastIndexOf('.'));
        return name;
    }
    static int limit(String file){
        if(file==null||file.length()>150||file.getBytes(StandardCharsets.UTF_8).length>240||file.startsWith(".")||
            !file.equals(file.trim())||file.contains("..")||file.lastIndexOf('.')<1)return 0;
        for(int i=0;i<file.length();i++){
            char c=file.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||"/\\:*?\"<>|".indexOf(c)>=0)return 0;
        }
        switch(file.substring(file.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)){
            case "json":return 64*1024;
            case "apk":case "zip":return 256*1024*1024;
            case "txt":return 2*1024*1024;
            case "pdf":
            case "jpg":case "png":case "jpeg":case "webp":case "gif":return 32*1024*1024;
            case "mp3":case "ogg":case "m4a":case "wav":case "flac":return 16*1024*1024;
            default:return 0;
        }
    }
    private static void reply(OutputStream out,int code,String value)throws IOException{
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        String header="HTTP/1.1 "+code+(code==200?" OK":" Rejected")+"\r\nConnection: close\r\nCache-Control: no-store\r\n"+
            "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'\r\n"+
            "Referrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nContent-Type: "+
            (PAGE.equals(value)||PICKUP.equals(value)?"text/html":"text/plain")+"; charset=UTF-8\r\nContent-Length: "+bytes.length+"\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();
    }
    private static String[] head(InputStream in)throws IOException{
        StringBuilder header=new StringBuilder();
        while(header.length()<8192){
            int n=in.read();if(n<0||n>126||n<32&&n!=10&&n!=13)return null;
            header.append((char)n);
            int length=header.length();
            if(n==10&&length>=4&&header.substring(length-4).equals("\r\n\r\n"))return header.toString().split("\r\n");
        }
        return null;
    }
    void receive(InputStream source,OutputStream out,Sink listener)throws IOException{
        BufferedInputStream in=new BufferedInputStream(source,32768);
        String[] lines=head(in);
        // Even a retired code needs a complete bounded header before the socket closes.
        // Otherwise a fragmented GET can be reset while its sender is still writing.
        if(stopped||accepted!=null){reply(out,410,"接收已结束");return;}
        if(lines==null||lines.length<2){issue("请求格式错误");reply(out,400,"无效请求");return;}
        Map<String,String> h=new HashMap<>();
        for(int i=1;i<lines.length;i++){
            int colon=lines[i].indexOf(':');
            if(colon<1||h.put(lines[i].substring(0,colon).trim().toLowerCase(Locale.ROOT),lines[i].substring(colon+1).trim())!=null){
                reply(out,400,"请求头无效");return;
            }
        }
        if(!host.equals(h.get("host"))||h.containsKey("transfer-encoding")){
            issue("访问地址或传输方式不匹配");reply(out,403,"请使用接收页显示的地址");return;
        }
        if(lines[0].equals("GET / HTTP/1.1")){reply(out,200,sendName==null?PAGE:PICKUP);return;}
        if(!lines[0].equals(sendName==null?"POST /receive HTTP/1.1":"POST /take HTTP/1.1")){reply(out,404,"请访问接收首页");return;}
        if(!("http://"+host).equals(h.get("origin"))){issue("浏览器来源校验失败");reply(out,403,"来源不匹配");return;}
        if(!pin.equals(h.get("x-code"))){
            if(++errors>=5)stopped=true;issue("传输码核对失败");
            reply(out,403,stopped?"接收已关闭，请在车机重新开始":"传输码错误");return;
        }
        if(sendName!=null){
            if(!"0".equals(h.getOrDefault("content-length","0"))){reply(out,400,"无效请求");return;}
            send(out,listener);return;
        }
        String name;
        int length;
        try{
            name=receivedName(URLDecoder.decode(h.getOrDefault("x-name",""),"UTF-8"));
            length=Integer.parseInt(h.getOrDefault("content-length",""));
        }catch(IllegalArgumentException bad){reply(out,400,"文件信息无效");return;}
        if(length<1||length>limit(name)||length+10485760L>temp.getParentFile().getUsableSpace()){
            String why=limit(name)==0?"文件名或类型不支持":length<1||length>limit(name)?"空文件或超过大小限制":"存储空间不足";
            issue(why);reply(out,413,why);return;
        }
        boolean complete=false;
        try{
            try(FileOutputStream dest=new FileOutputStream(temp)){
                int read=0,last=-1;
                byte[] block=new byte[65536];
                while(read<length){
                    if(stopped)throw new InterruptedIOException();
                    int n=in.read(block,0,Math.min(length-read,block.length));
                    if(n<=0)throw new EOFException();
                    dest.write(block,0,n);read+=n;
                    int percent=(int)(read*100L/length);
                    if(percent!=last){last=percent;listener.progress(percent);}
                }
                dest.getFD().sync();
            }
            if(stopped)throw new InterruptedIOException();
            complete=true;accepted=name;
        }finally{if(!complete)temp.delete();}
        reply(out,200,"车机已收到，请在车机上确认文件名并选择保存位置。");
    }
    private void send(OutputStream out,Sink listener)throws IOException{
        long size=temp.length();
        if(size<1||size>limit(sendName)){reply(out,410,"文件已不可用");stopped=true;return;}
        String encoded=URLEncoder.encode(sendName,"UTF-8").replace("+","%20");
        String headers="HTTP/1.1 200 OK\r\nConnection: close\r\nCache-Control: no-store\r\n"+
            "Content-Type: application/octet-stream\r\nX-Content-Type-Options: nosniff\r\n"+
            "Content-Disposition: attachment; filename*=UTF-8''"+encoded+"\r\n"+
            "X-Name: "+encoded+"\r\nContent-Length: "+size+"\r\n\r\n";
        // Retire the code as soon as the authorized response starts, even if its stream breaks.
        stopped=true;
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        try(FileInputStream in=new FileInputStream(temp)){
            byte[] data=new byte[32768];int n,last=-1;long pos=0;
            while(pos<size){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                n=in.read(data,0,(int)Math.min(size-pos,data.length));
                if(n<=0)throw new EOFException();
                out.write(data,0,n);pos+=n;
                int percent=(int)(100*pos/size);
                if(percent!=last){last=percent;listener.progress(percent);}
            }
            out.flush();accepted=sendName;
        }
    }
}
