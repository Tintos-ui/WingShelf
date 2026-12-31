import {imageExts, videoExts} from './navigation.mjs';
import {tagKey} from './search.mjs';

const validId = id => typeof id === 'string' && /^[a-zA-Z0-9_-]{1,100}$/.test(id);
const present = value => typeof value === 'string' ? Boolean(value.trim()) : null;
const list = value => Array.isArray(value) && value.every(v => typeof v === 'string') ? value : null;
import {sourceHost} from './search.mjs';
export {sourceHost};
function unavailable() { throw Error('Catalog unavailable. Refresh the library and try again.'); }

// One compact response keeps all comparisons within the same catalog. Neither
// descriptions nor links, titles, local paths or media are sent for analysis.
export function insightsProjection(items, folders, {local=false}={}) {
  const data = {folders:[], rows:[]};
  const exact = new Map(), possible = new Map();
  data.uncompared=[];
  // Reject the whole analysis instead of reporting totals for a truncated set.
  let remaining = 16 * 1024 * 1024;
  function add(target, value) {
    remaining -= JSON.stringify(value).length + 1;
    if (remaining < 0) throw Object.assign(Error('Catalog too large for on-device analysis.'), {status:413});
    target.push(value);
  }
  for (const {id, name, parentId} of folders) add(data.folders, {id,name,parentId:parentId || null});
  for (const row of items) {
    if (row.isDeleted) continue;
    add(data.rows, {id:row.id, ext:row.ext, tags:list(row.tags), folders:list(row.folders),
      ...(local&&Number.isSafeInteger(row.importedAt)&&row.importedAt>0?{importedAt:row.importedAt}:{}),
      hasSource:present(row.url), hasDescription:present(row.annotation)});
    // Original revisions on an Eagle download are not content hashes.
    // A real local SHA-256 can establish equality. Other views may only
    // suggest files with the same nonzero size, extension and dimensions.
    const digest = local && typeof row.sha256==='string' && /^[a-f0-9]{64}$/.test(row.sha256);
    if (!digest && !(typeof row.ext==='string' && row.ext &&
      [row.size,row.width,row.height].every(n=>Number.isSafeInteger(n)&&n>0))) {
      add(data.uncompared,row.id);
      continue;
    }
    const index = digest ? exact : possible;
    const key = digest ? row.sha256 : [row.ext.toLowerCase(),row.size,row.width,row.height].join(':');
    let ids = index.get(key);
    if (!ids) index.set(key,ids=[]);
    ids.push(row.id);
  }
  data.duplicates=[];
  // Return the reviewed IDs only. Do not expose hashes or media details.
  for (const index of [exact,possible]) for (const ids of index.values()) {
    if (ids.length>1) add(data.duplicates,{exact:index===exact,ids});
  }
  return data;
}

const stat = (key, label) => ({key,label,count:0,ids:[]});
function include(group, id) {
  if (group.count !== null) group.count = group.ids.push(id);
}
function unknown(group) {
  group.count = null;
  group.ids = [];
}
function missing(group, flag, id) {
  if (flag === false) include(group, id);
  else if (flag !== true) unknown(group);
}
function group(map, key, label, id) {
  if (!map.has(key)) map.set(key, stat(key,label));
  include(map.get(key), id);
}
function sorted(map) {
  const compare = new Intl.Collator('en',{numeric:true}).compare;
  return [...map.values()].sort((a,b) => (b.count ?? -1) - (a.count ?? -1) ||
    compare(a.label,b.label) || compare(a.key,b.key));
}
function folderGroups(folders) {
  const source = new Map(), result = new Map();
  let labelBudget = 2 * 1024 * 1024;
  for (const f of folders) {
    if (!validId(f?.id) || source.has(f.id)) unavailable();
    source.set(f.id,f);
  }
  function visit(id, depth) {
    if (result.has(id)) return result.get(id);
    const f = source.get(id);
    if (!f || depth > 256) unavailable();
    const prefix = f.parentId ? visit(f.parentId, depth + 1).label + ' / ' : '';
    const label = prefix + (typeof f.name === 'string' && f.name || 'Untitled folder');
    // Paths can expand quadratically when a tree degenerates into a chain.
    if (label.length > 4096 || (labelBudget -= label.length) < 0) unavailable();
    const entry = stat(id,label);
    result.set(id,entry);
    return entry;
  }
  for (const id of source.keys()) visit(id,0);
  return result;
}
function check(signal) {
  if (signal?.aborted) throw signal.reason || new DOMException('Analysis cancelled.', 'AbortError');
}

// The active source is the authorized desktop catalog, a downloaded snapshot
// or one on-device library. Caller-provided journal overlays never add rows.
export async function loadInsights({api, hidden = new Set(), edits = {}, signal, knownTags}) {
  check(signal);
  const data = await api('/api/insights', {signal});
  check(signal);
  if (!Array.isArray(data?.rows) || !Array.isArray(data.folders)) unavailable();
  const types = [stat('image','Images'),stat('gif','GIFs'),stat('video','Videos'),stat('other','Other')];
  const formats = new Map(), tags = new Map(), folders = folderGroups(data.folders);
  const imports=[];
  const sources=typeof data.sourceHostFor==='function'?new Map():null;
  let complete=true;
  const untagged = stat('untagged','Without tags'), uncategorized = stat('uncategorized','Without a folder');
  const description = stat('description','Missing description'), source = stat('source','Missing source link');
  const seen = new Set();
  let total = 0;
  for (const row of data.rows) {
    if (!validId(row?.id) || seen.has(row.id)) unavailable();
    const id = row.id;
    seen.add(id);
    if (seen.size % 1024 === 0) {
      // Allow WebView to paint and process Back on large catalogs.
      await new Promise(resolve => setTimeout(resolve,0));
      check(signal);
    }
    if (hidden.has(id)) continue;
    total++;
    if(Number.isSafeInteger(row.importedAt)&&row.importedAt>0)imports.push(row);
    const entry = edits instanceof Map ? edits.get(id) : edits?.[id];
    const patch = entry?.patch || {};
    const ext = typeof row.ext === 'string' ? row.ext.trim().toLowerCase() : '';
    include(types[ext === 'gif' ? 1 : imageExts.has(ext) ? 0 : videoExts.has(ext) ? 2 : 3],id);
    group(formats,ext || '(unknown)',ext ? ext.toUpperCase() : 'Unknown format',id);
    const keywords = list('tags' in patch ? patch.tags : row.tags);
    const assigned = list('folders' in patch ? patch.folders : row.folders);
    missing(untagged,keywords && keywords.length > 0,id);
    missing(uncategorized,assigned && assigned.length > 0,id);
    missing(description,'annotation' in patch ? present(patch.annotation) : row.hasDescription,id);
    if(sources&&complete){
      const host='url' in patch?sourceHost(patch.url):data.sourceHostFor(id);
      if(host){
        if(sources.size>=4096&&!sources.has(host)){sources.clear();complete=false}
        else group(sources,host,host,id);
      }
    }
    missing(source,'url' in patch ? present(patch.url) : row.hasSource,id);
    // Match the gallery's case-insensitive search while preserving the first
    // observed spelling. An item containing two variants still counts once.
    if (keywords) {
      const keys = new Set();
      for (const name of keywords) {
        const key = tagKey(name);
        if (!keys.has(key)) group(tags,key,name,id);
        keys.add(key);
      }
    }
    // Count direct assignments only. Never label an invisible folder.
    if (assigned) for (const key of new Set(assigned)) if (folders.has(key)) include(folders.get(key),id);
  }
  if (untagged.count === null) for (const item of tags.values()) unknown(item);
  if (uncategorized.count === null) for (const item of folders.values()) unknown(item);
  const duplicates=[], reported=new Set();
  if (Array.isArray(data.duplicates)) for (const match of data.duplicates) {
    if (!Array.isArray(match?.ids)) unavailable();
    const ids=[];
    for (const id of match.ids) {
      if (!seen.has(id)||reported.has(id)) unavailable();
      reported.add(id);
      if (!hidden.has(id)) ids.push(id);
    }
    if (ids.length<2) continue;
    const key='duplicates-'+(duplicates.length+1);
    const label=(match.exact===true?'Identical files':'Possible match')+' · '+(duplicates.length+1);
    duplicates.push({key,label,ids,count:ids.length});
  }
  const parents=new Set(data.folders.map(f=>f.parentId).filter(Boolean));
  const empty=uncategorized.count===null?null:sorted(folders).filter(f=>!f.count&&!parents.has(f.key));
  const declared=list(data.knownTags)||list(knownTags);
  const unused=declared&&untagged.count!==null?new Map():null;
  if (unused) for (const name of declared) {
    const key=tagKey(name);
    if(name.trim()&&!tags.has(key)) unused.set(key,stat(key,name));
  }
  let compared=null;
  if(Array.isArray(data.uncompared)){
    compared=total;
    for(const id of data.uncompared){
      if(!seen.has(id)||reported.has(id))unavailable();
      reported.add(id);
      if(!hidden.has(id))compared--;
    }
  }
  const suggestions=[untagged,uncategorized,description,source];
  if(imports.length){
    const inbox=stat('inbox','Import inbox · latest 50');
    for(const row of imports.sort((a,b)=>b.importedAt-a.importedAt).slice(0,50))include(inbox,row.id);
    suggestions.unshift(inbox);
    if(untagged.count!==null&&uncategorized.count!==null){
      const unsorted=stat('unorganized','Missing tags or folder');
      for(const id of new Set([...untagged.ids,...uncategorized.ids]))include(unsorted,id);
      suggestions.splice(1,0,unsorted);
    }
  }
  return {total, types, sources:sources&&complete?sorted(sources):null, sourceLimit:!complete, formats:sorted(formats), tags:sorted(tags), folders:sorted(folders),
    duplicates,compared,empty,unused:unused?sorted(unused):null,
    suggestions};
}

// Visual review is an explicit, bounded operation on one authorized snapshot.
// Keep only coarse descriptors in memory, never persist pixels or fingerprints.
export const scanLimit = 120;
export function previewRange([images,gifs],offset) {
  const ids=images.ids.slice(offset,offset+scanLimit);
  const start=Math.max(0,offset-images.ids.length);
  ids.push(...gifs.ids.slice(start,start+scanLimit-ids.length));
  return ids;
}
function colorName(r,g,b) {
  const high=Math.max(r,g,b),low=Math.min(r,g,b),range=high-low;
  if(high<37)return 'Black';
  if(range<22||range/high<0.16)return low>210?'White':'Gray';
  const hue=((high===r?(g-b)/range:high===g?(b-r)/range+2:(r-g)/range+4)*60+360)%360;
  return hue<16?'Red':hue<45?'Orange':hue<70?'Yellow':hue<158?'Green':
    hue<195?'Cyan':hue<255?'Blue':hue<290?'Purple':hue<344?'Pink':'Red';
}
function descriptor(pixels) {
  if(pixels?.length!==9*9*4)return null;
  const bins=new Map(),light=[];
  let visible=0;
  for(let i=0;i<pixels.length;i+=4){
    const r=pixels[i],g=pixels[i+1],b=pixels[i+2],alpha=pixels[i+3];
    light.push((0.299*r+0.587*g+0.114*b)*alpha/255);
    if(alpha<128)continue;
    const color=colorName(r,g,b);
    bins.set(color,(bins.get(color)||0)+1);
    visible++;
  }
  if(!visible)return null;
  const color=[...bins].sort((a,b)=>b[1]-a[1])[0][0];
  // Horizontal and vertical difference hash. Flat or nearly transparent
  // posters remain searchable by color but are weak similarity evidence.
  const bits=[];
  let edges=0;
  for(let y=0;y<8;y++)for(let x=0;x<8;x++){
    const pos=9*y+x;
    for(const delta of [1,9]){
      const difference=light[pos]-light[pos+delta];
      if(Math.abs(difference)>=8)edges++;
      bits.push(difference>0);
    }
  }
  return {color,light,bits:edges>=8&&visible>=16?bits:null};
}
function resembles(left,right) {
  if(left.color!==right.color)return false;
  let distance=0;
  for(let i=0;i<left.bits.length;i++)
    if(left.bits[i]!==right.bits[i]&&++distance>8)return false;
  return true;
}
export async function scanPreviews(ids,read,signal,progress=()=>{}) {
  const seen=new Set(),colors=new Map(),anchors=[];
  let checked=0;
  check(signal);
  for(const id of ids){
    if(seen.size===scanLimit)break;
    if(!validId(id)||seen.has(id))continue;
    seen.add(id);
    check(signal);
    let pixels;
    try{pixels=await read(id,signal);}catch{/* Unavailable or unsupported local poster. */}
    check(signal);
    const sample=descriptor(pixels);
    if(sample){
      checked++;
      group(colors,sample.color,sample.color,id);
      if(sample.bits){
        const match=anchors.find(row=>resembles(row.sample,sample));
        if(match)match.ids.push(id);
        else anchors.push({sample,ids:[id]});
      }
    }
    progress(seen.size);
  }
  check(signal);
  const similar=anchors.filter(row=>row.ids.length>1).map(({sample,ids},index)=>({
    key:'similar-'+index,label:sample.color+' · Similar set '+(index+1),ids,count:ids.length
  }));
  return {checked,attempted:seen.size,colors:sorted(colors),similar};
}

// Derive both sides from the already authorized, Trash-filtered catalog.
// Device-only IDs can never introduce extra rows or inflate a count.
export function offlineCoverage(data,state,offline){
  if(offline||state.standalone||!state.ready||!state.online||state.syncing||
     state.offlineIndexReady!==true||!Array.isArray(state.ids))return null;
  const indexed=new Set(state.ids);
  if(indexed.size!==state.ids.length||!state.ids.every(validId))return null;
  const saved=stat('downloaded','In offline index'),missing=stat('missing','Not downloaded');
  const byType=data.types.map(group=>{
    const subset=stat('missing-'+group.key,group.label+' · Not downloaded');
    for(const id of group.ids){
      if(indexed.has(id))include(saved,id);
      else{include(missing,id);include(subset,id)}
    }
    return subset;
  });
  if(saved.count+missing.count!==data.total)return null;
  return {saved,missing,byType};
}

// Compare spatial contrast, independent of overall exposure. Color alone
// cannot qualify an item. Keep the existing within-range grouping separate.
function pattern(pixels){
  const sample=descriptor(pixels);
  if(!sample?.bits)return null;
  const mean=sample.light.reduce((sum,n)=>sum+n,0)/sample.light.length;
  const centered=sample.light.map(n=>n-mean);
  const scale=Math.hypot(...centered);
  if(scale<45)return null;
  return {color:sample.color,values:centered.map(n=>n/scale)};
}

export async function referenceSearch(reference,ids,read,signal){
  check(signal);
  if(!validId(reference)||!ids.includes(reference))throw Error('Select an available local image or GIF.');
  const queue=[...new Set(ids.filter(id=>id!==reference&&validId(id)))];
  if(!queue.length)throw Error('No other local images or GIFs to compare.');
  async function sample(id){
    check(signal);
    let pixels;
    try{pixels=await read(id,signal)}catch{/* Missing or unsupported preview. */}
    check(signal);
    return pattern(pixels);
  }
  const anchor=await sample(reference);
  if(!anchor)throw Error('Preview unavailable or too little detail. Try a different image.');
  const best=[];
  let checked=0,unavailable=0,matches=0,running=false;
  return {async next(progress=()=>{}){
    if(running)throw Error('Search in progress.');
    running=true;
    try{
      check(signal);
      const end=Math.min(queue.length,checked+2*scanLimit);
      while(checked<end){
        const id=queue[checked],other=await sample(id);
        checked++;
        if(!other)unavailable++;
        else if(other.color===anchor.color){
          const score=anchor.values.reduce((sum,v,i)=>sum+v*other.values[i],0);
          if(score>=0.94){
            matches++;
            best.push({id,score});
            best.sort((a,b)=>b.score-a.score);
            if(best.length>99)best.pop();
          }
        }
        if(checked%12===0||checked===end)progress(checked,queue.length);
        if(checked%24===0)await new Promise(resolve=>setTimeout(resolve,0));
      }
      check(signal);
      return {ids:[reference,...best.map(row=>row.id)],checked,total:queue.length,unavailable,matches};
    }finally{running=false}
  }};
}

// Sample equal time intervals, including the last hold. Try every circular
// phase but require a contiguous run and more than one detailed pattern.
export function sampleIndices(delays,count=8){
  if(!delays.length||delays.some(d=>!Number.isFinite(d)||d<=0)||!Number.isInteger(count)||count<1||count>8)
    throw Error('Invalid animation timing.');
  const total=delays.reduce((sum,d)=>sum+d,0);
  let i=0,end=delays[0];
  return Array.from({length:count},(_,n)=>{
    while(i<delays.length-1&&end<=(n+0.5)*total/count)end+=delays[++i];
    return i;
  });
}
export function motionScore(left,right){
  const n=left.length;
  if(n<3||n>8||n!==right.length)return null;
  const a=left.map(pattern),b=right.map(pattern);
  const dot=(u,v)=>u.values.reduce((sum,x,i)=>sum+x*v.values[i],0);
  let best=null;
  for(let shift=0;shift<n;shift++){
    let run=0;
    for(let k=0;k<n*2-1;k++){
      const i=k%n,j=(i+shift)%n,x=a[i],y=b[j];
      if(!x||!y||x.color!==y.color||dot(x,y)<.94){run=0;continue}
      run=Math.min(n,run+1);
      if(run<3||run<=(best?.matches??0))continue;
      for(let d=1;d<run;d++){
        if(dot(x,a[(i-d+n)%n])<.96&&dot(y,b[(j-d+n)%n])<.96){
          best={matches:run,phase:shift};break;
        }
      }
    }
  }
  return best;
}

export async function animationSearch(reference,ids,read,signal){
  check(signal);
  if(!validId(reference)||!ids.includes(reference))throw Error('Choose a local GIF or animated WebP.');
  const queue=[...new Set(ids.filter(id=>id!==reference&&validId(id)))];
  if(!queue.length)throw Error('No other GIF or WebP candidates in this library.');
  const anchor=await read(reference,signal);
  check(signal);
  if(!anchor||!motionScore(anchor,anchor))throw Error('Need several distinct, detailed frames. Try another animation.');
  const best=[];
  let checked=0,unavailable=0,matches=0,busy=false;
  return {async next(progress=()=>{}){
    if(busy)throw Error('Search in progress.');
    busy=true;
    try{
      check(signal);
      const end=Math.min(checked+12,queue.length);
      while(checked<end){
        const id=queue[checked];
        let frames;
        try{frames=await read(id,signal)}catch{/* Missing, unsupported or oversized. */}
        check(signal);
        const score=frames&&motionScore(anchor,frames);
        if(!frames)unavailable++;
        if(score){
          matches++;
          best.push({id,score:score.matches});
          best.sort((a,b)=>b.score-a.score);
          if(best.length>99)best.pop();
        }
        progress(++checked,queue.length);
        await new Promise(resolve=>setTimeout(resolve,0));
        check(signal);
      }
      return {checked,unavailable,matches,total:queue.length,ids:[reference,...best.map(x=>x.id)],
        evidence:new Map(best.map(x=>[x.id,x.score]))};
    }finally{busy=false}
  }};
}
