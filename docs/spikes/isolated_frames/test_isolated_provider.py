"""Synthetic-only end-to-end review. No model, LAN service, or user media."""
from dataclasses import replace
import hashlib
from threading import Event
import unittest
from unittest.mock import patch

from broker import Lab, Scope, fixture
from isolated_provider import Probe
from tagger import Tagger


class IsolatedProvider(unittest.TestCase):
    def setUp(self):
        self.lab = Lab()
        self.addCleanup(self.lab.close)
        self.scope = Scope("neutral", "A", 1)
        self.grant = None
        self.probe = Probe(self.lab)
        self.addCleanup(self.probe.close)
        self.tagger = Tagger(self.lab, self.probe.exchange, self.probe.measure,
                             lambda review: review is self.grant)

    def review(self, name="A.png"):
        self.grant = self.tagger.review(self.scope, fixture(name), self.probe.identity)
        return self.grant

    def test_observed_rgb_through_sandbox_and_tls(self):
        for name, color in [("A.png", "#e53842"), ("B.jpg", "#3b54c8")]:
            review = self.review(name)
            count = self.probe.images
            proposal = self.tagger.suggest(review, confirmed=True)
            self.assertEqual(count+1, self.probe.images)
            self.assertEqual(self.lab.version, "TLSv1.3")
            self.assertEqual(proposal.tags, (color,))
            self.assertEqual(proposal.title, "Synthetic pixel measurement")
            self.assertEqual(proposal.description, proposal.frames[0][-1].hex())
            self.assertEqual(proposal.review.source, hashlib.sha256(fixture(name)).hexdigest())
            self.assertEqual(proposal.merge_preview(("Manual",)), ("Manual", color))
            with self.assertRaises(PermissionError):
                self.tagger.suggest(review, confirmed=True)

    def test_no_transmission_after_replacement_or_revocation(self):
        review = self.review()
        self.grant = replace(review, scope=replace(self.scope, library="second"))
        with self.assertRaises(PermissionError):
            self.tagger.suggest(review, confirmed=True)
        review = self.review()
        self.lab.pair.revoke()
        with self.assertRaises(PermissionError):
            self.tagger.suggest(review, confirmed=True)
        self.assertEqual((self.lab.sent, self.probe.images), (0,0))

    def test_worker_loss_fails_before_sending(self):
        review = self.review()
        self.probe.close()
        with self.assertRaises(PermissionError):
            self.tagger.suggest(review, confirmed=True)
        self.assertEqual(self.lab.sent,0)

    def test_no_model_management_or_remote_endpoint(self):
        for path in ("/api/pull","/api/create","https://example.invalid/api/chat","/api/chat?model=x"):
            with self.assertRaises(PermissionError):
                self.probe.exchange(path, {}, self.review().deadline, Event())
        self.assertEqual(self.probe.images,0)

    def test_unmeasured_child_fails_before_sending(self):
        review = self.review()
        with patch.object(self.probe, "measurement", "f"*64), self.assertRaises(PermissionError):
            self.tagger.suggest(review, confirmed=True)
        self.assertEqual(self.lab.sent,0)

    def test_cancel_mid_request_reaps_worker(self):
        review = self.review()
        event = Event()
        original = self.probe.read
        def cancel(size,deadline,stop):
            if self.probe.images:
                event.set()
            return original(size,deadline,stop)
        with patch.object(self.probe,"read",cancel), self.assertRaises(PermissionError):
            self.tagger.suggest(review,confirmed=True,cancel=event)
        self.assertIsNotNone(self.probe.child.poll())
        self.assertEqual(self.probe.images,1)
