"""Ordinary Firefox controls without an installed add-on. Only the pinned synthetic MP4 may be fetched."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import Thread

import hashlib
import re
import html
import json
import os
import subprocess
import time
from files_share import adb, shell, target, snapshot

APP = 'de.eaglemobile.viewer'
URLS = ['https://capture.example/' + s for s in ('coast.jpg', 'mountain.jpg', 'clip.mp4')]


# A different fixture from the MP4 in the preceding Files share control.
MOVIE = 'https://raw.githubusercontent.com/Tintos-ui/WingShelf/e8528dd87fcde8d33fb1437fa77f99af7c86d4b2/apps/mobile-viewer/app/src/main/assets/diagnostics/avc.mp4'
DIGEST = '3d3e714d6697c291d39d3da11a142d4a95b4fcda231758e79cc7edb4a9b5688d'


SHARED = MOVIE.replace('/avc.mp4', '/hevc.mp4')
SHARED_DIGEST = '1da4807e51ef991858d30974f10ca7a8131a7e58bb35c6f9eaae48ee2a6b09c9'


def anchor(urls=URLS):
    script = """import {collectLinks} from './apps/browser-capture/capture.mjs';
        const items = JSON.parse(process.argv[1]).map(url => ({
            source:'https://capture.example/',url,title:url.split('/').pop()}));
        console.log(collectLinks('encode',items));"""
    return subprocess.check_output(['node', '--input-type=module', '-e', script, json.dumps(urls)], text=True).strip()


REVIEW_PAGES = {
    '/mdn-review': 'https://interactive-examples.mdn.mozilla.net/pages/tabbed/video.html',
    '/vod-review': 'https://raw.githubusercontent.com/Tintos-ui/WingShelf/refs/heads/spike/android-resolver-lab-955/apps/resolver-lab/tests/fixture/watch.html',
}


class Page(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path not in ('/cold', '/warm', '/share', '/movie', '/single', *REVIEW_PAGES):
            return self.send_error(404)
        data = ('<meta name="viewport" content="width=device-width"><meta charset="utf-8">'
                '<style>a,button{display:block;font-size:30px;width:100%;padding:25vh 0}</style>')
        if self.path in REVIEW_PAGES:
            # Browser control only. Reproduce the exact Page payload with no XPI.
            data += ('<button id="pick">Select public page</button><script>'
                     'const b=document.getElementById("pick"), url=' + json.dumps(REVIEW_PAGES[self.path]) + ';'
                     'b.onclick=()=>{b.textContent="Share selected page";'
                     'b.onclick=()=>navigator.share({url}).catch(e=>b.textContent=e.name)}</script>')
        elif self.path == '/single':
            data += ('<button id="share">Share link</button><script>'
                     'const button=document.getElementById("share");'
                     'button.onclick=()=>navigator.share({url:' + json.dumps(SHARED) +
                     '}).catch(e=>button.textContent=e.name)</script>')
        elif self.path == '/share':
            data += ('<button id="send">Share selection</button><script>'
                     'let button=document.getElementById("send");'
                     'if(!navigator.share)button.textContent="Web Share unavailable";'
                     'button.onclick=()=>navigator.share({text:' + json.dumps('\n'.join(URLS)) +
                     '}).catch(e=>button.textContent=e.name)</script>')
        else:
            data += '<a rel="noreferrer noopener" href="' + html.escape(movie if self.path == "/movie" else link) + '">Send to WingShelf</a>'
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


def catalogue():
    roots = shell("run-as", APP, "find files/offline -name current").splitlines()
    assert len(roots) == 1 and re.fullmatch(r"files/offline/[A-Za-z0-9_-]+/current", roots[0])
    directory = roots[0].removesuffix("current")
    snap = shell("run-as", APP, "cat", roots[0])
    assert re.fullmatch(r"snapshot-[a-f0-9]+[.]json", snap)
    data = json.loads(shell("run-as", APP, "cat", directory + snap))
    assert data["localLibrary"] and data["deviceId"] == directory.split("/")[2]
    return directory, {row["id"]: row["offlineFiles"]["media"]["revision"] for row in data["items"]}


def review_page(path, address):
    """A user-selected page must stop at review until explicit Load preview."""
    assert os.access('/dev/kvm', os.R_OK | os.W_OK)
    assert shell('getprop ro.build.version.sdk') == '37'
    def state():
        files = shell('run-as', APP, 'ls', '-a', 'cache/media-tools')
        return catalogue(), sorted(files.splitlines())
    def deliveries():
        return [line for line in shell('logcat -d -s ActivityTaskManager:I').splitlines()
                if 'cmp=' + APP + '/.MainActivity' in line and 'act=android.intent.action.SEND ' in line]
    before = state()
    previous = set(deliveries())
    shell('am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8990' + path + ' -p org.mozilla.firefox')
    time.sleep(4)
    target('^Select public page$')
    assert target('^Share selected page$', tap=False) == 'org.mozilla.firefox'
    assert state() == before
    target('^Share selected page$')
    chooser = target('^WingShelf$')
    assert chooser == 'org.mozilla.firefox', chooser  # Fenix owns the target picker.
    print('Page chooser', path, chooser)
    assert target('^Web capture$', tap=False) == APP
    for delay in (0, 3):
        time.sleep(delay)
        nodes = list(snapshot().iter('node'))
        assert any(n.get('package') == APP and n.get('text') == address for n in nodes)
        assert any(n.get('text') == 'Load preview' and n.get('enabled') == 'true' for n in nodes)
        assert not any(n.get('text', '').startswith(('Loading from ', 'File downloaded for review')) for n in nodes)
        assert state() == before
    events = [row for row in deliveries() if row not in previous]
    assert events and 'typ=text/plain' in events[-1], 'No new Android SEND text/plain to WingShelf'
    print('Android dispatch', re.findall(r'(?:act|typ|cmp)=[^ }]+', events[-1]))
    print('Page review PASS', address, 'exact URL, Load preview available, cache and catalogue unchanged')
    shell('input keyevent BACK')
    time.sleep(1)
    assert state() == before


def import_movie(native=False):
    directory, before = catalogue()
    assert len(before) == (6 if native else 5)
    path = "single" if native else "movie"
    address = SHARED if native else MOVIE
    digest = SHARED_DIGEST if native else DIGEST
    prefix = "Web Share:" if native else "Firefox:"
    shell("am start -W -a android.intent.action.VIEW -d http://127.0.0.1:8990/"+path+" -p org.mozilla.firefox")
    time.sleep(4)
    if native:
        target("^Share link$")
        target("^WingShelf$")
    else:
        target("^Send to WingShelf$")
        time.sleep(2)
        prompt = labels()
        if "Open" in prompt and any("WingShelf" in v for v in prompt):
            target("^Open$")
    assert target("^Web capture$", tap=False) == APP
    assert address in labels()
    print(prefix, "pinned video URL staged")
    target("^Load preview$")
    for _ in range(15):
        state = labels()
        if any("No file imported" in line for line in state):
            raise RuntimeError(next(x for x in state if "No file imported" in x))
        if any("File downloaded for review" in line for line in state):
            break
        time.sleep(1)
    else:
        raise RuntimeError("No reviewed download")
    assert catalogue() == (directory, before)
    print(prefix, "video downloaded, no item committed before review")
    for _ in range(5):
        if any(v.startswith("Save to ") for v in labels()):
            break
        shell("input swipe 800 1700 800 600 400")
    target("^Save to .+")
    for _ in range(15):
        time.sleep(1)
        root, after = catalogue()
        if after == before:
            continue
        assert directory == root and before.items() <= after.items() and len(after) == len(before)+1
        key, = after.keys()-before.keys()
        filename = key + "-" + after[key] + ".bin"
        assert re.fullmatch(r"[A-Za-z0-9_-]+[.]bin", filename)
        raw = subprocess.check_output(["adb", "exec-out", "run-as", APP, "cat", root+"media/"+filename], timeout=20)
        assert len(raw) == (14851 if native else 13379) and hashlib.sha256(raw).hexdigest() == digest
        print(prefix, "reviewed HTTPS video committed once", len(raw), digest)
        return
    raise RuntimeError("Reviewed video was not committed")


if __name__ == '__main__':
    assert os.environ['RUNNER_ENVIRONMENT'] == 'github-hosted'
    assert shell('getprop ro.kernel.qemu') == '1' and shell('getprop ro.build.version.sdk') == '37'
    movie = anchor([MOVIE])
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
            import_movie()
            import_movie(native=True)
            time.sleep(3)
            for path, address in REVIEW_PAGES.items():
                review_page(path, address)
        finally:
            adb('reverse', '--remove', 'tcp:8990')
            server.shutdown()
