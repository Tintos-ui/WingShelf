"""Run ONLY on the hosted preflight's fresh AVD and generated test files."""
import hashlib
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


def target(pattern, hold=False, tap=True):
    for _ in range(4):
        shell('uiautomator dump /sdcard/control.xml')
        nodes = ElementTree.fromstring(adb('exec-out', 'cat', '/sdcard/control.xml'))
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
    raise RuntimeError((pattern, labels[:25]))


if __name__ == '__main__':
    assert os.environ['RUNNER_ENVIRONMENT'] == 'github-hosted'
    assert shell('getprop ro.kernel.qemu') == '1' and shell('getprop ro.build.version.sdk') == '37'
    app = 'de.eaglemobile.viewer'
    root = Path('plugins/mobile-connect/viewer/test/fixtures')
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
        if len(files) == 2:
            assert target('^Create library$', tap=False) == app
            shell('input text Fixture')
            target('^Create on this device$')
        assert target(count + ' selected', tap=False) == app
        print('Android Files to', app, count, 'in review')
        target('^Import$')
        for _ in range(12):
            time.sleep(1)
            stored = shell('run-as', app, 'find files -type f -exec sha256sum {} \\;')
            if all(hashlib.sha256((root/name).read_bytes()).hexdigest() in stored for name in files):
                break
        else:
            raise RuntimeError('imported bytes missing')
        print('Reviewed local copies match fixture hashes', files)
