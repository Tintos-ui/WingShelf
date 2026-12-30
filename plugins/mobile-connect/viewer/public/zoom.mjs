export const minZoom=1,maxZoom=5;
const clamp=(v,min,max)=>Math.min(max,Math.max(min,v));
export const baseZoom=()=>({scale:1,x:0,y:0});
export function clampZoom(value,view,media,fit='contain'){
  const scale=clamp(Number(value.scale)||1,minZoom,maxZoom);
  if(scale<=1.001)return baseZoom();
  const vw=Math.max(1,view.width),vh=Math.max(1,view.height),mw=Math.max(1,media.width||vw),mh=Math.max(1,media.height||vh);
  const ratio=(fit==='cover'?Math.max:Math.min)(vw/mw,vh/mh);
  const xMax=Math.max(0,(mw*ratio*scale-vw)/2),yMax=Math.max(0,(mh*ratio*scale-vh)/2);
  return {scale,x:clamp(value.x||0,-xMax,xMax),y:clamp(value.y||0,-yMax,yMax)};
}
export function zoomBetween(start,scale,from,to,view,media,fit){
  scale=clamp(scale,minZoom,maxZoom);const ratio=scale/start.scale;
  return clampZoom({scale,x:to.x-ratio*(from.x-start.x),y:to.y-ratio*(from.y-start.y)},view,media,fit);
}
// Capture phase intercepts only pinches and panning while zoomed. Unzoomed
// single-finger swipes and native vertical scrolling use the proven v0.2.1 path.
export function attachZoomGestures(viewer,{eligible,getZoom,setZoom,getGeometry,onTakeover,onTap,now=()=>performance.now()}){
  let mode=null,mouse=null,suppressUntil=0;
  const point=t=>({x:t.clientX,y:t.clientY});
  const mid=(a,b)=>({x:(a.x+b.x)/2,y:(a.y+b.y)/2});
  const distance=(a,b)=>Math.max(1,Math.hypot(a.x-b.x,a.y-b.y));
  const relative=(p,g)=>({x:p.x-g.left-g.width/2,y:p.y-g.top-g.height/2});
  const eat=e=>{if(e.cancelable)e.preventDefault();e.stopImmediatePropagation()};
  const suppress=()=>{suppressUntil=now()+700};
  function beginPinch(e){
    const a=point(e.touches[0]),b=point(e.touches[1]),g=getGeometry();
    mode={kind:'pinch',start:getZoom(),distance:distance(a,b),mid:relative(mid(a,b),g)};
    onTakeover('pinch');eat(e);suppress();
  }
  viewer.addEventListener('touchstart',e=>{
    if(mode?.kind==='drain'){eat(e);return}
    // A second finger must not turn a seek or a button press into a pinch.
    if(!Array.from(e.touches).every(t=>eligible(t.target||e.target,t.clientY))){
      if(mode)mode={kind:'drain'};
      return;
    }
    if(e.touches.length>=2){beginPinch(e);return}
    if(e.touches.length===1&&getZoom().scale>1){
      mode={kind:'pan',start:getZoom(),point:point(e.touches[0]),moved:false,target:e.target};
      onTakeover('pan');eat(e);suppress();
    }
  },{capture:true,passive:false});
  viewer.addEventListener('touchmove',e=>{
    if(!mode)return;
    eat(e);
    if(mode.kind==='drain')return;
    if(e.touches.length>=2&&mode.kind!=='pinch'){beginPinch(e);return}
    const g=getGeometry();
    if(mode.kind==='pinch'&&e.touches.length>=2){
      const a=point(e.touches[0]),b=point(e.touches[1]);
      setZoom(zoomBetween(mode.start,mode.start.scale*distance(a,b)/mode.distance,mode.mid,relative(mid(a,b),g),g,g.media,g.fit));
    }else if(mode.kind==='pan'&&e.touches.length===1){
      const p=point(e.touches[0]),dx=p.x-mode.point.x,dy=p.y-mode.point.y;
      if(!mode.moved&&Math.hypot(dx,dy)>6){mode.moved=true;onTakeover('drag')}
      if(mode.moved)setZoom(clampZoom({...mode.start,x:mode.start.x+dx,y:mode.start.y+dy},g,g.media,g.fit));
    }
  },{capture:true,passive:false});
  viewer.addEventListener('touchend',e=>{
    if(!mode)return;
    eat(e);suppress();
    if(e.touches.length){mode={kind:'drain'};return}
    const prev=mode;mode=null;
    if(prev.kind==='pan'&&!prev.moved)onTap(prev.target,point(e.changedTouches[0]??{clientX:0,clientY:0}));
  },{capture:true,passive:false});
  viewer.addEventListener('touchcancel',e=>{if(mode){mode=null;eat(e);suppress()}},{capture:true,passive:false});
  // Mouse/pen only; touchscreen is handled above to avoid duplicate events.
  viewer.addEventListener('pointerdown',e=>{
    if(e.pointerType==='touch'||e.button!==0||getZoom().scale<=1||!eligible(e.target,e.clientY))return;
    mouse={id:e.pointerId,start:getZoom(),point:point(e),moved:false,target:e.target};
    onTakeover('pan');try{viewer.setPointerCapture(e.pointerId)}catch{}eat(e);
  },{capture:true});
  viewer.addEventListener('pointermove',e=>{
    if(!mouse||e.pointerId!==mouse.id)return;
    const g=getGeometry(),p=point(e),dx=p.x-mouse.point.x,dy=p.y-mouse.point.y;
    if(!mouse.moved&&Math.hypot(dx,dy)>6){mouse.moved=true;onTakeover('drag')}
    if(mouse.moved)setZoom(clampZoom({...mouse.start,x:mouse.start.x+dx,y:mouse.start.y+dy},g,g.media,g.fit));
    eat(e);
  },{capture:true});
  viewer.addEventListener('pointerup',e=>{
    if(!mouse||e.pointerId!==mouse.id)return;
    const prev=mouse;mouse=null;eat(e);suppress();
    if(!prev.moved)onTap(prev.target,point(e));
  },{capture:true});
  viewer.addEventListener('pointercancel',()=>{mouse=null});
  viewer.addEventListener('lostpointercapture',()=>{mouse=null});
  viewer.addEventListener('click',e=>{if(now()<suppressUntil&&eligible(e.target,e.clientY))eat(e)},{capture:true});
  return {reset(){mode=null;mouse=null;suppressUntil=0},get active(){return !!mode||!!mouse}};
}

// Crop the source rectangle instead of transforming the HTML player. Its
// native controls and accessibility hit targets stay in viewport coordinates.
export function videoInset(zoom,view){
  const {width,height,media,fit}=view;
  const factor=(fit==='cover'?Math.max:Math.min)(width/media.width,height/media.height)*zoom.scale;
  const w=media.width*factor,h=media.height*factor;
  if(!w||!h||zoom.scale<=1)return '';
  const x=(w-width)/2,y=(h-height)/2;
  const sides=[(y-zoom.y)/h,(x+zoom.x)/w,(y+zoom.y)/h,(x-zoom.x)/w];
  return 'inset('+sides.map(v=>Math.max(0,v*100)+'%').join(' ')+')';
}
