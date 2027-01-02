"""No private files, network server, real models, enrollment, or application changes."""
import hashlib
import threading
import ssl
import unittest
from unittest.mock import patch

import broker
from broker import Lab, Scope, fixture


class Frames(unittest.TestCase):
    def setUp(self):
        self.lab = Lab()
        self.addCleanup(self.lab.close)
        self.scope = Scope("example-a", "item-7", 3)

    def test_rgb_and_animation_timestamps(self):
        for name, expected in [
            ("A.png", [(0, (229, 56, 66))]),
            ("B.jpg", [(0, (59, 84, 200))]),
            ("loop.webp", [(0, (0, 128, 0)), (280, (0, 0, 255)), (760, (255, 0, 0))])
        ]:
            data = fixture(name)
            receipt = self.lab.send(self.lab.approve(self.scope, data), self.scope, data)
            self.assertEqual(receipt.source, hashlib.sha256(data).digest())
            self.assertEqual(receipt.scope, self.scope)
            self.assertEqual(len(receipt.frames), len(expected))
            for (ms, width, height, rgb_sha), (time_ms, color) in zip(receipt.frames, expected):
                self.assertEqual((ms, width, height), (time_ms, 128, 96))
                self.assertEqual(rgb_sha, hashlib.sha256(bytes(color) * (128 * 96)).digest())
        self.assertEqual(self.lab.version, "TLSv1.3")

    def test_bound_to_exact_scope_and_bytes(self):
        data = fixture("A.png")
        for scope, body in [(Scope("example-b", "item-7", 3), data),
                            (Scope("example-a", "item-8", 3), data),
                            (Scope("example-a", "item-7", 4), data),
                            (self.scope, fixture("B.jpg"))]:
            grant = self.lab.approve(self.scope, data)
            with self.assertRaises(PermissionError):
                self.lab.send(grant, scope, body)
        for invalid in (b"", data + b"x", bytearray(data), bytes(65537)):
            with self.assertRaises(PermissionError):
                self.lab.approve(self.scope, invalid)
        self.assertEqual(self.lab.sent, 0)

    def test_peer_expiry_and_replay(self):
        data = fixture("A.png")
        grant = self.lab.approve(self.scope, data)
        with patch.object(broker, "monotonic", return_value=float("inf")):
            with self.assertRaises(PermissionError):
                self.lab.send(grant, self.scope, data)
        grant = self.lab.approve(self.scope, data)
        self.lab.send(grant, self.scope, data)
        with self.assertRaises(PermissionError):
            self.lab.send(grant, self.scope, data)
        grant = self.lab.approve(self.scope, data)
        self.lab.pair.revoke()
        with self.assertRaises(PermissionError):
            self.lab.send(grant, self.scope, data)
        self.assertEqual(self.lab.sent, len(data))

    def test_wrong_worker_fails_before_transfer(self):
        data = fixture("A.png")
        grant = self.lab.approve(self.scope, data)
        with patch.object(broker.Path, "read_bytes", return_value=b"unreviewed"):
            with self.assertRaises(PermissionError):
                self.lab.send(grant, self.scope, data)
        self.assertEqual(self.lab.sent, 0)

    def test_wrong_tls_peer_never_receives_payload(self):
        data = fixture("B.jpg")
        real = self.lab.pair.context
        for role in ["phone", "pc"]:
            grant = self.lab.approve(self.scope, data)
            with patch.object(self.lab.pair, "context", lambda peer, _: real(peer, role)):
                with self.assertRaises((ssl.SSLError, PermissionError)):
                    self.lab.send(grant, self.scope, data)
        self.assertEqual(self.lab.sent, 0)

    def test_timeout_reaps_worker_and_recovers(self):
        data = fixture("A.png")
        grant = self.lab.approve(self.scope, data)
        processes = []

        def deadline(worker):
            processes.append(worker)
            raise TimeoutError("injected decode timeout")

        with patch.object(broker, "collect", deadline):
            with self.assertRaises(TimeoutError):
                self.lab.send(grant, self.scope, data)
        self.assertIsNotNone(processes[0].returncode)
        self.assertIsNone(self.lab.worker)
        self.lab.send(self.lab.approve(self.scope, data), self.scope, data)

    def test_cancel_during_work_and_no_double_dispatch(self):
        data = fixture("loop.webp")
        grant = self.lab.approve(self.scope, data)
        outcome = []
        gate = threading.Event()
        waiting = threading.Event()
        original = broker.collect

        def pause(worker):
            waiting.set()
            if not gate.wait(3):
                raise TimeoutError()
            return original(worker)

        def invoke():
            try:
                self.lab.send(grant, self.scope, data)
            except PermissionError:
                outcome.append("cancelled")

        with patch.object(broker, "collect", pause):
            thread = threading.Thread(target=invoke)
            thread.start()
            try:
                self.assertTrue(waiting.wait(5))
                with self.assertRaises(PermissionError):
                    self.lab.send(grant, self.scope, data)
                self.lab.cancel(grant)
            finally:
                gate.set()
                thread.join(5)
        self.assertFalse(thread.is_alive())
        self.assertEqual(outcome, ["cancelled"])
        self.assertEqual(self.lab.sent, len(data))
        self.assertIsNone(self.lab.active)
        self.lab.send(self.lab.approve(self.scope, data), self.scope, data)


if __name__ == "__main__":
    unittest.main()
