import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {normalizeFilter,filterParams,readFilter,makePredicate,setTag,normalizeSearches} from '../public/search.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import manager from '../../js/tag-management.cjs';
test('compound search roundtrip, AND/OR/NOT, rating, size, imported dates, source URL, saved profiles',()=>{
 const rows=[
  {id:'A',name:'Test',annotation:'Full notes',url:'https://example.test/a',tags:['Blue','Ocean'],folders:['F'],ext:'gif',rating:4,size:2097152,importedAt:Date.UTC(2026,0,20)},
  {id:'B',name:'Test',annotation:'Full notes',url:'',tags:['Blue','Land'],folders:['F'],ext:'jpg',rating:5,size:1048576,importedAt:Date.UTC(2026,0,22)},
  {id:'C',tags:[],folders:[],ext:'mp4',rating:0,size:0,importedAt:0}
 ];
 let f=normalizeFilter({q:'example.test',folder:'F',include:['Blue','Ocean'],exclude:['Land'],type:'gif',minRating:4,maxRating:5,minSize:1,maxSize:3,from:'2026-01-20',to:'2026-01-20'});
 assert.deepEqual(readFilter(filterParams(f)),f);
 assert.deepEqual(rows.filter(makePredicate(f)).map(x=>x.id),['A']);
 assert.deepEqual(rows.filter(makePredicate({include:['Ocean','Land'],match:'any'})).map(x=>x.id),['A','B']);
 assert.deepEqual(rows.filter(makePredicate({include:['Blue','Ocean'],exclude:['Ocean']})).map(x=>x.id),['A']);
 assert.deepEqual(rows.filter(makePredicate({include:['Blue'],exclude:['Ocean']})).map(x=>x.id),['B']);
 assert.deepEqual(rows.filter(makePredicate({untagged:true})).map(x=>x.id),['C']);
 assert.deepEqual(setTag({include:['Blue']},'Blue','exclude').exclude,['Blue']);
 assert.deepEqual(createOfflineApi({items:rows,folders:[]})('/api/item-ids?'+filterParams(f)).ids,['A']);
 assert.deepEqual(normalizeSearches([{id:'demo',name:'Saved',favorite:true,sort:'name-asc',filter:f}])[0].filter,f);
});
test('HTTP advanced filters match offline results, native organization is protected and bearer-only',async()=>{
 const factory=lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib});
 let call;const fx=await makeFixture({mobileFactory:factory,pairedOnly:true,metadataFactory:()=>async()=>({}),organizationBridge:async(request,tags,global)=>{call={request,tags,global};return {groups:[],tags,recent:[],starred:[]}}});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test');
  const h={authorization:'Bearer '+pair.token};const route='/api/mobile/sync/organization';
  assert.equal((await fetch(fx.url+route)).status,401);
  const org=await fetch(fx.url+route,{headers:h}).then(r=>r.json());
  assert.equal(org.counts.Nature,3);assert.equal(org.counts.Secret,undefined);assert.equal(call.global,false);
  const f=normalizeFilter({include:['Nature','Color'],minRating:4,exclude:['Motion']});
  const data=await fetch(fx.url+'/api/item-ids?'+filterParams(f),{headers:h}).then(r=>r.json());
  assert.deepEqual(data.ids,['COAST']);
 }finally{await fx.close()}
});
test('native tag manager preserves hidden group memberships and authorization; rename and merge use native API',async()=>{
 let renamed='',merged=null,saved=0,authorized=true;
 const groups=[{id:'G',name:'Design',color:'blue',tags:['Blue','Secret'],save:async()=>{saved++;return true},remove:async()=>true}];
 const api={tagGroup:{get:async()=>groups,create:async x=>({...x,id:'NEW'})},tag:{get:async()=>[{name:'Blue',save:async function(){renamed=this.name;return true}},{name:'Ocean'}],getRecentTags:async()=>['Blue','Secret'],getStarredTags:async()=>['Blue'],merge:async x=>{merged=x;return {sourceRemoved:true}}}};
 const invoke=(request,globalAllowed=false)=>manager.applyOrganization({api,request,visibleTags:['Blue','Ocean'],globalAllowed,isAuthorized:()=>authorized,sameScope:()=>true});
 const list=await invoke({op:'list'});assert.deepEqual(list.groups[0].tags,['Blue']);assert.equal(list.groups[0].restricted,true);assert.deepEqual(list.recent,['Blue']);
 await assert.rejects(invoke({op:'group-save',id:'G',base:list.groups[0],name:'New',color:'red',tags:['Blue']}),/changed|unavailable/);assert.equal(saved,0);
 await assert.rejects(invoke({op:'tag-rename',source:'Blue',name:'Azure'}),/protected/);
 await invoke({op:'tag-rename',source:'Blue',name:'Azure'},true);assert.equal(renamed,'Azure');
 await invoke({op:'tag-merge',source:'Blue',target:'Ocean'},true);assert.deepEqual(merged,{source:'Blue',target:'Ocean'});
 authorized=false;await assert.rejects(invoke({op:'tag-rename',source:'Blue',name:'New'},true),/disabled/);
});
test('native group create, rename, color, membership and delete use only API, stale baseline is refused',async()=>{
 const groups=[];const api={tagGroup:{get:async()=>groups,create:async x=>{const g={...x,id:'G',save:async()=>true,remove:async()=>{groups.pop();return true}};groups.push(g);return g}},tag:{get:async()=>[{name:'Blue'},{name:'Ocean'}]}};
 const invoke=request=>manager.applyOrganization({api,request,visibleTags:['Blue','Ocean'],globalAllowed:true,isAuthorized:()=>true,sameScope:()=>true});
 await invoke({op:'group-create',name:'Scenes',color:'blue',tags:['Blue']});const initial=(await invoke({op:'list'})).groups[0];
 await invoke({op:'group-save',id:'G',base:initial,name:'Landscapes',color:'green',tags:['Blue','Ocean']});
 const current=(await invoke({op:'list'})).groups[0];assert.equal(current.color,'green');assert.equal(current.name,'Landscapes');assert.deepEqual(current.tags,['Blue','Ocean']);
 await assert.rejects(invoke({op:'group-delete',id:'G',base:initial}),/changed/);
 await invoke({op:'group-delete',id:'G',base:current});assert.equal(groups.length,0);
});
