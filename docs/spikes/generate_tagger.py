"""Regenerate three tiny, metadata-free fixtures as base64. Other inputs are built-in diagnostics."""
from PIL import Image
from io import BytesIO
import base64
from pathlib import Path
here=Path("apps/mobile-viewer/app/src/debug/assets/tagger")
for name,fmt,color in [('A.png','PNG','#e53842'), ('B.jpg','JPEG','#3b54c8'), ('loop.webp','WEBP','green')]:
    buf=BytesIO()
    other={}
    if fmt=='WEBP':
        other=dict(save_all=True,append_images=[Image.new('RGB',(128,96),c) for c in ('blue','red')],duration=[280,480,300],loop=0,lossless=True)
    Image.new('RGB',(128,96),color).save(buf,fmt,**other)
    (here/(name+'.b64')).write_bytes(base64.b64encode(buf.getvalue())+b'\n')
