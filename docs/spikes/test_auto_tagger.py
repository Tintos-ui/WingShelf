"""Use synthetic assets only, intercept all traffic and test the same packaged page."""
import base64
from pathlib import Path
import os
from urllib.parse import urlsplit
from playwright.sync_api import sync_playwright, expect

src=Path('apps/mobile-viewer/app/src')
origin='https://tagger.invalid'
types={'mjs':'text/javascript','html':'text/html','png':'image/png','jpg':'image/jpeg','webp':'image/webp','webm':'video/webm','mp4':'video/mp4','gif':'image/gif'}
with sync_playwright() as pw:
    for engine in [pw.chromium,pw.firefox]:
        options={'executable_path':os.getenv('CHROMIUM')} if engine==pw.chromium else {}
        browser=engine.launch(**options)
        page=browser.new_page(viewport={'width':360,'height':740},has_touch=True)
        page.set_default_timeout(15000)
        faults=[]
        page.on('pageerror',lambda err:faults.append(str(err)))
        fail=['/tagger/B.jpg']
        def serve(route):
            path=urlsplit(route.request.url).path
            if not route.request.url.startswith(origin+'/') or '..' in path:
                faults.append('Unexpected request');route.abort();return
            if path in fail:
                fail.clear();route.fulfill(status=404);return
            file=src/('debug' if path.startswith('/tagger/') else 'main')/'assets'/path[1:]
            data=file.read_bytes() if file.is_file() else base64.b64decode(Path(str(file)+'.b64').read_bytes())
            route.fulfill(body=data,content_type=types[file.suffix[1:]])
        page.route('**/*',serve)
        page.goto(origin+'/tagger/index.html')
        def tap(label):
            page.get_by_role('button',name=label,exact=True).tap()
        tap('Select six')
        tap('Preview selection')
        expect(page.locator('#status')).to_contain_text('6 / 6')
        tap_button=page.locator('article').nth(1).get_by_role('button',name='Retry')
        tap_button.tap()
        expect(page.locator('#status')).to_contain_text('6 / 6')
        print(engine.name,browser.version,page.locator('article h2').all_inner_texts(),page.locator('article').evaluate_all("els=>els.map(e=>e.querySelectorAll('canvas').length)"),faults,flush=True)
        assert page.locator('article').evaluate_all("els=>els.map(e=>e.querySelectorAll('canvas').length)")==[1,1,3,3,3,3]
        if os.getenv('TAGGER_SHOT'):page.screenshot(path=os.environ['TAGGER_SHOT']+'/'+engine.name+'.png')
        assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
        page.get_by_role('button',name='Measure',exact=False).tap()
        first=page.locator('article').first
        expect(first.locator('input')).to_have_value('red')
        expect(page.locator('article').nth(1).locator('input')).to_have_value('blue')
        first.locator('input').fill('red, warm')
        first.get_by_role('button',name='Apply to sample').tap()
        expect(first.locator('p').first).to_contain_text('Sample, red, warm')
        tap('Undo last edit')
        tap('Preview selection')
        expect(first.locator('p').first).not_to_contain_text('warm')
        expect(page.locator('#status')).to_contain_text('6 / 6')
        tap('New selection')
        page.locator('summary').tap()
        page.locator('#parallel').select_option('2')
        page.locator('#frames').select_option('5')
        tap('Show preset JSON')
        assert '"frames":5' in page.locator('#json').input_value()
        page.locator('#json').fill('{"remote":"not allowed"}')
        tap('Use pasted preset')
        expect(page.locator('#notice')).to_contain_text('Invalid preset')
        page.locator('summary').tap()
        page.evaluate('''() => {
            const orig=window.fetch
            window.fetch=(...args)=>new Promise((resolve,reject)=>{
              const t=setTimeout(()=>orig(...args).then(resolve,reject),800)
              args[1].signal.addEventListener('abort',()=>{clearTimeout(t);reject(Error('cancel'))},{once:true})
            })
        }''')
        tap('Preview selection')
        tap('Cancel')
        expect(page.locator('article canvas')).to_have_count(0)
        tap('Resume')
        expect(page.locator('#status')).to_contain_text('6 / 6')
        expect(page.locator('article').nth(2).locator('canvas')).to_have_count(5)
        page.locator('article').last.get_by_role('button',name='Skip').click()
        expect(page.get_by_role('button',name='Measure 5 locally')).to_be_visible()
        tap('Measure 5 locally')
        second=page.locator('article').nth(1)
        for row in [first,second]:
            row.get_by_role('button',name='Include in batch').tap()
        submit=page.get_by_role('button',name='Apply to 2 reviewed samples')
        expect(submit).to_be_visible()
        first.locator('input').fill('warm')
        expect(submit).to_be_hidden()
        first.get_by_role('button',name='Include in batch').tap()
        submit.tap()
        expect(page.locator('#status')).to_contain_text('2 applied')
        expect(page.locator('article').nth(2).locator('h2')).to_contain_text('review')
        tap('Undo last edit')
        tap('Preview selection')
        expect(page.locator('#status')).to_contain_text('6 / 6')
        expect(first.locator('p').first).not_to_contain_text('warm')
        expect(second.locator('p').first).not_to_contain_text('blue')
        assert not faults,faults
        browser.close()
