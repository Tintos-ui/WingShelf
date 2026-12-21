import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {writeFile,readFile,rm,mkdir,symlink,rename,copyFile} from 'node:fs/promises';
import {normalizeFolders} from '../folder-tree.mjs';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import trash from '../../js/trash.cjs';

test('live folder tree includes empty and deeply nested rows, honors old and live protection and refuses orphan/cyclic rows',()=>{
 const old=[{id:'P',name:'Parent'},{id:'LOCK',password:'hash',children:[{id:'L'}]}];
 const live=[{id:'G',name:'Grandchild',parent:'C'},{id:'P',name:'Parent',children:[{id:'C',name:'Empty child'}]},{id:'LOCK',children:[{id:'L',children:[{id:'H'}]}]},{id:'ORPHAN',parent:'missing'},{id:'A',parent:'B'},{id:'B',parent:'A'}];
 const {folders,blocked}=normalizeFolders(old,live);
 assert.deepEqual(folders.map(f=>[f.id,f.parentId,f.depth]),[['P',null,0],['C','P',1],['G','C',2]]);
 for(const id of ['LOCK','L','H','ORPHAN','A','B'])assert(blocked.has(id),id);
});

test('fresh live folder list verifies native-created nested empty folders and refreshes the paired catalog',async()=>{
 const live=[{id:'NATURE',name:'Nature',children:[]},{id:'MOVING',name:'Motion',children:[]}];
 const bridge=async request=>{
  if(request.op==='folder-create'){live[0].children.push({id:'CHILD',name:request.name,description:request.description,children:[]});return {ok:true,id:'CHILD'}}
  return {groups:[],tags:[],folderManage:true};
 };
 const fx=await makeFixture({protectedFolders:false,liveFolderRows:()=>live,pairedOnly:true,mobileFactory:lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib}),metadataFactory:()=>async()=>({}),organizationBridge:bridge});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token,'content-type':'application/json'};
  const r=await fetch(fx.url+'/api/mobile/sync/organization',{method:'POST',headers:h,body:JSON.stringify({op:'folder-create',name:'Empty child',description:'',parentId:'NATURE'})});
  assert.equal(r.status,200);assert.equal((await r.json()).operation.ok,true);
  const c=await (await fetch(fx.url+'/api/catalog?refresh=1',{headers:h})).json();
  assert.deepEqual(c.folders.find(f=>f.id==='CHILD'),{id:'CHILD',name:'Empty child',description:'',parentId:'NATURE',depth:1,count:0,bytes:0});
 }finally{await fx.close()}
});

test('Trash native API prevalidates scope, lists only accessible deleted rows, handles partial failure',async()=>{
 const a={id:'A',name:'A',folders:['P'],isDeleted:false,async moveToTrash(){this.isDeleted=true;return true}};
 const b={id:'B',name:'B',folders:['P'],isDeleted:false,async moveToTrash(){return false}};
 const c={id:'C',name:'C',folders:['hidden'],isDeleted:true,async moveToTrash(){throw Error('must not call')}};
 const all=[a,b,c],api={item:{getById:async id=>all.find(x=>x.id===id),getAll:async()=>all}};
 const run=(request,auth=true,global=true)=>trash.applyTrash({api,request:{...request,allowedFolderIds:['P']},isAuthorized:()=>auth,sameScope:()=>true,globalAllowed:global});
 await assert.rejects(run({op:'trash-move',ids:['A','C']}),/unavailable/);assert.equal(a.isDeleted,false);
 await assert.rejects(run({op:'trash-move',ids:['A']},false),/disabled/);
 await assert.rejects(run({op:'trash-list'},true,false),/protected/);
 const outcome=await run({op:'trash-move',ids:['A','B']});assert.equal(outcome.ok,false);assert.deepEqual(outcome.appliedIds,['A']);assert.equal(b.isDeleted,false);
 assert.deepEqual((await run({op:'trash-list'},false)).items.map(x=>x.id),['A']);
 await assert.rejects(run({op:'trash-restore',ids:['A']}),/Invalid/);
});

test('Trash HTTP requires paired native write auth, excludes moved media from gallery and rejects unsupported permanent deletion',async()=>{
 let fx;const bridge=async(request)=>{
  if(request.op==='trash-move'){
   for(const id of request.ids){const row=fx.items.find(x=>x.id===id);row.isDeleted=true;await writeFile(path.join(fx.libraryRoot,'images',id+'.info','metadata.json'),JSON.stringify(row));}
   return {ok:true,appliedIds:request.ids};
  }
  if(request.op==='trash-list')return {items:fx.items.filter(x=>x.isDeleted).map(x=>({id:x.id,name:x.name})),total:1};
  return {groups:[],tags:[],trashManage:true,trashList:true};
 };
 fx=await makeFixture({protectedFolders:false,hideDeletedFromApi:true,pairedOnly:true,mobileFactory:lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib}),metadataFactory:()=>async()=>({}),organizationBridge:bridge});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token,'content-type':'application/json'},route=fx.url+'/api/mobile/sync/organization';
  assert.equal((await fetch(fx.url+'/api/trash')).status,401);
  assert.equal((await fetch(route,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({op:'trash-move',ids:['MOTION']})})).status,401);
  const r=await fetch(route,{method:'POST',headers:h,body:JSON.stringify({op:'trash-move',ids:['MOTION']})});assert.equal(r.status,200);assert.equal((await r.json()).operation.ok,true);
  assert.deepEqual((await (await fetch(fx.url+'/api/trash',{headers:h})).json()).items.map(x=>x.id),['MOTION']);
  // A desktop-originated trash action was never sent through WingShelf.
  const row=fx.items.find(x=>x.id==='COAST');row.isDeleted=true;await writeFile(path.join(fx.libraryRoot,'images','COAST.info','metadata.json'),JSON.stringify(row));
  assert.deepEqual((await (await fetch(fx.url+'/api/trash',{headers:h})).json()).items.map(x=>x.id).sort(),['COAST','MOTION']);
  const thumb=await fetch(fx.url+'/api/trash/thumb/MOTION',{headers:h});assert.equal(thumb.status,200);assert.equal(thumb.headers.get('content-type'),'image/jpeg');assert.ok((await thumb.arrayBuffer()).byteLength>0);
  assert.equal((await fetch(fx.url+'/api/trash/thumb/FOREST',{headers:h})).status,404);
  assert.equal((await fetch(fx.url+'/api/trash/thumb/MOTION')).status,401);
  row.isDeleted=false;await writeFile(path.join(fx.libraryRoot,'images','COAST.info','metadata.json'),JSON.stringify(row));
  assert.deepEqual((await (await fetch(fx.url+'/api/trash',{headers:h})).json()).items.map(x=>x.id),['MOTION']);
  assert.equal((await fetch(fx.url+'/api/trash/thumb/COAST',{headers:h})).status,404);
  const c=await (await fetch(fx.url+'/api/catalog?refresh=1',{headers:h})).json();assert.equal(c.total,4);
  assert.equal((await fetch(route,{method:'POST',headers:h,body:JSON.stringify({op:'trash-list'})})).status,400);
  assert.equal((await fetch(route,{method:'POST',headers:h,body:JSON.stringify({op:'trash-delete',ids:['MOTION']})})).status,400);
 }finally{await fx.close()}
});

test('read-only Trash scan omits unsafe/unknown metadata and follows disk removals without changing live catalog',async()=>{
 const factory=lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib});
 const fx=await makeFixture({protectedFolders:false,hideDeletedFromApi:true,pairedOnly:true,mobileFactory:factory,organizationBridge:async()=>({groups:[]})});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token};
  const images=path.join(fx.libraryRoot,'images');
  const id='MOUNTAIN',row=fx.items.find(x=>x.id===id);row.isDeleted=true;
  const file=path.join(images,id+'.info','metadata.json');
  await writeFile(file,JSON.stringify(row));const before=await readFile(file);
  await mkdir(path.join(images,'UNKNOWN.info'));
  await writeFile(path.join(images,'UNKNOWN.info','metadata.json'),JSON.stringify({id:'UNKNOWN',name:'Do not expose',isDeleted:true,folders:['UNKNOWN_FOLDER']}));
  await symlink(path.join(images,id+'.info'),path.join(images,'REDIRECT.info'),'junction');
  const get=async()=>await (await fetch(fx.url+'/api/trash',{headers:h})).json();
  const data=await get();assert.equal(data.total,1);assert.equal(data.skipped,2);assert.equal(data.items[0].id,id);
  assert.deepEqual(await readFile(file),before,'reader cannot write metadata');
  for(const key of ['UNKNOWN','REDIRECT'])assert.equal((await fetch(fx.url+'/api/trash/thumb/'+key,{headers:h})).status,404);
  await rm(path.join(images,id+'.info'),{recursive:true});
  assert.equal((await get()).total,0);
  assert.equal((await fetch(fx.url+'/api/trash/thumb/'+id,{headers:h})).status,404);
 }finally{await fx.close()}
 const restricted=await makeFixture({pairedOnly:true,mobileFactory:factory,organizationBridge:async()=>({groups:[]})});
 try{
  const p=restricted.mobile.pair(restricted.mobile.issue().value,'Test'),h={authorization:'Bearer '+p.token};
  assert.equal((await fetch(restricted.url+'/api/trash',{headers:h})).status,403);
  assert.equal((await fetch(restricted.url+'/api/trash/thumb/LOCKED',{headers:h})).status,403);
 }finally{await restricted.close()}
});

test('global tag removal previews exact affected media, rejects stale confirmation, preserves unrelated tags',async()=>{
 const fx=await makeFixture({protectedFolders:false,pairedOnly:true,mobileFactory:lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib}),metadataFactory:({items})=>async edit=>{
  const row=items.find(x=>x.id===edit.id);
  if(JSON.stringify(row.tags)!==JSON.stringify(edit.base.tags))return {status:'conflict'};
  row.tags=edit.patch.tags;return {status:'saved'};
 },organizationBridge:async()=>({groups:[]})});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token,'content-type':'application/json'},route=fx.url+'/api/mobile/sync/organization';
  const post=(suffix,body)=>fetch(route+suffix,{method:'POST',headers:h,body:JSON.stringify(body)});
  const command={op:'tag-remove-media',tags:['Nature']};
  const preview=await (await post('/preview',command)).json();assert.equal(preview.affected,3);
  assert.equal(fx.items.find(x=>x.id==='COAST').tags.includes('Nature'),true);
  assert.equal((await post('',{...command,affected:3,fingerprint:'stale'})).status,409);
  const applied=await (await post('',{...command,affected:preview.affected,fingerprint:preview.fingerprint})).json();
  assert.equal(applied.operation.ok,true);assert.equal(applied.operation.appliedCount,3);
  assert.deepEqual(fx.items.find(x=>x.id==='COAST').tags,['Color']);
  assert.deepEqual(fx.items.find(x=>x.id==='MOTION').tags,['Motion']);
 }finally{await fx.close()}
});


test('Trash media supports renamed files, missing API deleted status, scoped range playback and read-only metadata',async()=>{
 const fx=await makeFixture({protectedFolders:false,omitDeletedInfoFlag:true,pairedOnly:true,mobileFactory:lib=>new MobilePairing({file:path.join(path.dirname(lib),'devices.json'),libraryRoot:lib}),organizationBridge:async()=>({groups:[]})});
 try{
  const pair=fx.mobile.pair(fx.mobile.issue().value,'Test'),h={authorization:'Bearer '+pair.token};
  const images=path.join(fx.libraryRoot,'images');
  for(const id of ['MOUNTAIN','MOTION','CLIP']){const row=fx.items.find(x=>x.id===id);row.isDeleted=true;await writeFile(path.join(images,id+'.info','metadata.json'),JSON.stringify(row))}
  const mountain=path.join(images,'MOUNTAIN.info');
  await rename(path.join(mountain,'Mountain Study.jpg'),path.join(mountain,'Truncated.jpg'));
  const motion=path.join(images,'MOTION.info');
  await rename(path.join(motion,'Motion Study.gif'),path.join(motion,'Short.gif'));
  await rename(path.join(motion,'Motion Study_thumbnail.jpg'),path.join(motion,'Short.gif_thumbnail.jpg'));
  const get=(variant,id,extra={})=>fetch(fx.url+'/api/trash/'+variant+'/'+id,{headers:{...h,...extra}});
  const list=await (await fetch(fx.url+'/api/trash',{headers:h})).json();assert.equal(list.total,3);
  assert.equal((await get('thumb','MOUNTAIN')).status,200);
  const still=await get('poster','MOTION');assert.equal(still.status,200);assert.equal(still.headers.get('content-type'),'image/jpeg');await still.arrayBuffer();
  const gif=await get('media','MOTION');assert.equal(gif.status,200);assert.equal(gif.headers.get('content-type'),'image/gif');assert.match(Buffer.from(await gif.arrayBuffer()).subarray(0,6).toString(),/^GIF8/);
  const video=await get('media','CLIP',{range:'bytes=0-31'});assert.equal(video.status,206);assert.match(video.headers.get('content-range'),/^bytes 0-31\//);assert.equal((await video.arrayBuffer()).byteLength,32);
  const head=await fetch(fx.url+'/api/trash/media/CLIP',{method:'HEAD',headers:h});assert.equal(head.status,200);assert.ok(Number(head.headers.get('content-length'))>32);
  assert.equal((await get('media','CLIP',{range:'bytes=999999999-'})).status,416);
  const details=await (await get('item','MOTION')).json();assert.equal(details.annotation,'Animated GIF: moving circle.');assert.deepEqual(details.tags,['Motion']);assert.deepEqual(details.folders,['MOVING']);
  assert.equal((await fetch(fx.url+'/api/media/MOTION',{headers:h})).status,404);
  // Unrecognized/ambiguous names must not serve an unrelated file.
  await copyFile(path.join(mountain,'Truncated.jpg'),path.join(mountain,'Other.jpg'));
  assert.equal((await get('media','MOUNTAIN')).status,415);
  await rm(path.join(mountain,'Other.jpg'));
  await rm(path.join(motion,'Short.gif'));
  await symlink(path.join(images,'CLIP.info','Video Study.mp4'),path.join(motion,'Short.gif'));
  assert.notEqual((await get('media','MOTION')).status,200);
  const clip=fx.items.find(x=>x.id==='CLIP');clip.isDeleted=false; // API reports restore before disk catches up
  assert.equal((await get('media','CLIP')).status,404);
  fx.mobile.revoke(pair.deviceId);assert.equal((await get('media','MOUNTAIN')).status,401);
 }finally{await fx.close()}
});
