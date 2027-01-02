import {uniqueIds,shuffleIds} from './gallery-order.mjs';
import {imageExts,videoExts,mediaAsset} from './navigation.mjs';
import {applyVideoPreferences} from './preferences.mjs';
import {fetchGif,webpTimeline,webpFrames,parseGif,makeGifCompositor,makeGifClock} from './gif.mjs';

const settingsKey='eagle-mobile-viewer.feed.v1';
const pinKey=settingsKey+':pin';

// Keep only an ID, never a search query, title, raw URL or a gallery snapshot.
// The caller must intersect it with the freshly authorized gallery on resume.
export function feedBookmark(storage,library,id){
  if(!library)return null;
  const key=settingsKey+':last:'+library;
  try{
    if(id!==undefined&&uniqueIds([id]).length)storage.setItem(key,id);
    return uniqueIds([storage.getItem(key)])[0]||null;
  }catch{return null}
}
// An explicit local snapshot. A name can be reused after deletion, so a
// delayed bookmark must match the original record and its immutable order.
export function fixedFeeds(storage,library){
  const key=settingsKey+':fixed:'+library;
  const validName=s=>typeof s==='string'&&s.length>0&&s.length<=60&&s===s.trim()&&!/[\x00-\x1f\x7f]/.test(s);
  const validIds=ids=>Array.isArray(ids)&&ids.length>0&&ids.length<=500&&uniqueIds(ids).length===ids.length;
  const invalid=()=>{throw Error('Saved feeds unavailable. Device storage could not be read safely.')};
  function list(){
    if(!uniqueIds([library]).length)invalid();
    let data;
    try{
      const raw=storage.getItem(key);
      if(raw==null)return [];
      if(raw.length>650000)invalid();
      data=JSON.parse(raw);
    }catch{invalid()}
    const feeds=data?.feeds;
    if(data?.library!==library||!Array.isArray(feeds)||feeds.length>12)invalid();
    const keys=new Set(),names=new Set();
    for(const row of feeds){
      if(typeof row?.key!=='string'||!/^[0-9a-f]{32}$/.test(row.key)||keys.has(row.key)||
        !validName(row.name)||names.has(row.name.toLowerCase())||!validIds(row.ids)||
        row.last!==null&&!row.ids.includes(row.last))invalid();
      keys.add(row.key);names.add(row.name.toLowerCase());
    }
    return feeds;
  }
  function save(feeds){
    try{storage.setItem(key,JSON.stringify({library,feeds}))}
    catch{throw Error('Could not save feeds. Check free storage and try again.')}
  }
  function match(feeds,row){
    return feeds.find(f=>f.key===row.key&&f.name===row.name&&f.ids.length===row.ids.length&&f.ids.every((id,i)=>id===row.ids[i]));
  }
  return {
    list,
    create(name,ids){
      name=name.trim();
      if(!validName(name))throw Error('Enter a feed name up to 60 characters.');
      if(!validIds(ids))throw Error('Choose between 1 and 500 different items.');
      const feeds=list();
      if(feeds.some(row=>row.name.toLowerCase()===name.toLowerCase()))throw Error('That name is already in use.');
      if(feeds.length>=12)throw Error('Remove a saved feed first. Each library can keep 12.');
      const key=Array.from(crypto.getRandomValues(new Uint8Array(16)),n=>n.toString(16).padStart(2,'0')).join('');
      save([{key,name,ids,last:null},...feeds]);
    },
    current:row=>match(list(),row),
    remember(row,id){
      const feeds=list(),target=match(feeds,row);
      if(!target||!target.ids.includes(id))return false;
      if(target.last!==id){target.last=id;save(feeds)}
      return true;
    },
    remove(row){
      const feeds=list(),target=match(feeds,row);
      if(!target)return false;
      save(feeds.filter(f=>f!==target));return true;
    }
  };
}
// Separate from Continue feed. Persist only pairs of search and item IDs.
// Keep the most recently used 50, even if a search list is never refreshed.
export function profilePositions(storage,library){
  const key=settingsKey+':profiles:'+library;
  const valid=id=>typeof id==='string'&&/^[a-z0-9-]{1,64}$/.test(id);
  function read(){
    const entries=new Map();
    if(!library)return entries;
    try{
      const raw=storage.getItem(key);
      if(!raw||raw.length>10000)return entries;
      const pairs=JSON.parse(raw);
      if(Array.isArray(pairs))for(const pair of pairs.slice(-50)){
        if(Array.isArray(pair)&&pair.length===2&&valid(pair[0])&&uniqueIds([pair[1]]).length)
          entries.set(pair[0],pair[1]);
      }
    }catch{}
    return entries;
  }
  function save(entries){
    if(!library)return false;
    try{storage.setItem(key,JSON.stringify([...entries].slice(-50)));return true}catch{return false}
  }
  return {
    get:id=>read().get(id)||null,
    all:read,
    remember(id,item){
      if(!valid(id)||!uniqueIds([item]).length)return false;
      const entries=read();
      entries.delete(id);entries.set(id,item);return save(entries);
    },
    forget(id){
      const entries=read();
      return !entries.delete(id)||save(entries);
    },
    retain(ids){
      const entries=read(),count=entries.size,keep=new Set(ids);
      for(const id of entries.keys())if(!keep.has(id))entries.delete(id);
      if(count!==entries.size)save(entries);
    }
  };
}
export function feedSettings(raw){
  return {
    fit:['cover','contain'].includes(raw?.fit)?raw.fit:null,
    snap:raw?.snap===true,
    seconds:[3,5,10,15,30].includes(raw?.seconds)?raw.seconds:5
  };
}

// A feed only owns a snapshot of the ordered IDs. Keep two rows of metadata
// either side, one neighboring poster per direction, and one active original.
export function createMediaFeed({document,storage,nativeVideo,fetchRows,getPreferences,onState=()=>{},onBookmark=()=>{},
  random=Math.random,schedule=setTimeout,cancel=clearTimeout,idleSchedule=setTimeout,idleCancel=clearTimeout}){
  const $=name=>document.getElementById('feed-'+name);
  const dialog=$('dialog'),stream=$('stream');
  if(!dialog?.showModal||!stream)return {opened:false,open(){},close(){},back:()=>false,setActive(){}};
  const make=(tag,cls,text)=>{
    const node=document.createElement(tag);
    if(cls)node.className=cls;
    if(text!==undefined)node.textContent=text;
    return node;
  };
  const track=make('div','feed-track'),cards=new Map();
  track.style.position='relative';
  const win=document.defaultView;
  let prefs;
  try{prefs=feedSettings(JSON.parse(storage.getItem(settingsKey)))}catch{prefs=feedSettings()}
  const save=()=>{try{storage.setItem(settingsKey,JSON.stringify(prefs))}catch{}};
  let ids=[],index=0,origin=0,height=0,step=0,fit='contain',request=null;
  let foreground=true,pageVisible=true,auto=false,timer=null;
  let suspendedVideo=null,repeat=false,untilEnd=false,cycles=0;
  const options=$('options');
  function panel(show){
    options.hidden=!show;
    if(show){$('navigation').open=false;options.scrollTop=0}
    stream.inert=show;
    for(const bar of dialog.querySelectorAll('.feed-bar'))bar.inert=show;
    $('more').setAttribute('aria-expanded',String(show));
    if(show){disarm();cancelIdle();$('done').focus()}
    else if(active()){$('more').focus();arm();restartIdle()}
  }
  function back(){
    if(!dialog.open)return false;
    if(options.hidden)close();else panel(false);
    return true;
  }
  function advance(card){
    if(!active()||!auto||cards.get(index)!==card)return false;
    if(pointers.size||!options.hidden){card.pending=true;return false}
    move((index+1)%ids.length);
    return true;
  }
  const pointers=new Set();
  const active=()=>dialog.open&&ids.length&&foreground&&pageVisible&&!document.hidden;
  let idle=null,pinned=false,keyboard=false,dragged=false,press=null;
  try{pinned=storage.getItem(pinKey)==='true'}catch{}
  let temporary=false;
  function showPreference(){
    $('keep-visible').checked=pinned;
    const hint=pinned?'Controls stay on screen.':'Controls fade after 2.5 seconds. Tap to show them again.';
    $('controls-help').textContent=hint+(temporary?' Could not save. Applies only to this session.':' Remembered here for future feeds.');
  }
  function cancelIdle(){
    if(idle!==null)idleCancel(idle);
    idle=null;
  }
  function restartIdle(){
    cancelIdle();
    if(!options.hidden||pinned||!active()||keyboard||pointers.size||dialog.dataset.controls==='hidden')return;
    idle=idleSchedule(()=>{
      idle=null;
      // Do not fade the interval selector under an open system picker.
      if(win?.CSS?.supports?.('selector(select:open)')&&$('interval').matches(':open'))restartIdle();
      else showControls(false);
    },2500);
    idle?.unref?.();
  }
  function showControls(show){
    if(!active())return;
    show=show||pinned;
    dialog.dataset.controls=show?'visible':'hidden';
    const video=stream.querySelector('video');
    if(video)video.controls=show;
    restartIdle();
  }
  function remember(){
    if(ids[index]&&cards.get(index)?.row)onBookmark(ids[index]);
  }
  function pressed(key,value,label){
    const button=$(key);
    button.setAttribute('aria-pressed',String(value));
    button.setAttribute('aria-label',label);
    button.title=label;
  }
  function controls(){
    const row=cards.get(index)?.row,last=index===ids.length-1;
    const done=last&&(!repeat||ids.length===1);
    if(done)auto=false;
    dialog.dataset.active=ids[index];
    dialog.dataset.fit=fit;
    dialog.dataset.snap=String(prefs.snap);
    dialog.dataset.auto=String(auto);
    dialog.dataset.video=String(videoExts.has(row?.ext));
    $('title').textContent=row===undefined?'Loading…':row===null?'Unavailable':row.name||'Untitled';
    $('position').textContent=(index+1).toLocaleString('en-US')+' / '+ids.length.toLocaleString('en-US');
    $('prev').disabled=index===0;
    $('next').disabled=last;
    $('auto').disabled=done;
    $('shuffle').disabled=ids.length<2;
    $('interval').value=String(prefs.seconds);
    $('fit').textContent=fit==='cover'?'Fill':'Fit';
    pressed('fit',fit==='cover',fit==='cover'?'Switch to fit':'Switch to fill');
    pressed('snap',prefs.snap,'Snap to each item');
    pressed('auto',auto,'Automatic advance');
  }

  function disarm(){if(timer!==null)cancel(timer);timer=null}
  function arm(){
    disarm();
    const card=cards.get(index);
    if(!card||!active()||card.row===undefined)return;
    const waitVideo=auto&&untilEnd&&videoExts.has(card.row?.ext)&&card.mode!=='error';
    card.setLoop?.(!waitVideo&&getPreferences().videoLoop);
    card.gifLoop?.(auto&&cycles>0||getPreferences().gifLoop);
    if(!auto){card.pending=false;card.count=0;return}
    if(!options.hidden||pointers.size)return;
    if(card.pending){card.pending=false;advance(card);return}
    if(waitVideo||cycles&&card.gifLoop)return;
    timer=schedule(()=>{timer=null;advance(card)},prefs.seconds*1000);
  }
  function clearCard(card){
    card.stop?.();
    card.stop=card.setLoop=card.gifLoop=null;card.count=0;card.pending=false;
    card.captureVideo=null;
    card.node.replaceChildren();
    card.mode='';
  }
  function clearWindow(){
    request?.abort();
    request=null;
    for(const card of cards.values())clearCard(card);
    cards.clear();
    track.replaceChildren();
  }
  function unavailable(card){
    clearCard(card);
    card.mode='error';
    const retry=make('button','feed-retry','Retry');
    retry.type='button';
    retry.onclick=()=>{
      if(!active()||cards.get(index)!==card)return;
      card.row=undefined;
      clearCard(card);
      render();
    };
    card.node.append(make('span','feed-message','Media unavailable'),retry);
    arm();
  }
  function image(card,original,failed){
    const img=make('img');
    img.alt=card.row.name||'';
    img.decoding='async';
    img.fetchPriority=original?'high':'low';
    img.draggable=false;
    img.dataset.original=String(original);
    img.onerror=()=>{if(img.parentNode===card.node)failed()};
    card.node.append(img);
    img.src=mediaAsset(card.row,original?'media':'poster');
    card.stop=()=>{img.onerror=null;img.removeAttribute('src')};
  }
  function clipPreferences(){
    const prefs=getPreferences();
    return {...prefs,videoMuted:nativeVideo?.music||prefs.videoMuted,videoLoop:!(auto&&untilEnd)&&prefs.videoLoop};
  }
  function video(card){
    const resume=suspendedVideo?.id===card.id?suspendedVideo:null;
    suspendedVideo=null;
    const player=nativeVideo?.mount(card.node,card.row,clipPreferences(),state=>browserVideo(card,state),resume,()=>untilEnd&&advance(card));
    if(player){
      card.captureVideo=player.snapshot;
      card.setLoop=player.setLoop;
      card.stop=player.dispose;
    }else card.stop=browserVideo(card,resume);
  }
  function browserVideo(card,resume){
    const clip=make('video'),preferences=clipPreferences();
    card.setLoop=loop=>{clip.loop=loop};
    clip.addEventListener('ended',()=>{if(untilEnd&&clip.parentNode===card.node)advance(card)});
    clip.addEventListener('volumechange',()=>{if(!clip.muted&&clip.parentNode===card.node)nativeVideo?.stopMusic()});
    const play=resume?.play??preferences.videoAutoplay;
    applyVideoPreferences(clip,{...preferences,videoAutoplay:play,videoMuted:resume?.muted??preferences.videoMuted});
    if(resume?.position)clip.addEventListener('loadedmetadata',()=>{
      if(clip.parentNode===card.node&&Number.isFinite(clip.duration))clip.currentTime=Math.min(clip.duration,resume.position/1000);
    },{once:true});
    clip.controls=dialog.dataset.controls!=='hidden';
    clip.setAttribute('aria-label',card.row.name||'Video');
    if(!play)clip.preload='metadata';
    clip.poster=mediaAsset(card.row,'poster');
    clip.onplaying=()=>clip.removeAttribute('poster');
    if(resume?.position)clip.addEventListener('seeked',clip.onplaying,{once:true});
    card.captureVideo=()=>({
      position:clip.readyState===0?(resume?.position??0):Math.round(clip.currentTime*1000)||0,
      play:!clip.paused&&!clip.ended,muted:clip.muted
    });
    clip.onerror=()=>{if(clip.parentNode===card.node)unavailable(card)};
    const stop=()=>{
      clip.onerror=clip.onplaying=null;
      clip.pause();clip.removeAttribute('poster');clip.removeAttribute('src');clip.load();
    };
    card.node.replaceChildren(clip);
    clip.src=mediaAsset(card.row,'media');
    if(play)clip.play()?.catch(()=>{/* Native controls remain available. */});
    return stop;
  }
  function gif(card){
    const webp=card.row.ext==='webp';
    const preferences=getPreferences(),button=make('button','feed-gif-toggle');
    button.type='button';
    function native(playing){
      clearCard(card);
      card.mode='active';
      if(webp){
        image(card,playing,()=>unavailable(card));
        if(!playing){
          button.textContent='Show original';
          button.onclick=()=>native(true);card.node.append(button);
        }
        arm();return;
      }
      image(card,playing,()=>{
        if(playing)unavailable(card);
        else card.node.firstElementChild?.replaceWith(make('span','feed-message','Still preview unavailable. Tap to show playback controls.'));
      });
      button.textContent=playing?'Still image':'Play GIF';
      button.onclick=()=>native(!playing);
      card.node.append(button);
      arm();
    }
    if(!['precise','experimental'].includes(preferences.gifEngine)||typeof ImageData==='undefined'){native(preferences.gifDetail);return}
    const abort=new AbortController();
    let player;
    card.stop=()=>{abort.abort();player?.dispose()};
    const fallback=()=>{if(!abort.signal.aborted)native(preferences.gifDetail)};
    // Use the same limits, frame clock and native fallback as the detail viewer.
    fetchGif(mediaAsset(card.row,'media'),{signal:abort.signal}).then(async bytes=>{
      if(abort.signal.aborted)return;
      const gif=webp?webpTimeline(bytes):parseGif(bytes);
      if(!gif){native(true);return}
      const render=webp?await webpFrames(bytes,gif,abort.signal,fallback):null;
      if(abort.signal.aborted)return;
      const compositor=webp?null:makeGifCompositor(gif),canvas=make('canvas');
      canvas.width=gif.width;canvas.height=gif.height;
      canvas.setAttribute('role','img');
      canvas.setAttribute('aria-label',card.row.name||'GIF');
      const ctx=canvas.getContext('2d');
      let bitmap;
      player=makeGifClock({
        delays:gif.delays??gif.frames.map(frame=>frame.delay),rate:preferences.gifRate,
        loop:auto&&cycles>0||preferences.gifLoop,autoplay:preferences.gifDetail,
        onCycle:()=>{if(auto&&cycles&&++card.count>=cycles)advance(card)},
        draw:render?i=>render(ctx,i,()=>player?.playing):i=>{const pixels=compositor.render(i);ctx.putImageData(bitmap??=new ImageData(pixels,gif.width,gif.height),0,0)},
        onChange:state=>{button.textContent=(state.playing?'Pause ':'Play ')+(webp?'WebP':'GIF')},
        onError:fallback
      });
      button.onclick=()=>player.toggle();
      card.node.append(canvas);
      if((gif.delays??gif.frames).length>1){
        card.gifLoop=loop=>player.setLoop(loop);
        card.node.append(button);
        arm();
      }
    }).catch(fallback);
  }
  function paint(card,i){
    const distance=Math.abs(i-index),selected=distance===0;
    const mode=selected?'active':distance===1?'poster':'empty';
    card.node.dataset.active=String(selected);
    card.node.setAttribute('aria-hidden',String(!selected));
    if(card.mode===mode||selected&&card.mode==='error')return;
    // Keep an already decoded neighbor visible while the browser promotes it
    // to the original. Do not fetch an extra animation or video off screen.
    const poster=card.mode==='poster'&&selected&&card.node.querySelector('img');
    if(poster&&imageExts.has(card.row.ext)&&!['gif','webp'].includes(card.row.ext)){
      card.mode='active';
      poster.onerror=()=>{if(poster.parentNode===card.node)unavailable(card)};
      poster.dataset.original='true';
      poster.fetchPriority='high';
      poster.src=mediaAsset(card.row,'media');
      return;
    }
    clearCard(card);
    if(card.row===undefined)return;
    card.mode=mode;
    if(!card.row){if(selected)unavailable(card);return}
    if(mode==='poster'){
      image(card,false,()=>card.node.replaceChildren());
      if(i===index+1&&videoExts.has(card.row.ext)){
        const cancelWarm=nativeVideo?.warm(card.row),stopPoster=card.stop;
        if(cancelWarm)card.stop=()=>{cancelWarm();stopPoster()};
      }
    }
    if(!selected)return;
    const {ext}=card.row;
    if(videoExts.has(ext))video(card);
    else if(ext==='gif'||(ext==='webp'&&typeof ImageDecoder!=='undefined'))gif(card);
    else if(imageExts.has(ext))image(card,true,()=>unavailable(card));
    else unavailable(card);
  }
  async function fill(){
    // Coalesce rapid scroll events into one bounded in-flight metadata query.
    if(request||!active())return;
    const missing=[...cards.values()].filter(card=>card.row===undefined).map(card=>card.id);
    if(!missing.length)return;
    const controller=request=new AbortController(),rows=new Map();
    try{
      for(const row of await fetchRows(missing,{signal:controller.signal})){
        if(missing.includes(row?.id))rows.set(row.id,row);
      }
    }catch{/* Keep the position and offer an explicit retry. */}
    if(request!==controller)return;
    request=null;
    if(!active())return;
    for(const card of cards.values())if(missing.includes(card.id))card.row=rows.get(card.id)||null;
    render();
  }
  function render(align=false){
    if(!active())return;
    if(suspendedVideo?.id!==ids[index])suspendedVideo=null;
    height=Math.max(1,stream.clientHeight);
    step=prefs.snap?height:Math.max(1,Math.round(height*.82));
    // Rebase before the browser's maximum layout height, even for long lists
    // of full-screen cards. Keep real end stops on both sides of the snapshot.
    const span=4096,offset=stream.scrollTop-(index-origin)*step;
    const previous=origin;
    if(index-origin<3||index-origin>=span-3)origin=Math.max(0,Math.min(index-span/2,ids.length-span));
    track.style.height=(height+(Math.min(span,ids.length-origin)-1)*step)+'px';
    for(const [i,card] of cards){
      if(Math.abs(i-index)>2){clearCard(card);card.node.remove();cards.delete(i)}
      else if(i!==index&&card.node.dataset.active==='true')clearCard(card);
    }
    const first=Math.min(...cards.keys()),leading=[];
    for(let i=Math.max(0,index-2);i<=Math.min(index+2,ids.length-1);i++){
      let card=cards.get(i);
      if(!card){
        const node=make('article','feed-item');
        node.dataset.itemId=ids[i];
        node.style.scrollSnapAlign='center';
        card={node,id:ids[i]};
        cards.set(i,card);
        if(i<first)leading.push(node);else track.append(node);
      }
      card.node.style.top=((i-origin)*step+(height-step)/2)+'px';
      card.node.style.height=step+'px';
      paint(card,i);
    }
    if(leading.length)track.prepend(...leading);
    if(align||previous!==origin)stream.scrollTop=(index-origin)*step+(align?0:offset);
    controls();arm();
    return fill();
  }
  function move(next){
    if(!active()||next<0||next>=ids.length)return;
    index=next;
    return render(true);
  }
  function resize(){if(active()&&height!==stream.clientHeight)render(true)}
  function setVisibility(){
    if(!dialog.open)return;
    if(active()){restartIdle();return render(true)}
    // Both the host and the page can announce a pause. Keep one in-memory
    // checkpoint while releasing every player, including the HTML fallback.
    const card=cards.get(index);
    if(card?.captureVideo)suspendedVideo={id:card.id,...card.captureVideo()};
    nativeVideo?.stopMusic?.();
    remember();cancelIdle();press=null;keyboard=false;
    disarm();pointers.clear();auto=false;controls();clearWindow();
  }
  function open(source,initialId,scope='gallery'){
    if(dialog.open)return;
    ids=uniqueIds(source);
    if(!ids.length)return;
    index=Math.max(0,ids.indexOf(initialId));
    origin=0;fit=prefs.fit||getPreferences().fit;
    auto=false;
    showPreference();
    $('resume-help').textContent=scope==='selected'?'One-time selection · Back returns to your selection. No feed positions change.':
      scope==='temporary'?'Temporary gallery · Back keeps your order here. Continue feed stays unchanged.':
      scope==='fixed'?'Saved feed · Resume remembers this item separately. Continue feed and saved searches keep their positions.':
      scope==='profile'?'Saved search · Each search keeps its own Resume position. Continue feed also follows your last item.':
      scope==='session'?'This session only · Back returns to the gallery.':
      'Gallery · Continue feed returns to this item if it matches your current filters.';
    options.hidden=true;stream.inert=false;
    for(const bar of dialog.querySelectorAll('.feed-bar'))bar.inert=false;
    $('more').setAttribute('aria-expanded','false');
    $('music').hidden=!nativeVideo?.connected;
    repeat=$('repeat').checked=false;
    untilEnd=$('until-end').checked=false;
    cycles=0;$('cycles').value='0';
    stream.replaceChildren(track);
    dialog.showModal();
    keyboard=dragged=false;
    showControls(true);
    onState();
    controls();
    return render(true);
  }
  function close(){
    if(!ids.length)return;
    nativeVideo?.stopMusic?.();
    remember();cancelIdle();press=null;
    disarm();pointers.clear();clearWindow();
    ids=[];auto=false;suspendedVideo=null;
    delete dialog.dataset.active;
    dialog.dataset.auto='false';
    $('title').textContent=$('position').textContent='';
    stream.replaceChildren();
    if(dialog.open)dialog.close();
    onState();
  }
  stream.addEventListener('scroll',()=>{
    if(!active()||!step)return;
    if(height!==stream.clientHeight){resize();return}
    const next=Math.max(0,Math.min(ids.length-1,origin+Math.round(stream.scrollTop/step)));
    if(index===next){arm();return}
    index=next;render();
  },{passive:true});
  dialog.addEventListener('pointerdown',event=>{
    keyboard=false;
    pointers.add(event.pointerId);
    dragged=pointers.size>1;
    press={x:event.clientX,y:event.clientY};
    disarm();cancelIdle();
  });
  dialog.addEventListener('pointermove',event=>{
    if(press&&Math.hypot(event.clientX-press.x,event.clientY-press.y)>10)dragged=true;
  });
  for(const name of ['pointerup','pointercancel','lostpointercapture']){
    dialog.addEventListener(name,event=>{
      if(name==='pointercancel')dragged=true;
      pointers.delete(event.pointerId);
      if(!pointers.size)press=null;
      arm();restartIdle();
    });
  }
  // WebView dispatches a click after a tap, but not after kinetic scrolling.
  // Ignore synthetic clicks after a drag and leave native playback buttons alone.
  stream.addEventListener('click',event=>{
    if(!active()||dragged||event.target.closest('button,select,input')||event.defaultPrevented)return;
    const clip=event.target.closest('video');
    if(clip?.controls&&event.clientY>=clip.getBoundingClientRect().bottom-72)return;
    event.preventDefault();
    showControls(dialog.dataset.controls==='hidden');
  });
  dialog.addEventListener('keydown',event=>{
    keyboard=true;
    showControls(true);
    if(!options.hidden||event.target.closest('select,input,video')||event.defaultPrevented)return;
    if(event.key==='ArrowDown'||event.key==='ArrowUp'){
      event.preventDefault();move(index+(event.key==='ArrowDown'?1:-1));
    }
  });
  dialog.addEventListener('cancel',event=>{event.preventDefault();back()});
  dialog.onclose=()=>{if(!dialog.open)close()};
  document.addEventListener('visibilitychange',setVisibility);
  win?.addEventListener('pagehide',()=>{pageVisible=false;setVisibility()});
  win?.addEventListener('pageshow',()=>{pageVisible=true;setVisibility()});
  win?.addEventListener('resize',resize);
  if(win?.ResizeObserver)new win.ResizeObserver(resize).observe(stream);
  $('close').onclick=close;
  $('keep-visible').onchange=()=>{
    pinned=$('keep-visible').checked;
    try{storage.setItem(pinKey,String(pinned));temporary=false}catch{temporary=true}
    showPreference();
    showControls(true);
  };
  $('more').onclick=()=>panel(options.hidden);
  $('done').onclick=()=>panel(false);
  $('repeat').onchange=()=>{repeat=$('repeat').checked;controls();arm()};
  $('until-end').onchange=()=>{untilEnd=$('until-end').checked;arm()};
  $('cycles').onchange=()=>{cycles=Number($('cycles').value);arm()};
  $('prev').onclick=()=>{const result=move(index-1);panel(false);return result};
  $('next').onclick=()=>{const result=move(index+1);panel(false);return result};
  $('auto').onclick=()=>{auto=!auto;controls();arm()};
  $('interval').onchange=event=>{
    prefs=feedSettings({...prefs,seconds:Number(event.target.value)});save();controls();arm();showControls(true);
  };
  $('snap').onclick=()=>{prefs.snap=!prefs.snap;save();controls();render(true)};
  $('fit').onclick=()=>{prefs.fit=fit=fit==='cover'?'contain':'cover';save();controls();arm()};
  $('shuffle').onclick=()=>{
    if(ids.length<2)return;
    ids=shuffleIds(ids,random,ids[index]);index=0;origin=0;clearWindow();return render(true);
  };
  return {
    open,close,get opened(){return dialog.open},
    back,
    setActive(value){if(foreground===!!value)return;foreground=!!value;return setVisibility()}
  };
}
