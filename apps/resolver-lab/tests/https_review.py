"""CI-only HTTPS boundary. The app never receives a socket or the runner's credentials."""
import base64
import hashlib
import http.client
import ipaddress
import re
import signal
import socket
import ssl
import subprocess
import time
from urllib.parse import urlsplit

HOST = "raw.githubusercontent.com"
BASE = "https://" + HOST + "/Tintos-ui/WingShelf/f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/"
URL = BASE + 'count.mpd'
PINS = {
    'count.mpd': (1871, 'ab1d62eef7ecebd8651fa416caf5971022df5780cc9b9143d3d26b2b5bbbecca'),
    'init-0.m4s': (812, '60304ff7107a38c6a5d528f968a84db1cd99bbae49853a2fa6db3fade5434397'),
    'init-1.m4s': (764, '763a0862a7350c3f673bf6b44c516f2aa7ce4b1b8e959b327b32063c0014a8bd'),
    'p-0-1.m4s': (6398, 'c54f779707ca43a063be5620dd3e6b9dbeb366dc83946315568a6bce0b30cc95'),
    'p-0-2.m4s': (5454, '940402e61970e073ec93e1d4da9984cb2061f7f47c06ea2b8bc7f03650812889'),
    'p-1-1.m4s': (25069, '54f114c4b849968fe6c9ed3a083aa863ba767311fdd6bcb8492679699a3b6ec7'),
    'p-1-2.m4s': (25727, '713670a83f54e15e254329fada4aeddd3c39ba3077e19fe303640b0877bde5cc'),
}
CHOICE = 'dash-0+1'
EXPECTED = CHOICE + ' ' + PINS['count.mpd'][1] + ' AVC320x180 AAC48000'


def require(ok):
    if not ok:
        raise ValueError('Resolver transport contract refused')


def endpoint(ip):
    addr = ipaddress.ip_address(ip)
    require(addr.is_global and str(addr) in {f'185.199.{i}.133' for i in range(108,112)})
    return str(addr)


def resource(url):
    require(type(url) is str and url in {BASE + name for name in PINS})
    return url[len(BASE):]


def secure_get(url):
    name = resource(url)
    size, digest = PINS[name]
    # Resolve afresh per request. Connect numerically to the checked public
    # address, retain the original hostname for SNI and certificate checks.
    answers = socket.getaddrinfo(HOST, 443, socket.AF_INET, socket.SOCK_STREAM)
    addresses = [endpoint(a[4][0]) for a in answers]
    require(0 < len(addresses) <= 16)
    ctx = ssl.create_default_context()
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as raw:
        raw.settimeout(8)
        raw.connect((addresses[0],443))
        require(raw.getpeername() == (addresses[0],443))
        with ctx.wrap_socket(raw,server_hostname=HOST) as conn:
            path = urlsplit(url).path
            conn.sendall((f'GET {path} HTTP/1.1\r\nHost: {HOST}\r\n'
                          'Accept-Encoding: identity\r\nConnection: close\r\n'
                          'User-Agent: WingShelf-Fixture-Lab/1\r\n\r\n').encode('ascii'))
            with http.client.HTTPResponse(conn) as res:
                res.begin()
                require(res.status == 200 and not res.getheader('Location')
                        and res.getheader('Content-Encoding','identity') == 'identity'
                        and res.getheader('Content-Length') == str(size)
                        and res.getheader('Transfer-Encoding') is None)
                body = res.read(size+1)
                require(len(body)==size and hashlib.sha256(body).hexdigest()==digest)
                print('HTTPS 200 SHA256 OK',name,len(body),flush=True)
                return body


def instrument(phase,mpd,video=None,audio=None):
    args = ['adb','shell','am','instrument','-w','-r','-e','phase',phase,'-e','selected',URL]
    if phase=='preview':
        args.extend(['-e','choice',CHOICE])
        # ADB shell service requests have a 16-bit length field. Stream only
        # the two hash-checked fixture tracks to our disposable debug app.
        require(len(video)==12664 and len(audio)==51560)
        subprocess.run(['adb','shell','-T','run-as','lab.resolver','dd',
                        'of=cache/resolver-preview.bin','bs=4096'],
                       input=video+audio,timeout=10,check=True)
    args.extend(['-e','mpd',base64.urlsafe_b64encode(mpd).decode('ascii').rstrip('=')])
    args.append('lab.resolver.test/de.eaglemobile.viewer.ResolverTest')
    result = subprocess.run(args,capture_output=True,text=True,timeout=45)
    print(phase,'adb status',result.returncode,flush=True)
    lines = result.stdout.splitlines()
    for line in lines:
        if line.startswith(('INSTRUMENTATION_RESULT:', 'INSTRUMENTATION_CODE:')):
            print(phase,line[:200],flush=True)
    require(result.returncode==0 and lines.count('INSTRUMENTATION_CODE: -1')==1
            and 'INSTRUMENTATION_RESULT: pages=16384' in lines)
    if phase=='review':
        choices=[s.removeprefix('INSTRUMENTATION_RESULT: choice=') for s in lines
                 if s.startswith('INSTRUMENTATION_RESULT: choice=')]
        require(len(choices)==1)
        return choices[0]
    require('INSTRUMENTATION_RESULT: transport=HTTPS fixture discard=clean' in lines and
            any(re.fullmatch(r'INSTRUMENTATION_RESULT: samples=AVC=96 AAC=37[56] cancel=clean',s)
                for s in lines))


class Session:
    def __init__(self):
        self.count = self.total = 0
        self.ready = False

    def _get(self,name):
        self.count += 1
        self.total += PINS[name][0]
        require(self.count<=7 and self.total<=66095)
        return secure_get(BASE+name)

    def review(self,selected):
        require(self.count==0 and selected==URL)
        self.mpd = self._get('count.mpd')
        require(instrument('review',self.mpd)==EXPECTED)
        self.expires = time.monotonic()+70
        self.ready = True

    def preview(self,accepted):
        armed,self.ready=self.ready,False
        require(armed and accepted==CHOICE and time.monotonic()<self.expires)
        def track(i):
            return b''.join(self._get(name) for name in
                            (f'init-{i}.m4s',f'p-{i}-1.m4s',f'p-{i}-2.m4s'))
        video,audio = track(0),track(1)
        require(self.count==7 and self.total==66095 and time.monotonic()<self.expires)
        instrument('preview',self.mpd,video,audio)


def reject(fn,*args):
    try:fn(*args)
    except ValueError:return
    raise AssertionError('unexpected acceptance')


def controls():
    for addr in ['127.0.0.1','::1','10.0.0.1','169.254.169.254','8.8.8.8','::ffff:185.199.108.133']:
        reject(endpoint,addr)
    for url in [None,URL+'?x',URL+'#x',URL.replace('https','http'),URL.replace(HOST,'user@'+HOST),
                URL.replace(HOST,HOST+':443'),BASE+'../count.mpd',BASE+'live.mpd','file:///x']:
        reject(resource,url)
        reject(Session().review,url)
    reject(Session().preview,CHOICE)
    s=Session()
    s.ready=True
    s.expires=time.monotonic()-1
    reject(s.preview,CHOICE)
    s.ready=True
    s.expires=time.monotonic()+10
    reject(s.preview,None)
    reject(s.preview,CHOICE)
    require(s.count==0)
    print('PASS HTTPS boundary controls, no requests',flush=True)


if __name__=='__main__':
    controls()
    signal.alarm(150)
    session=Session()
    session.review(URL)  # scripted selection of the one public fixture
    require(session.count==1 and session.total==1871)
    print('Android review accepted. Exactly one request before simulated preview consent.',flush=True)
    try:
        session.preview(CHOICE)  # separate explicit test decision, never a production default
    finally:
        # Also clean up if instrumentation could not start. No supplied paths.
        subprocess.run(['adb','shell','run-as','lab.resolver','rm','-f',
                        'cache/resolver-preview.bin'],check=True,timeout=5)
    reject(session.preview,CHOICE)
    print('PASS URL -> Android yt-dlp -> selected preview -> native mux -> discard; 7 GETs 66095 bytes')
