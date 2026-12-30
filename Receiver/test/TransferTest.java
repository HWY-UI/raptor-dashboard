package local.menglong.transfer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercise the exact production RFCOMM framing with full-duplex streams. There is no radio in this test. */
public final class TransferTest {
    private static int checks;
    private static void ok(boolean b,String message){
        if(!b)throw new AssertionError(message);checks++;
    }
    private static void frame(File in,File out,String label,int length)throws Exception{
        byte[] test=new byte[length];new Random(length).nextBytes(test);Files.write(in.toPath(),test);
        ByteArrayOutputStream wire=new ByteArrayOutputStream();
        try(PipedInputStream toClient=new PipedInputStream(65536);
            PipedOutputStream answer=new PipedOutputStream(toClient);
            PipedInputStream toServer=new PipedInputStream(65536);
            PipedOutputStream packet=new PipedOutputStream(toServer)){
            ExecutorService executor=Executors.newFixedThreadPool(2);
            try{
                AtomicInteger sent=new AtomicInteger(),received=new AtomicInteger();
                Future<String> receiver=executor.submit(()->BluetoothFile.receive(out,toServer,answer,received::set));
                OutputStream tee=new OutputStream(){
                    public void write(int b)throws IOException{packet.write(b);wire.write(b);}
                    public void write(byte[] b,int start,int n)throws IOException{packet.write(b,start,n);wire.write(b,start,n);}
                    public void flush()throws IOException{packet.flush();}
                };
                Future<Void> client=executor.submit(()->{BluetoothFile.send(in,label,toClient,tee,sent::set);return null;});
                client.get(10,TimeUnit.SECONDS);
                ok(label.equals(receiver.get(10,TimeUnit.SECONDS)),"name roundtrip");
                ok(sent.get()==100&&received.get()==100,"both progress indicators");
                ok(Arrays.equals(test,Files.readAllBytes(out.toPath())),"data roundtrip");
            }finally{executor.shutdownNow();}
        }
        Files.delete(out.toPath());
        byte[] valid=wire.toByteArray();
        for(int at:new int[]{0,1,valid.length-33,valid.length-1}){
            byte[] bad=valid.clone();bad[at]^=3;reject(out,bad);
        }
        for(int len:new int[]{0,1,6,valid.length/2,valid.length-1})reject(out,Arrays.copyOf(valid,len));
        System.out.println("PASS Bluetooth stream "+label+" "+length+" bytes, receiver acknowledgement, truncation and integrity checks");
    }
    private static void reject(File out,byte[] wire)throws Exception{
        ByteArrayOutputStream ack=new ByteArrayOutputStream();
        try{
            BluetoothFile.receive(out,new ByteArrayInputStream(wire),ack,v->{});
            throw new AssertionError("bad payload accepted");
        }catch(IOException bad){ok(!out.exists()&&ack.size()==0,"failed receive cleaned, no confirmation");}
    }
    static String request(String host,String code){
        return "POST /take HTTP/1.1\r\nHost: "+host+"\r\nOrigin: http://"+host+
            "\r\nX-Code: "+code+"\r\nContent-Length: 0\r\n\r\n";
    }
    public static void main(String[] args)throws Exception{
        File first=new File(args[0],"transfer-source.tmp"),second=new File(args[0],"transfer-received.tmp");
        try{
            frame(first,second,"数字布局 2.json",65536);
            frame(first,second,"测试音频.wav",2*1024*1024+97);
            frame(first,second,"对位图.png",524289);
            frame(first,second,"自学习仪表（清欢）[1].APK",384137);
            for(String invalid:new String[]{"../x.json","a.exe","x.cmd","a\u0000.wav","a.bat"," .json","f.json"}){
                ByteArrayOutputStream body=new ByteArrayOutputStream();
                DataOutputStream data=new DataOutputStream(body);
                data.writeInt(0x51484631);data.writeUTF(invalid);data.writeLong(70000);
                reject(second,body.toByteArray());
            }
            String host="192.168.12.7:40100",label="分享 23.json";
            byte[] bytes="{\"sample\":12345}".getBytes(StandardCharsets.US_ASCII);
            Files.write(first.toPath(),bytes);Inbox send=new Inbox(first,host,label);
            String get="GET / HTTP/1.1\r\nHost: "+host+"\r\n\r\n";
            String page=InboxTest.query(send,get);
            ok(page.contains("取件码")&&!page.contains(send.pin)&&!page.contains("12345")&&!page.contains("分享 23"),"no secret in landing page");
            String take=request(host,send.pin);
            ok(InboxTest.query(send,take.replace("/take","/receive")).contains("404"),"cannot write through read session");
            ok(InboxTest.query(send,take.replace("Origin: http","Origin: https")).contains("403"),"cross-origin refused");
            ok(InboxTest.query(send,take.replace(send.pin,"wrong")).contains("403")&&send.accepted==null,"bad code");
            String reply=InboxTest.query(send,take);
            ok(reply.startsWith("HTTP/1.1 200")&&reply.endsWith("{\"sample\":12345}")&&reply.contains("X-Name: "),"selected download only");
            ok(label.equals(send.accepted)&&InboxTest.query(send,take).contains("410"),"code consumed");
            ok(Arrays.equals(bytes,Files.readAllBytes(first.toPath())),"source never modified");
            Inbox locked=new Inbox(first,host,label);
            for(int j=0;j<5;j++)InboxTest.query(locked,request(host,"wrong"));
            ok(locked.stopped&&InboxTest.query(locked,request(host,locked.pin)).contains("410"),"lockout");
            System.out.println("TransferTest PASS "+checks+" checks with two-way local streams and restricted LAN pickup");
        }finally{Files.deleteIfExists(first.toPath());Files.deleteIfExists(second.toPath());}
    }
}
