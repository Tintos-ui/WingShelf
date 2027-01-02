"""A pinned, disposable process for comparing real transport and decoder receipts."""
import base64
from hashlib import sha256
import json
import os
from pathlib import Path
import select
import subprocess
import sys
from threading import Event, Lock
from time import monotonic

from broker import ACTIONS, FILES, fixture, HERE, WORKER_SHA, require
from tagger import Model, action_payload

PROBE_SHA = "e031a4d8be61549f986b20f1d3bacb4a9682561e965f307e887859029907db18"


MOTION_SHA = "aad524290e1a79ee3858f4cd6073c1440c18b09d7e352710eb91ce85b4b0580c"

class Probe:
    def __init__(self, lab, *, motion=False):
        self.lab = lab
        self.images = 0
        self.lock = Lock()
        sandbox = (HERE/"worker.py").read_bytes()
        code = (HERE/"pixel_probe.py").read_bytes()
        require(sha256(sandbox).digest()==WORKER_SHA and sha256(code).hexdigest()==PROBE_SHA)
        definitions, separator, unused = sandbox.partition(b'if __name__ == "__main__":')
        require(separator)
        require(type(motion) is bool)
        estimator = (HERE/"motion.py").read_bytes() if motion else b""
        require(not motion or sha256(estimator).hexdigest()==MOTION_SHA)
        config = f"motion_mode={motion}\nmotion_digest='{MOTION_SHA}'\n".encode()
        program = b"\n".join((definitions, estimator, config, code))
        self.measurement = sha256(program).hexdigest()
        self.identity = Model("test/pixel-probe:1",sha256(b"rgb-probe-v1").hexdigest(),self.measurement)
        if motion:
            self.identity = Model("test/marker-motion:1",MOTION_SHA,self.measurement)
        self.child = subprocess.Popen([sys.executable,"-I","-B","-c",program],env={},close_fds=True,
                                      stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
        try:
            for fd in (self.child.stdin,self.child.stdout):
                os.set_blocking(fd.fileno(),False)
            require(self.read(1,monotonic()+3,Event())==b"R")
            # Verify one additional seccomp filter on the still-running child.
            self.filters = self.state(self.child.pid)
            require(self.filters > self.state("self"))
        except BaseException:
            self.close()
            raise

    @staticmethod
    def state(pid):
        fields = dict(row.split(":",1) for row in Path(f"/proc/{pid}/status").read_text().splitlines())
        return int(fields["Seccomp_filters"])

    def measure(self, model):
        require(model==self.identity and self.child.poll() is None)
        require(self.state(self.child.pid)==self.filters)
        return self.measurement

    def close(self):
        if self.child.poll() is None:
            self.child.kill()
        self.child.wait(timeout=2)
        self.child.stdin.close()
        self.child.stdout.close()

    def check(self,deadline,stop):
        require(self.child.poll() is None and monotonic()<deadline)
        require(not stop.is_set() and not self.lab.pair.revoked.is_set())

    def read(self,size,deadline,stop):
        result = bytearray()
        while len(result)<size:
            self.check(deadline,stop)
            if select.select([self.child.stdout],[],[],.025)[0]:
                chunk = os.read(self.child.stdout.fileno(),size-len(result))
                require(chunk)
                result.extend(chunk)
        self.check(deadline,stop)
        return bytes(result)

    def exchange(self,path,body,deadline,stop):
        require(path in ("/api/status","/api/tags","/api/show","/api/chat"))
        require(self.lock.acquire(blocking=False))
        try:
            require(self.measure(self.identity)==self.identity.runtime)
            self.check(deadline,stop)
            if path == "/api/chat":
                images = body["messages"][0]["images"]
                if len(images)==1:
                    raw = base64.b64decode(images[0],validate=True)
                    require(sha256(raw).hexdigest() in (FILES["A.png"],FILES["B.jpg"]))
                else:
                    require(len(images)==5)
                    source = self.lab.review[1].hex()
                    name, = [key for key,value in ACTIONS.items() if value==source]
                    data = fixture(name)
                    # Compare against the exact synthetic frame encoding authorized by this review.
                    from PIL import Image
                    from io import BytesIO
                    with Image.open(BytesIO(data)) as im:
                        frames = []
                        for k in range(5):
                            im.seek(k)
                            frames.append((720*k,*im.size,sha256(im.convert("RGB").tobytes()).digest()))
                    require(images==action_payload(data,frames)[0])
                self.images += len(images)
            payload = json.dumps([path,body],allow_nan=False).encode()
            require(0<len(payload)<=98304)
            frame = memoryview(len(payload).to_bytes(4,"big")+payload)
            while frame:
                self.check(deadline,stop)
                if select.select([],[self.child.stdin],[],.025)[1]:
                    n=os.write(self.child.stdin.fileno(), frame[:4096])
                    require(n>0)
                    frame=frame[n:]
            size=int.from_bytes(self.read(4,deadline,stop),"big")
            require(0<size<=65536)
            return self.read(size,deadline,stop)
        except BaseException:
            self.close()
            raise
        finally:
            self.lock.release()
