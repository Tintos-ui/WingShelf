import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import metadata from '../../js/metadata.cjs';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
const mobileFactory=libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot});
test('native item save only touches explicitly changed fields, merges independent changes and detects same-field conflicts',async()=>{
 const root=path.resolve('Example.library');
 const state={id:'A',filePath:path.join(root,'images','A.info','Name.jpg'),name:'Name',annotation:'Before',url:'',tags:['original','desktop'],folders:['F'],star:3,isDeleted:false};
 let saves=0,authorized=true;
 const api={item:{getById:async()=>({...state,save:async function(){saves++;for(const k of ['name','annotation','tags','folders','url','star'])state[k]=this[k];return true}})}};
 const doEdit=request=>metadata.applyEdit({api,request,allowedFolders:['F','G'],libraryRoot:root,isAuthorized:()=>authorized});
 const linked={id:'A',base:{rating:3},patch:{rating:4},expectedFolders:['G']};
 assert.deepEqual((await doEdit(metadata.validate(linked))).fields,['folders']);
 assert.equal(saves,0,'a move between two permitted folders must abort a reviewed linked edit');
 await assert.rejects(doEdit({...linked,expectedFolders:'F'}),{status:400});
 const notes={id:'A',base:{annotation:'Before'},patch:{annotation:'Neue Notiz\n🦅 日本語'}};
 assert.equal((await doEdit(notes)).status,'saved');assert.equal(state.annotation,notes.patch.annotation);assert.deepEqual(state.tags,['original','desktop']);assert.equal(saves,1);
 assert.equal((await doEdit(notes)).status,'saved');assert.equal(saves,1,'lost acknowledgement replays idempotently');
 const conflict=await doEdit({id:'A',base:{annotation:'Before',rating:3},patch:{annotation:'Phone',rating:5}});
 assert.equal(conflict.status,'conflict');assert.deepEqual(conflict.fields,['annotation']);assert.equal(state.star,3);assert.equal(saves,1,'conflicts must not apply other fields prematurely');
 assert.equal((await doEdit({id:'A',base:{name:'Name',tags:['desktop','original'],folders:['F'],url:'',rating:3},patch:{name:'New name',tags:['new'],folders:['G'],url:'https://example.com',rating:5}})).status,'saved');
 assert.equal(state.name,'New name');assert.deepEqual(state.tags,['new']);assert.deepEqual(state.folders,['G']);assert.equal(state.star,5);
 await assert.rejects(doEdit({id:'A',base:{folders:['G']},patch:{folders:['PRIVATE']}}),{status:403});
 await assert.rejects(doEdit({id:'A',base:{name:'New name'},patch:{name:'../../bad'}}),{status:400});
 await assert.rejects(doEdit({id:'A',base:{filePath:'a'},patch:{filePath:'b'}}),{status:400});
 authorized=false;await assert.rejects(doEdit(notes),{status:403});authorized=true;
 state.filePath=path.join(path.resolve('Another.library'),'images','A.info','Name.jpg');
 await assert.rejects(doEdit(notes),{status:404});assert.equal(saves,2);
});
test('native assignment resolves existing spelling, keeps legacy variants and protects hidden tag names',async()=>{
 const root=path.resolve('Example.library');
 const state={id:'A',filePath:path.join(root,'images','A.info','Name.jpg'),name:'Name',annotation:'',url:'',tags:['Old','old'],folders:['F'],star:3,isDeleted:false};
 const catalog=['Old','old','Sea','SecretTag'];let saves=0;
 const api={tag:{get:async()=>catalog.map(name=>({name}))},item:{getById:async()=>({...state,save:async function(){saves++;state.tags=this.tags;for(const t of this.tags)if(!catalog.includes(t))catalog.push(t);return true}})}};
 const edit=(base,tags,visible=true)=>metadata.applyEdit({api,request:{id:'A',base:{tags:base},patch:{tags},tagCatalogVisible:visible},allowedFolders:['F'],libraryRoot:root,isAuthorized:()=>true});
 const before=['Old','old'],desired=['Old','old','SEA','sea','Forest','FOREST'];
 const result=await edit(before,desired);assert.equal(result.status,'saved');assert.deepEqual(state.tags,['Old','old','Sea','Forest']);
 assert.equal((await edit(before,desired)).status,'saved');assert.equal(saves,1,'canonicalized retry is idempotent');
 assert.equal((await edit([...state.tags],[...state.tags,'OLD'])).status,'saved');assert.equal(saves,1,'duplicate already assigned');
 const previous=[...state.tags];
 await assert.rejects(edit(previous,[...previous,'secrettag'],false),e=>e.status===409&&!e.message.includes('SecretTag'));
 assert.equal(saves,1);
 const conflict=await edit(['Old','old'],['Old','old','Sea']);
 assert.equal(conflict.status,'conflict');assert.deepEqual(state.tags,previous);
 state.tags=[];
 await assert.rejects(edit([],['OLD']),{status:409});assert.equal(saves,1);
 assert.equal((await edit([],['old'])).status,'saved');assert.deepEqual(state.tags,['old'],'explicit legacy spelling is valid');
});
test('metadata HTTP routes require native bearer and opt-in, block protected/deleted items, refresh catalog and preserve read-only browser API',async()=>{
 let saves=0;
 const f=await makeFixture({testMode:true,mobileFactory,metadataFactory:({items,libraryRoot})=>(request,allowedFolders)=>{
  const api={tag:{get:async()=>['Nature','Color','Motion','Secret'].map(name=>({name}))},item:{getById:async id=>{const x=items.find(r=>r.id===id);return x&&{...x,filePath:path.join(libraryRoot,'images',id+'.info',x.name+'.'+x.ext),save:async function(){saves++;for(const k of ['name','annotation','tags','folders','url','star'])x[k]=this[k];return true}}}}};
  return metadata.applyEdit({api,request,allowedFolders,libraryRoot,isAuthorized:()=>true});
 }});
 const native=f.mobile.pair(f.mobile.issue().value,'Device');
 const post=(route,body,headers={Authorization:'Bearer '+native.token})=>fetch(f.url+'/api/mobile/sync/'+route,{method:'POST',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify(body)});
 try{
  const request={id:'MOUNTAIN',base:{annotation:f.items[0].annotation},patch:{annotation:'Full mobile description 🦅\nSecond line'}};
  const get=await fetch(f.url+'/api/mobile/status',{headers:{Authorization:'Bearer '+native.token}}).then(r=>r.json());assert(get.metadataSync&&get.metadataEditing&&get.readOnly);
  assert.equal((await post('edit',request,{})).status,401);
  assert.equal((await post('edit',request,{Cookie:'eagle_device='+native.token})).status,401);
  assert.equal((await post('edit',{id:'LOCKED',base:{annotation:'Secret'},patch:{annotation:'bad'}})).status,404);
  assert.equal((await post('edit',{id:'MOUNTAIN',base:{folders:['NATURE']},patch:{folders:['LOCKCHILD']}})).status,403);
  const protectedTag=await post('edit',{id:'MOUNTAIN',base:{tags:f.items[0].tags},patch:{tags:[...f.items[0].tags,'sEcReT']},tagCatalogVisible:true});
  assert.equal(protectedTag.status,409);
  assert(!(await protectedTag.text()).includes('Secret'),'device cannot override catalog privacy');
  const context=await post('edit-context',{id:'MOUNTAIN'});assert.equal(context.status,200);assert(!(await context.json()).folders.some(x=>x.id==='LOCKCHILD'));
  await fetch(f.url+'/api/catalog');
  let res=await post('edit',request);assert.equal(res.status,200);assert.equal((await res.json()).status,'saved');assert.equal(saves,1);
  res=await post('edit',request);assert.equal((await res.json()).status,'saved');assert.equal(saves,1);
  res=await post('edit',{...request,patch:{annotation:'conflict'}});assert.equal((await res.json()).status,'conflict');assert.equal(saves,1);
  const pull=await (await post('metadata',{ids:['LOCKED','MOUNTAIN'],refresh:true,folders:true})).json();
  assert.equal(pull.items.length,1);assert.equal(pull.items[0].annotation,request.patch.annotation);assert(!pull.folders.some(x=>x.id==='LOCK'));
  const detail=await fetch(f.url+'/api/item/MOUNTAIN').then(r=>r.json());assert.equal(detail.annotation,request.patch.annotation);
  assert.equal((await fetch(f.url+'/api/item/MOUNTAIN',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})).status,405);
  f.mobile.revoke(native.deviceId);assert.equal((await post('edit',request)).status,401);assert.equal(saves,1);
  assert(f.calls.every(([method])=>method==='GET'),'Worker must never write through HTTP or metadata files');
 }finally{await f.close()}
});
test('read-only defaults reject edits even with a valid paired token',async()=>{
 const f=await makeFixture({testMode:true,mobileFactory});
 try{
  const d=f.mobile.pair(f.mobile.issue().value,'Device'),headers={Authorization:'Bearer '+d.token,'Content-Type':'application/json'};
  assert.equal((await fetch(f.url+'/api/mobile/sync/edit',{method:'POST',headers,body:'{}'})).status,403);
  const status=await fetch(f.url+'/api/mobile/status',{headers}).then(r=>r.json());assert.equal(status.metadataEditing,false);assert.equal(status.metadataSync,true);
  assert.equal((await fetch(f.url+'/api/mobile/sync/metadata',{method:'POST',headers,body:JSON.stringify({ids:['MOTION'],refresh:true})})).status,200);
 }finally{await f.close()}
});

test('tag catalog is paired bearer-only, complete across accessible media and excludes protected tags',async()=>{
 const f=await makeFixture({testMode:true,mobileFactory});
 try{
  const d=f.mobile.pair(f.mobile.issue().value,'Device'),url=f.url+'/api/mobile/sync/tags?refresh=1';
  assert.equal((await fetch(url)).status,401);
  assert.equal((await fetch(url,{headers:{Cookie:'eagle_device='+d.token}})).status,401);
  const headers={Authorization:'Bearer '+d.token};
  const r=await fetch(url,{headers});assert.equal(r.status,200);assert.deepEqual((await r.json()).tags,['Color','Motion','Nature']);
  f.items.find(x=>x.id==='COAST').tags.push('New library tag');
  assert((await (await fetch(url,{headers})).json()).tags.includes('New library tag'));
  f.mobile.revoke(d.deviceId);assert.equal((await fetch(url,{headers})).status,401);
 }finally{await f.close()}
});
