"""Linux lab. One synthetic transfer. No listener, application or model access."""
import ctypes as c
import errno
import hashlib
import os
from pathlib import Path
import select
import socket
import ssl
import subprocess
import sys
import tempfile
import threading
import time

SAMPLE = bytes.fromhex('ff0000ff0000ffff')
LIMIT = 1024 * 1024


def digest(data):
    return hashlib.sha256(data).digest()


def require(value):
    if not value:
        raise PermissionError('untrusted or stale')


def worker():
    # Dedicated disposable process. No file opens, networking, subprocesses
    # or io_uring after this point. Readiness precedes any input.
    lib = c.CDLL('libseccomp.so.2')
    lib.seccomp_init.restype = c.c_void_p
    ctx = c.c_void_p(lib.seccomp_init(0x50000 | errno.EPERM))
    require(ctx.value)
    for op in b'read write exit exit_group rt_sigreturn brk mmap munmap mremap futex clock_nanosleep nanosleep'.split():
        nr = lib.seccomp_syscall_resolve_name(op)
        require(nr >= 0 and lib.seccomp_rule_add(ctx, 0x7fff0000, nr, 0) == 0)
    require(lib.seccomp_load(ctx) == 0)
    for family in (socket.AF_INET, socket.AF_INET6, socket.AF_UNIX):
        try:
            socket.socket(family).close()
        except PermissionError:
            continue
        os._exit(2)
    os.write(1, b'R')
    data = sys.stdin.buffer.read(LIMIT + 1)
    require(0 < len(data) <= LIMIT)
    if sys.argv[-1] == 'wait':
        time.sleep(5)
    os.write(1, digest(data))
    os._exit(0)


class Pair:
    def __init__(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.job = threading.Lock()
        self.state = threading.Lock()
        self.revoked = threading.Event()
        self.inference = threading.Event()
        self.sent = 0
        self.confirmed = None
        self.deadline = time.monotonic() + 60
        self.spent = self.worker_denied_network = False
        self.model = digest(b'synthetic-worker')
        self.review = ('mobile', 3, self.model, digest(SAMPLE))
        self.provider = dict(cloud_disabled=True, vision=True, digest=self.model)
        self.revision = 3
        # The enrollment ceremony is simulated by a fresh, exclusive trust
        # store for each direction. Certs never leave this temporary directory.
        for peer in ('phone', 'pc', 'other'):
            subprocess.run(['openssl', 'req', '-x509', '-newkey', 'ec',
                            '-pkeyopt', 'ec_paramgen_curve:prime256v1', '-nodes',
                            '-days', '1', '-subj', '/CN=' + peer,
                            '-addext', 'subjectAltName=DNS:' + peer,
                            '-keyout', peer + '.key', '-out', peer + '.crt'],
                           cwd=self.tmp.name, check=True, timeout=5,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def identities(self):
        # Only the public certificates enter the out-of-band comparison.
        return tuple(digest(ssl.PEM_cert_to_DER_cert(
            (Path(self.tmp.name)/(role+'.crt')).read_text()))
            for role in ('phone', 'pc'))

    def confirm(self, reviewed_pair):
        with self.state:
            require(not self.revoked.is_set() and self.confirmed is None)
            require(time.monotonic() < self.deadline and reviewed_pair == self.identities())
            self.confirmed = reviewed_pair

    def close(self):
        self.tmp.cleanup()

    def context(self, peer, impostor):
        path = Path(self.tmp.name)
        server = peer == 'pc'
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER if server else ssl.PROTOCOL_TLS_CLIENT)
        ctx.minimum_version = ssl.TLSVersion.TLSv1_3
        ctx.verify_mode = ssl.CERT_REQUIRED
        ctx.load_verify_locations(path / ('phone.crt' if server else 'pc.crt'))
        name = 'other' if peer == impostor else peer
        ctx.load_cert_chain(path / (name + '.crt'), path / (name + '.key'))
        return ctx

    def revoke(self):
        with self.state:
            self.revoked.set()
            proc = getattr(self, 'worker', None)
            if proc is not None and proc.poll() is None:
                proc.kill()

    def check_provider(self):
        require(self.confirmed is not None and time.monotonic() < self.deadline)
        require(not self.revoked.is_set() and self.revision == self.review[1])
        require(self.provider.get('cloud_disabled') is True and self.provider.get('vision') is True)
        require(self.provider.get('digest') == self.review[2])
        require(set(self.provider) == {'cloud_disabled', 'vision', 'digest'})

    def run(self, impostor=None, fault=None, late=None):
        require(self.job.acquire(blocking=False))
        try:
            self.check_provider()
            return self.transfer(impostor, fault, late)
        finally:
            self.job.release()

    def transfer(self, impostor, fault, late):
        data = {'empty': b'', 'modified': SAMPLE[::-1], 'oversize': b'x' * (LIMIT + 1)}.get(fault, SAMPLE)
        revision = 4 if fault == 'wrong_revision' else 3
        model = None if fault == 'unknown' else self.model
        require(not self.spent and fault not in ('cloud', 'remote', 'revoked'))
        require(0 < len(data) <= LIMIT and ('mobile', revision, model, digest(data)) == self.review)
        require(self.confirmed == self.identities())
        server = self.context('pc', impostor)
        client = self.context('phone', impostor)
        left, right = socket.socketpair()
        left.settimeout(4)
        right.settimeout(4)
        failures = []

        def handle():
            try:
                with server.wrap_socket(left, server_side=True) as tls:
                    self.check_provider()
                    require(digest(tls.getpeercert(binary_form=True)) == self.confirmed[0])
                    require(fault != 'no_isolation')
                    mode = 'wait' if late in ('cancel', 'expire', 'revoke', 'external') else 'normal'
                    with subprocess.Popen([sys.executable, '-I', '-B', __file__, mode],
                                          stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                          stderr=subprocess.DEVNULL, env={}, close_fds=True) as proc:
                        self.worker = proc
                        try:
                            require(select.select([proc.stdout], [], [], 2)[0] and proc.stdout.read(1) == b'R')
                            self.worker_denied_network = True
                            self.check_provider()
                            tls.sendall(b'R' + self.provider['digest'])
                            with tls.makefile('rb') as stream:
                                size = int.from_bytes(stream.read(4), 'big')
                                require(0 < size <= LIMIT)
                                body = stream.read(size)
                                require(len(body) == size and digest(body) == self.review[-1])
                            self.check_provider()
                            # Only the fixed eight-byte lab sample can pass the digest gate.
                            require(len(body) == len(SAMPLE))
                            proc.stdin.write(body)
                            proc.stdin.flush()
                            proc.stdin.close()
                            proc.stdin = None
                            self.inference.set()
                            if late == 'revoke':
                                self.revoke()
                            require(late != 'cancel')
                            try:
                                reply, _ = proc.communicate(timeout=.15 if late == 'expire' else 2)
                            except subprocess.TimeoutExpired:
                                raise TimeoutError('worker expired') from None
                            require(proc.returncode == 0 and len(reply) == 32)
                            if late == 'revision':
                                self.revision += 1
                            if late == 'model':
                                self.provider['digest'] = digest(b'other')
                            self.check_provider()
                            tls.sendall(reply)
                        finally:
                            if proc.poll() is None:
                                proc.kill()
                                proc.wait(timeout=1)
            except Exception as err:
                failures.append(err)

        thread = threading.Thread(target=handle)
        thread.start()
        try:
            with client.wrap_socket(right, server_hostname='pc') as tls:
                require(digest(tls.getpeercert(binary_form=True)) == self.confirmed[1])
                self.version = tls.version()
                with tls.makefile('rb') as stream:
                    require(stream.read(33) == b'R' + self.review[2])
                    with self.state:
                        self.check_provider()
                        require(not self.spent)
                        self.spent = True
                        tls.sendall(len(data).to_bytes(4, 'big') + data)
                        self.sent += len(data)
                    reply = stream.read(32)
                self.check_provider()
                require(len(reply) == 32 and reply == self.review[-1])
                return reply
        finally:
            thread.join(6)
            require(not thread.is_alive())
            if failures:
                raise failures[0]


if __name__ == '__main__':
    worker()
