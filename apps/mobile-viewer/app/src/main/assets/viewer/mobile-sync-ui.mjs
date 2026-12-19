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
