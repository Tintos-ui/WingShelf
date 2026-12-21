import test from 'node:test';
import assert from 'node:assert/strict';
import {mkdtemp,readFile,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import {MobilePairing} from '../mobile-pairing.mjs';
import {makeFixture} from './mock.mjs';

test('single-use expiring pairing code; persistent hashed tokens; per-library scope; revoke persists',async()=>{
 const root=await mkdtemp(path.join(tmpdir(),'emc-mobile-'));
 const file=path.join(root,'devices.json');let now=1000;
 const options={file,libraryRoot:path.join(root,'Demo.library'),now:()=>now};
 try{
  const registry=new MobilePairing(options);
  assert.throws(()=>registry.pair('0'.repeat(64),'Phone'),{status:401});
  const expired=registry.issue();now=expired.expires;assert.throws(()=>registry.pair(expired.value,'Phone'),{status:401});
  const invalidated=registry.issue();const active=registry.issue();
  assert.throws(()=>registry.pair(invalidated.value,'Phone'),{status:401});
  const p=registry.pair(active.value,'Pixel');assert.throws(()=>registry.pair(active.value,'Again'),{status:401});
  const fileText=await readFile(file,'utf8');assert(!fileText.includes(p.token));assert(!fileText.includes(active.value));assert(!fileText.includes(options.libraryRoot));
  const req={headers:{authorization:'Bearer '+p.token}};
  const restored=new MobilePairing(options);
  assert.equal(restored.authenticate(req).device.id,p.deviceId);
  assert.equal(restored.status(restored.authenticate(req).device).serverId,p.serverId);
  assert.deepEqual(restored.list().map(d=>d.name),['Pixel']);
  const other=new MobilePairing({...options,libraryRoot:path.join(root,'Other.library')});assert.equal(other.authenticate(req).device,null);assert.equal(other.list().length,0);
  now+=31000;restored.touch(restored.authenticate(req).device);assert.equal(restored.list()[0].lastSeen,now);
  restored.revoke(p.deviceId);assert.equal(new MobilePairing(options).authenticate(req).device,null);
 }finally{await rm(root,{recursive:true,force:true})}
});
for(const testMode of [true,false])test('Android HTTP pairing/status/auth, revoke, and unchanged browser access: testMode='+testMode,async()=>{
 const f=await makeFixture({testMode,mobileFactory:libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot})});
 try{
  const get=(route,opts)=>fetch(f.url+route,opts);
  const post=(route,data,headers={})=>get(route,{method:'POST',headers:{'Content-Type':'application/json',...headers},body:JSON.stringify(data)});
  assert.equal((await get('/api/mobile/status')).status,401);
  assert.equal((await get('/api/mobile/revoke',{method:'POST'})).status,testMode?405:401);
  const code=f.mobile.issue().value;
  assert.equal((await post('/api/mobile/pair',{code,name:'Pixel'},{Origin:'http://not-the-server'})).status,403);
  const p=await post('/api/mobile/pair',{code,name:'Pixel'});assert.equal(p.status,200);const data=await p.json();
  assert.equal((await post('/api/mobile/pair',{code,name:'Pixel'})).status,401);
  const headers={authorization:'Bearer '+data.token};
  const status=await get('/api/mobile/status',{headers});assert.equal(status.status,200);assert.equal((await status.json()).readOnly,true);
  const cookie={cookie:'eagle_device='+data.token};
  assert.deepEqual(await(await get('/api/session',{headers:cookie})).json(),{testMode,authenticated:true,paired:true});
  assert.equal((await get('/api/items',{headers:cookie})).status,200);
  assert.equal((await get('/api/media/MOTION',{headers:cookie})).status,200);
  assert.equal((await get('/api/media/LOCKED',{headers:cookie})).status,404);
  const head=await get('/api/media/CLIP',{method:'HEAD',headers});
  assert.equal(head.status,200);assert.match(head.headers.get('etag'),/^"[a-f0-9-]+"$/);assert.match(head.headers.get('content-type'),/^video\//);
  const bytes=await get('/api/media/CLIP',{headers:{...headers,Range:'bytes=0-31'}});
  assert.equal(bytes.status,206);assert.equal(bytes.headers.get('etag'),head.headers.get('etag'));
  assert.equal((await bytes.arrayBuffer()).byteLength,32);
  assert.equal((await get('/api/media/LOCKED',{method:'HEAD',headers})).status,404);
  assert.equal((await post('/api/item/update',{id:'MOTION'},cookie)).status,405);
  f.mobile.revoke(data.deviceId);
  assert.equal((await get('/api/mobile/status',{headers})).status,401);
  assert.equal((await get('/api/items',{headers:cookie})).status,401);
  assert.equal((await (await get('/api/session',{headers:cookie})).json()).authenticated,false);
  assert.equal((await get('/api/items')).status,testMode?200:401);
  assert(f.calls.every(([method])=>method==='GET'));
 }finally{await f.close()}
});

test('update HTTP endpoints require a live paired device, prevent arbitrary APK selection and revoke access',async()=>{
 const actual=Buffer.from('signed example APK'),version='0.7.5',hash='a'.repeat(64);
 const f=await makeFixture({testMode:true,mobileFactory:libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot}),updateSource:{
   status:()=>({available:true,desktopVersion:version,manifest:'test',signature:'test'}),
   apk:(v,h)=>v===version&&h===hash?actual:null
 }});
 try{
  const get=(route,headers={})=>fetch(f.url+route,{headers});
  const route='/api/mobile/update/apk?version='+version+'&sha256='+hash;
  assert.equal((await get('/api/mobile/update/status')).status,401);assert.equal((await get(route)).status,401);
  const p=f.mobile.pair(f.mobile.issue().value,'Test device'),headers={authorization:'Bearer '+p.token};
  assert.equal((await(await get('/api/mobile/update/status',headers)).json()).desktopVersion,version);
  assert.equal((await get(route+'&ignored=path',headers)).status,200);
  assert.deepEqual(Buffer.from(await(await get(route,headers)).arrayBuffer()),actual);
  assert.equal((await get('/api/mobile/update/apk?version=../../x&sha256='+hash,headers)).status,404);
  assert.equal((await get('/api/mobile/update/apk?version='+version+'&sha256='+hash.slice(1),headers)).status,404);
  assert.equal((await fetch(f.url+route,{method:'POST',headers})).status,404);
  f.mobile.revoke(p.deviceId);assert.equal((await get(route,headers)).status,401);
 }finally{await f.close()}
});

test('paired-only production keeps existing device credentials, blocks all legacy browser access and retains native assets',async()=>{
 const f=await makeFixture({pairedOnly:true,testMode:true,mobileFactory:libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot})});
 try{
  const get=(route,headers={})=>fetch(f.url+route,{headers});
  for(const endpoint of ['/','/app.js','/api/catalog','/api/items','/api/media/MOTION','/api/poster/CLIP','/api/mobile/sync/catalog']){
    assert.equal((await get(endpoint)).status,401,endpoint);
  }
  assert.equal((await fetch(f.url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:f.password})})).status,404);
  const p=f.mobile.pair(f.mobile.issue().value,'Test device'),cookie={cookie:'eagle_device='+p.token},bearer={authorization:'Bearer '+p.token};
  assert.deepEqual(await(await get('/api/session',cookie)).json(),{testMode:false,authenticated:true,paired:true});
  for(const endpoint of ['/?native=1','/app.js','/style.css','/api/items','/api/poster/CLIP','/api/media/CLIP'])assert.equal((await get(endpoint,cookie)).status,200,endpoint);
  assert.equal((await get('/api/mobile/sync/catalog',bearer)).status,200);
  assert.equal((await get('/api/media/LOCKED',cookie)).status,404);
  f.mobile.revoke(p.deviceId);assert.equal((await get('/?native=1',cookie)).status,401);
 }finally{await f.close()}
});
