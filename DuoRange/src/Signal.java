package local.menglong.duorange;

import java.util.Arrays;
import java.util.Locale;

/** Only these read-only signals are sent to the two known GWM interfaces.
 * Keep the first twelve in R2 wire order. A failed optional batch cannot shift them. */
enum Signal {
    SOC("car.ev_info.soc_of_battery","动力电量","%",0,100),
    SOC_ALT("car.ev_info.cur_battery_power_percentage","备用电量","%",0,100),
    TANK("car.basic.remain_fuel_percentage","油量","%",0,100),
    EV("car.basic.avg_ev_hundred_km_consumption","近百公里电耗","kWh/100km",0,80),
    GAS("car.basic.avg_fuel_hundred_km_consumption","近百公里油耗","L/100km",0,35),
    ODO("car.basic.total_odometer","总里程","km",0,3000000),
    CHARGE("car.ev_info.charging_state","充电状态",3),
    PLUG("car.ev_info.charging_gun_conn_state","慢充枪",1),
    FAST("car.ev_info.fast_charging_gun_conn_state","快充枪",1),
    MODE("car.ev_setting.power_model_config","动力模式",6),
    SPEED("car.basic.vehicle_speed","车速","km/h",0,350),
    GEAR("car.basic.current_gear","挡位",8),

    GEAR_ALT("car.basic.gear_status","备用挡位",8),
    HV("car.ev_info.phev_ahd_voltage","动力电压","V",0,1000),
    DOWN("car.ev_info.power_down_complete","高压下电完成",1),
    READY("car.basic.driving_ready_state","行驶就绪",1),
    LOCK("car.basic.door_lock_status","门锁",3),
    CHARGE_MIN("car.ev_info.charge_remaining_time","预计充电剩余","min",0,2880),
    ORIG_E("car.ev_info.electric_mode_remain_odometer","原车电续航","km",0,2500),
    ORIG_G("car.ev_info.fuel_mode_remain_odometer","原车油续航","km",0,6000),
    ORIG_ALL("car.basic.remain_odometer","原车综合续航","km",0,8500),
    EQUIV("car.basic.avg_phev_hundred_km_consumption","综合折算油耗","L/100km",0,100),
    OUT("car.basic.outside_temp","车外温度","℃",-60,90),
    INSIDE("car.basic.inside_temp","车内温度","℃",-50,90),
    HVAC("car.hvac.driver_temperature","主驾设定","℃",10,40),
    FAN("car.hvac.fan_speed","风量","档",0,15),
    AC("car.hvac.ac_enable","空调制冷",1),
    AUTO("car.hvac.auto_enable","自动空调",1),
    CYCLE("car.hvac.cycle_mode","循环模式",5),
    RPM("car.basic.engine_speed","发动机转速","rpm",0,12000),
    RUN("car.basic.engine_state","发动机状态",5),
    DRIVE("car.drive_setting.drive_mode","驾驶模式",40),
    POWER("car.ev_info.motor_power","电机功率","kW",-500,500),
    MOTOR("car.ev_info.motor_speed","电机转速","rpm",-30000,30000),
    AUX("car.basic.battery_voltage","低压电池","V",0,30),
    COOLANT("car.basic.coolant_temp","冷却液温度","℃",-60,200),
    TRANS("car.basic.transmission_oil_temp","变速箱油温","℃",-60,240),
    TRIP("car.basic.cur_journey_odometer","本次里程","km",0,20000),
    TRIP_SPEED("car.basic.cur_journey_avg_speed_a","本次均速","km/h",0,350),
    TRIP_EV("car.basic.cur_journey_avg_ev_consumption_a","本次电耗","kWh/100km",0,200),
    TRIP_GAS("car.basic.cur_journey_avg_fuel_consumption_a","本次油耗","L/100km",0,100),
    LEFT("car.basic.left_turn_light_status","左转向灯",1),
    RIGHT("car.basic.right_turn_light_status","右转向灯",1),
    LOW("car.basic.low_beam_light_status","近光灯",1),
    HIGH("car.basic.high_beam_light_status","远光灯",1),
    WARN("car.basic.hazard_light_status","双闪",1),
    BRAKE("car.basic.brake_pedal","制动踏板",1),
    EPB("car.basic.epb_state","电子驻车",5),
    ACCEL("car.basic.acceleration_pedal_position","加速踏板","%",0,100),
    WHEEL("car.basic.steering_wheel_angle","方向盘转角","°",-1080,1080),
    ALT("car.basic.altitude.status","海拔","m",-500,10000),
    SLOPE("car.basic.slope.status","坡度","°",-90,90),
    ACC("car.intelligent_driving_info.acc_state","巡航状态",15),
    LDW("car.intelligent_driving_setting.las.ldw_state","车道偏离状态",15),
    FCS("car.intelligent_driving_setting.fas.pcs_state","前碰撞状态",15),
    FATIGUE("car.drive_setting.fatigue_monitor_state","疲劳监测状态",15),
    IGNITION("car.basic.power_mode","电源状态",8),
    REGEN("car.ev_setting.energy_recovery_level","能量回收",8),
    AMPS("car.ev_info.cur_charge_current","充电电流","A",-900,900),
    LIMIT("car.ev_setting.charge_soc_limit_config","充电上限","%",0,100),
    TPMS("car.basic.tpms_status","胎压 / 胎温",8),
    DOORS("car.basic.door_status","车门",63),
    WINDOWS("car.basic.window_status","车窗",15),
    IVI("sys.basic.ivi_power_mode","车机电源状态",10),
    PHEV_ALL("car.basic.phev_remain_odometer","原车混动续航","km",0,8500),
    HANDBRAKE("car.basic.hand_brake_status","机械手刹",1),
    AUX_PCT("car.basic.battery_power_level","12V 电量","%",0,100),
    WHEEL_ALT("car.basic.wheel_steering.status","轮胎转向","°",-180,180),
    PRESSURE("car.basic.baropressure","大气压（原始）","原始值",0,150000),
    COMPASS("car.basic.compass.status","指南针方位","°",0,360),
    GFORCE("car.basic.vehicle_longitudinal_acceleration","纵向加速度","m/s²",-50,50),
    FUEL_AVG("car.basic.avg_fuel_consumption","平均油耗","L/100km",0,90),
    TRIP_TIME("car.basic.cur_journey_drivetime","本次行驶时间","原始值",0,1000000),
    BELT("car.basic.seat_belt_warning","安全带告警",7),
    LAMP("car.light_setting.position_lamp_enable","位置灯",1),
    INST_E("car.ev_info.Instant_energy_consumption","瞬时电耗","原始值",-500,500),
    INST_G("car.basic.instant_fuel_consumption","瞬时油耗","原始值",0,500),
    CONSUME("car.ev_info.energy_consume_info","能耗信息（有效项）",32),
    CYCLE_CONSUME("car.ev_info.cycle_energy_consume_info","周期能耗（有效项）",32),
    FLOW("car.ev_info.energy_drive_state","能量流",255),
    THERMAL("car.ev_info.batt_heat_runaway_notify","电池热告警（原始码）",10),
    FAN_FINE("car.hvac.fan_speed_stepless","无级风量","原始值",0,100),
    CHARGE_MODE("car.ev_setting.charge_mode","充电模式",12),
    CHARGE_TARGET("car.ev_setting.charge_soc_target_config","目标电量","%",0,100),
    SAVE_LIMIT("car.ev_setting.charge_save_mode_limit_config","保电上限","%",0,100),
    PARK_CHARGE("car.ev_setting.park_eng_charge","驻车补电",1),
    PARK_MODE("car.ev_setting.park_eng_charge_mode","驻车补电模式",12),
    PARK_TARGET("car.ev_setting.park_eng_charge_target_soc","驻车补电目标","%",0,100),
    APPOINT("car.ev_setting.appoint_charge_set","预约充电状态",12),
    V2L("car.ev_setting.vehicle_to_device_discharge_enable","对外放电",1),
    HOLD("car.ev_setting.power_reserve_config","电量保持","%",0,100),
    AVAS("car.ev.setting.avas_mode_switch","行人提示音状态",12),
    ESP("car.drive.setting.esp_enable","车身稳定系统",1),
    AVH("car.drive.setting.avh_enable","自动驻车",1),
    ESP_ALT("car.drive_setting.esp_enable","车身稳定系统（备用）",1),
    // The plugin accepts vehicle.* only. Never send it the car.* batch.
    V_SPEED("vehicle.basic.vehicle_speed.value","插件车速","km/h",0,350),
    V_MODE("vehicle.drive_setting.power_model.value","插件动力模式",6),
    V_DRIVE("vehicle.drive_setting.drive_mode.value","插件驾驶模式",40),
    V_RUN("vehicle.basic.engine_state.value","插件发动机状态",5);

    static final Signal[] ALL=values();
    static final int CORE=GEAR_ALT.ordinal(), PLUGIN=V_SPEED.ordinal();
    static final Signal[] FAST_FIELDS={SPEED,GEAR,GEAR_ALT,RPM,POWER,LEFT,RIGHT,BRAKE,ACCEL,WHEEL,READY,RUN};
    static final String[] FAST_IDS=new String[FAST_FIELDS.length];
    static {for(int i=0;i<FAST_FIELDS.length;i++)FAST_IDS[i]=FAST_FIELDS[i].id;}
    static final String[] EXTRA_IDS=ids(CORE,PLUGIN), PLUGIN_IDS=ids(PLUGIN,ALL.length);
    final String id,label,unit;
    final double lo,hi;
    final boolean code;
    Signal(String id,String label,int max){this(id,label,"",0,max);}
    Signal(String id,String label,String unit,double lo,double hi){
        this.id=id;this.label=label;this.unit=unit;this.lo=lo;this.hi=hi;code=unit.isEmpty();
    }
    static String[] ids(int first,int end){
        String[] out=new String[end-first];
        for(int i=first;i<end;i++)out[i-first]=ALL[i].id;
        return out;
    }
    static Signal byId(String id) {
        for(Signal field:ALL)if(field.id.equals(id))return field;
        return null;
    }
    static double[] vector(String raw,int length){
        if(raw==null||raw.length()>256)return null;
        String s=raw.trim();
        if(!s.startsWith("[")||!s.endsWith("]"))return null;
        String[] parts=s.substring(1,s.length()-1).split(",",-1);
        if(parts.length!=length)return null;
        double[] out=new double[length];
        for(int i=0;i<length;i++)out[i]=Engine.read(parts[i],-40,450);
        return out;
    }
    static double[] tires(String raw){
        double[] values=vector(raw,8);
        if(values==null){values=new double[8];Arrays.fill(values,Engine.NA);return values;}
        for(int i=0;i<8;i++){
            double v=values[i];
            if(i%2==0){
                if(v>.5&&v<=4.5)v*=100;
                values[i]=Engine.valid(v,80,450)?v:Engine.NA;
            }else if(!Engine.valid(v,-40,125))values[i]=Engine.NA;
        }
        return values;
    }
    boolean vectorSignal(){
        return this==TPMS||this==DOORS||this==WINDOWS||this==CONSUME||this==CYCLE_CONSUME;
    }
    double parse(String s){
        if(s==null)return Engine.NA;
        // Most status fields arrive as a single decimal code. Vectors must
        // still pass their separate structural checks below.
        if(s.length()==1&&!vectorSignal()){
            char c=s.charAt(0);
            if(c>='0'&&c<='9'){int n=c-'0';return n>=lo&&n<=hi?n:Engine.NA;}
            if(this==GEAR||this==GEAR_ALT){
                int idx="NRDPSM".indexOf(c);
                if(idx>=0)return idx;
            }
        }
        if(this==CONSUME||this==CYCLE_CONSUME){
            // The reference has no verified column layout for these vectors.
            // Report a count, never treat a vector member as a consumption rate.
            if(s==null||s.length()>1024)return Engine.NA;
            String raw=s.trim();
            if(!raw.startsWith("[")||!raw.endsWith("]"))return Engine.NA;
            String[] items=raw.substring(1,raw.length()-1).split(",",-1);
            if(items.length>32)return Engine.NA;
            int count=0;
            for(String item:items){
                double v=Engine.read(item,-10000,10000);
                if(Double.isFinite(v)&&v!=-1)count++;
            }
            return count==0?Engine.NA:count;
        }
        if(this==TPMS){
            int count=0;for(double v:tires(s))if(Double.isFinite(v))count++;
            return count==0?Engine.NA:count;
        }
        if(this==DOORS||this==WINDOWS){
            double[] v=vector(s,this==DOORS?6:4);if(v==null)return Engine.NA;
            int mask=0;
            for(int i=0;i<v.length;i++){
                if(!Engine.valid(v[i],0,100))return Engine.NA;
                if(this==DOORS?v[i]>0:v[i]==0)mask|=1<<i;
            }
            return mask;
        }
        if(s==null||s.length()>48)return Engine.NA;
        String t=s.trim();
        if(this==GEAR||this==GEAR_ALT){
            String gear=t.toUpperCase(Locale.ROOT);
            if(gear.length()==1){
                int idx="NRDPSM".indexOf(gear);
                if(idx>=0)return idx;
            }
        }
        if(this==CHARGE){
            if(t.equals("未充电"))return 0;
            if(t.equals("充电中"))return 1;
            if(t.equals("已完成"))return 2;
            if(t.equals("故障"))return 3;
        }
        if(this==PLUG||this==FAST){
            if(t.equals("未连接"))return 0;
            if(t.equals("已连接"))return 1;
        }
        if(this==MODE||this==V_MODE){
            if(t.equals("智能混动"))return 0;
            if(t.equals("纯电优先"))return 1;
            if(t.equals("纯电"))return 3;
        }
        if(this==LOCK){
            if(t.equals("上锁")||t.equalsIgnoreCase("locked"))return 1;
            if(t.equals("解锁")||t.equalsIgnoreCase("unlocked"))return 0;
        }
        if(code && (hi==1||this==CHARGE)){
            if("off".equalsIgnoreCase(t)||"false".equalsIgnoreCase(t))return 0;
            if("on".equalsIgnoreCase(t)||"true".equalsIgnoreCase(t))return 1;
        }
        double v=Engine.read(t,lo,hi);
        if(v==-1&&this!=OUT&&this!=COOLANT)return Engine.NA;
        if(code&&v!=Math.rint(v))return Engine.NA;
        return v;
    }
    // Optional display labels from the reference Manager183DecoderSupport.Modes.
    // Unknown firmware codes stay visible as numbers, never drive an action.
    static String driving(int n){
        switch(n){
            case 0:return "标准";case 1:return "运动";case 2:return "经济";case 3:return "雪地";
            case 4:return "沙地";case 5:return "泥地";case 6:return "越野";case 7:return "运动+";
            case 8:return "自动";case 11:return "四驱";case 12:return "4L";case 16:return "专家";
            case 18:return "岩石";case 19:return "凹凸路";case 20:return "泥砂";case 21:return "山地";
            case 25:return "狂暴";case 26:return "赛道";case 28:return "2H";case 29:return "4H";
            case 30:return "涉水";case 31:return "低速涉水";default:return "模式码 "+n;
        }
    }
    String text(double v,boolean reverse){
        if(!Double.isFinite(v))return "—";
        int n=(int)v;
        switch(this){
            case TPMS:return n+" / 8 项";
            case DOORS:case WINDOWS:
                if(n==0)return "全关";
                String[] names={"左前","右前","左后","右后","尾门","引擎盖"};
                StringBuilder t=new StringBuilder();
                for(int i=0;i<names.length;i++)if((n&(1<<i))!=0)t.append(names[i]).append(" ");
                return t+"开";
            case GEAR:case GEAR_ALT:
                if(n==4&&reverse)return "R";
                if(n>=0&&n<=5)return "NRDPSM".substring(n,n+1);
                break;
            case DRIVE:case V_DRIVE:return driving(n);
            case V_MODE:return "原始码 "+n;
            case MODE:
                if(n==0||n==2||n==5)return "智能混动";
                if(n==1||n==6)return "纯电优先";
                if(n==3)return "纯电";
                break;
            case CHARGE:return new String[]{"未充电","充电中","已完成","故障"}[n];
            case PLUG:case FAST:return n==0?"未连接":"已连接";
            case LOCK:return n==0?"解锁":n==1?"上锁":"状态码 "+n;
            case CYCLE:return n==0?"内循环":n==1?"外循环":n==2?"自动循环":"状态码 "+n;
            case CONSUME:case CYCLE_CONSUME:return n+" 项";
            case FLOW:return n==10?"EV 待机":"状态码 "+n;
            case READY:return n==1?"READY":"未就绪";
            case DOWN:return n==1?"已完成":"未完成";
            default:
                if(code&&hi==1)return n==0?"关":"开";
        }
        return number(v)+(unit.isEmpty()?"":" "+unit);
    }
    static String number(double v){
        if(!Double.isFinite(v))return "—";
        if(v==Math.rint(v))return Long.toString((long)v);
        if(Math.abs(v)<10000000&&Math.round(v*100)/100d==v)return Double.toString(v);
        return String.format(Locale.ROOT,"%.2f",v).replaceFirst("0+$","").replaceFirst("\\.$","");
    }
    static double[] decode(String[] raw,String[] extra,String[] plugin,double[] wheels){
        double[] out=new double[ALL.length];Arrays.fill(out,Engine.NA);
        unpack(out,raw,0,CORE,null);unpack(out,extra,CORE,PLUGIN,wheels);unpack(out,plugin,PLUGIN,ALL.length,null);
        return out;
    }
    private static void unpack(double[] out,String[] a,int from,int until,double[] wheels){
        if(a==null||a.length!=until-from)return;
        // Unrequested positions in a compact response are already NaN.
        // Do not parse them as empty scalar or tire-vector readings.
        for(int i=from;i<until;i++){
            String raw=a[i-from];
            if(raw==null)continue;
            if(i==TPMS.ordinal()&&wheels!=null){
                int count=0;for(double v:wheels)if(Double.isFinite(v))count++;
                if(count>0)out[i]=count;
            }else out[i]=ALL[i].parse(raw);
        }
    }
}
