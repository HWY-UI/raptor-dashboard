package local.menglong.duorange;

import java.util.*;

/** Individually selected readings. Only stable catalog IDs cross the layout import boundary. */
final class CustomData {
    static final int FULL=1<<12,FAST=1<<13,NARROW=1<<14;
    static final int MAX=Signal.ALL.length+Cabin.FIELDS.length+Powertrain.KEYS.length+6+8;
    static final String[] ESTIMATES={"动力电池功率","充电功率","预计续航时间","发动机轴功率","前电机轴功率","后电机轴功率"};
    private static final LinkedHashMap<String,Field> CATALOG=new LinkedHashMap<>();
    static final class Field {
        final String id,label;
        final int group,index,flags;
        Field(String key,String title,int section,int n){id=key;label=title;group=section;index=n;flags=demand();}
        int demand(){
            if(group==4||group==5&&index>=3)return NARROW|Powertrain.OPTIONAL;
            if(group==1||group==2){
                Signal s=Signal.ALL[index];
                int scope=CarRead.inDriveScope(s)?NARROW:FULL;
                if(s==Signal.V_SPEED)return scope|FAST;
                for(Signal fast:Signal.FAST_FIELDS)if(s==fast)return scope|FAST;
                return scope;
            }
            return FULL;
        }
        String preview(){
            if(group<3)switch(Signal.ALL[index]){
                case SOC:case SOC_ALT:return "72%";
                case ORIG_E:return "92 km";
                case ORIG_G:return "315 km";
                case AUX:return "12.7 V";
                case OUT:return "24 ℃";
                case INSIDE:return "22 ℃";
                case MOTOR:return "1800 rpm";
                case RPM:return "1850 rpm";
                case SPEED:case V_SPEED:return "62 km/h";
                case GEAR:case GEAR_ALT:return "D";
                case TANK:return "57%";
                case POWER:return "14.8 kW";
                default:return "—";
            }
            if(group==4)return (index%3==0?"1800 ":index%3==1?"23.4 ":"124 ")+Powertrain.unit(index);
            if(group==5)return index==2?"≈ 80 min":"≈ 24 kW";
            if(group==6)return index%2==0?"240 kPa":"29 ℃";
            return "—";
        }
        String value(Engine.Frame f,Cabin.Snapshot cabin,Powertrain.Batch drive,boolean confirmed,boolean reverse,long now){
            if(f==null||!f.fresh(now))return "";
            if(group<3){
                Signal signal=Signal.ALL[index];
                if(!f.has(signal))return "";
                if((signal==Signal.MOTOR||signal==Signal.POWER||signal==Signal.RPM)&&now-f.time>Powertrain.TTL)return "";
                String display=f.describe(signal,reverse);
                return display.endsWith(" %")?display.substring(0,display.length()-2)+"%":display;
            }
            if(group==3){
                Cabin c=Cabin.FIELDS[index];
                return cabin==null||!cabin.fresh(now)||!Double.isFinite(cabin.value(c))?"":cabin.show(c);
            }
            if(group==4){
                if(!confirmed||drive==null||!drive.fresh(now)||now-f.time>Powertrain.TTL||!Double.isFinite(drive.sample[index]))return "";
                return Signal.number(drive.sample[index])+" "+Powertrain.unit(index);
            }
            if(group==6){
                double v=f.tire(index);
                return Double.isFinite(v)?Signal.number(v)+(index%2==0?" kPa":" ℃"):"";
            }
            if(index<3){
                double value=index==0?f.batteryPower():index==1?f.chargePower():f.remainingMinutes();
                return !Double.isFinite(value)?"":"≈ "+(index==2?Math.round(value)+" min":Signal.number(value)+" kW");
            }
            if(!confirmed||drive==null||!drive.fresh(now)||now-f.time>Powertrain.TTL)return "";
            Powertrain.Meter m=Powertrain.estimate(drive,(index-3)*3);
            return m!=null&&m.estimated?"≈ "+Signal.number(m.value)+" kW":"";
        }
    }
    static {
        for(Signal s:Signal.ALL)add("main."+s.name(),s.label,s.ordinal()<Signal.PLUGIN?1:2,s.ordinal());
        for(Cabin c:Cabin.FIELDS)add("cabin."+c.name(),c.label,3,c.ordinal());
        for(int i=0;i<Powertrain.KEYS.length;i++)add("axle."+i,Powertrain.SIGNAL_NAMES[i],4,i);
        for(int i=0;i<ESTIMATES.length;i++)add("estimate."+i,ESTIMATES[i],5,i);
        for(int i=0;i<8;i++)add("wheel."+i,ReadingBoard.SIDES[i/2]+(i%2==0?"胎压":"胎温"),6,i);
    }
    private static void add(String id,String label,int group,int index){CATALOG.put(id,new Field(id,label,group,index));}
    static Collection<Field> catalog(){return Collections.unmodifiableCollection(CATALOG.values());}
    static Field find(String key){return CATALOG.get(key);}
    static Field from(ReadingBoard.Row row){
        for(Field item:CATALOG.values())if(item.group==row.group&&item.index==row.index)return item;
        return null;
    }
    static List<Field> decode(String value){
        if(value==null||value.length()>8192)throw new IllegalArgumentException();
        ArrayList<Field> result=new ArrayList<>();
        if(value.isEmpty())return result;
        for(String id:value.split(",",-1)){
            Field f=find(id);
            if(f==null||result.contains(f)||result.size()>=MAX)throw new IllegalArgumentException();
            result.add(f);
        }
        return result;
    }
    static String text(Field field,String reading,boolean showLabel){
        if(reading==null||reading.isEmpty())return "";
        return showLabel?field.label+"\t"+reading:reading;
    }
    static boolean valid(Field field,String value,boolean label){
        if(field==null||value==null||value.isEmpty()||value.length()>96)return false;
        int offset=label?field.label.length()+1:0;
        if(label&&!value.startsWith(field.label+"\t")||offset==value.length())return false;
        for(int i=offset;i<value.length();i++){
            char c=value.charAt(i);
            if(Character.isISOControl(c)||Character.getType(c)==Character.FORMAT)return false;
        }
        return true;
    }
    static Engine.Pair merge(Positions pos,Engine.Pair base,Engine.Frame f,Cabin.Snapshot climate,Powertrain.Batch batch,
                           long now,boolean confirmed,boolean reverse,int mode){
        if(pos.count==0)return base;
        String[] extra=new String[Powertrain.COUNT+pos.count];
        for(int i=0;i<Powertrain.COUNT;i++)extra[i]=base.value(Positions.BASE+i);
        for(int i=0;i<pos.count;i++){
            Field field=pos.fields[i];
            String value=mode==1?field.preview():mode==2?"—":field.value(f,climate,batch,confirmed,reverse,now);
            if(value.isEmpty()&&pos.keepMarks&&f!=null&&f.fresh(now))value="—";
            extra[Powertrain.COUNT+i]=text(field,value,pos.showNames);
        }
        return new Engine.Pair(base.e,base.g,base.liters,extra);
    }
    static final class Cache {
        private Engine.Frame frame;
        private Cabin.Snapshot climate;
        private Powertrain.Batch drive;
        private Engine.Pair base,answer;
        private final Field[] selected=new Field[MAX];
        private int flags=-1;
        Engine.Pair make(Positions pos,Engine.Pair initial,Engine.Frame f,Cabin.Snapshot c,Powertrain.Batch d,
                         long now,boolean verified,boolean reverse){
            if(pos.count==0)return initial;
            boolean fresh=f!=null&&f.fresh(now);
            if(c!=null&&!c.fresh(now))c=null;if(d!=null&&!d.fresh(now))d=null;
            int state=(reverse?1:0)+(verified?2:0)+(pos.keepMarks?4:0)+(pos.showNames?8:0)+(fresh?16:0)
                +(fresh&&now-f.time<=Powertrain.TTL?32:0);
            if(frame==f&&base==initial&&c==climate&&d==drive&&flags==state&&Arrays.equals(selected,pos.fields))return answer;
            frame=f;base=initial;climate=c;drive=d;flags=state;
            System.arraycopy(pos.fields,0,selected,0,MAX);
            return answer=merge(pos,initial,f,c,d,now,verified,reverse,0);
        }
    }
}
