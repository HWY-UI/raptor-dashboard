package local.menglong.duorange;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.*;

/** One local audio lane, shared by the main page and the independent overlay.
 * Screen ownership prevents a late UP or a page pause from ending a different press. */
final class VoiceHub {
    enum Mode { LIVE, PHRASE, RECORD, PREVIEW, TEST }
    interface Device {VoiceBank.Audio run(Job job)throws IOException;}
    interface Tested {void result(boolean ok,String note);}
    interface Capture {void ready(VoiceBank.Audio audio,String result);}
    private static VoiceHub shared;
    static VoiceHub get(Context context){
        if(shared==null){
            Context app=context.getApplicationContext();
            shared=new VoiceHub(new VoiceBank(app.getFilesDir()),new TalkAudio(app));
        }
        return shared;
    }
    final VoiceBank bank;
    private VoiceBank.Entry[] entries;
    private final Device device;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<Runnable> listeners=new ArrayList<>();
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(0,1,3,TimeUnit.SECONDS,
        new LinkedBlockingQueue<Runnable>(),task->new Thread(task,"Qinghuan voice"));
    private volatile Job active;
    private boolean writing;
    String status="按住喊话，松开停止";
    int revision;
    VoiceHub(VoiceBank bank,Device device){this.bank=bank;this.device=device;}
    VoiceBank.Entry[] entries(){
        if(entries==null)entries=bank.list();
        return entries;
    }
    void listen(Runnable listener){if(!listeners.contains(listener))listeners.add(listener);}
    void unlisten(Runnable listener){listeners.remove(listener);}
    private void notifyViews(){for(Runnable listener:new ArrayList<>(listeners))listener.run();}
    void message(String value){status=value;notifyViews();}
    boolean busy(){return active!=null;}
    boolean recording(){return active!=null&&active.mode==Mode.RECORD;}
    boolean live(){return active!=null&&active.mode==Mode.LIVE;}
    boolean phraseActive(){return active!=null&&active.mode==Mode.PHRASE;}
    boolean playing(int slot){return active!=null&&active.mode==Mode.PHRASE&&active.slot==slot;}
    boolean testing(){return active!=null&&active.mode==Mode.TEST;}
    boolean preview(){return active!=null&&active.mode==Mode.PREVIEW;}
    boolean owns(Object owner){return active!=null&&active.owner==owner;}
    boolean writing(){return writing;}

    final class Job implements Runnable {
        final Object owner;
        final Mode mode;
        final int slot;
        final VoiceBank.Audio draft;
        final Capture completion;
        final long requested=SystemClock.elapsedRealtime();
        volatile boolean finish;
        AudioDeviceInfo candidate;Tested report;
        Job(Object source,Mode kind,int index,VoiceBank.Audio sample,Capture result){
            owner=source;mode=kind;slot=index;draft=sample;completion=result;
        }
        boolean requested(){return active==this;}
        boolean active(long now){
            return mode==Mode.LIVE?AudioGate.voiceAllowed(requested(),requested,now):
                requested()&&now>=requested&&now-requested<(VoiceBank.SECONDS+5)*1000L;
        }
        void update(String state){main.post(()->{if(requested())message(state);});}
        VoiceBank.Audio sample()throws IOException{return draft!=null?draft:bank.read(slot);}
        @Override public void run(){
            if(!requested())return;
            VoiceBank.Audio result=null;String reason;boolean passed=false;
            try{
                result=device.run(this);
                if(mode==Mode.RECORD&&result==null&&requested())throw new TalkAudio.Failure("录音过短，请重新录制");
                passed=true;
                reason=mode==Mode.TEST?"测试音已发送，请核对实际声音":mode==Mode.RECORD?"录音完成，可试听或保存":mode==Mode.LIVE?"本次喊话已结束，按住可继续":"播放结束";
            }catch(IOException e){reason=e instanceof TalkAudio.Failure?e.getMessage():"常用语文件不可用，请重新录制";}
            catch(SecurityException e){reason="系统未允许使用麦克风或音频设备";}
            catch(RuntimeException e){reason="音频设备暂不可用，请检查权限和输出设备";}
            final VoiceBank.Audio audio=result;
            final String text=reason;final boolean ok=passed;
            if(!ok&&device instanceof TalkAudio)((TalkAudio)device).issue(mode.name(),reason);
            main.post(()->{
                if(!requested())return;
                active=null;message(text);
                if(completion!=null)completion.ready(audio,text);
                if(report!=null)report.result(ok,text);
            });
        }
    }
    private void begin(Job next,String note){
        // Preempt the former session, but release its actual devices before opening new ones.
        Job previous=active;active=next;
        if(previous!=null)worker.remove(previous);
        message(note);worker.execute(next);
    }
    void probe(Object source,AudioDeviceInfo candidate,Tested result){
        if(busy()||writing||!SpeakerRoutes.candidate(candidate))return;
        Job next=new Job(source,Mode.TEST,-1,null,null);
        next.candidate=candidate;next.report=result;
        begin(next,"正在静音核对输出通路");
    }
    boolean press(Object source){
        if(recording())return false;
        begin(new Job(source,Mode.LIVE,-1,null,null),"正在连接车外扬声器");return true;
    }
    void release(Object source){if(owns(source)&&live())stop();}
    void quick(Object source,int slot){
        if(recording()||live()||writing||slot<0||slot>=VoiceBank.SLOTS)return;
        if(playing(slot)){stop();return;}
        if(entries()[slot]==null){message("请先保存常用语");return;}
        begin(new Job(source,Mode.PHRASE,slot,null,null),"准备播放 · "+entries()[slot].title);
    }
    void record(Object source,Capture callback){
        if(recording()||live()||writing)return;
        begin(new Job(source,Mode.RECORD,-1,null,callback),"准备录制常用语");
    }
    void finishRecording(Object source){if(owns(source)&&recording())active.finish=true;}
    void audition(Object source,int slot,VoiceBank.Audio data){
        if(recording()||live()||writing)return;
        if(owns(source)&&preview()){stop();return;}
        begin(new Job(source,Mode.PREVIEW,slot,data,null),"准备车内试听");
    }
    void stop(Object source){if(owns(source))stop();}
    void stop(){
        Job old=active;if(old==null)return;
        active=null;worker.remove(old);message(old.mode==Mode.RECORD?"已取消录音":"已停止");
    }
    interface Written {void done(boolean success);}
    void write(int slot,String title,VoiceBank.Audio samples,boolean delete,Written callback){
        if(writing||recording()||live()){callback.done(false);return;}
        if(!delete&&!VoiceBank.validTitle(title)){callback.done(false);return;}
        stop();writing=true;
        worker.execute(()->{
            boolean saved=false;
            try{
                if(delete)bank.delete(slot);
                else bank.save(slot,title,samples==null?bank.read(slot):samples);
                saved=true;
            }catch(IOException|RuntimeException error){/* The old file stays in place. */}
            boolean ok=saved;VoiceBank.Entry[] list=bank.list();
            main.post(()->{
                writing=false;entries=list;revision++;
                message(ok?(delete?"已删除常用语":"常用语已保存在本机"):"保存失败，请检查文件和空间");
                callback.done(ok);
            });
        });
    }
}
