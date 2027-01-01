import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {normalizeFilter,filterParams,readFilter,makePredicate,setTag,normalizeSearches,canonicalTagName,uniqueTagNames} from '../public/search.mjs';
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
test('case-insensitive tag filters, exclusions, toggles and saved searches preserve exact stored variants',()=>{
 const rows=[
  {id:'A',tags:['Sea','SUNSET'],ext:'jpg'},
  {id:'B',tags:['sea'],ext:'jpg'},
  {id:'C',tags:['SEA','people'],ext:'jpg'},
  {id:'D',tags:['Sunset'],ext:'jpg'}
 ];
 const match=f=>rows.filter(makePredicate(f)).map(x=>x.id);
 assert.deepEqual(match({q:'SEA'}),['A','B','C']);
 assert.deepEqual(match({include:['sEa']}),['A','B','C']);
 assert.deepEqual(match({include:['SEA','sunset'],exclude:['People']}),['A']);
 assert.deepEqual(match({include:['SEA','sunset'],match:'any',exclude:['PEOPLE']}),['A','B','D']);
 assert.deepEqual(match({exclude:['SEA']}),['D']);
 const f=normalizeFilter({include:['Sea','SEA','sea'],exclude:['sea','People','PEOPLE']});
 assert.deepEqual(f.include,['Sea']);assert.deepEqual(f.exclude,['People']);
 assert.deepEqual(setTag(f,'SEA','include').include,[]);
 assert.deepEqual(setTag(f,'sea','exclude').include,[]);
 assert.deepEqual(setTag(f,'sea','exclude').exclude,['People','sea']);
 const saved=normalizeSearches([{id:'sea',name:'Sea',filter:{include:['SEA'],exclude:['PEOPLE']}}])[0].filter;
 assert.deepEqual(createOfflineApi({items:rows,folders:[]})('/api/item-ids?'+filterParams(saved)).ids,['A','B']);
 assert.deepEqual(rows[1].tags,['sea']);
 assert.deepEqual(uniqueTagNames(['Sea','SEA','Sunset']),['Sea','Sunset']);
 assert.equal(canonicalTagName('SEA',['Sea']),'Sea');
 assert.equal(canonicalTagName('SEA',['Sea','sea']),null);
 assert.equal(canonicalTagName('sea',['Sea','sea']),'sea');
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
  const f=normalizeFilter({include:['nAtUrE','COLOR'],minRating:4,exclude:['MOTION']});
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

test('batch merge preview counts distinct media; stale preview and protected scope are rejected',async()=>{
 const factory=lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib});
 let commands=0;const bridge=async(request,tags,global)=>{
  if(request.op==='tag-merge-preview')return {existing:true};
  if(request.op==='tag-merge-many'){commands++;assert.equal(request.expectedExisting,true);return {ok:true,applied:request.sources}};
  return {groups:[],tags};
 };
 for(const protectedFolders of [false,true]){
  const fx=await makeFixture({mobileFactory:factory,pairedOnly:true,metadataFactory:()=>async()=>({}),organizationBridge:bridge,protectedFolders});
  try{
   const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token,'content-type':'application/json'},route='/api/mobile/sync/organization';
   const cmd={op:'tag-merge-many',sources:['Nature','Color'],target:'Motion'},post=(url,data)=>fetch(fx.url+url,{method:'POST',headers:h,body:JSON.stringify(data)});
   const response=await post(route+'/preview',cmd);
   if(protectedFolders){assert.equal(response.status,403);continue}
   assert.equal(response.status,200);const preview=await response.json();assert.equal(preview.affected,3);assert.equal(preview.sourceCount,2);
   assert.equal((await post(route,{...cmd,fingerprint:'wrong',affected:3})).status,409);assert.equal(commands,0);
   fx.items.find(x=>x.id==='CLIP').tags.push('Color');assert.equal((await post(route,{...cmd,...preview})).status,409);assert.equal(commands,0);
   const fresh=await (await post(route+'/preview',cmd)).json();assert.equal(fresh.affected,4);
   const result=await (await post(route,{...cmd,...fresh})).json();assert.equal(result.operation.ok,true);assert.equal(commands,1);
  }finally{await fx.close()}
 }
});
test('batch merge validates all sources first, supports a new destination and reports partial completion',async()=>{
 const tags=['Blue','Azure','Ocean'].map(name=>({name,save:async()=>true}));let attempts=0,authorized=true;
 const api={tag:{get:async()=>tags,merge:async({source,target})=>{attempts++;if(source==='Ocean')throw Error('mock failure');tags.splice(tags.findIndex(t=>t.name===source),1);return {sourceRemoved:true}}},tagGroup:{get:async()=>[]}};
 const invoke=(request,globalAllowed=true)=>manager.applyOrganization({api,request,visibleTags:tags.map(x=>x.name),globalAllowed,isAuthorized:()=>authorized,sameScope:()=>true});
 const cmd={op:'tag-merge-many',sources:['Blue','Azure','Ocean'],target:'Water',expectedExisting:false};
 assert.deepEqual(await invoke({...cmd,op:'tag-merge-preview'}),{existing:false,target:'Water'});
 await assert.rejects(invoke({...cmd,sources:['Blue','Missing']}),/no longer exists/);assert.equal(attempts,0);
 await assert.rejects(invoke(cmd,false),/protected/);assert.equal(attempts,0);
 const result=await invoke(cmd);assert.deepEqual(result.applied,['Blue','Azure']);assert.deepEqual(result.remaining,['Ocean']);assert.equal(result.ok,false);assert.deepEqual(tags.map(t=>t.name),['Water','Ocean']);
 authorized=false;await assert.rejects(invoke({...cmd,sources:['Ocean'],expectedExisting:true}),/disabled/);
});
test('native tag organization resolves unique target casing but requires a deliberate choice for legacy variants',async()=>{
 const tags=['Car','car','Blue','Azure'].map(name=>({name,save:async()=>true})),groups=[];
 const api={tag:{get:async()=>tags,merge:async({source,target})=>{assert(tags.some(t=>t.name===target));tags.splice(tags.findIndex(t=>t.name===source),1);return {sourceRemoved:true}}},tagGroup:{get:async()=>groups,create:async x=>{groups.push({...x,id:'G'});return groups.at(-1)}}};
 const invoke=request=>manager.applyOrganization({api,request,visibleTags:tags.map(x=>x.name),globalAllowed:true,isAuthorized:()=>true,sameScope:()=>true});
 await assert.rejects(invoke({op:'tag-rename',source:'Car',name:'CAR'}),/exists/);
 await assert.rejects(invoke({op:'tag-merge-preview',sources:['Azure'],target:'CAR'}),/exact spelling/);
 assert.deepEqual(await invoke({op:'tag-merge-preview',sources:['car'],target:'Car'}),{existing:true,target:'Car'});
 const splitVariants=await invoke({op:'tag-merge-many',sources:['car'],target:'Car',expectedExisting:true});
 assert.equal(splitVariants.ok,true);assert(!tags.some(x=>x.name==='car'));
 await invoke({op:'tag-rename',source:'Car',name:'CAR'});assert(tags.some(t=>t.name==='CAR'));
 assert.deepEqual(await invoke({op:'tag-merge-preview',sources:['Azure'],target:'car'}),{existing:true,target:'CAR'});
 await invoke({op:'group-create',name:'Test',color:'blue',tags:['blue','BLUE']});
 assert.deepEqual(groups[0].tags,['Blue']);
});

test('file property and uncategorized filters compose, persist and match offline results',()=>{
 const rows=[{id:'P',ext:'png',width:1080,height:1920,folders:[]},{id:'L',ext:'png',width:1920,height:1080,folders:['F']},{id:'S',ext:'jpg',width:900,height:900,folders:[]},{id:'U',ext:'png',folders:[]}];
 const f=normalizeFilter({uncategorized:true,extension:'.PNG',orientation:'portrait',minWidth:1000,minHeight:1800});
 assert.deepEqual(readFilter(filterParams(f)),f);
 assert.deepEqual(rows.filter(makePredicate(f)).map(x=>x.id),['P']);
 const offline=createOfflineApi({items:rows,folders:[]});
 assert.deepEqual(offline('/api/item-ids?'+filterParams(f)).ids,['P']);
 assert.deepEqual(offline('/api/catalog').tags,[],'missing tag arrays do not create phantom tags');
 assert.deepEqual(rows.filter(makePredicate({orientation:'square'})).map(x=>x.id),['S']);
 assert.deepEqual(rows.filter(makePredicate({uncategorized:true})).map(x=>x.id),['P','S','U']);
});

test('exact aspect presets roundtrip and match only valid catalog dimensions',()=>{
 const rows=[[1920,1080],[1280,720],[1919,1080],[1080,1920],[0,0],[16.5,9.28125],[-16,-9],[null,9],[100,100]]
   .map(([width,height],i)=>({id:'I'+i,width,height,ext:'jpg',tags:['Still']}));
 for(const [orientation,expected] of [['16:9',['I0','I1']],['9:16',['I3']],['square',['I8']]]){
  const f=normalizeFilter({orientation,include:['Still']});
  assert.equal(f.orientation,orientation);
  assert.deepEqual(readFilter(filterParams(f)),f);
  assert.deepEqual(normalizeSearches([{id:'one',name:'Shape',filter:f}])[0].filter,f);
  assert.deepEqual(rows.filter(makePredicate(f)).map(x=>x.id),expected);
  assert.deepEqual(createOfflineApi({items:rows,folders:[]})('/api/item-ids?'+filterParams(f)).ids.sort(),expected);
 }
 assert.equal(normalizeFilter({orientation:'0:0'}).orientation,'');
});

test('paired live aspect search and select-all see the same items as offline',async t=>{
 const fx=await makeFixture({pairedOnly:true,mobileFactory:root=>new MobilePairing({libraryRoot:root,file:path.join(path.dirname(root),'devices.json')})});
 t.after(()=>fx.close());
 const auth=fx.mobile.pair(fx.mobile.issue().value,'Synthetic');
 const headers={authorization:'Bearer '+auth.token};
 const filter=filterParams({orientation:'3:4',include:['Nature']});
 const all=await (await fetch(fx.url+'/api/items?limit=100',{headers})).json();
 assert.equal(all.total,all.items.length);
 assert(all.total>1);
 const snapshot=createOfflineApi({items:all.items,folders:[]});
 for(const route of ['item-ids','items']){
  const offline=snapshot('/api/'+route+'?'+filter);
  const result=await (await fetch(fx.url+'/api/'+route+'?'+filter,{headers})).json();
  assert.deepEqual(result.ids??result.items.map(x=>x.id),offline.ids??offline.items.map(x=>x.id));
  assert.equal(result.appliedRatio,'3:4');
  assert.deepEqual(result.ids??result.items.map(x=>x.id),['MOUNTAIN']);
 }
});

test('combined filters skip malformed tags and keep exclusions and untagged behavior',()=>{
 const rows=[
  {id:'a',tags:['Sky',null,'sky'],rating:4,name:'View'},
  {id:'b',tags:['sky','City'],rating:4,name:'View'},
  {id:'c',tags:[null,5],rating:5,name:'View'},
  {id:'d',tags:['Sky'],rating:1,name:'View'},
  {id:'e',tags:null,rating:3,name:'View'}
 ];
 const ids=filter=>rows.filter(makePredicate({q:'view',minRating:3,...filter})).map(x=>x.id);
 assert.deepEqual(ids({include:['sky']}),['a','b']);
 assert.deepEqual(ids({exclude:['sky']}),['c','e']);
 assert.deepEqual(ids({include:['SKY'],exclude:['city']}),['a']);
 assert.deepEqual(ids({include:['sky','CITY']}),['b']);
 assert.deepEqual(ids({untagged:true}),['c','e']);
 assert.deepEqual(ids({q:'null'}),[]);
});

test('pixel ceilings are inclusive and never match unknown constrained dimensions',()=>{
 const f=normalizeFilter({maxWidth:'640',maxHeight:480});
 assert.equal(f.maxWidth,'640');assert.equal(f.maxHeight,'480');
 assert.deepEqual(readFilter(filterParams(f)),f);
 assert.deepEqual(normalizeSearches([{id:'low',name:'Small',filter:f}])[0].filter,f);
 const rows=[[640,480],[640,481],[641,480],[320,240],[0,100],[null,100],[-1,4],[10.5,5],[10,0],[10,null]]
  .map(([width,height],i)=>({width,height,id:'I'+i,tags:[],folders:[]}));
 const ids=f=>rows.filter(makePredicate(f)).map(x=>x.id);
 assert.deepEqual(ids(f),['I0','I3']);
 assert.deepEqual(ids({...f,minWidth:640,orientation:'4:3'}),['I0']);
 assert.deepEqual(ids({...f,minHeight:481}),[]);
 assert.deepEqual(ids({maxWidth:10}),['I8','I9']);
});

test('paired dimension ceilings match offline gallery and select all',async t=>{
 const fx=await makeFixture({pairedOnly:true,mobileFactory:root=>new MobilePairing({libraryRoot:root,file:path.join(path.dirname(root),'devices.json')})});
 t.after(()=>fx.close());
 const auth=fx.mobile.pair(fx.mobile.issue().value,'Synthetic');
 const headers={authorization:'Bearer '+auth.token};
 const all=await (await fetch(fx.url+'/api/items?limit=100',{headers})).json();
 assert.equal(all.total,all.items.length);
 const offline=createOfflineApi({items:all.items,folders:[]});
 const q=filterParams({maxWidth:480,maxHeight:640,include:['Nature']});
 for(const route of ['item-ids','items']){
  const path='/api/'+route+'?'+q;
  const live=await (await fetch(fx.url+path,{headers})).json();
  assert.deepEqual(live.appliedBounds,{maxWidth:'480',maxHeight:'640'});
  for(const data of [live,offline(path)])assert.deepEqual(data.ids??data.items.map(x=>x.id),['MOUNTAIN','FOREST']);
 }
});

test('invalid maximum dimensions never silently widen an incoming query',()=>{
 for(const key of ['maxWidth','maxHeight']){
  for(const value of ['0','-1','4.5','1000001','a','1e2',' '])
   assert.throws(()=>readFilter(new URLSearchParams({[key]:value})),/pixel/i);
  assert.equal(readFilter(new URLSearchParams({[key]:''}))[key],'');
 }
});

import {describeSearch,changeSearch} from '../public/search.mjs';
test('search rule review includes negative tags, bounds, folder and sort without changing the filter',()=>{
 const filter=normalizeFilter({folder:'A',q:'tide',include:['Sky','Lake'],match:'any',exclude:['Rain'],minRating:0,maxWidth:1080,offlineOnly:true});
 const label=describeSearch({filter,sort:'name-asc'},new Map([['A','Coast']]),new Map([['name-asc','Name A–Z']]));
 for(const part of ['Coast','tide','Any','Sky','Lake','Not Rain','Stars ≥ 0','Width ≤ 1080','Offline only','Name A–Z'])assert.ok(label.includes(part),part);
 assert.ok(describeSearch({filter,sort:'custom'}).includes('A'));
 assert.equal(filter.folder,'A');
});
test('in-place revision keeps identity, pin, other searches and guards stale changes',()=>{
 const saved={name:'Colors',id:'a',favorite:true,filter:normalizeFilter({include:['Red']}),sort:'name-asc'};
 const others={...saved,id:'b'},all=[saved,others],rules={filter:normalizeFilter({exclude:['Gray']}),sort:'rating-asc'};
 const renamed=changeSearch(all,saved,' Hues ');
 assert.deepEqual(renamed,[{...saved,name:'Hues'},others]);
 assert.deepEqual(changeSearch(all,saved,'Hues',rules),[{...saved,...rules,name:'Hues'},others]);
 assert.throws(()=>changeSearch(renamed,saved,'Hues',rules));
 assert.throws(()=>changeSearch(all,saved,'  '));
 assert.deepEqual(changeSearch(all,saved,null),[others]);
 assert.equal(all[0],saved);
});

import {storeSearches} from '../public/search.mjs';
test('a stale browser list cannot overwrite a newer save or unreadable state',()=>{
 let data=null;
 const storage={getItem:()=>data,setItem:(key,value)=>{data=value}};
 const initial=storeSearches(storage,null,[{id:'a',name:'First'}]);
 const newer=storeSearches(storage,initial,[{id:'a',name:'First'},{id:'b',name:'Second'}]);
 assert.throws(()=>storeSearches(storage,initial,[]));
 assert.equal(data,newer);
 storage.getItem=()=>{throw Error('unavailable')};
 assert.throws(()=>storeSearches(storage,newer,[]));
 assert.equal(data,newer);
});

test('metadata gaps intersect, survive local collections and exclude unknown fields',()=>{
 const f=normalizeFilter({missingSource:true,missingDescription:true,include:['Nature']});
 const saved=normalizeSearches([{id:'gaps',name:'Research',filter:f}])[0].filter;
 const rows=Array.from({length:20000},(_,i)=>({id:String(i),tags:['Nature'],url:i%2?'https://example.test':' ',annotation:i%3?'ok':'\n'}));
 rows.push({id:'unknown',tags:['Nature']},{id:'other',tags:[],url:'',annotation:''});
 const query=filterParams(saved);
 assert.equal(query.get('missingDescription'),'1');
 assert.deepEqual(readFilter(query),f);
 const offline=createOfflineApi({items:rows,folders:[]});
 const ids=offline('/api/item-ids?'+query).ids;
 assert.equal(ids.length,3334);
 assert.ok(ids.every(id=>Number(id)%6===0));
 assert.throws(()=>readFilter(new URLSearchParams('missingSource=0&missingSource=1')),/metadata/i);
 assert.throws(()=>readFilter(new URLSearchParams('missingDescription=yes')),/metadata/i);
});

test('paired metadata filters agree with cached gallery and select all, excluding hidden folders',async t=>{
 const fx=await makeFixture({pairedOnly:true,mobileFactory:root=>new MobilePairing({libraryRoot:root,file:path.join(path.dirname(root),'devices.json')})});
 t.after(()=>fx.close());
 fx.items.find(x=>x.id==='CLIP').annotation=' ';
 fx.items.find(x=>x.id==='FOREST').url='https://example.test';
 const auth=fx.mobile.pair(fx.mobile.issue().value,'Synthetic');
 const headers={authorization:'Bearer '+auth.token};
 const all=await (await fetch(fx.url+'/api/items?limit=100',{headers})).json();
 const offline=createOfflineApi({items:all.items,folders:[]});
 for(const [key,expected] of [['missingSource',['MOUNTAIN','COAST','MOTION','CLIP']],['missingDescription',['CLIP']]]){
  for(const route of ['items','item-ids']){
   const path='/api/'+route+'?'+filterParams({[key]:true});
   const live=await (await fetch(fx.url+path,{headers})).json();
   assert.equal(live.appliedMetadata?.[key],true);
   for(const data of [live,offline(path)])assert.deepEqual(data.ids??data.items.map(x=>x.id),expected);
  }
 }
});

test('scoped text searches only one field, including each tag separately',()=>{
 const rows=['name','annotation','url','tags'].map((key,id)=>({id,[key]:key==='tags'?['Deep','Sky']:'Sky'}));
 for(const [i,field] of ['title','description','link','tags'].entries()){
  const f=normalizeFilter({field,q:'SKY'});
  assert.equal(f.field,field);
  assert.deepEqual(readFilter(filterParams(f)),f);
  assert.deepEqual(rows.filter(makePredicate(f)).map(x=>x.id),[i]);
 }
 assert.equal(rows.filter(makePredicate({q:'sky'})).length,4);
 assert.equal(rows.filter(makePredicate({field:'tags',q:'Deep Sky'})).length,0);
 for(const bad of ['field=tags&field=link','field=unknown','field=__proto__'])
  assert.throws(()=>readFilter(new URLSearchParams(bad)),/field/i);
});

test('website searches compare the complete normalized host on 20k synthetic items',()=>{
 const f={q:'EXAMPLE.test.',field:'website',include:['Sky']};
 const urls=['https://example.test:9443/a','http://EXAMPLE.test./','https://notexample.test','https://example.test.evil.test','https://sub.example.test','https://other.test/?site=example.test','https://a@example.test','file:///example.test',null,'https://example.test@evil.test'];
 const items=Array.from({length:20000},(_,i)=>({id:String(i),tags:['Sky'],url:urls[i%urls.length]}));
 const api=createOfflineApi({items,folders:[]}),q=filterParams(f);
 const ids=api('/api/item-ids?'+q).ids;
 assert.equal(ids.length,4000);
 assert.ok(ids.every(id=>Number(id)%10<2));
 assert.deepEqual(api('/api/items?limit=60&'+q).items.map(x=>x.id),ids.slice(0,60));
 for(const text of ['https://example.test','example.test/path','a@example.test','example.test:443'])
  assert.equal(items.filter(makePredicate({...f,q:text})).length,0);
});

test('scoped text pages and select all agree in paired and downloaded views',async t=>{
 const fx=await makeFixture({pairedOnly:true,mobileFactory:root=>new MobilePairing({libraryRoot:root,file:path.join(path.dirname(root),'devices.json')})});
 t.after(()=>fx.close());
 fx.items.find(x=>x.id==='COAST').url='https://illustration.test/mountain';
 const auth=fx.mobile.pair(fx.mobile.issue().value,'Synthetic');
 const headers={authorization:'Bearer '+auth.token};
 const all=await (await fetch(fx.url+'/api/items?limit=100',{headers})).json();
 const offline=createOfflineApi({items:all.items,folders:[]});
 for(const [field,q,expected] of [['title','mountain',['MOUNTAIN']],['link','mountain',['COAST']],['website','illustration.test',['COAST']],['tags','secret',[]],['description','palette',['FOREST']]]){
  for(const route of ['items','item-ids']){
   const path='/api/'+route+'?'+filterParams({field,q});
   const live=await (await fetch(fx.url+path,{headers})).json();
   assert.equal(live.appliedField,field);
   for(const data of [live,offline(path)])assert.deepEqual(data.ids??data.items.map(x=>x.id),expected);
  }
 }
});

test('browse 20k names beyond the old cutoff, prioritize exact matches and clamp stale pages',async()=>{
 const {tagPage}=await import('../public/search.mjs');
 const names=Array.from({length:20000},(_,i)=>'Item '+i);
 names.push('Item','ITEM');
 const first=tagPage(names,' item ',null,0);
 assert.equal(first.total,20001);
 assert.equal(first.names[0],'Item');
 assert.equal(first.names.length,40);
 assert.deepEqual(tagPage(names,'',null,999).names,['Item']);
 assert.deepEqual(tagPage(names,'item',['ITEM 12','item 7','absent'],7).names,['Item 7','Item 12']);
 assert.equal(tagPage(names,'',[],0).total,0);
 assert.equal(tagPage(names,'unknown',null,7).page,0);
});

test('unsupported legacy tags cannot broaden an untagged filter',async()=>{
 const {tagPage}=await import('../public/search.mjs');
 const filter=normalizeFilter({untagged:true,exclude:['Blue']});
 const invalid=['x'.repeat(257),' ','a\nb'];
 for(const tag of invalid)assert.deepEqual(setTag(filter,tag,'include'),filter);
 const valid='x'.repeat(256);
 assert.deepEqual(tagPage([...invalid,valid],'',null,0).names,[valid]);
 assert.deepEqual(setTag(filter,valid,'include').include,[valid]);
});

test('Rolling imports revisit UTC boundaries, keep metadata rules and use ordinary fixed-date queries',async()=>{
 const {rollingFilter,describeSearch,hasFilter}=await import('../public/search.mjs');
 const first=rollingFilter({missingDescription:true,folder:'F',include:['Nature']},7,Date.UTC(2028,2,2,23,59));
 assert.deepEqual([first.from,first.to],['2028-02-25','2028-03-02']);
 const saved={id:'recent',name:'Inbox',filter:first,sort:'import-desc'};
 const [profile]=normalizeSearches(JSON.parse(JSON.stringify([saved])));
 assert.match(describeSearch(profile),/Last 7 days/);
 const next=rollingFilter(profile.filter,profile.filter.days,Date.UTC(2028,2,3));
 assert.deepEqual([next.from,next.to],['2028-02-26','2028-03-03']);
 assert.equal(profile.filter.from,'2028-02-25');
 const dates=[0,Date.UTC(2028,1,25,23,59,59,999),Date.UTC(2028,1,26),Date.UTC(2028,2,3,23,59,59,999),Date.UTC(2028,2,4)];
 const rows=dates.map((importedAt,id)=>({importedAt,id,folders:['F'],tags:['Nature'],annotation:''}));
 rows.push({...rows[2],id:5,annotation:'Done'},{...rows[2],id:6,folders:['Other']},{...rows[2],id:7,tags:[]});
 const query=filterParams(next);
 assert.equal(query.has('days'),false);
 for(const f of [next,readFilter(query)])assert.deepEqual(rows.filter(makePredicate(f)).map(x=>x.id),[2,3]);
 assert.ok(hasFilter(next));
 assert.equal(normalizeSearches([{...saved,filter:{days:3666}}]).length,0);
 assert.throws(()=>rollingFilter(first,-1));
 const fixed=normalizeFilter({from:'2026-01-20',to:'2026-01-21'});
 assert.deepEqual(normalizeSearches([{...saved,filter:fixed}])[0].filter,fixed);
});

test('Rolling search undo only removes its exact unchanged rule from the original library',async()=>{
 const {undoCreatedSearch,rollingFilter}=await import('../public/search.mjs');
 const previous={id:'old',name:'Archive',filter:normalizeFilter(),sort:'import-desc',favorite:true};
 const added={...previous,id:'new',name:'Week',filter:rollingFilter({},7)};
 const snapshot={key:'one',added};
 assert.deepEqual(undoCreatedSearch([previous,added],snapshot,'one'),[previous]);
 assert.throws(()=>undoCreatedSearch([previous,added],snapshot,'two'));
 assert.throws(()=>undoCreatedSearch([previous,{...added,name:'Changed'}],snapshot,'one'));
 assert.throws(()=>undoCreatedSearch([previous],snapshot,'one'));
});
