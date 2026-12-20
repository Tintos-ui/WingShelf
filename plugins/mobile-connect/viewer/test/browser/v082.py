"""Real Chromium regression test; use browser/serve.mjs (synthetic fixture only)."""
import os, sys
from pathlib import Path
from playwright.sync_api import sync_playwright

url=sys.argv[1]
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get("CHROMIUM_PATH") or None,args=["--no-sandbox"])
    for width,height in [(390,840),(840,390),(1200,820)]:
        context=browser.new_context(viewport={"width":width,"height":height},is_mobile=width<1000,has_touch=width<1000,device_scale_factor=1)
        page=context.new_page()
        errors=[]
        page.on("pageerror",lambda e: errors.append(str(e)))
        status={"ready":True,"online":True,"syncing":False,"editing":True,"inlineEditing":True,"metadataBusy":False,"ids":["MOTION","CLIP"],"time":1800000000000,"folders":{"MOVING":2},"edits":{},"editRevision":0}
        page.route("**/__eagle_mobile/status",lambda r:r.fulfill(json=status))
        page.route("**/__eagle_mobile/tags",lambda r:r.fulfill(json={"tags":["Nature","Motion","Landscape","Long tag name for checking wrapping","Bright colors","Illustration","Digital artwork"]}))
        page.goto(url+"/?native=1")
        # A real Android WebView handles the custom-scheme click. Capture the
        # exact request in this browser test and return a simulated native ack.
        page.evaluate("""() => document.addEventListener('click',e=>{const a=e.target.closest('a');if(a?.getAttribute('href')==='eaglemobile://viewer/action'){e.preventDefault();window.testAction=window.eagleMobileTakeAction()}},false)""")
        page.locator("[data-item-id=CLIP] .tile-hit").click()
        video=page.locator("#media video")
        video.wait_for()
        assert video.evaluate("(v)=>v.hasAttribute('poster')||v.readyState>=2")
        page.wait_for_function("document.querySelector('#media video').readyState>=2",timeout=12000)
        assert not video.evaluate("(v)=>v.hasAttribute('poster')"),"decoded frame must replace the poster"
        page.locator("#field-name").scroll_into_view_if_needed()
        assert page.locator("#field-name").is_visible()
        assert not page.locator("#item-title").is_visible()
        page.locator("#field-name").fill("New title")
        assert page.locator("#save-name").is_visible()
        page.locator("#save-name").click()
        action=page.evaluate("window.testAction")
        assert action["field"]=="name" and action["value"]=="New title" and action["observed"]=="Video Study",action
        status["edits"]={"CLIP":{"patch":{"name":"New title"},"conflict":False}};status["editRevision"]=1
        page.evaluate("(a)=>window.eagleMobileInlineResult({requestId:a.requestId,ok:true})",action)
        page.locator("#rating-stars .rating-star").nth(2).click()
        action=page.evaluate("window.testAction")
        assert action["field"]=="rating" and action["value"]==3
        status["edits"]["CLIP"]["patch"]["rating"]=3;status["editRevision"]=2
        page.evaluate("(a)=>window.eagleMobileInlineResult({requestId:a.requestId,ok:true})",action)
        page.locator("#item-tags .picker-plus").click()
        page.locator("#metadata-picker").wait_for()
        for tag in ["Nature","Landscape","Long tag name for checking wrapping","Bright colors","Illustration","Digital artwork"]:
            page.locator("#picker-options button",has_text="+ "+tag).click()
        picked=page.locator("#picker-selected")
        assert picked.locator("button").count()==7
        assert picked.evaluate("(e)=>e.scrollWidth<=e.clientWidth+1"),"selected tags must wrap"
        assert page.locator("#picker-save").is_visible()
        page.locator("#picker-save").click()
        action=page.evaluate("window.testAction")
        assert action["field"]=="tags" and len(action["value"])==7
        status["edits"]["CLIP"]["patch"]["tags"]=action["value"];status["editRevision"]=3
        page.evaluate("(a)=>window.eagleMobileInlineResult({requestId:a.requestId,ok:true})",action)
        page.locator("#metadata-picker").wait_for(state="hidden")
        assert page.locator("#item-tags .metadata-chip").count()==7
        if os.environ.get("WS_SCREENSHOTS"):
            page.locator("#item-tags").scroll_into_view_if_needed()
            page.screenshot(path=str(Path(os.environ["WS_SCREENSHOTS"])/f"detail-{width}.png"))
        page.locator("#item-folders .picker-plus").click()
        assert page.locator("#metadata-picker").is_visible()
        assert page.evaluate("window.eagleMobileBack()")
        assert not page.locator("#metadata-picker").is_visible()
        page.locator("#close-detail").click()
        page.evaluate("window.eagleMobileOpenSettings()")
        page.locator("#pref-gallery-video-limit").select_option("8")
        page.locator("#close-settings").click()
        assert page.evaluate("JSON.parse(localStorage.getItem('eagle-mobile-viewer.preferences.v1')).galleryVideoLimit")=="8"
        assert not errors,errors
        print(f"PASS {width}x{height}: decoded video, direct name/rating, wrapped tags, picker Back, video limit")
        context.close()
    browser.close()
