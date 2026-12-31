import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {MobilePairing} from '../mobile-pairing.mjs';
import {loadInsights} from '../public/library-insights.mjs';
import {collectionFilter} from '../public/insights-ui.mjs';
import {makePredicate} from '../public/search.mjs';
import {mediaAsset} from '../public/navigation.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {makeFixture} from './mock.mjs';
import {virtualEagle} from './virtual-eagle.mjs';

const counts = stats => Object.fromEntries(stats.map(s => [s.key,s.count]));
const find = (stats,key) => stats.find(s => s.key === key);
const pair = fx => fx.mobile.pair(fx.mobile.issue().value, 'Synthetic phone');
test('duplicate review differentiates equal originals from lookalikes and reports only empty leaf folders and unused tags',async()=>{
  const image={name:'Photo',ext:'jpg',width:900,height:600,size:2048,tags:['Sun'],folders:[],annotation:'',url:''};
  const catalog={
    localLibrary:true,
    savedTags:['SUN','Water','water'],
    folders:[{id:'P',name:'Parent'},{id:'F',parentId:'P',name:'Assigned'},{id:'E',parentId:'P',name:'Empty'}],
    items:[
      {...image,id:'A',sha256:'a'.repeat(64),folders:['F']},
      {...image,id:'B',sha256:'a'.repeat(64)},
      {...image,id:'C',sha256:'b'.repeat(64)},
      {...image,id:'V',ext:'mp4',sha256:'c'.repeat(64)},
      {...image,id:'X',size:0}
    ]
  };
  const api=createOfflineApi(catalog);
  assert.equal(mediaAsset(api('/api/item/V'),'poster'),'/__eagle_mobile/frame/V');
  assert.equal(mediaAsset(api('/api/item/V'),'media'),'/api/media/V');
  const local=await loadInsights({api});
  assert.deepEqual(local.duplicates.map(d=>d.ids),[['A','B']]);
  assert.match(local.duplicates[0].label,/Identical/);
  assert.equal(local.compared,4);
  assert.deepEqual(local.empty.map(d=>d.label),['Parent / Empty']);
  assert.deepEqual(local.unused.map(d=>d.key),['water']);
  assert(!JSON.stringify(local).includes('a'.repeat(64)));
  const masked=await loadInsights({api,hidden:new Set(['A','X'])});
  assert.deepEqual(masked.duplicates,[]);
  assert.equal(masked.compared,3);
  assert.equal(masked.empty.length,2);
  const paired=createOfflineApi({...catalog,localLibrary:false});
  const other=await loadInsights({api:paired});
  assert.deepEqual(other.duplicates.map(d=>d.ids),[['A','B','C']]);
  assert.match(other.duplicates[0].label,/Possible/);
  assert.equal(other.unused,null);
  assert.equal(mediaAsset(paired('/api/item/V'),'poster'),'/api/poster/V');
  const mixed=api('/api/insights');
  mixed.duplicates[0].ids.push('OUTSIDE');
  await assert.rejects(loadInsights({api:()=>mixed}),/unavailable/);
});

test('dynamic collection rules merge filters without silently dropping a conflicting predicate',()=>{
  const testGif=makePredicate(collectionFilter({type:'gif',minRating:'4'},{untagged:true}));
  assert(testGif({ext:'gif',rating:5,tags:[]}));
  assert(!testGif({ext:'jpg',rating:5,tags:[]}));
  assert(!testGif({ext:'gif',rating:5,tags:['New']}));
  assert(!testGif({ext:'gif',rating:3,tags:[]}));
  assert.deepEqual(collectionFilter({include:['Leaf']},{include:['Sky']}).include,['Leaf','Sky']);
  assert.throws(()=>collectionFilter({exclude:['sky']},{include:['Sky']}),/conflicting/);
  assert.throws(()=>collectionFilter({include:['sky']},{untagged:true}),/conflicting/);
  assert.throws(()=>collectionFilter({folder:'A'},{folder:'B'}),/conflicting/);
  assert.throws(()=>collectionFilter({type:'image'},{type:'gif'}),/conflicting/);
});
const request = (fx, phone) => (route,options) => fetch(fx.url + route, {
  ...options, headers:{authorization:'Bearer ' + phone.token}
});
const get = read => async (route,options) => {
  const response = await read(route,options);
  assert.equal(response.status,200);
  return response.json();
};

test('Live insights expose only authorized compact rows and recheck a previously cached catalog',async t=>{
  const fx = await virtualEagle({profile:'protected'});
  t.after(()=>fx.close());
  const phone = pair(fx), read = request(fx,phone), api = get(read);
  assert.equal((await fetch(fx.url+'/api/insights')).status,401);
  assert.equal((await read('/api/insights',{method:'POST'})).status,405);
  const asset = await read('/library-insights.mjs');
  assert.match(asset.headers.get('content-type'),/javascript/);
  const data = await api('/api/insights');
  assert.doesNotMatch(JSON.stringify(data),/Secret|LOCKED|LOCKCHILD|Landscape tests|Mountain Study|\.library/);
  assert.deepEqual(Object.keys(data.rows[0]).sort(),['ext','folders','hasDescription','hasSource','id','tags']);
  assert.deepEqual(Object.keys(data.folders[0]).sort(),['id','name','parentId']);
  const initial = await loadInsights({api});
  assert.equal(initial.total,5);
  assert.deepEqual(counts(initial.types),{image:3,gif:1,video:1,other:0});
  assert.deepEqual(counts(initial.formats),{jpg:3,gif:1,mp4:1});
  assert.deepEqual(counts(initial.suggestions),{untagged:0,uncategorized:0,description:0,source:5});
  assert.equal(find(initial.folders,'ALPINE').label,'Nature / Alpine');
  assert.equal(find(initial.folders,'EMPTY').count,0);
  fx.folders.find(f=>f.id==='NATURE').isLocked = true;
  const refreshed = await loadInsights({api});
  assert.equal(refreshed.total,2);
  assert.doesNotMatch(JSON.stringify(refreshed),/Nature|ALPINE|MOUNTAIN|FOREST/);
  assert(fx.calls.every(([method,route])=>method==='GET' && ['/api/library/info','/api/folder/list','/api/item/list'].includes(route)));
  fx.faults.offline = true;
  assert.equal((await read('/api/insights')).status,502);
  fx.mobile.revoke(phone.deviceId);
  assert.equal((await read('/api/insights')).status,401);
});

test('Folder protection or pairing revocation during collection prevents a stale response',async t=>{
  let lock = false, change = 'lock';
  const fx = await makeFixture({
    pairedOnly:true,
    mobileFactory:libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot}),
    liveFolderRows:()=>[{id:'NATURE',name:'Nature',isLocked:lock},{id:'MOVING',name:'Motion'}],
    beforeEagle(url) {
      if (url.pathname === '/api/item/list') {
        if (change === 'lock') lock = true;
        if (change === 'revoke') fx.mobile.revoke(phone.deviceId);
      }
    }
  });
  t.after(()=>fx.close());
  const phone = pair(fx), read = request(fx,phone);
  const rejected = await read('/api/insights');
  assert.equal(rejected.status,409);
  assert.doesNotMatch(await rejected.text(),/MOUNTAIN|Nature|MOVING/);
  change = '';
  const refreshed = await get(read)('/api/catalog');
  assert.equal(refreshed.total,2,'A failed protection check must not seed the gallery cache.');
  fx.items.push({...fx.items.find(x=>x.id==='MOTION')});
  assert.equal((await read('/api/insights')).status,409);
  fx.items.pop();
  change = 'revoke';
  assert.equal((await read('/api/insights')).status,401);
});

test('Offline views use exact visible IDs, pending fields, direct nested assignments and gallery tag matching',async()=>{
  const snapshot = {
    folders:[{id:'F',name:'Child',parentId:'P'},{id:'P',name:'Parent'},{id:'EMPTY',name:'Empty'}],
    items:[
      {id:'A',ext:'JPG',folders:['P','F','F'],tags:['Nature','nature','NATURE'],annotation:'  ',url:''},
      {id:'B',ext:'pdf',folders:[],tags:[],annotation:'Notes',url:''},
      {id:'C',ext:'mp4',folders:['F'],tags:['nature'],annotation:'',url:''},
      {id:'D',ext:'gif',folders:[],tags:['Trash'],annotation:'',url:''}
    ]
  };
  const previous = structuredClone(snapshot);
  const api = createOfflineApi(snapshot);
  const hidden = new Set(['D']), edits = {B:{patch:{url:'https://example.test',tags:['Light']}},
    A:{patch:{annotation:'Pending notes'}},MISSING:{patch:{tags:['Wrong library']}}};
  const data = await loadInsights({api,hidden,edits});
  assert.equal(data.total,3);
  assert.deepEqual(counts(data.types),{image:1,gif:0,video:1,other:1});
  assert.deepEqual(counts(data.formats),{jpg:1,mp4:1,pdf:1});
  assert.deepEqual(data.tags,[{key:'nature',label:'Nature',count:2,ids:['A','C']},{key:'light',label:'Light',count:1,ids:['B']}]);
  assert.deepEqual(counts(data.folders),{F:2,P:1,EMPTY:0});
  assert.deepEqual(find(data.folders,'F'),{key:'F',label:'Parent / Child',count:2,ids:['A','C']});
  assert.deepEqual(counts(data.suggestions),{untagged:0,uncategorized:1,description:1,source:2});
  assert.deepEqual(find(data.suggestions,'description').ids,['C']);
  assert.deepEqual(find(data.suggestions,'source').ids,['A','C']);
  assert.deepEqual(find(data.suggestions,'uncategorized').ids,['B']);
  assert.deepEqual(await loadInsights({api,hidden,edits}),data);
  assert.deepEqual(snapshot,previous);
  const other = createOfflineApi({folders:[],items:[{...snapshot.items[1],id:'A',tags:['Different']}]});
  assert.deepEqual(counts((await loadInsights({api:other})).tags),{different:1});
});

test('Empty, incomplete and unavailable data remain distinct and invalid folder paths fail closed',async()=>{
  const empty = await loadInsights({api:createOfflineApi({folders:[],items:[]})});
  assert.equal(empty.total,0);
  assert(empty.types.concat(empty.suggestions).every(stat=>stat.count===0 && !stat.ids.length));
  const unknown = await loadInsights({api:async()=>({folders:[],rows:[
    {id:'A',ext:'jpg',folders:[],tags:[],hasDescription:false,hasSource:false},
    {id:'B',ext:'gif',folders:[],tags:[],hasDescription:true,hasSource:null}
  ]})});
  assert.equal(find(unknown.suggestions,'description').count,1);
  assert.equal(find(unknown.suggestions,'source').count,null);
  assert.deepEqual(find(unknown.suggestions,'source').ids,[]);
  for (const data of [null, {}, {status:'unavailable'}, {folders:[],rows:[{id:'X'},{id:'X'}]},
    {rows:[],folders:[{id:'F',parentId:'F'}]}, {rows:[],folders:[{id:'F',name:'x'.repeat(4097)}]},
    {rows:[],folders:Array.from({length:1100},(_,i)=>({id:'F'+i,name:'n'.repeat(2000)}))}]) {
    await assert.rejects(loadInsights({api:async()=>data}),/unavailable/);
  }
  const controller = new AbortController();
  await assert.rejects(loadInsights({signal:controller.signal,api:async(route,{signal})=>{
    assert.equal(signal,controller.signal);
    controller.abort();
    return {rows:[],folders:[]};
  }}),{name:'AbortError'});
});

test('20,000 items use one bounded projection, with neither per-item reads nor media or metadata writes',async t=>{
  const fx = await virtualEagle({profile:'stress',size:20000});
  t.after(()=>fx.close());
  const read = request(fx,pair(fx));
  let queries = 0;
  const result = await loadInsights({api:async(route,options)=>{
    queries++;
    assert.equal(route,'/api/insights');
    const response = await read(route,options);
    assert.equal(response.status,200);
    const raw = await response.text();
    assert(raw.length < 4 * 1024 * 1024);
    return JSON.parse(raw);
  }});
  assert.equal(queries,1);
  assert.equal(result.total,20000);
  assert.equal(find(result.types,'image').count,19998);
  assert.equal(find(result.tags,'landscape').count,19995);
  assert.equal(find(result.folders,'ALPINE').count,19995);
  assert.equal(find(result.suggestions,'source').ids.length,20000);
  assert.equal(fx.calls.filter(([,route])=>route==='/api/item/list').length,101);
  assert(fx.calls.every(([method,route])=>method==='GET' && ['/api/library/info','/api/folder/list','/api/item/list'].includes(route)));
});

test('visual groups use texture and dominant color without mistaking flat frames for matches',async()=>{
  const {scanPreviews}=await import('../public/library-insights.mjs');
  const sample=(red,blue,grid)=>Uint8ClampedArray.from(Array.from({length:81},(_,i)=>
    grid&&i%2?[24,24,24,255]:[red,20,blue,255]).flat());
  const frames={A:sample(230,10,true),B:sample(211,12,true),C:sample(5,220,true),
    D:sample(230,10,false),E:sample(230,10,false),F:new Uint8ClampedArray(324)};
  const result=await scanPreviews(Object.keys(frames),async id=>frames[id],new AbortController().signal);
  assert.deepEqual(result.similar.map(row=>row.ids),[['A','B']]);
  assert.deepEqual(result.colors.map(row=>[row.label,row.count]),[['Red',4],['Blue',1]]);
  assert.equal(result.checked,5);
  assert(!JSON.stringify(result).includes('hash'));
});

test('visual analysis caps requests, ignores missing previews, deduplicates IDs and aborts before another request',async()=>{
  const {scanPreviews}=await import('../public/library-insights.mjs');
  const ids=['../bad','X','X',...Array.from({length:150},(_,i)=>'A'+i)];
  const calls=[],controller=new AbortController();
  const result=await scanPreviews(ids,async id=>{calls.push(id);throw Error('missing');},controller.signal);
  assert.deepEqual(calls,['X',...ids.slice(3,122)]);
  assert.equal(result.checked,0);
  let attempts=0;
  await assert.rejects(scanPreviews(ids,async()=>{attempts++;controller.abort();},controller.signal),{name:'AbortError'});
  assert.equal(attempts,1);
});

test('visual ranges cover stills then GIFs once across scan boundaries',async()=>{
  const {previewRange}=await import('../public/library-insights.mjs');
  const images=Array.from({length:121},(_,i)=>'A'+i);
  const types=[{ids:images},{ids:['G1','G2']}];
  assert.deepEqual(previewRange(types,0),images.slice(0,120));
  assert.deepEqual(previewRange(types,120),['A120','G1','G2']);
  assert.deepEqual(previewRange(types,240),[]);
});

test('source host review stays local, hides deleted rows and strips URL details without grouping by suffix',async()=>{
 const items=['https://EXAMPLE.test/a?token=secret','http://example.test:8080/b','https://img.example.test/a',
   'https://user:password@example.test/a','file:///offline/a','invalid','https://hidden.example/a','https://trash.example/','https://old.example/']
   .map((url,i)=>({id:'I'+i,ext:'jpg',tags:[],folders:[],url,isDeleted:i===7}));
 for(const localLibrary of [true,false]){
  const api=createOfflineApi({items,folders:[],localLibrary});
  const data=await loadInsights({api,hidden:new Set(['I6']),edits:{I8:{patch:{url:'https://example.test/edited'}}}});
  assert(!JSON.stringify(api('/api/insights')).includes('example.test'));
  assert(!JSON.stringify(data).match(/secret|password|hidden\.example|old\.example|trash\.example/));
  if(localLibrary){
   assert.deepEqual(counts(data.sources),{'example.test':3,'img.example.test':1});
   assert.deepEqual(find(data.sources,'example.test').ids,['I0','I1','I8']);
  }else assert.equal(data.sources,null);
 }
});

test('source website cap removes incomplete groups and preserves the rest of Insights',async()=>{
 const items=Array.from({length:4097},(_,i)=>({id:'X'+i,ext:'jpg',tags:[],folders:[],url:'https://h'+i+'.example/path'}));
 const api=createOfflineApi({items,folders:[],localLibrary:true});
 const result=await loadInsights({api});
 assert.equal(result.total,4097);assert.equal(result.sources,null);assert.equal(result.sourceLimit,true);
 assert.equal(find(result.formats,'jpg').count,4097);
});

test('invalid DNS labels and deleted IDs never resolve to source groups',async()=>{
 const items=['https://../','https://a..example/','https://.example/','https://valid.example./','https://gone.example/']
  .map((url,i)=>({id:'A'+i,ext:'jpg',tags:[],folders:[],url,isDeleted:i===4}));
 const api=createOfflineApi({items,folders:[],localLibrary:true});
 assert.equal(api('/api/insights').sourceHostFor('A4'),'');
 assert.deepEqual(counts((await loadInsights({api})).sources),{'valid.example':1});
});

test('offline coverage intersects the visible catalog and refuses an unknown or changing index',async()=>{
 const {offlineCoverage}=await import('../public/library-insights.mjs');
 const rows=['A','B','HIDDEN','D'].map((id,i)=>({id,ext:['jpg','mp4','gif','zip'][i],tags:[],folders:[]}));
 const data=await loadInsights({api:async()=>({rows,folders:[]}),hidden:new Set(['HIDDEN'])});
 const state={ready:true,online:true,offlineIndexReady:true,ids:['A','HIDDEN','FOREIGN']};
 const result=offlineCoverage(data,state,false);
 assert.deepEqual(result.saved.ids,['A']);
 assert.deepEqual(result.missing.ids,['B','D']);
 assert.deepEqual(result.byType.map(x=>x.count),[0,0,1,1]);
 for(const change of [{ids:null},{ids:['B','B']},{ids:['bad id']},{syncing:true},{online:false},{ready:false},{offlineIndexReady:false},{standalone:true}]){
   assert.equal(offlineCoverage(data,{...state,...change},false),null);
 }
 assert.equal(offlineCoverage(data,state,true),null);
 assert.equal(offlineCoverage(data,{...state,ids:[]},false).missing.count,3);
 assert.equal(offlineCoverage(data,{...state,ids:['A','B','D']},false).missing.count,0);
});

test('large offline coverage retains only catalog IDs and stable category order',async()=>{
 const {offlineCoverage}=await import('../public/library-insights.mjs');
 const ids=Array.from({length:50000},(_,i)=>'id'+i);
 const types=[{label:'Images',key:'image',ids}];
 const plan=offlineCoverage({types,total:ids.length},{ready:true,online:true,offlineIndexReady:true,ids:ids.filter((_,i)=>i%2===0)},false);
 assert.equal(plan.saved.count,25000);
 assert.equal(plan.missing.count,25000);
 assert.equal(plan.missing.ids.at(-1),'id49999');
});

function referenceGrid(axis,shift=0){
 return Uint8ClampedArray.from(Array.from({length:81},(_,i)=>{
   const step=axis==='x'?i%9:axis==='y'?Math.floor(i/9):0;
   return [60+step*20+shift,15+step*3,15+step*3,255];
 }).flat());
}
test('reference scan crosses ranges, ranks across continuations and rejects unrelated same-color patterns',async()=>{
 const {referenceSearch}=await import('../public/library-insights.mjs');
 const ids=Array.from({length:50000},(_,i)=>'R'+i);
 const calls=[],signal=new AbortController().signal;
 const task=await referenceSearch('R0',ids,async id=>{
  calls.push(id);
  if(id==='R30')throw Error('unavailable');
  if(id==='R0'||id==='R412')return referenceGrid('x');
  if(id==='R179'){const grid=referenceGrid('x',2);grid[0]+=10;return grid}
  return referenceGrid('y');
 },signal);
 const first=await task.next();
 assert.deepEqual(first.ids,['R0','R179']);
 assert.equal(first.unavailable,1);
 assert.equal(first.checked,240);
 assert.equal(first.total,49999);
 assert.equal(calls.length,241);
 const more=await task.next();
 assert.deepEqual(more.ids,['R0','R412','R179']);
 assert.equal(more.checked,480);
 assert.equal(new Set(calls).size,481);
});
test('reference search bounds results, handles low detail and aborts in flight',async()=>{
 const {referenceSearch}=await import('../public/library-insights.mjs');
 const ids=Array.from({length:600},(_,i)=>'P'+i);
 const c=new AbortController(),flat=referenceGrid('flat'),sample=referenceGrid('x');
 await assert.rejects(referenceSearch('P0',ids,async()=>flat,c.signal),/detail/);
 await assert.rejects(referenceSearch('outside',ids,async()=>sample,c.signal),/available/);
 const task=await referenceSearch('P0',ids,async()=>sample,c.signal);
 const result=await task.next();
 assert.equal(result.ids.length,100);
 assert.equal(result.matches,240);
 let reads=0;
 const abort=await referenceSearch('P0',ids,async()=>{if(++reads===4)c.abort();return sample},c.signal);
 await assert.rejects(abort.next(),{name:'AbortError'});
 assert.equal(reads,4);
});
test('reference index only enumerates active local images and GIFs',()=>{
 const items=[{id:'pic',ext:'jpg'},{id:'clip',ext:'mp4'},{id:'gone',ext:'png',isDeleted:true},{id:'anim',ext:'gif'}];
 const api=createOfflineApi({items,folders:[],localLibrary:true});
 assert.deepEqual(api('/api/local-visual-ids'),['pic','anim']);
 assert.throws(()=>createOfflineApi({items,folders:[]})('/api/local-visual-ids'));
});

test('animation search keeps phase and partial overlap, rejects flat, static and unrelated red scenes',async()=>{
 const {motionScore,sampleIndices}=await import('../public/library-insights.mjs');
 const x=referenceGrid('x'),y=referenceGrid('y'),flat=referenceGrid('none');
 const mirror=p=>Uint8ClampedArray.from(p,(_,i)=>p[(80-Math.floor(i/4))*4+i%4]);
 const reel=[x,y,mirror(x),mirror(y),x,y,mirror(x),mirror(y)];
 assert.deepEqual(sampleIndices([5,800,10],4),[1,1,1,1]);
 assert.equal(motionScore(reel,reel.slice(3).concat(reel.slice(0,3))).matches,8);
 assert.equal(motionScore(reel,[flat,flat,x,y,mirror(x),flat,flat,flat]).matches,3);
 for(const other of [[x],Array(8).fill(x),Array(8).fill(flat),[x,mirror(x),x,mirror(x),x,mirror(x),x,mirror(x)]])
   assert.equal(motionScore(reel,other),null);
});

test('animation search bounds reads and ranking across a large local catalog and stops on abort',async()=>{
 const {animationSearch}=await import('../public/library-insights.mjs');
 const ids=Array.from({length:50000},(_,i)=>'A'+i);
 const x=referenceGrid('x'),y=referenceGrid('y'),flat=referenceGrid('none');
 const controller=new AbortController();
 let reads=0;
 const scan=await animationSearch('A0',ids,async id=>{
   reads++;
   if(id==='A126')controller.abort();
   if(id==='A3')throw Error('missing');
   return id==='A0'?[x,y,x,y,x,y,x,y]:id==='A123'?[y,x,y,x,y,x,y,x]:Array(8).fill(flat);
 },controller.signal);
 for(let i=1;i<=10;i++){
   const result=await scan.next();
   assert.equal(result.checked,i*12);
   assert.equal(result.matches,0);assert.equal(result.unavailable,1);
 }
 assert.equal(reads,121);
 await assert.rejects(scan.next(),{name:'AbortError'});
 assert.equal(reads,127);
 const second=await animationSearch('A0',ids.slice(0,15),async id=>id==='A0'||id==='A13'?[y,x,y,x,y,x,y,x]:null,new AbortController().signal);
 await second.next();const result=await second.next();
 assert.deepEqual(result.ids,['A0','A13']);assert.equal(result.evidence.get('A13'),8);
});
