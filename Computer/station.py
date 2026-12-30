#!/usr/bin/env python3
"""Manual internal delivery only. Bind one private IPv4 interface and a separate local control panel."""
import uuid
import argparse, hashlib, ipaddress, json, os, re, secrets, shutil, socket, ssl, subprocess
import tempfile, threading, time, urllib.parse, webbrowser
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from contextlib import suppress
from datetime import datetime
from functools import partial

ROOT=Path(__file__).resolve().parent
MIB=1024*1024
LIMITS={'apk':256*MIB,'zip':256*MIB,'txt':2*MIB,'pdf':32*MIB,'json':65536,
        **{k:32*MIB for k in ['jpg','jpeg','png','webp','gif']},
        **{k:16*MIB for k in ['wav','ogg','flac','m4a','mp3']}}
HOSTS=[ipaddress.ip_network(x) for x in ('10.0.0.0/8','192.168.0.0/16','172.16.0.0/12','127.0.0.0/8','100.64.0.0/10')]
def local_ip(addr):
    try:return any(ipaddress.ip_address(addr) in network for network in HOSTS)
    except ValueError:return False
def local_addresses():
    addresses=set()
    try:
        for entry in socket.getaddrinfo(socket.gethostname(),0,socket.AF_INET):addresses.add(entry[4][0])
    except OSError:pass
    for tool,args in [('ifconfig',[]),('ip',['-4','addr','show']),('ipconfig',[])]:
        path=shutil.which(tool)
        if not path: continue
        try:
            text=subprocess.check_output([path,*args],stderr=subprocess.DEVNULL,timeout=4).decode('utf8','ignore')
            for line in text.splitlines():
                if 'inet ' not in line and 'IPv4' not in line:continue
                match=re.search(r'\b(?:\d{1,3}\.){3}\d{1,3}\b',line)
                if match:addresses.add(match[0])
        except (OSError,subprocess.SubprocessError):pass
    return sorted(a for a in addresses if local_ip(a) and not a.startswith('127.'))
def private_binding(request,addresses):
    """Never bind wildcard or public network interfaces, even if a public address is supplied."""
    if request!='auto':
        if not local_ip(request):raise ValueError("只支持本机回环、局域网或私有组网的 IPv4 地址")
        return request
    valid=[x for x in addresses if local_ip(x) and not x.startswith('127.')]
    for x in valid:
        if ipaddress.ip_address(x) in HOSTS[-1]:return x
    return valid[0] if valid else '127.0.0.1'

def received_name(name):
    if len(name)<=154 and re.fullmatch(r'(?i).+\.apk\.[0-9]{1,3}',name):return name.rsplit('.',1)[0]
    return name
def file_limit(name):
    import unicodedata
    if not isinstance(name,str) or not name or name!=name.strip() or len(name)>150 or len(name.encode('utf8'))>240 or name.startswith('.') or '..' in name or '.' not in name:return 0
    if any(c in '/\\:*?"<>|' or unicodedata.category(c) in ('Cc','Cf','Cs') for c in name):return 0
    return LIMITS.get(name.rsplit('.',1)[-1].lower(),0)
def protected(path,data):
    tmp=path.with_name('.'+path.name+'-'+secrets.token_hex(4))
    try:
        with open(tmp,'xb') as f:
            if os.name!='nt':os.chmod(tmp,0o600)
            f.write(data);f.flush();os.fsync(f.fileno())
        os.replace(tmp,path)
    finally:
        with suppress(FileNotFoundError):tmp.unlink()
def certificate(storage,names,cert=None,key=None):
    if bool(cert)!=bool(key):raise ValueError("证书和私钥必须同时提供")
    if not cert:
        cert=storage/'station.pem';key=storage/'station.key'
        openssl=shutil.which("openssl")
        if not openssl:raise RuntimeError("首次启动需要 OpenSSL，或通过 --cert 和 --key 指定已有 HTTPS 证书及私钥")
        old=storage/'names.json'
        names=sorted(set(names+['localhost','127.0.0.1']))
        known=json.loads(old.read_text('utf8')) if old.exists() else []
        refresh=not cert.is_file() or not key.is_file() or not set(names).issubset(known)
        if not refresh:
            refresh=subprocess.run([openssl,'x509','-checkend','86400','-noout','-in',str(cert)],stdout=subprocess.DEVNULL).returncode!=0
        if refresh:
            lines=['[req]','prompt=no','distinguished_name=dn','x509_extensions=ext','[dn]','CN=Qinghuan Local Delivery',
                   '[ext]','basicConstraints=critical,CA:false',
                   'extendedKeyUsage=serverAuth','subjectAltName=@alt','[alt]']
            for i,name in enumerate(names):
                if not re.fullmatch('[A-Za-z0-9.-]{1,190}',name):raise ValueError("主机名格式不正确")
                try:ipaddress.ip_address(name);kind='IP'
                except ValueError:kind='DNS'
                lines.append(f'{kind}.{i+1}={name}')
            with tempfile.TemporaryDirectory(dir=storage) as s:
                temp=Path(s);conf=temp/'config.cnf'
                conf.write_text('\n'.join(lines)+'\n',encoding='ascii')
                subprocess.run([openssl,'req','-x509','-newkey','rsa:2048','-nodes','-sha256','-days','365',
                    '-keyout',str(temp/'k.pem'),'-out',str(temp/'c.pem'),'-config',str(conf)],
                    check=True,stderr=subprocess.PIPE,timeout=45)
                protected(key,(temp/'k.pem').read_bytes());protected(cert,(temp/'c.pem').read_bytes())
                protected(old,json.dumps(names).encode())
    raw=Path(cert).read_text('ascii').split('-----END CERTIFICATE-----')[0]+'-----END CERTIFICATE-----\n'
    fp=hashlib.sha256(ssl.PEM_cert_to_DER_cert(raw)).hexdigest().upper()
    context=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);context.minimum_version=ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(str(cert),str(key))
    return context,fp
def hashkey(value):return hashlib.sha256(value.encode('utf8')).hexdigest()

class Problem(Exception):
    def __init__(self,code,why):self.code=code;self.why=why
class Station:
    def __init__(self,storage,folder,package_dir,fingerprint,urls):
        self.storage=storage;self.folder=Path(folder)
        self.release=package_dir;self.fingerprint=fingerprint;self.urls=urls
        self.cv=threading.Condition();self.admin=secrets.token_urlsafe(32)
        self.pause_file=storage/'delivery-paused'
        self.paused=self.pause_file.exists()
        self.generation=0
        self.db=storage/'paired.json'
        self.clients=json.loads(self.db.read_text('utf8')) if self.db.exists() else {}
        self.reports=[]
        self.jobs=[];self.recent=[];self.last={};self.incoming=0;self.reserved=0;self.stopping=False
        self.new_code()
    def new_code(self):
        with self.cv:
            self.pin=f'{secrets.randbelow(100000000):08d}'
            self.expires=time.monotonic()+300;self.errors=0
    def persist(self):protected(self.db,json.dumps(self.clients,ensure_ascii=False).encode())
    def event(self,what):
        self.recent.insert(0,datetime.now().strftime("%H:%M:%S")+"  "+what)
        self.recent=self.recent[:24]
    def pair(self,code):
        with self.cv:
            if not self.pin or time.monotonic()>self.expires or self.errors>=5:raise Problem(403,"配对码已失效，请在电脑刷新")
            if not isinstance(code,str) or not re.fullmatch('[0-9]{8}',code) or not secrets.compare_digest(self.pin,code):
                self.errors+=1;self.event("配对码不匹配")
                raise Problem(403,"配对码不正确")
            if len(self.clients)>=20:raise Problem(409,"请先在电脑解除不用的设备")
            token=secrets.token_urlsafe(32);ident=secrets.token_hex(4)
            while ident in self.clients:ident=secrets.token_hex(4)
            self.clients[ident]=hashkey(token)
            try:self.persist()
            except OSError:self.clients.pop(ident);raise
            self.pin=None;self.last[ident]=time.monotonic();self.event('新设备已配对 · '+ident)
            return {'id':ident,'token':token}
    def client(self,header):
        if not header or not header.startswith('Bearer ') or len(header)>90:raise Problem(401,'未配对')
        check=hashkey(header[7:])
        with self.cv:
            for ident,digest in self.clients.items():
                if secrets.compare_digest(check,digest):
                    self.last[ident]=time.monotonic()
                    return ident
        raise Problem(401,'配对已解除')
    def manual(self,paused):
        """Pausing discards pending offers. Restarting never resends them."""
        with self.cv:
            if self.paused==paused:return
            if paused:protected(self.pause_file,b'paused\n')
            else:
                with suppress(FileNotFoundError):self.pause_file.unlink()
            self.paused=paused;self.generation+=1
            if paused:
                for job in self.jobs[:]:self.done(job['id'],None,'cancel')
            self.event('已暂停推送，待发队列已清空' if paused else '已恢复手动推送，等待选择文件')
            self.cv.notify_all()
    def require_active(self,version=None):
        if self.stopping or self.paused:raise Problem(409,"已暂停推送，请在电脑上恢复后手动发送")
        if version is not None and self.generation!=version:raise Problem(409,"推送状态已改变，请重新选择文件发送")
        return self.generation
    def offer(self,who,stream,size,name,kind,expected=None,version=None):
        if size<1 or size>file_limit(name):raise Problem(413,"文件名、格式或大小不支持")
        with self.cv:
            version=self.require_active(version)
            if who not in self.clients:raise Problem(404,'设备未配对')
            self.expire()
            if len(self.jobs)+self.incoming>=24 or sum(j['size'] for j in self.jobs)+size+self.reserved>1024*MIB:raise Problem(409,'队列已满，请先清理')
            if shutil.disk_usage(self.folder).free<size+32*MIB+self.reserved:raise Problem(507,'暂存空间不足')
            self.incoming+=1;self.reserved+=size
        uid=secrets.token_hex(16);file=self.folder/uid;complete=False
        try:
            h=hashlib.sha256();left=size
            with open(file,'xb') as writer:
                while left:
                    with self.cv:self.require_active(version)
                    buf=stream.read(min(65536,left))
                    if not buf:raise Problem(400,'上传中断')
                    writer.write(buf);h.update(buf);left-=len(buf)
                writer.flush();os.fsync(writer.fileno())
            if expected is not None and h.hexdigest()!=expected:raise Problem(409,'更新包校验失败')
            with self.cv:
                self.require_active(version)
                if who not in self.clients:raise Problem(409,"设备已解除配对")
                item={'id':uid,'name':name,'size':size,'sha256':h.hexdigest(),'kind':kind,
                      'device':who,'state':'排队中','created':time.monotonic()}
                self.jobs.append(item);complete=True;self.cv.notify_all();self.event("已加入队列 · "+who)
                return {'id':uid}
        finally:
            with self.cv:self.incoming-=1;self.reserved-=size
            if not complete:
                with suppress(FileNotFoundError):file.unlink()
    def update(self,who):
        with self.cv:version=self.require_active()
        try:
            data=json.loads((self.release/"latest.json").read_text(encoding='utf8'))
            name=data['file']
            if not file_limit(name) or not name.endswith(".apk") or data['packageName']!='local.menglong.duorange.r3':
                raise ValueError
            with open(self.release/name,'rb') as apk:
                if os.fstat(apk.fileno()).st_size!=data['size']:raise ValueError
                return self.offer(who,apk,data['size'],name,'update',data['sha256'],version)
        except (OSError,KeyError,ValueError,TypeError):raise Problem(409,"未找到有效的 latest.json 或配套 APK")
    def expire(self):
        now=time.monotonic()
        for j in self.jobs[:]:
            if now-j['created']>=86400:self.done(j['id'],None,'cancel')
    def waiting(self,who,seconds=20):
        with self.cv:
            until=time.monotonic()+seconds
            while not self.stopping:
                self.expire()
                if who not in self.clients:raise Problem(401,'已解除配对')
                for job in self.jobs:
                    if not self.paused and job['device']==who and job['state']!='传输失败':
                        job['state']='等待车机确认'
                        return {k:job[k] for k in ('id','name','size','sha256','kind')}
                remaining=until-time.monotonic()
                if remaining<=0:break
                self.cv.wait(remaining)
            return None
    def find(self,uid,who=None):
        for j in self.jobs:
            if uid==j['id'] and (who is None or j['device']==who):return j
        raise Problem(404,"文件已撤回或过期")
    def done(self,uid,who,result):
        labels={'received':'已接收并校验','declined':'车机拒收','cancel':'已撤销','retry':'排队中','failed':'传输失败'}
        with self.cv:
            job=self.find(uid,who)
            if result not in labels:raise Problem(400,'未知状态')
            if result=='retry':self.require_active()
            if result in ('failed','retry'):
                job['state']=labels[result]
            else:
                self.jobs.remove(job)
                with suppress(FileNotFoundError,PermissionError):(self.folder/uid).unlink()
            self.event(labels[result]+' · '+job['device']+' · '+job['name']);self.cv.notify_all()
    def revoke(self,uid):
        with self.cv:
            if uid not in self.clients:raise Problem(404,"设备已解除配对")
            previous=self.clients.pop(uid)
            try:self.persist()
            except OSError:self.clients[uid]=previous;raise
            self.last.pop(uid,None)
            for job in self.jobs[:]:
                if job['device']==uid:self.done(job['id'],None,'cancel')
            self.event('设备已解除配对 · '+uid);self.cv.notify_all()
    def receive_report(self,who,data):
        if set(data)!={'report'}:raise Problem(400,'诊断格式不符')
        report=data['report']
        if not isinstance(report,str) or not report.startswith("猛龙仪表盘 · 诊断报告\n") or len(report.encode('utf-8'))>40000 or re.search(r'[\x00-\x08\x0b-\x1f\x7f\u202a-\u202e\u2066-\u2069]',report):
            raise Problem(400,'诊断内容或大小无效')
        with self.cv:
            if self.stopping or who not in self.clients:raise Problem(401,'设备已解除配对')
            if len(self.reports)>=30:raise Problem(409,'诊断收件箱已满')
            key=str(uuid.uuid4())
            self.reports.insert(0,dict(id=key,device=who,at=datetime.now().strftime('%m-%d %H:%M:%S'),body=report))
            self.event('收到诊断 · '+who+' · '+key[:8].upper())
            return {'ok':True,'id':key}
    def report(self,key,remove=False):
        with self.cv:
            for i,row in enumerate(self.reports):
                if row['id']==key:
                    if remove:
                        self.reports.pop(i)
                        return {'ok':True}
                    return {'body':row['body']}
        raise Problem(404,'诊断已移除')
    def offered_version(self):
        try:
            data=json.loads((self.release/'latest.json').read_text('utf8'))
            name=data['file'];v=data['versionName']
            if (data['packageName']=='local.menglong.duorange.r3' and file_limit(name) and name.endswith('.apk')
                and (self.release/name).stat().st_size==data['size'] and isinstance(v,str) and re.fullmatch(r'[A-Za-z0-9._-]{1,40}',v)):return v
        except (OSError,ValueError,TypeError,KeyError):pass
        return ''
    def state(self):
        version=self.offered_version()
        with self.cv:
            now=time.monotonic()
            self.expire()
            valid=self.pin and now<self.expires and self.errors<5
            return {'paused':self.paused,'addresses':self.urls,'fingerprint':self.fingerprint,'pin':self.pin if valid else '',
                'seconds':max(0,int(self.expires-now)) if valid else 0,
                'devices':[{'id':i,'online':now-self.last.get(i,-1000)<50} for i in self.clients],
                'queue':[{k:j[k] for k in ('id','name','size','state','device')} for j in self.jobs],
                'reports':[{k:r[k] for k in ('id','device','at')} for r in self.reports],
                'log':self.recent[:],'release':bool(version),'version':version}
class Pool(ThreadingHTTPServer):
    daemon_threads=True
    allow_reuse_address=True
    request_queue_size=24
    def __init__(self,ip,handler,service,context=None):
        if not local_ip(ip[0]) or (not context and not ip[0].startswith('127.')):raise ValueError('服务地址不在内部网络')
        self.tls=context;self.station=service
        self.slots=threading.BoundedSemaphore(32 if context else 8)
        super().__init__(ip,handler)
    def verify_request(self,conn,peer):
        return local_ip(peer[0])
    def process_request(self,request,client_address):
        if not self.slots.acquire(False):
            self.shutdown_request(request);return
        super().process_request(request,client_address)
    def process_request_thread(self,request,client_address):
        try:
            request.settimeout(15)
            if self.tls:request=self.tls.wrap_socket(request,server_side=True)
            request.settimeout(40)
            self.finish_request(request,client_address)
        except (OSError,TimeoutError):pass
        finally:
            self.shutdown_request(request);self.slots.release()

class Endpoint(BaseHTTPRequestHandler):
    server_version='Qinghuan'
    sys_version=''
    def log_message(self,*args):pass
    def reply(self,data=None,code=200):
        body=b'' if data is None else json.dumps(data,ensure_ascii=False).encode('utf-8')
        self.headers_out(code,len(body),'application/json; charset=utf-8')
        if body:self.wfile.write(body)
    def headers_out(self,status,size,kind):
        self.send_response(status);self.send_header('Cache-Control','no-store')
        self.send_header("Content-Security-Policy","default-src 'none'; connect-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
        self.send_header("Referrer-Policy","no-referrer");self.send_header("X-Content-Type-Options","nosniff")
        self.send_header("X-Frame-Options","DENY");self.send_header('Content-Type',kind)
        self.send_header('Content-Length',str(size));self.send_header("Connection","close");self.end_headers()
    def payload(self,limit=1024):
        if self.length>limit:raise Problem(413,"输入过长")
        data=json.loads(self.rfile.read(self.length))
        if type(data)!=dict or any(not isinstance(v,str) for v in data.values()):raise Problem(400,'格式错误')
        return data
    def handle_api(self):
        try:
            if self.headers.get('Transfer-Encoding') or len(self.headers.get_all('Content-Length',[]))>1:raise Problem(400,"请求格式错误")
            self.length=int(self.headers.get('Content-Length','0'))
            if self.length<0 or self.length>256*MIB:raise Problem(413,"大小不符")
            self.service=self.server.station
            self.route()
        except Problem as e:self.reply({'error':e.why},e.code)
        except (ValueError,UnicodeError,KeyError,TypeError):self.reply({'error':'格式无效'},400)
        except (BrokenPipeError,ConnectionResetError,TimeoutError):pass
        except OSError:self.reply({'error':'暂存文件或网络不可用'},503)
    do_GET=do_POST=handle_api

class Device(Endpoint):
    def route(self):
        desk=self.service
        if self.command=='GET' and self.path=='/v1/hello':
            self.reply({'service':'QinghuanPush','protocol':1});return
        if self.command=='POST' and self.path=='/v1/pair':
            self.reply(desk.pair(self.payload().get('pin')));return
        who=desk.client(self.headers.get('Authorization'))
        if self.command=='POST' and self.path=='/v1/diagnostics':
            if self.headers.get_content_type()!='application/json':raise Problem(400,'需要 JSON')
            self.reply(desk.receive_report(who,self.payload(49152)));return
        if self.command=='GET' and self.path=='/v1/wait':
            job=desk.waiting(who)
            self.reply(job,200 if job else 204);return
        if self.command=='GET' and re.fullmatch('/v1/item/[0-9a-f]{32}',self.path):
            with desk.cv:
                desk.expire()
                item=desk.find(self.path.rsplit('/',1)[1],who)
                value={k:item[k] for k in ('id','name','size','sha256','kind')}
            self.reply(value);return
        if self.command=='GET' and re.fullmatch('/v1/file/[0-9a-f]{32}',self.path):
            uid=self.path.rsplit('/',1)[1]
            with desk.cv:
                desk.expire()
                item=desk.find(uid,who)
                file=open(desk.folder/uid,'rb')
                item['state']='传输中'
            with file:
                self.headers_out(200,item['size'],'application/octet-stream')
                while True:
                    data=file.read(65536)
                    if not data:break
                    with desk.cv:
                        if who not in desk.clients or item not in desk.jobs:break
                    self.wfile.write(data)
            return
        if self.command=='POST' and self.path=='/v1/ack':
            message=self.payload()
            if message['status'] not in ('received','declined','failed'):raise Problem(400,'结果无效')
            desk.done(message['id'],who,message['status'])
            self.reply({'ok':True});return
        raise Problem(404,'未找到')

class Admin(Endpoint):
    def route(self):
        desk=self.service;host=f'127.0.0.1:{self.server.server_port}'
        if self.headers.get("Host")!=host:raise Problem(403,'请使用本机管理地址')
        if self.command=='GET' and self.path=='/':
            body=(ROOT/'panel.html').read_bytes();self.headers_out(200,len(body),'text/html; charset=utf-8');self.wfile.write(body);return
        if self.command=='POST' and self.headers.get('Origin')!='http://'+host:raise Problem(403,'请求来源错误')
        if not secrets.compare_digest(self.headers.get('X-Panel-Key','').encode(),desk.admin.encode()):
            raise Problem(403,'请用启动器打开本机管理页')
        if self.command=='GET' and self.path=='/admin/state':self.reply(desk.state());return
        if self.command!='POST':raise Problem(404,'未找到')
        if self.path=='/admin/upload':
            name=received_name(urllib.parse.unquote(self.headers.get('X-Name',''),errors='strict'))
            self.reply(desk.offer(self.headers.get('X-Device',''),self.rfile,self.length,name,'apk' if name.lower().endswith('.apk') else 'file'));return
        if self.path in ('/admin/report','/admin/drop-report'):
            self.reply(desk.report(self.payload()['id'],self.path=='/admin/drop-report'));return
        if self.path=='/admin/renew':desk.new_code()
        elif self.path=='/admin/pause':desk.manual(True)
        elif self.path=='/admin/resume':desk.manual(False)
        elif self.path=='/admin/revoke':desk.revoke(self.payload()['device'])
        elif self.path=='/admin/update':self.reply(desk.update(self.payload()['device']));return
        elif self.path=='/admin/cancel':desk.done(self.payload()['id'],None,'cancel')
        elif self.path=='/admin/retry':desk.done(self.payload()['id'],None,'retry')
        elif self.path=='/admin/stop':
            with desk.cv:desk.stopping=True;desk.cv.notify_all()
        else:raise Problem(404,'未找到')
        self.reply({'ok':True})

def program():
    ap=argparse.ArgumentParser(description="自学习仪表 · 电脑推送助手")
    ap.add_argument('--bind',default='auto',help='仅监听一个本机私网 IPv4，默认优先 100.64.0.0/10 地址')
    ap.add_argument('--port',type=int,default=8743)
    ap.add_argument('--admin-port',type=int,default=0)
    ap.add_argument('--host',action='append',default=[],help='添加用于连接的 IP 或域名，供证书列入')
    ap.add_argument('--cert',type=Path);ap.add_argument('--key',type=Path)
    ap.add_argument('--data',type=Path,default=Path.home()/'.qinghuan-station')
    release=ROOT/'update'
    if not release.is_dir() and (ROOT.parent/'releases/update/latest.json').is_file():release=ROOT.parent/'releases/update'
    ap.add_argument('--release',type=Path,default=release)
    ap.add_argument('--no-browser',action='store_true')
    options=ap.parse_args()
    if os.name!='nt':os.umask(0o077)
    data=options.data.resolve();data.mkdir(mode=0o700,parents=True,exist_ok=True)
    options.bind=private_binding(options.bind,local_addresses() if options.bind=='auto' else [])
    ips=[options.bind]
    labels=list(dict.fromkeys(ips+options.host))
    sslctx,fp=certificate(data,labels,options.cert,options.key)
    with tempfile.TemporaryDirectory(prefix='queue-',dir=data) as queue:
        station=Station(data,queue,options.release,fp,[])
        api=Pool((options.bind,options.port),Device,station,sslctx)
        admin=Pool(("127.0.0.1",options.admin_port),Admin,station)
        station.urls=[f'https://{name}:{api.server_port}' for name in labels if name!='127.0.0.1']
        panel='http://127.0.0.1:'+str(admin.server_port)+'/#'+station.admin
        for listener in (api,admin):
            threading.Thread(target=listener.serve_forever,daemon=True).start()
        print("仪表推送已启动，管理页仅限本机。由你手动推送，按 Ctrl+C 停止。",flush=True)
        print("本机管理页 "+panel,flush=True)
        if not options.no_browser:webbrowser.open(panel)
        try:
            while not station.stopping:time.sleep(.5)
        except KeyboardInterrupt:pass
        finally:
            with station.cv:station.stopping=True;station.cv.notify_all()
            for listener in (api,admin):listener.shutdown();listener.server_close()

if __name__=='__main__':
    try:program()
    except (OSError,RuntimeError,ValueError,subprocess.CalledProcessError) as e:
        raise SystemExit('未能启动，请核对端口、Python、证书和目录权限。'+str(e))
