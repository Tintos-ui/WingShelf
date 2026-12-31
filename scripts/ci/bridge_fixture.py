"""Disposable emulator only. Simulated manual entry via instrumentation, ephemeral loopback TLS. No real model."""
import hmac, hashlib, os, socket, ssl, subprocess, sys, tempfile, time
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
        if result.stdout==b'ready':
            subprocess.run(['adb','shell','run-as',pkg,'rm','files/bridge-offer'],check=True,timeout=5)
            return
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
        changed=certificate(root,'changed')
        previous=None
        for step in range(5):
            read_offer()
            ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            ctx.minimum_version=ssl.TLSVersion.TLSv1_3
            ctx.load_cert_chain(root/'server.crt',root/'server.key')
            with socket.socket() as listener:
                listener.bind(('127.0.0.1',0))
                listener.listen(1)
                listener.settimeout(35)
                token=os.urandom(16)
                fingerprint=hashlib.sha256(peer).hexdigest()
                deadline=time.monotonic()+30
                # The test instrument stands in for a person reading a separate runner screen.
                shown='0'*64 if step==0 else fingerprint
                entered=previous if step==1 else token
                previous=token
                write_reply(f"{listener.getsockname()[1]}:{shown}:{entered.hex()}".encode())
                with listener.accept()[0] as probe:
                    probe.settimeout(5)
                    probe.sendall(len(peer).to_bytes(2,'big')+peer)
                    check(probe.recv(1)==b'')
                if step==0:
                    print('rejected unexpected server certificate',flush=True)
                    continue
                # One registration attempt per invitation, then mTLS only.
                sock,_=listener.accept()
                sock.settimeout(8)
                with ctx.wrap_socket(sock,server_side=True) as reg, reg.makefile('rb') as registration:
                    presented=registration.read(16)
                    n=int.from_bytes(registration.read(2),'big')
                    check(0<n<=4096)
                    phone=registration.read(n)
                    check(len(phone)==n and phone not in seen)
                    seen.add(phone)
                    valid=time.monotonic()<deadline and hmac.compare_digest(presented,token)
                    if not valid:
                        check(step==1)
                        reg.sendall(bytes([0]))
                        print('rejected invalid invitation',flush=True)
                        continue
                    check(step>=2)
                    ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
                    ctx.minimum_version=ssl.TLSVersion.TLSv1_3
                    ctx.load_cert_chain(root/'server.crt',root/'server.key')
                    ctx.verify_mode=ssl.CERT_REQUIRED
                    ctx.load_verify_locations(cadata=phone)
                    reg.sendall(bytes([1]))
                for attempt in range(2 if step==3 else 1):
                    if attempt:
                        # Probe a different peer, then the original. Never re-register the key.
                        for cert in (changed,peer):
                            with listener.accept()[0] as probe:
                                probe.settimeout(5)
                                probe.sendall(len(cert).to_bytes(2,'big')+cert)
                                check(probe.recv(1)==b'')
                        print("rejected replacement peer before reconnect",flush=True)
                    sock,_=listener.accept()
                    sock.settimeout(20)
                    tls=ctx.wrap_socket(sock,server_side=True)
                    with tls, tls.makefile('rb') as stream:
                        check(step>0 and tls.version()=='TLSv1.3' and tls.getpeercert(binary_form=True)==phone)
                        with subprocess.Popen([sys.executable,'-I','-B',str(worker),'normal'],env={},close_fds=True,
                                              stdin=subprocess.PIPE,stdout=subprocess.PIPE) as proc:
                            try:
                                check(proc.stdout.read(1)==b'R')
                                challenge=os.urandom(32)
                                tls.sendall(b'WS-LAB-1'+challenge)
                                data=stream.read(40)
                                if step==2:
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
