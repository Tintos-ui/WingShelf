import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import { collectLinks, intentFor } from '../../../../apps/browser-capture/capture.mjs'

test('Web capture requests only active-tab access and preserves an explicit target', () => {
  const manifest = JSON.parse(readFileSync(new URL('../../../../apps/browser-capture/manifest.json', import.meta.url)))
  assert.deepEqual(manifest.permissions, ['activeTab', 'scripting'])
  assert.deepEqual(manifest.browser_specific_settings.gecko.data_collection_permissions.required,['browsingActivity','websiteContent'])
  assert.equal(manifest.host_permissions, undefined)
  assert.equal(manifest.content_scripts, undefined)
  const link = {url:'https://assets.example/media.jpg?width=1&quality=2', source:'https://a.example/path', title:'#Intent;package=test;end'}
  const intent = intentFor(link)
  assert.match(intent, /^intent:\/\/capture\?[^#]+#Intent;scheme=wingshelf;package=de\.eaglemobile\.viewer;end$/)
  assert.deepEqual(Object.fromEntries(new URL(intent).searchParams), link)
})

test('Web capture lists the current responsive source once, removes fragments and bounds candidates', () => {
  const page = 'https://a.example/album?tab=2#local'
  const doc = {baseURI: page, title: 'Album', querySelectorAll: () => [
    {tagName:'IMG', currentSrc:'/full.jpg#one', src:'/preview.jpg', alt:'Sample'},
    {tagName:'IMG', src:'/full.jpg'},
    {tagName:'IMG', src:'data:image/png;base64,xyz'},
    {tagName:'VIDEO', src:'blob:https://a.example/tmp'},
    {tagName:'SOURCE', src:'https://cdn.example/clip.mp4'},
    {tagName:'IMG', src:'https://127.0.0.1/x'},
    {tagName:'META', content:'https://name:password@other.example/private'}
  ]}
  const inspect = Function('document', 'location', 'return ('+collectLinks.toString()+')()')
  const found = inspect(doc, {href:page})
  assert.deepEqual(found.map(x=>x.url), ['https://a.example/album?tab=2','https://a.example/full.jpg','https://cdn.example/clip.mp4'])
  assert.equal(found[1].title,'Sample')
  assert.ok(found.every(x=>x.source==='https://a.example/album'))
  assert.equal(inspect(doc, {href:'http://a.example'}), null)
  doc.querySelectorAll = () => Array.from({length:2000}, (_,index)=>({tagName:'IMG',src:'/'+index+'.jpg'}))
  assert.equal(inspect(doc,{href:page}).length,81)
})

test('Collect filters by intrinsic size, updates lazy images and labels public manifests', async () => {
  const { matches, merge } = await import('../../../../apps/browser-capture/capture.mjs')
  const page = 'https://photos.example/album?q=42'
  const nodes = [
    {tagName:'IMG',src:'/lazy.gif'},
    {tagName:'VIDEO',currentSrc:'/clip.mp4',videoWidth:720,videoHeight:1280},
    {tagName:'VIDEO',src:'/stream.m3u8?t=1'},
    {tagName:'SOURCE',src:'/stream.mpd'},
    {tagName:'IMG',src:'/bad%0d.jpg'}
  ]
  const doc = {baseURI:page,title:'Album',querySelectorAll:()=>nodes}
  const scan = Function('document','location','return ('+collectLinks.toString()+')()')
  const first = scan(doc,{href:page})
  assert.equal(first.length,5)
  assert.deepEqual(first.slice(3).map(item=>item.manifest),['HLS','DASH'])
  assert.ok(matches(first[2],'Video',1080))
  assert.ok(!matches(first[2],'Image',0))
  assert.ok(!matches(first[1],'Image',1))
  nodes[0].naturalWidth = 1920
  nodes[0].naturalHeight = 1080
  nodes[1] = {tagName:'IMG',src:'/new.png'}
  const all = merge(first,scan(doc,{href:page}))
  assert.equal(all.length,6)
  assert.ok(matches(all[1],'Image',1920))
  assert.throws(()=>merge(first,scan(doc,{href:page+'2'})))
})

test('Only a small reviewed selection from one page can enter a batch intent', async () => {
  const { batchIntent } = await import('../../../../apps/browser-capture/capture.mjs')
  const links = Array.from({length:13},(_,i)=>({source:'https://a.example/',title:'A #Intent;&'+i,url:'https://a.example/'+i+'.mp4?x=1&y=2'}))
  const params = new URL(batchIntent(links.slice(0,2),'Notes & #')).searchParams
  assert.deepEqual(params.getAll('url'), links.slice(0,2).map(link=>link.url))
  assert.deepEqual(params.getAll('title'), links.slice(0,2).map(link=>link.title))
  assert.equal(params.get('description'),'Notes & #')
  assert.throws(()=>batchIntent([]))
  assert.throws(()=>batchIntent(links))
  assert.throws(()=>batchIntent([links[0],{...links[1],source:'https://b.example/'}]))
  assert.throws(()=>batchIntent(links.slice(0,10).map(link=>({...link,url:link.url+'x'.repeat(3800)}))))
})

test('decoded items enrich earlier metadata even at capacity and survive lazy eviction',async()=>{
  const {matches,merge}=await import('../../../../apps/browser-capture/capture.mjs')
  const href='https://gallery.example/album'
  const nodes=[{tagName:'META',content:'/hero.jpg'},
    {tagName:'META',content:'/clip.mp4',getAttribute:()=>'og:video'},
    ...Array.from({length:78},(_,i)=>({tagName:'IMG',src:'/'+i+'.jpg'}))]
  const doc={baseURI:href,title:'Album',querySelectorAll:()=>nodes}
  const scan=Function('document','location','return ('+collectLinks.toString()+')()')
  const first=scan(doc,{href})
  nodes.push({tagName:'IMG',src:'/hero.jpg',naturalWidth:4096,naturalHeight:2160},
    {tagName:'VIDEO',src:'/clip.mp4',videoWidth:1280,videoHeight:720})
  const decoded=scan(doc,{href})
  assert.equal(decoded.length,81)
  assert.ok(matches(decoded[1],'Image',4096))
  assert.ok(matches(decoded[2],'Video',720))
  assert.deepEqual(merge(decoded,first),decoded)
})

test('dynamic reels distinguish video files from streams and embedded player metadata',()=>{
 const href='https://gallery.example/reel/12'
 const nodes=[{tagName:'VIDEO',currentSrc:'blob:https://gallery.example/id',poster:'/poster.jpg'},
   {tagName:'VIDEO',src:'/show.m3u8?x=1'}, {tagName:'SOURCE',src:'/index.mpd'},
   {tagName:'META',getAttribute:()=> 'og:video',content:'/embed/123'},
   {tagName:'A',href:'/watch.mp4?x=2'}, {tagName:'A',href:'/other'}, {tagName:'A',href:'http://host.example/x.mp4'},
   {tagName:'VIDEO',src:'/chunk.m4s'}, {tagName:'VIDEO',src:'/file.mp4?bytestart=30&byteend=60'}]
 const doc={baseURI:href,title:'Reel',querySelectorAll:()=>nodes}
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const first=scan(doc,{href})
 assert.deepEqual(first.map(x=>x.url),[href,'https://gallery.example/show.m3u8?x=1','https://gallery.example/index.mpd','https://gallery.example/watch.mp4?x=2'])
 assert.ok(first[0].blockedVideo)
 nodes.push({tagName:'SOURCE',src:'/new.webm'}, {tagName:'META',getAttribute:()=> 'og:video:secure_url',content:'/preview.mp4'})
 assert.deepEqual(scan(doc,{href}).slice(-2).map(x=>x.kind),['Video','Video'])
})

test('late reel links at capacity preserve selection and picked photos', async()=>{
  const {merge} = await import('../../../../apps/browser-capture/capture.mjs')
  const previous = [{kind:'Page',url:'https://a.example/'}, ...Array.from({length:80},(_,i)=>({kind:'Image',url:'https://a.example/'+i,picked:i===79}))]
  const next = merge(previous,[previous[0],{kind:'Video',url:'https://a.example/new.mp4'}],new Set([previous[79].url]))
  assert.equal(next.length,81)
  assert.deepEqual(next.slice(-3).map(x=>x.url),['https://a.example/78','https://a.example/79','https://a.example/new.mp4'])
})

test('capture 107: only the current public post, ordered carousel and complete file candidates',async()=>{
 const href='https://www.instagram.com/p/A_b-23/?x=1'
 const slide={video_versions:[{url:'https://cdn.example/movie.mp4?range=4'},{url:'https://cdn.example/movie.mp4?key=a&x=2'}]}
 const post={code:'A_b-23',user:{is_private:false},carousel_media:[{display_url:'https://cdn.example/photo.jpg'},slide]}
 const script={type:'application/json',textContent:JSON.stringify([{...post,code:'other',carousel_media:[{display_url:'https://cdn.example/other.jpg'}]},post])}
 const doc={baseURI:href,title:'Post',querySelectorAll:q=>q.startsWith('script')?[script]:[]}
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const items=scan(doc,{href}).slice(1)
 assert.deepEqual(items.map(x=>x.url),['https://cdn.example/photo.jpg','https://cdn.example/movie.mp4?key=a&x=2'])
 const {captureLink}=await import('../../../../apps/browser-capture/capture.mjs')
 const uri=new URL(captureLink(items))
 assert.equal(uri.protocol,'wingshelf:')
 assert.deepEqual(uri.searchParams.getAll('url'),items.map(x=>x.url))
 assert.equal(uri.searchParams.get('source'),href.split('?')[0])
 for(const user of [{is_private:true},{}]){
  script.textContent=JSON.stringify({...post,user})
  assert.equal(scan(doc,{href}).length,1)
 }
 script.textContent=JSON.stringify(post)
 assert.equal(scan(doc,{href:'https://instagram.com.evil.example/p/A_b-23/'}).length,1)
 script.type='application/ld+json'
 script.textContent=JSON.stringify({'@type':'VideoObject',contentUrl:'https://cdn.example/clip',url:href})
 assert.equal(scan(doc,{href})[1].url,'https://cdn.example/clip')
 script.textContent=JSON.stringify({'@type':'VideoObject',contentUrl:'https://cdn.example/clip',url:'https://www.instagram.com/p/different/'})
 assert.equal(scan(doc,{href}).length,1)
})

test('capture 107: direct video sources and typed links, no blob or encrypted fallback',()=>{
 const href='https://gallery.example/page'
 const nodes=[{tagName:'VIDEO',currentSrc:'/current',src:'/inactive.mp4'},
   {tagName:'SOURCE',src:'/child',parentElement:{tagName:'VIDEO'}},
   {tagName:'A',href:'/typed',type:'video/mp4'},
   {tagName:'SOURCE',src:'/hidden.mp4',parentElement:{currentSrc:'blob:video'}},
   {tagName:'VIDEO',src:'/encrypted.mp4',mediaKeys:{}}]
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const items=scan({baseURI:href,title:'Post',querySelectorAll:q=>q.startsWith('script')?[]:nodes},{href})
 assert.deepEqual(items.slice(1).map(x=>new URL(x.url).pathname),['/current','/child','/typed'])
 assert.ok(items[0].blockedVideo)
})

test('post identity includes query and a selected second slide keeps carousel order',()=>{
 const href='https://gallery.example/watch?id=123'
 const script={type:'application/ld+json',textContent:JSON.stringify({'@type':'VideoObject',url:'https://gallery.example/watch?id=456',contentUrl:'https://cdn.example/wrong'})}
 const doc={baseURI:href,title:'Post',querySelectorAll:q=>q.startsWith('script')?[script]:[]}
 const scan=Function('document','location','globalThis','return ('+collectLinks.toString()+')()')
 assert.equal(scan(doc,{href},{}).length,1)
 const urls=[1,2,3].map(i=>'https://cdn.example/'+i+'.mp4')
 script.textContent=JSON.stringify(urls.map(contentUrl=>({'@type':'VideoObject',url:href,contentUrl})))
 const second={kind:'Video',url:urls[1],source:href,title:'Second'}
 const state={__wingShelfChoice107:{page:href,stop(){},choice:{options:[second]}}}
 const rows=scan(doc,{href},state).slice(1)
 assert.deepEqual(rows.map(r=>r.url),urls)
 assert.ok(rows[1].picked)
})

test('watch-page player must offer a direct URL, never a guessed poster replacement',()=>{
 const href='https://www.redgifs.com/watch/demo'
 const video={tagName:'VIDEO',currentSrc:'https://cdn.example/asset',poster:'/poster.jpg',
  getBoundingClientRect:()=>({width:200,height:200,top:1,bottom:201,left:0,right:200})}
 const scan=Function('document','location','innerHeight','innerWidth','return ('+collectLinks.toString()+')()')
 const inspect=()=>scan({baseURI:href,title:'Test',querySelectorAll:q=>q.startsWith('script')?[]:[video]},{href},640,360)
 assert.equal(inspect()[1].post,true)
 video.currentSrc='blob:https://www.redgifs.com/demo'
 assert.equal(inspect().length,1)
 assert.ok(inspect()[0].blockedVideo)
})

test('Unsupported URL, missing scan and navigation are separate outcomes', async () => {
  const { merge } = await import('../../../../apps/browser-capture/capture.mjs')
  const prior = [{url:'https://gallery.example/one'}]
  const pick = Function('document','location','expected','return ('+collectLinks.toString()+')("pick",expected)')
  assert.equal(pick({}, {href:'https://gallery.example/elsewhere'}, prior[0].url),'Page changed')
  assert.equal(pick({}, {href:'http://gallery.example/'}, prior[0].url),null)
  assert.throws(()=>merge([{...prior[0],kind:'Video'}],[{...prior[0],kind:'Page'}]),/Page changed/)
  assert.throws(()=>merge(prior,null),/Unsupported page/)
  assert.throws(()=>merge(prior,undefined),/Scan unavailable/)
  assert.throws(()=>merge(prior,[]),/Scan unavailable/)
  assert.throws(()=>merge(prior,[{url:'https://gallery.example/two'}]),/Page changed/)
})

test('An HTTPS media document is a selectable file only with matching document type and element', () => {
  const inspect = Function('document','location','return ('+collectLinks.toString()+')()')
  for(const [contentType,tagName,kind] of [['video/mp4','VIDEO','Video'],['image/jpeg','IMG','Image']]){
    const href='https://gallery.example/content?id=4'
    const element={tagName,currentSrc:href}
    const scan = type=>inspect({contentType:type,baseURI:href,querySelectorAll:()=>[element]}, {href})
    assert.deepEqual(scan(contentType).map(x=>[x.kind,x.url]),[[kind,href]])
    assert.equal(scan('text/html')[0].kind,'Page')
    if(tagName==='VIDEO'){
      element.mediaKeys={}
      assert.equal(scan(contentType)[0].kind,'Page')
      assert.ok(scan(contentType)[0].blockedVideo)
    }
  }
})

test('Capture rejects declared manifests, chunk sources and HTML even on MP4-looking links',()=>{
 const href='https://demo.example/'
 const nodes=[
   {tagName:'A',type:'text/html',href:'/embed.mp4'},
   {tagName:'SOURCE',type:'application/vnd.apple.mpegurl',src:'/playlist.mp4'},
   {tagName:'SOURCE',type:'application/dash+xml',src:'/dash'},
   {tagName:'VIDEO',currentSrc:'https://demo.example/playlist.mp4',
     querySelectorAll:()=>[{src:'https://demo.example/playlist.mp4',type:'application/x-mpegURL'}]},
   {tagName:'A',type:'video/mp4; codecs="avc1.42E01E"',href:'/complete'},
   {tagName:'A',href:'/chunk.m4s'}, {tagName:'A',href:'/file.mp4?segment=2'}]
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const results=scan({baseURI:href,querySelectorAll:()=>nodes},{href})
 assert.deepEqual(results.slice(1).map(i=>i.url),[href+'complete'])
 assert.ok(results[0].blockedVideo)
})

test('A tainted frame falls back to the already loaded poster, then a rescan prefers a decoded frame',async()=>{
 const {merge}=await import('../../../../apps/browser-capture/capture.mjs')
 const href='https://demo.example/'
 const poster={complete:true,naturalWidth:50,naturalHeight:80,src:href+'poster.jpg'}
 const video={tagName:'VIDEO',currentSrc:href+'a.mp4',videoWidth:320,videoHeight:180,readyState:2,poster:poster.src}
 let taint=true
 const doc={baseURI:href,images:[poster],querySelectorAll:()=>[video],createElement:()=>{
   let drawn
   return {getContext:()=>({drawImage:img=>{drawn=img}}),toDataURL:()=>{
     if(taint && drawn===video) throw Error('SecurityError')
     return drawn===poster?'poster':'frame'
   }}
 }}
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const first=scan(doc,{href})
 assert.equal(first[1].thumbnail,'poster')
 assert.equal(first[1].poster,true)
 assert.equal(first[1].url,video.currentSrc)
 assert.equal(first[1].width,320)
 taint=false
 const better=merge(first,scan(doc,{href}))
 assert.equal(better[1].thumbnail,'frame')
 assert.equal(better[1].poster,false)
 assert.equal(merge(better,first)[1].thumbnail,'frame')
})

test('public manifest links are labelled, private players and parts stay excluded',()=>{
 const href='https://photos.example/index'
 const nodes=[{tagName:'A',href:'/show.mpd',type:'application/dash+xml'},
   {tagName:'A',href:'/show.m3u8?x=1'}, {tagName:'VIDEO',src:'/drm.mpd',mediaKeys:{}},
   {tagName:'SOURCE',src:'/hidden.mpd',parentElement:{currentSrc:'blob:https://photos.example/tmp'}},
   {tagName:'A',href:'/part.m4s'}, {tagName:'A',href:'/partial.mpd?range=123'}]
 const scan=Function('document','location','return ('+collectLinks.toString()+')()')
 const items=scan({baseURI:href,title:'Synthetic',querySelectorAll:()=>nodes},{href})
 assert.deepEqual(items.slice(1).map(x=>x.manifest),['DASH','HLS'])
 assert.ok(items[0].blockedVideo)
})
