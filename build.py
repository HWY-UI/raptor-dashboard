"""Build the independent R3 source with a local JDK and Android SDK. No downloads or installation."""
from pathlib import Path
import argparse,hashlib,json,os,shutil,subprocess,sys,tempfile,zipfile
ROOT=Path(__file__).resolve().parent
APP=ROOT/'DuoRange'
ap=argparse.ArgumentParser(description='Build Menglong DuoRange R3')
ap.add_argument('--engine-only',action='store_true',help='Run the calculation checks without Android SDK')
ap.add_argument('--test-only',action='store_true',help='Run the calculation and simulated editor tests')
ap.add_argument('--compare',action='store_true',help='Compare unsigned contents against the bundled, signed R3 APK')
ap.add_argument('--receiver',action='store_true',help='Build the optional, isolated LAN receive tool')
ap.add_argument('--loopback',action='store_true',help='With --receiver run an additional 127.0.0.1 socket test')
ap.add_argument('--probe',action='store_true',help='Package an isolated Android instrumentation build for emulators only')
opt=ap.parse_args()
if opt.receiver and (opt.probe or opt.engine_only):ap.error('Use --receiver alone or with --test-only or --compare')
if opt.loopback and not opt.receiver:ap.error('--loopback requires --receiver')
if opt.probe and opt.compare:ap.error('--probe cannot be compared with the distribution')
def env(name):
    s=os.environ.get(name)
    return Path(s).expanduser().resolve() if s else None
def require(p):
    if not p.is_file():raise SystemExit('Missing file: '+str(p))
    return p
def run(*args):
    subprocess.run([str(a) for a in args],check=True)
def sources(p,kind='*.java'):
    return sorted(p.rglob(kind))
def cp(*paths):return os.pathsep.join(str(p) for p in paths)
suffix='.exe' if os.name=='nt' else ''
java=(env('JAVA_HOME')/'bin'/('java'+suffix)) if env('JAVA_HOME') else shutil.which('java')
if not java:raise SystemExit('JDK 17 or 21 required. Set JAVA_HOME.')
def compile_java(destination,files,classpath=None):
    destination.mkdir(parents=True,exist_ok=True)
    run(java,'-m','jdk.compiler/com.sun.tools.javac.Main','-encoding','UTF-8','-source','8','-target','8',
        *(['-classpath',classpath] if classpath else []),'-d',destination,*files)
work=Path(tempfile.mkdtemp(prefix='build-',dir=str(ROOT)))
print('Build directory:',work,flush=True)
classes=work/'classes';tests=work/'tests'
ns='local.menglong.duorange.'
if opt.engine_only:
    compile_java(tests,[APP/'src/Engine.java',APP/'src/Powertrain.java',APP/'src/Learning.java',APP/'src/RoadGrade.java',APP/'src/ElectricReserve.java',APP/'test/ReserveTest.java',APP/'src/BatteryHealth.java',APP/'src/Signal.java',APP/'src/Rule.java',APP/'src/RangeInsight.java',APP/'src/ReadCheck.java',APP/'src/AudioGate.java',APP/'src/VoiceBank.java',APP/'test/VoiceBankTest.java',APP/'src/PhotoQuad.java',APP/'test/EngineTest.java',APP/'test/LearningTest.java',APP/'test/GradeTest.java',APP/'test/PrecisionTest.java'])
    run(java,'-cp',tests,ns+'VoiceBankTest',work)
    run(java,'-cp',tests,ns+'EngineTest')
    run(java,'-cp',tests,ns+'LearningTest')
    run(java,'-cp',tests,ns+'GradeTest')
    run(java,'-cp',tests,ns+'ReserveTest')
    run(java,'-cp',tests,ns+'PrecisionTest')
    sys.exit(0)
sdk=env('ANDROID_SDK_ROOT') or env('ANDROID_HOME')
if not sdk and os.environ.get('LOCALAPPDATA'):sdk=env('LOCALAPPDATA')/'Android/Sdk'
if not sdk:raise SystemExit('Set ANDROID_SDK_ROOT or ANDROID_HOME, or use --engine-only.')
android=require(sdk/'platforms/android-35/android.jar')
tools=env('BUILD_TOOLS') or sdk/'build-tools/35.0.0'
if opt.receiver:
    APP=ROOT/'Receiver'
    compile_java(classes,sources(APP/'src'),str(android))
    compile_java(tests,sources(APP/'test'),cp(android,classes))
    run(java,'-cp',cp(tests,classes),'local.menglong.transfer.InboxTest',work)
    run(java,'-cp',cp(tests,classes),'local.menglong.transfer.TransferTest',work)
    run(java,'-Djava.awt.headless=true','-cp',cp(tests,classes),'local.menglong.transfer.CodeTest',work)
    if opt.loopback:
        candidate=ROOT/'releases'/'自学习仪表.apk'
        run(java,'-cp',cp(tests,classes),'local.menglong.transfer.LoopbackTest',work,*([candidate] if candidate.is_file() else []))
else:
    files=sources(APP/'src')+sources(ROOT/'Receiver'/'src')
    if opt.probe:
        # Route only the test build to its two local peers. Count requested fields without recording values.
        source=APP/'src/CarRead.java'
        data=source.read_text(encoding='utf-8')
        for old,new,n in [
            ('PKG="com.gwm.android.adapter.server", PLUGIN="com.gwm.gwmpluginserver"',
             'PKG="local.menglong.duorange.probe", PLUGIN=PKG',1),
            ('PKG+".GwmAdapterService"','(isPlugin?"local.menglong.duorange.SimSource$Plugin":"local.menglong.duorange.SimSource$Vehicle")',2),
            ('gwm.android.intent.action.START_ADAPTER_SERVICE','local.menglong.duorange.probe.READ',1)
        ]:
            if data.count(old)!=n:raise SystemExit('Check test-only interface target: '+old)
            data=data.replace(old,new)
        for old,new in [('callback.data(frame,status);','ReadMeter.full(frame.time);callback.data(frame,status);'),
                        ('motion.update(base,main,b==plugin.remote&&second==plugin.push?addon:null);',
                         '{ReadMeter.fast(now);motion.update(base,main,b==plugin.remote&&second==plugin.push?addon:null);}')]:
            if data.count(old)!=1:raise SystemExit('Check timing probe target: '+old)
            data=data.replace(old,new)
        alternate=work/'CarRead.java';alternate.write_text(data,encoding='utf-8')
        files[files.index(source)]=alternate
        wire=APP/'src/Adapter.java'
        data=wire.read_text(encoding='utf-8')
        target='q.writeStringArray(keys);'
        if data.count(target)!=2:raise SystemExit('Unexpected shape of the adapter query')
        alternate=work/'Adapter.java'
        alternate.write_text(data.replace(target,'ReadMeter.record(keys.length);'+target,1),encoding='utf-8')
        files[files.index(wire)]=alternate
        source=APP/'src/Projector.java'
        data=source.read_text(encoding='utf-8')
        for old,new in [('if(widget!=null)painter.draw(c,widget,cx,cy,size);',
                         'if(widget!=null){painter.draw(c,widget,cx,cy,size);ReadMeter.draw(index);}'),
                        ('if(!value.isEmpty())paintDigit(c,paint,value,index,cx,cy,size);',
                         'if(!value.isEmpty()){paintDigit(c,paint,value,index,cx,cy,size);ReadMeter.draw(index);}'),
                        ('canvas.restoreToCount(saved);','canvas.restoreToCount(saved);ReadMeter.draw(Positions.FIXED);')]:
            if data.count(old)!=1:raise SystemExit('Check projector probe target: '+old)
            data=data.replace(old,new)
        alternate=work/'Projector.java';alternate.write_text(data,encoding='utf-8')
        files[files.index(source)]=alternate
        files.append(APP/'test/ReadMeter.java')
    compile_java(classes,files,str(android))
    compile_java(tests,[x for x in sources(APP/'test') if x not in files],cp(android,classes))
    run(java,'-cp',cp(tests,classes),ns+'VoiceBankTest',work)
    run(java,'-cp',cp(tests,classes),ns+'EngineTest')
    run(java,'-cp',cp(tests,classes),ns+'LearningTest')
    run(java,'-cp',cp(tests,classes),ns+'GradeTest')
    run(java,'-cp',cp(tests,classes),ns+'ReserveTest')
    run(java,'-cp',cp(tests,classes),ns+'PrecisionTest')
    stubs=work/'stubs';host=work/'host'
    run(sys.executable,APP/'host_test.py',stubs)
    compile_java(host,sources(stubs),cp(android,classes))
    run(java,'-cp',cp(host,classes,android),ns+'HostUI')
if opt.test_only:sys.exit(0)
aapt=require(tools/('aapt2'+suffix));align=require(tools/('zipalign'+suffix))
dexlib=require(env('R8_JAR') or tools/'lib/d8.jar')
res=work/'res.zip'; base=work/'resources.apk';dex=work/'dex';dex.mkdir()
unsigned=work/'unsigned.apk'
resources=APP/'res'
run(aapt,'compile','--no-crunch','--dir',resources,'-o',res)
manifest=APP/'AndroidManifest.xml'
if opt.probe:
    data=manifest.read_text(encoding='utf-8').replace('local.menglong.duorange.r3','local.menglong.duorange.probe').replace('自学习仪表','自学习仪表 · 仅测试').replace('<application ', '<application android:debuggable="true" ')
    data='\n'.join(line for line in data.splitlines() if not ('<uses-permission' in line and ('com.gwm.' in line or 'android.car.' in line)))
    data=data.replace('</application>', '<activity android:name="local.menglong.duorange.Cover" android:exported="false"/></application>')
    for stub in ('Vehicle','Plugin'):
        service='<service android:name="local.menglong.duorange.SimSource$'+stub+'" android:process=":sim'+stub.lower()+'" android:enabled="false" android:exported="false"/>'
        data=data.replace('</application>',service+'</application>')
    manifest=work/'AndroidManifest.xml'
    manifest.write_text(data.replace('</manifest>', '<instrumentation android:name="local.menglong.duorange.DeviceProbe" android:targetPackage="local.menglong.duorange.probe" android:functionalTest="true"/></manifest>'),encoding='utf-8')
run(aapt,'link','-0','png','-0','webp','--manifest',manifest,'-I',android,'-o',base,res)
run(java,'-cp',dexlib,'com.android.tools.r8.D8','--release','--min-api','28','--lib',android,'--output',dex,*sources(classes,'*.class'),*([f for f in sources(tests,'*.class') if not f.name.startswith('VoiceBankTest')] if opt.probe else []))
with zipfile.ZipFile(base,'a',zipfile.ZIP_DEFLATED) as z:
    for f in sorted(dex.glob('classes*.dex')):z.write(f,f.name)
run(align,'-f','4',base,unsigned)
run(align,'-c','4',unsigned)
print('Unsigned APK:',unsigned,flush=True)
if opt.compare:
    reference=ROOT/'releases'/('仪表收件.apk' if opt.receiver else '自学习仪表.apk')
    with zipfile.ZipFile(unsigned) as a,zipfile.ZipFile(reference) as b:
        items=set(a.namelist())|{n for n in b.namelist() if not n.startswith('META-INF/')}
        different=[n for n in sorted(items) if n not in a.namelist() or n not in b.namelist() or a.read(n)!=b.read(n)]
        if different:raise SystemExit('Content differs. Check source and tool versions: '+', '.join(different))
        print('Payload matches R3, excluding signatures:',', '.join(sorted(items)))
ks=env('ANDROID_KEYSTORE')
if ks:
    signer=require(tools/'lib/apksigner.jar')
    signed=work/('Probe.apk' if opt.probe else 'Receiver.apk' if opt.receiver else 'DuoRange.apk')
    password=env('ANDROID_KS_PASS_FILE')
    credentials=['--ks-pass','file:'+str(require(password))] if password else []
    run(java,'-jar',signer,'sign','--ks',require(ks),*credentials,'--out',signed,unsigned)
    run(java,'-jar',signer,'verify','--verbose',signed)
    run(align,'-c','4',signed)
    print('Signed APK:',signed)
