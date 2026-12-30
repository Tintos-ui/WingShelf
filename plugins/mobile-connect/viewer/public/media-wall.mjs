import {uniqueIds,shuffleIds} from './gallery-order.mjs';
import {imageExts,videoExts,mediaAsset} from './navigation.mjs';
import {applyVideoPreferences} from './preferences.mjs';
import {makeFullscreen} from './fullscreen.mjs';

export function comparisonReady(rows,images){
  return rows.length===2&&rows[0].id!==rows[1].id&&rows.every(({ext},i)=>{
    const image=images[i];
    return Boolean(['jpg','jpeg','png'].includes(ext)&&image?.dataset.original==='true'&&
      image.complete&&image.naturalWidth>0&&image.naturalHeight>0);
  });
}
export function splitPercent(value){
  const n=Number(value);
  return Number.isFinite(n)?Math.max(0,Math.min(100,n)):50;
}

const sampleEdge=160;
export function sampleSize(w,h){
  const scale=Math.min(1,sampleEdge/Math.max(w,h));
  return [w,h].map(n=>Math.max(1,Math.round(n*scale)));
}
export function toneSample(rgba){
  if(rgba.length%4||rgba.length>sampleEdge*sampleEdge*4)throw new RangeError('Invalid sample size');
  const bins=Array(32).fill(0);
  let total=0,weighted=0;
  for(let i=0;i<rgba.length;i+=4){
    const y=Math.round(.2126*rgba[i]+.7152*rgba[i+1]+.0722*rgba[i+2]);
    const alpha=rgba[i+3];
    bins[y>>3]+=alpha;total+=alpha;weighted+=y*alpha;
  }
  return total?{bins:bins.map(v=>v/total),mean:Math.round(weighted/total)}:null;
}

export const wallLimit=8;
// Immediate applies on entry; a deliberate tap still allows interaction.
export function wallControlDelay(value){return value==='always'?null:({'0':2000,'2':2000,'4':4000,'8':8000}[value]??2000)}

const key='eagle-mobile-viewer.wall.v1';
export function normalizeWallSettings(raw={}){
  return {
    count:Number.isInteger(raw?.count)&&raw.count>=2&&raw.count<=wallLimit?raw.count:4,
    columns:['auto','1','2','3','4'].includes(raw?.columns)?raw.columns:'auto',
    fit:['contain','cover'].includes(raw?.fit)?raw.fit:null
  };
}
function randomOrder(ids,random){
  const result=[...ids];
  for(let i=result.length-1;i>0;i--){const j=Math.floor(random()*(i+1));[result[i],result[j]]=[result[j],result[i]]}
  return result;
}
// Sample without replacement, prioritizing fresh media when there are more
// candidates. If everything already fits on the wall, reshuffle the tiles.
export function wallShuffle(pool,count,previous=[],random=Math.random){
  const all=uniqueIds(pool),n=Math.max(0,Math.min(wallLimit,Math.floor(count)||0,all.length));
  const old=new Set(previous),fresh=all.filter(id=>!old.has(id)),used=all.filter(id=>old.has(id));
  if(fresh.length===0)return shuffleIds(all,random,previous[0]).slice(0,n);
  return randomOrder([...randomOrder(fresh,random).slice(0,n),...randomOrder(used,random).slice(0,Math.max(0,n-fresh.length))],random);
}
export function resizeWall(pool,current,count,random=Math.random){
  const all=uniqueIds(pool),available=new Set(all),n=Math.max(0,Math.min(wallLimit,Math.floor(count)||0,all.length));
  const kept=uniqueIds(current).filter(id=>available.has(id)).slice(0,n),chosen=new Set(kept);
  return [...kept,...randomOrder(all.filter(id=>!chosen.has(id)),random).slice(0,n-kept.length)];
}
export function replaceWallTile(pool,current,id,random=Math.random){
  const selected=new Set(current),choices=uniqueIds(pool).filter(x=>!selected.has(x));
  if(!choices.length||!selected.has(id))return [...current];
  const next=choices[Math.floor(random()*choices.length)];
  return current.map(x=>x===id?next:x);
}

// A wall owns its own immutable-at-open filter snapshot, media nodes and UI.
// It never changes the library/gallery order and releases media on close.
export function createMediaWall({document,storage,fetchRows,getPreferences,isLocal=()=>false,random=Math.random,onState=()=>{}}){
  const $=id=>document.getElementById(id);
  const dialog=$('wall-dialog'),stage=$('wall-stage'),grid=$('wall-grid'),toolbar=$('wall-toolbar');
  let prefs;try{prefs=normalizeWallSettings(JSON.parse(storage.getItem(key)||'{}'))}catch{prefs=normalizeWallSettings()}
  let pool=[],rows=[],revision=0,busy=false,focus=false,sessionActive=false,fit='contain',focusTimer=0,noticeTimer=0;
  const make=(tag,cls,text)=>{const n=document.createElement(tag);if(cls)n.className=cls;if(text!==undefined)n.textContent=text;return n};
  const save=()=>{try{storage.setItem(key,JSON.stringify(prefs))}catch{}};
  const ids=()=>rows.map(row=>row.id);
  function message(text='',timeout=0){
    clearTimeout(noticeTimer);$('wall-status').textContent=text;$('wall-status').hidden=!text;
    if(text&&timeout)noticeTimer=setTimeout(()=>message(),timeout);
  }
  function hideControls(){clearTimeout(focusTimer);stage.classList.remove('wall-ui')}
  function reveal(){
    clearTimeout(focusTimer);stage.classList.add('wall-ui');
    const delay=wallControlDelay(getPreferences().wallControls);
    if(focus&&!busy&&!comparing&&delay!==null)focusTimer=setTimeout(()=>{
      // Keep native select popups and keyboard controls usable.
      if(document.activeElement?.tagName==='SELECT'&&toolbar.contains(document.activeElement))return;
      hideControls();
    },delay);
  }
  function setFocus(value){
    focus=!!value;dialog.classList.toggle('wall-focus',focus);
    $('wall-fullscreen').textContent=focus?'↙':'⛶';
    $('wall-fullscreen').title=focus?'Exit fullscreen':'Fullscreen';
    $('wall-fullscreen').setAttribute('aria-label',$('wall-fullscreen').title);
    $('wall-fullscreen').setAttribute('aria-pressed',String(focus));if(focus&&!comparing&&getPreferences().wallControls==='0')hideControls();else reveal();
  }
  const fullscreen=makeFullscreen({document,stage,setFocus,isOpen:()=>dialog.open});
  const compare=$('wall-compare'),slider=$('wall-slider');
  let comparing=false;
  const tones=$('wall-tones'),charts=$('wall-charts');
  function clearCharts(){
    charts.hidden=true;
    charts.replaceChildren();
    tones.setAttribute('aria-expanded','false');
  }
  function sample(card){
    const image=card.querySelector('img'),canvas=make('canvas');
    try{
      const [w,h]=sampleSize(image.naturalWidth,image.naturalHeight);
      canvas.width=w;canvas.height=h;
      const ctx=canvas.getContext('2d');
      ctx.drawImage(image,0,0,w,h);
      return toneSample(ctx.getImageData(0,0,w,h).data);
    }catch{return null}
    finally{canvas.width=canvas.height=0}
  }
  tones.onclick=()=>{
    if(!comparing)return;
    if(!charts.hidden){clearCharts();return}
    const samples=[...grid.children].map(sample);
    const peak=Math.max(...samples.flatMap(t=>t?.bins||[]));
    samples.forEach((result,i)=>{
      const label=i?'Right':'Left';
      const panel=make('div','tone-panel');
      panel.append(make('span','',label+(result?' · brightness ≈ '+result.mean+'/255':' · no sample')));
      if(result){
        const bars=make('div','tone-bars');
        bars.setAttribute('aria-hidden','true');
        for(const part of result.bins){
          const bar=make('i');
          bar.style.height=100*part/peak+'%';
          bars.append(bar);
        }
        panel.append(bars);
      }
      charts.append(panel);
    });
    charts.hidden=false;
    tones.setAttribute('aria-expanded','true');
  };
  function position(){
    const amount=splitPercent(slider.value);
    grid.style.setProperty('--divider',amount+'%');
    slider.setAttribute('aria-valuetext',amount+'% left, '+(100-amount)+'% right');
  }
  function setCompare(on){
    comparing=on;
    tones.hidden=!on;
    if(!on)clearCharts();
    stage.classList.toggle('wall-comparing',on);
    compare.textContent=on?'Grid':'Compare';
    compare.setAttribute('aria-pressed',String(on));
    $('wall-split').hidden=!on;
    $('wall-left').textContent=on?'Left · '+(rows[0].name||'Untitled'):'';
    $('wall-right').textContent=on?'Right · '+(rows[1].name||'Untitled'):'';
    if(on){slider.value='50';position();slider.focus()}
    else if(!compare.hidden&&dialog.open)compare.focus();
    reveal();
  }
  function refreshComparison(){
    const ready=!busy&&rows.length===2&&comparisonReady(rows,[...grid.children].map(card=>card.querySelector('img')));
    compare.hidden=!ready;
    if(!ready&&comparing)setCompare(false);
  }
  slider.oninput=position;
  compare.onclick=()=>{refreshComparison();if(!compare.hidden)setCompare(!comparing)};
  function dispose(card){
    for(const video of card.querySelectorAll('video')){video.onerror=null;video.pause();video.removeAttribute('src');video.load()}
    for(const img of card.querySelectorAll('img')){img.onload=img.onerror=null;img.removeAttribute('src')}
    card.remove();
  }
  function makeCard(row){
    const card=make('article','wall-tile');card.dataset.wallId=row.id;
    const surface=make('div','wall-surface');
    const fail=()=>surface.replaceChildren(make('div','wall-fallback','Playback unavailable'));
    function image(original){
      const img=make('img');img.alt=row.name||'';img.draggable=false;img.decoding='async';
      img.dataset.original=String(original);
      img.onload=refreshComparison;
      img.onerror=()=>{if(img.parentNode!==surface)return;img.dataset.original='false';refreshComparison();if(original){img.onerror=fail;img.src=mediaAsset(row,'poster')}else fail()};
      surface.replaceChildren(img);img.src=mediaAsset(row,original?'media':'poster');
    }
    if(videoExts.has(row.ext)){
      const video=make('video');applyVideoPreferences(video,{...getPreferences(),videoAutoplay:getPreferences().galleryVideo==='visible'||getPreferences().galleryVideo==='offline'&&isLocal(row.id)||getPreferences().videoAutoplay,videoLoop:getPreferences().galleryVideoLoop||getPreferences().videoLoop,videoMuted:true});
      // Multiple videos may autoplay, but never start multiple soundtracks.
      video.setAttribute('aria-label',row.name||'Video');video.onerror=()=>{if(video.parentNode===surface){video.onerror=null;video.pause();video.removeAttribute('src');video.load();image(false)}};
      video.poster=mediaAsset(row,'poster');surface.append(video);video.src=mediaAsset(row,'media');
    }else image(imageExts.has(row.ext)); // native GIF playback, including in fullscreen
    const tools=make('div','wall-tile-tools');
    const replace=make('button','wall-replace','↻'),remove=make('button','wall-remove','×');
    replace.type=remove.type='button';
    replace.title='Replace with random item';remove.title='Remove from media wall';
    replace.setAttribute('aria-label','Replace '+(row.name||'media item')+' with random item');
    remove.setAttribute('aria-label','Remove '+(row.name||'media item')+' from media wall');
    replace.onclick=()=>{if(!busy){reveal();change(replaceWallTile(pool,ids(),row.id,random))}};
    remove.onclick=()=>{if(!busy&&rows.length>1){rows=rows.filter(x=>x.id!==row.id);render();message();reveal()}};
    tools.append(replace,remove);
    const label=make('span','wall-name',row.name||'Untitled');label.title=row.name||'';
    card.append(surface,tools,label);return card;
  }
  function updateControls(){
    refreshComparison();
    const count=rows.length;
    $('wall-count').value=String(count||Math.min(prefs.count,pool.length)||1);
    for(const option of $('wall-count').querySelectorAll('option')){
      option.disabled=Number(option.value)>pool.length;
    }
    $('wall-columns').value=prefs.columns;
    $('wall-count').disabled=busy||pool.length<2;
    $('wall-shuffle').disabled=busy||!pool.length||count===1&&pool.length===1;
    $('wall-summary').textContent=count+' of '+pool.length.toLocaleString('en-US')+' items';
    grid.dataset.count=String(count);grid.dataset.columns=prefs.columns;
    stage.classList.toggle('wall-cover',fit==='cover');
    $('wall-fit').textContent=fit==='cover'?'Fill':'Fit';
    $('wall-fit').setAttribute('aria-pressed',String(fit==='cover'));
    $('wall-fit').title=fit==='cover'?'Switch to fit':'Switch to fill';
    for(const node of grid.children){
      node.querySelector('.wall-replace').disabled=busy||pool.length<=count;
      node.querySelector('.wall-remove').disabled=busy||count<=1;
    }
  }
  function render(){
    const old=new Map([...grid.children].map(node=>[node.dataset.wallId,node])),fragment=document.createDocumentFragment();
    for(const row of rows){fragment.append(old.get(row.id)||makeCard(row));old.delete(row.id)}
    for(const node of old.values())dispose(node);
    grid.append(fragment);updateControls();
  }
  async function change(next,initialNotice=''){
    if(busy||!dialog.open)return;
    const previous=ids(),requested=uniqueIds(next).slice(0,wallLimit);
    if(requested.length===previous.length&&requested.every((id,i)=>id===previous[i])){updateControls();return}
    const r=++revision;busy=true;updateControls();reveal();message('Loading media …');
    try{
      const cached=new Map(rows.map(row=>[row.id,row]));
      const missing=requested.filter(id=>!cached.has(id));
      if(missing.length)for(const row of await fetchRows(missing))if(missing.includes(row.id))cached.set(row.id,row);
      if(r!==revision||!dialog.open)return;
      const unavailable=requested.filter(id=>!cached.has(id)),excluded=new Set(unavailable);
      pool=pool.filter(id=>!excluded.has(id));
      rows=requested.map(id=>cached.get(id)).filter(Boolean);
      render();
      if(!rows.length)message('No available media found.');
      else if(unavailable.length)message(unavailable.length+' media items no longer available.',4500);
      else message(initialNotice,initialNotice?6500:0);
    }catch(e){if(r===revision&&dialog.open)message(e.message||'Could not load media.')}
    finally{if(r===revision&&dialog.open){busy=false;updateControls();reveal()}}
  }
  async function open(source,selection=null){
    if(dialog.open)return;
    pool=uniqueIds(source);if(!pool.length)return;
    rows=[];busy=false;fit=prefs.fit||getPreferences().fit;
    const available=new Set(pool),selected=selection?uniqueIds(selection).filter(id=>available.has(id)):null;
    const next=selected?selected.slice(0,wallLimit):wallShuffle(pool,prefs.count,[],random);
    dialog.showModal();sessionActive=true;onState();$('app').classList.add('wall-open');setFocus(false);updateControls();
    await change(next,selected?.length>wallLimit?'Showing the first 8 selected items. Shuffle uses the current gallery.':'');
  }
  function cleanup(){
    if(comparing)setCompare(false);
    sessionActive=false;revision++;busy=false;fullscreen.leave();clearTimeout(focusTimer);clearTimeout(noticeTimer);
    for(const node of [...grid.children])dispose(node);
    rows=[];pool=[];grid.replaceChildren();message();$('app').classList.remove('wall-open');
  }
  function close(){if(dialog.open){cleanup();dialog.close();onState()}}
  // Escape/native Back leaves fullscreen before closing the wall.
  dialog.addEventListener('cancel',e=>{e.preventDefault();if(comparing)setCompare(false);else if(focus)fullscreen.leave();else close()});
  dialog.onclose=()=>{if(!dialog.open&&sessionActive){cleanup();onState()}};
  document.addEventListener('fullscreenchange',()=>fullscreen.change());
  stage.addEventListener('click',e=>{
    if(comparing||!focus||e.target.closest?.('button,select,label'))return;
    if(e.target.closest?.('video')){reveal();return}
    if(stage.classList.contains('wall-ui'))hideControls();else reveal();
  });
  toolbar.addEventListener('pointerdown',reveal);
  toolbar.addEventListener('focusin',reveal);
  toolbar.addEventListener('focusout',reveal);
  $('wall-close').onclick=close;
  $('wall-fullscreen').onclick=()=>focus?fullscreen.leave():fullscreen.enter();
  $('wall-fit').onclick=()=>{
    fit=fit==='contain'?'cover':'contain';prefs.fit=fit;save();updateControls();reveal();
  };
  $('wall-columns').onchange=e=>{prefs=normalizeWallSettings({...prefs,columns:e.target.value});save();updateControls();reveal()};
  $('wall-count').onchange=e=>{
    const count=Number(e.target.value);
    if(busy||!Number.isInteger(count)||count<1||count>wallLimit){updateControls();return}
    if(count>=2){prefs.count=count;save()}
    reveal();change(resizeWall(pool,ids(),count,random));
  };
  $('wall-shuffle').onclick=()=>{if(!busy){reveal();change(wallShuffle(pool,rows.length||prefs.count,ids(),random))}};
  return {open,close,back(){if(!dialog.open)return false;if(comparing){setCompare(false);return true}if(focus){fullscreen.leave();return true}close();return true},get opened(){return dialog.open}};
}
