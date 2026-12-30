package local.menglong.duorange;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import java.util.Locale;
import javax.net.ssl.*;

/** One paired HTTPS origin. No redirects, shared trust changes or credentials during discovery. */
final class StationTransport {
    static final class Status extends IOException {
        final int code;
        Status(int code){super("HTTP "+code);this.code=code;}
    }
    static URI address(String input)throws IOException{
        String value=input==null?"":input.trim();
        if(!value.contains("://"))value="https://"+value;
        try{
            URI u=new URI(value);
            if(value.length()>300||!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||
                u.getHost().isEmpty()||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||
                !("".equals(u.getRawPath())||"/".equals(u.getRawPath()))||u.getRawAuthority().endsWith(":")||
                u.getPort()==0||u.getPort()>65535||u.getHost().contains("%"))throw new IOException("请填写电脑 HTTPS 地址和端口");
            return new URI("https",null,u.getHost().toLowerCase(Locale.ROOT),u.getPort()==-1?8743:u.getPort(),"/",null,null);
        }catch(URISyntaxException bad){throw new IOException("电脑地址格式无效");}
    }
    static String fingerprint(X509Certificate cert)throws GeneralSecurityException{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        StringBuilder result=new StringBuilder(64);
        for(byte b:hash)result.append(String.format(Locale.ROOT,"%02X",b&255));
        return result.toString();
    }
    static X509Certificate certificate(byte[] data)throws GeneralSecurityException{
        if(data==null||data.length==0||data.length>32768)throw new CertificateException();
        return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(data));
    }
    private static final class Discovery implements X509TrustManager {
        volatile X509Certificate leaf;
        @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        @Override public void checkClientTrusted(X509Certificate[] chain,String type)throws CertificateException{throw new CertificateException();}
        @Override public void checkServerTrusted(X509Certificate[] chain,String type)throws CertificateException{
            if(chain!=null&&chain.length>0)leaf=chain[0];
            // Fail the handshake deliberately. This socket never sends an HTTP request.
            throw new CertificateException("Discovery only");
        }
    }
    static X509Certificate inspect(URI base)throws IOException,GeneralSecurityException{
        URI addr=address(base.toASCIIString());
        Discovery discovery=new Discovery();
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,new TrustManager[]{discovery},null);
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress(addr.getHost(),addr.getPort()),8500);
            socket.setSoTimeout(8500);
            try(SSLSocket ssl=(SSLSocket)ctx.getSocketFactory().createSocket(socket,addr.getHost(),addr.getPort(),true)){
                try{ssl.startHandshake();throw new CertificateException("Discovery must fail closed");}
                catch(IOException fail){if(discovery.leaf==null)throw fail;}
            }
        }
        discovery.leaf.checkValidity();
        return certificate(discovery.leaf.getEncoded());
    }
    private final URI base;
    private final SSLSocketFactory tls;
    private final UpdateTransport io=new UpdateTransport();
    private volatile HttpsURLConnection active;
    StationTransport(URI uri,X509Certificate cert)throws IOException,GeneralSecurityException{
        base=address(uri.toASCIIString());cert.checkValidity();
        // Only the explicitly compared leaf is a trust anchor for this client.
        KeyStore trust=KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null,null);trust.setCertificateEntry("paired",cert);
        TrustManagerFactory f=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(trust);
        X509TrustManager delegate=null;
        for(TrustManager m:f.getTrustManagers())if(m instanceof X509TrustManager)delegate=(X509TrustManager)m;
        if(delegate==null)throw new CertificateException();
        final X509TrustManager pkix=delegate;
        X509TrustManager exact=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return pkix.getAcceptedIssuers();}
            public void checkClientTrusted(X509Certificate[] chain,String type)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] chain,String type)throws CertificateException{
                if(chain==null||chain.length==0||!cert.equals(chain[0]))throw new CertificateException("Computer certificate changed");
                cert.checkValidity();pkix.checkServerTrusted(chain,type);
            }
        };
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,new TrustManager[]{exact},null);tls=ctx.getSocketFactory();
    }
    void cancel(){
        io.cancel();
        HttpsURLConnection c=active;
        if(c!=null)new Thread(c::disconnect,"QH push cancel").start();
    }
    static boolean token(String value){return value!=null&&value.matches("[A-Za-z0-9_-]{43}");}
    static boolean job(String value){return value!=null&&value.matches("[a-f0-9]{32}");}
    private HttpsURLConnection begin(String route,String token,String body)throws IOException{
        io.check();
        if(token!=null&&!token(token))throw new IOException("配对信息无效");
        HttpsURLConnection c=(HttpsURLConnection)base.resolve("v1/"+route).toURL().openConnection(Proxy.NO_PROXY);
        active=c;
        c.setSSLSocketFactory(tls); // Platform HTTPS hostname verification stays enabled.
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);
        c.setConnectTimeout(8500);c.setReadTimeout(route.equals("wait")?33000:16000);
        c.setRequestProperty("User-Agent","QinghuanPush/1");
        c.setRequestProperty("Accept-Encoding","identity");
        if(token!=null)c.setRequestProperty("Authorization","Bearer "+token);
        io.check();
        if(body!=null){
            c.setRequestMethod("POST");c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json");
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(bytes.length);
            try(OutputStream out=c.getOutputStream()){out.write(bytes);}
        }
        int code=c.getResponseCode();
        if(code!=200&&!(code==204&&route.equals("wait")))throw new Status(code);
        if(c.getContentEncoding()!=null&&!"identity".equalsIgnoreCase(c.getContentEncoding()))throw new IOException("响应编码无效");
        io.check();return c;
    }
    private void close(){
        HttpsURLConnection c=active;active=null;if(c!=null)c.disconnect();
    }
    private String request(String path,String token,String body)throws IOException{
        try{
            HttpsURLConnection c=begin(path,token,body);
            if(c.getResponseCode()==204)return null;
            if(c.getContentLengthLong()>4096)throw new IOException("响应过长");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){io.copy(in,bytes,4096,-1,null,null,System.nanoTime());}
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        }finally{close();}
    }
    String hello()throws IOException{return request("hello",null,null);}
    String pair(String code)throws IOException{
        if(code==null||!code.matches("[0-9]{8}"))throw new IOException("需要八位配对码");
        return request("pair",null,"{\"pin\":\""+code+"\"}");
    }
    String sendReport(String token,String payload)throws IOException{
        if(!token(token)||payload==null||payload.getBytes(StandardCharsets.UTF_8).length>49152)
            throw new IOException("诊断信息无效");
        return request("diagnostics",token,payload);
    }
    String waitForOffer(String token)throws IOException{return request("wait",token,null);}
    String pending(String token,String uid)throws IOException{
        if(!job(uid))throw new IOException();
        return request("item/"+uid,token,null);
    }
    String acknowledge(String token,String uid,String state)throws IOException{
        if(!job(uid)||state==null||!state.matches("received|failed|declined"))throw new IOException();
        return request("ack",token,"{\"id\":\""+uid+"\",\"status\":\""+state+"\"}");
    }
    void download(String token,String uid,long size,String hash,File destination,UpdateTransport.Progress progress)throws IOException{
        if(!job(uid)||size<1||size>268435456||hash==null||!hash.matches("[a-f0-9]{64}"))throw new IOException("文件信息无效");
        boolean complete=false;
        try{
            HttpsURLConnection c=begin("file/"+uid,token,null);
            if(c.getContentLengthLong()!=size)throw new IOException("文件大小不符");
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(destination)){
                io.copy(in,out,size,size,hash,progress,System.nanoTime());out.getFD().sync();
            }
            io.check();complete=true;
        }finally{
            close();
            if(!complete)destination.delete();
        }
    }
}
