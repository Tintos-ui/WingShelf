import {mediaAsset} from './navigation.mjs';
// Lazy, bounded gallery playback. Stopping a tile releases its media resource.
export function previewPolicy(mode,local,posterFailed){
  if(mode==='visible'||mode==='offline'&&local)return 'play';
  if(mode==='static'&&posterFailed)return 'still';
  return '';
}
export function createVideoPreviews({document,preferences,isLocal,blocked,mediaUrl=row=>mediaAsset(row,'media'),max=4,Observer=globalThis.IntersectionObserver,Mutation=globalThis.MutationObserver}){
  const entries=new Map();let scheduled=false;
  const schedule=()=>{if(scheduled)return;scheduled=true;queueMicrotask(()=>{scheduled=false;refresh()})};
  const observer=Observer?new Observer(changes=>{for(const c of changes){const e=entries.get(c.target);if(e)e.visible=c.isIntersecting&&c.intersectionRatio>0} schedule()},{threshold:[0,.01]}):null;
  function stop(e){const v=e.video;if(!v)return;e.video=null;v.onerror=v.onloadeddata=null;v.pause();v.removeAttribute('src');v.load();v.remove()}
  function refresh(){
    let n=0;const p=preferences();const cap=p.galleryVideoLimit==='unlimited'?Infinity:([1,2,4,8,16].includes(Number(p.galleryVideoLimit))?Number(p.galleryVideoLimit):max);
    for(const [thumb,e] of entries){
      if(!document.body.contains(thumb)){stop(e);observer?.unobserve(thumb);entries.delete(thumb);continue}
      const policy=!blocked()&&!document.hidden&&e.visible&&!e.failed?previewPolicy(p.galleryVideo,isLocal(e.row.id),e.posterFailed):'';
      if(!policy||n>=cap){stop(e);continue}n++;
      if(e.video&&e.policy===policy){e.video.loop=p.galleryVideoLoop;e.video.muted=p.galleryVideoMuted||policy==='still';continue}
      stop(e);const v=document.createElement('video');e.video=v;e.policy=policy;v.className='gallery-video';v.hidden=true;
      v.playsInline=true;v.controls=false;v.muted=v.defaultMuted=p.galleryVideoMuted||policy==='still';v.loop=p.galleryVideoLoop;v.preload='auto';v.autoplay=policy==='play';v.setAttribute('aria-hidden','true');
      v.onloadeddata=()=>{if(e.video!==v)return;v.hidden=false;if(policy==='still')v.pause()};
      v.onerror=()=>{if(e.video!==v)return;e.failed=true;stop(e);schedule()};
      thumb.prepend(v);v.src=mediaUrl(e.row);
      if(policy==='play')v.play()?.catch(()=>{/* first frame or poster remains available */});
    }
  }
  if(Mutation&&document.body)new Mutation(schedule).observe(document.body,{subtree:true,childList:true,attributes:true,attributeFilter:['open']});
  document.addEventListener('visibilitychange',schedule);
  return {watch(thumb,row,img){const old=entries.get(thumb);if(old){stop(old);observer?.unobserve(thumb)}const e={row,visible:false,posterFailed:false,failed:false,video:null};entries.set(thumb,e);const error=img.onerror;img.onerror=()=>{error?.();e.posterFailed=true;schedule()};observer?.observe(thumb);schedule()},refresh};
}
