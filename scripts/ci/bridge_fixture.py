"""Disposable emulator only. OOB trust via adb, ephemeral loopback TLS. No real model."""
import base64, hashlib, os, socket, ssl, subprocess, sys, tempfile, time
from pathlib import Path

pkg = 'de.eaglemobile.viewer'
sample = bytes.fromhex('ff0000ff0000ffff')
worker = Path('docs/spikes/private_transfer.py').resolve()

def check(ok):
    if not ok:
        raise RuntimeError('bridge verification failed')

def read_offer():
    for _ in range(1250):
        result = subprocess.run(['adb','exec-out','run-as',pkg,'cat','files/bridge-offer'],
                                capture_output=True,timeout=5)
        if result.stdout.startswith(b'offer '):
            subprocess.run(['adb','shell','run-as',pkg,'rm','files/bridge-offer'],check=True,timeout=5)
            return base64.b64decode(result.stdout[6:],validate=True)
        time.sleep(.4)
    raise TimeoutError('offer')

def write_reply(data):
    subprocess.run(['adb','shell','-T',f"run-as {pkg} sh -c 'cat > files/bridge-tmp && mv files/bridge-tmp files/bridge-reply'"],
                   input=data,check=True,timeout=5)

def certificate(root, key):
    subprocess.run(['openssl','req','-x509','-newkey','ec','-pkeyopt','ec_paramgen_curve:prime256v1',
                    '-nodes','-days','1','-subj','/CN=WingShelf fixture','-addext','subjectAltName=IP:10.0.2.2',
                    '-keyout',key+'.key','-out',key+'.crt'],cwd=root,check=True,timeout=5,stderr=subprocess.DEVNULL)
    return ssl.PEM_cert_to_DER_cert((root/(key+'.crt')).read_text())

def serve():
    check(os.environ.get('GITHUB_ACTIONS')=='true' and os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted')
    check(subprocess.check_output(['adb','shell','getprop','ro.kernel.qemu'],timeout=5).strip()==b'1')
    seen=set()
    with tempfile.TemporaryDirectory() as tmp:
        root=Path(tmp)
        peer=certificate(root,'server')
        wrong=certificate(root,'wrong')
        for step in range(4):
            phone=read_offer()
            check(0<len(phone)<4096 and phone not in seen)
            seen.add(phone)
            ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.minimum_version=ssl.TLSVersion.TLSv1_3
            ctx.load_cert_chain(root/'server.crt',root/'server.key')
            ctx.verify_mode=ssl.CERT_REQUIRED
            ctx.load_verify_locations(cadata=phone)
            with socket.socket() as listener:
                listener.bind(('127.0.0.1',0))
                listener.listen(1)
                listener.settimeout(18)
                write_reply(str(listener.getsockname()[1]).encode()+b' '+base64.b64encode(wrong if step==0 else peer))
                sock,_=listener.accept()
                sock.settimeout(20)
                try:
                    tls=ctx.wrap_socket(sock,server_side=True)
                except (ssl.SSLError,ConnectionResetError):
                    if step!=0:raise
                    print('rejected unexpected server certificate',flush=True)
                    continue
                with tls, tls.makefile('rb') as stream:
                    check(step>0 and tls.version()=='TLSv1.3' and tls.getpeercert(binary_form=True)==phone)
                    with subprocess.Popen([sys.executable,'-I','-B',str(worker),'normal'],env={},close_fds=True,
                                          stdin=subprocess.PIPE,stdout=subprocess.PIPE) as proc:
                        try:
                            check(proc.stdout.read(1)==b'R')
                            challenge=os.urandom(32)
                            tls.sendall(b'WS-LAB-1'+challenge)
                            data=stream.read(40)
                            if step==1:
                                check(data==b'')
                                print('cancelled before sample',flush=True)
                                continue
                            check(data==challenge+sample)
                            response,_=proc.communicate(sample,timeout=4)
                            check(proc.returncode==0 and response==hashlib.sha256(sample).digest())
                            tls.sendall(challenge+response)
                            print('verified 8 bytes via TLS 1.3 and isolated worker',flush=True)
                        finally:
                            if proc.poll() is None:proc.kill()

if __name__=='__main__':
    serve()
