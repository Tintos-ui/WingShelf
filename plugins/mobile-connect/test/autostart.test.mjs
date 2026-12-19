import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import vm from 'node:vm';
import {EventEmitter} from 'node:events';
import {createDom} from '../viewer/test/dom-fixture.mjs';

const require=createRequire(import.meta.url),realStore=require('../js/settings.cjs');
const root=fileURLToPath(new URL('../',import.meta.url));
const approved=path.resolve('Approved.library'),other=path.resolve('Other.library');
const html=await readFile(new URL('../index.html',import.meta.url),'utf8'),js=await readFile(new URL('../js/plugin.js',import.meta.url),'utf8');
const lib=p=>({path:p,name:p?path.basename(p):''});

async function fixture({initial='',enabled=true}={}){
 const doc=createDom(html),$=id=>doc.getElementById(id);
 Object.defineProperty($('url'),'parentElement',{get(){return this.parentNode}});
 let current={...realStore.defaults,mode:'test',autoStart:enabled,autoLibrary:enabled?approved:''},saves=0,controller,unload;
 const calls={starts:[],stops:[],disposed:0,refresh:0};
 const store={...realStore,load:()=>current,save:s=>{saves++;return current=realStore.normalize(s)}};
 const data={pcUrl:'http://localhost:41732',eagleOnline:true,testMode:true,options:[],clients:[]};
 class Fake extends EventEmitter{
  constructor(){super();controller=this;this.state={phase:'stopped',message:'Off'}}
  set(state){this.state=state;this.emit('change',state)}
  start(settings,library){calls.starts.push(library);this.set({phase:'running',message:'läuft',nodeVersion:'v26.15.1',info:data});return Promise.resolve()}
  stop(reason){calls.stops.push(reason);this.set({phase:'stopped',message:reason||'Off'})}
  refresh(){calls.refresh++} dispose(){calls.disposed++}
 }
 const events={},eagle={library:lib(initial),shell:{openExternal:async()=>{}}};
 for(const n of ['onPluginCreate','onPluginShow','onLibraryChanged','onPluginBeforeExit'])eagle[n]=f=>events[n]=f;
 const mockUpdates={...require('../js/updates.cjs'),preferences:()=>({channel:'stable',checked:{stable:0,beta:0}}),shouldCheck:()=>false,staged:()=>{throw Error('not staged')},boundedFile:()=>{throw Error('not installed')}};
 const wrappedRequire=name=>name.endsWith('updates.cjs')?mockUpdates:name.endsWith('settings.cjs')?store:name.endsWith('controller.cjs')?{Controller:Fake}:require(name);
 // Deterministic clock: emulate Eagle startup events and timers without sleep.
 let now=1000,sequence=0;const timers=new Map();
 class Clock extends Date{static now(){return now}}
 function setTimeout(fn,ms=0){const id=++sequence;timers.set(id,{fn,at:now+ms});return id}
 function clearTimeout(id){timers.delete(id)}
 async function tick(ms){
  const end=now+ms;
  for(let i=0;i<1000;i++){
   const pending=[...timers].filter(([,v])=>v.at<=end).sort((a,b)=>a[1].at-b[1].at);
   if(!pending.length){now=end;return}
   const [id,v]=pending[0];timers.delete(id);now=v.at;v.fn();await Promise.resolve();
  }
  throw Error('timer loop');
 }
 vm.runInNewContext(js,{document:doc,eagle,require:wrappedRequire,window:{addEventListener:(name,f)=>{if(name==='unload')unload=f}},navigator:{},console,Date:Clock,setTimeout,clearTimeout});
 await events.onPluginCreate({path:root});
 function change(p,{property=p,event=p}={}){eagle.library=lib(property);events.onLibraryChanged(event)}
 return {$,calls,tick,change,eagle,events,current:()=>current,saves:()=>saves,pending:()=>timers.size,dispose:()=>{events.onPluginBeforeExit();unload()}};
}
test('autostart survives empty startup path, late library loading and repeated initial events with no window interaction',async()=>{
 const x=await fixture();assert(x.current().autoStart);assert.equal(x.saves(),0);
 await x.tick(5000);assert.equal(x.calls.starts.length,0);assert(x.current().autoStart);
 x.change(approved,{property:'',event:approved});await x.tick(2000);assert.equal(x.calls.starts.length,0,'event hint alone cannot start');
 // No event when property becomes available: retry timer must detect it.
 x.eagle.library=lib(approved);await x.tick(2200);assert.deepEqual(x.calls.starts,[approved]);
 x.change(approved);x.change(approved);x.events.onPluginShow();await x.tick(3000);
 assert.equal(x.calls.starts.length,1);assert.equal(x.calls.stops.length,0);assert(x.current().autoStart);assert.equal(x.saves(),0);assert.equal(x.pending(),0);x.dispose();
});
test('already loaded path starts once after stability delay; manual stop never triggers another autostart until next Eagle launch',async()=>{
 const x=await fixture({initial:approved});assert.equal(x.calls.starts.length,0);
 x.change(approved);await x.tick(899);assert.equal(x.calls.starts.length,0);
 await x.tick(1);assert.deepEqual(x.calls.starts,[approved]);
 x.$('stop').click();x.change(approved);x.events.onPluginShow();await x.tick(3000);
 assert.equal(x.calls.starts.length,1);assert.equal(x.calls.stops.length,1);assert(x.current().autoStart);x.dispose();
});
test('wrong library at startup is not exposed and saved approval is retained; real switch after service starts revokes autostart',async()=>{
 const x=await fixture({initial:other});await x.tick(3000);assert.equal(x.calls.starts.length,0);assert(x.current().autoStart);assert.equal(x.saves(),0);
 x.change(approved);await x.tick(1000);assert.deepEqual(x.calls.starts,[approved]);
 // Event may arrive before the synchronous library path accessor changes.
 x.change(other,{property:approved,event:other});
 assert.equal(x.calls.stops.length,1);assert(!x.current().autoStart);assert.equal(x.current().autoLibrary,'');
 x.eagle.library=lib(other);await x.tick(5000);assert.equal(x.calls.starts.length,1);x.dispose();
});
test('temporary empty library during startup or reload never wipes the saved approval; GUI stop and disposal cancel timers',async()=>{
 const x=await fixture({initial:approved});await x.tick(500);x.change('');await x.tick(2000);
 assert.equal(x.calls.starts.length,0);assert(x.current().autoStart);
 x.change(approved);await x.tick(1000);assert.deepEqual(x.calls.starts,[approved]);
 x.change('');assert.equal(x.calls.stops.length,1);assert(x.current().autoStart);
 await x.tick(2000);x.change(approved);await x.tick(1000);assert.deepEqual(x.calls.starts,[approved,approved]);
 x.dispose();assert.equal(x.pending(),0);assert.equal(x.calls.disposed,1);
});
test('autostart toggle persists separately from editing other connection settings; no hidden switch to test mode',async()=>{
 const x=await fixture({initial:approved,enabled:false});
 x.$('mode').value='password';x.$('auto-start').checked=true;x.$('auto-start').onchange();
 assert(!x.current().autoStart);assert(!x.$('auto-start').checked);assert.match(x.$('settings-status').textContent,/first/);
 x.$('mode').value='test';x.$('auto-start').checked=true;x.$('auto-start').onchange();
 assert(x.current().autoStart);assert.equal(x.current().autoLibrary,approved);await x.tick(3000);
 assert.equal(x.calls.starts.length,0,'configuration only enables next app startup');x.dispose();
});
test('library change without a new path in its event is caught by a delayed property verification',async()=>{
 const x=await fixture({initial:approved});await x.tick(1000);assert.deepEqual(x.calls.starts,[approved]);
 x.change(approved,{property:approved,event:undefined});
 // Simulate Eagle firing before replacing library.path.
 x.eagle.library=lib(other);await x.tick(800);
 assert.equal(x.calls.stops.length,1);assert(!x.current().autoStart);x.dispose();
});
