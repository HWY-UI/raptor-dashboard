package local.menglong.duorange;

import android.os.*;
import java.util.Arrays;

/** Local binder fixtures. Remote failures here are synthetic, no car connection required. */
final class ReadTest {
    static int count;
    static void ok(boolean good,String why){if(!good)throw new AssertionError(why);count++;}
    private static final String CALLER="local.menglong.duorange.probe";
    private static class Fake extends Binder {
        int chunks,large,singles,core,optional;
        boolean support,denySingle,denyNarrow,shortNarrow,partialNarrow;int narrow,health;boolean denyHealth,shortHealth;
        boolean deny,deniedCore,split,missing,wrong,plugin;
        IBinder callback;
        @Override protected boolean onTransact(int code,Parcel in,Parcel out,int flags)throws RemoteException{
            in.enforceInterface(Adapter.DESCRIPTOR);
            ok(flags==0,"flags");
            if(code==3){
                ok(CALLER.equals(in.readString()),"own identity on subscription");
                ok(Arrays.equals(in.createStringArray(),plugin?Signal.PLUGIN_IDS:Signal.ids(0,Signal.PLUGIN)),"allowed subscription");
                callback=in.readStrongBinder();ok(in.dataAvail()==0,"subscribe length");
                out.writeNoException();out.writeInt(1);return true;
            }
            ok(in.readInt()==1&&CALLER.equals(in.readString()),"own identity on read");
            String[] keys=in.createStringArray();
            ok(in.createStringArray().length==0&&in.readInt()==1,"read modifiers");
            Bundle options=in.readBundle();
            ok(in.dataAvail()==0,"frame length");
            for(String id:keys)ok(Signal.byId(id)!=null&&id.startsWith("vehicle.")==plugin,"source isolation "+id);
            if(code==6){
                singles++;
                ok(options!=null&&options.isEmpty()&&keys.length==1,"single read");
                if(Signal.byId(keys[0]).ordinal()>=Signal.CORE&&!plugin){
                    optional++;
                    if(denySingle){out.writeException(new SecurityException("support denied"));return true;}
                }
                Bundle data=new Bundle();
                if(keys[0].equals(Signal.SOC.id))data.putIntArray("data",new int[]{88});
                else if(support&&keys[0].equals(Signal.SOC_ALT.id))data.putInt("result",78);
                else if(keys[0].equals(Signal.TANK.id))data.putFloat("result",60f);
                else if(keys[0].equals(Signal.V_SPEED.id))data.putString("value","9");
                else if(support&&keys[0].equals(Signal.HV.id))data.putLongArray(Signal.HV.id,new long[]{393});
                else if(support&&keys[0].equals(Signal.GEAR_ALT.id))data.putString("data","D");
                else if(support&&keys[0].equals(Signal.LOCK.id))data.putBoolean("data",true);
                else if(support&&keys[0].equals(Signal.DOWN.id))data.putString("value","1023");
                out.writeNoException();out.writeInt(1);out.writeBundle(data);
                return true;
            }
            ok(code==1&&options==null,"only batch and single queries");
            String[] vals=new String[keys.length];
            if(plugin){
                for(String key:keys)ok(key.startsWith("vehicle."),"plugin isolation");
            }else if(Arrays.equals(keys,Engine.IDS)){
                if(deniedCore){out.writeException(new SecurityException("simulated denial"));return true;}
                core++;vals=new String[]{missing?null:"88",null,missing?null:"60","24.8","0","99043","0","0","0","3","0","P"};
                if(wrong)vals=new String[]{"13","66.1"};
            }else if(Arrays.equals(keys,Signal.FAST_IDS)){
                vals[0]="17";vals[3]="1710";
            }else{
                if(Arrays.equals(keys,CarRead.ReadPlan.HEALTH_KEYS)){
                    health++;
                    if(denyHealth){out.writeException(new SecurityException("test denied health extension"));return true;}
                    if(shortHealth){out.writeNoException();out.writeStringArray(new String[]{"5.1"});return true;}
                }
                if(Arrays.equals(keys,CarRead.ReadPlan.ENERGY_KEYS)){
                    narrow++;
                    if(denyNarrow){out.writeException(new SecurityException("test no energy"));return true;}
                    if(shortNarrow){out.writeNoException();out.writeStringArray(new String[]{"88"});return true;}
                }
                if(keys.length==Signal.EXTRA_IDS.length){
                    large++;
                    if(deny){out.writeException(new SecurityException("simulated limited access"));return true;}
                    if(split){out.writeNoException();out.writeStringArray(null);return true;}
                }else chunks++;
                for(int i=0;i<keys.length;i++){
                    Signal f=Signal.byId(keys[i]);
                    if(f==Signal.GEAR_ALT&&!support&&!(partialNarrow&&Arrays.equals(keys,CarRead.ReadPlan.ENERGY_KEYS)))vals[i]="P";
                    if(f==Signal.HV&&!support)vals[i]="360";
                    if(f==Signal.TPMS)vals[i]="[250,20,252,21,240,23,240,24]";
                    if(f==Signal.OUT)vals[i]="-1";
                    if(f==Signal.AMPS)vals[i]="16.8";
                    if(f==Signal.TRIP)vals[i]="11.3";
                    if(f==Signal.TRIP_EV)vals[i]="20.9";
                    if(f==Signal.TRIP_GAS||f==Signal.RPM)vals[i]="0";
                    if(f==Signal.AVH)vals[i]="true";
                    if(f==Signal.DOORS)vals[i]="[0,1,0,0,0,0]";
                }
                if(split&&keys[0].equals(Signal.EXTRA_IDS[24]))vals=new String[]{"300"};
            }
            out.writeNoException();out.writeStringArray(vals);return true;
        }
    }
    static void event(IBinder callback,Signal f,String value,Bundle data)throws RemoteException{
        Parcel q=Parcel.obtain(),r=Parcel.obtain();
        try{
            q.writeInterfaceToken("com.gwm.android.adapter.IDataChangedListener");
            q.writeString(f.id);q.writeString(value);q.writeInt(data!=null?1:0);
            if(data!=null)q.writeBundle(data);
            ok(callback.transact(1,q,r,0),"push event");r.readException();
        }finally{q.recycle();r.recycle();}
    }
    static int run()throws RemoteException{
        count=0;
        int uid=android.os.Process.myUid();
        Fake a=new Fake(),b=new Fake();b.plugin=true;
        Adapter.Push push=new Adapter.Push(false),plugin=new Adapter.Push(true);
        CarRead.ReadPlan plan=new CarRead.ReadPlan();
        push.bind(uid);plugin.bind(uid);
        ok(Adapter.subscribe(a,CALLER,Signal.ids(0,Signal.PLUGIN),push),"main subscription");
        ok(Adapter.subscribe(b,CALLER,Signal.PLUGIN_IDS,plugin),"plugin subscription");
        a.missing=a.split=true;
        CarRead.Sample sample=new CarRead.Sample(SystemClock.elapsedRealtime());
        sample.main(a,CALLER,push,plan);
        ok(a.large==1&&a.chunks==CarRead.ReadPlan.CHUNKS,"bounded batch retry");
        ok(a.singles-a.optional==2&&sample.singles==2,"fallback core fields");
        ok(a.optional==3&&sample.supplementRequests==3&&sample.supplements==0,"bounded optional fallbacks");
        Engine.Frame f=sample.frame();
        ok(f.soc==88&&f.tank==60&&f.gear==3&&f.get(Signal.HV)==360,"successful fallback");
        ok(f.get(Signal.OUT)==-1&&f.tire(6)==240&&f.get(Signal.AVH)==1&&f.get(Signal.DOORS)==2,"stable offsets on a short reply");
        ok(Double.isNaN(f.get(Signal.ALL[Signal.CORE+24])),"unknown part isolated");
        sample=new CarRead.Sample(SystemClock.elapsedRealtime());
        sample.main(a,CALLER,push,plan);
        ok(a.optional==3&&sample.supplementRequests==0,"avoid repeated empty supplements");
        ok(f.origin(Signal.TANK)==Engine.Path.SINGLE&&f.origin(Signal.EV)==Engine.Path.BATCH,"core paths");
        ok(f.origin(Signal.HV)==Engine.Path.SPLIT&&f.origin(Signal.LOCK)==Engine.Path.EMPTY,"split and absent paths");
        ok(a.large==1&&a.chunks==CarRead.ReadPlan.CHUNKS*2-1,"remember smaller batches and skip failed slice");
        sample.plugin(b,CALLER,plugin);
        ok(sample.frame().moving()&&sample.frame().speed==9,"plugin speed fallback");
        ok(plan.fastBatch(a,CALLER,Signal.FAST_IDS)[0].equals("17"),"fast path");
        ok(sample.frame().origin(Signal.V_SPEED)==Engine.Path.SINGLE,"plugin bundle path");
        plan.reset();a.split=false;a.deny=true;a.missing=false;
        for(int i=0;i<2;i++){
            sample=new CarRead.Sample(SystemClock.elapsedRealtime());
            sample.main(a,CALLER,push,plan);
            ok(sample.optionalMismatch&&sample.frame().soc==88&&sample.frame().tank==60,"limited permission");
        }
        ok(a.large==2&&plan.state().contains("未授权")&&a.optional==3&&plan.fastBatch(a,CALLER,Signal.FAST_IDS)==null,
            "no retry on denied optional reads");
        a.deniedCore=true;
        try{
            new CarRead.Sample(SystemClock.elapsedRealtime()).main(a,CALLER,push,plan);
            throw new AssertionError("expected denied core");
        }catch(SecurityException expected){ok(a.large==2,"denied primary stops all further reads");}
        a.deniedCore=false;a.deny=false;a.wrong=true;
        plan.reset();sample=new CarRead.Sample(SystemClock.elapsedRealtime());
        sample.main(a,CALLER,push,plan);
        ok(sample.mismatch&&sample.frame().soc==88&&sample.frame().tank==60&&!sample.frame().parked(SystemClock.elapsedRealtime()),"bad core cannot invent park");
        Fake fallback=new Fake();fallback.support=fallback.missing=true;
        plan.reset();
        long tick=SystemClock.elapsedRealtime();
        sample=new CarRead.Sample(tick);event(a.callback,Signal.SOC,"88.5",null);
        sample.main(fallback,CALLER,push,plan);f=sample.frame();
        ok(fallback.optional==5&&sample.supplements>=2,"supplement limit");
        ok(f.soc==88.5&&f.origin(Signal.SOC)==Engine.Path.PUSH&&f.via(Signal.SOC).contains("适配服务"),"push vs single");
        ok(f.get(Signal.HV)==393&&f.origin(Signal.HV)==Engine.Path.SINGLE&&!f.has(Signal.DOWN),"single optional and sentinel");
        ok(f.conflict&&f.moving()&&!f.parked(tick),"gear from optional single can veto a stop");
        sample.paths[0]=null;ok(f.origin(Signal.SOC)==Engine.Path.PUSH,"immutable provenance");
        Engine.Frame fast=f.motion(plan.fastBatch(a,CALLER,Signal.FAST_IDS),new String[]{"11"});
        ok(fast.origin(Signal.SPEED)==Engine.Path.QUICK&&fast.origin(Signal.V_SPEED)==Engine.Path.QUICK&&
           fast.origin(Signal.SOC)==Engine.Path.PUSH&&f.origin(Signal.SPEED)==Engine.Path.BATCH&&fast.time==f.time,"fast provenance isolated");
        plan.reset();
        Fake choice=new Fake();choice.support=true;
        CarRead.Sample manual=new CarRead.Sample(SystemClock.elapsedRealtime());
        manual.selectedSoc=2;manual.main(choice,CALLER,push,plan);
        ok(manual.frame().get(Signal.SOC)==88&&manual.frame().selectSoc(2).soc==78&&
           manual.frame().origin(Signal.SOC_ALT)==Engine.Path.SINGLE,"selected alternate supplemented despite main");
        fallback.denySingle=true;plan.reset();
        for(int i=0;i<2;i++){
            sample=new CarRead.Sample(SystemClock.elapsedRealtime());sample.main(fallback,CALLER,push,plan);
            ok(sample.frame().tank==60&&sample.frame().soc==88&&!sample.frame().has(Signal.HV),"no residual extras on refusal");
        }
        ok(fallback.optional==6,"no more single support during this denied binding");
        Bundle wheel=new Bundle();wheel.putDoubleArray("data",new double[]{247,27,244,26,245,28,250,29});
        ok(Signal.tires(Adapter.unpack(wheel,Signal.TPMS))[6]==250,"bounded numeric vector");
        wheel.putDoubleArray("data",new double[33]);
        ok(Adapter.unpack(wheel,Signal.TPMS)==null,"reject oversized vector");
        Fake compact=new Fake();plan.reset();
        sample=new CarRead.Sample(SystemClock.elapsedRealtime());sample.main(compact,CALLER,push,plan);
        ok(sample.frame().has(Signal.OUT)&&compact.large==1,"full first");
        sample=new CarRead.Sample(SystemClock.elapsedRealtime());sample.scope=CarRead.Scope.DIGITS;
        sample.main(compact,CALLER,push,plan);
        ok(compact.narrow==1&&compact.large==1&&sample.frame().soc==88&&sample.frame().tank==60&&
           sample.frame().get(Signal.HV)==360&&sample.frame().get(Signal.GEAR_ALT)==3&&!sample.frame().has(Signal.OUT),
           "smaller query maps to correct slots without old data");
        compact.partialNarrow=true;
        sample=new CarRead.Sample(SystemClock.elapsedRealtime());sample.scope=CarRead.Scope.DIGITS;
        sample.main(compact,CALLER,push,plan);
        ok(compact.narrow==2&&compact.large==2&&sample.frame().get(Signal.GEAR_ALT)==3,"lost previously available gear restores full request");
        compact.partialNarrow=false;
        sample.main(compact,CALLER,push,plan);ok(compact.narrow==2&&compact.large==3,"no repeated partial queries");
        plan.reset();compact.shortNarrow=true;
        sample.main(compact,CALLER,push,plan);ok(compact.narrow==3&&compact.large==4,"unsupported size restores full request");
        plan.reset();compact.shortNarrow=false;compact.denyNarrow=true;
        sample=new CarRead.Sample(SystemClock.elapsedRealtime());sample.scope=CarRead.Scope.DIGITS;
        sample.main(compact,CALLER,push,plan);sample.main(compact,CALLER,push,plan);
        ok(compact.narrow==4&&compact.large==4&&plan.state().contains("未授权"),"explicit refusal stops all optional queries");
        long now=SystemClock.elapsedRealtime();
        Fake battery=new Fake();plan.reset();
        ok(CarRead.ReadPlan.HEALTH_KEYS.length==12&&CarRead.ReadPlan.HEALTH_FIELDS.length==4,"compact health size");
        sample=new CarRead.Sample(now);sample.scope=CarRead.Scope.CAPACITY;
        sample.main(battery,CALLER,push,plan);
        Engine.Frame cap=sample.frame();
        ok(cap.get(Signal.TRIP)==11.3&&cap.get(Signal.TRIP_EV)==20.9&&cap.get(Signal.TRIP_GAS)==0&&
            cap.get(Signal.RPM)==0&&!cap.has(Signal.OUT)&&cap.get(Signal.HV)==360,"capacity slot mapping");
        ok(battery.health==1&&battery.core==1&&battery.narrow==0&&battery.large==0&&battery.chunks==1,
            "same number of batch calls");
        sample=new CarRead.Sample(now);sample.scope=CarRead.Scope.DIGITS;
        sample.main(battery,CALLER,push,plan);
        ok(!sample.frame().has(Signal.TRIP_EV)&&battery.narrow==1,"no stale trip data");
        battery.shortHealth=true;
        sample=new CarRead.Sample(now);sample.scope=CarRead.Scope.CAPACITY;
        sample.main(battery,CALLER,push,plan);sample.main(battery,CALLER,push,plan);
        ok(battery.health==2&&battery.narrow==3&&battery.large==0&&!sample.frame().has(Signal.TRIP)
           &&sample.frame().soc==88&&sample.frame().get(Signal.HV)==360,"malformed extension falls back once");
        battery.denyHealth=true;plan.reset();
        sample.main(battery,CALLER,push,plan);sample.main(battery,CALLER,push,plan);
        ok(battery.health==3&&battery.narrow==3&&battery.large==0&&plan.state().contains("未授权")
            &&sample.frame().soc==88,"no bypass after express denial");
        Fake full=new Fake();plan.reset();
        sample=new CarRead.Sample(now);sample.main(full,CALLER,push,plan);
        ok(sample.frame().get(Signal.AMPS)==16.8,"charging current remains available in diagnostics");
        sample=new CarRead.Sample(now);sample.scope=CarRead.Scope.DIGITS;sample.main(full,CALLER,push,plan);
        ok(full.narrow==1&&!sample.frame().has(Signal.AMPS),"transparent windows do not request charging current");
        now=SystemClock.elapsedRealtime();
        ok(!push.accept(uid+1,Signal.SPEED,"16",null,now),"foreign sender");
        ok(!push.accept(uid,Signal.V_SPEED,"10",null,now),"plugin on wrong source");
        ok(!plugin.accept(uid,Signal.SOC,"19",null,now),"primary on wrong source");
        ok(!push.accept(uid,Signal.SOC,"1023",null,now),"bad reading");
        String[] core=new String[Signal.CORE];core[10]="24";core[11]="D";
        event(a.callback,Signal.SPEED,"0",null);event(a.callback,Signal.GEAR,"P",null);
        Bundle extras=new Bundle();extras.putDoubleArray(Signal.SOC.id,new double[]{87.75});
        event(a.callback,Signal.SOC,null,extras);
        push.drain(core,0,now-1,SystemClock.elapsedRealtime());
        ok("24".equals(core[10])&&"D".equals(core[11])&&"87.75".equals(core[0]),"push cannot replace moving with park");
        Arrays.fill(core,null);push.drain(core,0,now,now);
        ok(core[0]==null,"push is consumed once");
        event(b.callback,Signal.V_SPEED,"32",null);
        String[] v=new String[4];plugin.drain(v,Signal.PLUGIN,now,SystemClock.elapsedRealtime());
        ok("32".equals(v[0]),"plugin callback");
        ok(push.accept(uid,Signal.SPEED,"17",null,now+100),"store");
        ok(!push.accept(uid,Signal.SPEED,"0",null,now),"out of order push");
        push.drain(core,0,now+1601,now+1601);ok(core[10]==null,"expired push");
        push.bind(-1);event(a.callback,Signal.SOC,"10",null);
        push.drain(core,0,now,SystemClock.elapsedRealtime());ok(core[0]==null,"detached callback");
        return count;
    }
}
