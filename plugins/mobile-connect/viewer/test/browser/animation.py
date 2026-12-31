"""Run on a secure intercepted origin. All originals are generated in memory."""
from io import BytesIO
from os import getenv
from pathlib import Path
from urllib.parse import urlsplit
from PIL import Image, ImageDraw
from playwright.sync_api import sync_playwright, expect

public = Path(__file__).resolve().parents[2] / "public"
ids = ["ONE", "TWO", "CONTROL"]
origin = "https://offline-" + "a" * 24 + ".eagle.invalid"


def rectangle(i):
    image = Image.new("RGBA", (90, 90))
    ImageDraw.Draw(image).rectangle((12*i, 10, 12*i+24, 55), fill=("red", "green", "blue", "yellow")[i])
    return image


def scene(key, i):
    j = (i + (2 if key == "TWO" else 0)) % 8
    image = Image.new("RGB", (90, 90), "#c72a0e")
    rect = (0, 8*j, 89, 8*j+18) if key == "CONTROL" else (8*j, 0, 8*j+18, 89)
    ImageDraw.Draw(image).rectangle(rect, fill="#480a05")
    return image


def exercise(browser, motion):
    items, media = [], {}
    for n, key in enumerate(ids):
        frames = [scene(key, i) for i in range(8)] if motion else [rectangle(i) for i in range(4)]
        ext = "gif" if motion and key == "ONE" else "webp"
        buf = BytesIO()
        frames[0].save(buf, ext.upper(), save_all=motion or key != "CONTROL", append_images=frames[1:],
                       lossless=key != "TWO", duration=100 if motion else [70, 180, 90, 250], loop=0)
        media[key] = (buf.getvalue(), "image/" + ext)
        items.append(dict(id=key, name=key, ext=ext, annotation="", url="", tags=[], folders=[],
                          width=90, height=90, size=buf.tell(), rating=0, importedAt=n+1))
    snapshot = dict(localLibrary=True, folders=[], savedTags=[], items=items)
    state = dict(ready=True, online=False, standalone=True, offlineIndexReady=True, libraryKey="a"*24,
                 libraryName="Sample", editing=True, ids=ids, libraryInsights=True, edits={},
                 editRevision=1, folders={}, metadataVersion="sample")
    errors = []

    def serve(route):
        url = route.request.url
        assert url.startswith(origin + "/") and route.request.method == "GET"
        path = urlsplit(url).path
        if path == "/__eagle_mobile/status":
            return route.fulfill(json=state)
        if path == "/api/offline/snapshot":
            return route.fulfill(json=snapshot)
        if path.startswith("/__eagle_mobile/"):
            return route.fulfill(json={})
        if path.startswith(("/api/thumb/", "/api/poster/", "/api/media/")):
            data, kind = media[path.split("/")[-1]]
            return route.fulfill(body=data, headers={"Content-Length": str(len(data))}, content_type=kind)
        target = (public / (path[1:] or "index.html")).resolve()
        assert target.is_relative_to(public)
        return route.fulfill(path=target) if target.is_file() else route.fulfill(status=404)

    page = browser.new_page(viewport={"width": 411, "height": 891}, has_touch=True)
    page.set_default_timeout(5000)
    page.on("pageerror", lambda e: errors.append(e))
    page.route("**/*", serve)
    page.goto(origin + "/?native=1")
    page.locator("#gallery .tile-hit").first.wait_for()
    if motion:
        for control in ["open-sidebar", "open-organization", "insights-close", "gallery-menu-open", "edit-gallery"]:
            page.tap("#"+control)
        page.tap("#gallery [data-item-id=ONE] .tile-hit")
        for control in ["selection-more", "shortlist-open", "motion-scan", "reference-review"]:
            page.tap("#"+control)
        expect(page.locator("#shortlist-right strong")).to_have_text("TWO")
        expect(page.locator("#shortlist-next")).to_be_disabled()
        expect(page.locator("#shortlist-count")).to_contain_text("8/8")
        page.tap("#shortlist-pick-right")
        page.tap("#shortlist-apply")
        expect(page.locator("#gallery .tile-hit")).to_have_count(1)
        expect(page.locator("#gallery [data-item-id=TWO]")).to_be_visible()
    else:
        for key in ids:
            page.tap(f"#gallery [data-item-id={key}] .tile-hit")
            if key == "CONTROL":
                expect(page.locator("#media img[data-original=true]")).to_be_visible()
                expect(page.locator("#gif-controls")).to_be_hidden()
            else:
                page.wait_for_selector("#animation-frame")
                for i in [2, 0, 3, 1]:
                    page.eval_on_selector("#animation-frame", """(el,i)=>{
                        el.value=i; el.dispatchEvent(new Event('input'))
                    }""", i)
                    page.wait_for_function("""i=>document.querySelector('#media canvas')
                        .getContext('2d').getImageData(i*12,20,1,1).data[3]===255 &&
                        document.querySelector('#media canvas').getContext('2d')
                        .getImageData(i*12+24,20,1,1).data[3]===255""", arg=i)
                    actual = bytes(page.eval_on_selector("#media canvas",
                        "el=>Array.from(el.getContext('2d').getImageData(0,0,90,90).data)"))
                    expected = rectangle(i).tobytes()
                    assert actual[3::4] == expected[3::4]
                    if key == "ONE":
                        assert actual == expected
                    expect(page.locator("#gif-frame")).to_have_text(str(i+1)+"/4")
                page.tap("#gif-next")
                expect(page.locator("#gif-frame")).to_have_text("3/4")
            page.tap("#close-detail")
            expect(page.locator("#detail")).to_be_hidden()
    assert not errors, errors
    page.close()


if __name__ == "__main__":
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=getenv("CHROMIUM_PATH"))
        exercise(browser, False)
        exercise(browser, True)
        print("WebP controls and GIF to WebP comparison passed", browser.version)
        browser.close()
