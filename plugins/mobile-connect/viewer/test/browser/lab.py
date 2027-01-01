"""Cloud browser suite for the real viewer + disposable paired Virtual Eagle."""
from contextlib import contextmanager
from io import BytesIO
import json
import os
from pathlib import Path
import re
import subprocess
import tarfile
import time
from urllib.parse import urlsplit

from PIL import Image, ImageChops
from playwright.sync_api import expect, sync_playwright


ROOT = Path(__file__).resolve().parents[5]
VIEWER = Path("plugins/mobile-connect/viewer")
OUT = ROOT / "test-lab-results/browser"
# Only update this commit in a separately reviewed UI baseline change.
BASELINE = "fdc8e28714ea7e05ea3a59a0b59eadba439757af"
VIEWS = {"portrait": (411, 891), "landscape": (891, 411)}
ACTIVE = ["MOUNTAIN", "COAST", "MOTION", "CLIP", "FOREST"]
CHANNEL_TOLERANCE = 12
PIXEL_FRACTION = 0.001


def require(condition, reason):
    if not condition:
        raise AssertionError(reason)


def archive():
    data = subprocess.check_output(
        ["git", "archive", f"{BASELINE}:{VIEWER.as_posix()}/public"], cwd=ROOT
    )
    with tarfile.open(fileobj=BytesIO(data)) as tar:
        assets = {"/" + f.name: tar.extractfile(f).read() for f in tar if f.isfile()}
    require({"/index.html", "/app.js", "/style.css"} <= assets.keys(), "Incomplete reference")
    return assets


@contextmanager
def virtual_eagle():
    service = subprocess.Popen(
        ["node", str(VIEWER / "test/virtual-eagle.mjs"), "--browser"], cwd=ROOT,
        stdout=subprocess.PIPE, text=True,
    )
    try:
        boot = json.loads(service.stdout.readline())
        require(boot["url"] == f"http://127.0.0.1:{boot['port']}", "Expected loopback only")
        yield boot
    finally:
        service.terminate()
        try:
            service.wait(timeout=5)
        except subprocess.TimeoutExpired:
            service.kill()
            service.wait()


def compare(expected, actual, output):
    """Count pixels exceeding channel noise and write a high-contrast diff."""
    with Image.open(expected) as ref, Image.open(actual) as shot:
        require(ref.size == shot.size, "Viewport dimensions changed")
        delta = ImageChops.difference(ref.convert("RGB"), shot.convert("RGB"))
        r, g, b = delta.split()
        mask = ImageChops.lighter(ImageChops.lighter(r, g), b).point(
            lambda x: 255 if x > CHANNEL_TOLERANCE else 0
        )
        changed = mask.histogram()[255]
        total = ref.width * ref.height
        Image.composite(Image.new("RGB", ref.size, "magenta"), ref.convert("L").convert("RGB"),
                        mask).save(output)
        return {"changed": changed, "pixels": total, "match": changed <= total * PIXEL_FRACTION}


class Viewer:
    def __init__(self, browser, server, check, trace, assets=None):
        self.name = check["id"]
        self.trace = trace
        self.assets = assets
        self.origin = server["url"]
        self.errors = []
        self.status = {
            "ready": True, "online": True, "syncing": False, "editing": True,
            "inlineEditing": True, "metadataBusy": False, "ids": ["MOTION", "CLIP"],
            "edits": {}, "editRevision": 0, "libraryKey": "lab", "tagOrganization": True,
        }
        self.organization = {
            "organization": {
                "groups": [{"id": "G", "name": "Scenes", "color": "blue", "tags": ["Nature", "Color"]}],
                "counts": {"Nature": 3, "Color": 1, "Motion": 2}, "recent": ["Motion"],
                "canManage": True, "globalAllowed": True, "batchMerge": True,
                "trashManage": True, "folderManage": True,
            }, "searches": [], "searchRevision":"initial", "favorites": [],
        }
        self.width, self.height = VIEWS.get(self.name, VIEWS["portrait"])
        self.ctx = browser.new_context(
            viewport={"width": self.width, "height": self.height}, device_scale_factor=1,
            locale="en-US", timezone_id="UTC", is_mobile=True, has_touch=True,
            reduced_motion="reduce", color_scheme="dark", service_workers="block",
        )
        self.ctx.add_cookies([{
            "name": "eagle_device", "value": server["token"], "url": self.origin,
            "httpOnly": True, "sameSite": "Strict",
        }])
        self.ctx.route("**/*", self.route)
        self.page = self.ctx.new_page()
        self.page.set_default_timeout(7000)
        self.locate = self.page.locator
        self.page.on("pageerror", lambda e: self.errors.append(e.name))
        self.page.on("response", self.response)

    def route(self, route):
        url = route.request.url
        path = urlsplit(url).path
        if not url.startswith(self.origin + "/"):
            self.errors.append("off-origin request")
            return route.abort()
        if path == "/__eagle_mobile/status":
            return route.fulfill(json=self.status)
        if path == "/__eagle_mobile/organization":
            return route.fulfill(json=self.organization)
        if path == "/__eagle_mobile/tags":
            return route.fulfill(json={"tags": ["Nature", "Motion", "Color", "Long tag for wrapping"]})
        if self.assets is not None and not path.startswith("/api/"):
            name = "/index.html" if path == "/" else path
            if name not in self.assets:
                return route.fulfill(status=404)
            mime = {".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript",
                    ".css": "text/css", ".png": "image/png"}[Path(name).suffix]
            if name == "/index.html":
                # Keep the same server-side security headers for both renderings.
                response = route.fetch()
                return route.fulfill(response=response, body=self.assets[name], content_type=mime)
            return route.fulfill(body=self.assets[name], content_type=mime)
        return route.continue_()

    def response(self, response):
        # Exclude parameters, cookies, headers, raw console logs and request bodies.
        path = urlsplit(response.url).path
        endpoint = re.match(r"^/(?:api/(?:trash/)?|__eagle_mobile/)[a-z-]+(?=/|$)", path)
        self.trace.append({"http": response.status, "path": endpoint[0] if endpoint else "[asset]"})
        if response.status >= 400 and path != "/favicon.ico":
            self.errors.append(f"HTTP {response.status}")

    def step(self, text):
        self.trace.append({"step": text})

    def tap(self, selector):
        self.step("tap " + selector)
        self.locate(selector).tap()

    def start(self):
        self.step("reference" if self.assets else "candidate")
        if self.name in VIEWS or self.name in ("visual-negative-control", "trash"):
            self.page.add_init_script("""localStorage.setItem('eagle-mobile-viewer.preferences.v1',
              JSON.stringify({gifGallery:false,galleryVideo:'static'}))""")
        self.page.goto(self.origin + "/?native=1")
        self.page.evaluate("""() => {
            document.addEventListener('click', e => {
                const href = e.target.closest('a')?.getAttribute('href');
                if (href?.startsWith('eaglemobile://viewer/action')) {
                    e.preventDefault();
                    window.testAction = window.eagleMobileTakeAction();
                }
            });
            window.eagleMobileDeviceOrientation(innerWidth > innerHeight ? 'landscape' : 'portrait');
        }""")
        self.page.evaluate("window.eagleMobileRefreshStatus()")
        self.items(ACTIVE)

    def items(self, ids):
        self.step("gallery " + ",".join(ids))
        self.page.wait_for_function("""ids => JSON.stringify(
            [...document.querySelectorAll('#gallery [data-item-id]')].map(e=>e.dataset.itemId).sort()
            ) === JSON.stringify(ids)""", arg=sorted(ids))

    def reach(self, selector):
        """Check hit-testing, including clipping by scroll containers and sticky overlays."""
        self.step("hit test " + selector)
        node = self.locate(selector)
        node.scroll_into_view_if_needed()
        require(node.evaluate("""e => {
            const b=e.getBoundingClientRect(), x=b.left+b.width/2, y=b.top+b.height/2;
            return b.width>0 && b.height>0 && x>=0 && x<innerWidth && y>=0 && y<innerHeight
                && e.contains(document.elementFromPoint(x,y));
        }"""), "Unreachable control " + selector)

    def screenshot(self, name):
        self.step("capture " + name)
        self.page.evaluate("""async () => {
            await document.fonts.ready;
            await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
        }""")
        path = OUT / (name + ".png")
        self.page.screenshot(path=path, animations="disabled", caret="hide", scale="css")
        with Image.open(path) as shot:
            require(shot.size == (self.width, self.height), "Unexpected screenshot size")
        return path

    def stable_gallery(self):
        self.page.wait_for_function("""() => {
            const images = [...document.querySelectorAll('#gallery .thumb img')];
            return images.length===5 && images.every(i=>i.complete && i.naturalWidth>0);
        }""")
        self.reach("#search")
        self.reach("#gallery-menu-open")
        require(self.page.evaluate("document.documentElement.scrollWidth <= innerWidth+1"),
                "Unexpected horizontal scrolling")


def viewport(ui, check):
    variant = "reference" if ui.assets else "candidate"
    ui.stable_gallery()
    ui.screenshot(f"{ui.name}-gallery-{variant}")
    ui.tap("#open-sidebar")
    ui.tap("#tag-manager-open")
    expect(ui.locate("#manager-tags")).to_contain_text("Nature")
    ui.reach("#manager-close")
    ui.reach("#manager-select")
    ui.screenshot(f"{ui.name}-tags-{variant}")
    if ui.assets:
        return
    comparisons = check["comparisons"] = {}
    for scene in ("gallery", "tags"):
        prefix = f"{ui.name}-{scene}"
        comparisons[scene] = compare(OUT / f"{prefix}-reference.png", OUT / f"{prefix}-candidate.png",
                                     OUT / f"{prefix}-diff.png")
    ui.tap("[data-manager-tab=folders]")
    expect(ui.locate("#manager-groups")).to_contain_text("Scenes")
    ui.tap("#manager-create")
    ui.locate("#manager-name").fill("Landscapes")
    ui.reach("#manager-save")
    ui.tap("#manager-cancel")
    ui.tap("#manager-close")
    require(all(v["match"] for v in comparisons.values()), "Visual change needs review")


def negative_control(ui, check):
    ui.stable_gallery()
    normal = ui.screenshot("visual-negative-control-normal")
    ui.locate(".searchbar").evaluate("e => e.style.transform='translateY(36px)'")
    shifted = ui.screenshot("visual-negative-control-shifted")
    result = compare(normal, shifted, OUT / "visual-negative-control-diff.png")
    check["comparison"] = result
    require(not result["match"], "Visual test accepted an intentional 36px toolbar shift")


def search_history(ui, check):
    ui.step("search, history replay and deletion")
    search = ui.locate("#search")
    search.fill("Coastal")
    search.press("Enter")
    ui.items(["COAST"])
    ui.tap("#search-clear")
    ui.items(ACTIVE)
    ui.tap("#search")
    history = ui.locate("#search-history .suggestion-query")
    expect(history).to_have_text("Coastal")
    history.tap()
    ui.items(["COAST"])
    ui.tap("#search-clear")
    ui.tap("#search")
    ui.tap("#history-clear")
    expect(history).to_have_count(0)
    ui.tap("#suggestions-close")

    ui.step("Exact 3:4 catalog dimensions and reset")
    ui.tap("#filter-open")
    ui.tap("#filter-section-properties")
    ui.reach("#filter-orientation")
    pattern = "**/api/item*?*orientation=3*"
    ui.page.route(pattern, lambda route: route.fulfill(json={"items": [], "ids": [], "total": 0}))
    ui.locate("#filter-orientation").select_option("3:4")
    expect(ui.locate("#status")).to_contain_text("Reload")
    ui.items([])
    ui.page.unroute(pattern)
    ui.locate("#filter-orientation").select_option("")
    ui.items(ACTIVE)
    ui.locate("#filter-orientation").select_option("3:4")
    ui.items(["MOUNTAIN"])
    ui.tap("#filter-saved-open")
    ui.locate("#saved-name").fill("Exact portrait")
    ui.tap("#saved-add")
    expect(ui.locate("#saved-feedback")).to_contain_text("on-device library")
    require(not ui.page.evaluate("window.testAction?.kind === 'searches-save'"), "Shared ratio saved")
    ui.tap("#saved-close")
    ui.tap("#filter-open")
    ui.locate("#filter-orientation").select_option("")
    ui.items(ACTIVE)
    ui.tap("#filter-section-properties")
    ui.tap("#filter-section-properties")
    ui.step("Check inclusive pixel bounds and reject a legacy server")
    ui.reach("#filter-maxHeight")
    pattern = "**/api/item*?*maxHeight=*"
    ui.page.route(pattern, lambda route: route.fulfill(json={"items": [], "ids": [], "total": 0}))
    ceiling = ui.locate("#filter-maxHeight")
    ceiling.fill("640")
    ceiling.press("Tab")
    expect(ui.locate("#status")).to_contain_text("dimension limits")
    ui.items([])
    ui.page.unroute(pattern)
    ceiling.fill("")
    ceiling.press("Tab")
    ui.items(ACTIVE)
    ui.locate("#filter-orientation").select_option("3:4")
    ui.items(["MOUNTAIN"])
    ceiling.fill("639")
    ceiling.press("Tab")
    ui.items([])
    for bad in ["0", "-1", "640.5", "1000001", "not pixels"]:
        ceiling.fill(bad)
        ceiling.press("Tab")
        expect(ceiling).to_have_value("639")
        expect(ui.locate("#filter-bounds-help")).to_contain_text("previous limit")
        ui.items([])
    for value, expected in [("640", ["MOUNTAIN"]), ("", ["MOUNTAIN"])]:
        ceiling.fill(value)
        ceiling.press("Tab")
        ui.items(expected)
    ui.locate("#filter-orientation").select_option("")
    ui.items(ACTIVE)
    ui.tap("#filter-section-properties")
    ui.step("AND, OR, exclusion and minimum rating")
    tags = ui.locate("#filter-tags")
    for tag in ("+ Nature", "+ Color"):
        tags.get_by_role("button", name=tag, exact=True).tap()
    ui.items(["COAST"])
    ui.locate("#filter-match").select_option("any")
    ui.items(["MOUNTAIN", "COAST", "FOREST"])
    ui.locate("#filter-tag-mode").select_option("exclude")
    tags.get_by_role("button", name="− Color", exact=True).tap()
    ui.items(["MOUNTAIN", "FOREST"])
    ui.tap("#filter-section-rating")
    week = "#import-window [data-days='7']"
    ui.tap(week)
    expect(ui.locate("#filter-from")).to_be_disabled()
    expect(ui.locate("#window-preview")).to_contain_text("Last 7 days")
    ui.tap("#filter-saved-open")
    ui.locate("#saved-name").fill("Recent")
    ui.tap("#saved-add")
    expect(ui.locate("#saved-feedback")).to_contain_text("Keep these dates fixed")
    ui.tap("#saved-close")
    ui.tap("#filter-open")
    end = ui.locate("#filter-to").input_value()
    assert end
    ui.tap("#window-fixed")
    expect(ui.locate("#filter-to")).to_be_enabled()
    expect(ui.locate("#filter-to")).to_have_value(end)
    ui.tap(week)
    ui.tap(week)
    expect(ui.locate("#filter-from")).to_have_value("")
    expect(ui.locate("#filter-to")).to_have_value("")
    ui.locate("#filter-minRating").select_option("4")
    ui.tap("#filter-done")
    ui.items(["FOREST"])
    ui.tap("#filter-open")
    ui.tap("#filter-saved-open")
    ui.locate("#saved-name").fill("Nature without Color")
    ui.tap("#saved-add")
    action = ui.page.evaluate("window.testAction")
    require(action["kind"] == "searches-save" and action["searches"][0]["filter"]["exclude"] == ["Color"],
            "Saved profile lost the exclusion")
    require(action["searchRevision"]=="initial" and action["libraryKey"]=="lab","Missing scope")
    ui.organization["searchRevision"]="second"
    ui.organization["searches"] = action["searches"]
    ui.page.evaluate("window.eagleMobileOrganizationResult({kind:'searches-save',ok:true})")
    expect(ui.locate("#saved-list")).to_contain_text("Nature without Color")
    ui.step("Review saved rules and dismiss without writing")
    ui.locate("#saved-find").fill("absent")
    expect(ui.locate("#saved-list")).to_contain_text("No matching")
    ui.locate("#saved-find").fill("not color")
    expect(ui.locate(".saved-summary")).to_contain_text("Stars ≥ 4")
    ui.reach(".saved-row-actions .quiet:last-child")
    ui.screenshot("saved-rules")
    ui.page.evaluate("window.testAction=null")
    ui.tap(".saved-row-actions .quiet:last-child")
    ui.tap("#saved-list .danger-action")
    expect(ui.locate("#saved-list")).to_contain_text("Media stays")
    require(ui.page.evaluate("window.eagleMobileBack()"), "Edit Back ignored")
    expect(ui.locate("#saved-find")).to_have_value("not color")
    require(ui.page.evaluate("window.eagleMobileBack()"), "Search Back ignored")
    expect(ui.locate("#saved-find")).to_have_value("")
    require(ui.page.evaluate("window.testAction===null"), "Cancelled edit wrote data")
    ui.tap("#saved-close")
    ui.tap("#filter-open")
    ui.tap("#clear")
    ui.tap("#filter-done")
    ui.items(ACTIVE)
    ui.step("Preview replacing a compound rule and preserve its ID")
    ui.tap("#filter-open")
    ui.tap("#filter-saved-open")
    ui.locate("#saved-list").get_by_role("button", name="Edit search · Nature without Color").focus()
    ui.page.keyboard.press("Enter")
    ui.locate("#saved-list input[type=checkbox]").check()
    ui.reach("#saved-list .inline-save")
    ui.screenshot("saved-replace")
    ui.tap("#saved-list .inline-save")
    edited=ui.page.evaluate("window.testAction")
    require(edited["kind"]=="searches-save" and edited["searchRevision"]=="second" and len(edited["searches"])==1 and
            edited["searches"][0]["id"]==action["searches"][0]["id"] and
            edited["searches"][0]["filter"]["exclude"]==[], "Replacement lost identity or filters")
    ui.page.evaluate("window.eagleMobileOrganizationResult({kind:'searches-save',ok:false,error:'Test write failed'})")
    expect(ui.locate("#saved-feedback")).to_contain_text("Test write failed")
    ui.tap("#saved-close")
    ui.tap("#open-sidebar")
    ui.locate("#saved-nav").get_by_role("button", name="Nature without Color").tap()
    ui.items(["FOREST"])


def acknowledge(ui, field, observed, value):
    action = ui.page.evaluate("() => {let a = window.testAction; window.testAction = null; return a}")
    require(action and action["kind"] == "inline-edit" and action["ids"] == ["CLIP"]
            and action["field"] == field and action["observed"] == observed and action["value"] == value,
            "Unexpected native edit request for " + field)
    ui.status["editRevision"] += 1
    entry = ui.status["edits"].setdefault("CLIP", {"patch": {}})
    entry["patch"][field] = value
    ui.page.evaluate("result => window.eagleMobileInlineResult(result)", {
        "requestId": action["requestId"], "ok": True, "revision": ui.status["editRevision"], "entry": entry,
    })


def inline_edit(ui, check):
    ui.tap("[data-item-id=CLIP] .tile-hit")
    name = ui.locate("#field-name")
    expect(name).to_have_value("Video Study")
    name.fill("New title")
    ui.tap("#save-name")
    acknowledge(ui, "name", "Video Study", "New title")
    expect(name).to_have_value("New title")
    previous = 5
    for rating in (4, 0, 3):
        ui.step(f"rating {previous} to {rating}")
        ui.page.evaluate("window.eagleMobileRefreshStatus()")
        ui.locate("#rating-stars .rating-star").nth((rating or previous) - 1).tap()
        acknowledge(ui, "rating", previous, rating)
        expect(ui.locate(".rating-caption")).to_have_text(f"{rating}/5" if rating else "Not rated")
        previous = rating
    ui.tap("#item-tags .picker-plus")
    for tag in ("Nature", "Long tag for wrapping"):
        ui.locate("#picker-options").get_by_role("button", name="+ " + tag, exact=True).tap()
    expect(ui.locate("#picker-selected button")).to_have_count(3)
    require(ui.locate("#picker-selected").evaluate("e => e.scrollWidth <= e.clientWidth+1"),
            "Selected tags no longer wrap")
    ui.tap("#picker-save")
    acknowledge(ui, "tags", ["Motion"], ["Motion", "Nature", "Long tag for wrapping"])
    expect(ui.locate("#metadata-picker")).to_be_hidden()
    expect(ui.locate("#item-tags")).to_contain_text("Long tag for wrapping")
    ui.step("draft retained on keyboard resize, cancel restores original")
    annotation = ui.locate("#field-annotation")
    annotation.fill("Unsaved description")
    ui.page.set_viewport_size({"width": 411, "height": 375})
    expect(annotation).to_have_value("Unsaved description")
    ui.tap("#cancel-annotation")
    expect(annotation).to_have_value("Video with range playback.")
    ui.page.set_viewport_size({"width": 891, "height": 411})
    ui.page.evaluate("window.eagleMobileDeviceOrientation('landscape')")
    expect(ui.locate("#detail")).to_have_css("display", "grid")
    expect(name).to_have_value("New title")


def decoded(ui, item, trash=False):
    ui.step("decode " + item)
    path = ("/api/trash/media/" if trash else "/api/media/") + item
    if item in ("CLIP", "TRASHMP4"):
        ui.page.wait_for_function("""path => {
            const v=document.querySelector('#media video');
            return v && v.readyState>=2 && v.videoWidth>0 && v.src.includes(path);
        }""", arg=path, timeout=12000)
        video = ui.locate("#media video")
        require(video.evaluate("v => v.paused && !v.autoplay"), "Autoplay should default to off")
        video.evaluate("async v => { v.muted=true; await v.play() }")
        ui.page.wait_for_function("""() => {
            const v=document.querySelector('#media video');
            return v && v.currentTime > .15 && !v.error;
        }""")
        video.evaluate("v => v.pause()")
    elif item in ("MOTION", "TRASHGIF"):
        ui.page.wait_for_function("""path => {
            const canvas=document.querySelector('#media canvas[data-original=true]');
            return canvas && canvas.dataset.source===path && canvas.width>0 &&
                canvas.getContext('2d').getImageData(0,0,canvas.width,canvas.height).data.some(x=>x);
        }""", arg=path)
        ui.tap("#gif-toggle")
        expect(ui.locate("#gif-toggle")).to_have_text("Play")
        before = ui.locate("#gif-frame").text_content()
        ui.tap("#gif-next")
        expect(ui.locate("#gif-frame")).not_to_have_text(before)
        ui.tap("#gif-prev")
        expect(ui.locate("#gif-frame")).to_have_text(before)
        ui.tap("#gif-toggle")
        expect(ui.locate("#gif-toggle")).to_have_text("Pause")
    else:
        ui.page.wait_for_function("""path => {
            const img=document.querySelector('#media img');
            return img && img.complete && img.naturalWidth>0 && img.src.includes(path);
        }""", arg=path)


def compare_wall(ui):
    ui.step("Compare two still originals without changing the selection")
    ui.tap('#gallery-menu-open')
    ui.tap('#edit-gallery')
    for item in ['MOUNTAIN', 'COAST']:
        ui.tap(f'#gallery [data-item-id="{item}"] .tile-hit')
    ui.tap('#wall-selection')
    ui.tap('#wall-compare')
    slider = ui.locate('#wall-slider')
    expect(slider).to_be_visible()
    expect(slider).to_have_value('50')
    slider.tap(position={"x": 80, "y": 20})
    assert 0 < int(slider.input_value()) < 50
    slider.fill("50")
    slider.press('ArrowRight')
    expect(slider).to_have_value('51')
    for width, height in [(891, 411), (320, 640), (411, 891)]:
        ui.page.set_viewport_size({"width": width, "height": height})
        expect(slider).to_be_in_viewport()
        assert ui.page.evaluate("""() => {
          const grid = document.querySelector('#wall-grid')
          const [a,b] = [...grid.children].map(x=>x.getBoundingClientRect())
          return a.x===b.x && a.y===b.y && a.height===b.height && a.height>120 &&
              a.width===b.width && grid.scrollWidth<=grid.clientWidth+2
        }""")
    ui.tap("#wall-tones")
    expect(ui.locate("#wall-charts .tone-bars i")).to_have_count(64)
    ui.reach("#wall-slider")
    require(ui.locate("#wall-left").bounding_box()["y"] == ui.locate("#wall-right").bounding_box()["y"],
            "Both image labels must stay above the divider control")
    ui.screenshot("wall-comparison")
    ui.page.keyboard.press('Escape')
    expect(slider).to_be_hidden()
    expect(ui.locate('#wall-charts')).to_be_empty()
    expect(ui.locate('#wall-grid .wall-tile')).to_have_count(2)
    ui.tap('#wall-compare')
    expect(slider).to_have_value('50')
    ui.tap('#wall-fullscreen')
    expect(ui.locate('#wall-fullscreen')).to_have_attribute('aria-pressed', 'true')
    expect(slider).to_be_in_viewport()
    ui.reach("#wall-compare")
    require(ui.locate("#wall-grid").bounding_box()["height"]>120, "Collapsed fullscreen comparison")
    ui.page.set_viewport_size({"width": 891, "height": 411})
    ui.reach("#wall-compare")
    ui.reach("#wall-slider")
    require(ui.locate("#wall-grid").bounding_box()["height"]>120, "Collapsed landscape comparison")
    ui.page.set_viewport_size({"width": 411, "height": 891})
    ui.page.evaluate("window.eagleMobileBack()")
    expect(slider).to_be_hidden()
    ui.page.evaluate("window.eagleMobileBack()")
    expect(ui.locate('#wall-fullscreen')).to_have_attribute('aria-pressed', 'false')
    ui.tap('#wall-close')
    expect(ui.locate('#wall-grid img')).to_have_count(0)
    expect(ui.locate('#selection-count')).to_have_text('2 selected')
    ui.page.route("**/api/media/COAST", lambda route: route.fulfill(content_type="image/jpeg", body=b"invalid"))
    ui.tap("#wall-selection")
    ui.page.wait_for_function("""() => document.querySelector('#wall-grid [data-wall-id="COAST"] img[data-original=false]')?.complete""")
    expect(ui.locate('#wall-compare')).to_be_hidden()
    ui.tap('#wall-close')
    ui.page.unroute("**/api/media/COAST")
    ui.tap("#selection-done")
    assert not ui.errors, ui.errors


def media(ui, check):
    compare_wall(ui)
    ui.status["localAI"] = True
    ui.page.evaluate("window.eagleMobileRefreshStatus()")
    for item in ("MOUNTAIN", "MOTION", "CLIP"):
        ui.tap(f"[data-item-id={item}] .tile-hit")
        decoded(ui, item)
        ui.screenshot("media-" + item)
        if item == "MOUNTAIN":
            ui.reach("#ai-suggest")
            ui.tap("#ai-suggest")
            require(ui.page.evaluate("window.testAction") == {"kind":"ai-suggest","ids":[item]}, "Unexpected image action")
        else:
            expect(ui.locate("#ai-suggest")).to_be_hidden()
        ui.tap("#close-detail")
        expect(ui.locate("#detail")).to_be_hidden()
    ui.step("selection and reset only active settings tab")
    ui.tap("#gallery-menu-open")
    expect(ui.locate("#undo-batch")).to_be_hidden()
    ui.tap("#edit-gallery")
    ui.tap("#selection-more")
    ui.tap("#select-all")
    expect(ui.locate("#selection-count")).to_have_text("5 selected")
    expect(ui.locate("#wall-selection")).to_be_visible()
    expect(ui.locate("#wall-selection")).to_be_enabled()
    ui.tap("#selection-done")
    ui.page.evaluate("window.eagleMobileOpenSettings()")
    expect(ui.locate("[data-settings-tab]")).to_have_text(["Quick controls", "Appearance", "Viewer & playback", "Interaction", "Privacy"])
    ui.step("Locate a setting without mutating it")
    ui.tap("#find-setting")
    q=ui.locate("#setting-query")
    q.fill("no-matching-option")
    expect(ui.locate("#setting-hits button")).to_have_count(0)
    q.fill("playback speed")
    ui.tap("#setting-hits button:has-text('Playback speed')")
    expect(ui.locate("#pref-video-rate")).to_be_focused()
    ui.tap("#find-setting")
    expect(q).to_have_value("")
    q.fill("portrait columns")
    q.press("Enter")
    expect(ui.locate("#pref-columns")).to_be_focused()
    ui.tap("#find-setting")
    q.fill("gallery")
    q.press("Escape")
    if ui.locate("#setting-finder").is_visible():
        q.press("Escape")
    expect(ui.locate("#setting-finder")).not_to_be_visible()
    expect(ui.locate("#settings-gallery")).to_be_visible()
    ui.tap("#find-setting")
    q.fill("shortcut offline")
    ui.tap("#setting-hits button")
    expect(ui.locate("#sidebar-preferences input:focus")).to_have_count(1)
    ui.tap("[data-settings-tab=gallery]")
    ui.step("Keyboard tabs and Android touch feedback response")
    ui.locate("[data-settings-tab=gallery]").press("End")
    expect(ui.locate("[data-settings-tab=privacy]")).to_be_focused()
    ui.page.keyboard.press("Home")
    expect(ui.locate("[data-settings-tab=navigation]")).to_be_focused()
    move=ui.locate("#sidebar-preferences").get_by_role("button",name="Move up Offline library")
    move.press("Enter")
    down=ui.locate("#sidebar-preferences").get_by_role("button",name="Move down Offline library")
    expect(down).to_be_focused()
    down.press("Enter")
    expect(down).to_be_focused()
    ui.locate("[data-settings-tab=navigation]").press("ArrowLeft")
    ui.page.keyboard.press("ArrowLeft")
    expect(ui.locate("[data-settings-tab=interaction]")).to_be_focused()
    expect(ui.locate("[role=tab][tabindex='0'][data-settings-tab]")).to_have_count(1)
    expect(ui.locate("#settings-interaction")).to_have_accessible_name("Interaction")
    ui.tap("#try-haptic")
    expect(ui.locate("#haptic-result")).to_contain_text("Enable")
    ui.tap("#pref-haptics")
    ui.tap("#try-haptic")
    expect(ui.locate("#haptic-result")).to_contain_text("unavailable")
    ui.page.evaluate("window.eagleMobileNativeHaptic=test=>window.eagleMobileHapticResult(test)")
    ui.tap("#try-haptic")
    expect(ui.locate("#haptic-result")).to_contain_text("Android accepted")
    ui.page.evaluate("window.eagleMobileNativeHaptic=()=>window.eagleMobileHapticResult(false)")
    ui.tap("#try-haptic")
    expect(ui.locate("#haptic-result")).to_contain_text("Android declined")
    ui.screenshot("settings-feedback")
    ui.tap("#pref-haptics")
    ui.tap("[data-settings-tab=gallery]")
    ui.locate("#pref-columns").select_option("3")
    ui.tap("[data-settings-tab=playback]")
    expect(ui.locate("#pref-fit")).to_be_visible()
    limit = ui.locate("#pref-gallery-video-limit")
    limit.select_option("8")
    ui.tap("#reset-settings")
    expect(limit).to_have_value("4")
    ui.tap("#undo-setting")
    expect(limit).to_have_value("8")
    ui.tap("#pref-video-autoplay")
    ui.tap("#quiet-playback")
    expect(ui.locate("#pref-video-autoplay")).not_to_be_checked()
    expect(ui.locate("#pref-video-muted")).to_be_checked()
    expect(limit).to_have_value("8")
    ui.tap("#undo-setting")
    expect(ui.locate("#pref-video-autoplay")).to_be_checked()
    ui.tap("#reset-settings")
    ui.tap("[data-settings-tab=gallery]")
    expect(ui.locate("#pref-columns")).to_have_value("3")
    ui.tap("[data-settings-tab=privacy]")
    ui.reach("#local-ai")
    ui.tap("#local-ai")
    require(ui.page.evaluate("window.testAction") == {"kind":"local-ai","ids":[]}, "Unexpected chat context")
    ui.tap("#close-settings")
    ui.page.evaluate("window.eagleMobileOpenSettings()")
    expect(ui.locate("#undo-setting")).to_be_hidden()
    ui.tap("#close-settings")


def trash(ui, check):
    ui.tap("#open-sidebar")
    ui.locate("#library-links").get_by_role("button", name="Trash").tap()
    expect(ui.locate("#trash-list .trash-card")).to_have_count(3)
    items = ("TRASHJPG", "TRASHGIF", "TRASHMP4")
    for item in items:
        ui.step("verify trash thumbnail " + item)
        preview = ui.locate(f'.trash-preview img[src*="/api/trash/thumb/{item}"]')
        preview.scroll_into_view_if_needed()
        expect(preview).to_be_visible()
        preview.evaluate("img => img.decode()")
        require(preview.evaluate("img => img.naturalWidth>0"), "Missing thumbnail for " + item)
    ui.screenshot("trash-grid")
    for item in items:
        ui.tap(f'.trash-card:has(img[src*="/api/trash/thumb/{item}"])')
        decoded(ui, item, trash=True)
        for selector in ("#inline-name", "#trash-item", "#detail-offline"):
            expect(ui.locate(selector)).to_be_hidden()
        ui.page.evaluate("window.eagleMobileBack()")
        expect(ui.locate("#trash-dialog")).to_be_visible()
    ui.tap("#trash-close")
    ui.items(ACTIVE)


SCENARIOS = {**{name: viewport for name in VIEWS}, "search-history": search_history,
             "inline-edit": inline_edit, "media": media, "trash": trash,
             "visual-negative-control": negative_control}


def run_case(name, scenario, browser, server, reference):
    check = {"id": name, "status": "failed"}
    started = time.monotonic()
    trace = []
    try:
        for assets in ([reference, None] if name in VIEWS else [None]):
            ui = Viewer(browser, server, check, trace, assets)
            try:
                ui.start()
                scenario(ui, check)
                require(not ui.errors, "Viewer errors " + ", ".join(ui.errors[:5]))
            except Exception:
                try:
                    ui.page.screenshot(path=OUT / f"{name}-failure.png", timeout=2500)
                except Exception:
                    pass
                raise
            finally:
                ui.ctx.close()
        check["status"] = "passed"
    except Exception as exc:
        # Keep call logs and arbitrary response data out of CI artifacts.
        step = next((e["step"] for e in reversed(trace) if "step" in e), "start")
        reason = str(exc).splitlines()[0] if isinstance(exc, AssertionError) and str(exc) else type(exc).__name__
        check["error"] = f"{step} — {reason[:160]}".replace(server["token"], "[redacted]")
    check["durationMs"] = round((time.monotonic() - started) * 1000)
    (OUT / f"{name}-trace.json").write_text(json.dumps(trace, indent=2) + "\n")
    print(check["status"], name, check.get("error", ""), flush=True)
    return check


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    report = {"schema": 1, "commit": commit, "baseline": BASELINE, "status": "failed", "checks": [],
              "channelTolerance": CHANNEL_TOLERANCE, "maxChangedFraction": PIXEL_FRACTION}
    try:
        reference = archive()
        with virtual_eagle() as server, sync_playwright() as pw:
            path = os.environ.get("CHROMIUM_PATH")
            browser = pw.chromium.launch(**({"executable_path": path} if path else {"channel": "chrome"}))
            report["browser"] = browser.version
            try:
                from animation import exercise
                exercise(browser, False)
                exercise(browser, True)
                print("WebP controls and local cross-format motion comparison passed")
                for name, scenario in SCENARIOS.items():
                    report["checks"].append(run_case(name, scenario, browser, server, reference))
            finally:
                browser.close()
        if all(check["status"] == "passed" for check in report["checks"]):
            report["status"] = "passed"
    finally:
        (OUT / "browser.json").write_text(json.dumps(report, indent=2) + "\n")
    return int(report["status"] != "passed")


if __name__ == "__main__":
    # Exercise the extension UI with the same installed Chrome as the viewer.
    import shutil
    import sys
    chrome = os.environ.get("CHROMIUM_PATH") or shutil.which("google-chrome")
    require(chrome, "Chrome missing for capture tests")
    for scenario in ("test_popup.py", "test_gallery.py"):
        subprocess.run([sys.executable, str(ROOT / "apps/browser-capture" / scenario)],
                       env=dict(os.environ, CHROMIUM=chrome, CAPTURE_BROWSER="chromium"),
                       check=True, timeout=90)
    raise SystemExit(main())
