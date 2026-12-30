package local.menglong.duorange;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import javax.net.ssl.HttpsURLConnection;

/** A bounded HTTPS request. No account tokens, vehicle readings or persistent connection. */
final class UpdateTransport {
    static final int MANIFEST_MAX=32*1024,APK_MAX=96*1024*1024;
    private static final int TIMEOUT=12000;
    static final String PROJECT="https://github.com/HWY-UI/raptor-dashboard/releases/";
    static final String GITHUB=PROJECT+"latest/download/latest.json";
    private static final String STORE="release-assets.githubusercontent.com";
    private static final String ASSET_PREFIX="/github-production-release-asset/1517899701/";
    private static final String VERSION="(?:0|[1-9][0-9]{0,5})(?:\\.(?:0|[1-9][0-9]{0,5})){2}";
    static URI githubApk(String name,String file)throws IOException{
        if(!name.matches(VERSION)||!file.equals("raptor-dashboard-"+name+".apk"))
            throw new IOException("GitHub 正式版文件名或版本不匹配");
        return URI.create(PROJECT+"download/v"+name+"/"+file);
    }
    private static boolean githubDownload(URI u){
        String url=u.toASCIIString();
        if(!url.startsWith(PROJECT+"download/v"))return false;
        String[] parts=url.substring((PROJECT+"download/v").length()).split("/",-1);
        if(parts.length!=2)return false;
        try{return githubApk(parts[0],parts[1]).equals(u);}catch(IOException invalid){return false;}
    }
    // GitHub redirects release assets to short-lived signed links. Only this repository's
    // canonical HTTPS URLs can use that exception. Never persist or log a signed location.
    static URI redirect(URI initial,URI from,String location)throws IOException{
        boolean feed=GITHUB.equals(initial.toASCIIString());
        if(!feed&&!githubDownload(initial))return resolve(initial,resolve(from,location).toASCIIString());
        if(location==null||location.isEmpty()||location.length()>4096||location.indexOf('\\')>=0)
            throw new IOException("GitHub 跳转地址无效");
        URI next;
        try{next=from.resolve(location);}catch(IllegalArgumentException invalid){throw new IOException("GitHub 跳转地址无效");}
        if(!"https".equalsIgnoreCase(next.getScheme())||next.getHost()==null||next.getUserInfo()!=null||
           next.getFragment()!=null||port(next)!=443||!next.normalize().equals(next)||next.getRawPath()==null)
            throw new IOException("GitHub 跳转地址无效");
        if(feed&&initial.equals(from)&&next.toASCIIString().startsWith(PROJECT+"download/v")&&
            next.toASCIIString().substring((PROJECT+"download/v").length()).matches(VERSION+"/latest\\.json"))return next;
        if("github.com".equalsIgnoreCase(from.getHost())&&STORE.equalsIgnoreCase(next.getHost())&&
            next.getRawPath().startsWith(ASSET_PREFIX)&&
            next.getRawPath().substring(ASSET_PREFIX.length()).matches("[A-Za-z0-9_-]{1,128}"))return next;
        throw new IOException("GitHub 下载来源不匹配");
    }
    private volatile boolean cancelled;
    private volatile HttpsURLConnection current;
    interface Progress {void onBytes(long count);}
    private static final char[] HEX="0123456789abcdef".toCharArray();

    static URI address(String value)throws IOException{
        if(value==null||value.length()>2048||!value.equals(value.trim()))throw new IOException("更新地址无效");
        try{
            URI uri=new URI(value);
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getHost().isEmpty()||
                uri.getUserInfo()!=null||uri.getFragment()!=null||uri.getPort()==0||uri.getPort()>65535||
                uri.getRawPath()==null||!uri.getRawPath().startsWith("/")||uri.getRawPath().endsWith("/")||
                !uri.normalize().equals(uri)||value.indexOf('\\')>=0)
                throw new IOException("请填写完整的 HTTPS 文件地址，不含账号、密码或片段");
            return uri;
        }catch(URISyntaxException bad){throw new IOException("更新地址格式无效");}
    }
    static URI resolve(URI source,String value)throws IOException{
        if(value==null||value.trim().isEmpty()||value.length()>2048)throw new IOException("缺少安装包地址");
        final URI target;
        try{target=address(source.resolve(value).toASCIIString());}
        catch(IllegalArgumentException bad){throw new IOException("下载地址无效");}
        if(!source.getHost().equalsIgnoreCase(target.getHost())||port(source)!=port(target))
            throw new IOException("更新文件必须和清单位于同一 HTTPS 站点");
        return target;
    }
    private static int port(URI uri){return uri.getPort()<0?443:uri.getPort();}
    void cancel(){
        cancelled=true;
        // disconnect can block on the platform TLS worker. Never wait for it on the main thread.
        HttpsURLConnection active=current;
        if(active!=null)new Thread(active::disconnect,"Update cancel").start();
    }
    boolean cancelled(){return cancelled||Thread.currentThread().isInterrupted();}
    void check()throws InterruptedIOException{
        if(cancelled())throw new InterruptedIOException("已取消");
    }
    String manifest(URI address)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        receive(address,out,MANIFEST_MAX,-1,null,null);
        try{
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray())).toString();
        }catch(CharacterCodingException bad){throw new IOException("更新清单不是有效的 UTF-8");}
    }
    void download(URI address,File temp,long expected,String hex,Progress progress)throws IOException{
        if(expected<1||expected>APK_MAX)throw new IOException("安装包大小超出范围");
        // The radio may switch from cellular to Wi-Fi during startup. Retry only a
        // transport interruption, never an integrity, origin or certificate failure.
        boolean complete=false;
        try{
            for(int pass=0;pass<2;pass++){
                check();
                try(FileOutputStream out=new FileOutputStream(temp,false)){
                    receive(address,out,APK_MAX,expected,hex,progress);
                    out.getFD().sync();check();complete=true;return;
                }catch(SocketException|SocketTimeoutException|EOFException interrupted){
                    check();
                    if(pass!=0)throw interrupted;
                    if(progress!=null)progress.onBytes(0);
                    try{Thread.sleep(900);}
                    catch(InterruptedException stop){Thread.currentThread().interrupt();check();}
                }
            }
        }finally{if(!complete)temp.delete();}
    }
    private void receive(URI address,OutputStream out,int limit,long expected,String hex,Progress progress)throws IOException{
        URI initial=address(address.toASCIIString()),next=initial;
        long start=System.nanoTime();
        for(int redirects=0;redirects<=3;redirects++){
            check();
            if(System.nanoTime()-start>(expected<0?35L:300L)*1000000000L)throw new SocketTimeoutException();
            HttpsURLConnection c=(HttpsURLConnection)next.toURL().openConnection();
            current=c;
            try{
                check();
                c.setConnectTimeout(TIMEOUT);c.setReadTimeout(TIMEOUT);
                c.setInstanceFollowRedirects(false);c.setUseCaches(false);
                c.setRequestProperty("User-Agent","QinghuanUpdate/1");
                c.setRequestProperty("Accept-Encoding","identity");
                c.setRequestProperty("Accept",expected<0?"application/json, application/octet-stream":"application/vnd.android.package-archive, application/octet-stream");
                int code=c.getResponseCode();
                if(code==301||code==302||code==303||code==307||code==308){
                    String to=c.getHeaderField("Location");
                    if(to==null)throw new IOException("更新服务器缺少跳转地址");
                    next=redirect(initial,next,to);continue;
                }
                if(code!=200)throw new IOException("更新服务器返回 HTTP "+code);
                String encoding=c.getContentEncoding();
                if(encoding!=null&&!"identity".equalsIgnoreCase(encoding))throw new IOException("服务器应提供原始文件");
                long length=c.getContentLengthLong();
                if(length>limit||length==0||expected>0&&length>=0&&length!=expected)
                    throw new IOException("下载文件大小不符");
                try(InputStream in=c.getInputStream()){
                    copy(in,out,limit,expected,hex,progress,start);
                }
                return;
            }finally{current=null;c.disconnect();}
        }
        throw new IOException("更新服务器跳转次数过多");
    }
    /** Used both for the transfer and for re-verification while writing the install session. */
    void copy(InputStream input,OutputStream output,long limit,long expected,String hex,Progress progress,long start)throws IOException{
        MessageDigest digest=null;
        if(expected>0){
            try{digest=MessageDigest.getInstance("SHA-256");}
            catch(NoSuchAlgorithmException unavailable){throw new IOException("设备不支持文件校验");}
        }
        byte[] block=new byte[expected<0?4096:32768];long count=0;int n;
        long maxNs=(expected<0?35L:300L)*1000000000L;
        for(;;){
            check();
            if(System.nanoTime()-start>maxNs)throw new SocketTimeoutException();
            n=input.read(block);if(n<0)break;
            check();count+=n;
            if(n==0||count>limit||expected>0&&count>expected)throw new IOException("文件长度超出范围");
            output.write(block,0,n);
            if(digest!=null)digest.update(block,0,n);
            if(progress!=null)progress.onBytes(count);
        }
        check();
        if(count==0||expected>0&&count!=expected)throw new IOException("下载文件不完整");
        if(digest!=null&&!fingerprint(digest.digest()).equalsIgnoreCase(hex))throw new IOException("安装包 SHA-256 校验失败");
    }
    private static String fingerprint(byte[] bytes){
        StringBuilder value=new StringBuilder(bytes.length*2);
        for(byte b:bytes)value.append(HEX[(b&255)>>>4]).append(HEX[b&15]);
        return value.toString();
    }
}
