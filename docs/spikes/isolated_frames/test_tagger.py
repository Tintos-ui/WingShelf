"""No HTTP listener, inference, real paths, model discovery or metadata writes."""
import base64
from dataclasses import replace
import json
from threading import Event
import unittest
from unittest.mock import patch

from broker import Lab, Scope, fixture
from tagger import Model, Tagger

MODEL = Model("studio/vision:tiny", "a"*64, "b"*64)
SCOPE = Scope("fixture", "item", 1)


class Fake:
    """Canned contract responses. This is not a visual classifier."""
    def __init__(self):
        self.calls = []
        self.replies = {
            "/api/status": {"cloud": {"disabled": True}},
            "/api/tags": {"models": [{"name": MODEL.name, "model": MODEL.name, "digest": MODEL.digest}]},
            "/api/show": {"capabilities": ["vision", "completion"]},
            "/api/chat": {"model": MODEL.name, "done": True, "done_reason": "stop",
                          "message": {"role": "assistant", "content": json.dumps({
                              "tags": ["Color", "Red"], "title": "Study", "description": "Color study."})}}
        }
        self.after = lambda: None

    def __call__(self, path, body, deadline, cancel):
        self.calls.append((path, body))
        if path == "/api/chat":
            self.after()
        response = self.replies[path]
        return response if isinstance(response, bytes) else json.dumps(response).encode()


class Adapter(unittest.TestCase):
    def setUp(self):
        self.lab = Lab()
        self.addCleanup(self.lab.close)
        self.fake = Fake()
        self.current = SCOPE
        self.runtime = MODEL.runtime
        self.runner = Tagger(self.lab, self.fake, lambda model: self.runtime,
                             lambda request: request.scope == self.current)
        self.data = fixture("A.png")

    def start(self):
        return self.runner.review(SCOPE, self.data, MODEL)

    def test_real_decoded_bytes_and_review_only(self):
        for key in ("A.png", "B.jpg"):
            self.data = fixture(key)
            review = self.start()
            self.assertNotIn("/api/chat", [path for path, _ in self.fake.calls])
            proposal = self.runner.suggest(review, confirmed=True)
            request, = [body for path, body in self.fake.calls if path == "/api/chat"]
            self.assertEqual(request["model"], MODEL.name)
            self.assertFalse(request["stream"])
            image, = request["messages"][0]["images"]
            self.assertEqual(base64.b64decode(image, validate=True), self.data)
            self.assertNotIn(SCOPE.library, json.dumps(request))
            self.assertEqual(proposal.review.model, MODEL)
            self.assertEqual(proposal.review.scope, SCOPE)
            self.assertEqual(proposal.frames[0][:3], (0, 128, 96))
            self.assertEqual(proposal.tags, ("Color", "Red"))
            original = ("Manual", "color")
            self.assertEqual(proposal.merge_preview(original), ("Manual", "color", "Red"))
            self.assertEqual(original, ("Manual", "color"))
            with self.assertRaises(PermissionError):
                self.runner.suggest(review, confirmed=True)
            self.fake.calls.clear()

    def test_no_consent_changed_review_and_unreviewed_input(self):
        with self.assertRaises(PermissionError):
            self.runner.suggest(self.start())
        with self.assertRaises(PermissionError):
            self.runner.suggest(replace(self.start(), model=replace(MODEL, name="other")), confirmed=True)
        for data in (self.data+b"x", fixture("loop.webp")):
            with self.assertRaises(PermissionError):
                self.runner.review(SCOPE, data, MODEL)
        self.assertFalse(self.fake.calls)

    def test_reject_unproven_runtime_and_wrong_scope(self):
        review = self.start()
        self.current = replace(SCOPE, library="foreign")
        with self.assertRaises(PermissionError):
            self.runner.suggest(review, confirmed=True)
        self.current = SCOPE
        self.runtime = None
        with self.assertRaises(PermissionError):
            self.runner.suggest(self.start(), confirmed=True)
        self.assertFalse(self.fake.calls)

    def test_expiry_before_dispatch_reentry_and_recovery(self):
        stale = self.start()
        with patch("tagger.monotonic", return_value=stale.deadline), self.assertRaises(PermissionError):
            self.runner.suggest(stale, confirmed=True)
        self.assertFalse(self.fake.calls)
        self.assertEqual(self.lab.sent, 0)
        def check_busy():
            with self.assertRaises(PermissionError):
                self.start()
            with self.assertRaises(PermissionError):
                self.runner.suggest(stale, confirmed=True)
        self.fake.after = check_busy
        self.assertEqual(self.runner.suggest(self.start(), confirmed=True).review.scope, SCOPE)
        self.assertEqual(self.runner.suggest(self.start(), confirmed=True).review.scope, SCOPE)

    def test_stop_before_visual_dispatch(self):
        model = self.fake.replies["/api/tags"]["models"][0]
        for path, value in [
            ("/api/status", {"cloud": {"disabled": False}}),
            ("/api/status", {}),
            ("/api/tags", {"models": [model, model]}),
            ("/api/tags", {"models": [dict(model, digest="c"*64)]}),
            ("/api/tags", {"models": [dict(model, remote_host="hidden")]}),
            ("/api/show", {"capabilities": ["completion"]}),
            ("/api/show", {"capabilities": ["completion", "vision"], "remote_model": "wrapped"}),
        ]:
            with self.subTest(path=path), patch.dict(self.fake.replies, {path: value}):
                with self.assertRaises(PermissionError):
                    self.runner.suggest(self.start(), confirmed=True)
        self.assertNotIn("/api/chat", [p for p, _ in self.fake.calls])

    def test_cancel_revoke_timeout_and_model_swap_discard_results(self):
        for action in ("cancel", "timeout", "model", "runtime", "policy", "revision", "revoke"):
            with self.subTest(action=action):
                stop = Event()
                now = [1]
                def invalidate():
                    if action == "cancel": stop.set()
                    if action == "revoke": self.lab.pair.revoke()
                    if action == "timeout": now[0] = 100
                    if action == "model": self.fake.replies["/api/tags"]["models"][0]["digest"] = "f"*64
                    if action == "runtime": self.runtime = "d"*64
                    if action == "policy": self.fake.replies["/api/status"]["cloud"]["disabled"] = False
                    if action == "revision": self.current = replace(SCOPE, revision=2)
                self.fake.after = invalidate
                with patch("tagger.monotonic", side_effect=lambda: now[0]), self.assertRaises(PermissionError):
                    self.runner.suggest(self.start(), confirmed=True, cancel=stop)
                self.assertEqual(sum(p == "/api/chat" for p, _ in self.fake.calls), 1)
                self.current = SCOPE
                self.runtime = MODEL.runtime
                self.fake.calls.clear()
                self.fake.replies["/api/tags"]["models"][0]["digest"] = MODEL.digest
                self.fake.replies["/api/status"]["cloud"]["disabled"] = True

    def test_untrusted_output(self):
        good = self.fake.replies["/api/chat"]
        for bad in [b"{" , b"x"*65537, dict(good, done=False), dict(good, done_reason="length"),
                    dict(good, model="other"), dict(good, error="error"),
                    *[dict(good, message=dict(good["message"], content=body)) for body in [
                        '{"tags":[],"tags":["one"],"title":"","description":""}',
                        '{"tags":[],"title":"","description":"","command":"write"}',
                        json.dumps(dict(tags=["hidden\u202e"], title="", description="")),
                        json.dumps(dict(tags=["tag"]*13, title="", description=""))]]]:
            with patch.dict(self.fake.replies, {"/api/chat": bad}), self.assertRaises(PermissionError):
                self.runner.suggest(self.start(), confirmed=True)
