"""Only an emulator-side synthetic metadata fixture. No hosted model or LAN."""
import base64, hashlib, os, socket, subprocess, time
from bridge import serve
from provider import require

expected = [
    ["6b5f18e959e34b93d4d5c17f7d89aa2f91296bf5ba75929112f21f0a70f9286c"],
    ["450584736b1f51d45075aef64d2cb726ab67acdebeb31a4a42088f08fc0fae58",
     "a4d71f1e7128e07af623282f40fb3cea58274a28e8f14ab6b3e249ec36d9e6fb"]
]
class Synthetic:
    model = dict(name='synthetic:vision',digest='8'*64)
    loaded = False
    def __init__(self):
        self.seen = []
    def cancel(self):
        self.loaded = False
    def list(self):
        return [self.model]
    def load(self, model):
        require(model == self.model)
        self.loaded = True
    def suggest(self, model, images):
        require(self.loaded and model == self.model)
        hashes = [hashlib.sha256(base64.b64decode(b,validate=True)).hexdigest() for b in images]
        require(hashes == expected[len(self.seen)])
        self.seen.append(hashes)
        return dict(title='Synthetic',description='Test only',tags=['fixture_color','fixture_shape'])
def adb(*args):
    return subprocess.check_output(['adb',*args],timeout=15).strip()
require(os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted')
require(adb('shell','getprop','ro.kernel.qemu')==b'1')
def present(invitation):
    # The self-signed test leaf starts at host time, to whole seconds. Wait
    # for the guest to enter its validity window without changing either clock,
    # certificate validity, pairing code, or the client's full pin and TLS checks.
    issued=int(time.time())
    for _ in range(10):
        guest=int(adb("shell","date","+%s"))
        print("Fixture host minus guest seconds",issued-guest,flush=True)
        if guest>=issued:
            control.sendall(invitation.encode("ascii"))
            return
        time.sleep(.15)
    raise TimeoutError("Test clock behind certificate issuance")
with socket.socket() as signal,socket.socket() as receiver:
    for s, port in [(signal,49524),(receiver,49523)]:
        s.bind(('127.0.0.1',0))
        s.listen(1)
        s.settimeout(240)
        adb('reverse','--no-rebind','tcp:'+str(port),'tcp:'+str(s.getsockname()[1]))
    print('Ready',flush=True)
    with signal.accept()[0] as control:
        control.settimeout(8)
        require(control.recv(32)==b'neutral-lab')
        sim=Synthetic()
        serve(receiver,sim,present)
        require(sim.seen==expected)
        print("PASS three matching synthetic JPEGs. No model inference.")
