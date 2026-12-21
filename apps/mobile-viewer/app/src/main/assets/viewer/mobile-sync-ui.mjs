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

// Contextual guidance is deliberately read-only. Each topic has a concrete
// example so the same information sheet can be used throughout the viewer.
export const helpTopics=Object.freeze({
  tags:{
    title:'Using tags',
    description:'Tap a tag to open matching media, regardless of capitalization. Existing spelling is preserved. Hold a tag or tap Select to group, rename or merge existing tags.',
    example:'Search SEA to find media tagged Sea or sea. To change the spelling of an existing tag, select it and choose Rename.'
  },
  groups:{
    title:'Tag groups',
    description:'A group organizes related tags. A tag can belong to more than one group. Editing a group leaves the tags on your media unchanged. Show media finds items with any member of the group.',
    example:'Create Seascapes with Sea and Ocean. A photo tagged Sea, Ocean or both appears once when you choose Show media.'
  },
  other:{
    title:'Other tags',
    description:'These tags are not assigned to a tag group. They remain available for searching and on the media that use them.',
    example:'If Sea belongs to Seascapes and Waves belongs to no group, Waves appears in Other tags.'
  },
  merge:{
    title:'Merge tags',
    description:'Combine tags into a single name across the Eagle library. Preview the affected media before confirming. WingShelf records the constituent tags, not the original per-item assignments.',
    example:'Before: one photo has Car, another has Automobile.\nAfter merging into Vehicle: both photos have Vehicle.'
  },
  merged:{
    title:'Merged tags',
    description:'A recorded merge can be split. Every item currently carrying the merged tag receives all recorded constituent tags. Other tags stay unchanged; the original individual assignments are not restored.',
    example:'Car and Automobile merged into Vehicle. If Vehicle was not selected as a source, splitting replaces Vehicle on every matching item with Car and Automobile.'
  },
  starred:{
    title:'Starred tags',
    description:'Find tags favorited on this device or starred in Eagle. Favorite a tag using the tag manager selection actions.',
    example:'Star Landscape to make it easy to find when assigning tags to a new photo.'
  },
  filters:{
    title:'Matching and excluding tags',
    description:'All (AND) requires every included tag. Any (OR) requires at least one included tag. Excluded tags always remove matching media. Tag names match regardless of capitalization.',
    example:'Sea + Sunset\nAll (AND): only images tagged with both.\nAny (OR): images tagged with either or both.\nExclude People: hide items tagged People or people in either mode.'
  },
  offline:{
    title:'Offline only',
    description:'Show media already saved on this device. This filter does not download additional files or change the Eagle library.',
    example:'If 20 of your 100 landscape photos are downloaded, Offline only shows those 20 photos when you browse landscapes.'
  },
  bulk:{
    title:'Edit selected tags',
    description:'Add or remove tags on all selected media. Adding reuses existing spelling and skips items with a matching tag. Removing matches every capitalization. Unrelated tags stay intact.',
    example:'Add LANDSCAPE when Landscape exists. Items without it receive Landscape; items tagged landscape stay unchanged.'
  },
  gif:{
    title:'GIF player',
    description:'Native playback is the default. The experimental player can provide speed and frame controls for supported GIFs. Some files may require native playback.',
    example:'Choose Experimental to inspect a GIF frame by frame or play it at half speed.'
  }
});
