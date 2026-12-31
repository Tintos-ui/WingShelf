import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import {localAI,loopback} from '../local-ai.mjs';
const model={name:'test:latest',digest:'a'.repeat(64)};
async function fixture(t){
 const state={disabled:true,model,paths:[],calls:[],capabilities:['vision','completion']};
 const server=http.createServer(async(req,res)=>{
  const parts=[];for await(const data of req)parts.push(data);
  state.paths.push(req.url);
  const send=x=>res.end(JSON.stringify(x));
  if(req.url==='/api/status')return send({cloud:{disabled:state.disabled}});
  if(req.url==='/api/tags')return send({models:[state.model,{...model,name:'x:cloud'},{...model,name:'remote',remote_host:'elsewhere'}]});
  if(req.url==='/api/show'){state.onShow?.();return send({capabilities:state.capabilities})}
  const body=JSON.parse(Buffer.concat(parts));state.calls.push(body);
  state.onChat?.();
  if(state.hold)return state.hold();
  if(state.redirect){res.writeHead(307,{location:'/unexpected'});return res.end()}
  if(state.large)return res.end('x'.repeat(5000000));
  send({done:true,message:{content:body.format?JSON.stringify({tags:['sky','sky'],title:'Cloud',description:'A cloud.'}):'Hello'}});
 });
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 t.after(()=>{server.closeAllConnections();server.close()});
 const ai=localAI(loopback(server.address().port));
 const run=(input,device='d',check=async()=>{})=>ai.run(device,input,check,new AbortController().signal,async()=>({bytes:Buffer.from('synthetic')}));
 return {state,ai,run};
}
test('no default access, device grants, local models and reviewed suggestions',async t=>{
 const {ai,run,state}=await fixture(t);
 await assert.rejects(run({op:'list'}));assert.deepEqual(state.paths,[]);
 await ai.allow('d');await assert.rejects(run({op:'list'},'other'));
 assert.deepEqual((await run({op:'list'})).models,[model]);
 assert.equal((await run({op:'inspect',...model})).vision,true);
 assert.equal((await run({op:'chat',...model,text:'hi'})).text,'Hello');
 assert.deepEqual(state.calls[0].messages,[{role:'user',content:'hi'}]);
 const vision={op:'suggest',...model,id:'X',revision:(await run({op:'preview',id:'X'})).revision};
 await assert.rejects(run(vision));
 const result=await run({...vision,reviewed:true});
 assert.deepEqual(result.tags,['sky']);assert.equal(result.title,'Cloud');assert.equal(result.description,'A cloud.');
 assert.equal(state.calls.length,2);
});
test('reject cloud ambiguity, scope loss, stale digest and text-only vision',async t=>{
 const {ai,run,state}=await fixture(t);
 state.disabled=false;await assert.rejects(ai.allow('d'));assert.equal(ai.allowed('d'),false);
 state.disabled=true;await ai.allow('d');
 state.disabled=undefined;await assert.rejects(run({op:'chat',...model,text:'hello'}));
 state.disabled=true;
 await assert.rejects(run({op:'list'},'d',async()=>{throw Error('revoked')}));
 state.capabilities=['completion'];
 await assert.rejects(run({...model,op:'suggest',id:'X',reviewed:true,revision:(await run({op:'preview',id:'X'})).revision}));
 state.model={...model,digest:'f'.repeat(64)};
 await assert.rejects(run({op:'chat',...model,text:'hello'}));assert.equal(state.calls.length,0);
});
test('abort in flight on revoke and recover, reject redirects and oversize',{timeout:10000},async t=>{
 const {ai,state,run}=await fixture(t);await ai.allow('d');
 const started=new Promise(r=>state.hold=r);
 const ask=()=>run({...model,op:'chat',text:'hi'});
 const pending=ask();await started;await assert.rejects(ask());
 ai.revoke('d');await assert.rejects(pending);state.hold=null;
 await ai.allow('d');state.redirect=true;await assert.rejects(ask());assert(!state.paths.includes('/unexpected'));
 state.redirect=false;state.large=true;await assert.rejects(ask());
 state.large=false;assert.equal((await ask()).text,'Hello');
});

import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import path from 'node:path';
import {writeFile} from 'node:fs/promises';
test('real Connect route binds a reviewed preview to an active library and paired phone',async t=>{
 const {ai,state}=await fixture(t);
 let current=true;
 const fx=await makeFixture({pairedOnly:true,ai,metadataScope:async()=>{if(!current)throw Object.assign(Error(),{status:409})},
  mobileFactory:libraryRoot=>new MobilePairing({libraryRoot,file:path.join(path.dirname(libraryRoot),'devices.json')})});
 t.after(()=>fx.close());
 const {deviceId,token}=fx.mobile.pair(fx.mobile.issue().value,'Synthetic');
 const auth={authorization:'Bearer '+token};
 const post=(body,headers=auth)=>fetch(fx.url+'/api/mobile/sync/local-ai',{method:'POST',headers:{...headers,'content-type':'application/json'},body:JSON.stringify(body)});
 assert.equal((await post({op:'list'})).status,403);
 await ai.allow(deviceId);
 assert.equal((await post({op:'list'},{cookie:'eagle_device='+token})).status,401);
 assert.equal((await post({op:'list'})).status,200);
 for(const id of ['LOCKED','MISSING','CLIP','../MOUNTAIN'])assert.notEqual((await post({op:'preview',id})).status,200);
 const id='MOUNTAIN',preview=await (await post({op:'preview',id})).json();
 assert.ok(preview.poster);assert.equal(preview.original,true);
 const ask={op:'suggest',id,reviewed:true,...model,revision:preview.revision};
 assert.notEqual((await post({...ask,poster:'fake'})).status,200);
 assert.notEqual((await post({...ask,id:'COAST'})).status,200);
 assert.equal((await post(ask)).status,200);
 assert.deepEqual(state.calls[0].messages[0].images,[preview.poster]);
 const row=fx.items.find(x=>x.id===id);
 state.onShow=()=>{row.folders=['LOCKCHILD']};
 assert.notEqual((await post(ask)).status,200);
 assert.equal(state.calls.length,1);
 row.folders=['NATURE'];delete state.onShow;
 state.onChat=()=>{row.isDeleted=true};
 assert.notEqual((await post(ask)).status,200);
 row.isDeleted=false;delete state.onChat;
 await writeFile(fx.paths.get(id),'changed');
 assert.notEqual((await post(ask)).status,200);
 current=false;assert.notEqual((await post({op:'list'})).status,200);
 current=true;fx.mobile.revoke(deviceId);assert.equal((await post({op:'list'})).status,401);
 assert.equal(state.calls.length,2);
});

test('cancelling preview frees job immediately even during a shared catalog scan',{timeout:10000},async t=>{
 const {ai,run}=await fixture(t);await ai.allow('d');
 const controller=new AbortController();
 let release,ready;
 const blocked=new Promise(r=>release=r);
 const started=new Promise(r=>ready=r);
 const pending=ai.run('d',{op:'preview',id:'PHOTO'},async()=>{},controller.signal,()=>{ready();return blocked});
 const done=assert.rejects(pending);
 await started;controller.abort();
 try{
   await new Promise(r=>setImmediate(r));
   assert.equal((await run({op:'list'})).models.length,1);
 }finally{release(Buffer.alloc(1));await done}
});
test('digest drift during capability checks or inference invalidates responses',async t=>{
 for(const change of ['/api/show','/api/chat']){
  let installed=model,asked=false;
  const ai=localAI(async url=>{
   if(url.pathname==='/api/status')return {cloud:{disabled:true}};
   if(url.pathname==='/api/tags')return {models:[installed]};
   if(url.pathname===change)installed={...model,digest:'b'.repeat(64)};
   if(url.pathname==='/api/show')return {capabilities:['completion']};
   asked=true;return {message:{content:'inconsistent'},done:true};
  });
  await ai.allow('d');
  await assert.rejects(ai.run('d',{op:'chat',...model,text:'test'},async()=>{},new AbortController().signal));
  assert.equal(asked,change==='/api/chat');
 }
});
import {boundedStill} from '../local-ai.mjs';
test('compressed byte limit alone does not admit oversized dimensions or animated PNG',()=>{
 const header=Buffer.from('89504e470d0a1a0a0000000d4948445200000200000002000802000000000000000000000049454e4400000000','hex');
 assert.equal(boundedStill(header),true);
 const large=Buffer.from(header);
 large.writeUInt32BE(16000,16);
 assert.equal(boundedStill(large),false);
 header.write('acTL',37);
 assert.equal(boundedStill(header),false);
});

test('loopback timeout interrupts a stalled HTTP response and does not leak a job',{timeout:10000},async t=>{
 const {ai,state,run}=await fixture(t);
 await ai.allow('d');
 const started=new Promise(r=>state.hold=r);
 const input={op:'chat',text:'synthetic stall',...model};
 const deadline=AbortSignal.timeout(1000);
 const pending=assert.rejects(ai.run('d',input,async()=>{},deadline));
 await Promise.race([started,pending.then(()=>assert.fail('Timeout before synthetic inference started'))]);
 await pending;
 assert(deadline.aborted);
 state.hold=null;
 assert.equal((await run(input)).text,'Hello');
});
test('limit per-device requests and reject late identity loss',async t=>{
 const {ai,state,run}=await fixture(t);
 await ai.allow('d');
 await assert.rejects(run({...model,op:'chat',text:'hi'},'d',async()=>{
    if(state.calls.length)throw Error('Scope lost');
 }));
 assert.equal(state.calls.length,1);
 for(let n=1;n<20;n++)await run({op:'list'});
 await assert.rejects(run({op:'list'}),{status:429});
});

test('disconnect releases the provider while a library check is outstanding',{timeout:5000},async t=>{
 const {ai,run,state}=await fixture(t);
 await ai.allow('d');
 const controller=new AbortController();
 let release,entered;
 const blocked=new Promise(resolve=>release=resolve);
 const started=new Promise(resolve=>entered=resolve);
 const first=ai.run('d',{op:'chat',...model,text:'discard'},async()=>{entered();await blocked},controller.signal);
 const rejected=assert.rejects(first);
 await started;
 controller.abort();
 try{
   await new Promise(resolve=>setImmediate(resolve));
   assert.deepEqual((await run({op:'list'})).models,[model]);
 }finally{release();await rejected}
 assert.equal(state.calls.length,0);
});

test('revoking pending model discovery cannot re-enable it on reconnect',{timeout:5000},async t=>{
 const {ai,run,state}=await fixture(t);
 for(let i=0;i<12;i++){
   let release;
   const blocked=new Promise(resolve=>release=resolve);
   const pending=ai.allow('d',()=>blocked);
   let settled=false;
   const rejected=assert.rejects(pending).then(()=>{settled=true});
   ai.revoke('d');
   try{
     await new Promise(resolve=>setImmediate(resolve));
     assert(settled);
     assert(!ai.allowed('d'));
   }finally{release();await rejected}
 }
 assert.deepEqual(state.paths,[]);
 await ai.allow('d');
 assert.deepEqual((await run({op:'list'})).models,[model]);
});

test('sequential reviewed suggestions stop on lost scope and resume only with fresh authorized bytes',async t=>{
 const {ai,state}=await fixture(t);
 await ai.allow('d');
 let online=true;
 const read=new Map([['A','first'],['B','second']]);
 const post=input=>ai.run('d',input,async()=>{if(!online)throw Error('offline')},
  new AbortController().signal,async id=>({bytes:Buffer.from(read.get(id))}));
 const preview=async id=>({op:'suggest',...model,id,reviewed:true,revision:(await post({op:'preview',id})).revision});
 const first=await preview('A'),second=await preview('B');
 assert.equal(state.calls.length,0);
 await post(first);
 online=false;
 await assert.rejects(post(second));
 online=true;read.set('B','new second');
 await assert.rejects(post(second));
 assert.equal(state.calls.length,1);
 await post(await preview('B'));
 assert.deepEqual(state.calls.map(c=>c.messages[0].images),['first','new second'].map(s=>[Buffer.from(s).toString('base64')]));
});
