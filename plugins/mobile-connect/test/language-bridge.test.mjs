import test from 'node:test';
import assert from 'node:assert/strict';
import {createApp} from '../viewer/server.mjs';
import {makeFixture} from '../viewer/test/mock.mjs';
import {mkdtemp,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import http from 'node:http';
test('managed read-only API uses approved media root, reports only successful data requests, excludes protected entries and rejects foreign host',async()=>{
 const mock=await makeFixture();
 const wrong=await mkdtemp(path.join(tmpdir(),'connect-wrong-'));
 const access=[];
 const interfaces=()=>({WLAN:[{family:'IPv4',internal:false,address:'192.168.150.21',netmask:'255.255.255.0'}]});
 const make=async root=>{const s=createApp({host:'127.0.0.1'},{testMode:true,restrictLAN:true,expectedLibraryRoot:root,apiBase:mock.apiBase,networkInterfaces:interfaces,onAccess:r=>access.push(r)});await new Promise(r=>s.listen(0,'127.0.0.1',r));return s};
 const a=await make(mock.libraryRoot),b=await make(wrong),url=s=>'http://127.0.0.1:'+s.address().port;
 try{
  const catalog=await (await fetch(url(a)+'/api/catalog')).json();assert.equal(catalog.total,5);
  assert.equal((await fetch(url(a)+'/api/media/MOTION')).status,200);
  assert.equal((await fetch(url(a)+'/api/media/LOCKED')).status,404);
  assert.equal((await fetch(url(b)+'/api/media/MOTION')).status,404);
  assert.equal((await fetch(url(a)+'/api/item/MOTION',{method:'POST'})).status,405);
  const denied=await new Promise((resolve,reject)=>http.get(url(a)+'/api/catalog',{headers:{Host:'forged.example:'+a.address().port}},r=>{r.resume();resolve(r.statusCode)}).on('error',reject));assert.equal(denied,403);
  assert.deepEqual(access.map(x=>x.route),['/api/catalog','/api/media/MOTION']);
  assert(mock.calls.every(([method])=>method==='GET'));
 }finally{for(const s of [a,b]){s.closeAllConnections();await new Promise(r=>s.close(r))}await mock.close();await rm(wrong,{recursive:true,force:true})}
});
