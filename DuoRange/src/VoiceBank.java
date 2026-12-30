package local.menglong.duorange;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.zip.CRC32;

/** Fixed private slots. One atomic WAV file holds the samples, name and checksum together. */
final class VoiceBank {
    static final int SLOTS=6,SECONDS=30,HEADER=140;
    private static final int RIFF=0x46464952,WAVE=0x45564157,FMT=0x20746d66,LIST=0x5453494c,
        INFO=0x4f464e49,INAM=0x4d414e49,CRC=0x43524851,DATA=0x61746164;
    private final File folder;
    VoiceBank(File root){folder=new File(root,"phrases");}
    private File path(int id){
        if(id<0||id>=SLOTS)throw new IllegalArgumentException("无效的常用语编号");
        return new File(folder,"voice"+id+".wav");
    }
    static final class Audio {
        final int rate;
        final byte[] bytes;
        Audio(int hz,byte[] pcm)throws IOException{
            require(pcm!=null&&valid(hz,pcm.length));
            rate=hz;bytes=pcm;
        }
        int seconds(){return (bytes.length+rate*2-1)/(rate*2);}
    }
    static final class Entry {
        final String title;
        final int slot,rate,size,crc;
        Entry(int slot,String text,int rate,int size,int crc){
            this.slot=slot;title=text;this.rate=rate;this.size=size;this.crc=crc;
        }
        int seconds(){return (size+rate*2-1)/(rate*2);}
    }
    static boolean validTitle(String title){
        if(title==null||title.trim().isEmpty()||title.codePointCount(0,title.length())>16||
            title.getBytes(StandardCharsets.UTF_8).length>63)return false;
        for(int i=0;i<title.length();){
            int c=title.codePointAt(i);i+=Character.charCount(c);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT||
               Character.getType(c)==Character.SURROGATE||c==0x2028||c==0x2029)return false;
        }
        return true;
    }
    private static boolean valid(int rate,int size){
        return (rate==48000||rate==16000||rate==44100)&&size>=rate/2&&size<=rate*2*SECONDS&&size%2==0;
    }
    private static void require(boolean ok)throws IOException{if(!ok)throw new IOException("常用语格式无效，请重新录制");}
    private static int sum(byte[] sound){CRC32 crc=new CRC32();crc.update(sound);return (int)crc.getValue();}
    void save(int slot,String name,Audio audio)throws IOException{
        File file=path(slot);
        require(validTitle(name)&&audio!=null&&valid(audio.rate,audio.bytes.length));
        if(!folder.isDirectory()&&!folder.mkdirs()&&!folder.isDirectory())throw new IOException("不能保存常用语");
        byte[] raw=audio.bytes;
        ByteBuffer h=ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(RIFF).putInt(HEADER-8+raw.length).putInt(WAVE).putInt(FMT).putInt(16);
        h.putShort((short)1).putShort((short)1).putInt(audio.rate).putInt(audio.rate*2).putShort((short)2).putShort((short)16);
        h.putInt(LIST).putInt(76).putInt(INFO).putInt(INAM).putInt(64);
        h.put(name.trim().getBytes(StandardCharsets.UTF_8));h.position(120);
        h.putInt(CRC).putInt(4).putInt(sum(raw)).putInt(DATA).putInt(raw.length);
        File temp=File.createTempFile("draft-",".tmp",folder);
        try{
            try(FileOutputStream out=new FileOutputStream(temp)){
                out.write(h.array());out.write(raw);out.getFD().sync();
            }
            Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{if(temp.exists())temp.delete();}
    }
    private static Entry header(int slot,DataInputStream in,long size)throws IOException{
        byte[] h=new byte[HEADER];in.readFully(h);
        ByteBuffer b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        require(b.getInt()==RIFF&&b.getInt()==size-8&&b.getInt()==WAVE&&b.getInt()==FMT&&b.getInt()==16);
        require(b.getShort()==1&&b.getShort()==1);
        int rate=b.getInt();
        require(b.getInt()==rate*2&&b.getShort()==2&&b.getShort()==16);
        require(b.getInt()==LIST&&b.getInt()==76&&b.getInt()==INFO&&b.getInt()==INAM&&b.getInt()==64);
        int last=56;while(last<120&&h[last]!=0)last++;
        require(last<120);
        String name=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(h,56,last-56)).toString();
        require(validTitle(name));
        b.position(120);require(b.getInt()==CRC&&b.getInt()==4);
        int crc=b.getInt();require(b.getInt()==DATA);
        int n=b.getInt();require(valid(rate,n)&&size==n+HEADER);
        return new Entry(slot,name,rate,n,crc);
    }
    Entry[] list(){
        Entry[] result=new Entry[SLOTS];
        for(int i=0;i<SLOTS;i++){
            File file=path(i);if(!file.isFile())continue;
            try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
                result[i]=header(i,in,file.length());
            }catch(IOException invalid){/* The affected slot can be recorded again. */}
        }
        return result;
    }
    Audio read(int slot)throws IOException{
        File file=path(slot);
        try(FileInputStream input=new FileInputStream(file);DataInputStream in=new DataInputStream(input)){
            Entry info=header(slot,in,input.getChannel().size());
            byte[] raw=new byte[info.size];in.readFully(raw);
            require(in.read()==-1&&sum(raw)==info.crc);return new Audio(info.rate,raw);
        }
    }
    void copyConfirmed(Entry chosen,File dest)throws IOException{
        try(FileInputStream src=new FileInputStream(path(chosen.slot));DataInputStream in=new DataInputStream(src)){
            Entry current=header(chosen.slot,in,src.getChannel().size());
            require(current.crc==chosen.crc&&current.size==chosen.size&&current.rate==chosen.rate&&current.title.equals(chosen.title));
            byte[] sample=new byte[current.size];in.readFully(sample);
            require(in.read()==-1&&sum(sample)==current.crc);
            src.getChannel().position(0);
            try(FileOutputStream out=new FileOutputStream(dest)){
                byte[] header=new byte[HEADER];in.readFully(header);
                out.write(header);out.write(sample);out.getFD().sync();
            }
        }
    }
    void delete(int slot)throws IOException{Files.deleteIfExists(path(slot).toPath());}
}
