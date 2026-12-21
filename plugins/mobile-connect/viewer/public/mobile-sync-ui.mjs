// Device-only presentation helpers. Offline status represents confirmed local
// files, not a claim that the PC has not changed since the last snapshot.
export function folderLocalLabel(localCount,liveCount,time,offline=false){
  if(!localCount)return 'Not saved offline';
  const date=time?new Date(time).toLocaleString('en-US',{dateStyle:'short',timeStyle:'short'}):'';
  const count=offline||!Number.isFinite(liveCount)?localCount+' saved':Math.min(localCount,Number.MAX_SAFE_INTEGER)+' / '+liveCount+' saved';
  return count+(date?' · '+date:'');
}
export function mobileBack(actions){
  for(const key of ['closePrompt','closeSettings','closeConnection','wallBack','detailBack','closeDrawer','closeOrganize','closeTemporary','backFilter']){
    if(actions[key]?.())return true;
  }
  return false;
}

// Keep native vertical scrolling. Consume the synthetic click following a hold
// or a drag without suppressing a later keyboard activation.
export function bindTagPress(button, tap, hold) {
  let active=null, timer, suppress=false;
  function cancel() {
    clearTimeout(timer);
    active=null;
  }
  button.onpointerdown=e=>{
    cancel();
    suppress=false;
    if(e.isPrimary===false||e.button!==0)return;
    active={id:e.pointerId,x:e.clientX,y:e.clientY};
    timer=setTimeout(()=>{
      if(!active||button.isConnected===false)return;
      suppress=true;
      cancel();
      hold();
    },480);
  };
  button.onpointermove=e=>{
    if(active?.id===e.pointerId&&Math.hypot(e.clientX-active.x,e.clientY-active.y)>10){
      suppress=true;
      cancel();
    }
  };
  button.onpointerup=button.onpointerleave=button.onpointercancel=cancel;
  button.oncontextmenu=e=>e.preventDefault();
  button.onclick=e=>{
    cancel();
    if(suppress&&e.detail!==0){suppress=false;return}
    tap();
  };
  return cancel;
}
