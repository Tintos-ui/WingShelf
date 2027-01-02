"""Blind held-out synthetic motion tests. Never infer subject identity."""
from io import BytesIO
import unittest
from PIL import Image,ImageDraw
from broker import fixture
from motion import train,predict

def frames(n):
    with Image.open(BytesIO(fixture(f"neutral-{n}.gif"))) as image:
        result = []
        for i in range(5):
            image.seek(i)
            result.append(image.convert("RGB").tobytes())
        return result

class Motion(unittest.TestCase):
    def test_held_out_robot_and_refusal(self):
        estimator = train()
        a,b = frames(0),frames(1)
        self.assertEqual(a[0],b[0])
        self.assertEqual(predict(estimator,a),"toward lower right")
        self.assertEqual(predict(estimator,b),"toward upper left")
        self.assertEqual(predict(estimator,a[:1]+a[:0:-1]),"toward upper left")
        for bad in (a[:1], [a[0]]*5, [a[0],a[1],a[3],a[2],a[1]], [bytes(160*112*3)]*5):
            self.assertIsNone(predict(estimator,bad))

    def test_neutral_shifted_trajectories(self):
        estimator=train()
        for offset in range(10):
            seq=[]
            for i in range(5):
                im=Image.new("RGB",(160,112),"#334455")
                x,y=25+i*14+offset,20+i*8+offset
                ImageDraw.Draw(im).ellipse((x,y,x+22,y+14),fill="#fda52b")
                seq.append(im.tobytes())
            self.assertEqual(predict(estimator,seq),"toward lower right")
            self.assertEqual(predict(estimator,seq[::-1]),"toward upper left")

    def test_reviewed_tags_through_isolation(self):
        from broker import Lab,Scope
        from isolated_provider import Probe
        from tagger import Tagger
        lab=Lab()
        self.addCleanup(lab.close)
        probe=Probe(lab,motion=True)
        self.addCleanup(probe.close)
        tagger=Tagger(lab,probe.exchange,probe.measure,lambda review:review is current)
        for n,tag in enumerate(["toward lower right","toward upper left"]):
            current=tagger.review(Scope("neutral","A",1),fixture(f"neutral-{n}.gif"),
                                  probe.identity,preset="short-action-en")
            proposal=tagger.suggest(current,confirmed=True)
            self.assertEqual(proposal.merge_preview(("Manual",)),("Manual",tag))
            self.assertEqual(len(proposal.frames),5)
            self.assertEqual(lab.version,"TLSv1.3")
        self.assertEqual(probe.images,10)
