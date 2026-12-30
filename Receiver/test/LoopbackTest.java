package local.menglong.transfer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Optional real TCP test. Both ends are on loopback and use deterministic test bytes. */
public final class LoopbackTest {
    private static int checks;
    private static void check(boolean ok,String name){
        if(!ok)throw new AssertionError(name);
        checks++;
    }
    private static String exchange(ServerSocket server,Inbox box,String header,byte[] bytes,AtomicInteger progress)throws Exception{
        ExecutorService e=Executors.newSingleThreadExecutor();
        try {
            Future<Void> request=e.submit(()->{
                try(Socket s=server.accept()){
                    check(s.getInetAddress().isLoopbackAddress(),"loopback client");
                    s.setSoTimeout(6000);
                    box.receive(s.getInputStream(),s.getOutputStream(),n->{
                        check(n>=progress.get()&&n<=100,"monotone progress");
                        progress.set(n);
                    });
                }
                return null;
            });
            try(Socket c=new Socket(server.getInetAddress(),server.getLocalPort())){
                c.setSoTimeout(7000);
                OutputStream out=c.getOutputStream();
                boolean retired=box.stopped||box.accepted!=null;
                for(String line:header.split("\r\n",-1)){
                    if(line.isEmpty())break;
                    out.write((line+"\r\n").getBytes(StandardCharsets.US_ASCII));
                    if(retired){out.flush();Thread.sleep(3);}
                }
                out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                for(int n=0;n<bytes.length;n+=3117)out.write(bytes,n,Math.min(3117,bytes.length-n));
                out.flush();c.shutdownOutput();
                ByteArrayOutputStream result=new ByteArrayOutputStream();
                InputStream in=c.getInputStream();byte[] b=new byte[512];
                for(int n;(n=in.read(b))>=0;)result.write(b,0,n);
                request.get(8,TimeUnit.SECONDS);
                return result.toString(header.startsWith("POST /take ")?"ISO-8859-1":"UTF-8");
            }
        }finally{e.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        File tmp=new File(args[0],"loopback.tmp");
        try(ServerSocket server=new ServerSocket(0,2,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(5000);
            String host="127.0.0.1:"+server.getLocalPort();
            String get="GET / HTTP/1.1\r\nHost: "+host+"\r\n\r\n";
            for(String file:new String[]{"布局 1.json","测试音频.wav","自学习仪表（仪表）[1].apk"}){
                Inbox i=new Inbox(tmp,host);
                AtomicInteger progress=new AtomicInteger();
                String page=exchange(server,i,get,new byte[0],progress);
                check(page.startsWith("HTTP/1.1 200")&&page.contains("发送到车机")&&!page.contains(i.pin),"landing page");
                byte[] body=file.endsWith(".json")?"{\"说明\":\"样例\"}".getBytes(StandardCharsets.UTF_8):new byte[2*1024*1024+191];
                if(!file.endsWith(".json"))new Random(145L).nextBytes(body);
                if(file.endsWith(".apk")&&args.length>1)body=Files.readAllBytes(new File(args[1]).toPath());
                String req=InboxTest.post(i,file,"").replace("Length: 0","Length: "+body.length);
                String response=exchange(server,i,req,body,progress);
                check(response.startsWith("HTTP/1.1 200")&&response.contains("请在车机上确认"),"receipt");
                check(file.equals(i.accepted)&&progress.get()==100,"file and progress");
                check(Arrays.equals(Files.readAllBytes(tmp.toPath()),body),"identical bytes");
                check(exchange(server,i,get,new byte[0],progress).startsWith("HTTP/1.1 410"),"single use");
                Inbox send=new Inbox(tmp,host,file);progress.set(0);
                String sent=exchange(server,send,TransferTest.request(host,send.pin),new byte[0],progress);
                check(sent.startsWith("HTTP/1.1 200")&&sent.contains("Content-Disposition: attachment"),"one file authorized");
                check(Arrays.equals(sent.substring(sent.indexOf("\r\n\r\n")+4).getBytes(StandardCharsets.ISO_8859_1),body),"returned file");
                check(progress.get()==100&&file.equals(send.accepted),"sender confirmed");
                check(exchange(server,send,get,new byte[0],progress).startsWith("HTTP/1.1 410"),"sent and closed");
                Files.delete(tmp.toPath());
                System.out.println("PASS two-way TCP loopback "+file+" ("+body.length+" bytes), exact contents, closed to second receipt");
            }
        }finally{Files.deleteIfExists(tmp.toPath());}
        System.out.println("LoopbackTest PASS ("+checks+" checks, including variable progress events)");
    }
}
