package local.menglong.duorange;

import android.content.*;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import org.json.*;
import java.io.*;
import java.util.*;
import static local.menglong.duorange.Signal.*;

/** Local prompts only. Exterior output needs both a selected and a matching OS audio bus. */
final class SoundPlayer {
    private final RangeService service;
    private final VoiceHub voiceHub;
    private final Runnable voicePriority=this::yieldToManual;
    private void yieldToManual(){
        if(!voiceHub.busy())return;
        if(automaticLock(current))lockResult("手动语音打断自动播放",false);
        queue.clear();
        if(playing){halt();status="手动语音使用中，已暂停应用提示音";}
    }
    private final SharedPreferences pref;
    private final AudioManager manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayDeque<Cue> queue=new ArrayDeque<>();
    private final ArrayList<Rule> rules=new ArrayList<>();
    private final ArrayList<JSONObject> specs=new ArrayList<>();
    private final LockSound lock=new LockSound();
    private final Rule back=new Rule(GEAR,Rule.EQUAL,1,2),
        turnL=new Rule(LEFT,Rule.UP,1,3),turnR=new Rule(RIGHT,Rule.UP,1,3),
        plug=new Rule(PLUG,Rule.UP,1,5),fast=new Rule(FAST,Rule.UP,1,5);
    private MediaPlayer player;
    private TextToSpeech speech;
    private boolean ready,closed,exterior,playing;
    private int generation;
    private long repeat;
    private Cue current;
    private int speechSession;
    private String config="";
    String status="等待触发";
    static final class Cue {
        final String file,text,event;final boolean out,manual;
        final long queued=SystemClock.elapsedRealtime();
        Cue(String file,String text,boolean out,boolean manual){this(file,text,out,manual,"");}
        Cue(String file,String text,boolean out,boolean manual,String event){
            this.file=file;this.text=text;this.out=out;this.manual=manual;this.event=event;
        }
    }
    SoundPlayer(RangeService owner){
        service=owner;pref=owner.pref;manager=owner.getSystemService(AudioManager.class);
        voiceHub=VoiceHub.get(owner);voiceHub.listen(voicePriority);
    }
    static JSONArray list(SharedPreferences p){
        try{return new JSONArray(p.getString("rules","[]"));}catch(JSONException bad){return new JSONArray();}
    }
    static Rule parse(JSONObject o)throws JSONException{
        return new Rule(Signal.valueOf(o.getString("field")),o.getInt("op"),o.getDouble("value"),o.getInt("seconds"));
    }
    static boolean exteriorBus(AudioDeviceInfo d){return SpeakerRoutes.identifiable(d);}
    static ArrayList<AudioDeviceInfo> routes(Context c){
        ArrayList<AudioDeviceInfo> result=new ArrayList<>();
        for(AudioDeviceInfo d:SpeakerRoutes.all(c))if(exteriorBus(d))result.add(d);
        return result;
    }
    static String routeKey(AudioDeviceInfo d){
        String address=SpeakerRoutes.address(d);
        return address!=null&&!address.trim().isEmpty()?address:"name:"+SpeakerRoutes.label(d);
    }
    static AudioDeviceInfo select(List<AudioDeviceInfo> routes,String selected,boolean allowUnique){
        if(selected.isEmpty())return allowUnique&&routes.size()==1?routes.get(0):null;
        AudioDeviceInfo match=null;
        for(AudioDeviceInfo d:routes)if(selected.equals(routeKey(d))){
            if(match!=null)return null;
            match=d;
        }
        return match;
    }
    static AudioDeviceInfo route(Context c,SharedPreferences p){
        return SpeakerRoutes.selected(c,p,false);
    }
    static AudioDeviceInfo manualRoute(Context c,SharedPreferences p){
        return SpeakerRoutes.selected(c,p,true);
    }
    private void compile(){
        String raw=pref.getString("rules","[]");if(raw.equals(config))return;
        config=raw;specs.clear();rules.clear();JSONArray all=list(pref);
        for(int i=0;i<Math.min(all.length(),128);i++)try{
            JSONObject o=all.getJSONObject(i);if(o.optBoolean("enabled",true)){rules.add(parse(o));specs.add(o);}
        }catch(JSONException|IllegalArgumentException ignored){}
    }
    void accept(Engine.Frame f,long now){
        if(pref.getBoolean("sound",false)){
            compile();
            for(int i=0;i<rules.size();i++)if(rules.get(i).observe(f,now))cue(specs.get(i),false);
        }
        if(!pref.getBoolean("exterior",false))return;
        if(lock.edge(f,now)&&pref.getBoolean("outsidelock",false)){
            if(!f.parked(now)||!service.parked())lockResult("未确认停车，未播放",true);
            else if(voiceHub.busy())lockResult("手动语音使用中，未播放",false);
            else if(route(service,pref)==null)lockResult("车外扬声器未选定或已断开",true);
            else if(queue.size()>=6)lockResult("播放队列繁忙，未播放",true);
            else{
                lockResult("已收到上锁信号，等待播放",false);
                outside("lock");
            }
        }
        double selected=f.resolvedGear(pref.getBoolean("reverse",true));
        boolean reversing=selected==1;
        boolean enter=back.observeValue(f,now,selected);
        if(reversing&&Engine.valid(f.speed,0,15)){
            if(enter||repeat>0&&now-repeat>4500){outside("back");repeat=now;}
            else if(repeat==0)repeat=now;
        }else repeat=0;
        boolean turn=turnL.observe(f,now)|turnR.observe(f,now);
        if(turn&&Engine.valid(f.speed,0,30))outside("turn");
        boolean connected=plug.observe(f,now)|fast.observe(f,now);
        if(connected&&f.parked(now))outside("plug");
    }
    private void lockResult(String text,boolean failure){
        LockSound.result(service,pref,text,failure);
    }
    private boolean automaticLock(Cue c){return c!=null&&c.out&&c.event.equals("lock");}
    void stopPreview(){
        queue.removeIf(c->c.manual&&"lock".equals(c.event));
        if(current!=null&&current.manual&&"lock".equals(current.event))finish(generation,"试听已停止");
    }
    private boolean currentCondition(Cue c,long now,boolean starting){
        if(c==null)return false;
        if(!c.out)return true;
        return (!starting||now-c.queued<=2000)&&pref.getBoolean("exterior",false)&&
            pref.getBoolean("outside"+c.event,false)&&AudioGate.allowed(c.event,service.raw,now,
                pref.getBoolean("reverse",true),service.parked());
    }
    void tick(long now){
        if(!queue.isEmpty())queue.removeIf(cue->{
            boolean remove=cue.out&&!currentCondition(cue,now,true);
            if(remove&&automaticLock(cue))lockResult("提示已过期或条件已改变",true);
            return remove;
        });
        if(exterior&&playing){
            if(!currentCondition(current,now,false)){finish(generation,"触发条件已结束");return;}
            if(route(service,pref)==null){if(automaticLock(current))lockResult("车外音频设备已断开",true);reset();status="车外音频设备已断开";}
        }
    }
    void cue(JSONObject o){cue(o,true);}
    private void cue(JSONObject o,boolean manual){
        String type=o.optString("kind","tone");
        String file=type.equals("file")?"rule"+o.optLong("id",0):"";
        enqueue(new Cue(file,type.equals("voice")?o.optString("text",""):"",false,manual));
    }
    void outside(String id){
        if(pref.getBoolean("outside"+id,false))testOutside(id,false);
    }
    void testOutside(String id,boolean inside){
        String key="sound"+id;
        if(!inside){
            if(current!=null&&current.out&&current.event.equals(id))return;
            for(Cue queued:queue)if(queued.out&&queued.event.equals(id))return;
        }
        enqueue(new Cue(LocalFiles.local(service,key).exists()?key:"","",!inside,inside,id));
    }
    void speak(String text){enqueue(new Cue("",text,false,true));}
    private void enqueue(Cue cue){
        if(closed||voiceHub.busy())return;
        if(!pref.getBoolean("audioQueue",true)){halt();queue.clear();}
        if(queue.size()>=6)return;
        queue.addLast(cue);next();
    }
    private void next(){
        if(closed||playing)return;
        long now=SystemClock.elapsedRealtime();
        while(!queue.isEmpty()&&!currentCondition(queue.peekFirst(),now,true))
            if(automaticLock(queue.removeFirst()))lockResult("等待播放时事件过期",true);
        if(queue.isEmpty())return;
        Cue cue=queue.removeFirst();current=cue;playing=true;exterior=cue.out;int n=++generation;
        float base=pref.getInt(cue.out?"outVolume":"volume",cue.out?15:70)/100f;
        float volume=cue.out?Math.min(.6f,base):Math.min(1,base*(float)Math.pow(10,pref.getInt("audioBoost",0)/20.0));
        boolean complete=pref.getBoolean("audioComplete",true);
        main.postDelayed(()->finish(n,"播放结束"),complete?120000:30000);
        if(!cue.text.isEmpty()){
            if(speech==null){
                int pending=++speechSession;
                String selected=pref.getString("soundEngine","");
                try{
                    speech=new TextToSpeech(service,result->main.post(()->{
                        if(closed||speech==null||speechSession!=pending)return;
                        try{
                            ready=result==TextToSpeech.SUCCESS&&speech.setLanguage(Locale.SIMPLIFIED_CHINESE)>=0;
                            if(ready&&speech.getVoice()!=null&&speech.getVoice().isNetworkConnectionRequired()){
                                ready=false;
                                for(Voice voice:speech.getVoices())if(voice!=null&&!voice.isNetworkConnectionRequired()&&
                                    voice.getLocale().getLanguage().equals("zh")&&speech.setVoice(voice)==TextToSpeech.SUCCESS){
                                    ready=true;break;
                                }
                            }
                            if(n==generation)voice(n,cue.text,volume);
                        }catch(RuntimeException error){finish(n,"本地语音初始化失败");}
                    }),selected.isEmpty()?null:selected);
                }catch(RuntimeException error){finish(n,"没有可用的中文语音引擎");}
            }else voice(n,cue.text,volume);
            return;
        }
        AudioDeviceInfo dest=cue.out?route(service,pref):null;
        if(cue.out&&dest==null){finish(n,"车机没有提供已选择的车外音频路由");return;}
        try{
            File path=cue.file.isEmpty()?tone(service):LocalFiles.local(service,cue.file);
            if(!path.isFile()){finish(n,"请先导入音效");return;}
            MediaPlayer mp=new MediaPlayer();player=mp;
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if(dest!=null&&!mp.setPreferredDevice(dest)){finish(n,"车机拒绝此输出路由");return;}
            boolean previewLock=cue.manual&&cue.event.equals("lock");
            mp.setVolume(dest==null&&!previewLock?volume:0,dest==null&&!previewLock?volume:0);
            mp.setDataSource(path.getPath());
            mp.setOnCompletionListener(m->{
                if(complete)main.postDelayed(()->finish(n,"播放完成"),170);
                else finish(n,"播放完成");
            });
            mp.setOnErrorListener((m,w,e)->{finish(n,"音频解码失败");return true;});
            mp.setOnPreparedListener(m->{
                if(n!=generation||player!=m)return;
                if(!currentCondition(cue,SystemClock.elapsedRealtime(),true)){finish(n,"提示已失效");return;}
                try{
                    m.start();status="正在播放";
                    if(previewLock){
                        m.addOnRoutingChangedListener(r->verifyPreview(n,m,volume),main);
                        main.postDelayed(()->verifyPreview(n,m,volume),60);
                    }else if(dest!=null){
                        m.addOnRoutingChangedListener(r->verifyRoute(n,m,dest,volume),main);
                        main.postDelayed(()->verifyRoute(n,m,dest,volume),60);
                    }
                }catch(RuntimeException bad){finish(n,"无法播放");}
            });
            mp.prepareAsync();
        }catch(Exception error){finish(n,"音效不可用 · "+error.getClass().getSimpleName());}
    }
    private void verifyPreview(int n,MediaPlayer m,float volume){
        if(n!=generation||player!=m)return;
        try{
            AudioDeviceInfo used=m.getRoutedDevice();
            if(!TalkAudio.allowed(true,null,used)||SpeakerRoutes.same(used,manualRoute(service,pref))){
                m.setVolume(0,0);finish(n,"未确认车内试听通道，已停止");return;
            }
            m.setVolume(volume,volume);
        }catch(RuntimeException failed){finish(n,"试听设备不可用");}
    }
    private void verifyRoute(int n,MediaPlayer m,AudioDeviceInfo dest,float volume){
        if(n!=generation||player!=m)return;
        if(!currentCondition(current,SystemClock.elapsedRealtime(),false)){finish(n,"已取消过时提示");return;}
        try{
            AudioDeviceInfo used=m.getRoutedDevice();
            if(!SpeakerRoutes.same(used,dest)){m.setVolume(0,0);finish(n,"未路由至车外，已停止");return;}
            m.setVolume(volume,volume);
        }catch(RuntimeException failed){finish(n,"输出设备已断开");}
    }
    private void voice(int id,String text,float volume){
        if(!ready){finish(id,"未找到可用的中文语音引擎");return;}
        status="正在朗读";
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            public void onStart(String token){}
            public void onDone(String token){if(token.equals(""+id))main.post(()->finish(id,"朗读完成"));}
            public void onError(String token){if(token.equals(""+id))main.post(()->finish(id,"朗读失败"));}
        });
        Bundle args=new Bundle();args.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,volume);
        if(speech.speak(text,TextToSpeech.QUEUE_FLUSH,args,""+id)<0)finish(id,"朗读不可用");
    }
    private static File tone(Context c)throws IOException{
        File f=new File(c.getCacheDir(),"notice.wav");if(f.length()==19244)return f;
        java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(19244).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(19236).putInt(0x45564157).putInt(0x20746d66).putInt(16)
         .putShort((short)1).putShort((short)1).putInt(24000).putInt(48000).putShort((short)2)
         .putShort((short)16).putInt(0x61746164).putInt(19200);
        for(int i=0;i<9600;i++){
            double u=(i%4800)/4800.0;
            b.putShort((short)(7700*Math.sin(Math.PI*u)*Math.sin(2*Math.PI*(i<4800?660:880)*.2*u)));
        }
        try(FileOutputStream out=new FileOutputStream(f)){out.write(b.array());}return f;
    }
    private void finish(int n,String why){
        if(n!=generation)return;
        if(automaticLock(current))lockResult(why,!"播放完成".equals(why));
        halt();status=why;next();
    }
    private void halt(){
        generation++;playing=false;exterior=false;current=null;
        if(player!=null){player.release();player=null;}
        if(speech!=null&&ready)speech.stop();
    }
    void reset(){
        halt();queue.clear();resetRules();
    }
    void disconnected(){
        if(automaticLock(current))lockResult("车辆信号中断，已停止",true);
        queue.removeIf(cue->!cue.manual);
        if(current!=null&&!current.manual){halt();next();}
        resetRules();
    }
    void chooseEngine(){
        reset();speechSession++;ready=false;
        if(speech!=null)speech.shutdown();speech=null;
    }
    private void resetRules(){
        repeat=0;
        for(Rule r:rules)r.reset();
        lock.reset();for(Rule r:new Rule[]{back,turnL,turnR,plug,fast})r.reset();
    }
    void close(){voiceHub.unlisten(voicePriority);closed=true;reset();main.removeCallbacksAndMessages(null);if(speech!=null)speech.shutdown();speech=null;}
}
