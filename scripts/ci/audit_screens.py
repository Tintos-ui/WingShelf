"""Verify browser pixels and emulator captures independently of runner verdicts."""
import json
from PIL import Image, ImageChops

REFERENCE = "fdc8e28714ea7e05ea3a59a0b59eadba439757af"
VIEWS = {"portrait": (390, 840), "compact": (360, 640), "landscape": (800, 390)}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def screenshot(path):
    with Image.open(path) as pic:
        require(pic.format == "PNG" and min(pic.size) >= 300 and max(pic.size) <= 4096,
                f"Invalid screenshot {path.name}")
        rgb = pic.convert("RGB")
        require(sum(x > 0 for x in rgb.convert("L").histogram()) >= 16, f"Blank screenshot {path.name}")
        return rgb


def verify_media(pic, detail, *, coast_feed=False):
    # DOM readiness may precede the frame shown by the WebView compositor.
    # The demo mountain has a blue sky, the other gallery tiles include tan.
    colors = pic.resize((96, 160), Image.Resampling.NEAREST).getcolors(96 * 160)

    def area(target):
        return sum(n for n, rgb in colors if all(abs(a - b) <= 10 for a, b in zip(rgb, target)))

    sky = area((88, 124, 146))
    coast = area((214, 167, 123))
    if coast_feed:
        require(coast > 240 and sky < 80 and area((232, 206, 169)) > 20,
                "Missing rendered Coast image in offline feed")
        return
    require(sky > 240 and (coast < 80 if detail else coast > 120),
            "Captured a loading screen or the wrong media view")


def compare(folder, prefix, size, record, control=False):
    first, second = ("normal", "shifted") if control else ("reference", "candidate")
    a, b = [screenshot(folder / f"{prefix}-{k}.png") for k in (first, second)]
    diff = screenshot(folder / f"{prefix}-diff.png")
    require(a.size == b.size == diff.size == size, f"Wrong dimensions {prefix}")
    # Recount by pixel, without using the test runner's mask or its match flag.
    delta = ImageChops.difference(a, b)
    mask = bytes(255 if max(pixel) > 12 else 0 for pixel in delta.getdata())
    changed, pixels = mask.count(255), len(mask)
    expected = a.convert("L").convert("RGB")
    expected.paste((255, 0, 255), mask=Image.frombytes("L", size, mask))
    require(expected.tobytes() == diff.tobytes(), f"Invalid difference image {prefix}")
    match = changed * 1000 <= pixels
    require(match != control and record == dict(changed=changed, pixels=pixels, match=match),
            f"Visual result mismatch {prefix}")
    return changed


def audit_browser(folder, sha, expected):
    data = json.loads((folder / "browser.json").read_text())
    require(data["schema"] == 1 and data["commit"] == sha and data["status"] == "passed"
            and data["baseline"] == REFERENCE and data["browser"]
            and data["channelTolerance"] == 12 and data["maxChangedFraction"] == .001,
            "Browser result, commit, threshold or baseline mismatch")
    checks = data["checks"]
    require(sorted(c["id"] for c in checks) == sorted(expected), "Wrong browser scenario set")
    changes = {}
    for case in checks:
        key = case["id"]
        require(case["status"] == "passed" and json.loads((folder / f"{key}-trace.json").read_text()),
                f"Missing browser trace or failure in {key}")
        if key in VIEWS:
            for scene in ("gallery", "tags"):
                changes[key + "/" + scene] = compare(folder, f"{key}-{scene}", VIEWS[key],
                                                     case["comparisons"][scene])
        if key == "visual-negative-control":
            compare(folder, key, VIEWS["portrait"], case["comparison"], control=True)
    for name in ("media-MOUNTAIN", "media-MOTION", "media-CLIP", "trash-grid"):
        screenshot(folder / f"{name}.png")
    return changes
