import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {makeFixture} from './mock.mjs';
test('all JS control IDs exist uniquely and module assets are served under the original CSP',async()=>{
 const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
 const js=await readFile(new URL('../public/app.js',import.meta.url),'utf8');
 const ids=[...html.matchAll(/\bid="([^"]+)"/g)].map(m=>m[1]);
 assert.equal(new Set(ids).size,ids.length);
 const wall=await readFile(new URL('../public/media-wall.mjs',import.meta.url),'utf8');
 for(const [,id] of (js+'\n'+wall).matchAll(/\$\('([^']+)'\)/g))assert(ids.includes(id),'missing DOM control: '+id);
 assert.match(html,/<script type="module" src="\/app\.js\?v=0\.8\.2"/);
 const f=await makeFixture();
 try{
   for(const asset of ['/','/app.js','/navigation.mjs','/gestures.mjs','/preferences.mjs','/fullscreen.mjs','/gif.mjs','/zoom.mjs','/gallery-order.mjs','/gallery-drag.mjs','/media-wall.mjs','/offline-api.mjs','/offline-sort.mjs','/mobile-sync-ui.mjs','/video-previews.mjs','/style.css']){
     const r=await fetch(f.url+asset);assert.equal(r.status,200,asset);
     assert.match(r.headers.get('content-security-policy'),/script-src 'self'/);
   }
 }finally{await f.close()}
});
