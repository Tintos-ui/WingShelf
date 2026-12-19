import test from 'node:test';
import assert from 'node:assert/strict';
import {makeFullscreen} from '../public/fullscreen.mjs';
function fixture({reject=false,unsupported=false,deferred=false}={}){
 const changes=[],calls=[];let open=true,finish;
 const doc={fullscreenElement:null,fullscreenEnabled:!unsupported,exitFullscreen(){calls.push('exit');this.fullscreenElement=null;controller.change();return Promise.resolve()}};
 const stage={requestFullscreen(options){
   calls.push(options);
   if(reject)return Promise.reject(Error('not allowed'));
   const enter=()=>{doc.fullscreenElement=stage;controller.change()};
   if(deferred)return new Promise(r=>{finish=()=>{enter();r()}});
   enter();return Promise.resolve();
 }};
 const controller=makeFullscreen({document:doc,stage,setFocus:x=>changes.push(x),isOpen:()=>open});
 return {doc,stage,controller,changes,calls,finish:()=>finish(),close:()=>{open=false}};
}
test('native fullscreen requests the media stage synchronously, hides browser chrome when granted, and exits on browser back',async()=>{
 const f=fixture();const p=f.controller.enter();
 assert.deepEqual(f.calls,[{navigationUI:'hide'}]);assert.equal(f.doc.fullscreenElement,f.stage);
 assert(await p);assert(f.controller.wanted);assert.equal(f.changes.at(-1),true);
 f.doc.fullscreenElement=null;f.controller.change();assert.equal(f.changes.at(-1),false);assert(!f.controller.wanted);
 await f.controller.enter();f.controller.leave();assert.equal(f.doc.fullscreenElement,null);assert.equal(f.calls.at(-1),'exit');
});
test('fullscreen rejection or absence preserves CSS focus mode and always allows exit',async()=>{
 for(const args of [{reject:true},{unsupported:true}]){
   const f=fixture(args);
   assert.equal(await f.controller.enter(),false);assert.equal(f.changes.at(-1),true);assert(f.controller.wanted);
   f.controller.leave();assert.equal(f.changes.at(-1),false);
 }
});
test('closing while fullscreen request is pending cannot strand the viewer in fullscreen',async()=>{
 const f=fixture({deferred:true});const p=f.controller.enter();
 f.close();f.controller.leave();f.finish();await p;
 assert.equal(f.doc.fullscreenElement,null);assert.equal(f.changes.at(-1),false);assert(!f.controller.wanted);
});

test('fullscreen transition commits once, only when ready; no CSS pre-transition flash',async()=>{
 const f=fixture({deferred:true});const pending=f.controller.enter();
 assert.deepEqual(f.changes,[]);f.finish();await pending;assert.deepEqual(f.changes,[true]);
 f.controller.change();assert.deepEqual(f.changes,[true]);f.controller.leave();assert.deepEqual(f.changes,[true,false]);
});

test('Android native focus keeps browser fullscreen API untouched and exits only once',async()=>{
 const native=[],css=[],calls=[];
 const c=makeFullscreen({document:{fullscreenElement:null},stage:{requestFullscreen(){calls.push('browser');throw Error('must not be called')}},setFocus:x=>css.push(x),isOpen:()=>true,nativeFocus:x=>{native.push(x);return true}});
 assert.equal(await c.enter(),true);assert.equal(await c.enter(),true);c.leave();c.leave();
 assert.deepEqual(native,[true,false]);assert.deepEqual(css,[true,false]);assert.deepEqual(calls,[]);
});
