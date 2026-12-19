import test from 'node:test';
import assert from 'node:assert/strict';
import {attachGalleryDrag} from '../public/gallery-drag.mjs';
import {createDom} from './dom-fixture.mjs';
function f(){
  const doc=createDom('<body><div id="gallery"><div class="tile" data-item-id="A"><button class="tile-hit"><div class="thumb"><img></div></button></div><div class="tile" data-item-id="B"><button class="tile-hit">B</button></div><div class="tile" data-item-id="C"><button class="tile-hit">C</button></div></div></body>');
  const gallery=doc.getElementById('gallery'),a=gallery.children[0],b=gallery.children[1],hit=a.querySelector('.tile-hit'),moves=[],timers=new Map();
  let time=0,seq=0,enabled=true;
  const win={innerWidth:390,innerHeight:850,scrollBy(){},requestAnimationFrame:()=>1,cancelAnimationFrame(){}};
  const api=attachGalleryDrag(gallery,{canDrag:()=>enabled,groupFor:id=>id==='A'?['A','C']:[id],onMove:(...v)=>moves.push(v),doc,win,now:()=>time,schedule:(fn,ms)=>{const id=++seq;timers.set(id,{fn,at:time+ms});return id},unschedule:id=>timers.delete(id)});
  function advance(ms){time+=ms;for(const [id,t] of [...timers])if(t.at<=time){timers.delete(id);t.fn()}}
  const touch=(name,x,y,target=hit,n=1)=>gallery.dispatch(name,{target,touches:name==='touchend'?[]:Array.from({length:n},(_,i)=>({identifier:i,clientX:x+i*40,clientY:y})),changedTouches:[{identifier:0,clientX:x,clientY:y}]});
  const pointer=(name,x,y,target=hit,pointerType='mouse')=>gallery.dispatch(name,{target,pointerId:1,pointerType,button:0,clientX:x,clientY:y});
  doc.hitTarget=b;
  return {api,doc,gallery,a,b,hit,moves,advance,touch,pointer,disable:()=>enabled=false};
}
test('direct desktop drag from image: short click selects normally, dragging moves group and suppresses accidental click',()=>{
  const x=f();
  x.pointer('pointerdown',30,100);assert(!x.api.active);
  assert(!x.pointer('pointerup',30,100).prevented);assert.equal(x.moves.length,0);
  x.pointer('pointerdown',30,100);x.pointer('pointermove',100,235);assert(x.api.active);
  assert(x.a.classList.contains('drag-source'));assert(x.b.classList.contains('drop-after'));
  x.pointer('pointerup',100,235);
  assert.deepEqual(x.moves,[[['A','C'],'B',true]]);assert(!x.api.active);
  assert(x.gallery.dispatch('click',{target:x.hit}).prevented);
  assert(!x.gallery.dispatch('click',{target:x.hit}).prevented);
  assert(!x.doc.querySelector('.gallery-drag-ghost'));
});
test('touch tap and ordinary pre-hold scroll are untouched; long hold on image captures only drag and moves group',()=>{
  const x=f();
  x.touch('touchstart',35,110);x.advance(90);
  assert(!x.touch('touchend',35,110).prevented);assert(!x.api.active);
  x.touch('touchstart',35,110);x.advance(60);
  assert(!x.touch('touchmove',40,160).prevented,'natural scroll not blocked');
  x.advance(500);assert(!x.api.active);assert.equal(x.moves.length,0);
  x.touch('touchstart',35,110);x.advance(380);assert(x.api.active);
  assert(x.touch('touchmove',100,120).prevented);
  assert(x.touch('touchend',100,120).prevented);
  assert.deepEqual(x.moves,[[['A','C'],'B',false]]);
  assert(!x.api.active);assert(x.gallery.dispatch('click',{target:x.hit}).prevented);
});
test('multitouch cancels holds, cancel clears ghost, normal gallery never intercepts',()=>{
  const x=f();
  x.touch('touchstart',35,100);x.touch('touchstart',35,100,x.hit,2);x.advance(500);assert(!x.api.active);
  x.touch('touchstart',35,100);x.advance(380);assert(x.api.active);x.gallery.dispatch('touchcancel');assert(!x.api.active);
  assert(!x.doc.querySelector('.gallery-drag-ghost'));
  x.pointer('pointerdown',35,100,x.hit,'touch');assert(!x.api.active,'touch pointer events do not double-trigger hold');
  assert.equal(x.moves.length,0);x.disable();x.touch('touchstart',35,100);x.advance(1000);assert(!x.api.active);
  assert(!x.pointer('pointerdown',30,100).prevented);
});
