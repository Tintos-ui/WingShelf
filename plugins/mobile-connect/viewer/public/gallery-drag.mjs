// Direct drag on a tile in Organize. Mouse/pen start after
// moving a small distance; mobile uses a hold on the image. Before the hold,
// touchmove is NOT prevented, so conventional vertical scroll still works.
export function attachGalleryDrag(gallery,{canDrag,canHold=()=>false,onHold=()=>false,groupFor,onMove,onCancel=()=>{},doc=document,win=window,holdMs=380,now=()=>Date.now(),schedule=(fn,ms)=>setTimeout(fn,ms),unschedule=id=>clearTimeout(id)}){
  let drag=null,raf=0,holdTimer=null,suppressClickUntil=0,ghost=null;
  const eventTile=e=>e.target?.closest?.('.tile[data-item-id]');
  const clearHold=()=>{if(holdTimer!==null){unschedule(holdTimer);holdTimer=null}};
  const prevent=e=>{if(e.cancelable!==false)e.preventDefault()};
  function clearTarget(){if(drag?.target){drag.target.classList.remove('drop-before','drop-after');drag.target=null}}
  function moveGhost(){
    if(!ghost||!drag)return;
    const x=Math.min(Math.max(8,drag.x+12),Math.max(8,(win.innerWidth||390)-116));
    const y=Math.min(Math.max(8,drag.y+12),Math.max(8,win.innerHeight-110));
    ghost.style.setProperty('transform',`translate3d(${x}px,${y}px,0)`);
  }
  function locate(){
    if(!drag?.active)return;
    const target=doc.elementFromPoint(drag.x,drag.y)?.closest('.tile[data-item-id]');
    clearTarget();moveGhost();
    if(!target||!gallery.contains(target)||drag.ids.has(target.dataset.itemId))return;
    const r=target.getBoundingClientRect();drag.target=target;drag.after=drag.y>r.top+r.height/2;
    target.classList.add(drag.after?'drop-after':'drop-before');
  }
  function tick(){
    if(!drag?.active)return;
    const edge=Math.min(110,win.innerHeight*.22);
    let dy=0;
    if(drag.y<edge)dy=-Math.ceil((edge-drag.y)/edge*17);
    else if(drag.y>win.innerHeight-edge)dy=Math.ceil((drag.y-win.innerHeight+edge)/edge*17);
    if(dy){win.scrollBy(0,dy);locate()}
    raf=win.requestAnimationFrame(tick);
  }
  function stop(commit){
    clearHold();
    if(!drag)return;
    const {target,after,ids,source,pointerId,active,moved,kind,held}=drag;
    if(held||active&&(moved||kind==='touch'))suppressClickUntil=now()+550;
    clearTarget();drag=null;
    win.cancelAnimationFrame(raf);raf=0;ghost?.remove();ghost=null;
    gallery.classList.remove('dragging');
    for(const n of gallery.querySelectorAll('.drag-source'))n.classList.remove('drag-source');
    if(pointerId!=null)try{source.releasePointerCapture(pointerId)}catch{}
    if(commit&&active&&target&&moved)onMove([...ids],target.dataset.itemId,after);
    else if(active)onCancel();
  }
  function begin(tile,source,x,y,kind,pointerId){
    if(drag||!tile||!gallery.contains(tile)||(!canDrag()&&!(kind==='touch'&&canHold())))return false;
    drag={tile,source,kind,pointerId,x,y,startX:x,startY:y,active:false,moved:false,target:null,after:false,ids:null};
    return true;
  }
  function activate(){
    clearHold();if(!drag||drag.active)return false;
    if(!canDrag()||!gallery.contains(drag.tile)){stop(false);return false}
    drag.active=true;drag.ids=new Set(groupFor(drag.tile.dataset.itemId));
    for(const n of gallery.querySelectorAll('.tile'))if(drag.ids.has(n.dataset.itemId))n.classList.add('drag-source');
    gallery.classList.add('dragging');
    if(drag.pointerId!=null)try{drag.source.setPointerCapture(drag.pointerId)}catch{}
    // A small floating copy confirms which media are being moved, without
    // changing the grid's masonry while the user is still selecting a target.
    ghost=doc.createElement('div');ghost.className='gallery-drag-ghost';ghost.setAttribute('aria-hidden','true');
    const original=drag.tile.querySelector('.thumb')?.querySelector('img');
    // Draw the already-loaded thumbnail into a tiny canvas. Do not fetch a
    // second full GIF simply to depict the object under the drag pointer.
    if(original?.complete&&original.naturalWidth&&original.naturalHeight){
      try{
        const image=doc.createElement('canvas');image.width=104;image.height=78;
        const scale=Math.max(image.width/original.naturalWidth,image.height/original.naturalHeight);
        const w=original.naturalWidth*scale,h=original.naturalHeight*scale;
        image.getContext('2d').drawImage(original,(image.width-w)/2,(image.height-h)/2,w,h);ghost.append(image);
      }catch{}
    }
    const label=doc.createElement('span');label.textContent=drag.ids.size===1?'1 media item':drag.ids.size+' Media';ghost.append(label);
    doc.body.append(ghost);moveGhost();
    raf=win.requestAnimationFrame(tick);return true;
  }
  function update(x,y){
    if(!drag)return;
    drag.x=x;drag.y=y;
    drag.moved||=Math.hypot(x-drag.startX,y-drag.startY)>6;
  }
  gallery.addEventListener('pointerdown',e=>{
    if(e.button!==0||drag||e.isPrimary===false)return;
    if(e.pointerType!=='touch')suppressClickUntil=0;
    const tile=eventTile(e),hit=e.target.closest('.tile-hit');
    if(!tile||!hit)return;
    // Touch on tile is owned by Touch Events (for real Android scroll cancellation).
    if(e.pointerType==='touch')return;
    if(!begin(tile,hit,e.clientX,e.clientY,'pointer',e.pointerId))return;
    try{drag.source.setPointerCapture(e.pointerId)}catch{}
  });
  gallery.addEventListener('pointermove',e=>{
    if(drag?.kind!=='pointer'||drag.pointerId!==e.pointerId)return;
    update(e.clientX,e.clientY);
    if(!drag.active&&drag.moved)activate();
    if(drag?.active){prevent(e);locate()}
  });
  gallery.addEventListener('pointerup',e=>{
    if(drag?.kind!=='pointer'||drag.pointerId!==e.pointerId)return;
    update(e.clientX,e.clientY);
    if(drag.active){prevent(e);locate();stop(true)}else stop(false);
  });
  for(const name of ['pointercancel','lostpointercapture'])gallery.addEventListener(name,e=>{if(drag?.kind==='pointer'&&drag.pointerId===e.pointerId)stop(false)});
  gallery.addEventListener('touchstart',e=>{
    if(drag?.kind==='pointer')return;
    if(!drag)suppressClickUntil=0;
    if(e.touches.length!==1){if(drag)stop(false);return}
    const tile=eventTile(e),hit=e.target.closest('.tile-hit'),t=e.touches[0];
    if(!hit||!begin(tile,hit,t.clientX,t.clientY,'touch',null))return;
    drag.touchId=t.identifier;
    holdTimer=schedule(()=>{
      if(drag?.kind!=='touch')return;
      if(canDrag()){activate();return}
      if(canHold()&&onHold(drag.tile.dataset.itemId)){drag.held=true;suppressClickUntil=now()+550}
      else stop(false);
    },holdMs);
  },{passive:true});
  gallery.addEventListener('touchmove',e=>{
    if(drag?.kind!=='touch')return;
    if(e.touches.length!==1){stop(false);return}
    const t=[...e.touches].find(x=>x.identifier===drag.touchId);if(!t){stop(false);return}
    update(t.clientX,t.clientY);
    if(!drag.active){if(drag.held){prevent(e);if(drag.moved&&activate())locate();return}if(drag.moved)stop(false);return}
    prevent(e);locate();
  },{passive:false});
  gallery.addEventListener('touchend',e=>{
    if(drag?.kind!=='touch')return;
    const t=[...e.changedTouches].find(x=>x.identifier===drag.touchId);if(!t)return;
    if(drag.active){prevent(e);update(t.clientX,t.clientY);locate();stop(e.touches.length===0)}
    else {if(drag.held)prevent(e);stop(false)};
  },{passive:false});
  gallery.addEventListener('touchcancel',()=>{if(drag?.kind==='touch')stop(false)});
  gallery.addEventListener('click',e=>{
    if(now()<suppressClickUntil&&e.target.closest('.tile-hit')){prevent(e);e.stopImmediatePropagation();suppressClickUntil=0}
  },{capture:true});
  gallery.addEventListener('contextmenu',e=>{if((canDrag()||canHold())&&eventTile(e))prevent(e)});
  gallery.addEventListener('dragstart',e=>{if((canDrag()||canHold())&&eventTile(e))prevent(e)});
  doc.addEventListener('keydown',e=>{if(e.key==='Escape'&&drag){stop(false);prevent(e)}});
  return {cancel:()=>stop(false),get active(){return !!drag?.active}};
}
