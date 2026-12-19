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
test('managed service: real child starts, same viewer, LAN-gated sessions, conflicts, stop and restart',async()=>{
 const root=await mkdtemp(path.join(os.tmpdir(),'connect-service-')),library=path.join(root,'Test.library');await mkdir(library);
 const c=new Controller(worker,{find:()=>checkNode(process.execPath)});
 const held=await reserve();const port=held.port,url='http://127.0.0.1:'+port,settings={...defaults,mode:'test',host:'127.0.0.1',port};
 try{
  await c.start(settings,library);
  await waitFor(()=>c.state.phase==='error','port occupied');assert.match(c.state.message,/in use/);
  assert.equal(await (await fetch(url)).text(),'existing service');await close(held.server);
  await c.start(settings,library);await waitFor(()=>c.state.phase==='running','ready');
  assert.equal(c.state.info.port,port);assert.equal(c.state.info.options.length,0);
  const session=await (await fetch(url+'/api/session')).json();assert.deepEqual(session,{testMode:true,authenticated:true});
  assert.match(await (await fetch(url)).text(),/0\.7\.7/);
  const refused=await new Promise((resolve,reject)=>http.get(url+'/api/session',{headers:{Host:'outside.example:'+port}},r=>{r.resume();resolve(r.statusCode)}).on('error',reject));assert.equal(refused,403);
  const pid=c.child.pid;await c.start(settings,library);assert.equal(c.child.pid,pid,'no second child');
  c.stop();await waitFor(()=>c.state.phase==='stopped','stopped');await assert.rejects(fetch(url+'/api/session'));
  const protectedSettings=await withPassword({...settings,mode:'password'},'Strong-test-password');
  await c.start(protectedSettings,library);await waitFor(()=>c.state.phase==='running','password ready');
  assert.deepEqual(await (await fetch(url+'/api/session')).json(),{testMode:false,authenticated:false});
  assert.equal((await fetch(url+'/api/catalog')).status,401);
  const login=await fetch(url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:'Strong-test-password'})});
  assert.equal(login.status,200);assert(login.headers.get('set-cookie').includes('HttpOnly'));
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

test('new installation cannot create a listening service without a password',async()=>{
 let spawned=false;
 const c=new Controller(worker,{find:()=>checkNode(process.execPath),spawnProcess:()=>{spawned=true;throw Error('must not spawn')}});
 try{await c.start(defaults,path.resolve('Fresh.library'));assert.equal(c.state.phase,'error');assert.match(c.state.message,/Set a password first/);assert(!spawned)}finally{c.dispose()}
});
