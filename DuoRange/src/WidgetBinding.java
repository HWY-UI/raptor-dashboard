package local.menglong.duorange;

import java.util.*;

/** Rebind exactly one position in a disposable draft. Rejected edits never touch the active layout. */
final class WidgetBinding {
    static String id(Positions p,int slot){
        return slot<Positions.FIXED?"fixed."+slot:p.fields[slot-Positions.FIXED].id;
    }
    static int index(Positions p,String field){
        for(int i=0;i<p.end();i++)if(p.shown(i)&&id(p,i).equals(field))return i;
        return -1;
    }
    static String title(String id){
        if(id.startsWith("fixed.")){
            int slot=Integer.parseInt(id.substring(6));
            return slot==0?"纯电续航":slot==1?"燃油续航":slot==2?"剩余油量":Positions.LABELS[slot];
        }
        return CustomData.find(id).label;
    }
    static void remove(Positions pos,int at){
        if(!pos.shown(at))return;
        if(at<Positions.FIXED){
            pos.setMask(pos.mask()&~(1<<at));pos.look[at]=0;
        }else{
            for(int j=at;j<pos.end()-1;j++){
                pos.fields[j-Positions.FIXED]=pos.fields[j-Positions.FIXED+1];
                pos.x[j]=pos.x[j+1];pos.y[j]=pos.y[j+1];pos.s[j]=pos.s[j+1];pos.look[j]=pos.look[j+1];
            }
            pos.count--;pos.fields[pos.count]=null;pos.look[Positions.FIXED+pos.count]=0;
        }
    }
    static int assign(Positions p,int at,String id,int spec){
        if(!WidgetLook.legal(spec))throw new IllegalArgumentException("组件样式无效");
        int known=index(p,id);
        if(known!=-1&&at!=known)throw new IllegalArgumentException("此数据已在布局中，请直接选中它调整样式");
        boolean fresh=at<0;
        if(!fresh&&!p.shown(at))throw new IllegalArgumentException("请重新选择项目");
        float x=fresh?.82f:p.x[at],y=fresh?.25f:p.y[at];
        float size=fresh?0:p.s[at];int previous=fresh?0:p.look[at];
        if(known<0){
            if(!fresh)remove(p,at);
            if(id.startsWith("fixed.")){
                at=Integer.parseInt(id.substring(6));
                if(at<0||at>=Positions.FIXED)throw new IllegalArgumentException("数据项无效");
                p.setMask(p.mask()|1<<at);
            }else{
                CustomData.Field item=CustomData.find(id);
                if(item==null||p.count>=p.fields.length)throw new IllegalArgumentException("没有可添加的字段");
                at=Positions.FIXED+p.count;p.fields[p.count++]=item;
            }
        }
        p.look[at]=spec;
        if(fresh||previous==0&&spec!=0)size=spec==0?(at<2?.075f:at<Positions.FIXED?.052f:.043f):WidgetLook.initial(spec);
        if(spec==0&&previous!=0)size=at<2?.075f:at<Positions.FIXED?.052f:.043f;
        if(!p.fitWidget(at,x,y,size))throw new IllegalArgumentException("没有足够的空位，请先缩小或移动附近读数");
        return at;
    }
}
