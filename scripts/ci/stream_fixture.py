"""One emulator-only HTTPS origin. No filesystem serving or external media."""
import http.server
import os
import ssl
import subprocess
import tempfile
import time
from pathlib import Path
from bridge_fixture import certificate, pkg, check

def responses():
    root = Path('docs/spikes/split_tracks/fixture')
    files = {'/master.m3u8': b'''#EXTM3U
#EXT-X-VERSION:7
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",LANGUAGE="en",DEFAULT=YES,AUTOSELECT=YES,URI="unused-audio.m3u8"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="German",LANGUAGE="de",DEFAULT=NO,AUTOSELECT=YES,URI="audio.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=1999000,RESOLUTION=160x96,CODECS="avc1.42c00a,mp4a.40.2",AUDIO="aac"
video.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=4500000
unused.m3u8
'''}
    for i, name in enumerate(('video','audio')):
        files['/'+name+'.m3u8'] = f'''#EXTM3U
#EXT-X-VERSION:7
#EXT-X-TARGETDURATION:1
#EXT-X-MAP:URI="init-{i}.mp4"
#EXTINF:1.0,
part-{i}-1.m4s
#EXTINF:1.0,
part-{i}-2.m4s
#EXT-X-ENDLIST
'''.encode()
        files[f'/init-{i}.mp4'] = (root / f'init-{i}.m4s').read_bytes()
        for k in (1,2):
            key = f'part-{i}-{k}.m4s'
            files['/'+key] = (root / key).read_bytes()
    return files

class Handler(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        check(not self.headers.get('Authorization') and not self.headers.get('Cookie'))
        data = self.server.files.pop(self.path)
        self.send_response(200)
        # Deliberately ambiguous for AAC. Verify track role by inspecting bytes.
        self.send_header('Content-Type', 'application/vnd.apple.mpegurl' if self.path.endswith('.m3u8') else 'video/mp4')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

def run():
    check(os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted')
    check(subprocess.check_output(['adb','shell','getprop','ro.kernel.qemu'],timeout=5).strip()==b'1')
    with tempfile.TemporaryDirectory() as tmp, http.server.HTTPServer(('127.0.0.1',0),Handler) as server:
        cert = certificate(Path(tmp),'media')
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(tmp+'/media.crt',tmp+'/media.key')
        server.socket = ctx.wrap_socket(server.socket,server_side=True)
        server.files = responses()
        server.timeout = 2
        deadline = time.monotonic()+600
        subprocess.run(['adb','shell','-T',f"run-as {pkg} sh -c 'cat > files/stream-tls'"],
                       input=server.server_port.to_bytes(4,'big')+cert,check=True,timeout=5)
        while server.files:
            check(time.monotonic() < deadline)
            server.handle_request()
        print('HTTPS: master, two playlists, two initializations, four segments')

if __name__ == '__main__':
    run()
