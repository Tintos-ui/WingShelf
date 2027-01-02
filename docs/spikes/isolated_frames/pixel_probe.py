"""Fixed pixel measurement for the isolated_frames experiment, never a model."""
import base64
from hashlib import sha256
from io import BytesIO
import json
import os
import sys
from PIL import Image

# This script is concatenated after the pinned worker definitions by the test host.
# No arbitrary source, executable, paths or commands come from a client.
identity = "test/marker-motion:1" if motion_mode else "test/pixel-probe:1"
runtime = motion_digest if motion_mode else sha256(b"rgb-probe-v1").hexdigest()
isolate()
model = train() if motion_mode else None
os.write(1, b"R")
stream = sys.stdin.buffer
while True:
    header = stream.read(4)
    if not header:
        os._exit(0)
    length = int.from_bytes(header, "big")
    require(len(header)==4 and 0 < length <= 98304)
    path, body = json.loads(stream.read(length))
    if path == "/api/status":
        result = {"cloud":{"disabled":True}}
    elif path == "/api/tags":
        result = {"models":[{"name":identity, "model":identity, "digest":runtime}]}
    elif path == "/api/show":
        require(body == {"model":identity})
        result = {"capabilities":["vision", "completion"]}
    else:
        require(path == "/api/chat" and body["model"] == identity and body["stream"] is False)
        message, = body["messages"]
        require(len(message["images"]) in (1,5))
        digests = []
        samples = []
        for encoded in message["images"]:
            with Image.open(BytesIO(base64.b64decode(encoded,validate=True)),formats=("PNG","JPEG")) as image:
                require(image.size==((128,96) if len(message["images"])==1 else (160,112)))
                with image.convert("RGB") as rgb:
                    pixels = rgb.tobytes()
                    samples.append(pixels)
                    digests.append(sha256(pixels).digest())
        # Derive both fields from decoded pixels only. No filename or sample lookup.
        content = {"title":"Synthetic pixel measurement", "tags":["#"+pixels[:3].hex()],
                   "description":sha256(pixels).hexdigest()}
        if len(digests)>1:
            content.update(tags=[],description=sha256(b"".join(digests)).hexdigest())
        if motion_mode:
            direction = predict(model,samples)
            content = {"title":"Marker motion", "tags":[direction] if direction else [], "description":""}
        result = {"model":identity,"done":True,"done_reason":"stop",
                  "message":{"role":"assistant","content":json.dumps(content)}}
    raw=json.dumps(result).encode()
    require(len(raw)<1024)
    require(os.write(1,len(raw).to_bytes(4,"big")+raw)==len(raw)+4)
