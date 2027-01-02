"""Inspect actual APK and packed CPython extension modules, including nested .imy files."""
from pathlib import Path
import hashlib, sys, zipfile, io, struct, subprocess
sha=lambda data:hashlib.sha256(data).hexdigest()
wheel=Path(sys.argv[1])
assert sha(wheel.read_bytes())=='76b13e5485f34841bf10807be1103bb9d8e0551c0aef9aedbfd0e8eb69d9d974'
native = sys.argv[2]=='--native-fixture'
for name in sys.argv[3 if native else 2:]:
    apk=Path(name)
    expected={'arm64-v8a':183,'x86_64':62}[apk.stem]
    align=[]
    def audit(z):
        for n in z.namelist():
            if n.endswith('.imy'):
                audit(zipfile.ZipFile(io.BytesIO(z.read(n))))
            if not n.endswith('.so'):continue
            b=z.read(n)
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
    subprocess.run(['apksigner','verify',name],check=True)
    pm=subprocess.check_output(['aapt','dump','permissions',name],text=True)
    if native:
        assert pm.splitlines()==["package: lab.resolver","uses-permission: name='android.permission.INTERNET'"],pm
    else:
        assert 'uses-permission' not in pm,pm
    with zipfile.ZipFile(apk) as z,zipfile.ZipFile(wheel) as wheelzip:
        audit(z)
        assert f'lib/{apk.stem}/libpython3.13.so' in z.namelist()
        inner=z.read('assets/chaquopy/app.imy')
        app=zipfile.ZipFile(io.BytesIO(inner))
        files=[n for n in wheelzip.namelist() if n.startswith('yt_dlp/') and not n.endswith('/')]
        assert all(wheelzip.read(n)==app.read(n) for n in files)
        assert app.read('resolver.py')==Path('src/main/python/resolver.py').read_bytes()
        assert app.read('public_media.py')==Path('src/main/python/public_media.py').read_bytes()
        for notice in Path('src/main/assets/licenses').iterdir():
            assert z.read('assets/licenses/'+notice.name)==notice.read_bytes()
        assert len(align)>40
        print(apk.name,apk.stat().st_size,sha(apk.read_bytes()),len(align),'ELF libraries','zipalign/ELF 16K PASS',len(files),'wheel files exact, packed app.imy',len(inner),'INTERNET only' if native else 'no permissions')
        test=apk.with_name(apk.stem+'-test.apk')
        subprocess.run(['apksigner','verify',str(test)],check=True)
        assert "uses-permission" not in subprocess.check_output(["aapt","dump","permissions",str(test)],text=True)
        with zipfile.ZipFile(test) as tz:
            dex=b''.join(tz.read(n) for n in tz.namelist() if n.endswith('.dex'))
            if native:
                for symbol in [b'NetworkTest;',b'LocalLibrary;',b'WebVideo;',b'PublicFixture;']:assert symbol in dex
            for symbol in [b'ResolverTest;',b'SplitTrackJoin;',b'ClearFragments;']:assert symbol in dex
            assert len([n for n in tz.namelist() if n.endswith('.m4s')])==6
            print(test.name,test.stat().st_size,sha(test.read_bytes()),'instrumentation and 6 fragments packaged')
