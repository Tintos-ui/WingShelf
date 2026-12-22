import test from 'node:test';
import assert from 'node:assert/strict';
import {fork} from 'node:child_process';
import {once} from 'node:events';
import {mkdir,mkdtemp,readFile,realpath,rm} from 'node:fs/promises';
import {createServer} from 'node:net';
import {tmpdir} from 'node:os';
import path from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import {MobilePairing} from '../mobile-pairing.mjs';
import {createApp} from '../server.mjs';
import {readOrder,saveOrder} from '../public/gallery-order.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {createDom} from './dom-fixture.mjs';
import {makeFixture} from './mock.mjs';

const bearer=token=>({authorization:'Bearer '+token});
const pair=mobile=>mobile.pair(mobile.issue().value,'Test phone');

test('One desktop with two equally named libraries returns distinct, stable identities and only the active credentials work',async t=>{
  const root=await mkdtemp(path.join(tmpdir(),'library-scope-'));
  t.after(()=>rm(root,{recursive:true,force:true}));
  const open=id=>new MobilePairing({file:path.join(root,'devices.json'),libraryRoot:path.join(root,id,'Photos.library')});
  const first=open('A'),a=pair(first),second=open('B'),b=pair(second);
  const get=(library,pairing)=>library.authenticate({headers:bearer(pairing.token)}).device;
  const status=(library,pairing)=>library.status(get(library,pairing));
  const A=status(first,a),B=status(second,b);
  assert.equal(A.serverId,B.serverId);
  assert.equal(A.libraryName,'Photos');
  assert.equal(B.libraryName,'Photos');
  assert.match(A.libraryId,/^[a-f0-9]{64}$/);
  assert.notEqual(A.libraryId,B.libraryId);
  assert.equal(get(second,a),null);
  assert.equal(get(open('A'),b),null);
  assert.equal(status(open('A'),a).libraryId,A.libraryId);
  assert(!JSON.stringify(A).includes(root));
  second.revoke(b.deviceId);
  assert.equal(get(open('B'),b),null);
  assert.equal(get(open('A'),a).id,a.deviceId);
});

test('Authenticated catalog rejects late desktop switches and rechecks permissions on cached rows, files and status',async t=>{
  let active=true,changeAfterPage=false,revokeDuringDetail=false;
  const fx=await makeFixture({
    mobileFactory:libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot}),
    beforeEagle(url){
      if(changeAfterPage&&url.pathname==='/api/item/list')active=false;
      if(revokeDuringDetail&&url.pathname==='/api/item/info')fx.mobile.revoke(phone.deviceId);
    }
  });
  const phone=pair(fx.mobile);
  const service=createApp({},{
    apiBase:fx.apiBase,pairedOnly:true,mobile:fx.mobile,expectedLibraryRoot:fx.libraryRoot,
    metadataScope:async()=>{if(!active)throw Object.assign(Error('Desktop switched.'),{status:409})}
  });
  t.after(async()=>{service.closeAllConnections();service.close();await fx.close()});
  service.listen(0,'127.0.0.1');
  await once(service,'listening');
  const get=(route,headers=bearer(phone.token))=>fetch('http://127.0.0.1:'+service.address().port+route,{headers});
  const unauthorized=await get('/api/mobile/status',{});
  assert.equal(unauthorized.status,401);
  assert(!('libraryName' in await unauthorized.json()));
  const status=await (await get('/api/mobile/status')).json();
  assert.equal(status.libraryName,'Demo');
  assert.equal(status.libraryId,fx.mobile.scope);
  assert.equal(status.metadataEditing,false);
  changeAfterPage=true;
  assert.equal((await get('/api/catalog')).status,409);
  active=true;changeAfterPage=false;
  fx.items[0].name='Correct library';
  assert.equal((await (await get('/api/items')).json()).items[0].name,'Correct library');
  assert.equal((await get('/api/item/LOCKED')).status,404);
  active=false;
  for(const route of ['/api/mobile/status','/api/catalog','/api/items','/api/items-by-id?ids=MOUNTAIN',
    '/api/item/MOUNTAIN','/api/media/MOUNTAIN','/api/mobile/sync/catalog']){
    const response=await get(route);
    assert.equal(response.status,409,route);
    assert(!JSON.stringify(await response.json()).includes('Correct library'));
  }
  active=true;revokeDuringDetail=true;
  assert.equal((await get('/api/item/MOUNTAIN')).status,401);
  assert.equal((await get('/api/mobile/status')).status,401);
});

test('Real read-only Connect worker validates concurrent active-library replies independently', {timeout:20000},async t=>{
  const dir=await mkdtemp(path.join(tmpdir(),'library-worker-'));
  const library=path.join(dir,'Read only.library');
  await mkdir(library);
  const mobile=new MobilePairing({file:path.join(dir,'EagleMobileConnect','devices.json'),libraryRoot:await realpath(library)});
  const phone=pair(mobile);
  const reservation=createServer();
  reservation.listen(0,'127.0.0.1');
  await once(reservation,'listening');
  const port=reservation.address().port;
  await new Promise(resolve=>reservation.close(resolve));
  const worker=fork(new URL('../managed-worker.mjs',import.meta.url),[],{env:{...process.env,APPDATA:dir},silent:true,execArgv:[]});
  t.after(async()=>{
    if(worker.exitCode===null&&worker.signalCode===null){
      const ended=once(worker,'exit');worker.kill();await ended;
    }
    await rm(dir,{recursive:true,force:true});
  });
  const ready=once(worker,'message');
  worker.send({type:'start',settings:{host:'127.0.0.1',port},libraryPath:library});
  const [started]=await ready;
  assert.equal(started.type,'ready');
  const requests=[];
  worker.on('message',m=>{
    if(m.type!=='metadata-edit')return;
    assert.equal(m.scopeOnly,true);
    assert.equal(m.request,undefined);
    requests.push(m.requestId);
    if(requests.length===2){
      worker.send({type:'metadata-result',requestId:requests[1],result:true});
      worker.send({type:'metadata-result',requestId:requests[0],error:{status:409,message:'Changed library.'}});
    }
  });
  const get=()=>fetch('http://127.0.0.1:'+port+'/api/mobile/status',{headers:bearer(phone.token)});
  const responses=await Promise.all([get(),get()]);
  assert.deepEqual(responses.map(r=>r.status).sort(),[200,409]);
  assert.equal((await responses.find(r=>r.status===200).json()).libraryName,'Read only');
});

const orderKey='eagle-mobile-viewer.custom-order.v1';
test('Legacy order migrates only for the existing pairing, and can retry interrupted storage writes',()=>{
  const data=new Map([[orderKey,'["B","A"]']]);
  let interrupted=true;
  const store={getItem:k=>data.get(k),setItem(k,v){if(interrupted)throw Error('Storage unavailable');data.set(k,v)}};
  assert.deepEqual(readOrder(store,'second'),[]);
  assert.deepEqual(readOrder(store,null,true),[]);
  assert.equal(saveOrder(store,['A'],null),false);
  assert.deepEqual(readOrder(store,'first',true),['B','A']);
  assert.equal(data.size,1);
  interrupted=false;
  assert.deepEqual(readOrder(store,'first',true),['B','A']);
  assert(saveOrder(store,['A','B'],'second'));
  assert.deepEqual(readOrder(store,'first'),['B','A']);
  assert.deepEqual(readOrder(store,'second'),['A','B']);
  assert(saveOrder(store,[],'first'));
  assert.deepEqual(readOrder(store,'first',true),[]);
});

test('Native drawer uses the active label, rejects late identities and isolates order, pinned searches and history on one origin',async t=>{
  const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
  const prefs='eagle-mobile-viewer.preferences.v1';
  const data=new Map([[orderKey,'["SHARED","BOTH"]'],[prefs,JSON.stringify({sort:'custom',columns:'3'})]]);
  const globals=['document','window','location','matchMedia','requestAnimationFrame','fetch'];
  const original=Object.fromEntries(globals.filter(k=>Object.hasOwn(globalThis,k)).map(k=>[k,globalThis[k]]));
  t.after(()=>{for(const k of globals)if(Object.hasOwn(original,k))globalThis[k]=original[k];else delete globalThis[k]});
  async function until(fn){for(let i=0;i<200;i++){if(fn())return;await delay(10)}throw Error('Viewer did not settle.')}
  async function open(key,label,legacyLibrary,order){
    const status={ready:true,online:true,libraryName:label,libraryKey:key,legacyLibrary,ids:[],folders:{},time:1735747200000};
    const items=['BOTH','SHARED'].map((id,i)=>({id,name:label+' '+id,ext:'jpg',width:320,height:240,
      size:256,importedAt:100-i,tags:[],folders:[]}));
    const api=createOfflineApi({folders:[],items});
    globalThis.document=createDom(html);
    globalThis.window={localStorage:{getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,
      visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
    globalThis.matchMedia=()=>({matches:false,addEventListener(){}});
    globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
    globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
    globalThis.fetch=async (url,options)=>Response.json(url==='/__eagle_mobile/status'?status:
      url==='/__eagle_mobile/organization'?{organization:{},searches:[{id:'pinned',name:'Search '+key,filter:{q:label},sort:'name-asc',favorite:true}]}:
      url==='/api/session'?{authenticated:true,paired:true}:api(url,options));
    const $=id=>document.getElementById(id);
    const ids=()=>$('gallery').children.map(n=>n.dataset.itemId);
    await import('../public/app.js?libraries-'+key);
    await until(()=>ids().length===2&&!$('more').disabled);
    assert.deepEqual(ids(),order);
    $('open-sidebar').click();
    const switcher=$('library-switcher');
    assert(!switcher.hidden);
    assert.equal(switcher.querySelector('strong').textContent,label);
    assert.match(switcher.textContent,/Live · Synced/);
    assert.equal($('quick-access').textContent,'Search '+key);
    assert.equal(switcher.href,'eaglemobile://viewer/action');
    switcher.click();
    assert.deepEqual(window.eagleMobileTakeAction(),{kind:'libraries',ids:[]});
    assert(!$('sidebar').classList.contains('open'));
    assert.equal(window.eagleMobileTakeAction(),null);
    status.online=false;
    await window.eagleMobileRefreshStatus();
    assert.equal(switcher.dataset.state,'Offline');
    status.time=0;
    await window.eagleMobileRefreshStatus();
    assert.equal(switcher.dataset.state,'Unavailable');
    status.libraryKey='stale';status.libraryName='Different library';status.online=true;
    await window.eagleMobileRefreshStatus();
    assert.equal(switcher.dataset.state,'Unavailable');
    assert.equal(switcher.querySelector('strong').textContent,label);
    status.libraryKey=key;status.libraryName=label;
    await window.eagleMobileRefreshStatus();
    $('edit-gallery').click();
    $('gallery').children[0].querySelector('.tile-hit').click();
    $('move-down').click();
    await until(()=>ids()[0]===order[1]&&!$('selection-done').disabled);
    assert.deepEqual(JSON.parse(data.get(orderKey+':'+key)),[...order].reverse());
    $('selection-done').click();
    const search=$('search');
    search.blur=()=>{};
    search.value=label;
    search.onkeydown({key:'Enter',preventDefault(){}});
    await until(()=>data.has('ws-search-history:'+key)&&ids().length===2);
    assert.deepEqual(JSON.parse(data.get('ws-search-history:'+key)),[label]);
  }
  await open('A','Library A',true,['SHARED','BOTH']);
  await open('B','Library B',false,['BOTH','SHARED']);
  assert.deepEqual(JSON.parse(data.get(orderKey+':A')),['BOTH','SHARED']);
  assert.deepEqual(JSON.parse(data.get('ws-search-history:A')),['Library A']);
  assert.equal(JSON.parse(data.get(prefs)).columns,'3');
});
