package local.menglong.transfer;

import android.bluetooth.*;
import android.content.*;
import android.database.Cursor;
import android.net.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.net.*;

/** A single, foreground-only transfer. The system picker is the only source for outgoing data. */
final class TransferJob extends Thread {
    interface Listener {
        void waiting(String title,String address,String help);
        void progress(int percent);
        void done(File pending,String name,String failure);
    }
    private final Context context;
    private final Listener listener;
    private final Uri outgoing;
    private final BluetoothDevice peer;
    private final BluetoothAdapter radio;
    private volatile boolean cancelled;
    private volatile Closeable server,connection,document;
    private volatile Inbox inbox;
    private File file;
    private String name;
    private String phase="准备";
    private final InetAddress address;

    TransferJob(Context c,Listener sink,Uri uri,BluetoothAdapter adapter,BluetoothDevice selected,InetAddress address){
        super("Qinghuan transfer");
        context=c.getApplicationContext();listener=sink;outgoing=uri;radio=adapter;peer=selected;this.address=address;
        if((adapter==null)!=(selected==null))throw new IllegalArgumentException("设备选择无效");
    }
    boolean sending(){return outgoing!=null;}
    void cancelJob(){
        cancelled=true;interrupt();
        Inbox current=inbox;if(current!=null)current.stopped=true;
        new Thread(this::release,"End file transfer").start();
    }
    private static void close(Closeable handle){
        if(handle!=null)try{handle.close();}catch(IOException|RuntimeException ignored){}
    }
    private void release(){close(connection);close(server);close(document);}
    private void check()throws InterruptedIOException{
        if(cancelled||isInterrupted())throw new InterruptedIOException();
    }
    static final class Notice extends IOException {Notice(String text){super(text);}}
    static String selectedName(ContentResolver resolver,Uri uri)throws IOException{
        if(!"content".equals(uri.getScheme()))throw new Notice("请从系统文件选择器选取文件");
        try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){
                String label=Inbox.receivedName(c.getString(0));
                if(label!=null&&label.lastIndexOf('.')<0&&"application/vnd.android.package-archive".equals(resolver.getType(uri)))label+=".apk";
                if(Inbox.limit(label)>0)return label;
            }
        }
        throw new Notice("文件名或类型不支持，请核对 APK、布局、照片、文档或音频的扩展名");
    }
    private void copySelected()throws IOException{
        ContentResolver resolver=context.getContentResolver();
        name=selectedName(resolver,outgoing);
        int max=Inbox.limit(name);long available=file.getParentFile().getUsableSpace()-10485760L;
        check();
        try(InputStream in=resolver.openInputStream(outgoing);FileOutputStream out=new FileOutputStream(file)){
            document=in;check();
            if(in==null)throw new Notice("无法读取文件");
            byte[] b=new byte[32768];int total=0,n;
            while((n=in.read(b))!=-1){
                check();total+=n;
                if(n==0||total>max)throw new Notice("文件为空、读取中断或超出大小限制");
                if(total>available)throw new Notice("临时空间不足");
                out.write(b,0,n);
            }
            if(total==0)throw new Notice("选中的文件为空");
            out.getFD().sync();
        }finally{document=null;}
    }
    private void lan()throws IOException{
        phase="本机网络";
        java.util.List<InetAddress> addresses=LanAddresses.list(context);
        InetAddress addr=address==null?(addresses.isEmpty()?null:addresses.get(0)):address;
        if(addr==null||!addresses.contains(addr))throw new Notice("找不到选定的局域网地址，请连接热点或在传输页选择网卡");
        phase="监听端口";
        try(ServerSocket socket=new ServerSocket(0,2,addr)){
            server=socket;check();
            String host=addr.getHostAddress()+":"+socket.getLocalPort();
            Inbox box=new Inbox(file,host,sending()?name:null);inbox=box;check();
            box.feedback=why->IssueLog.add(context,"局域网","收发校验",why);
            listener.waiting(sending()?"等待对方下载":"等待对方发送","http://"+host+"/",
                (sending()?"取件码　":"接收码　")+box.pin+"　·　10 分钟内有效"+(sending()?"\n"+name:""));
            phase="本地收发";
            while(!cancelled&&!box.stopped&&box.accepted==null){
                try(Socket client=socket.accept()){
                    connection=client;check();
                    if(!Inbox.privateIp(client.getInetAddress()))continue;
                    client.setSoTimeout(12000);
                    box.receive(client.getInputStream(),client.getOutputStream(),listener::progress);
                }catch(IOException failed){
                    if(cancelled||socket.isClosed()||box.stopped)throw failed;
                    if(box.accepted!=null)break;
                    IssueLog.add(context,"局域网","传输中断","连接中断，等候下一次请求",failed);
                }finally{connection=null;}
            }
            check();
            if(box.accepted==null)throw new Notice("连续输错传输码，已关闭连接");
            name=box.accepted;
        }
    }
    private void bluetooth()throws IOException{
        phase="核对配对";
        if(!radio.isEnabled()||peer.getBondState()!=BluetoothDevice.BOND_BONDED)
            throw new Notice("请在系统蓝牙设置中先完成配对");
        BluetoothSocket active;
        if(sending()){
            phase="安全连接";
            listener.waiting("连接已选设备",peer.getName(),name);
            active=peer.createRfcommSocketToServiceRecord(BluetoothFile.SERVICE);
            connection=active;check();active.connect();
        }else{
            phase="等待连接";
            try(BluetoothServerSocket listenerSocket=radio.listenUsingRfcommWithServiceRecord("Qinghuan File",BluetoothFile.SERVICE)){
                server=listenerSocket;check();
                listener.waiting("等待已选设备发送",peer.getName(),"仅接收该配对设备的一个文件，10 分钟有效");
                for(;;){
                    active=listenerSocket.accept();connection=active;check();
                    if(peer.equals(active.getRemoteDevice()))break;
                    close(active);connection=null;
                }
            }
        }
        check();
        if(!peer.equals(active.getRemoteDevice())||peer.getBondState()!=BluetoothDevice.BOND_BONDED)
            throw new Notice("对方设备或配对状态已改变");
        phase=sending()?"发送与确认":"接收与校验";
        if(sending())BluetoothFile.send(file,name,active.getInputStream(),active.getOutputStream(),listener::progress);
        else name=BluetoothFile.receive(file,active.getInputStream(),active.getOutputStream(),listener::progress);
    }
    @Override public void run(){
        Throwable cause=null;String failure=null;boolean complete=false;
        try{
            check();file=File.createTempFile("qh-transfer-",".part",context.getCacheDir());
            if(sending()){phase="读取所选文件";copySelected();}
            check();
            if(peer!=null)bluetooth();else lan();
            check();
            if(!sending()&&ReceivedFile.apk(name)){
                File apk=new File(file.getParentFile(),file.getName()+".apk");
                if(apk.exists()||!file.renameTo(apk))throw new Notice("无法暂存安装包，请检查可用空间");
                file=apk;
            }
            complete=true;
        }catch(Notice expected){cause=expected;failure=expected.getMessage();}
        catch(SecurityException denied){cause=denied;failure="系统未授权访问，请核对文件或连接权限";}
        catch(IOException|RuntimeException failed){
            cause=failed;failure=peer!=null?"蓝牙"+phase+"失败。双方需更新至车机 4.4 和手机 1.4，接收端先开启接收。若系统仅开放音频，请改用局域网。":
                "局域网传输未完成，请核对 Wi-Fi 连接和文件";
        }finally{
            if(!cancelled&&failure!=null)IssueLog.add(context,peer==null?"局域网":"蓝牙",phase,failure,cause);
            release();
            File pending=complete&&!sending()&&!cancelled?file:null;
            if(pending==null&&file!=null)file.delete();
            listener.done(pending,name,cancelled?"已取消传输":failure);
        }
    }
}
