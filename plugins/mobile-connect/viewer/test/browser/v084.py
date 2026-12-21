"""Mobile search UI, saved profile persistence via simulated native bridge, and tag management."""
import os,sys
from playwright.sync_api import sync_playwright
url=sys.argv[1]
with sync_playwright() as pw:
    browser=pw.chromium.launch(executable_path=os.environ.get("CHROMIUM_PATH") or None,args=["--no-sandbox"])
    context=browser.new_context(viewport={"width":390,"height":840},is_mobile=True,has_touch=True,device_scale_factor=1)
    page=context.new_page();errors=[]
    page.on("pageerror",lambda e:errors.append(str(e)))
    status={"ready":True,"online":True,"syncing":False,"editing":True,"inlineEditing":True,"metadataBusy":False,"ids":["COAST","MOTION"],"edits":{},"editRevision":0,"libraryKey":"demo"}
    data={"organization":{"groups":[{"id":"G","name":"Scenes","color":"blue","tags":["Nature","Color"]}],"counts":{"Nature":3,"Color":1,"Motion":2},"recent":["Motion"],"starred":["Nature"],"canManage":True,"globalAllowed":True},"searches":[],"favorites":[]}
    page.route("**/__eagle_mobile/status",lambda r:r.fulfill(json=status))
    page.route("**/__eagle_mobile/organization*",lambda r:r.fulfill(json=data))
    page.goto(url+"/?native=1")
    page.evaluate("""() => document.addEventListener('click',e=>{const a=e.target.closest('a');if(a?.getAttribute('href')?.startsWith('eaglemobile://viewer/action')){e.preventDefault();window.testAction=window.eagleMobileTakeAction()}},false)""")
    page.locator("#gallery .tile").first.wait_for()
    page.evaluate("window.eagleMobileRefreshStatus()")
    page.locator("#filter-open").tap()
    page.locator("#filter-tags .org-row").filter(has_text="Nature").get_by_role("button",name="+ Include").tap()
    page.locator("#filter-tags .org-row").filter(has_text="Color").get_by_role("button",name="+ Include").tap()
    page.locator("#filter-done").tap()
    page.wait_for_function("() => document.querySelectorAll('#gallery [data-item-id]').length===1 && document.querySelector('#gallery [data-item-id]').dataset.itemId==='COAST'")
    page.locator("#filter-open").tap()
    page.locator("#filter-match").select_option("any")
    page.locator("#filter-tags .org-row").filter(has_text="Color").get_by_role("button",name="− Exclude").tap()
    page.locator("#filter-done").tap()
    page.wait_for_function("() => document.querySelectorAll('#gallery [data-item-id]').length===2 && !document.querySelector('#gallery [data-item-id=COAST]')")
    page.locator("#filter-open").tap()
    page.locator("#filter-minRating").select_option("4")
    page.locator("#filter-done").tap()
    page.wait_for_function("() => document.querySelectorAll('#gallery [data-item-id]').length===1 && document.querySelector('#gallery [data-item-id=FOREST]')")
    page.locator("#open-sidebar").tap()
    page.locator("#saved-open").tap()
    page.locator("#saved-name").fill("Nature without Color")
    page.locator("#saved-add").tap()
    action=page.evaluate("window.testAction");assert action["kind"]=="searches-save" and action["searches"][0]["filter"]["exclude"]==["Color"],action
    data["searches"]=action["searches"]
    page.evaluate("window.eagleMobileOrganizationResult({kind:'searches-save',ok:true})")
    page.get_by_role("button",name="Nature without Color").wait_for()
    page.locator("#saved-close").tap()
    page.locator("#filter-open").tap();page.locator("#clear").tap();page.locator("#filter-done").tap()
    page.wait_for_function("() => document.querySelectorAll('#gallery [data-item-id]').length===5")
    page.locator("#open-sidebar").tap();page.locator("#saved-open").tap()
    page.get_by_role("button",name="Nature without Color").tap()
    page.wait_for_function("() => document.querySelectorAll('#gallery [data-item-id]').length===1 && document.querySelector('#gallery [data-item-id=FOREST]')")
    page.locator("#open-sidebar").tap();page.locator("#tag-manager-open").tap()
    page.get_by_role("button",name="Scenes · 2").tap()
    page.locator("#manager-name").fill("Landscapes");page.locator("#manager-save").tap()
    action=page.evaluate("window.testAction");assert action["command"]["name"]=="Landscapes" and action["command"]["base"]["name"]=="Scenes",action
    page.evaluate("window.eagleMobileOrganizationResult({kind:'tag-command',ok:true})")
    assert not errors,errors
    print("PASS mobile AND/OR/NOT, rating, saved filters and tag group editing gesture")
    context.close();browser.close()
