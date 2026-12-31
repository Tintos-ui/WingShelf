"""Synthetic lab only. Never use production keys, prompts, files or models."""
from concurrent.futures import ThreadPoolExecutor
from threading import Barrier
import ssl
import unittest
from private_transfer import Pair, SAMPLE, digest


class Lab(unittest.TestCase):
    def setUp(self):
        self.pair = Pair()
        self.addCleanup(self.pair.close)
        self.pair.confirm(self.pair.identities())

    def test_missing_or_swapped_confirmation(self):
        p = Pair()
        self.addCleanup(p.close)
        with self.assertRaises(PermissionError):
            p.run()
        with self.assertRaises(PermissionError):
            p.confirm(p.identities()[::-1])
        p.confirm(p.identities())
        with self.assertRaises(PermissionError):
            p.confirm(p.identities())
        self.assertEqual(p.sent, 0)

    def test_expired_or_replaced(self):
        p = self.pair
        from pathlib import Path
        root = Path(p.tmp.name)
        (root/'pc.crt').write_bytes((root/'other.crt').read_bytes())
        with self.assertRaises(PermissionError):
            p.run()
        self.assertEqual(p.sent, 0)
        p.deadline = 0
        with self.assertRaises(PermissionError):
            p.confirm(p.identities())

    def test_expired_before_dispatch(self):
        self.pair.deadline = 0
        with self.assertRaises(PermissionError):
            self.pair.run()
        self.assertEqual(self.pair.sent, 0)

    def test_reviewed_bytes(self):
        p = self.pair
        self.assertEqual(p.run(), digest(SAMPLE))
        self.assertEqual(p.sent, len(SAMPLE))
        self.assertEqual(p.version, 'TLSv1.3')
        self.assertTrue(p.worker_denied_network)
        with self.assertRaises(PermissionError):
            p.run()

    def test_wrong_endpoint_or_client(self):
        for role in ('phone', 'pc'):
            with self.subTest(role=role):
                p = self.pair
                with self.assertRaises((ssl.SSLError, ConnectionError)):
                    p.run(impostor=role)
                self.assertEqual(p.sent, 0)

    def test_preflight(self):
        for change in ('revoked', 'cloud', 'remote', 'unknown', 'wrong_revision',
                       'modified', 'empty', 'oversize', 'no_isolation'):
            with self.subTest(change=change):
                p = self.pair
                with self.assertRaises(PermissionError):
                    p.run(fault=change)
                self.assertEqual(p.sent, 0)

    def test_concurrent_send(self):
        p = self.pair
        start = Barrier(2, timeout=3)

        def attempt():
            start.wait()
            try:
                return p.run()
            except PermissionError:
                return None

        with ThreadPoolExecutor(max_workers=2) as pool:
            replies = list(pool.map(lambda _: attempt(), range(2)))
        self.assertCountEqual(replies, [digest(SAMPLE), None])
        self.assertEqual(p.sent, len(SAMPLE))

    def test_revocation_sticks(self):
        p = self.pair
        p.revoke()
        with self.assertRaises(PermissionError):
            p.run()
        self.assertEqual(p.sent, 0)

    def test_revoke_running_worker(self):
        p = self.pair
        with ThreadPoolExecutor(max_workers=1) as pool:
            future = pool.submit(p.run, late='external')
            self.assertTrue(p.inference.wait(timeout=3))
            p.revoke()
            with self.assertRaises(PermissionError):
                future.result(timeout=2)
        self.assertIsNotNone(p.worker.poll())
        self.assertTrue(p.spent)

    def test_provider_identity(self):
        for change in ('cloud_enabled', 'remote_host', 'unknown_digest', 'no_vision'):
            with self.subTest(change=change):
                p = self.pair
                saved = p.provider.copy()
                p.provider.update({'cloud_enabled': {'cloud_disabled': False},
                                   'remote_host': {'remote_host': ''},
                                   'unknown_digest': {'digest': b''},
                                   'no_vision': {'vision': False}}[change])
                with self.assertRaises(PermissionError):
                    p.run()
                self.assertEqual(p.sent, 0)
                p.provider = saved

    def test_inflight(self):
        for change in ('cancel', 'expire', 'revoke', 'revision', 'model'):
            with self.subTest(change=change):
                p = Pair()
                p.confirm(p.identities())
                try:
                    with self.assertRaises((PermissionError, TimeoutError)):
                        p.run(late=change)
                    self.assertEqual(p.sent, len(SAMPLE))
                    self.assertIsNotNone(p.worker.poll())
                    self.assertTrue(p.spent)
                finally:
                    p.close()


if __name__ == '__main__':
    unittest.main()
