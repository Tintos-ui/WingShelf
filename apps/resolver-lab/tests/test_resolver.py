from pathlib import Path
import json, sys, hashlib, time
root = Path(__file__).resolve().parent.parent
wheel = Path(sys.argv[1]).resolve()
assert hashlib.sha256(wheel.read_bytes()).hexdigest()=='76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974'
sys.path[:0] = [str(root/'src/main/python'), str(wheel)]
import resolver as r
def audit(event, args):
    if event in {'socket.connect','subprocess.Popen','os.system','socket.getaddrinfo'}:
        raise AssertionError(event)
sys.addaudithook(audit)
class Token:
    def __init__(self, stop=100):
        self.stop=stop
    def isCancelled(self):
        self.stop-=1
        return self.stop<=0
def deny(*args):
    try:r.resolve(*args)
    except (ValueError,InterruptedError):return
    raise AssertionError('accepted')
for url in r.PINS:
    body=(root/'src/main/assets'/url.rsplit('/',1)[1]).read_text()
    start=time.monotonic()
    result=json.loads(r.resolve(url,body,True,Token(),15000))
    print(sys.version.split()[0],round((time.monotonic()-start)*1000),'ms',result)
    assert result['sha256']==r.PINS[url] and result['durationMs']==8000
    choice,=result['choices']
    if url.endswith('mpd'):
        assert [t['codec'] for t in choice['tracks']]==['avc1.42c00b','mp4a.40.2']
    else:assert choice['audio']=='unknown'
    for bad in [url+'?token=demo',url+'#frag',url.replace('https:','http:'),url.replace('raw.', 'demo@raw.'),url.replace('raw.', 'outside.'),url.replace('vod/','vod/../vod/'),url.replace('.com/', '.com:443/'), 'x'*257]:
        deny(bad,body,True,Token(),1000)
    for bad in ['',body+' ','X'*65537,body+'#EXT-X-KEY',body+'<ContentProtection/>',body+'<!DOCTYPE','live']:
        deny(url,bad,True,Token(),1000)
    deny(url,body,False,Token(),1000)
    deny(url,body,True,Token(1),1000)
    deny(url,body,True,Token(3),1000)
    deny(url,body,True,Token(),0)
    class Expired:
        def isCancelled(self):
            time.sleep(.005)
            return False
    deny(url,body,True,Expired(),1)
print('PASS two pinned manifests, 40 rejected cases; metadata only, no sockets or subprocess')
