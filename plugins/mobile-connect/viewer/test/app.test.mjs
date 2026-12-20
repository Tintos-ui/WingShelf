import test from 'node:test';
import assert from 'node:assert/strict';
import {makeFixture} from './mock.mjs';
test('auth, catalog, filters, full annotations, GIF original, video ranges, read-only and protected folders',async()=>{
 const f=await makeFixture();try{
  const req=(route,opts={})=>fetch(f.url+route,opts);
  assert.equal((await req('/api/items')).status,401);
  assert.equal((await req('/api/media/MOTION')).status,401);
  assert.equal((await req('/api/poster/MOTION')).status,401);
  assert.equal((await req('/api/connection')).status,401);
  const login=await req('/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:f.password})});
  assert.equal(login.status,200);const cookie=login.headers.get('set-cookie').split(';')[0];
  const get=(route,opts={})=>req(route,{...opts,headers:{cookie,...opts.headers}});
  const conn=await (await get('/api/connection')).json();assert.equal(conn.options[0].name,'WLAN');assert.equal(conn.options[0].url,'http://'+f.fixtureLanAddress+':'+new URL(f.url).port);assert(conn.options[0].matrix.length>=21);
  assert(!JSON.stringify(conn).includes(f.password));
  const cat=await (await get('/api/catalog')).json();assert.equal(cat.total,5);assert(!cat.tags.includes('Secret'));assert(!cat.folders.some(x=>x.id==='LOCKCHILD'));
  assert.equal((await (await get('/api/items?type=gif')).json()).total,1);
  assert.equal((await (await get('/api/items?tag=Nature&folder=NATURE')).json()).total,3);
  assert.equal((await (await get('/api/items?q=second%20line')).json()).total,1);
  assert.equal((await (await get('/api/items?limit=1&offset=1')).json()).items[0].id,'COAST');
  assert.match((await (await get('/api/item/MOUNTAIN')).json()).annotation,/\nComplete second line/);
  const gif=await get('/api/thumb/MOTION');assert.equal(gif.headers.get('content-type'),'image/gif');assert.equal(Buffer.from(await gif.arrayBuffer()).subarray(0,6).toString(),'GIF89a');
  const gifOriginal=await get('/api/media/MOTION');assert.equal(gifOriginal.headers.get('content-type'),'image/gif');
  const poster=await get('/api/poster/MOTION');assert.equal(poster.headers.get('content-type'),'image/jpeg');assert.equal((await get('/api/poster/CLIP')).headers.get('content-type'),'image/jpeg');
  assert.equal((await get('/api/poster/LOCKED')).status,404);
  const video=await get('/api/media/CLIP',{headers:{Range:'bytes=0-31'}});assert.equal(video.status,206);assert.equal((await video.arrayBuffer()).byteLength,32);assert.match(video.headers.get('content-range'),/^bytes 0-31\//);
  assert.equal((await get('/api/media/CLIP',{headers:{Range:'bytes=999999999-'}})).status,416);
  assert.equal((await get('/api/media/LOCKED')).status,404);
  assert.equal((await get('/api/item/update',{method:'POST'})).status,405);
  assert(f.calls.every(([method])=>method==='GET'));
  await get('/api/logout',{method:'POST'});assert.equal((await get('/api/items')).status,401);
 }finally{await f.close()}
});

test('large catalog pagination and combined filters through multiple Eagle pages',async()=>{
 const f=await makeFixture({extra:205});try{
   const login=await fetch(f.url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:f.password})});
   assert.equal(login.status,200);const cookie=login.headers.get('set-cookie').split(';')[0];
   const get=async route=>{const r=await fetch(f.url+route,{headers:{cookie}});assert.equal(r.status,200);return r.json()};
   const cat=await get('/api/catalog');assert.equal(cat.total,210);
   const p1=await get('/api/items?folder=NATURE&tag=Nature&type=image&limit=60&offset=0');
   const p2=await get('/api/items?folder=NATURE&tag=Nature&type=image&limit=60&offset=60');
   assert.equal(p1.total,208);assert.equal(p1.items.length,60);assert.equal(p2.items.length,60);
   assert.equal(new Set([...p1.items,...p2.items].map(x=>x.id)).size,120);
   const last=await get('/api/items?folder=NATURE&tag=Nature&type=image&limit=60&offset=180');
   assert.equal(last.items.length,28);assert.equal(last.items.at(-1).id,'EXTRA204');
   assert(f.calls.filter(([,route])=>route==='/api/item/list').length>=2);
 }finally{await f.close()}
});
