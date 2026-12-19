from playwright.sync_api import sync_playwright
import sys, json, os, time
def wait(page,expression):
 for i in range(120):
  if page.evaluate(expression):return
  time.sleep(.05)
 raise AssertionError(expression)
url=sys.argv[1]
with sync_playwright() as pw:
 browser=pw.chromium.launch(executable_path=os.environ.get('CHROMIUM_PATH') or None,args=['--no-sandbox'])
 for width,height,native in [(390,840,True),(1366,800,False),(840,390,True)]:
  ctx=browser.new_context(viewport={'width':width,'height':height},is_mobile=native,has_touch=native,device_scale_factor=1)
  page=ctx.new_page();errors=[];page.on('pageerror',lambda e: errors.append(str(e)))
  if native: page.route('**/__eagle_mobile/status',lambda r:r.fulfill(json={'ready':True,'online':True,'syncing':False,'ids':['MOTION'],'time':1800000000000,'folders':{'MOVING':1}}))
  page.goto(url+('/?native=1' if native else '/'))
  page.locator('.tile').first.wait_for()
  assert page.locator('.tile').count()==5
  assert page.locator('.topbar').is_visible()!=native
  assert page.locator('#filter-open').is_visible()
  assert page.locator('#shuffle-gallery').is_visible()
  if native and width<=800:
   page.locator('#open-sidebar').click()
   assert page.locator('#sidebar').is_visible()
   page.mouse.click(width-10,height//2)
   assert not page.locator('#sidebar').is_visible() and not page.locator('#detail').is_visible()
  page.locator('#filter-open').click()
  assert page.locator('#filter-dialog').is_visible()
  if height>500: assert page.locator('#filter-dialog').bounding_box()['height']<height*.8
  page.locator('#filters [data-type=gif]').click()
  wait(page,"document.querySelectorAll('.tile').length===1")
  if os.environ.get('EMC_SCREENSHOTS'): page.screenshot(path=os.path.join(os.environ['EMC_SCREENSHOTS'],'filter-'+str(width)+'.png'))
  page.locator('#filter-done').click()
  assert page.locator('#active-filters').inner_text()=='GIFs'
  page.locator('#active-filters button').click()
  wait(page,"document.querySelectorAll('.tile').length===5")
  if native:
   page.locator('#filter-open').click();page.locator('#offline-only').click();page.locator('#filter-done').click()
   wait(page,"document.querySelectorAll('.tile').length===1")
   page.locator('#active-filters button').click();wait(page,"document.querySelectorAll('.tile').length===5")
  page.locator('#gallery-menu-open').click();page.locator('#gallery-pure-toggle').click()
  assert not page.locator('.tile .tile-copy').first.is_visible()
  page.locator('#gallery-menu-open').click();page.locator('#gallery-pure-toggle').click()
  assert page.locator('.tile .tile-copy').first.is_visible()
  page.locator('#gallery-menu-open').click();page.locator('#edit-gallery').click();assert page.locator('#selection-bar').is_visible();page.locator('#selection-done').click()
  if native:page.evaluate('window.eagleMobileOpenSettings()')
  else:page.locator('#settings').click()
  page.locator('#pref-spacing').select_option('seamless');page.locator('#pref-focus-controls').select_option('0')
  page.locator('#close-settings').click()
  assert page.locator('#gallery').evaluate("(el)=>getComputedStyle(el).columnGap")=='1px'
  if os.environ.get('EMC_SCREENSHOTS'): page.screenshot(path=os.path.join(os.environ['EMC_SCREENSHOTS'],'gallery-'+str(width)+'.png'))
  page.locator('[data-item-id=MOTION] .tile-hit').click();page.locator('#media img').wait_for()
  assert not page.locator('#gif-controls').is_visible()
  if native: assert 'Saved offline' in page.locator('#detail-offline-status').inner_text()
  page.locator('#fullscreen').click()
  wait(page,"document.querySelector('#detail').classList.contains('immersive')")
  assert not page.locator('#detail').evaluate("(e)=>e.classList.contains('focus-ui')")
  if native:
   # single tap waits until the double-tap detection window is over
   r=page.locator('#media').bounding_box();page.touchscreen.tap(r['x']+r['width']/2,r['y']+r['height']/2)
  else:
   r=page.locator('#media').bounding_box();page.mouse.click(r['x']+r['width']/2,r['y']+r['height']/2)
  wait(page,"document.querySelector('#detail').classList.contains('focus-ui')")
  page.locator('#exit-immersive').click()
  wait(page,"!document.querySelector('#detail').classList.contains('immersive')")
  page.locator('#close-detail').click()
  assert not page.locator('#detail').is_visible()
  assert not errors,errors
  print(f'PASS {width}x{height}: native={native}; menus, filter, spacing, focus, status, organize')
  ctx.close()
 browser.close()
