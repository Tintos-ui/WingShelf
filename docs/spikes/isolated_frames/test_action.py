import base64
from hashlib import sha256
from io import BytesIO
from PIL import Image
import test_isolated_provider
from tagger import action_payload
from broker import fixture
import unittest


class ShortAction(unittest.TestCase):
    setUp = test_isolated_provider.IsolatedProvider.setUp

    def test_same_poster_and_reversed_sequence(self):
        receipts = []
        for n in (0,1):
            data = fixture(f"neutral-{n}.gif")
            with self.assertRaises(PermissionError):
                self.tagger.review(self.scope, data, self.probe.identity)
            self.grant = self.tagger.review(self.scope, data, self.probe.identity, preset="short-action-en")
            suggestion = self.tagger.suggest(self.grant,confirmed=True)
            self.assertEqual(suggestion.review.preset,"short-action-en")
            self.assertEqual([f[0] for f in suggestion.frames],[0,720,1440,2160,2880])
            frames = [f[-1] for f in suggestion.frames]
            receipts.append(frames)
            self.assertEqual(suggestion.description,sha256(b"".join(frames)).hexdigest())
            self.assertFalse(suggestion.tags)
        self.assertEqual(receipts[0][0],receipts[1][0])
        self.assertEqual(receipts[0][1:],receipts[1][:0:-1])
        self.assertNotEqual(receipts[0],receipts[1])
        self.assertEqual(self.probe.images,10)

    def test_poster_alone_cannot_describe_an_action(self):
        with self.assertRaises(PermissionError):
            self.tagger.review(self.scope,fixture("A.png"),self.probe.identity,preset="short-action-en")
        self.assertEqual((self.lab.sent,self.probe.images),(0,0))

    def test_timeline_binding(self):
        data=fixture("neutral-0.gif")
        receipt=self.lab.send(self.lab.approve(self.scope,data),self.scope,data)
        with self.assertRaises(PermissionError):
            action_payload(data,receipt.frames[::-1])
        with self.assertRaises(PermissionError):
            action_payload(data,receipt.frames[:1])
        with self.assertRaises(PermissionError):
            action_payload(fixture("neutral-1.gif"),receipt.frames)
        images,prompt=action_payload(data,receipt.frames)
        self.assertIn("3–5",prompt)
        self.assertIn("2880",prompt)
        self.assertEqual(len(images),5)
        for encoded, frame in zip(images,receipt.frames):
            with Image.open(BytesIO(base64.b64decode(encoded))) as img:
                self.assertEqual(img.info,{})
                self.assertEqual(sha256(img.tobytes()).digest(),frame[-1])
