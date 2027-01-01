"""Ordinary page controls, no extension or network fetch of any candidate."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

import html
import json
import os
import subprocess
import time
from files_share import adb, shell, target, snapshot

APP = 'de.eaglemobile.viewer'
URLS = ['https://capture.example/' + s for s in ('coast.jpg', 'mountain.jpg', 'clip.mp4')]


def anchor():
    script = """import {collectLinks} from './apps/browser-capture/capture.mjs';
        const items = JSON.parse(process.argv[1]).map(url => ({
            source:'https://capture.example/',url,title:url.split('/').pop()}));
        console.log(collectLinks('encode',items));"""
    return subprocess.check_output(['node', '--input-type=module', '-e', script, json.dumps(URLS)], text=True).strip()


class Page(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path not in ('/cold', '/warm', '/share'):
            return self.send_error(404)
        data = ('<meta name="viewport" content="width=device-width"><meta charset="utf-8">'
                '<style>a,button{display:block;font-size:30px;width:100%;padding:25vh 0}</style>')
        if self.path == '/share':
            data += ('<button id="send">Share selection</button><script>'
                     'let button=document.getElementById("send");'
                     'if(!navigator.share)button.textContent="Web Share unavailable";'
                     'button.onclick=()=>navigator.share({text:' + json.dumps('\n'.join(URLS)) +
                     '}).catch(e=>button.textContent=e.name)</script>')
        else:
            data += '<a rel="noreferrer noopener" href="' + html.escape(link) + '">Send to WingShelf</a>'
        body = data.encode()
        self.send_response(200)
        self.send_header('Content-Type', 'text/html')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def labels():
    return [n.get('text') for n in snapshot().iter('node') if n.get('text')]


def prepare_library():
    if "Create library" in labels():
        assert target("^Create library$", tap=False) == APP
        shell("input text Fixture")
        target("^Create on this device$")


def exercise(mode):
    shell('am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8990/' + mode + ' -p org.mozilla.firefox')
    time.sleep(4)
    if mode == 'cold':
        shell('am force-stop', APP)
    before = shell('pidof ' + APP + ' || true')
    if mode == 'warm':
        assert before, 'Warm process unavailable'
    if mode == 'share':
        target('^Share selection$')
        target('^WingShelf$')
        prepare_library()
        assert target('^Collect links$', tap=False) == APP
        assert '\n'.join(URLS) in labels()
        print('Web Share text retained all three URLs')
    else:
        target('^Send to WingShelf$')
        time.sleep(2)
        options = labels()
        if any('WingShelf' in label for label in options) and 'Open' in options:
            target('^Open$')
        print(mode, 'after tap', options[:10])
        prepare_library()
        for i, url in enumerate(URLS):
            assert target('^Web capture .*' + str(i+1) + ' of 3$', tap=False) == APP
            assert url in labels()
            if i < 2:
                target('^Skip this link$')
        print(mode, 'all three staged, order verified, no downloads')
    after = shell('pidof', APP)
    assert after and (mode != 'warm' or before == after)
    shell('input keyevent BACK')


if __name__ == '__main__':
    assert os.environ['RUNNER_ENVIRONMENT'] == 'github-hosted'
    assert shell('getprop ro.kernel.qemu') == '1' and shell('getprop ro.build.version.sdk') == '37'
    link = anchor()
    assert link.startswith('wingshelf://capture?')
    with ThreadingHTTPServer(('127.0.0.1', 0), Page) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        adb('reverse', 'tcp:8990', 'tcp:' + str(server.server_port))
        try:
            failures = []
            for mode in ('cold', 'warm', 'share'):
                try:
                    exercise(mode)
                except Exception as err:
                    print(mode, type(err).__name__, str(err)[:500], labels()[:12])
                    failures.append(mode)
                    # Do not send Back to Firefox if no external activity opened.
                    if 'WingShelf' in labels() and 'Cancel' in labels():
                        target('^Cancel$')
            if failures:
                raise RuntimeError(failures)
        finally:
            adb('reverse', '--remove', 'tcp:8990')
            server.shutdown()
