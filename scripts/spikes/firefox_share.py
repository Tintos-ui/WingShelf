"""Native Firefox image control only. No extension, external site or URL import."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
from files_share import adb, shell, target, Path, os, time, hashlib


class Page(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path == '/':
            data = b'<meta name="viewport" content="width=device-width"><img alt="Forest" style="width:100%;height:75vh" src="/forest.jpg">'
            mime = 'text/html'
        elif self.path == '/forest.jpg':
            data = image
            mime = 'image/jpeg'
        else:
            return self.send_error(404)
        self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == '__main__':
    assert os.environ['RUNNER_ENVIRONMENT'] == 'github-hosted'
    assert shell('getprop ro.kernel.qemu') == '1' and shell('getprop ro.build.version.sdk') == '37'
    image = Path('plugins/mobile-connect/viewer/test/fixtures/forest.jpg').read_bytes()
    app = 'de.eaglemobile.viewer'
    with ThreadingHTTPServer(('127.0.0.1', 0), Page) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        adb('reverse', 'tcp:8989', 'tcp:' + str(server.server_port))
        try:
            shell('am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8989/ -p org.mozilla.firefox')
            time.sleep(6)
            shell('input swipe 530 860 530 860 1050')
            target('^Share image$')
            target('^WingShelf$')
            assert target('1 image selected', tap=False) == app
            target('^Import$')
            time.sleep(5)
            assert hashlib.sha256(image).hexdigest() in shell('run-as', app, 'find files -type f -exec sha256sum {} \\;')
            print('Firefox native share reviewed and byte verified')
        finally:
            adb('reverse', '--remove', 'tcp:8989')
            server.shutdown()
