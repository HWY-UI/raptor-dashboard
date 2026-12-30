package local.menglong.duorange;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static local.menglong.duorange.Console.*;
import static local.menglong.duorange.Signal.*;

final class MediaPages {
    private final MainActivity a;
    private final SharedPreferences p;
    final VoiceControls voice;
    MediaPages(MainActivity host){a=host;p=host.pref;voice=new VoiceControls(a);}
    private void background(String key,boolean on){
        a.change(key,on);
        if(on&&a.srv!=null){a.notifications();a.srv.keep();}
    }
    private String audioInfo(){
        return (a.srv==null?"等待连接":a.srv.audio.status)+"\n规则数　"+SoundPlayer.list(p).length()+
            "\n应用音量　"+a.value("volume",70)+"%　增强 "+a.value("audioBoost",0)+" dB"+
            "\n语音引擎　"+(p.getString("soundEngine","").isEmpty()?"系统默认":p.getString("soundEngine",""));
    }
    void sounds(LinearLayout b){
        a.heading(b,"播放设置");
        a.toggle(b,"启用自定义音效",()->a.flag("sound",false),on->background("sound",on));
        a.toggle(b,"audioComplete","车机完整播放兼容",true);
        a.selector(b,"连续音效播放方式",a.flag("audioQueue",true)?"按顺序播放":"新提示优先",()->
            a.options("连续音效播放方式",new String[]{"按顺序播放","新提示优先"},a.flag("audioQueue",true)?0:1,
                i->{a.change("audioQueue",i==0);a.reload();}));
        a.slider(b,"volume","音效 / 朗读音量（%）",70,0,100);
        AudioManager manager=a.getSystemService(AudioManager.class);
        a.info(b,"系统媒体音量　"+manager.getStreamVolume(AudioManager.STREAM_MUSIC)+" / "+manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        a.slider(b,"audioBoost","音效 / 朗读增强（dB，最大 100%）",0,0,6);
        a.button(b,"音效 / 朗读音量设为 100%",()->{a.change("volume",100);a.reload();});
        a.heading(b,"语音朗读");
        ArrayList<String> engines=new ArrayList<>(),engineNames=new ArrayList<>();
        engines.add("");engineNames.add("系统默认语音引擎");
        PackageManager pm=a.getPackageManager();
        for(android.content.pm.ResolveInfo info:pm.queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"),0)){
            if(info.serviceInfo!=null&&info.serviceInfo.exported&&!engines.contains(info.serviceInfo.packageName)){
                engines.add(info.serviceInfo.packageName);engineNames.add(info.loadLabel(pm).toString());
            }
        }
        int chosen=Math.max(0,engines.indexOf(p.getString("soundEngine","")));
        a.selector(b,engines.size()==1?"未检测到标准语音引擎":"车机朗读引擎",engineNames.get(chosen),()->
            a.options("本机语音引擎",engineNames.toArray(new String[0]),chosen,i->{
                p.edit().putString("soundEngine",engines.get(i)).apply();
                if(a.srv!=null)a.srv.audio.chooseEngine();a.reload();
            }));
        a.button(b,"试听车机中文语音",()->{if(a.canEdit()&&a.srv!=null)a.srv.audio.speak("自学习仪表，语音测试");});
        a.button(b,"查看播报诊断",()->a.alert("播报诊断",audioInfo()));
        a.button(b,"复制播报诊断",()->a.copy("播报诊断",audioInfo()));
        a.status(b,()->a.srv==null?"正在连接":a.srv.audio.status);
        a.info(b,"完整播放兼容会保留提示音尾部间隔，并允许较长的朗读和音频播放。增强仅作用于本应用的车内提示。");
        JSONArray list=SoundPlayer.list(p);
        a.button(b,"锁车自定义音效",()->LockSound.show(a));
        a.heading(b,"车辆自定义规则（"+list.length()+"）");
        a.button(b,"添加车辆音效规则",()->{
            if(list.length()>=128){a.toast("最多保存 128 条规则");return;}
            String[] names=new String[Signal.ALL.length];for(Signal s:Signal.ALL)names[s.ordinal()]=s.label;
            a.options("选择车辆字段",names,-1,j->edit(Signal.ALL[j],-1,null));
        });
        for(int i=0;i<list.length();i++){
            JSONObject o=list.optJSONObject(i);if(o==null)continue;
            int n=i;
            try{
                Rule rule=SoundPlayer.parse(o);
                LinearLayout block=a.card(b);
                String label=rule.signal.label+"　"+Rule.OPS[rule.operation]+
                    (rule.operation==Rule.ANY?"":" "+rule.signal.text(rule.threshold,a.flag("reverse",true)));
                a.toggle(block,label,()->o.optBoolean("enabled",true),on->{
                    try{o.put("enabled",on);store(list);}catch(JSONException ignored){}
                });
                String kind=o.optString("kind","tone");
                a.info(block,(kind.equals("voice")?"朗读 · "+o.optString("text"):kind.equals("file")?
                    (LocalFiles.local(a,"rule"+o.optLong("id")).exists()?"本地音频":"待导入音频"):"内置提示音")+"　间隔 "+rule.interval/1000+" 秒");
                LinearLayout cmds=a.row(block);
                a.button(cmds,"编辑",()->edit(rule.signal,n,o));
                a.button(cmds,"导入",()->a.files.pick("rule"+o.optLong("id"),"audio/*"));
                a.button(cmds,"试听",()->{if(a.canEdit()&&a.srv!=null)a.srv.audio.cue(o);});
                a.button(cmds,"删除",()->a.confirm("删除音效规则",label,"删除",()->{
                    list.remove(n);LocalFiles.local(a,"rule"+o.optLong("id")).delete();store(list);a.reload();
                }));
            }catch(JSONException|IllegalArgumentException ignored){}
        }
        a.info(b,"首个采样只建立基准。再次跨越阈值才触发，失联后重新建立基准。提示音不会改变系统音量。");
    }
    private void store(JSONArray list){
        p.edit().putString("rules",list.toString()).apply();a.settingsChanged("rules");
    }
    private void edit(Signal signal,int index,JSONObject old){
        if(!a.canEdit())return;
        LinearLayout b=a.box(true);b.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(8));
        JSONObject o=old==null?new JSONObject():old;
        int[] op={o.optInt("op",signal.code?Rule.EQUAL:Rule.DOWN)};
        String[] kinds={"内置提示音","本地音频","文字朗读"};
        int[] kind={o.optString("kind").equals("voice")?2:o.optString("kind").equals("file")?1:0};
        Button condition=a.button(b,Rule.OPS[op[0]],()->{});
        condition.setOnClickListener(v->a.options("触发条件",Rule.OPS,op[0],i->{op[0]=i;condition.setText(Rule.OPS[i]);}));
        a.label(b,"目标值　"+number(signal.lo)+" 至 "+number(signal.hi)+" "+signal.unit+"　状态变化时忽略",15,a.secondary);
        EditText val=input(b,number(o.optDouble("value",signal==SOC?20:signal==SPEED?80:signal.code?1:0)),true);
        a.label(b,"最短触发间隔（1–3600 秒）",15,a.secondary);
        EditText seconds=input(b,""+o.optInt("seconds",30),true);
        Button type=a.button(b,kinds[kind[0]],()->{});
        type.setOnClickListener(v->a.options("播报方式",kinds,kind[0],i->{kind[0]=i;type.setText(kinds[i]);}));
        EditText words=input(b,o.optString("text",signal.label+"提醒"),false);words.setHint("朗读文字（最多 500 字）");
        ScrollView sc=new ScrollView(a);sc.addView(b);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("音效规则 · "+signal.label).setView(sc)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        d.show();
        d.getButton(-1).setOnClickListener(v->{
            if(!a.canEdit())return;
            try{
                double value=op[0]==Rule.ANY?0:Double.parseDouble(val.getText().toString());
                int time=Integer.parseInt(seconds.getText().toString());
                new Rule(signal,op[0],value,time);
                String phrase=words.getText().toString().trim();
                if(kind[0]==2&&(phrase.isEmpty()||phrase.length()>500)){words.setError("需要 1–500 字");return;}
                JSONObject def=new JSONObject().put("field",signal.name()).put("op",op[0]).put("value",value).put("seconds",time)
                    .put("id",o.optLong("id",System.currentTimeMillis())).put("kind",new String[]{"tone","file","voice"}[kind[0]])
                    .put("enabled",o.optBoolean("enabled",true)).put("text",phrase);
                JSONArray list=SoundPlayer.list(p);if(index<0)list.put(def);else list.put(index,def);
                store(list);d.dismiss();a.reload();
            }catch(Exception err){a.toast("请检查目标值与最短间隔");}
        });
    }
    private EditText input(LinearLayout b,String def,boolean numeric){
        EditText e=new EditText(a);
        if(numeric)e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(def);e.setSelectAllOnFocus(true);return a.add(b,e,FILL,WRAP,0,4);
    }
    void leave(){voice.leave();if(a.srv!=null)a.srv.audio.stopPreview();}
    void release(){voice.destroy();}
    private void exteriorSound(String id,String title){
        if("lock".equals(id)){LockSound.show(a);return;}
        boolean exists=LocalFiles.local(a,"sound"+id).isFile();
        String[] choices=exists?new String[]{"更换音效","恢复内置"}:new String[]{"导入自定义音效"};
        a.options(title,choices,-1,i->{
            if(i==0)a.files.pick("sound"+id,"audio/*");
            else a.confirm("恢复内置音效","清除本项导入的音频副本？","恢复",()->{
                LocalFiles.local(a,"sound"+id).delete();a.reload();
            });
        });
    }
    private void cell(View v,float weight){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,WRAP,weight);
        lp.leftMargin=a.dp(4);lp.rightMargin=a.dp(4);v.setLayoutParams(lp);
    }
    void exterior(LinearLayout b){
        LinearLayout[] columns=a.columns(b,.5f);
        voice.show(columns[0],columns[1]);
        a.heading(b,"音量与自动提示");
        a.button(b,"锁车自定义音效",()->LockSound.show(a));
        boolean small=a.getResources().getConfiguration().screenWidthDp<760;
        LinearLayout controls=small?b:a.row(b);
        Button volume=a.button(controls,"车外音量 "+a.value("outVolume",15)+"%",()->{
            LinearLayout body=a.box(true);body.setBackgroundColor(a.panel);
            a.slider(body,"outVolume","车外音量（%）",15,1,60);
            new AlertDialog.Builder(a).setTitle("车辆外放").setView(body).setPositiveButton("完成",null)
              .setOnDismissListener(ignored->a.reload()).show();
        });
        View master=a.toggle(controls,"自动提示总开关",()->a.flag("exterior",false),on->{
            if(on&&SoundPlayer.route(a,p)==null){a.toast("未选择可用的车外音频设备");return;}
            background("exterior",on);
        });
        if(!small){cell(volume,1);cell(master,1);}
        String[] ids={"lock","back","turn","plug"},titles={"锁车提示","倒车循环提示","转向提示 ≤30 km/h","插枪提示"};
        for(int i=0;i<ids.length;i++){
            String id=ids[i],title=titles[i];
            LinearLayout r=small?b:a.row(b);
            View enabled=a.toggle(r,"outside"+id,title,false);
            if(small)r=a.row(b);
            Button source=a.button(r,LocalFiles.local(a,"sound"+id).exists()?"已导入音效":"内置音效",()->exteriorSound(id,title));
            Button test=a.button(r,"试听",()->{if(a.srv!=null&&a.canEdit())a.srv.audio.testOutside(id,true);});
            if(!small){cell(enabled,.432f);cell(source,.472f);cell(test,.096f);}
        }
        a.button(b,"锁车诊断",()->a.alert("锁车诊断",LockSound.report(a)));
        a.status(b,()->a.srv==null?"":a.srv.audio.status);
        a.info(b,"自动提示单独开关，需先选择车外设备。手动喊话和常用语不受该开关影响。提示音试听使用车内媒体通道。");
    }
    boolean climateOpen;
    void climate(LinearLayout b){new ClimatePage(a,b).show();}
}
