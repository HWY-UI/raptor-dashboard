package local.menglong.transfer;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** Framing over an authenticated, encrypted RFCOMM link to one selected, bonded peer. */
final class BluetoothFile {
    static final UUID SERVICE=UUID.fromString("3f342a81-921a-46f1-8db1-aa30c8139dec");
    private static final int MAGIC=0x51484631,ACCEPT=0x51484f4b;
    private BluetoothFile(){}
    private static void validate(String name,long size)throws IOException{
        if(size<1||size>Inbox.limit(name))throw new IOException("文件格式或大小不支持");
    }
    static void send(File file,String name,InputStream peer,OutputStream transport,Inbox.Sink progress)throws IOException{
        long size=file.length();validate(name,size);
        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(transport,32768));
        out.writeInt(MAGIC);out.writeUTF(name);out.writeLong(size);out.flush();
        try(InputStream src=new FileInputStream(file)){
            byte[] digest=transfer(src,out,size,progress);
            out.write(digest);out.flush();
        }
        if(new DataInputStream(peer).readInt()!=ACCEPT)throw new IOException("对方未确认文件");
    }
    static String receive(File temp,InputStream transport,OutputStream response,Inbox.Sink progress)throws IOException{
        DataInputStream in=new DataInputStream(new BufferedInputStream(transport,32768));
        boolean completed=false;
        try{
            if(in.readInt()!=MAGIC)throw new IOException("双方传输版本不兼容");
            String name=Inbox.receivedName(in.readUTF());long length=in.readLong();validate(name,length);
            if(temp.getParentFile().getUsableSpace()<length+10485760L)throw new IOException("存储空间不足");
            try(FileOutputStream file=new FileOutputStream(temp)){
                byte[] hash=transfer(in,file,length,progress);
                byte[] expected=new byte[32];in.readFully(expected);
                if(!MessageDigest.isEqual(hash,expected))throw new IOException("传输校验失败");
                file.getFD().sync();
            }
            DataOutputStream out=new DataOutputStream(response);out.writeInt(ACCEPT);out.flush();
            completed=true;return name;
        }finally{if(!completed)temp.delete();}
    }
    private static byte[] transfer(InputStream source,OutputStream destination,long size,Inbox.Sink progress)throws IOException{
        final MessageDigest digest;
        try{digest=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException missing){throw new IOException("缺少文件校验支持");}
        byte[] buffer=new byte[32768];long total=0;int previous=-1;
        while(total<size){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=source.read(buffer,0,(int)Math.min(size-total,buffer.length));
            if(n<=0)throw new EOFException();
            destination.write(buffer,0,n);digest.update(buffer,0,n);
            total+=n;int percent=(int)(100*total/size);
            if(percent!=previous){previous=percent;progress.progress(percent);}
        }
        return digest.digest();
    }
}
