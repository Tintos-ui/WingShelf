import pathlib,sys,hashlib
wheel=pathlib.Path(sys.argv[1])
assert hashlib.sha256(wheel.read_bytes()).hexdigest()=='76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974'
sys.path[:0]=['python',str(wheel)]
def audit(ev,args):
    if ev in ('socket.connect','socket.getaddrinfo','subprocess.Popen','os.system'):
        raise AssertionError(ev)
sys.addaudithook(audit)
from public_media import ORIGIN,resolve_page
from html import escape
page=ORIGIN+'/pages/tabbed/neutral.html'
src='/media/cc0-videos/own_42.mp4'
def render(*paths):
    snippet='<video controls>'+''.join('<source src="'+p+'" type="video/mp4">' for p in paths)+'</video>'
    return '<div id="html-editor"><pre><code>'+escape(snippet,quote=False)+'</code></pre></div>'
assert resolve_page(page,render(src))==ORIGIN+src
bad=[render(), render(src,src),render(src,src.replace('42','43')),render(src)*2, 'x'*65537]
for u in ['https://media.invalid/f.mp4','//example.invalid/x.mp4','blob:https://example.invalid/a',
          '/media/cc0-videos/../y.mp4',src+'?auth=x',src+'#a',src.replace('.mp4','.mpd'),
          src.replace('own','%2e'),src.replace('own','sub/f'),src.replace('own','a'*101)]:
    bad.append(render(u))
for b in bad:
    try:resolve_page(page,b)
    except (TypeError,ValueError):continue
    raise AssertionError('unexpected acceptance')
print('PASS generated non-fixture public path and',len(bad),'denials')
for u in [page+'?token=x',page+'#x',page.replace('https:', 'http:'),page.replace('https://','https://foo@'),page.replace('net/', 'net:443/'),page.replace('net/', 'net.invalid/'), 'https://127.0.0.1/', 'https://www.instagram.com/', 'https://www.redgifs.com/']:
    try:resolve_page(u,render(src))
    except ValueError:continue
    raise AssertionError(u)
print('PASS 9 denied start URLs, network/shell audit active')
