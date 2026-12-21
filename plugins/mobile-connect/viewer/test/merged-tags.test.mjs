import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {tmpdir} from 'node:os';
import {mkdtemp,rm} from 'node:fs/promises';
import merges from '../../js/merged-tags.cjs';
import manager from '../../js/tag-management.cjs';
import folders from '../../js/folder-management.cjs';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';

test('merge records contain only confirmed constituents, include explicitly selected target and stay library scoped',async()=>{
 const root=await mkdtemp(path.join(tmpdir(),'ws-merge-'));
 try{
  const store=merges.open(path.join(root,'One.library'),root),other=merges.open(path.join(root,'Two.library'),root);
  const tags=['Car','Automobile','Vehicle','Truck'].map(name=>({name,save:async()=>true}));
  const calls=[];
  const api={tag:{get:async()=>tags,merge:async({source,target})=>{calls.push(source);if(source==='Truck')throw Error('failure');tags.splice(tags.findIndex(t=>t.name===source),1);return {sourceRemoved:true}}}};
  const run=(request,globalAllowed=true)=>manager.applyOrganization({api,request,visibleTags:tags.map(x=>x.name),globalAllowed,isAuthorized:()=>true,sameScope:()=>true,mergeStore:store});
  const cmd={op:'tag-merge-many',sources:['Car','Vehicle','Automobile','Truck'],target:'Vehicle',expectedExisting:true};
  const partial=await run(cmd);assert.equal(partial.ok,false);assert.deepEqual(partial.applied,['Car','Automobile']);assert.deepEqual(calls,['Car','Automobile','Truck']);
  const record=store.read()[0];assert.equal(record.target,'Vehicle');assert.deepEqual(new Set(record.constituents),new Set(['Car','Automobile','Vehicle']));assert.deepEqual(other.read(),[]);
  assert.deepEqual((await run({op:'list'},false)).merged,[]);
  await assert.rejects(run({op:'tag-split-preview',target:'Vehicle'},false),/protected/);
  const preview=await run({op:'tag-split-preview',target:'Vehicle'});
  assert.deepEqual(new Set(merges.splitTags(['Vehicle','Extra'],'Vehicle',preview.replacement)),new Set(['Car','Automobile','Vehicle','Extra']));
  await assert.rejects(run({op:'tag-split-finish',target:'Vehicle',constituents:['Wrong']}),/changed/);
  await run({op:'tag-rename',source:'Vehicle',name:'Transport'});
  assert.equal(store.read()[0].target,'Transport');
  await run({op:'tag-split-finish',target:'Transport',constituents:record.constituents});assert.deepEqual(store.read(),[]);
 }finally{await rm(root,{recursive:true,force:true})}
});
test('split replaces current assignments, preserves unrelated tags, deduplicates case and rejects ambiguous replacement',()=>{
 assert.deepEqual(merges.splitTags(['Vehicle','Other','CAR'],'Vehicle',['Car','Automobile']),['Other','CAR','Automobile']);
 assert.deepEqual(merges.replacement(['car','CAR','Automobile'],['Car']),['Car','Automobile']);
 assert.throws(()=>merges.replacement(['CAR'],['Car','car']),/Ambiguous/);
});
test('split HTTP preview is stale-safe, applies current media only, and clears record after verified edits',async()=>{
 const record={target:'Nature',constituents:['Land','Outdoors'],replacement:['Land','Outdoors']};let finished=0,edits=0;
 const organizationBridge=async(request,tags,global)=>{
  if(request.op==='tag-split-preview')return record;
  if(request.op==='tag-split-finish'){assert.deepEqual(request.constituents,record.constituents);finished++;return {ok:true}}
  return {groups:[],tags};
 };
 const fx=await makeFixture({mobileFactory:lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib}),pairedOnly:true,protectedFolders:false,organizationBridge,metadataFactory:({items})=>async edit=>{
  edits++;const item=items.find(x=>x.id===edit.id);assert.deepEqual(item.tags,edit.base.tags);item.tags=[...edit.patch.tags];return {status:'saved'}
 }});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token,'content-type':'application/json'},route='/api/mobile/sync/organization';
  const post=(suffix,data)=>fetch(fx.url+route+suffix,{method:'POST',headers:h,body:JSON.stringify(data)});
  const cmd={op:'tag-split',target:'Nature'},first=await (await post('/preview',cmd)).json();
  assert.equal(first.affected,3);
  assert.equal((await post('',{op:'tag-split-finish',target:'Nature',constituents:record.constituents})).status,400);
  fx.items.find(x=>x.id==='CLIP').tags.push('Nature');
  assert.equal((await post('',{...cmd,...first})).status,409);assert.equal(edits,0);
  const originals=new Map(fx.items.map(x=>[x.id,[...x.tags]]));
  const preview=await (await post('/preview',cmd)).json();assert.equal(preview.affected,4);
  const result=await (await post('',{...cmd,...preview})).json();
  assert.equal(result.operation.ok,true);assert.equal(edits,4);assert.equal(finished,1);
  for(const item of fx.items){const before=originals.get(item.id);assert.deepEqual(item.tags,before.includes('Nature')?merges.splitTags(before,'Nature',record.replacement):before)}
 }finally{await fx.close()}
});
test('folder API creates roots and children, refuses hidden parents and stale edits',async()=>{
 const rows=new Map(),add=(props,parentId)=>{const f={...props,parentId,id:'F'+(rows.size+1),save:async()=>true};rows.set(f.id,f);return f};
 const api={folder:{getById:async id=>rows.get(id),create:async props=>add(props,null),createSubfolder:async(id,props)=>add(props,id)}};
 const run=request=>folders.applyFolder({api,request,isAuthorized:()=>true,sameScope:()=>true});
 const root=await run({op:'folder-create',name:'Root',description:'',allowedFolderIds:[]});
 const child=await run({op:'folder-create',parentId:root.id,name:'Child',description:'Notes',allowedFolderIds:[root.id]});
 assert.equal(rows.get(child.id).parentId,root.id);
 await assert.rejects(run({op:'folder-create',parentId:'Hidden',name:'Blocked',description:'',allowedFolderIds:[root.id]}),/unavailable/);
 await assert.rejects(run({op:'folder-save',id:child.id,parentId:root.id,base:{name:'Old',description:'Notes'},name:'New',description:'Notes',allowedFolderIds:[root.id,child.id]}),/changed/);
 await run({op:'folder-save',id:child.id,parentId:root.id,base:{name:'Child',description:'Notes'},name:'New',description:'Edited',allowedFolderIds:[root.id,child.id]});
 assert.equal(rows.get(child.id).name,'New');
});
