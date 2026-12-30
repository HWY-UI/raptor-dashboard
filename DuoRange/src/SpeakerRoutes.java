package local.menglong.duorange;

import android.content.*;
import android.media.*;
import java.util.*;
import local.menglong.transfer.IssueLog;

/** Inventory from the public Android audio service. Anonymous outputs are never auto-selected. */
final class SpeakerRoutes {
    private SpeakerRoutes(){}
    private static final String SESSION=UUID.randomUUID().toString();
    static AudioDeviceInfo[] all(Context c){
        try{
            AudioManager m=c.getSystemService(AudioManager.class);
            if(m!=null)return m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        }catch(RuntimeException e){IssueLog.add(c,"车外音频","枚举","系统没有返回输出设备列表",e);}
        return new AudioDeviceInfo[0];
    }
    static String label(AudioDeviceInfo d){
        String name="";
        try{if(d.getProductName()!=null)name=d.getProductName().toString();}catch(RuntimeException ignored){}
        return name.trim().isEmpty()?"未命名":name;
    }
    static String address(AudioDeviceInfo d){
        try{return d.getAddress()==null?"":d.getAddress().trim();}catch(RuntimeException ignored){return "";}
    }
    static String tag(AudioDeviceInfo d){return (address(d)+" "+label(d)).toLowerCase(Locale.ROOT);}
    static boolean blocked(String tag){
        String normalized=tag.replace('_',' ').replace('-',' ');
        for(String term:new String[]{"车内","驾驶员","驾驶舱","内置扬声器","安全告警","警告音","报警","告警","行人警示","行人提示","低速提示","紧急呼叫","cabin","interior","alarm","warning","emergency","avas","e call","ecall","safety","chime","telephony","phone call","earpiece","headphone","headset","耳机","听筒"})
            if(normalized.contains(term))return true;
        return false;
    }
    static boolean identifiable(AudioDeviceInfo d){
        if(d==null||!d.isSink()||d.getType()!=AudioDeviceInfo.TYPE_BUS)return false;
        String tag=tag(d);if(blocked(tag))return false;
        return tag.contains("exterior")||tag.contains("outside")||tag.contains("external_speaker")||
            tag.contains("external speaker")||tag.contains("外放")||tag.contains("车外")||tag.contains("喊话")||
            tag.contains("megaphone")||tag.contains("roarout");
    }
    static boolean candidate(AudioDeviceInfo d){return outputKind(d)&&!blocked(tag(d));}
    static boolean outputKind(AudioDeviceInfo d){
        if(d==null||!d.isSink())return false;
        switch(d.getType()){
            case AudioDeviceInfo.TYPE_BUS:case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY:case AudioDeviceInfo.TYPE_LINE_ANALOG:
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                return true;
            default:return false;
        }
    }
    static String type(AudioDeviceInfo d){
        switch(d.getType()){
            case AudioDeviceInfo.TYPE_BUS:return "车机总线";
            case AudioDeviceInfo.TYPE_USB_DEVICE:case AudioDeviceInfo.TYPE_USB_ACCESSORY:return "USB";
            case AudioDeviceInfo.TYPE_LINE_ANALOG:case AudioDeviceInfo.TYPE_LINE_DIGITAL:return "线路输出";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:return "蓝牙媒体";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE:return "内置扬声器";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:return "听筒";
            default:return "输出类型 "+d.getType();
        }
    }
    static String summary(Context c){
        AudioDeviceInfo[] list=all(c);
        int explicit=0,check=0,buses=0;
        for(AudioDeviceInfo d:list){
            if(identifiable(d))explicit++;
            if(candidate(d))check++;
            if(d.getType()==AudioDeviceInfo.TYPE_BUS)buses++;
        }
        return "系统输出 "+list.length+" 路，音频总线 "+buses+" 路，已标明车外 "+explicit+" 路，可核对 "+check+" 路";
    }
    static String key(AudioDeviceInfo d){
        String addr=address(d);
        return "verified:"+d.getType()+":"+(addr.isEmpty()?SESSION+":"+d.getId():addr)+":"+label(d);
    }
    static boolean same(AudioDeviceInfo a,AudioDeviceInfo b){
        if(a==null||b==null||a.getId()!=b.getId()||a.getType()!=b.getType()||!b.isSink())return false;
        if(a==b)return true;
        return address(a).equals(address(b))&&label(a).equals(label(b));
    }
    static AudioDeviceInfo selected(Context c,SharedPreferences p,boolean auto){
        String key=p.getString("outsideDevice","");
        if(!key.startsWith("verified:"))return SoundPlayer.select(SoundPlayer.routes(c),key,auto);
        AudioDeviceInfo found=null;
        for(AudioDeviceInfo d:all(c))if(candidate(d)&&key.equals(key(d))){
            if(found!=null)return null;
            found=d;
        }
        return found;
    }
    static String explain(Context c){
        StringBuilder b=new StringBuilder(summary(c)).append("\n仅列系统公开的音频输出。设备编号可能在重新连接后变化。名称只在本页显示。");
        for(AudioDeviceInfo device:all(c)){
            b.append("\n\n#").append(device.getId()).append("  ").append(type(device)).append(" · ").append(label(device))
                .append("\n").append(identifiable(device)?"车外标识明确":candidate(device)?"需要停车试听并确认":"仅供查看，不用于喊话");
        }
        return b.append("\n\n若只显示内置扬声器，系统可能未向第三方应用开放车外扬声器。可连接专用 USB 或蓝牙扩音器后重试。").toString();
    }
}
