"""Regression coverage for v0.8.3, using synthetic media and simulated native acknowledgements."""
import os,sys,subprocess,tempfile
from pathlib import Path
from playwright.sync_api import sync_playwright

url=sys.argv[1]
with tempfile.TemporaryDirectory() as temp:
    thumb=Path(temp)/"frame.jpg"
    subprocess.run(["ffmpeg","-v","error","-i",str(Path(__file__).parent.parent/"fixtures/clip.mp4"),"-frames:v","1",str(thumb)],check=True)
    jpg=thumb.read_bytes()
    with sync_playwright() as pw:
        browser=pw.chromium.launch(executable_path=os.environ.get("CHROMIUM_PATH") or None,args=["--no-sandbox"])
        context=browser.new_context(viewport={"width":390,"height":840},is_mobile=True,has_touch=True,device_scale_factor=1)
        page=context.new_page()
        errors=[];frame_requests=[]
        page.on("pageerror",lambda e:errors.append(str(e)))
        status={"ready":True,"online":True,"syncing":False,"editing":True,"inlineEditing":True,"metadataBusy":True,"inlineBusy":False,"videoFrames":True,"ids":["MOUNTAIN","MOTION","CLIP"],"edits":{},"editRevision":0}
        page.route("**/__eagle_mobile/status",lambda r:r.fulfill(json=status))
        def frame(route):
            frame_requests.append(route.request.url)
            route.fulfill(body=jpg,content_type="image/jpeg")
        page.route("**/__eagle_mobile/frame/*",frame)
        page.goto(url+"/?native=1")
        page.evaluate("""() => {window.eagleMobileDeviceOrientation('portrait');document.addEventListener('click',e=>{const a=e.target.closest('a');if(a?.getAttribute('href')?.startsWith('eaglemobile://viewer/action')){e.preventDefault();window.testAction=window.eagleMobileTakeAction()}},false)}""")
        page.evaluate("window.eagleMobileRefreshStatus()")
        for item,initial in [("CLIP",5),("MOUNTAIN",2),("MOTION",4)]:
            if page.locator("#detail").is_visible():page.locator("#close-detail").click()
            page.locator(f"[data-item-id={item}] .tile-hit").tap()
            stars=page.locator("#rating-stars .rating-star")
            stars.nth(4).wait_for()
            page.wait_for_function("(rating)=>document.querySelector('.rating-caption')?.textContent===rating+'/5'",arg=initial)
            if item=="CLIP":
                video=page.locator("#media video")
                video.wait_for()
                assert video.evaluate("(v)=>v.paused && !v.autoplay && v.poster.endsWith('/__eagle_mobile/frame/CLIP')")
                page.wait_for_function("() => performance.getEntriesByType('resource').some(e=>e.name.endsWith('/__eagle_mobile/frame/CLIP'))")
                assert frame_requests,"real JPEG poster requested immediately"
                assert video.evaluate("(v)=>v.paused"),"poster must not start video"
            page.evaluate("window.savedStars=[...document.querySelectorAll('.rating-star')]")
            previous=initial
            for desired in ([2,4,5,4,0,1,3] if initial==4 else [4,2,5,4,0,1,3]):
                index=(desired or previous)-1
                star=stars.nth(index)
                star.scroll_into_view_if_needed()
                # A periodic pull completes between finger-down and release, without replacing the anchor.
                star.dispatch_event("pointerdown",{"pointerType":"touch"})
                page.evaluate("window.eagleMobileRefreshStatus()")
                assert page.evaluate("window.savedStars.every((s,i)=>s===document.querySelectorAll('.rating-star')[i])")
                star.dispatch_event("pointerup",{"pointerType":"touch"})
                star.tap()
                action=page.evaluate("window.testAction")
                assert action and action["ids"]==[item] and action["observed"]==previous and action["value"]==desired,(item,desired,action)
                status["editRevision"]+=1
                entry={"patch":{"rating":desired}}
                status["edits"][item]=entry
                page.evaluate("r=>window.eagleMobileInlineResult(r)",{"requestId":action["requestId"],"ok":True,"revision":status["editRevision"],"entry":entry})
                assert page.locator(".rating-star.filled").count()==desired
                assert stars.count()==5
                assert page.evaluate("window.savedStars.every((s,i)=>s===document.querySelectorAll('.rating-star')[i])")
                previous=desired
            print(f"PASS {item}: repeated ratings, four stars, clearing, pull-time repaint")
        annotation=page.locator("#field-annotation")
        annotation.scroll_into_view_if_needed()
        annotation.focus()
        annotation.fill("A new description")
        page.wait_for_function("document.querySelector('#detail').classList.contains('text-editing')")
        h=page.locator("#viewer").bounding_box()["height"]
        page.set_viewport_size({"width":390,"height":335})
        page.wait_for_timeout(150)
        assert page.locator("#detail").evaluate("(e)=>getComputedStyle(e).display!=='grid'")
        assert abs(page.locator("#viewer").bounding_box()["height"]-h)<2
        assert annotation.input_value()=="A new description"
        ys=page.locator(".rating-star").evaluate_all("(a)=>a.map(e=>e.getBoundingClientRect().y)")
        assert len(set(ys))==1,ys
        page.locator("#save-annotation").scroll_into_view_if_needed()
        assert page.locator("#save-annotation").is_visible() and page.locator("#cancel-annotation").is_visible()
        page.locator("#cancel-annotation").click()
        page.set_viewport_size({"width":840,"height":390})
        page.evaluate("window.eagleMobileDeviceOrientation('landscape')")
        page.wait_for_function("getComputedStyle(document.querySelector('#detail')).display==='grid'")
        assert not errors,errors
        print("PASS portrait keyboard resize, single-row stars, Save/Cancel and actual rotation")
        context.close();browser.close()
