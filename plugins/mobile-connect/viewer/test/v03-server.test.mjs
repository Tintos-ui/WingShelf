import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import {makeFixture} from './mock.mjs';
import {createApp} from '../server.mjs';
import {allowTestRequest,testNetworkInterfaces} from '../test-network.mjs';
import {sortCatalog} from '../sort.mjs';

const interfaces={
 WLAN:[{family:'IPv4',address:'192.168.150.21',netmask:'255.255.255.0',internal:false}],
 NordLynx:[{family:'IPv4',address:'10.5.0.2',netmask:'255.255.255.0',internal:false}],
 Public:[{family:'IPv4',address:'8.8.8.8',netmask:'255.255.255.0',internal:false}],
 Ethernet:[{family:'IPv4',address:'172.20.16.2',netmask:'255.255.240.0',internal:false}]
};
test('passwordless test network accepts actual local subnets only, blocks VPN/public peers, foreign hosts and cross-site APIs',()=>{
 const base={remoteAddress:'192.168.150.99',localPort:41732,host:'192.168.150.21:41732',pathname:'/api/items',interfaces};
 assert(allowTestRequest(base));
 assert(allowTestRequest({...base,remoteAddress:'::ffff:192.168.150.99'}));
 assert(allowTestRequest({...base,remoteAddress:'172.20.31.99',host:'172.20.16.2:41732'}));
 assert(allowTestRequest({...base,remoteAddress:'127.0.0.1',host:'localhost:41732'}));
 for(const remoteAddress of ['192.168.179.2','10.5.0.5','8.8.8.8','100.100.1.1','172.20.32.1','2001:4860::1'])assert(!allowTestRequest({...base,remoteAddress}),remoteAddress);
 for(const host of ['example.org:41732','192.168.150.21:8000','10.5.0.2:41732','user@192.168.150.21:41732'])assert(!allowTestRequest({...base,host}),host);
 assert(!allowTestRequest({...base,fetchSite:'cross-site'}));assert(allowTestRequest({...base,fetchSite:'cross-site',pathname:'/'}));
 assert.deepEqual(Object.keys(testNetworkInterfaces(interfaces)),['WLAN','Ethernet']);
});
test('test mode works without password or config and retains protected folders, read-only media and local QR',async()=>{
 assert.throws(()=>createApp({host:'0.0.0.0',testMode:true}),/password configuration/);
 const f=await makeFixture({testMode:true});try{
   const get=(route,opts={})=>fetch(f.url+route,opts);
   assert.deepEqual(await(await get('/api/session')).json(),{testMode:true,authenticated:true});
   const list=await get('/api/items');assert.equal(list.status,200);assert.equal((await list.json()).total,5);
   const r=await get('/api/connection');assert.equal(r.status,200);assert.deepEqual((await r.json()).options.map(x=>x.name),['WLAN']);
   assert.equal((await get('/api/media/MOTION')).status,200);
   assert.equal((await get('/api/media/LOCKED')).status,404);
   assert.equal((await get('/api/item/update',{method:'POST'})).status,405);
   assert.equal((await get('/api/login',{method:'POST'})).status,405);
   assert.equal((await get('/api/items',{headers:{'Sec-Fetch-Site':'cross-site'}})).status,403);
   // Test the actual HTTP Host guard, not just its pure helper.
   const foreignHost=await new Promise((resolve,reject)=>{http.get(f.url+'/api/items',{headers:{Host:'example.org:'+new URL(f.url).port}},res=>{res.resume();resolve(res.statusCode)}).on('error',reject)});
   assert.equal(foreignHost,403);
   assert(f.calls.every(([method])=>method==='GET'));
 }finally{await f.close()}
});
test('regular mode still requires a session and accurately reports login state',async()=>{
 const f=await makeFixture();try{
   assert.deepEqual(await(await fetch(f.url+'/api/session')).json(),{testMode:false,authenticated:false});
   assert.equal((await fetch(f.url+'/api/items')).status,401);
   const login=await fetch(f.url+'/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:f.password})});
   const cookie=login.headers.get('set-cookie').split(';')[0];
   assert.deepEqual(await(await fetch(f.url+'/api/session',{headers:{cookie}})).json(),{testMode:false,authenticated:true});
 }finally{await f.close()}
});
test('sorting covers every filtered item before pagination; import, name, size, rating and missing modified dates',async()=>{
 const f=await makeFixture({testMode:true,extra:65});try{
   const get=async params=>{const r=await fetch(f.url+'/api/items?'+params);assert.equal(r.status,200);return r.json()};
   const name=await get('sort=name-asc&type=image&limit=2&offset=0');
   assert.deepEqual(name.items.map(x=>x.name),['Coastal Light','Extra 0']);
   const p2=await get('sort=name-asc&type=image&limit=2&offset=2');
   assert.deepEqual(p2.items.map(x=>x.name),['Extra 1','Extra 2']);
   assert.equal(name.total,68);
   const rating=await get('sort=rating-desc&limit=1');assert.equal(rating.items[0].id,'CLIP');
   const size=await get('sort=size-desc&limit=1');assert.equal(size.items[0].id,'CLIP');
   const old=await get('sort=import-asc&limit=1');assert.equal(old.items[0].id,'EXTRA64');
   const gif=await get('sort=modified-asc&folder=MOVING&limit=10');assert.equal(gif.items.at(-1).id,'MOTION');
   assert.equal((await get('sort=invalid&limit=1')).items[0].id,'MOUNTAIN');
 }finally{await f.close()}
});
test('missing explicit importedAt uses Eagle CREATEDATE order, preserves original and reverses for oldest',()=>{
 const a=[{id:'z',name:'A',importedAt:null},{id:'a',name:'Z',importedAt:1}];
 assert.deepEqual(sortCatalog(a,'import-desc'),a);assert.deepEqual(sortCatalog(a,'import-asc'),[a[1],a[0]]);
 assert.equal(a[0].id,'z');
});
