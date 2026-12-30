package local.menglong.duorange;

import static local.menglong.duorange.Signal.*;

/** A legible explanation of the actual calculation. Does not modify the trip or learning state. */
final class RangeInsight {
    private RangeInsight(){}
    static String why(Engine e,Engine.Params p,Engine.Frame f,long now,int kind){
        if(f==null||!f.fresh(now))return "尚无新鲜车况";
        if(p==null||!p.legal())return "续航参数无效";
        Engine.Pair ranges=e.calc(f,p,now);
        if(kind==0){
            if(!Double.isFinite(f.soc))return f.socInput==0?"缺少动力电量，两路电量均无效":
                "已选「"+Engine.SOC_CHOICES[f.socInput]+"」，该路无有效读数。可在车辆数据页核对来源";
            if(f.highOff)return "高压未确认可用，暂不估算纯电续航";
            double floor=e.cutoff(p,f);
            String origin=floor>p.cutoff?"原车 5 km 学习保留点":"设置的保留点";
            if(f.soc<=floor)return "电量 "+number(f.soc)+"% 已到"+origin+" "+number(floor)+"%，可用纯电续航为 0 km";
            if(!Double.isFinite(e.rateE(p)))return "未取得纯电电耗，请等待纯电记录或在续航参数中填入实测值";
            if(ranges.e.isEmpty())return "超出有效估算范围";
            return "("+number(f.soc)+" − "+number(floor)+") × "+number(e.capacity(p,f))+" ÷ "+number(e.rateE(p))+
                " ≈ "+ranges.e+" km\n"+(f.socField==SOC?"主电量":"备用电量")+" · "+(p.userE>0?"手填电耗":"纯电学习记忆")+(e.health.useForRange&&e.health.matches(f)&&e.health.usable(p)?" · 容量学习值":" · 档案容量")+e.grade.detail(true)+
                "\n"+origin+" "+number(floor)+"% · 手填与学习值取较高者";
        }
        if(!Double.isFinite(f.tank))return "缺少有效油量，原车油续航不替代估算";
        if(kind==2)return number(f.tank)+"% · "+number(p.liters)+" L 油箱"+
            (p.calibrated()?" · 校准点 "+number(p.markPct)+"% 对应 "+number(p.markLiters)+" L":" · 按百分比估算")+
            "\n升数显示到 0.1 L，续航使用舍入前的油量计算";
        if(f.tank==0)return "油量读数为 0%，燃油续航为 0 km";
        if(!Double.isFinite(e.rateG(p)))return "缺少亏电油耗。可填入实测值、使用加满法或等待低电量混动学习";
        if(ranges.g.isEmpty())return "超出有效估算范围";
        return number(p.remaining(f.tank))+" L × 100 ÷ "+number(e.rateG(p))+" ≈ "+ranges.g+" km\n"+
            (p.calibrated()?"使用油表校准点":"按油量百分比")+" · "+(p.userG>0?"手填亏电油耗":"混动学习记忆")+e.grade.detail(false);
    }
    static String parked(Engine.Frame f,long now,boolean latched){
        if(f==null||!f.fresh(now))return latched?"曾检测到行驶，等待新鲜停车车况":"等待车速和挡位数据";
        if(f.conflict)return "两路挡位冲突，请核对主挡位与备用挡位";
        if(f.speed>0)return "检测到非零车速，暂停编辑";
        if(f.pluginPending)return "插件车速尚未返回，等待停车确认";
        if(Double.isFinite(f.gear)&&f.gear!=3)return "尚未处于 P 挡";
        if(!Double.isFinite(f.speed))return "两路车速都未取得";
        if(!Double.isFinite(f.gear))return "没有可用挡位";
        if(!f.parked(now))return "车况超过 3 秒，等候新的完整帧";
        return latched?"等待完整帧确认静止":"已确认 P 挡和零速";
    }
}
