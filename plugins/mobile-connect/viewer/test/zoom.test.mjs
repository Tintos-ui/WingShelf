import test from 'node:test';
import assert from 'node:assert/strict';
import {baseZoom,clampZoom,zoomBetween,attachZoomGestures} from '../public/zoom.mjs';
import {attachGestures} from '../public/gestures.mjs';
test('contain and cover zoom clamp against real image bounds, anchored pinch and rotation',()=>{
  const view={width:400,height:800},media={width:800,height:400};
  assert.deepEqual(clampZoom({scale:1,x:45,y:500},view,media,'cover'),baseZoom());
  assert.deepEqual(clampZoom({scale:2,x:9999,y:9999},view,media,'contain'),{scale:2,x:200,y:0});
  assert.deepEqual(clampZoom({scale:2,x:-9999,y:9999},view,media,'cover'),{scale:2,x:-1400,y:400});
  const z=zoomBetween(baseZoom(),3,{x:40,y:0},{x:60,y:0},view,media,'contain');
  assert.equal(z.scale,3);assert.equal(z.x,-60);
  assert.equal(clampZoom(z,{width:800,height:400},media,'contain').scale,3);
  assert.equal(clampZoom({scale:50},view,media).scale,5);
});
function f(){
  let zoom=baseZoom(),t=1000;
  const events=new Map(),calls=[],image={},button={};
  const stage={addEventListener(n,fn,opts){if(!events.has(n))events.set(n,[]);events.get(n).push({fn,capture:!!opts?.capture})},setPointerCapture(){}};
  const geo={left:0,top:0,width:400,height:800,media:{width:400,height:800},fit:'contain'};
  const g=attachGestures(stage,{state:()=>({width:400,canPrev:true,canNext:true,blocked:zoom.scale>1||z.active}),eligible:x=>x===image,onDrag:dx=>calls.push(['drag',dx]),onStep:d=>calls.push(['step',d]),onSnap:()=>calls.push(['snap']),onTap:()=>{calls.push(['tap']);return true},now:()=>t});
  const z=attachZoomGestures(stage,{eligible:x=>x===image,getZoom:()=>zoom,setZoom:v=>zoom=v,getGeometry:()=>geo,onTakeover:k=>{g.reset();calls.push(['takeover',k])},onTap:()=>calls.push(['zoom-tap']),now:()=>t});
  const pt=(id,x,y=400)=>({identifier:id,clientX:x,clientY:y});
  function dispatch(type,props={}){
    const e={target:image,cancelable:true,preventDefault(){this.prevented=true},stopImmediatePropagation(){this.stopped=true},...props};
    for(const {fn} of [...(events.get(type)||[])].sort((a,b)=>Number(b.capture)-Number(a.capture))){fn(e);if(e.stopped)break}
    return e;
  }
  const touch=(type,touches,changedTouches=touches)=>dispatch(type,{touches,changedTouches});
  return {calls,pt,touch,dispatch,get zoom(){return zoom},set zoom(v){zoom=v},advance:ms=>t+=ms,button,z};
}
test('actual capture handlers intercept second finger, pinch, then drain remaining finger without swipe or synthetic tap',()=>{
  const x=f(),a=x.pt(1,130),b=x.pt(2,270);
  x.touch('touchstart',[a]);x.touch('touchmove',[x.pt(1,100)]);
  assert(x.touch('touchstart',[a,b]).prevented);
  assert(x.touch('touchmove',[x.pt(1,60),x.pt(2,340)]).prevented);
  assert.equal(x.zoom.scale,2);
  x.touch('touchend',[b],[a]);x.touch('touchmove',[x.pt(2,310)]);
  x.touch('touchend',[],[b]);x.dispatch('click',{clientX:200,clientY:400});
  assert(!x.calls.some(c=>['step','snap','tap','zoom-tap'].includes(c[0])));
  assert(!x.z.active);
});
test('zoomed one-finger pan cannot navigate; a zoomed tap reaches the app; ordinary swipe returns at scale 1',()=>{
  const x=f();x.zoom={scale:2,x:0,y:0};
  x.touch('touchstart',[x.pt(1,200)]);x.touch('touchmove',[x.pt(1,290,450)]);x.touch('touchend',[],[x.pt(1,290,450)]);
  assert.equal(x.zoom.x,90);assert.equal(x.zoom.y,50);
  x.touch('touchstart',[x.pt(1,210)]);x.touch('touchend',[],[x.pt(1,210)]);
  assert(x.calls.some(c=>c[0]==='zoom-tap'));assert(!x.calls.some(c=>c[0]==='step'));
  x.zoom=baseZoom();x.advance(900);
  x.touch('touchstart',[x.pt(1,300)]);x.touch('touchmove',[x.pt(1,150)]);x.touch('touchend',[],[x.pt(1,100)]);
  assert.deepEqual(x.calls.at(-1),['step',1]);
});
test('mouse panning and touch cancellation are bounded; controls are never hijacked',()=>{
  const x=f();x.zoom={scale:2,x:0,y:0};
  const mouse=(type,x0,y0,target)=>x.dispatch(type,{pointerId:1,pointerType:'mouse',button:0,clientX:x0,clientY:y0,...(target?{target}:{})});
  mouse('pointerdown',200,400);mouse('pointermove',300,450);mouse('pointerup',300,450);
  assert.equal(x.zoom.x,100);assert.equal(x.zoom.y,50);
  const a=x.dispatch('touchstart',{target:x.button,touches:[x.pt(1,200)]});assert(!a.prevented);
  x.touch('touchstart',[x.pt(1,200)]);x.dispatch('touchcancel');assert(!x.z.active);
});
