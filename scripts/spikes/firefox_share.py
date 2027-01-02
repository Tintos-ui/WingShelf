"""Native Firefox image control only. No extension, external site or URL import."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread
import hashlib
import struct
import zlib
import re
import os
import time
from pathlib import Path
from files_share import adb, shell, target, review


def bands():
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))
    header = struct.pack('>IIBBBBB', 320, 240, 8, 2, 0, 0, 0)
    scan = b''.join(bytes([0]) + bytes([y, 255-y, 170])*320 for y in range(240))
    return bytes.fromhex('89504e470d0a1a0a') + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(scan)) + chunk(b'IEND', b'')


class Page(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path in ('/cold', '/warm'):
            data = b'<meta name="viewport" content="width=device-width"><img alt="Forest" style="width:100%;height:75vh" src="/forest.jpg">'
            if self.path == '/warm':
                data = data.replace(b'forest.jpg', b'bands.png')
            mime = 'text/html'
        elif self.path == '/forest.jpg':
            data = image
            mime = 'image/jpeg'
        elif self.path == '/bands.png':
            data = bands()
            mime = 'image/png'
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
            imported_pid = None
            for mode, payload in [('cold', image), ('warm', bands())]:
                shell('am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8989/' + mode + ' -p org.mozilla.firefox')
                time.sleep(6)
                if mode == 'cold':
                    # The script only runs on a fresh, disposable test AVD.
                    shell('am force-stop', app)
                before = shell('pidof ' + app + ' || true')
                if mode == 'cold':
                    assert not before, 'Cold share must start without a WingShelf process'
                else:
                    assert before and before == imported_pid, 'Process changed before warm share'
                shell('input swipe 530 860 530 860 1050')
                target('^Share image$')
                target('^WingShelf$')
                review('1 image', {hashlib.sha256(payload).hexdigest()})
                # The catalog is durable before refreshDeviceGallery finishes.
                # Keep WingShelf foreground until its native toolbar is visible.
                assert target('^App menu$', tap=False) == app
                after = shell('pidof', app)
                print('Firefox image share PID', mode, before or 'cold', after)
                if before and before != after:
                    # Record only the OS exit classification on this disposable AVD.
                    reasons = re.findall(r'reason=([0-9]+)', shell('dumpsys activity exit-info ' + app))
                    print('Unexpected process replacement, recent exit codes', reasons[:3])
                assert after and (not before or after == before)
                imported_pid = after
                events = [line for line in shell('logcat -d -s ActivityTaskManager:I').splitlines()
                          if app in line and 'act=android.intent.action.SEND' in line]
                print(mode, re.findall(r'(?:act|typ|cmp)=[^ }]+', events[-1]))
                print('Firefox native share reviewed and byte verified', mode)
        finally:
            adb('reverse', '--remove', 'tcp:8989')
            server.shutdown()
