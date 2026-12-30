package local.menglong.transfer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class InboxTest {
    static int checks;
    static void test(boolean ok){if(!ok)throw new AssertionError("Inbox test "+(checks+1));checks++;}
    static String query(Inbox i,String request)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        i.receive(new ByteArrayInputStream(request.getBytes(StandardCharsets.US_ASCII)),out,n->test(n>=0&&n<=100));
        return out.toString("UTF-8");
    }
    static String post(Inbox i,String file,String payload)throws IOException{
        return "POST /receive HTTP/1.1\r\nHost: "+i.host+"\r\nOrigin: http://"+i.host+
            "\r\nX-Code: "+i.pin+"\r\nX-Name: "+URLEncoder.encode(file,"UTF-8")+"\r\nContent-Length: "+payload.length()+"\r\n\r\n"+payload;
    }
    public static void main(String[] args)throws IOException{
        String host="192.168.8.2:4321";
        File f=new File(args[0],"data.tmp");
        Inbox i=new Inbox(f,host);
        test(i.pin.length()==8&&i.pin.matches("[0-9]{8}"));
        test(Inbox.privateIp(InetAddress.getByAddress(new byte[]{10,1,1,3})));
        test(!Inbox.privateIp(InetAddress.getByAddress(new byte[]{127,0,0,1})));
        test(!Inbox.privateIp(InetAddress.getByAddress(new byte[]{1,2,3,4})));
        String page=query(i,"GET / HTTP/1.1\r\nHost: "+host+"\r\n\r\n");
        test(page.contains("发送到车机")&&!page.contains(i.pin));
        test(query(i,"GET /list HTTP/1.1\r\nHost: "+host+"\r\n\r\n").contains("404"));
        String req=post(i,"猛龙 仪表.json","{\"v\":1}");
        test(query(i,req.replace("Origin: http://","Origin: https://")).contains("403"));
        test(query(i,req.replace("Host: "+host,"Host: nope")).contains("403"));
        test(query(i,req.replace("X-Name:","Transfer-Encoding: chunked\r\nX-Name:")).contains("403"));
        test(query(i,req.replace("X-Name:","Host: "+host+"\r\nX-Name:")).contains("400"));
        for(String s:new String[]{"a.exe","../aa.mp4","file.gif.php","a.js","x\u0000.txt","abc/abc.png","a\\n.lrc","/foo.mp3",".hidden.jpg","a\u202ejpg.png"})
            test(query(i,post(i,s,"abc")).contains("413"));
        test(query(i,req.replace("Length: 7","Length: 66000")).contains("413"));
        try{query(i,req.substring(0,req.length()-3));throw new AssertionError();}catch(EOFException ok){test(!f.exists());}
        test(i.accepted==null);
        test(query(i,req).contains("200 OK")&&i.accepted.equals("猛龙 仪表.json"));
        test(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8).equals("{\"v\":1}"));
        test(query(i,req).contains("410"));
        test(f.delete());
        i=new Inbox(f,host);
        for(int j=0;j<5;j++)test(query(i,post(i,"a.png","abc").replace(i.pin,"wrong")).contains("403"));
        test(i.stopped&&!f.exists());
        test("清欢.apk".equals(Inbox.receivedName("清欢.apk.1"))&&"X.APK".equals(Inbox.receivedName("X.APK.102")));
        test(Inbox.limit(Inbox.receivedName("../x.apk.1"))==0&&Inbox.limit(Inbox.receivedName("x.apk.exe"))==0&&Inbox.limit(Inbox.receivedName("x.apk.0000"))==0);
        test(Inbox.limit("x.MP4")==0&&Inbox.limit("歌.lrc")==0&&Inbox.limit("校准.jpg")==32*1024*1024&&Inbox.limit("提醒.wav")==16*1024*1024);
        System.out.println("InboxTest PASS ("+checks+" checks, in-memory stream fixture)");
    }
}
