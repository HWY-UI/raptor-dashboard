package local.menglong.duorange;

/** Display-only parameters. A widget always follows an existing read slot, never a new input channel. */
final class WidgetLook {
    static final int TEXT=0, ICON=1, LEVEL=2, STEEL=3, NIGHT=4, RED=5, TILES=6,
        GOLD=7, RACING=8, BLUE=9, ARC=10, BLOCK=11, LIGHT=12;
    static final int NO_UNIT=256,NO_TITLE=512,NO_ICON=1024;
    static final String[] NAMES={"原有文字","图标数值","油电进度","机甲信息条","霓虹疾驰","赤焰铭牌","运动光带",
        "黑金分段环","赤焰刻度环","海蓝金属环","霓虹弧带","机甲大字","清透光环"};
    static final String[] FILTERS={"全部","数字与图标","信息条","能量条","小圆环"};
    static final int[] FAMILY={1,1,3,2,2,2,3,4,4,4,3,1,4};
    static final String[] COLORS={"原色","薄荷","冰蓝","琥珀","绯红","紫罗兰","白色"};
    static final int[] INK={0,0xff55ebbe,0xff6ddaff,0xffffb445,0xffff4666,0xffba96ff,0xfff8fbff};
    static final int[] HUES={0,0,0,0xff8ee6ff,0xff34edff,0xffff374c,0xff588bff,0xffffdf34,0xffff3957,0xff45ccff,0xffd3ff19,0xff87e2ff,0xff4ceacc};
    private static final float[] WIDTH={0,2.9f,3.75f,4.15f,3.86f,3.95f,4.1f,2.35f,2.43f,2.38f,4.75f,3.7f,2.22f};
    private static final float[] HEIGHT={0,.98f,1.03f,.81f,1.04f,.81f,1.18f,2.35f,2.43f,2.38f,1.87f,2.03f,2.22f};
    static int kind(int spec){return spec&15;}
    static int tint(int spec){return (spec>>4)&15;}
    static boolean legal(int spec){
        return spec==0||spec>0&&spec<2048&&kind(spec)>0&&kind(spec)<NAMES.length&&tint(spec)<COLORS.length;
    }
    static float width(int spec){return WIDTH[kind(spec)];}
    static float height(int spec){return HEIGHT[kind(spec)];}
    static float initial(int spec){return FAMILY[kind(spec)]==4?.064f:kind(spec)==BLOCK||kind(spec)==ARC?.060f:.065f;}
    static boolean gauge(int style){return style==GOLD||style==RACING||style==BLUE||style==LIGHT;}
    static final int BATTERY=1,FUEL=2,ENGINE=3,MOTOR=4,FLASH=5,SPEED=6,TEMP=7,WHEEL=8,GEAR=9,TRIP=10,GENERIC=11;
    static int icon(int index,String title){
        if(index==0||title.contains("电量")||title.contains("电续航")||title.contains("电池")||title.contains("电压"))return BATTERY;
        if(index==1||index==2||title.contains("燃油")||title.contains("油量")||title.contains("油续航")||title.contains("油耗"))return FUEL;
        if(title.contains("发动机"))return ENGINE;
        if(title.contains("电机"))return MOTOR;
        if(title.contains("功率")||title.contains("充电")||title.contains("电耗")||title.contains("电流"))return FLASH;
        if(title.contains("胎"))return WHEEL;
        if(title.contains("温"))return TEMP;
        if(title.contains("挡"))return GEAR;
        if(title.contains("里程")||title.contains("行程")||title.contains("续航"))return TRIP;
        if(title.contains("车速")||title.contains("均速")||title.contains("踏板"))return SPEED;
        return GENERIC;
    }
    static String title(Positions layout,int i){
        return i==0?"纯电续航":i==1?"燃油续航":i==2?"剩余油量":layout.label(i);
    }
    static int color(int spec,int icon){
        if(tint(spec)!=0)return INK[tint(spec)];
        int k=kind(spec);
        if(k==NIGHT&&icon==ENGINE)return 0xffff277d;
        if(k==STEEL&&icon==ENGINE)return 0xffffb250;
        if(HUES[k]!=0)return HUES[k];
        return icon==FUEL?0xffffb959:icon==BATTERY?0xff52efae:icon==ENGINE?0xffff775c:0xff6cdeff;
    }
    static String example(Positions p,int i){
        if(i<Positions.FIXED)return Projector.SAMPLE.value(i);
        CustomData.Field field=p.fields[i-Positions.FIXED];
        String value=field.preview();
        if(value.equals("—")&&field.group<=2){
            Signal s=Signal.ALL[field.index];
            if(s.code)value=s.text(0,true);
            else if(s==Signal.HV)value="370 V";
            else if(s==Signal.AMPS)value="58 A";
            else if(s==Signal.ODO)value="12458 km";
            else if(s==Signal.TRIP)value="37.5 km";
            else if(s==Signal.ACCEL)value="47%";
            else if(s==Signal.EV)value="19.8 kWh/100km";
            else if(s==Signal.GAS)value="7.8 L/100km";
            else value=s.text(Math.min(s.hi,Math.max(s.lo,23)),true);
        }else if(value.equals("—")&&field.group==3){
            Cabin c=Cabin.FIELDS[field.index];value=c.text(c.lo==10?23:1);
        }
        return CustomData.text(field,value,p.showNames);
    }
    static final class Content {
        final String title,value,unit,secondary,raw;
        final int icon,spec,color,level;
        final float ratio;
        final double scale;
        final boolean negative,missing;
        Content(Positions layout,int slot,String original,int suppliedLevel,int visual){
            spec=visual;raw=original;level=suppliedLevel;
            title=title(layout,slot);icon=icon(slot,title);color=color(spec,icon);
            String body=original.substring(original.indexOf('\t')+1).trim();
            if(slot<2)body=body+" km";
            else if(slot>=Positions.BASE&&slot<Positions.FIXED){
                String prefix=Powertrain.TAG[slot-Positions.BASE]+" ";
                if(body.startsWith(prefix))body=body.substring(prefix.length());
            }
            String digits=body.startsWith("≈")?body.substring(1).trim():body;
            boolean estimated=body.startsWith("≈");
            int at=0;
            if(digits.startsWith("-")||digits.startsWith("+"))at++;
            while(at<digits.length()){
                char c=digits.charAt(at);
                if((c<'0'||c>'9')&&c!='.')break;
                at++;
            }
            String u=digits.substring(at).trim();
            boolean numeric=at>0&&u.indexOf('/')!=0&&(!u.isEmpty()||!digits.isEmpty());
            double n=Double.NaN;
            if(numeric)try{n=Double.parseDouble(digits.substring(0,at));}catch(NumberFormatException ignore){}
            numeric=Double.isFinite(n);
            if(slot>=Positions.FIXED){
                CustomData.Field f=layout.fields[slot-Positions.FIXED];
                if(f.group<=2&&Signal.ALL[f.index].code)numeric=false;
            }
            missing=digits.isEmpty()||digits.startsWith("–")||digits.startsWith("—");
            value=missing?"—":numeric?(estimated?"≈":"")+digits.substring(0,at):body;
            unit=(spec&NO_UNIT)!=0?"":missing?unitFor(layout,slot):numeric?u:"";
            negative=numeric&&n<0;
            secondary=suppliedLevel>=0?Signal.number(suppliedLevel/10d)+"%":"";
            scale=suppliedLevel>=0?100:range(layout,slot,u);
            if(missing)ratio=Float.NaN;
            else if(suppliedLevel>=0)ratio=Positions.clamp(suppliedLevel/1000f,0,1);
            else{
                double max=scale;
                ratio=numeric&&max>0?Positions.clamp((float)(Math.abs(n)/max),0,1):Float.NaN;
            }
        }
        String subdivision(int part,int total){
            if(!Double.isFinite(scale)||scale<=0)return "";
            double v=scale*part/total;
            if(negative)v=-v;
            if(scale>=1000)return Signal.number(v/1000d)+"k";
            return String.valueOf(Math.round(v));
        }
        static String unitFor(Positions p,int i){
            if(i<2)return "km";if(i==2)return "L";
            if(i<Positions.FIXED)return Powertrain.UNIT[i-Positions.BASE];
            CustomData.Field f=p.fields[i-Positions.FIXED];
            if(f.group<3)return Signal.ALL[f.index].unit;
            if(f.group==4)return Powertrain.unit(f.index);
            if(f.group==5)return f.index==2?"min":"kW";
            if(f.group==6)return f.index%2==0?"kPa":"℃";
            return "";
        }
        static double range(Positions p,int i,String u){
            if(i<3)return 0;
            if(u.equals("%"))return 100;
            if(u.equals("km/h"))return 240;
            if(u.equals("kW"))return 300;
            if(u.equals("rpm"))return icon(i,p.label(i))==ENGINE?7000:18000;
            if(u.equals("N·m"))return 600;
            if(u.equals("kPa"))return 400;
            if(u.equals("V"))return p.label(i).contains("低压")?16:500;
            if(u.equals("A"))return 300;
            if(u.equals("℃"))return icon(i,p.label(i))==TEMP&&p.label(i).contains("设定")?40:120;
            if(u.equals("kWh/100km"))return 50;
            if(u.equals("L/100km"))return 20;
            if(u.equals("km")&&p.label(i).contains("续航"))return p.label(i).contains("电续航")?200:1000;
            return 0;
        }
    }
}
