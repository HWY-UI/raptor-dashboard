package local.menglong.duorange;

import android.app.Service;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.Arrays;

/**
 * Test-only, explicit, non-exported Binder peers in separate emulator processes.
 * The main sample has no SOC or fuel in its batch. SOC arrives via the listener,
 * fuel via an individual Bundle reply. Neither component is in the release.
 */
public abstract class SimSource extends Service {
    public static final class Vehicle extends SimSource {}
    public static final class Plugin extends SimSource {}
    private static final String PACKAGE="local.menglong.duorange.probe";
    // Explicit scenario selection keeps each speed, gear, power and level set together.
    private static final int[] PROFILE={0,1,2,3,4,5,0,1,0,0,0,0,0,0,0,0,0,0,0,5,0,0,0,0,5,5,5};
    private volatile IBinder listener;
    private final boolean plugin=this instanceof Plugin;
    static File control(Context c){return new File(c.getFilesDir(),"sim-stage.bin");}
    static void stage(Context c,int step){
        if(step<0||step>=PROFILE.length)throw new IllegalArgumentException("invalid fixture stage");
        File destination=control(c);
        try{
            File pending=File.createTempFile("stage-",".tmp",c.getFilesDir());
            try{
                try(FileOutputStream f=new FileOutputStream(pending)){f.write(step);f.getFD().sync();}
                java.nio.file.Files.move(pending.toPath(),destination.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            }finally{if(pending.exists())pending.delete();}
        }catch(IOException problem){throw new AssertionError(problem);}
    }
    static int readStage(Context c){
        try(FileInputStream in=new FileInputStream(control(c))){return in.read();}
        catch(IOException missing){return -1;}
    }
    @Override public IBinder onBind(Intent intent){
        if(!PACKAGE.equals(getPackageName())||!CarRead.START.equals(intent.getAction())||
                !(Build.HARDWARE.startsWith("ranchu")||Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")))return null;
        return new Wire();
    }
    private static String value(Signal signal,int stage){
        // Additional repeatable stationary/driving pairs for the 67-face display run.
        if(stage==4||stage==5){
            boolean driving=stage==5;
            switch(signal){
                case SPEED:return driving?"74":"0";
                case V_SPEED:return driving?"74.2":"0";
                case POWER:return driving?"21.4":"0";
                case RPM:return driving?"2350":"0";
                case GAS:return driving?"4.3":"0";
                case MODE:case V_MODE:return "0";
                case DRIVE:case V_DRIVE:return driving?"1":"0";
                case MOTOR:return driving?"3800":"0";
                case AUX:return "13.6";
                case AUX_PCT:return "85";
                case TRIP:return driving?"42.6":"17.6";
                case TRIP_SPEED:return driving?"53.1":"37.8";
                case TRIP_EV:return driving?"18.5":"24.8";
                case TRIP_GAS:return driving?"6.8":"0";
                case IGNITION:return "1";
                case ALT:return driving?"242":"198";
                case COMPASS:return driving?"82":"97";
                case SLOPE:return driving?"4":"0";
                case READY:return "1";
                case WHEEL:case WHEEL_ALT:return driving?"12":"0";
                case ACCEL:return driving?"23":"0";
                case FLOW:return driving?"2":"10";
                case ODO:return driving?"99068":"99043";
                case ORIG_ALL:return driving?"455":"570";
                case ORIG_E:return driving?"101":"125";
                case ORIG_G:return driving?"354":"445";
                case AMPS:return driving?"56.3":"0";
                case OUT:return driving?"22.5":"23";
                case RUN:case V_RUN:return driving?"1":"0";
                case DOORS:return driving?"[0,0,0,0,0,0]":"[0,1,0,0,0,0]";
                case TPMS:return driving?"[251,31,252,32,249,31,251,31]":"[248,28,249,27,252,26,249,26]";
                default:return value(signal,driving?1:0);
            }
        }
        switch(signal){
            case SOC:case SOC_ALT:case TANK:return null;
            case EV:return "24.8";
            case GAS:case CHARGE:case PLUG:case FAST:case DOWN:case LOCK:case V2L:case PARK_CHARGE:return "0";
            case ODO:return stage==0?"99043":"99044";
            case MODE:case V_MODE:return "3";
            case READY:case AC:case AUTO:return "1";
            case SPEED:return stage==1?"23":"0";
            case V_SPEED:return stage==1?"23.3":"0";
            case V_RUN:case V_DRIVE:return "0";
            case GEAR_ALT:case GEAR:return stage==1?"D":"P";
            case HV:return "382";
            case OUT:return "22.5";
            case INSIDE:return "24";
            case HVAC:return "22";
            case FAN:return "3";
            case ORIG_E:return "98";
            case ORIG_G:return "445";
            case EQUIV:return "7.2";
            case TPMS:return "[248,28,249,27,252,26,249,26]";
            case DOORS:return "[0,0,0,0,0,0]";
            default:return null;
        }
    }
    private static String cabin(Cabin field){
        switch(field){
            case POWER:case FRONT:case WHEEL:case CLEAN:return "1";
            case REAR:case ION:return "0";
            case DRIVER:return "22.5";
            case PASSENGER:return "20.5";
            case VENTS:return "2";
            case COMFORT:return "1";
            case HEAT:return "0";
            case HEAT9:return "7";
            case COOL9:return "0";
            case RIGHT_COOL:return "2";
            case RIGHT_HEAT:return "1023";
            case COOL:return "-1001";
            case RIGHT_HEAT9:return "invalid";
            case RIGHT_COOL9:return "0";
            default:return null;
        }
    }
    private final class Wire extends Binder {
        private volatile int current=-1;
        private int seq;
        private SimTrip run;
        private SimTrip.Data data;
        Wire(){attachInterface(null,Adapter.DESCRIPTOR);}
        @Override public boolean onTransact(int code,Parcel in,Parcel out,int flags)throws RemoteException{
            if(code==INTERFACE_TRANSACTION)return super.onTransact(code,in,out,flags);
            if(Binder.getCallingPid()==android.os.Process.myPid()||Binder.getCallingUid()!=android.os.Process.myUid())
                throw new SecurityException("Requires another local test process");
            in.enforceInterface(Adapter.DESCRIPTOR);
            if(code==3){
                if(!PACKAGE.equals(in.readString()))throw new SecurityException();
                if(!Arrays.equals(in.createStringArray(),plugin?Signal.PLUGIN_IDS:Signal.ids(0,Signal.PLUGIN)))throw new SecurityException();
                listener=in.readStrongBinder();out.writeNoException();out.writeInt(1);return true;
            }
            if(code!=1&&code!=6)return false;
            if(in.readInt()!=1||!PACKAGE.equals(in.readString()))throw new SecurityException();
            String[] keys=in.createStringArray();
            if(keys==null||in.createStringArray().length!=0||in.readInt()!=1)throw new SecurityException();
            Bundle options=in.readBundle();
            // A complete simulated sample must come from a single scenario, including
            // the optional fields and single-field fallback. Fast reads stay independent.
            if(!plugin&&code==1&&Arrays.equals(keys,Engine.IDS))current=readStage(SimSource.this);
            int step=plugin||Arrays.equals(keys,Signal.FAST_IDS)?readStage(SimSource.this):current;
            if(step<0||step>=PROFILE.length)throw new IllegalStateException("incomplete scenario file");
            int requested=step;
            if(requested==25&&!plugin&&code==1&&Arrays.equals(keys,Engine.IDS))SystemClock.sleep(9300);
            if((requested==24||requested==26)&&!plugin&&code==1&&Arrays.equals(keys,Engine.IDS))seq=(seq+1)%20;
            boolean highEv=requested==24&&(seq&1)==0||requested==26&&(seq&2)==0;
            boolean highTank=requested==24&&(seq&1)==0||requested==26&&((seq+1)&2)==0;
            if(requested==SimTrip.TRIP){
                for(String key:keys)
                    if(Signal.byId(key)==null||key.startsWith("vehicle.")!=plugin)throw new SecurityException();
                if(code==1){
                    if(run==null)run=SimTrip.get(SimSource.this);
                    if(plugin||data==null||Arrays.equals(keys,Engine.IDS))data=run.now();
                    out.writeNoException();out.writeStringArray(data.values(keys));return true;
                }
                out.writeNoException();out.writeInt(0);return true;
            }
            if(plugin&&requested==8){out.writeException(new SecurityException("test plugin unavailable"));return true;}
            if(plugin&&(requested==6||requested==7))SystemClock.sleep(2600);
            step=PROFILE[requested];
            if(requested>=6&&requested<=8&&(plugin||Arrays.equals(keys,Engine.IDS)))
                android.util.Log.i("DuoSimStage","plugin="+plugin+" current="+current+" requested="+requested+" mode="+step+" speed="+value(Signal.SPEED,step));
            if(keys.length>0&&Cabin.lookup(keys[0])!=null){
                if(plugin||requested<13||code!=1||options!=null)throw new SecurityException("unexpected cabin request");
                if(requested==14){out.writeException(new SecurityException("test climate denial"));return true;}
                if(requested==15)SystemClock.sleep(2900);
                String[] hvac=new String[keys.length];
                for(int i=0;i<keys.length;i++){
                    Cabin field=Cabin.lookup(keys[i]);if(field==null)throw new SecurityException();
                    hvac[i]=requested==17?null:cabin(field);
                }
                if(requested==13&&keys.length==Cabin.IDS.length)hvac=new String[]{"50"};
                out.writeNoException();out.writeStringArray(hvac);return true;
            }
            if((requested==4||requested==26)&&!plugin&&code==1&&Arrays.equals(keys,Powertrain.KEYS)){
                if(requested==4){out.writeNoException();out.writeStringArray(new String[]{"0","0","0","0","0","0","0","0","0"});return true;}
                out.writeNoException();out.writeStringArray(new String[]{"1720","35.6","122","3110","21.5","78","3140",null,"-22"});return true;
            }
            if(!plugin&&step==3){out.writeException(new SecurityException("test denial"));return true;}
            for(String key:keys)
                if(Signal.byId(key)==null||key.startsWith("vehicle.")!=plugin)throw new SecurityException();
            if(!plugin&&code==1&&Arrays.equals(keys,Signal.EXTRA_IDS)){
                if(requested==11){out.writeException(new SecurityException("test extension denied"));return true;}
                if(requested==9||requested==10){out.writeNoException();out.writeStringArray(new String[]{"12"});return true;}
            }
            if(code==6){
                if(keys.length!=1||options==null||!options.isEmpty())throw new SecurityException();
                Bundle data=new Bundle();
                if(!plugin&&requested==11&&Signal.byId(keys[0]).ordinal()>=Signal.CORE)
                    throw new SecurityException("no extra after denial");
                if(requested==9||requested==10){
                    if(keys[0].equals(Signal.HV.id))data.putLongArray("value",new long[]{374});
                    if(keys[0].equals(Signal.GEAR_ALT.id))data.putString("result",requested==10?"D":"P");
                }
                if(keys[0].equals(Signal.TANK.id)&&(step==0||step==1||step>=4))data.putFloat("value",step==0||step==4||highTank?60:52);
                out.writeNoException();out.writeInt(1);out.writeBundle(data);return true;
            }
            if(options!=null)throw new SecurityException();
            if(!plugin&&requested!=12&&Arrays.equals(keys,Engine.IDS)&&listener!=null&&step>=0&&step!=3)
                ReadTest.event(listener,Signal.SOC,step==0||step==4||highEv?"88":"75",null);
            String[] result=new String[keys.length];
            for(int i=0;i<keys.length;i++){
                Signal field=Signal.byId(keys[i]);
                result[i]=value(field,step);
                if(requested==26){
                    long k=SystemClock.elapsedRealtime()/170;
                    if(field==Signal.V_SPEED||field==Signal.SPEED)result[i]=String.valueOf(40+k%41);
                    if(field==Signal.RPM)result[i]=String.valueOf(1500+k%901);
                    if(field==Signal.POWER)result[i]=String.valueOf(10+k%25);
                }
                if(!plugin&&(requested==9||requested==10)&&(field==Signal.HV||field==Signal.GEAR_ALT))result[i]=null;
                if(!plugin&&requested==12&&field==Signal.SOC_ALT)result[i]="77";
                if(!plugin&&requested>=20&&requested<=23){
                    if(field==Signal.CHARGE||field==Signal.PLUG)result[i]="1";
                    if(field==Signal.LOCK)result[i]=requested==23?"0":"1";
                    if(field==Signal.HV)result[i]="365";
                    if(field==Signal.CHARGE_MIN)result[i]="42";
                    if(field==Signal.AMPS)result[i]=requested==22?"1023":requested==21?"8.4":"16.8";
                }
                if(requested==24||requested==26){
                    if(field==Signal.SPEED)result[i]=Integer.toString(54+seq);
                    if(field==Signal.V_SPEED)result[i]="54";
                }
                if(requested==19){
                    int speed=54+Math.abs((int)(SystemClock.elapsedRealtime()/1000%40)-20);
                    if(field==Signal.SPEED||field==Signal.V_SPEED)result[i]=Integer.toString(speed);
                    if(field==Signal.RPM)result[i]=Integer.toString(1370+13*speed);
                }
                if(!plugin&&requested>=13&&requested<=17){
                    if(field==Signal.HVAC)result[i]=null;
                    if(field==Signal.CYCLE)result[i]="0";
                    if(field==Signal.FAN)result[i]="4";
                    if(field==Signal.FAN_FINE)result[i]="6";
                }
            }
            out.writeNoException();out.writeStringArray(result);return true;
        }
    }
}
