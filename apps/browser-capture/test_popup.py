"""Exercise the popup on synthetic pages. Stub only browser extension APIs and Web Share."""
import os
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).parent
with sync_playwright() as playwright:
    engine = os.getenv("CAPTURE_BROWSER", "chromium")
    if engine == "firefox":
        browser = playwright.firefox.launch()
    elif engine == "chromium":
        browser = playwright.chromium.launch(executable_path=os.getenv("CHROMIUM"))
    else:
        raise ValueError("Expected CAPTURE_BROWSER=chromium or firefox")
    print(f"Testing popup in {engine} {browser.version}")
    page = browser.new_page(viewport={"width": 320, "height": 640})
    page.set_default_timeout(3000)
    errors = []
    page.on("pageerror", lambda error: errors.append(str(error)))

    def serve(route):
        name = urlsplit(route.request.url).path[1:]
        assert name in {"popup.html", "popup.css", "popup.mjs", "capture.mjs"}
        route.fulfill(path=ROOT / name, content_type={
            "html": "text/html", "css": "text/css", "mjs": "text/javascript"
        }[name.split(".")[-1]])

    page.route("**/*", serve)
    page.add_init_script("""
      window.fixture = [{tagName:'IMG',src:'/p.gif',naturalWidth:1920,naturalHeight:1080,alt:'<b>Test</b>'}]
      window.browser = {
        tabs:{query:async()=>[{id:123}]},
        scripting:{executeScript:async ({func,target})=>{
          if (target.tabId !== 123 || window.denied) throw Error('denied')
          const href=window.testURL || 'https://photos.example/page?q=1'
          const doc={baseURI:href,title:'Example',querySelector:()=>({content:'Description'}),
            querySelectorAll:()=>window.fixture}
          const mockWindow={innerHeight:400,scrollBy:()=>{
            window.fixture.push({tagName:'VIDEO',src:'/clip.mp4',videoWidth:720,videoHeight:404})
          }}
          const result=await Function('document','location','window','return ('+func.toString()+')()')(doc,{href},mockWindow)
          return [{result}]
        }}
      }
      navigator.share=async data=>{window.shared=data; throw new DOMException('', 'AbortError')}
    """)
    page.goto("https://extension.example/popup.html")
    page.locator("#kind").select_option("Image")
    page.locator("#choices input").check()
    page.locator("#share").click()
    assert page.evaluate("shared.url") == "https://photos.example/p.gif"
    assert "canceled" in page.locator("#delivery").inner_text()
    assert page.locator("#choices input").is_checked()
    assert not page.locator("#open").is_visible()
    page.evaluate("void (navigator.share=async data=>{window.shared=data})")
    page.locator("#collect").click()
    page.locator("#kind").select_option("Video")
    page.locator("#minimum").select_option("1080")
    assert page.locator("#choices input").count() == 0
    page.locator("#minimum").select_option("0")
    page.locator("#choices input").check()
    page.locator("#alternative summary").click()
    page.locator("#include").check()
    query = parse_qs(urlsplit(page.locator("#open").get_attribute("href")).query)
    assert query["url"] == ["https://photos.example/p.gif", "https://photos.example/clip.mp4"]
    assert query["source"] == ["https://photos.example/page"]
    assert query["description"] == ["Description"]
    page.locator("#share").click()
    assert page.evaluate("shared.text") == "\n".join(query["url"])
    assert "unconfirmed" in page.locator("#delivery").inner_text()
    page.evaluate("void (navigator.share=async ()=>{throw new Error('denied')})")
    page.locator("#share").click()
    assert "unavailable" in page.locator("#delivery").inner_text()
    page.evaluate("Object.defineProperty(navigator,'clipboard',{value:{writeText:async text=>window.copied=text}})")
    page.locator("#copy").click()
    assert page.evaluate("copied") == "\n".join(query["url"])
    if os.getenv('CAPTURE_SHOTS'):
        page.locator('#share').scroll_into_view_if_needed()
        page.screenshot(path=Path(os.environ["CAPTURE_SHOTS"]) / (engine+"-share.png"))
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.evaluate("window.denied=true")
    page.locator("#scan").click()
    page.locator("#status").filter(has_text="Retry").wait_for()
    assert page.locator("#open").is_hidden() and page.locator("#open").get_attribute("href") is None
    assert page.locator("#share").is_hidden()
    page.evaluate("window.denied=false")
    page.locator("#scan").click()
    page.locator("#status").filter(has_text="2 media").wait_for()
    assert page.locator("#clear").is_disabled()
    page.locator("#select").click()
    page.locator("#clear").click()
    assert page.locator("#open").is_hidden()
    page.locator("#select").click()
    for href in ("http://127.0.0.1:8341/", "file:///image.png", "https://example.local/p", "https://photos.example:9443/"):
        page.evaluate("url=>window.testURL=url", href)
        page.locator("#scan").click()
        page.locator("#status").filter(has_text="public HTTPS").wait_for()
        assert "Page changed" not in page.locator("#status").inner_text()
        assert page.locator("#review").is_hidden() and page.locator("#collect").is_disabled()
        assert page.locator("#url").input_value() == "" and page.locator("#open").get_attribute("href") is None
    page.evaluate("window.testURL='https://photos.example/new'")
    page.locator("#scan").click()
    page.locator("#status").filter(has_text="2 media").wait_for()
    assert page.locator("#open").is_hidden()
    page.evaluate("window.testURL='https://photos.example/another'")
    page.locator("#scan").click()
    page.locator("#status").filter(has_text="Page changed").wait_for()
    assert page.locator("#review").is_hidden()
    page.evaluate("""() => {
      navigator.share = async data=>{window.shared=data}
      window.fixture = [{tagName:'A', href:'/test.mpd', type:'application/dash+xml'},
                        {tagName:'VIDEO', src:'blob:https://photos.example/id'}]
    }""")
    page.locator("#scan").click()
    page.locator("#kind").select_option("Video")
    page.get_by_text("DASH manifest", exact=False).first.wait_for()
    page.locator("#choices input").check()
    page.locator("#share").click()
    assert page.evaluate("shared.url") == "https://photos.example/test.mpd"
    assert parse_qs(urlsplit(page.locator("#open").get_attribute("href")).query)["url"] == ["https://photos.example/test.mpd"]
    assert not errors, errors
    browser.close()
    print("Capture popup passed at 320 × 640")
