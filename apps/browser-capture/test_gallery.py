"""Synthetic popup and content document. Bridge only the activeTab API."""
import asyncio
import os
import io
from pathlib import Path
from urllib.parse import urlsplit, parse_qs
from PIL import Image, ImageDraw
from playwright.async_api import async_playwright

ROOT = Path(__file__).parent
ORIGIN = "https://gallery.example"
POPUP = "https://extension.example/popup.html"


def artwork(number):
    image = Image.new("RGB", (360, 280), (36, 47 + number % 90, 78))
    pen = ImageDraw.Draw(image)
    pen.ellipse((number * 9 % 230, 26, number * 9 % 230 + 90, 116), fill="#ffe7a3")
    pen.polygon([(0, 240), (number * 29 % 280, 85), (360, 240), (360, 280), (0, 280)], fill="#5db5a5")
    pen.polygon([(25, 280), (number * 47 % 300, 130), (360, 280)], fill="#12566b")
    data = io.BytesIO()
    image.save(data, "PNG")
    return data.getvalue()


async def run(engine):
    options = {"executable_path": os.getenv("CHROMIUM")} if engine.name == "chromium" else {}
    browser = await engine.launch(**options)
    context = await browser.new_context(viewport={"width": 360, "height": 740}, has_touch=True)
    media = await context.new_page()
    requests, errors = [], []
    media.on("pageerror", lambda e: errors.append(str(e)))

    async def serve(route):
        url = urlsplit(route.request.url)
        requests.append(route.request.url)
        if url.hostname == "extension.example":
            file = url.path[1:]
            assert file in ("popup.mjs", "capture.mjs", "popup.html", "popup.css")
            mime = {"html":"text/html", "css":"text/css", "mjs":"text/javascript"}[file.split(".")[-1]]
            await route.fulfill(path=ROOT / file, content_type=mime)
        elif url.path == "/post":
            html = '<style>body{margin:0}img,video{display:block;width:180px;height:140px;float:left}</style>'
            html += '<img src="https://cdn.example/0/image.png">'
            html += ''.join(f'<img src="/{i}/image.png">' for i in range(1, 132))
            await route.fulfill(body=html, content_type="text/html")
        elif url.path.endswith("/image.png"):
            await route.fulfill(body=artwork(int(url.path.split("/")[1])), content_type="image/png")
        else:
            await route.abort()

    await context.route("**/*", serve)
    await media.goto(ORIGIN + "/post")
    source = (ROOT / "capture.mjs").read_text().split("export function matches")[0].replace("export function", "function")
    async def inject(mode):
        return await media.evaluate(source + "\ncollectLinks(" + ("'pick'" if mode else "") + ")")

    async def popup():
        panel = await context.new_page()
        panel.set_default_timeout(5000)
        panel.on("pageerror", lambda e: errors.append(str(e)))
        await panel.expose_function("inject", inject)
        await panel.add_init_script("""window.browser={tabs:{query:async()=>[{id:7}]},
          scripting:{executeScript:async({args})=>[{result:await window.inject(!!args)}]}}""")
        await panel.goto(POPUP)
        await panel.locator("#review").wait_for()
        return panel

    async def shot(panel, name):
        if os.getenv("CAPTURE_SHOTS"):
            await panel.screenshot(path=Path(os.environ["CAPTURE_SHOTS"]) / f"{engine.name}-{name}.png")

    panel = await popup()
    assert await panel.locator("#choices input").count() == 12
    assert await panel.locator("#choices img").count() == 11
    assert await panel.locator("#choices img").first.evaluate("e=>e.naturalWidth") == 256
    await shot(panel, "grid")
    await panel.locator("article button").nth(1).press("Enter")
    await panel.locator("#details[open]").wait_for()
    await shot(panel, "preview")
    await panel.locator("#toggle").tap()
    await panel.locator("#next").tap()
    await panel.locator("article label").first.tap()
    assert "2 of 12" in await panel.locator("#count").inner_text()
    await panel.locator("#clear").tap()
    await panel.locator("#pick").tap()
    await media.locator("html > div").wait_for()
    if not panel.is_closed():
        await panel.close()
    await media.touchscreen.tap(75, 74)
    panel = await popup()
    assert await panel.locator("#choices input").first.is_checked()
    assert parse_qs(urlsplit(await panel.locator("#open").get_attribute("href")).query)["url"] == ["https://cdn.example/0/image.png"]
    assert sum("cdn.example" in url for url in requests) == 1
    await panel.close()
    assert await inject(True)
    await media.keyboard.press("Escape")
    assert not await media.locator("html > div").count()
    await media.evaluate("""()=>{
      const reel=document.createElement('video')
      reel.src='blob:https://gallery.example/reel'
      reel.poster='/1/image.png'
      reel.innerHTML='<source src="/unused.mp4">'
      document.body.prepend(reel)
      const video=document.createElement('video')
      video.preload='none'
      video.poster='/2/image.png'
      video.innerHTML='<source src="/file.webm"><source src="/list.m3u8">'
      document.body.append(video)
      const a=document.createElement('a')
      a.href='/clip.mp4'
      document.body.append(a)
    }""")
    assert await inject(True)
    await media.touchscreen.tap(60, 65)
    panel = await popup()
    await panel.locator("#kind").select_option("Video")
    assert "Streams" in await panel.locator("#video").inner_text()
    assert await panel.locator("#open").is_hidden()
    assert [await el.input_value() for el in await panel.locator("#choices input").all()] == [ORIGIN+"/unused.mp4", ORIGIN+"/file.webm", ORIGIN+"/clip.mp4"]
    assert await panel.evaluate("document.documentElement.scrollWidth<=innerWidth")
    assert "Alt" in await panel.locator("article").first.inner_text()
    assert await panel.locator("article img").count() == 1
    await shot(panel, "reel")
    assert not errors, errors
    print(engine.name, browser.version, "OK")
    await browser.close()


async def main():
    async with async_playwright() as pw:
        for browser_type in (pw.chromium, pw.firefox):
            await run(browser_type)


asyncio.run(main())
