import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import path from 'node:path';
import os from 'node:os';
import {mkdtemp,mkdir,rm} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {createRequire} from 'node:module';
import {spawn} from 'node:child_process';
const require=createRequire(import.meta.url);
const {Controller,checkNode}=require('../js/controller.cjs');
const {defaults,withPassword}=require('../js/settings.cjs');
const worker=fileURLToPath(new URL('../viewer/managed-worker.mjs',import.meta.url));
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
async function waitFor(fn,what){for(let i=0;i<220;i++){if(fn())return;await sleep(25)}throw Error('timeout '+what)}
async function reserve(){
 const server=http.createServer((req,res)=>res.end('existing service'));
 await new Promise(r=>server.listen(0,'127.0.0.1',r));return {server,port:server.address().port};
}
const close=server=>new Promise(r=>server.close(r));
test('managed service: real child starts, paired-only access, LAN-gated sessions, conflicts, stop and restart',async()=>{
 const root=await mkdtemp(path.join(os.tmpdir(),'connect-service-')),library=path.join(root,'Test.library');await mkdir(library);
 const c=new Controller(worker,{find:()=>checkNode(process.execPath)});
 const held=await reserve();const port=held.port,url='http://127.0.0.1:'+port,settings={...defaults,mode:'test',host:'127.0.0.1',port};
 try{
  await c.start(settings,library);
  await waitFor(()=>c.state.phase==='error','port occupied');assert.match(c.state.message,/in use/);
  assert.equal(await (await fetch(url)).text(),'existing service');await close(held.server);
  await c.start(settings,library);await waitFor(()=>c.state.phase==='running','ready');
  assert.equal(c.state.info.port,port);assert.equal(c.state.info.options.length,0);
  const session=await (await fetch(url+'/api/session')).json();assert.deepEqual(session,{testMode:false,authenticated:false});
  assert.equal((await fetch(url)).status,401);assert.equal((await fetch(url+'/app.js')).status,401);assert.equal((await fetch(url+'/api/catalog')).status,401);
  const refused=await new Promise((resolve,reject)=>http.get(url+'/api/session',{headers:{Host:'outside.example:'+port}},r=>{r.resume();resolve(r.statusCode)}).on('error',reject));assert.equal(refused,403);
  const pid=c.child.pid;await c.start(settings,library);assert.equal(c.child.pid,pid,'no second child');
  c.stop();await waitFor(()=>c.state.phase==='stopped','stopped');await assert.rejects(fetch(url+'/api/session'));
  const protectedSettings=await withPassword({...settings,mode:'password'},'Strong-test-password');
  await c.start(protectedSettings,library);await waitFor(()=>c.state.phase==='running','password ready');
  assert.deepEqual(await (await fetch(url+'/api/session')).json(),{testMode:false,authenticated:false});
  assert.equal((await fetch(url+'/api/catalog')).status,401);
  const login=await fetch(url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:'Strong-test-password'})});
  assert.equal(login.status,404);assert.equal(login.headers.get('set-cookie'),null);
  c.stop('Library gewechselt.');await waitFor(()=>c.state.phase==='stopped','library switch');assert.equal(c.state.message,'Library gewechselt.');
 }finally{c.dispose();if(held.server.listening)await close(held.server);await rm(root,{recursive:true,force:true})}
});
test('stop while Node detection is pending does not launch a child',async()=>{
 let resolve,spawned=false;
 const c=new Controller(worker,{find:()=>new Promise(r=>resolve=r),spawnProcess:()=>{spawned=true;throw Error()}});
 const starting=c.start({...defaults,mode:'test'},'library');c.stop();resolve({exe:process.execPath,version:process.version});await starting;
 assert.equal(c.state.phase,'stopped');assert.equal(spawned,false);
});
test('worker closes listening port independently on parent IPC disconnect',async()=>{
 const root=await mkdtemp(path.join(os.tmpdir(),'connect-parent-')),library=path.join(root,'Test.library');await mkdir(library);
 const held=await reserve(),port=held.port;await close(held.server);
 const child=spawn(process.execPath,[worker],{stdio:['ignore','ignore','ignore','ipc']});
 let ready=false,exit=false;child.on('message',m=>{if(m.type==='ready')ready=true});child.on('exit',()=>exit=true);
 try{
  child.send({type:'start',settings:{...defaults,mode:'test',host:'127.0.0.1',port},libraryPath:library});
  await waitFor(()=>ready,'child ready');assert.equal((await fetch('http://127.0.0.1:'+port+'/api/session')).status,200);
  child.disconnect();await waitFor(()=>exit,'disconnected child exit');await assert.rejects(fetch('http://127.0.0.1:'+port+'/api/session'));
 }finally{if(!exit)child.kill();await rm(root,{recursive:true,force:true})}
});

test('new installation starts paired-only without any browser password and rejects anonymous media',async()=>{
 const root=await mkdtemp(path.join(os.tmpdir(),'connect-fresh-')),library=path.join(root,'Test.library');await mkdir(library);
 const held=await reserve(),port=held.port;await close(held.server);
 const c=new Controller(worker,{find:()=>checkNode(process.execPath)});
 try{
  await c.start({...defaults,host:'127.0.0.1',port},library);await waitFor(()=>c.state.phase==='running','ready');
  const url='http://127.0.0.1:'+port;
  for(const endpoint of ['/','/app.js','/api/catalog','/api/media/ID','/api/poster/ID','/api/mobile/sync/catalog'])assert.equal((await fetch(url+endpoint)).status,401,endpoint);
  assert.equal((await fetch(url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})).status,404);
 }finally{c.dispose();await rm(root,{recursive:true,force:true})}
});
test('private IPC edit capability is handled only by the active controller and is invalidated on stop',async()=>{
 const {EventEmitter}=await import('node:events');
 let child,activeCheck,received=[];
 class FakeChild extends EventEmitter{
  constructor(){super();this.connected=true;this.stdout={resume(){}};this.stderr={resume(){}};}
  send(m,cb){received.push(m);cb?.()}
  kill(){this.connected=false;this.emit('exit',0)}
  disconnect(){this.connected=false;}
 }
 const c=new Controller(worker,{find:async()=>({exe:process.execPath,version:process.version}),spawnProcess:()=>child=new FakeChild(),editHandler:async(m,active)=>{activeCheck=active;assert(active());assert.equal(m.request.id,'ID');return {status:'saved'}}});
 try{
  await c.start({...defaults,mode:'test'},path.resolve('Test.library'));child.emit('spawn');child.emit('message',{type:'ready',info:{}});
  child.emit('message',{type:'metadata-edit',requestId:'abc',request:{id:'ID'}});
  await waitFor(()=>received.some(m=>m.type==='metadata-result'),'native bridge response');
  assert.deepEqual(received.find(m=>m.type==='metadata-result'),{type:'metadata-result',requestId:'abc',result:{status:'saved'}});
  assert(activeCheck());c.stop();assert(!activeCheck());child.emit('exit',0);
 }finally{c.dispose()}
});
