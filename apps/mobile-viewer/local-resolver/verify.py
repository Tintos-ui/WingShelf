"""Inspect actual APK and packed CPython extension modules, including nested .imy files."""
from pathlib import Path
import hashlib, sys, zipfile, io, struct, subprocess
sha=lambda data:hashlib.sha256(data).hexdigest()
wheel=Path(sys.argv[1])
assert sha(wheel.read_bytes())=='76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974'
import json
def permissions(file):
    return subprocess.check_output(['aapt','dump','permissions',str(file)],text=True)
for name in sys.argv[2:]:
    apk=Path(name)
    base=apk.with_name('base.apk')
    assert permissions(apk)==permissions(base)
    manifest=subprocess.check_output(['aapt','dump','badging',name],text=True).splitlines()[0]
    assert "versionCode='956'" in manifest and "versionName='0.10.54'" in manifest,manifest
    if apk.stem in ('off','base'):
        with zipfile.ZipFile(apk) as z:
            assert not any(n.startswith(('lib/','assets/chaquopy/')) for n in z.namelist())
        print(apk.name,apk.stat().st_size,sha(apk.read_bytes()),'delta',apk.stat().st_size-base.stat().st_size,'no Python or native libs')
        continue
    refs=json.loads(Path("native.json").read_text())
    abis=['arm64-v8a','x86_64'] if apk.stem=='both' else [apk.stem]
    pins={k:v for abi in abis for k,v in refs[abi+'.apk'].items()}
    seen=set()
    align=[]
    def audit(z,prefix=""):
        for n in z.namelist():
            if n.endswith('.imy'):
                audit(zipfile.ZipFile(io.BytesIO(z.read(n))),prefix+n+"/")
            if not n.endswith('.so'):continue
            b=z.read(n)
            assert sha(b)==pins[prefix+n],prefix+n
            seen.add(prefix+n)
            expected=183 if 'arm64-v8a' in prefix+n else 62
            assert b[:6]==b'\x7fELF\x02\x01' and struct.unpack_from('<H',b,18)[0]==expected,n
            ph=struct.unpack_from('<Q',b,32)[0]
            step,count=struct.unpack_from('<HH',b,54)
            loads=0
            for i in range(count):
                kind,flags,off,va,pa,sz,mem,al=struct.unpack_from('<IIQQQQQQ',b,ph+i*step)
                if kind==1:
                    assert al>=16384 and (va-off)%16384==0,(n,off,va,al)
                    loads+=1
            assert loads
            align.append(n)
    subprocess.run(['zipalign','-c','-P','16','4',name],check=True)
    with zipfile.ZipFile(apk) as z,zipfile.ZipFile(wheel) as wheelzip:
        audit(z)
        assert all(f'lib/{abi}/libpython3.13.so' in z.namelist() for abi in abis)
        inner=z.read('assets/chaquopy/app.imy')
        app=zipfile.ZipFile(io.BytesIO(inner))
        files=[n for n in wheelzip.namelist() if n.startswith('yt_dlp/') and not n.endswith('/')]
        assert all(wheelzip.read(n)==app.read(n) for n in files)
        assert len(files)==1048 and len(seen)==len(align)==len(pins)==67*len(abis)
        assert app.read('public_media.py')==Path('python/public_media.py').read_bytes()
        for notice in Path('assets/licenses').iterdir():
            assert z.read(str(notice))==notice.read_bytes()
        print(apk.name,apk.stat().st_size,sha(apk.read_bytes()),'delta',apk.stat().st_size-apk.with_name('base.apk').stat().st_size,len(seen),'ELF exact 16K + ZIP, 1048 wheel, 5 notices, permissions PASS')
