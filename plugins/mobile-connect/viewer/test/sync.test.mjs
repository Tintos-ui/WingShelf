import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {writeFile,readFile,stat} from 'node:fs/promises';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import {SyncPlans,selectSyncRows,syncCatalog,fileRevision} from '../sync.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
const mobileFactory=libraryRoot=>new MobilePairing({file:path.join(path.dirname(libraryRoot),'devices.json'),libraryRoot});
test('sync plan scopes selected folder descendants, deduplication and ancestors, device ID and expiry',()=>{
 const c={folders:[{id:'P',name:'Parent',depth:0,parentId:null},{id:'S',name:'Sub',depth:1,parentId:'P'},{id:'O',name:'Other',depth:0,parentId:null}],items:new Map()};
 for(const [id,folders,ext] of [['1',['P','S'],'jpg'],['2',['S'],'mp4'],['3',['O'],'jpg'],['4',[],'jpg'],['5',['S'],'zip']])c.items.set(id,{id,folders,ext,size:10});
 const supported=e=>e!=='zip';
 const r=selectSyncRows(c,{all:false,folders:['P','S']},supported);
 assert.deepEqual(r.rows.map(x=>x.id),['1','2']);
 assert.deepEqual(r.folders.map(x=>x.id),['P','S']);
 assert.deepEqual(selectSyncRows(c,{all:true,folders:[]},supported).rows.map(x=>x.id),['1','2','3','4']);
 assert.equal(syncCatalog(c,supported).folders[0].count,2);
 assert.throws(()=>selectSyncRows(c,{all:false,folders:['MISSING']},supported),{status:400});
 let now=100;const plans=new SyncPlans(()=>now),p=plans.create('a',c,{all:false,folders:['S']},supported);
 assert.throws(()=>plans.get(p.id,'b'),{status:404});assert.equal(plans.get(p.id,'a'),p);now+=3600001;assert.throws(()=>plans.get(p.id,'a'),{status:404});
});
test('paired-only incremental sync: full metadata, protected exclusions, real revisions and ranged file downloads, per-device scope and revoke',async()=>{
 const f=await makeFixture({testMode:true,mobileFactory});
 try{
  const request=(route,token,options={})=>fetch(f.url+'/api/mobile/sync/'+route,{...options,headers:{...(options.headers||{}),...(token?{Authorization:'Bearer '+token}:{})}});
  assert.equal((await request('catalog')).status,401);
  const a=f.mobile.pair(f.mobile.issue().value,'Device A'),b=f.mobile.pair(f.mobile.issue().value,'Device B');
  const catalog=await(await request('catalog',a.token)).json();assert.equal(catalog.total,5);assert(!catalog.folders.some(x=>x.id==='LOCK'||x.id==='LOCKCHILD'));
  const postPlan=async selection=>{const r=await request('plan',a.token,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(selection)});assert.equal(r.status,200);return r.json()};
  const plan=await postPlan({all:false,folders:['MOVING']});
  assert.equal(plan.total,2);
  assert.equal((await request('page?plan='+plan.planId+'&offset=0',b.token)).status,404);
  const page=await(await request('page?plan='+plan.planId+'&offset=0',a.token)).json();
  assert.equal(page.next,2);assert.deepEqual(page.rows.map(r=>r.item.id),['MOTION','CLIP']);assert.equal(page.skipped.length,0);
  const gif=page.rows[0];assert.match(gif.item.annotation,/Animated GIF/);assert(gif.files.poster);assert.equal(gif.files.thumb.revision,gif.files.media.revision);
  const clip=page.rows[1];assert(clip.files.thumb);assert.equal(clip.files.media.type,'video/mp4');
  const file=(id,variant,rev)=>'file?'+new URLSearchParams({plan:plan.planId,id,variant,revision:rev});
  let response=await request(file('CLIP','media',clip.files.media.revision),a.token,{headers:{Range:'bytes=0-63'}});
  assert.equal(response.status,206);assert.equal((await response.arrayBuffer()).byteLength,64);
  assert.equal(response.headers.get('etag'),'"'+clip.files.media.revision+'"');
  assert.equal((await request(file('MOUNTAIN','media',clip.files.media.revision),a.token)).status,404);
  const plan2=await postPlan({all:true,folders:[]});const next=await(await request('page?plan='+plan2.planId+'&offset=0',a.token)).json();
  assert.equal(next.rows.length,5);assert.equal(next.rows.find(x=>x.item.id==='CLIP').files.media.revision,clip.files.media.revision);
  const original=path.join(f.libraryRoot,'images','CLIP.info','Video Study.mp4');
  const before=await readFile(original);await writeFile(original,Buffer.concat([before,Buffer.from('change')]));
  const changed=await fileRevision(original,'video/mp4');assert.notEqual(changed.revision,clip.files.media.revision);
  assert.equal((await request('file?'+new URLSearchParams({plan:plan2.planId,id:'CLIP',variant:'media',revision:clip.files.media.revision}),a.token)).status,409);
  const one=await postPlan({all:false,folders:[],items:['MOTION']});
  assert.equal(one.total,1);
  const individualPage=await(await request('page?plan='+one.planId+'&offset=0',a.token)).json();
  assert.deepEqual(individualPage.rows.map(r=>r.item.id),['MOTION']);
  const individualExcluded=await postPlan({all:true,folders:[],excludeItems:['MOTION'],excludeFolders:['MOVING']});
  const filtered=await(await request('page?plan='+individualExcluded.planId+'&offset=0',a.token)).json();
  assert(!filtered.rows.some(r=>['MOTION','CLIP'].includes(r.item.id)));
  f.mobile.revoke(a.deviceId);assert.equal((await request('catalog',a.token)).status,401);
  assert(f.calls.every(([method])=>method==='GET'));
 }finally{await f.close()}
});
test('offline query API mimics live search, tags, sorting, folders, ID selection and read-only state',()=>{
 const snap={folders:[{id:'A',name:'Folder A',depth:0}],items:[
  {id:'X',name:'Zebra',annotation:'Full notes about motion',tags:['Motion'],folders:['A'],ext:'gif',size:9000,importedAt:2},
  {id:'Y',name:'Apple',annotation:'Other',tags:['Color'],folders:[],ext:'jpg',size:500,importedAt:1}
 ]};
 const api=createOfflineApi(snap);
 assert.deepEqual(api('/api/session'),{authenticated:true,testMode:false,paired:true,offline:true});
 assert.equal(api('/api/catalog').total,2);
 assert.deepEqual(api('/api/catalog').tags,['Color','Motion']);
 assert.equal(api('/api/items?folder=A&q=full&type=gif').items[0].annotation,snap.items[0].annotation);
 assert.deepEqual(api('/api/item-ids?sort=name-asc').ids,['Y','X']);
 assert.deepEqual(api('/api/items?sort=size-desc&limit=1&offset=1').items.map(x=>x.id),['Y']);
 assert.deepEqual(api('/api/items-by-id?ids=Y,X,Y').items.map(x=>x.id),['Y','X']);
 assert.equal(api('/api/item/X').name,'Zebra');assert.throws(()=>api('/api/item/MISSING'));
 assert.throws(()=>api('/api/items',{method:'POST'}));
});

test('individual sync, folder exclusions, duplicate membership and protected scope',()=>{
 const c={folders:[{id:'P',parentId:null},{id:'S',parentId:'P'},{id:'O',parentId:null}],items:new Map()};
 for(const [id,folders,ext] of [['1',['P'],'jpg'],['2',['S'],'mp4'],['3',['O','S'],'jpg'],['4',[],'jpg'],['5',['S'],'zip']])c.items.set(id,{id,folders,ext,size:10});
 const select=selection=>selectSyncRows(c,{all:false,folders:[],...selection},e=>e!=='zip');
 assert.deepEqual(select({items:['2','4','5','UNKNOWN']}).rows.map(x=>x.id),['2','4']);
 assert.deepEqual(select({items:['2']}).folders.map(x=>x.id),['P','S']);
 assert.deepEqual(select({all:true,excludeFolders:['P'],excludeItems:['4']}).rows.map(x=>x.id),['3']);
 assert.deepEqual(select({folders:['P'],excludeFolders:['S'],items:['2']}).rows.map(x=>x.id),['1','2']);
 assert.deepEqual(select({all:true,excludeFolders:['P'],folders:['S'],excludeItems:['2']}).rows.map(x=>x.id),['3','4']);
 assert.deepEqual(select({items:['2'],excludeItems:['2']}).rows,[]);
 assert.throws(()=>select({items:['../escape']}),{status:400});
});

test('summary counts each item once per ancestor even for cycles, siblings and unknown folders',()=>{
 const folders=[{id:'A',parentId:'B'},{id:'B',parentId:'A'},{id:'C',parentId:'A'}];
 const items=new Map([
  [0,{folders:['C','A','C','unknown'],size:7,ext:'png'}],
  [1,{folders:['A','B'],size:4,ext:'jpg'}],
  [2,{folders:['C'],size:20,ext:'zip'}],
  [3,{folders:[],size:10,ext:'jpg'}]
 ]);
 const snapshot=JSON.stringify(folders);
 const out=syncCatalog({folders,items},ext=>ext!=='zip');
 assert.equal(JSON.stringify(folders),snapshot);
 assert.equal(out.total,3);assert.equal(out.bytes,21);
 assert.deepEqual(out.folders,folders.map((row,i)=>({...row,count:i===2?1:2,bytes:i===2?7:11})));
});
