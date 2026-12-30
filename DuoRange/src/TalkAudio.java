package local.menglong.duorange;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import java.io.*;
import java.util.Arrays;

/** All I/O runs on the single short-lived voice worker. No disk writes for live speech. */
final class TalkAudio implements VoiceHub.Device {
    static final class Failure extends IOException {Failure(String note){super(note);}}
    private final Context app;
    private final SharedPreferences prefs;
    private final AudioManager manager;
    TalkAudio(Context ctx){
        app=ctx;manager=ctx.getSystemService(AudioManager.class);
        prefs=ctx.getSharedPreferences(RangeService.PREF,Context.MODE_PRIVATE);
    }
    void issue(String action,String why){local.menglong.transfer.IssueLog.add(app,"车外音频",action,why);}
    private static long now(){return SystemClock.elapsedRealtime();}
    private void microphoneReady()throws Failure{
        if(app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)
            throw new Failure("请先在应用内授权麦克风");
        if(manager==null||manager.isMicrophoneMute())throw new Failure("麦克风不可用或已静音");
    }
    private static boolean usable(VoiceHub.Job job){return job.active(now());}
    static boolean allowed(boolean preview,AudioDeviceInfo preferred,AudioDeviceInfo actual){
        if(actual==null||!actual.isSink())return false;
        if(preview)return actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER||
            actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE||
            actual.getType()==AudioDeviceInfo.TYPE_BUILTIN_EARPIECE||
            actual.getType()==AudioDeviceInfo.TYPE_WIRED_HEADPHONES||
            actual.getType()==AudioDeviceInfo.TYPE_WIRED_HEADSET||
            actual.getType()==AudioDeviceInfo.TYPE_BUS&&!SoundPlayer.exteriorBus(actual);
        return SpeakerRoutes.same(preferred,actual)&&SpeakerRoutes.outputKind(actual);
    }
    private static void mute(AudioTrack track){
        try{track.setVolume(0);}catch(RuntimeException ignored){}
    }
    private static void verify(AudioTrack track,AudioDeviceInfo preferred,boolean preview)throws Failure{
        if(!allowed(preview,preferred,track.getRoutedDevice())){
            mute(track);throw new Failure(preview?"无法确认车内试听通道":"车外输出未接通或已改变，已停止");
        }
    }
    private AudioTrack output(int rate,AudioDeviceInfo preferred,boolean preview,VoiceHub.Job job)throws Failure{
        int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<1)throw new Failure("系统不支持此播放格式");
        AudioTrack t=new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(Math.max(min,rate/10)).build();
        boolean ready=false;
        try{
            if(t.getState()!=AudioTrack.STATE_INITIALIZED||t.setVolume(0)!=AudioTrack.SUCCESS)
                throw new Failure("不能静音准备音频");
            if(!preview&&!t.setPreferredDevice(preferred))throw new Failure("车机拒绝车外音频路由");
            t.play();
            byte[] silence=new byte[Math.min(min,rate/20)];
            long until=now()+800;
            while(usable(job)){
                if(t.write(silence,0,silence.length,AudioTrack.WRITE_NON_BLOCKING)<0)throw new Failure("音频通道启动失败");
                if(allowed(preview,preferred,t.getRoutedDevice()))break;
                if(now()>=until)break;
                SystemClock.sleep(10);
            }
            verify(t,preferred,preview);
            if(preview&&SpeakerRoutes.same(SoundPlayer.manualRoute(app,prefs),t.getRoutedDevice()))
                throw new Failure("当前媒体通道是已选外放，不能车内试听");
            ready=true;return t;
        }finally{if(!ready)t.release();}
    }
    private static void write(AudioTrack track,byte[] data,int offset,int length,VoiceHub.Job job,
                              AudioDeviceInfo preferred,boolean preview)throws Failure{
        long started=now();
        while(length>0&&usable(job)){
            verify(track,preferred,preview);
            if(!job.requested())return;
            int n=track.write(data,offset,length,AudioTrack.WRITE_NON_BLOCKING);
            if(n<0||now()-started>500)throw new Failure("音频输出中断");
            if(n==0){SystemClock.sleep(4);continue;}
            offset+=n;length-=n;
        }
    }
    private static void close(AudioTrack speaker){
        if(speaker==null)return;
        mute(speaker);
        try{speaker.pause();speaker.flush();}catch(RuntimeException ignored){}
        try{speaker.release();}catch(RuntimeException ignored){}
    }
    private void unmute(AudioTrack output,VoiceHub.Job job,AudioDeviceInfo preferred,boolean preview)throws Failure{
        verify(output,preferred,preview);
        float level=job.mode==VoiceHub.Mode.TEST?.07f:preview?.20f:Math.max(1,Math.min(60,prefs.getInt("outVolume",15)))/100f;
        if(usable(job)&&output.setVolume(level)!=AudioTrack.SUCCESS)throw new Failure("无法设置输出音量");
    }
    private void play(VoiceHub.Job job,boolean preview,AudioDeviceInfo preferred)throws IOException{
        VoiceBank.Audio sample=job.mode==VoiceHub.Mode.TEST?testTone():job.sample();
        if(!usable(job))return;
        AudioTrack track=output(sample.rate,preferred,preview,job);
        try{
            if(!usable(job))return;
            unmute(track,job,preferred,preview);
            job.update(job.mode==VoiceHub.Mode.TEST?"短测试音 · 请核对扬声器":preview?"车内试听中":"常用语车外播放中");
            int step=sample.rate/25; // 20 ms of 16-bit mono.
            for(int i=0;i<sample.bytes.length&&usable(job);i+=step)
                write(track,sample.bytes,i,Math.min(sample.bytes.length-i,step),job,preferred,preview);
            // Drain only while still authorized. Prompt cancellation discards queued frames.
            long until=now()+Math.min(500,50+1000L*track.getBufferSizeInFrames()/sample.rate);
            while(usable(job)&&now()<until){
                verify(track,preferred,preview);SystemClock.sleep(8);
            }
        }finally{close(track);}
    }
    private static AudioRecord recorder(boolean live)throws Failure{
        for(int hz:new int[]{48000,16000,44100}){
            int min=AudioRecord.getMinBufferSize(hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<1)continue;
            try{
                AudioRecord audio=new AudioRecord(live?MediaRecorder.AudioSource.VOICE_COMMUNICATION:MediaRecorder.AudioSource.MIC,
                    hz,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(min*2,hz/10));
                if(audio.getState()==AudioRecord.STATE_INITIALIZED)return audio;
                audio.release();
            }catch(IllegalArgumentException unsupported){/* Try another supported rate. */}
        }
        throw new Failure("无法打开麦克风，请检查设备或占用状态");
    }
    private VoiceBank.Audio capture(VoiceHub.Job job,boolean live,AudioDeviceInfo preferred)throws IOException{
        microphoneReady();
        AudioRecord mic=recorder(live);
        AudioTrack speaker=null;
        int rate=mic.getSampleRate();
        byte[] block=new byte[rate/25];
        ByteArrayOutputStream draft=live?null:new ByteArrayOutputStream(rate*2);
        try{
            if(!usable(job))return null;
            if(live)speaker=output(rate,preferred,false,job);
            if(!usable(job)||job.finish)return null;
            microphoneReady();mic.startRecording();
            if(mic.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new Failure("麦克风被占用");
            if(live)unmute(speaker,job,preferred,false);
            job.update(live?"按住喊话中 · 松开即停":"正在录制 · 0 秒");
            long began=now(),lastInput=began,nextCheck=began;
            boolean signal=false,monitor=Build.VERSION.SDK_INT>=29;int seconds=0,limit=rate*2*VoiceBank.SECONDS;
            while(usable(job)&&!job.finish&&now()-began<VoiceBank.SECONDS*1000L){
                if(now()>=nextCheck){
                    microphoneReady();nextCheck=now()+250;
                    if(monitor)try{
                        AudioRecordingConfiguration c=mic.getActiveRecordingConfiguration();
                        if(c!=null&&c.isClientSilenced())throw new Failure("系统已暂停麦克风，请检查通话或其他录音");
                    }catch(NullPointerException|UnsupportedOperationException noMonitor){
                        // Some audio services do not expose a recording configuration list.
                        // Keep checking permission, mic mute, actual reads and route.
                        monitor=false;
                    }
                    if(live)verify(speaker,preferred,false);
                }
                int n=mic.read(block,0,block.length,AudioRecord.READ_NON_BLOCKING);
                if(n<0||now()-lastInput>1500)throw new Failure("未收到麦克风数据");
                if(n==0){SystemClock.sleep(5);continue;}
                if(!usable(job)||job.finish)break;
                lastInput=now();
                if(live)write(speaker,block,0,n,job,preferred,false);
                else{
                    int take=Math.min(n,limit-draft.size())&~1;
                    if(!signal)for(int i=0;i+1<take;i+=2){
                        int level=(short)((block[i]&255)|(block[i+1]<<8));
                        if(Math.abs(level)>8){signal=true;break;}
                    }
                    draft.write(block,0,take);
                    int value=draft.size()/(2*rate);
                    if(value!=seconds){seconds=value;job.update("正在录制 · "+value+" 秒");}
                    if(draft.size()>=limit)break;
                }
            }
            if(live||!job.requested())return null;
            if(draft.size()<rate/2)throw new Failure("录音过短，请重新录制");
            if(!signal)throw new Failure("录音没有有效声音，请检查麦克风");
            return new VoiceBank.Audio(rate,draft.toByteArray());
        }finally{
            close(speaker);
            try{mic.stop();}catch(RuntimeException ignored){}
            try{mic.release();}catch(RuntimeException ignored){}
            Arrays.fill(block,(byte)0);
        }
    }
    private static VoiceBank.Audio testTone()throws IOException{
        int rate=48000,n=rate/2;byte[] wave=new byte[n*2];
        for(int j=0;j<n;j++){
            int value=(int)(12000*Math.sin(2*Math.PI*640*j/rate)*Math.min(1,Math.min(j,n-j)/800d));
            wave[2*j]=(byte)value;wave[2*j+1]=(byte)(value>>8);
        }
        return new VoiceBank.Audio(rate,wave);
    }
    @Override public VoiceBank.Audio run(VoiceHub.Job job)throws IOException{
        if(job.mode==VoiceHub.Mode.TEST){
            if(!SpeakerRoutes.candidate(job.candidate))throw new Failure("所选设备不可用");
            play(job,false,job.candidate);return null;
        }
        boolean live=job.mode==VoiceHub.Mode.LIVE,record=job.mode==VoiceHub.Mode.RECORD;
        boolean preview=job.mode==VoiceHub.Mode.PREVIEW;
        AudioDeviceInfo target=live||job.mode==VoiceHub.Mode.PHRASE?SoundPlayer.manualRoute(app,prefs):null;
        if((live||job.mode==VoiceHub.Mode.PHRASE)&&target==null)
            throw new Failure("未找到可用的车外扬声器，请在车辆外放页核对");
        if(live||record)return capture(job,live,target);
        play(job,preview,target);return null;
    }
}
