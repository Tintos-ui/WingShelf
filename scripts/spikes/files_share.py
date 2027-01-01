"""Run ONLY on the hosted preflight's fresh AVD and generated test files."""
import hashlib
import json
import os
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=25).decode().strip()


def shell(*args):
    return adb('shell', *args)


def snapshot():
    for attempt in range(3):
        path = '/sdcard/control-' + str(time.monotonic_ns()) + '.xml'
        try:
            message = shell('uiautomator dump ' + path)
        except subprocess.CalledProcessError as exc:
            # AVD UIAutomator can crash while taking a snapshot. Retry only
            # this read within the existing budget, never a tap or import.
            if exc.returncode != 139 or attempt == 2:
                raise
            print('UIAutomator dump exited 139, retrying with a fresh snapshot')
            time.sleep(1)
            continue
        if 'dumped to:' in message:
            try:
                return ElementTree.fromstring(adb('exec-out', 'cat', path))
            except ElementTree.ParseError:
                pass
        time.sleep(1)
    raise RuntimeError('UI did not reach idle')


def target(pattern, hold=False, tap=True):
    for _ in range(4):
        nodes = snapshot()
        labels = []
        for node in nodes.iter('node'):
            label = node.get('text') or node.get('content-desc')
            if not label:
                continue
            labels.append(label[:65])
            if re.search(pattern, label, re.I):
                x, y, r, b = map(int, re.findall(r'\d+', node.get('bounds')))
                p = [str((x+r)//2), str((y+b)//2)]
                if tap:
                    shell('input', 'swipe', *p, *p, '950') if hold else shell('input', 'tap', *p)
                return node.get('package')
        if pattern == '^WingShelf$':
            print('Sharesheet', labels[:40])
            if any('Sharing' in s or 'Share' in s or 'Apps' in s for s in labels):
                shell('input swipe 530 1970 530 400 500')
    raise RuntimeError((pattern, labels[:25]))


def review(count, expected):
    app = 'de.eaglemobile.viewer'
    time.sleep(1)
    assert target('^(Create library|' + count + ' selected)', tap=False) == app
    if any(n.get('text') == 'Create library' for n in snapshot().iter('node')):
        shell('input text Fixture')
        target('^Create on this device$')
    assert target(count + ' selected', tap=False) == app
    print(app, count, 'in review')
    target('^Import$')
    for _ in range(12):
        time.sleep(1)
        pointers = shell('run-as', app, 'find files/offline -name current').splitlines()
        for pointer in pointers:
            assert re.fullmatch(r'files/offline/[A-Za-z0-9_-]+/current', pointer)
            directory = pointer.removesuffix('current')
            index_file = shell('run-as', app, 'cat', pointer)
            assert re.fullmatch(r'snapshot-[a-f0-9]+[.]json', index_file)
            doc = json.loads(shell('run-as', app, 'cat', directory + index_file))
            assert doc['localLibrary'] and doc['deviceId'] == directory.split('/')[2]
            originals = set()
            for row in doc['items']:
                ref = row['offlineFiles']['media']
                name = row['id'] + '-' + ref['revision'] + '.bin'
                assert re.fullmatch(r'[A-Za-z0-9_-]+[.]bin', name)
                originals.add(shell('run-as', app, 'sha256sum', directory + 'media/' + name).split()[0])
            if expected <= originals:
                print('Committed original hashes match', len(expected), 'of', len(originals))
                return
    raise RuntimeError('No current catalog with expected original bytes')


if __name__ == '__main__':
    assert os.environ['RUNNER_ENVIRONMENT'] == 'github-hosted'
    assert shell('getprop ro.kernel.qemu') == '1' and shell('getprop ro.build.version.sdk') == '37'
    app = 'de.eaglemobile.viewer'
    root = Path('plugins/mobile-connect/viewer/test/fixtures')
    for action, mime in [('SEND_MULTIPLE','image/jpeg'), ('SEND','video/mp4'), ('SEND','image/jpeg')]:
        result = shell('cmd package query-activities --brief -a android.intent.action.' + action + ' -t ' + mime + ' -p ' + app)
        print(action, mime, result)
        assert app in result
    for files, count in [(('coast.jpg', 'mountain.jpg'), '2 files'), (('clip.mp4',), '1 video')]:
        for name in files:
            path = '/sdcard/Download/' + name
            adb('push', str(root / name), path)
            shell('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://' + path)
        time.sleep(2)
        shell('am start -W -a android.intent.action.VIEW_DOWNLOADS')
        for i, name in enumerate(files):
            target(re.escape(name), hold=i == 0)
        target('^Share$')
        target('^WingShelf$')
        time.sleep(2)
        for line in shell('logcat -d -s ActivityTaskManager:I').splitlines():
            if app in line and 'act=android.intent.action.SEND' in line:
                print(re.findall(r'(?:act|typ|cmp)=[^ }]+', line))
        review(count, {hashlib.sha256((root/name).read_bytes()).hexdigest() for name in files})
