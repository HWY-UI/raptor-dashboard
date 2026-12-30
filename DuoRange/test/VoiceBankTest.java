package local.menglong.duorange;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import javax.sound.sampled.*;

/** Desktop-only tests are compiled separately from the APK and the instrumentation package. */
public final class VoiceBankTest {
    static int checks;
    static void check(boolean value,String what){if(!value)throw new AssertionError(what);checks++;}
    interface Operation {void run()throws Exception;}
    static void reject(Operation operation,String note)throws Exception{
        try{operation.run();throw new AssertionError(note);}catch(IOException|IllegalArgumentException wanted){checks++;}
    }
    public static void main(String[] args)throws Exception{
        File root=new File(args[0]);VoiceBank bank=new VoiceBank(root);
        Random random=new Random(430L);
        for(int i=0;i<VoiceBank.SLOTS;i++){
            final int id=i,rate=new int[]{48000,16000,44100}[i%3];
            int bytes=i<3?rate/2:rate*2*30;
            byte[] data=new byte[bytes];random.nextBytes(data);
            String title="请稍等 "+i;
            check(bank.list()[i]==null,"empty");
            bank.save(i,title,new VoiceBank.Audio(rate,data));
            File file=new File(root,"phrases/voice"+i+".wav");
            check(file.length()==VoiceBank.HEADER+bytes,"bounded clip");
            try(AudioInputStream decoded=AudioSystem.getAudioInputStream(file)){
                check(decoded.getFormat().getChannels()==1&&decoded.getFormat().getSampleSizeInBits()==16&&
                    decoded.getFormat().getSampleRate()==rate&&!decoded.getFormat().isBigEndian(),"independent WAV parser");
                check(Arrays.equals(decoded.readAllBytes(),data),"identical wave samples");
            }
            VoiceBank after=new VoiceBank(root);
            check(after.list()[i].title.equals(title)&&after.list()[i].seconds()==(i<3?1:30),"title and length after process restart");
            check(Arrays.equals(after.read(i).bytes,data),"restored samples");
            bank.save(id,"新名字",bank.read(id));check(Arrays.equals(after.read(i).bytes,data),"rename retains all bytes");
            for(String invalid:new String[]{"","  ","\u0000","名称\n其他","abc\u202e","01234567891234567"}){
                reject(()->bank.save(id,invalid,new VoiceBank.Audio(rate,data)),"bad title");
                check(bank.list()[id].title.equals("新名字"),"bad edit preserves earlier clip");
            }
        }
        check(Arrays.stream(bank.list()).allMatch(Objects::nonNull),"six clips");
        reject(()->bank.read(-1),"slot below range");reject(()->bank.delete(6),"slot above range");
        reject(()->new VoiceBank.Audio(8000,new byte[16000]),"unsupported rate");
        reject(()->new VoiceBank.Audio(16000,new byte[7998]),"too short");
        reject(()->new VoiceBank.Audio(48000,new byte[48000*60+2]),"too long");
        reject(()->new VoiceBank.Audio(48000,new byte[48001]),"odd size");
        File broken=new File(root,"phrases/voice0.wav");
        byte[] original=Files.readAllBytes(broken.toPath());
        for(int i:new int[]{0,4,8,12,16,20,22,24,28,32,34,36,40,44,48,52,120,124,128,132,136,140,original.length-1}){
            byte[] copy=original.clone();copy[i]^=2;Files.write(broken.toPath(),copy);
            reject(()->bank.read(0),"tampering "+i);
        }
        for(int n=0;n<VoiceBank.HEADER;n++){
            Files.write(broken.toPath(),Arrays.copyOf(original,n));
            reject(()->bank.read(0),"truncation "+n);check(bank.list()[0]==null,"broken slot hidden");
        }
        check(bank.list()[1]!=null,"others retained");
        for(int i=0;i<VoiceBank.SLOTS;i++)bank.delete(i);
        check(Arrays.stream(bank.list()).allMatch(Objects::isNull),"delete");
        System.out.println("VoiceBankTest PASS "+checks+" checks, 6 private slots, standard WAV, rename, restart, bounds, checksum and deletion");
    }
}
