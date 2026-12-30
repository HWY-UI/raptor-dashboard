package local.menglong.duorange;

/** Edge-triggered, with a new baseline after stale, missing or out-of-order inputs. */
final class Rule {
    static final int UP=0,DOWN=1,EQUAL=2,ANY=3;
    static final String[] OPS={"达到或高于","降至或低于","变为指定值","状态变化"};
    final Signal signal;
    final int operation;
    final double threshold;
    final long interval;
    private long previousTime=-1,lastPlayed=-1;
    private double previous=Double.NaN;
    Rule(Signal s,int op,double value,int seconds){
        if(s==null||op<0||op>=OPS.length||seconds<1||seconds>3600||
             op!=ANY&&(!Engine.valid(value,s.lo,s.hi)||s.code&&Math.rint(value)!=value))throw new IllegalArgumentException();
        signal=s;operation=op;threshold=value;interval=seconds*1000L;
    }
    void reset(){previousTime=-1;previous=Double.NaN;}
    boolean observe(Engine.Frame frame,long now){
        return observeValue(frame,now,frame==null?Double.NaN:frame.get(signal));
    }
    boolean observeValue(Engine.Frame frame,long now,double value){
        if(frame==null||!frame.fresh(now)||!Double.isFinite(value)){reset();return false;}
        long time=frame.time;
        if(time==previousTime)return false;
        boolean fire=false;
        if(previousTime>=0&&time>previousTime&&time-previousTime<=4000){
            switch(operation){
                case UP:fire=previous<threshold&&value>=threshold;break;
                case DOWN:fire=previous>threshold&&value<=threshold;break;
                case EQUAL:fire=previous!=threshold&&value==threshold;break;
                case ANY:fire=value!=previous;break;
            }
        }
        previousTime=time;previous=value;
        if(!fire||(lastPlayed>=0&&now-lastPlayed<interval))return false;
        lastPlayed=now;return true;
    }
}
