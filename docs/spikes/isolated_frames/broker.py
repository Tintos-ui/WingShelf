"""Linux lab only. Pinned decoder and synthetic fixtures. No listener or model API."""
import base64
from dataclasses import dataclass
from hashlib import sha256
import os
from pathlib import Path
import select
import socket
import struct
import subprocess
import sys
from threading import Lock, Thread
from time import monotonic

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from private_transfer import Pair, digest, require

WORKER_SHA = bytes.fromhex("6580d495f6819e1bdc9cb9abae048951c110e403db7e97cbc11cfeac20d911cd")
ACTIONS = {
    "neutral-0.gif": "3adbb9ab7ef981b9b34879cc7ee3115ce7ddda67d6c4f0d411b3f68eb6a3fbbc",
    "neutral-1.gif": "010b7c505301948f07105a005e989c2af2f52ae736be2ff39b8ff9a1b524c5b2",
}
FILES = {**ACTIONS,
    "A.png": "de40a62c27e9fb628bb60442ec5f546d28cba584cf5da05dd76dda6a5677cb10",
    "B.jpg": "9df2f220410269814adab03346947cc65478bf0c6c538639acd3a8a40a20e9e0",
    "loop.webp": "c0c5ea3910000319168797e2acc2440c7ae4a4e3ae4c793de6660542e0512cb5",
}
FRAME = struct.Struct(">IHH32s")
MAX_REPLY = 32 + 8 * FRAME.size


def fixture(name):
    require(name in FILES)
    root = HERE.parents[2] / "apps/mobile-viewer/app/src/debug/assets/tagger"
    file = HERE / (name[:-4]+".b64") if name in ACTIONS else root / (name+".b64")
    data = base64.b64decode(file.read_bytes().strip(), validate=True)
    require(sha256(data).hexdigest() == FILES[name])
    return data


@dataclass(frozen=True)
class Scope:
    library: str
    item: str
    revision: int


@dataclass(frozen=True)
class Receipt:
    scope: Scope
    source: bytes
    frames: tuple


def valid_scope(scope):
    return (type(scope) is Scope and type(scope.revision) is int and scope.revision > 0
            and all(type(s) is str and 0 < len(s) <= 64 for s in (scope.library, scope.item)))


def collect(worker):
    result = bytearray()
    deadline = monotonic() + 3
    while True:
        if not select.select([worker.stdout], [], [], max(0, deadline - monotonic()))[0]:
            raise TimeoutError("decoder timed out")
        part = os.read(worker.stdout.fileno(), MAX_REPLY + 1 - len(result))
        if not part:
            break
        result.extend(part)
        require(len(result) <= MAX_REPLY)
    require(worker.wait(timeout=1) == 0)
    return bytes(result)


class Lab:
    """Synthetic enrollment, one short-lived grant and one disposable worker at a time."""

    def __init__(self):
        self.pair = Pair()
        self.pair.confirm(self.pair.identities())
        self.lock = Lock()
        self.pending = self.active = self.worker = None
        self.sent = 0
        self.version = None

    def close(self):
        self.pair.revoke()
        self.pair.close()

    def approve(self, scope, data):
        require(valid_scope(scope))
        require(type(data) is bytes and 0 < len(data) <= 65536 and sha256(data).hexdigest() in FILES.values())
        with self.lock:
            require(self.active is None and not self.pair.revoked.is_set())
            self.pending = object()
            self.review = scope, digest(data), WORKER_SHA
            self.deadline = min(monotonic() + 30, self.pair.deadline)
            return self.pending

    def cancel(self, token):
        with self.lock:
            if self.pending is token:
                self.pending = None
            if self.active is token and token is not None:
                self.cancelled = True
                if self.worker is not None and self.worker.poll() is None:
                    self.worker.kill()

    def check(self):
        require(not self.cancelled and not self.pair.revoked.is_set() and monotonic() < self.deadline)

    def send(self, token, scope, data):
        with self.lock:
            require(token is not None and token is self.pending and self.active is None)
            self.pending = None
            require(type(data) is bytes and len(data) <= 65536 and valid_scope(scope))
            require(self.review == (scope, digest(data), WORKER_SHA))
            self.cancelled = False
            self.check()
            self.active = token
        try:
            code = (HERE / "worker.py").read_bytes()
            require(digest(code) == WORKER_SHA)
            reply = self.exchange(code, data)
            require(reply[:32] == self.review[1] and FRAME.size <= len(reply) - 32 <= MAX_REPLY - 32)
            require((len(reply) - 32) % FRAME.size == 0)
            frames = tuple(FRAME.iter_unpack(reply[32:]))
            for i, (ms, w, h, _) in enumerate(frames):
                require(0 < w <= 320 and 0 < h <= 240 and (ms == 0 if i == 0 else ms > frames[i-1][0]))
            with self.lock:
                self.check()
                self.active = None
                return Receipt(scope, reply[:32], frames)
        finally:
            with self.lock:
                if self.active is token and self.worker is None:
                    self.active = None

    def serve(self, tls, code):
        require(digest(tls.getpeercert(binary_form=True)) == self.pair.confirmed[0])
        # Execute exactly the verified bytes, with no executable or path supplied by the peer.
        with subprocess.Popen([sys.executable, "-I", "-B", "-c", code], env={}, close_fds=True,
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as worker:
            try:
                with self.lock:
                    self.check()
                    self.worker = self.pair.worker = worker
                require(select.select([worker.stdout], [], [], 3)[0] and worker.stdout.read(1) == b"R")
                self.check()
                challenge = os.urandom(32)
                tls.sendall(challenge + WORKER_SHA)
                with tls.makefile("rb") as channel:
                    require(channel.read(32) == challenge)
                    size = int.from_bytes(channel.read(4), "big")
                    require(0 < size <= 65536)
                    data = channel.read(size)
                    require(len(data) == size and digest(data) == self.review[1])
                self.check()
                worker.stdin.write(data)
                worker.stdin.close()
                response = collect(worker)
                self.check()
                tls.sendall(challenge + len(response).to_bytes(2, "big") + response)
            finally:
                if worker.poll() is None:
                    worker.kill()
                worker.wait(timeout=1)
                with self.lock:
                    self.worker = self.pair.worker = None

    def exchange(self, code, data):
        server = self.pair.context("pc", None)
        client = self.pair.context("phone", None)
        left, right = socket.socketpair()
        left.settimeout(6)
        right.settimeout(6)
        failures = []

        def handle():
            try:
                with left, server.wrap_socket(left, server_side=True) as tls:
                    self.serve(tls, code)
            except Exception as error:
                failures.append(error)

        thread = Thread(target=handle)
        thread.start()
        try:
            with right, client.wrap_socket(right, server_hostname="pc") as tls, tls.makefile("rb") as stream:
                require(digest(tls.getpeercert(binary_form=True)) == self.pair.confirmed[1])
                self.version = tls.version()
                challenge = stream.read(32)
                require(len(challenge) == 32 and stream.read(32) == self.review[2])
                with self.lock:
                    self.check()
                    tls.sendall(challenge + len(data).to_bytes(4, "big") + data)
                    self.sent += len(data)
                require(stream.read(32) == challenge)
                size = int.from_bytes(stream.read(2), "big")
                require(32 < size <= MAX_REPLY)
                result = stream.read(size)
                require(len(result) == size)
                return result
        finally:
            thread.join(8)
            require(not thread.is_alive())
            if failures:
                raise failures[0]
