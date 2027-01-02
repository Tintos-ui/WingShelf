"""Only emulator loopback. Fixed test plan, no model, no issuance for use outside CI."""
import base64, hashlib, json, os, secrets, socket, ssl, struct, subprocess, tempfile, time
from pathlib import Path
assert os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted'
def asset(n):
    return base64.b64decode((Path(__file__).parent/'assets'/(n+'.base64')).read_bytes())
def grants():
    g=json.loads(asset('plan.json'))
    g[2]['images']=[base64.b64encode(asset('still.jpg')).decode()]
    g[3]['images']=[base64.b64encode(asset(f'motion-{i}.jpg')).decode() for i in (1,2)]
    scope=secrets.token_hex(32)
    for a in g:
        a.update(scope=scope,id=secrets.token_hex(32),epoch=4200000000)
    for a in g[:]:g.append(dict(v=2,scope=scope,epoch=a['epoch'],id=secrets.token_hex(32),op='cancel',target=a['id']))
    g.append(dict(v=2,scope=scope,epoch=g[0]['epoch'],id=secrets.token_hex(32),op='revoke'))
    return g
def take(s,n):
    b=bytearray()
    while len(b)<n:
        d=s.recv(n-len(b))
        if not d:raise EOFError()
        b.extend(d)
    return bytes(b)
def read(t):
    n=struct.unpack('>I',take(t,4))[0]
    assert 0<n<=8192
    return json.loads(take(t,n))
def send(t,m):
    b=json.dumps(m,sort_keys=True,separators=(',',':')).encode()
    t.sendall(struct.pack('>I',len(b))+b)
def identity():
    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version=ssl.TLSVersion.TLSv1_3
    ctx.num_tickets=0
    with tempfile.TemporaryDirectory() as d:
        subprocess.run(['openssl','req','-x509','-newkey','ec','-pkeyopt','ec_paramgen_curve:prime256v1','-nodes',
                        '-days','1','-keyout','k','-out','c','-subj','/CN=Emulator','-addext','extendedKeyUsage=serverAuth',
                        '-addext','keyUsage=critical,digitalSignature'],cwd=d,check=True,stderr=subprocess.DEVNULL)
        ctx.load_cert_chain(d+'/c',d+'/k')
        def when(option):
            stamp=subprocess.check_output(['openssl','x509','-in',d+'/c','-noout',option],text=True)
            return int(ssl.cert_time_to_seconds(stamp.split('=',1)[1].strip()))
        return ctx,hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(d+'/c').read_text())).digest(),when('-startdate'),when('-enddate')
cases=['eofE','eofM','pin','token','noalias','other','ok','timeout','screen','abort','background','baseline','manual']
def serve(listener,ctl,name):
    # Issue each identity before handing out any invitation. No validity
    # override: a clock outside the active interval must stop the test.
    ctx,pin,valid_from,valid_to=pool[name]
    guest=int(subprocess.check_output(['adb','shell','date','+%s'],timeout=6))
    print('certificate age seconds',guest-valid_from)
    assert valid_from<=guest<valid_to
    token=secrets.token_bytes(16)
    ctl.sendall(base64.urlsafe_b64encode((os.urandom(32) if name in ('pin','screen') else pin)+(os.urandom(16) if name=='token' else token)))
    if name in ('ok','baseline'):expected=take(ctl,64).decode()
    confirmed=False
    for leg in 'E'+'M'*12:
        with listener.accept()[0] as raw:
            raw.settimeout(10)
            if name=='eof'+leg:
                print(leg+'05 EOF');return
            if name=='timeout':
                try:
                    while raw.recv(4096):pass
                except ConnectionResetError:pass
                print('E05 closed');return
            try:
                with ctx.wrap_socket(raw,server_side=True) as t:
                    assert t.version()=='TLSv1.3' and not t.session_reused
                    if leg=='E':
                        assert name!='pin'
                        request=read(t)
                        assert set(request)=={'op','v','certificate','token'} and request['v']==2 and request['op']=='enroll'
                        if not secrets.compare_digest(request['token'],base64.b64encode(token).decode()):
                            assert name=='token';print('E07 rejected');return
                        cert=base64.b64decode(request['certificate'],validate=True)
                        peer=hashlib.sha256(cert).hexdigest()
                        if name in ('ok','baseline'):assert peer==expected
                        ctx.load_verify_locations(cadata=ssl.DER_cert_to_PEM_cert(cert))
                        ctx.verify_mode=ssl.CERT_REQUIRED
                        send(t,dict(v=2,peer=peer,op='enrolled'))
                        print('E09 confirmed')
                    elif leg=='M':
                        assert name in ('ok','manual','abort','background') and peer==hashlib.sha256(t.getpeercert(True)).hexdigest()
                        if name=='ok': assert peer==expected
                        msg=read(t)
                        if msg==dict(op='pending.begin',v=2):
                            assert not confirmed
                            send(t,dict(v=2,op='pending',peer=peer,state='pc',remainingMs=299000))
                            if name in ('abort','background'):ctl.sendall(b'\x01')
                            if name=='background':
                                assert not ctl.recv(1)
                                return
                            if name=='manual':
                                import select
                                ctl.settimeout(35)
                                ctl.sendall(peer.encode('ascii'))
                                # Only the non-shipping test operator can authorize this synthetic fixture.
                                # Continue responding with pc while the phone is in the foreground.
                                operator=ctl
                            else:operator=None
                            status='pc'
                            continue
                        if name=='abort':
                            assert msg==dict(v=2,op='pending.cancel')
                            send(t,dict(v=2,op='cancelled'))
                            print('case cancelled')
                            return
                        if msg==dict(v=2,op='pending.status'):
                            if name=='manual' and operator and select.select([operator],[],[],0)[0]:
                                assert take(operator,67)==b'JA '+peer.encode('ascii')
                                operator=None
                                print('case confirmedAfterDelay')
                            if operator is None:status='phone'
                            send(t,dict(v=2,op='pending',peer=peer,state=status,remainingMs=285000))
                            continue
                        assert status=='phone' and msg==dict(v=2,op='pending.confirm')
                        confirmed=True
                        g=grants()
                        send(t,dict(v=2,op='active',peer=peer,ttlSeconds=120,grants=g))
                        print('M09 confirmed')
                        return revoke(listener,ctx,g,peer)
            except (OSError,EOFError) as exc:
                print(leg+'05',type(exc).__name__)
                if name in ('pin','screen') and leg=='E' or name in ('other','noalias','baseline') and leg=='M':return
                raise
    raise AssertionError('unconfirmed')
def revoke(listener,ctx,g,peer):
    with listener.accept()[0] as raw:
        raw.settimeout(10)
        with ctx.wrap_socket(raw,server_side=True) as t:
            assert t.version()=='TLSv1.3' and not t.session_reused
            assert peer==hashlib.sha256(t.getpeercert(True)).hexdigest()
            assert read(t)==g[-1]
            send(t,dict(g[-1],result=True))
            print('R09 revoked')
def listen(port):
    s=socket.socket()
    s.bind(('127.0.0.1',port));s.listen(2);s.settimeout(40)
    return s
# Issue before the emulator-facing socket is opened, never backdate or disable checks.
pool={name:identity() for name in cases}
host=int(time.time())
guest=int(subprocess.check_output(['adb','shell','date','+%s'],timeout=6))
print('clock delta seconds',host-guest)
start=max(record[2] for record in pool.values())
for _ in range(16):
    if guest>=start:break
    time.sleep(1)
    guest=int(subprocess.check_output(['adb','shell','date','+%s'],timeout=6))
assert start<=guest
with listen(49523) as lab,listen(49524) as control:
    print('ready')
    for case in [cases[i] for i in (11,6,0,1,2,3,4,5,7,8,9,10,12)]:
        with control.accept()[0] as ctl:
            ctl.settimeout(10)
            assert take(ctl,1)==bytes([cases.index(case)])
            print('case',case)
            serve(lab,ctl,case)
    print('PASS fixed cases')
