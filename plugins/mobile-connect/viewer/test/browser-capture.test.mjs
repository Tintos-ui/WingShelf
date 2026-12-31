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

test('Collect filters by intrinsic size, updates lazy images and skips stream manifests', async () => {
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
  assert.equal(first.length,3)
  assert.ok(matches(first[2],'Video',1080))
  assert.ok(!matches(first[2],'Image',0))
  assert.ok(!matches(first[1],'Image',1))
  nodes[0].naturalWidth = 1920
  nodes[0].naturalHeight = 1080
  nodes[1] = {tagName:'IMG',src:'/new.png'}
  const all = merge(first,scan(doc,{href:page}))
  assert.equal(all.length,4)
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
 assert.deepEqual(first.map(x=>x.url),[href,'https://gallery.example/watch.mp4?x=2'])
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
