import {gestureAxis,dragOffset,swipeDirection} from './navigation.mjs';

// Touch Events on Android, Pointer Events for mouse/pen and pointer-only devices.
// Both paths use the same state machine; a mobile tap is handled directly at
// touchend, without relying on a synthesized click.
export function attachGestures(viewer,{
  state,eligible,onDrag,onStep,onSnap,onTap,onCancelTap=()=>{},
  now=()=>performance.now()
}){
  let active=null,suppressUntil=0,lastTouch=-Infinity;
  const suppress=()=>{suppressUntil=now()+700};
  const findTouch=(list,id)=>Array.from(list??[]).find(t=>t.identifier===id);
  function begin({id,x,y,source,target,pointerType}){
    if(active||state().blocked||!eligible(target,y))return false;
    active={id,x,y,source,target,pointerType,start:now(),axis:null,maxDistance:0};return true;
  }
  function move(x,y,e){
    const g=active;if(!g)return;
    if(state().blocked){cancel();return}
    const dx=x-g.x,dy=y-g.y;
    g.maxDistance=Math.max(g.maxDistance,Math.hypot(dx,dy));
    if(!g.axis)g.axis=gestureAxis(dx,dy);
    if(g.axis==='vertical')return;
    if(g.axis==='horizontal'){
      // A non-passive touchmove listener tells the browser explicitly that
      // horizontal dragging belongs to the viewer, not native scrolling.
      if(e.cancelable)e.preventDefault();
      const s=state();
      onDrag(dragOffset(dx,s.width,s.canPrev,s.canNext));
    }
  }
  function cancel(){
    const g=active;active=null;
    if(!g)return;
    suppress();onCancelTap();
    if(g.axis==='horizontal')onSnap();
  }
  function finish(x,y,e,{directTap=false}={}){
    const g=active;active=null;if(!g)return;
    const dx=x-g.x,dy=y-g.y;
    g.maxDistance=Math.max(g.maxDistance,Math.hypot(dx,dy));
    if(state().blocked){
      suppress();onCancelTap();if(g.axis==='horizontal')onSnap();return;
    }
    const axis=g.axis??gestureAxis(dx,dy);
    if(axis==='horizontal'){
      suppress();onCancelTap();
      if(e.cancelable)e.preventDefault();
      const s=state();
      const dir=swipeDirection({dx,dy,elapsed:now()-g.start,width:s.width,canPrev:s.canPrev,canNext:s.canNext});
      if(dir)onStep(dir);else onSnap();
      return;
    }
    if(axis==='vertical'||g.maxDistance>10){suppress();onCancelTap();return}
    if(directTap){
      // Only image/empty media taps are consumed; native video taps and
      // player controls keep the browser's normal behavior.
      if(onTap(g.target,{x,y})){
        suppress();if(e.cancelable)e.preventDefault();
      }
    }
  }

  viewer.addEventListener('touchstart',e=>{
    lastTouch=now();
    if(e.touches.length!==1){cancel();suppress();return}
    const t=e.touches[0];
    // Chrome commonly sends pointerdown immediately before touchstart.
    // Hand the provisional pointer gesture over to the richer touch stream.
    if(active?.source==='pointer'&&active.pointerType==='touch'){active=null;}
    begin({id:t.identifier,x:t.clientX,y:t.clientY,source:'touch',target:e.target});
  },{passive:true});
  viewer.addEventListener('touchmove',e=>{
    lastTouch=now();
    if(!active||active.source!=='touch')return;
    if(e.touches.length!==1){cancel();return}
    const t=findTouch(e.touches,active.id);
    if(t)move(t.clientX,t.clientY,e);
    else cancel();
  },{passive:false});
  viewer.addEventListener('touchend',e=>{
    lastTouch=now();
    if(!active||active.source!=='touch')return;
    if(e.touches.length!==0){cancel();return}
    const t=findTouch(e.changedTouches,active.id);
    if(t)finish(t.clientX,t.clientY,e,{directTap:true});
    else cancel();
  },{passive:false});
  viewer.addEventListener('touchcancel',()=>{
    lastTouch=now();
    if(active?.source==='touch')cancel();
  },{passive:true});

  viewer.addEventListener('pointerdown',e=>{
    // Android dispatches pointer and touch events for the same finger.
    // Do not process the same gesture twice.
    if(e.pointerType==='touch'&&active?.source==='touch')return;
    if(e.pointerType==='mouse'&&now()-lastTouch<700)return;
    if(active&&e.pointerId!==active.id){cancel();return}
    if(e.isPrimary===false||(e.pointerType!=='touch'&&e.button!==0))return;
    begin({id:e.pointerId,x:e.clientX,y:e.clientY,source:'pointer',target:e.target,pointerType:e.pointerType});
  });
  viewer.addEventListener('pointermove',e=>{
    if(active?.source!=='pointer'||active.id!==e.pointerId)return;
    const before=active.axis;
    move(e.clientX,e.clientY,e);
    if(active?.axis==='horizontal'&&before!=='horizontal'){
      try{viewer.setPointerCapture(e.pointerId)}catch{}
    }
  });
  viewer.addEventListener('pointerup',e=>{
    if(active?.source!=='pointer'||active.id!==e.pointerId)return;
    finish(e.clientX,e.clientY,e,{directTap:e.pointerType==='touch'});
  });
  for(const name of ['pointercancel','lostpointercapture']){
    viewer.addEventListener(name,e=>{if(active?.source==='pointer'&&active.id===e.pointerId)cancel()});
  }
  viewer.addEventListener('pointerleave',e=>{
    if(active?.source==='pointer'&&active.id===e.pointerId&&active.axis!=='horizontal')cancel();
  });
  viewer.addEventListener('click',e=>{
    // The listener must not consume arrow/exit/player clicks.
    if(!eligible(e.target,e.clientY))return;
    if(now()<suppressUntil){if(e.cancelable)e.preventDefault();return}
    if(!state().blocked)onTap(e.target,{x:e.clientX,y:e.clientY});
  });

  return {
    get active(){return Boolean(active)},
    reset(){active=null;suppressUntil=0},
    cancel
  };
}
