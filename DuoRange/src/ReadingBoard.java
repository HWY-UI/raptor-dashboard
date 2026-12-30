package local.menglong.duorange;

import java.text.SimpleDateFormat;
import java.util.*;

/** A single local view of independent read batches. Never synthesize an unavailable vehicle property. */
final class ReadingBoard {
    static final int READY=0,WAIT=1,OFF=2,DENIED=3,EXPIRED=4;
    static final String[] STATE={"已读取","未获取","未开启","未授权","已过期"};
    static final String[] GROUP={"全部来源","适配服务","插件服务","空调补读","动力扩展","本机推算","单轮数据"};
    static final String[] SIDES={"左前","右前","左后","右后"};
    final ArrayList<Row> rows=new ArrayList<>(),visible=new ArrayList<>();
    final int[] count=new int[STATE.length];
    final int[] hits=new int[GROUP.length];
    int source,filter;
    String search="";
    private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm:ss",Locale.CHINA);
    private final Date time=new Date();
    static final class Row {
        final int group,index;
        final String title,key,terms;
        String text="",detail="",sample="";
        int state=WAIT;
        Row(int g,int i,String name,String id){
            group=g;index=i;title=name;key=id;
            terms=(name+" "+id+" "+GROUP[g]).toLowerCase(Locale.ROOT);
        }
        void update(boolean present,String reading,String via,String stamp,int missing){
            state=present?READY:missing;
            text=present?reading:STATE[state];detail=via;sample=present?stamp:"";
        }
        boolean matches(int group,int which,String query){
            if(group!=0&&this.group!=group||!query.isEmpty()&&!terms.contains(query))return false;
            switch(which){
                case 0:return state==READY;
                case 2:return state==WAIT||state==OFF;
                case 3:return state==DENIED;
                case 4:return state==EXPIRED;
                default:return true;
            }
        }
    }
    ReadingBoard(String[] driveKeys){
        for(Signal s:Signal.ALL)rows.add(new Row(s.ordinal()<Signal.PLUGIN?1:2,s.ordinal(),s.label,s.id));
        for(Cabin k:Cabin.FIELDS)rows.add(new Row(3,k.ordinal(),k.label,k.id));
        for(int i=0;i<driveKeys.length;i++)rows.add(new Row(4,i,Powertrain.SIGNAL_NAMES[i],driveKeys[i]));
        String[] names=CustomData.ESTIMATES;
        for(int i=0;i<names.length;i++)rows.add(new Row(5,i,names[i],"本机估算 · "+(i<2?"同帧电压 × 电流":i==2?"剩余里程与车速":"同批转速 × 扭矩")));
        for(int i=0;i<8;i++)rows.add(new Row(6,i,SIDES[i/2]+(i%2==0?"胎压":"胎温"),Signal.TPMS.id+" · "+(i+1)));
    }
    private String stamp(long at,long now){
        if(at<0||now<at)return "";
        time.setTime(System.currentTimeMillis()-(now-at));return clock.format(time);
    }
    static int missing(String note,boolean enabled){
        if(!enabled)return OFF;
        if(note!=null&&(note.contains("未授权")||note.contains("拒绝")))return DENIED;
        if(note!=null&&(note.contains("过期")||note.contains("已超时")))return EXPIRED;
        return WAIT;
    }
    void sample(long now,Engine.Frame f,Cabin.Snapshot cabin,Powertrain.Batch drive,boolean reverse,
                int first,int peer,int comfort,int extra,int confirmed){
        Arrays.fill(count,0);Arrays.fill(hits,0);
        if(f!=null&&!f.fresh(now)){first=peer=EXPIRED;f=null;}
        if(cabin!=null&&!cabin.fresh(now)){comfort=EXPIRED;cabin=null;}
        if(drive!=null&&!drive.fresh(now)){extra=EXPIRED;drive=null;}
        String main=f==null?"":stamp(f.time,now);
        String climate=cabin==null?"":stamp(cabin.time,now);
        String power=drive==null?"":stamp(drive.time,now);
        for(Row r:rows){
            int i=r.index;
            if(r.group<=2){
                Signal field=Signal.ALL[i];boolean got=f!=null&&f.has(field);
                String value=got?f.describe(field,reverse):"";
                if(got&&field==Signal.TPMS){
                    StringBuilder detail=new StringBuilder();
                    for(int wheel=0;wheel<4;wheel++){
                        double p=f.tire(wheel*2),t=f.tire(wheel*2+1);
                        if(!Double.isFinite(p)&&!Double.isFinite(t))continue;
                        if(detail.length()>0)detail.append('\n');
                        detail.append(SIDES[wheel]).append(" ").append(Signal.number(p)).append(" kPa · ").append(Signal.number(t)).append(" ℃");
                    }
                    if(detail.length()>0)value=detail.toString();
                }
                r.update(got,value,got?f.via(field):GROUP[r.group],main,r.group==1?first:peer);
            }else if(r.group==3){
                Cabin field=Cabin.FIELDS[i];
                boolean got=cabin!=null&&Double.isFinite(cabin.value(field));
                r.update(got,got?cabin.show(field):"",GROUP[3],climate,comfort);
            }else if(r.group==4){
                boolean got=drive!=null&&Double.isFinite(drive.sample[i])&&drive.keys[i].equals(r.key);
                r.update(got,got?Signal.number(drive.sample[i])+" "+Powertrain.unit(i):"",
                    !got||(confirmed&(1<<i))!=0?GROUP[4]:"动力扩展 · 待核对单位",power,extra);
            }else if(r.group==6){
                double value=f==null?Double.NaN:f.tire(i);
                r.update(Double.isFinite(value),Double.isFinite(value)?Signal.number(value)+(i%2==0?" kPa":" ℃"):"",
                    "胎压与胎温 · 单轮",main,first);
            }else if(i<3){
                double value=f==null?Double.NaN:i==0?f.batteryPower():i==1?f.chargePower():f.remainingMinutes();
                r.update(Double.isFinite(value),Double.isFinite(value)?"≈ "+(i==2?Math.round(value)+" min":Signal.number(value)+" kW"):"",
                    "本机推算",main,first==EXPIRED?EXPIRED:WAIT);
            }else{
                int needed=5<<((i-3)*3);
                Powertrain.Meter m=(confirmed&needed)==needed&&f!=null&&now-f.time<=Powertrain.TTL?
                    Powertrain.estimate(drive,(i-3)*3):null;
                boolean ok=m!=null&&m.estimated;
                r.update(ok,ok?"≈ "+Signal.number(m.value)+" kW":"","本机推算",power,extra);
            }
            count[r.state]++;if(r.state==READY)hits[r.group]++;
        }
        collect();
    }
    void collect(){
        visible.clear();
        for(Row row:rows)if(row.matches(source,filter,search))visible.add(row);
    }
}
