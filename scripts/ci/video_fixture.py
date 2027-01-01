"""Loopback-only HTTPS control for VideoTransferTest. Emits a public test certificate."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from tempfile import TemporaryDirectory
import hashlib
import ssl
import subprocess
import time

clip = (Path(__file__).resolve().parents[2] / 'plugins/mobile-connect/viewer/test/fixtures/clip.mp4').read_bytes()
assert hashlib.sha256(clip).hexdigest() == '918d62d6574a5fc8ae20ab733f27324e8031b325ae66f754702b278add8155b4'


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.headers.get('Cookie') or self.headers.get('Authorization'):
            return self.send_error(400)
        if self.path not in ('/redirect', '/partial', '/movie', '/slow', '/stream', '/blocked', '/wrong'):
            return self.send_error(404)
        if self.path == '/blocked':
            return self.send_error(403)
        if self.path == '/redirect':
            self.send_response(302)
            self.send_header('Location', '/movie')
            self.end_headers()
            return
        self.send_response(206 if self.path == '/partial' else 200)
        if self.path == '/partial':
            self.send_header('Content-Range', f'bytes 0-511/{len(clip)}')
        mime = 'application/vnd.apple.mpegurl' if self.path == '/stream' else 'application/mp4'
        self.send_header('Content-Type', mime + '; charset=binary')
        data = b'<html>not video</html>' if self.path == '/wrong' else clip
        if self.path == '/partial':
            data = data[:512]
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data[:1024])
            if self.path == '/slow':
                time.sleep(4)
            self.wfile.write(data[1024:])
        except (BrokenPipeError, ConnectionResetError, ssl.SSLError):
            pass


if __name__ == '__main__':
    with TemporaryDirectory() as directory, ThreadingHTTPServer(('127.0.0.1', 18343), Handler) as server:
        cert, key = [Path(directory) / name for name in ('fixture.pem', 'fixture.key')]
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
                        '-subj', '/CN=WingShelf synthetic test', '-addext', 'subjectAltName=IP:127.0.0.1',
                        '-keyout', key, '-out', cert], check=True, stderr=subprocess.DEVNULL)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(cert, key)
        server.socket = context.wrap_socket(server.socket, server_side=True)
        print(''.join(cert.read_text().splitlines()[1:-1]), flush=True)
        server.serve_forever()
