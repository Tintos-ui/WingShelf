"""Fixed synthetic HTTPS fixture. Browser routing here is a desktop test double."""
import asyncio
from http.client import HTTPSConnection
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import ssl
import subprocess
from tempfile import TemporaryDirectory
from threading import Thread
from urllib.parse import parse_qs, urlsplit

from playwright.async_api import async_playwright

root = Path(__file__).resolve().parents[2]
media = root / 'plugins/mobile-connect/viewer/test/fixtures'
origin = 'https://capture.example'
files = {
    '/': ('text/html', b"""<!doctype html><meta name="viewport" content="width=device-width">
    <style>body{margin:0}img{width:180px;height:150px}video{width:360px;height:240px}</style>
    <img alt="Coast" src="/coast.jpg"><img alt="Mountain" src="/mountain.jpg">
    <video muted preload="none"><source type="video/mp4" src="/clip.mp4"></video>"""),
    '/coast.jpg': ('image/jpeg', (media/'coast.jpg').read_bytes()),
    '/mountain.jpg': ('image/jpeg', (media/'mountain.jpg').read_bytes()),
    '/clip.mp4': ('video/mp4', (media/'clip.mp4').read_bytes()),
}


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path not in files:
            return self.send_error(404)
        mime, data = files[self.path]
        self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


async def exercise(port, trust):
    def fetch(path):
        connection = HTTPSConnection('127.0.0.1', port, context=trust, timeout=4)
        try:
            connection.request('GET', path)
            response = connection.getresponse()
            result = response.getheader('Content-Type'), response.read()
            assert response.status == 200 and result == files[path]
            return result
        finally:
            connection.close()

    async def controlled(route):
        url = urlsplit(route.request.url)
        if url.hostname != 'capture.example' or url.path not in files:
            return await route.abort()
        mime, body = fetch(url.path)
        await route.fulfill(content_type=mime, body=body)

    assert fetch('/clip.mp4')[1][4:8] == b'ftyp'
    source = (root/'apps/browser-capture/capture.mjs').read_text()
    source = source.split('export function matches')[0].replace('export function', 'function')
    async with async_playwright() as pw:
        for engine in (pw.firefox, pw.chromium):
            options = dict(executable_path=os.getenv('CHROMIUM')) if engine == pw.chromium else {}
            browser = await engine.launch(**options)
            page = await browser.new_page(viewport={'width': 360, 'height': 740}, has_touch=True)
            await page.route('**/*', controlled)
            # As in test_gallery.py, expose the closed picker subtree only in this synthetic document.
            await page.add_init_script('''const attach=Element.prototype.attachShadow;
                Element.prototype.attachShadow=function(o){return attach.call(this,{...o,mode:"open"})}''')
            await page.goto(origin + '/')
            assert await page.evaluate(source + "\ncollectLinks('pick')")
            for x, y in [(65, 60), (245, 60), (180, 270)]:
                await page.touchscreen.tap(x, y)
            link = await page.get_by_role('link', name='Send to WingShelf').get_attribute('href', timeout=4000)
            uri = urlsplit(link)
            assert uri.scheme == 'wingshelf' and uri.netloc == 'capture'
            assert parse_qs(uri.query)['url'] == [origin + p for p in files if p != '/']
            print(engine.name, browser.version, 'three ordered URLs, no app launch')
            await browser.close()


if __name__ == '__main__':
    with TemporaryDirectory() as d, ThreadingHTTPServer(('127.0.0.1', 0), Handler) as server:
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'ec', '-pkeyopt',
                        'ec_paramgen_curve:prime256v1', '-days', '1', '-nodes', '-subj',
                        '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1',
                        '-out', 'cert', '-keyout', 'key'], cwd=d, check=True, timeout=5)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(Path(d)/'cert', Path(d)/'key')
        server.socket = context.wrap_socket(server.socket, server_side=True)
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            asyncio.run(exercise(server.server_port, ssl.create_default_context(cafile=Path(d)/'cert')))
        finally:
            server.shutdown()
