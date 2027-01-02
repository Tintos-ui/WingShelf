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
        elif url.hostname == "www.instagram.com" and url.path == "/p/Demo123/":
            await route.fulfill(body="<title>Synthetic carousel</title>", content_type="text/html")
        elif url.path == "/mixed":
            await route.fulfill(content_type="text/html", body="""
              <style>body{margin:0;background:#142138}img{width:180px;height:140px}video{width:360px;height:220px}</style>
              <img src="/1/image.png"><img src="/18/image.png"><video preload="none" poster="/9/image.png"><source src="/watch"></video>
              <div style="position:absolute;inset:0;background:transparent"></div>""")
        elif url.path == "/watch":
            await route.fulfill(status=302,headers={"location":ORIGIN+"/complete.mp4"})
        elif url.path == "/complete.mp4":
            await route.fulfill(content_type="video/mp4",path=ROOT.parents[1]/"plugins/mobile-connect/viewer/test/fixtures/clip.mp4")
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
    await media.add_init_script("""
      const attach=Element.prototype.attachShadow;
      Element.prototype.attachShadow=function(options){return attach.call(this,{...options,mode:'open'})};
      Object.defineProperty(navigator,'share',{value:async data=>{window.shared=data}});
      Object.defineProperty(navigator,'clipboard',{value:{writeText:async text=>{window.copied=text}}});
    """)
    await media.goto(ORIGIN + "/post")
    media.set_default_timeout(3000)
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
    await media.touchscreen.tap(240, 74)
    send = media.get_by_role("link",name="Send to WingShelf")
    await send.wait_for()
    urls = ["https://cdn.example/0/image.png", ORIGIN+"/1/image.png"]
    href = await send.get_attribute("href")
    assert href.startswith("wingshelf://capture?")
    assert parse_qs(urlsplit(href).query)["url"] == urls
    await media.get_by_role("button",name="Move controls to top").tap()
    await media.get_by_role("button",name="Move controls to bottom").tap()
    await shot(media, "multiple")
    # Intercept only the external navigation, leaving the trusted link click intact.
    await send.evaluate("""a=>a.addEventListener('click',event=>{
        window.delivery=[a.href,event.isTrusted,event.defaultPrevented]
        event.preventDefault()
    })""")
    await send.tap()
    assert await media.evaluate("delivery") == [href,True,False]
    await media.get_by_role("button",name="Share selection").tap()
    assert await media.evaluate("shared.text") == "\n".join(urls)
    await media.get_by_text("Import unconfirmed",exact=False).wait_for()
    await media.get_by_role("button",name="Copy links").tap()
    assert await media.evaluate("copied") == "\n".join(urls)
    await media.touchscreen.tap(240, 74)
    await media.get_by_role("button",name="Share link").tap()
    assert await media.evaluate("shared.url") == urls[0]
    await media.touchscreen.tap(240, 74)
    await media.get_by_role("button",name="Undo").tap()
    panel = await popup()
    assert await panel.locator("#choices input").first.is_checked()
    assert parse_qs(urlsplit(await panel.locator("#open").get_attribute("href")).query)["url"] == ["https://cdn.example/0/image.png"]
    assert sum("cdn.example" in url for url in requests) == 1
    await panel.close()
    assert await inject(True)
    await media.keyboard.press("Escape")
    assert not await media.locator("html > div").count()
    assert await inject(True)
    await media.keyboard.press("ArrowRight")
    await media.keyboard.press("Enter")
    await send.wait_for()
    await media.mouse.move(65,80)
    await media.mouse.wheel(0,530)
    await media.wait_for_function('scrollY>0')
    assert await send.is_visible()
    await media.get_by_role("button",name="Cancel").tap()
    assert not await media.locator("html > div").count()
    await media.evaluate("scrollTo(0,0)")
    assert await inject(True)
    for i in range(13):
        await media.evaluate("i=>scrollTo(0,140*Math.floor(i/2))",i)
        await media.touchscreen.tap(50 if i%2==0 else 245,62)
    assert len(parse_qs(urlsplit(await send.get_attribute("href")).query)["url"])==12
    await media.evaluate("history.pushState({},'', '/next')")
    await media.locator("html > div").wait_for(state="detached")
    await media.evaluate("history.replaceState({},'', '/post');scrollTo(0,0)")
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
    await media.get_by_text("Video detected",exact=False).wait_for()
    await shot(media,"unsupported")
    panel = await popup()
    await panel.locator("#kind").select_option("Video")
    assert "Protected players" in await panel.locator("#video").inner_text()
    assert await panel.locator("#open").is_hidden()
    assert [await el.input_value() for el in await panel.locator("#choices input").all()] == [ORIGIN+"/file.webm", ORIGIN+"/list.m3u8", ORIGIN+"/clip.mp4"]
    assert await panel.evaluate("document.documentElement.scrollWidth<=innerWidth")

    assert await panel.locator("article img").count() == 1
    await shot(panel, "reel")
    await panel.close()
    await media.goto(ORIGIN+"/mixed")
    assert await inject(True)
    for x,y in [(55,50),(255,60),(170,240)]:
        await media.touchscreen.tap(x,y)
    picked=[ORIGIN+"/1/image.png",ORIGIN+"/18/image.png",ORIGIN+"/watch"]
    assert parse_qs(urlsplit(await send.get_attribute("href")).query)["url"]==picked
    await shot(media,"mixed")
    await media.get_by_role("button",name="Share selection").tap()
    assert await media.evaluate("shared.text")== "\n".join(picked)
    await media.get_by_role("button",name="Cancel").tap()
    # Independent fixture transport check. The picker never fetches this video.
    control=await media.evaluate("""async()=>{
      const hop=await fetch('/watch',{redirect:'manual'})
      const response=await fetch('/complete.mp4')
      return [hop.type==='opaqueredirect',response.headers.get('content-type'),(await response.arrayBuffer()).byteLength]
    }""")
    assert control==[True,'video/mp4',53848]
    await media.goto("https://www.instagram.com/p/Demo123/")
    await media.evaluate("""()=>{
      const data=document.createElement('script')
      data.type='application/json'
      data.textContent=JSON.stringify({code:'Demo123',user:{is_private:false},carousel_media:[
        {display_url:'https://cdn.example/one.jpg'},
        {video_versions:[{url:'https://cdn.example/video.mp4'}]}]})
      document.head.append(data)
    }""")
    panel=await popup()
    await panel.locator('#post').tap()
    assert parse_qs(urlsplit(await panel.locator('#open').get_attribute('href')).query)['url']==[
        'https://cdn.example/one.jpg','https://cdn.example/video.mp4']
    assert not any('cdn.example/video' in url or 'cdn.example/one' in url for url in requests)
    await shot(panel,'post')
    await media.goto(ORIGIN + '/1/image.png')
    direct = await popup()
    assert '1 media link' in await direct.locator('#status').inner_text()
    await direct.locator('#kind').select_option('Image')
    await direct.locator('#choices input').check()
    assert parse_qs(urlsplit(await direct.locator('#open').get_attribute('href')).query)['url'] == [media.url]
    await shot(direct, 'direct')
    assert not errors, errors
    print(engine.name, browser.version, "OK")
    await browser.close()


async def main():
    async with async_playwright() as pw:
        selected = os.getenv("CAPTURE_BROWSER")
        if selected not in (None, "firefox", "chromium"):
            raise ValueError("Expected CAPTURE_BROWSER=chromium or firefox")
        for browser_type in (pw.chromium, pw.firefox):
            if selected and browser_type.name != selected:
                continue
            await run(browser_type)


asyncio.run(main())
