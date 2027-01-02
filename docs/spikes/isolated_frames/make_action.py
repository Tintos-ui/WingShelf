"""Generate a fictional robot study in two otherwise identical scenes."""
from PIL import Image, ImageDraw
from pathlib import Path
from hashlib import sha256
from io import BytesIO
import base64


def scene(x, y):
    im = Image.new('RGB',(160,112),'#f3f5fa')
    d = ImageDraw.Draw(im)
    ink = '#253754'
    d.rectangle((0,97,160,112),fill='#c2cfe5')
    # Robot and an open box.
    for left in (17,39):
        d.rectangle((left,74,left+10,96),fill=ink)
    d.rounded_rectangle((9,49,54,80),6,fill='#299297',outline=ink,width=2)
    d.line([(31,22),(31,10)],fill=ink,width=3)
    d.ellipse((27,5,35,13),fill='#299297',outline=ink)
    d.rounded_rectangle((6,20,57,48),7,fill=ink)
    for left in (19,39):
        d.ellipse((left,30,left+6,36),fill='white')
    d.rectangle((101,57,149,96),fill='#b3c4ea',outline=ink,width=2)
    d.rectangle((101,57,149,64),fill=ink)
    d.line([(54,55),(65,34),(x,y-8)],fill=ink,width=4)
    d.rectangle((x-14,y-8,x+14,y+8),fill='#ffac22',outline=ink)
    d.line([(x-14,y-8),(x,y+1),(x+14,y-8)],fill=ink,width=1)
    if y>64:
        d.rectangle((102,71,148,95),fill='#708ac8')
    return im


if __name__=='__main__':
    for n,points in enumerate(([(80,50),(97,32),(124,39),(124,66)],
                               [(124,66),(124,39),(97,32),(80,50)])):
        frames=[scene(101,22),*(scene(x,y) for x,y in points)]
        out=BytesIO()
        frames[0].save(out,format='GIF',save_all=True,append_images=frames[1:],duration=720,loop=0,disposal=2)
        data=out.getvalue()
        Path(f'neutral-{n}.b64').write_bytes(base64.b64encode(data)+b'\n')
        print(n,sha256(data).hexdigest(),len(data))
