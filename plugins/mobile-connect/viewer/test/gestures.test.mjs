import test from 'node:test';
import assert from 'node:assert/strict';
import {attachGestures} from '../public/gestures.mjs';

// Exercise the exact listeners installed in the app, including the Android
// TouchEvent shape (no button/isPrimary) and mixed pointer/touch dispatch.
function fixture(){
  const listeners=new Map(),options=new Map(),calls=[];
  let time=1000,blocked=false,canPrev=true,canNext=true;
  const viewer={
    addEventListener(name,fn,opts){listeners.set(name,fn);options.set(name,opts)},
    setPointerCapture(id){calls.push(['capture',id])}
  };
  const image={kind:'image'},video={kind:'video'},button={kind:'button'};
  const g=attachGestures(viewer,{
    state:()=>({width:390,canPrev,canNext,blocked}),
    eligible:t=>t!==button,
    onDrag:x=>calls.push(['drag',x]),
    onStep:d=>calls.push(['step',d]),
    onSnap:()=>calls.push(['snap']),
    onTap:t=>{if(t===video)return false;calls.push(['tap']);return true},
    now:()=>time
  });
  const point=(x,y=150,id=7)=>({identifier:id,clientX:x,clientY:y});
  function dispatch(type,props={}){
    const e={target:image,cancelable:true,preventDefault(){this.prevented=true},...props};
    listeners.get(type)?.(e);return e;
  }
  function touch(type,{x,y=150,target=image,touches,changedTouches}){
    return dispatch(type,{target,touches:touches??(type==='touchend'?[]:[point(x,y)]),changedTouches:changedTouches??[point(x,y)]});
  }
  function pointer(type,x,y=150,pointerType='mouse',target=image){
    return dispatch(type,{pointerId:8,pointerType,isPrimary:true,button:0,clientX:x,clientY:y,target});
  }
  return {calls,options,g,image,video,button,point,touch,pointer,dispatch,advance:ms=>time+=ms,
    block:v=>blocked=v,edge:()=>{canNext=false}};
}
test('real touch listener path tracks the finger and commits left/right without requiring pointer fields',()=>{
  const f=fixture();
  assert.equal(f.options.get('touchmove').passive,false);
  assert.equal(f.options.get('touchend').passive,false);
  f.touch('touchstart',{x:290});
  f.advance(90);
  assert(f.touch('touchmove',{x:160}).prevented);
  f.advance(60);
  assert(f.touch('touchend',{x:120}).prevented);
  assert.deepEqual(f.calls,[['drag',-130],['step',1]]);
  f.advance(300);
  f.touch('touchstart',{x:90});
  f.advance(110);f.touch('touchmove',{x:225});
  f.touch('touchend',{x:250});
  assert.deepEqual(f.calls.slice(-2),[['drag',135],['step',-1]]);
});
test('image touch tap directly toggles once; synthesized click cannot toggle it back',()=>{
  const f=fixture();
  f.touch('touchstart',{x:190});f.advance(75);
  assert(f.touch('touchend',{x:193}).prevented);
  f.advance(100);
  assert(f.dispatch('click',{clientY:150}).prevented);
  assert.deepEqual(f.calls,[['tap']]);
  f.advance(100);
  f.touch('touchstart',{x:200});f.touch('touchend',{x:200});
  assert.deepEqual(f.calls,[['tap'],['tap']]);
});
test('slow short drag, vertical scroll, blocked zoom, and overscroll edge do not switch images',()=>{
  const f=fixture();
  f.touch('touchstart',{x:200});f.advance(250);
  assert(f.touch('touchmove',{x:175}).prevented);f.advance(100);f.touch('touchend',{x:170});
  assert.deepEqual(f.calls,[['drag',-25],['snap']]);
  f.advance(500);
  f.touch('touchstart',{x:200,y:100});f.advance(50);
  assert(!f.touch('touchmove',{x:205,y:220}).prevented);
  assert(!f.touch('touchend',{x:205,y:250}).prevented);
  assert(!f.calls.some(c=>c[0]==='step'));
  f.block(true);f.touch('touchstart',{x:280});f.touch('touchmove',{x:100});f.touch('touchend',{x:100});
  assert(!f.g.active);
  f.block(false);f.edge();f.touch('touchstart',{x:280});f.touch('touchmove',{x:100});f.touch('touchend',{x:100});
  assert.deepEqual(f.calls.slice(-2),[['drag',-45],['snap']]);
});
test('multitouch and touch cancellation snap back without navigation or immersive toggle',()=>{
  const f=fixture();
  f.touch('touchstart',{x:260});f.touch('touchmove',{x:130});
  f.touch('touchstart',{x:130,touches:[f.point(130),f.point(240,150,9)]});
  f.touch('touchend',{x:100,touches:[f.point(240,150,9)]});
  f.touch('touchend',{x:100});
  f.dispatch('click',{clientY:150});
  assert.deepEqual(f.calls,[['drag',-130],['snap']]);
  f.advance(1000);f.touch('touchstart',{x:250});f.touch('touchmove',{x:100});f.dispatch('touchcancel');
  assert.deepEqual(f.calls.slice(-2),[['drag',-150],['snap']]);
});
test('mixed Android pointer and touch events produce exactly one slide',()=>{
  const f=fixture();
  f.pointer('pointerdown',280,150,'touch');
  f.touch('touchstart',{x:280});
  f.advance(90);
  f.pointer('pointermove',140,150,'touch');
  f.touch('touchmove',{x:140});
  f.pointer('pointercancel',100,150,'touch'); // browser may cancel the pointer stream
  f.touch('touchend',{x:100});
  f.pointer('pointerup',100,150,'touch');
  f.dispatch('click',{clientY:150});
  assert.deepEqual(f.calls,[['drag',-140],['step',1]]);
});
test('mouse, pointer-only touch fallback and controls continue to work',()=>{
  const f=fixture();
  f.pointer('pointerdown',290);f.pointer('pointermove',100);f.pointer('pointerup',100);
  assert.deepEqual(f.calls,[['drag',-190],['capture',8],['step',1]]);
  f.advance(800);
  f.pointer('pointerdown',280,150,'touch');f.pointer('pointermove',120,150,'touch');f.pointer('pointerup',110,150,'touch');
  assert.deepEqual(f.calls.slice(-3),[['drag',-160],['capture',8],['step',1]]);
  f.advance(800);
  f.touch('touchstart',{x:190,target:f.video});
  assert(!f.touch('touchend',{x:190,target:f.video}).prevented);
  f.touch('touchstart',{x:190,target:f.button});
  assert(!f.touch('touchend',{x:190,target:f.button}).prevented);
  assert(!f.calls.some(c=>c[0]==='tap'));
});
