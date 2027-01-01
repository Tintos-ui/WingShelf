// One filter model for live queries, local snapshots, saved searches and temporary galleries.
import {imageExts,videoExts} from './navigation.mjs';
// Parse metadata only. Never follow a URL or expose its path in Insights.
export function sourceHost(value){
  if(typeof value!=='string'||value.length>4096||!/^https?:\/\/[^/?#@\s]+(?:[/?#]|$)/i.test(value)||/[\\\x00-\x20]/.test(value))return '';
  try{
    const u=new URL(value);
    if(u.username||u.password||!u.hostname||u.hostname.length>253)return '';
    const host=u.hostname.toLowerCase().replace(/\.$/,'');
    if(host.startsWith('[')&&host.endsWith(']'))return host;
    return host.split('.').every(label=>/^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(label))?host:'';
  }catch{return ''}
}
export const fieldLabels=Object.freeze({title:'Title',description:'Description',tags:'Tags',link:'Source link',website:'Exact website'});
const validField=field=>typeof field==='string'&&Object.prototype.hasOwnProperty.call(fieldLabels,field);
function websiteQuery(q){
 if(!q||/[\\/?#@%\s]/.test(q)||q.includes(':')&&!/^\[[a-f0-9:.]+\]$/i.test(q))return '';
 return sourceHost('https://'+q);
}
export const filterDefaults=Object.freeze({field:'',q:'',folder:'',include:[],exclude:[],match:'all',type:'all',minRating:'',maxRating:'',minSize:'',maxSize:'',from:'',to:'',untagged:false,missingSource:false,missingDescription:false,uncategorized:false,extension:'',orientation:'',minWidth:'',minHeight:'',maxWidth:'',maxHeight:'',offlineOnly:false});
// Match names independently of spelling, but never rewrite stored Eagle tags.
export const tagKey=t=>t.toLowerCase();
export const hasTag=(names,t)=>Array.from(names).some(n=>tagKey(n)===tagKey(t));
export function uniqueTagNames(names){
 const seen=new Set(),out=[];
 for(const name of names){const key=tagKey(name);if(!seen.has(key)){seen.add(key);out.push(name)}}
 return out;
}
// Exact selected variants stay available for deliberate legacy cleanup.
// A null result means the user must choose among existing spellings.
export function canonicalTagName(text,catalog){
 const q=text.trim(),matches=[...new Set(catalog)].filter(t=>tagKey(t)===tagKey(q));
 return matches.includes(q)?q:matches.length===1?matches[0]:matches.length?null:q;
}
export const validFilterTag=x=>typeof x==='string'&&x.trim()&&x.length<=256&&!/[\x00-\x1f]/.test(x);
const tagValues=v=>Array.isArray(v)?uniqueTagNames(v.filter(validFilterTag)).slice(0,40):[];
const aspectPresets=new Set(['16:9','9:16','4:3','3:4','3:2','2:3','4:5','5:4']);
const allowedType=['all','image','gif','video','other'];
function decimal(v,min,max){if(v===''||v==null)return '';const n=Number(v);return Number.isFinite(n)&&n>=min&&n<=max?String(n):''}
function date(v){if(typeof v!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(v))return '';const d=new Date(v+'T00:00:00Z');return Number.isFinite(+d)&&d.toISOString().slice(0,10)===v?v:''}
const windows=new Set([1,7,30,90]);
export const periodLabel=days=>days===1?'Today (UTC)':'Last '+days+' days (UTC)';
// Resolve once per gallery or saved-feed opening. Subsequent pages and
// pending local edits share those exact inclusive UTC dates across midnight.
export function rollingFilter(input,days,now=Date.now()){
 if(!windows.has(days))throw Error('Invalid import window.');
 const iso=time=>new Date(time).toISOString().slice(0,10);
 return normalizeFilter({...input,days,from:iso(now-(days-1)*86400000),to:iso(now)});
}
export function undoCreatedSearch(rows,receipt,key){
 if(!key||receipt?.key!==key||!receipt.added)throw Error('Reopen the original library.');
 return changeSearch(rows,receipt.added,null);
}
export function normalizeFilter(v={}){
 if(!v||typeof v!=='object')v={};
 const include=tagValues(v.include),exclude=tagValues(v.exclude).filter(t=>!hasTag(include,t));
 const minRating=decimal(v.minRating,0,5),maxRating=decimal(v.maxRating,0,5);
 return {...(windows.has(v.days)?{days:v.days}:{}),field:validField(v.field)?v.field:"",q:typeof v.q==='string'?v.q.slice(0,1024):'',folder:typeof v.folder==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(v.folder)?v.folder:'',
  include,exclude,match:v.match==='any'?'any':'all',type:allowedType.includes(v.type)?v.type:'all',minRating,maxRating,
  minSize:decimal(v.minSize,0,1e9),maxSize:decimal(v.maxSize,0,1e9),from:date(v.from),to:date(v.to),untagged:v.untagged===true,missingSource:v.missingSource===true,missingDescription:v.missingDescription===true,uncategorized:v.uncategorized===true,extension:typeof v.extension==='string'&&/^[a-z0-9]{1,16}$/i.test(v.extension.trim().replace(/^\./,''))?v.extension.trim().replace(/^\./,'').toLowerCase():'',orientation:aspectPresets.has(v.orientation)||['portrait','landscape','square'].includes(v.orientation)?v.orientation:'',minWidth:decimal(v.minWidth,1,1000000),minHeight:decimal(v.minHeight,1,1000000),maxWidth:decimal(v.maxWidth,1,1000000),maxHeight:decimal(v.maxHeight,1,1000000),offlineOnly:v.offlineOnly===true};
}
export const validPixelLimit=value=>value===''||(/^\d{1,7}$/.test(value)&&Number(value)>=1&&Number(value)<=1000000);
export function readFilter(p){
 if(p.has('field')&&(p.getAll('field').length!==1||!validField(p.get('field'))))throw Error('Invalid search field.');
 for(const key of ['missingSource','missingDescription']){
  if(p.has(key)&&(p.getAll(key).length!==1||p.get(key)!=='1'))throw Error('Invalid metadata filter.');
 }
 for(const key of ['maxWidth','maxHeight'])if(p.has(key)&&(!validPixelLimit(p.get(key))||p.getAll(key).length!==1))throw Error('Invalid pixel limit.');
 const include=[...p.getAll('include'),...(p.get('tag')?[p.get('tag')]:[])],exclude=p.getAll('exclude');
 if(include.length>40||exclude.length>40||include.some(t=>!tagValues([t]).length)||exclude.some(t=>!tagValues([t]).length))throw Error('Invalid tag filter.');
 const f=normalizeFilter({field:p.get('field'),q:p.get('q'),folder:p.get('folder'),include,exclude,match:p.get('match'),type:p.get('type'),
 minRating:p.get('minRating'),maxRating:p.get('maxRating'),minSize:p.get('minSize'),maxSize:p.get('maxSize'),from:p.get('from'),to:p.get('to'),untagged:p.get('untagged')==='1',missingSource:p.has('missingSource'),missingDescription:p.has('missingDescription'),uncategorized:p.get('uncategorized')==='1',extension:p.get('extension'),orientation:p.get('orientation'),minWidth:p.get('minWidth'),minHeight:p.get('minHeight'),maxWidth:p.get('maxWidth'),maxHeight:p.get('maxHeight')});
 return f;
}
export function filterParams(f,sort='import-desc'){
 f=normalizeFilter(f);const p=new URLSearchParams({q:f.q,folder:f.folder,type:f.type,sort});
 for(const t of f.include)p.append('include',t);for(const t of f.exclude)p.append('exclude',t);
 if(f.field&&f.q.trim())p.set('field',f.field);
 if(f.match==='any')p.set('match','any');
 for(const k of ['minRating','maxRating','minSize','maxSize','from','to','extension','orientation','minWidth','minHeight','maxWidth','maxHeight'])if(f[k]!=='')p.set(k,f[k]);
 for(const key of ['missingSource','missingDescription'])if(f[key])p.set(key,'1');
 if(f.untagged)p.set('untagged','1');if(f.uncategorized)p.set('uncategorized','1');
 if(p.toString().length>11000)throw Error('The search is too long. Remove some tags or shorten the text.');
 return p;
}
export const hasFilter=f=>{f=normalizeFilter(f);return Boolean(f.field||f.q||f.folder||f.include.length||f.exclude.length||f.type!=='all'||f.minRating!==''||f.maxRating!==''||f.minSize!==''||f.maxSize!==''||f.from||f.to||f.untagged||f.missingSource||f.missingDescription||f.uncategorized||f.extension||f.orientation||f.minWidth||f.minHeight||f.maxWidth||f.maxHeight||f.offlineOnly)};
const kind=e=>e==='gif'?'gif':videoExts.has(e)?'video':imageExts.has(e)?'image':'other';
export function makePredicate(filter){
 const f=normalizeFilter(filter),q=f.q.trim().toLowerCase(),from=f.from?Date.parse(f.from+'T00:00:00Z'):null,to=f.to?Date.parse(f.to+'T00:00:00Z')+86400000:null;
 const include=f.include.map(tagKey),exclude=f.exclude.map(tagKey);
 const website=f.field==='website'?websiteQuery(q):null;
 const ratio=aspectPresets.has(f.orientation)?f.orientation.split(':').map(Number):null;
 return x=>{
  const rating=Number(x.rating)||0,size=Number(x.size)||0,imported=Number(x.importedAt)||0;
  if(f.minRating!==''&&rating<Number(f.minRating)||f.maxRating!==''&&rating>Number(f.maxRating))return false;
  if(f.minSize!==''&&size<Number(f.minSize)*1048576||f.maxSize!==''&&size>Number(f.maxSize)*1048576)return false;
  if(from!==null&&(!imported||imported<from)||to!==null&&(!imported||imported>=to))return false;
  if(f.folder&&!x.folders?.includes(f.folder)||f.type!=='all'&&kind(x.ext)!==f.type)return false;
  // Absent fields in partial snapshots are unknown, not verified blank.
  if(f.missingSource&&(typeof x.url!=='string'||x.url.trim()))return false;
  if(f.missingDescription&&(typeof x.annotation!=='string'||x.annotation.trim()))return false;
  if(f.uncategorized&&Array.isArray(x.folders)&&x.folders.length)return false;
  if(f.extension&&String(x.ext||'').toLowerCase()!==f.extension)return false;
  const w=Number(x.width)||0,h=Number(x.height)||0;
  if(f.maxWidth&&(!Number.isSafeInteger(w)||w<=0||w>Number(f.maxWidth)))return false;
  if(f.maxHeight&&(!Number.isSafeInteger(h)||h<=0||h>Number(f.maxHeight)))return false;
  if(ratio){
    if(w<=0||h<=0||!Number.isSafeInteger(w)||!Number.isSafeInteger(h)||
        !Number.isSafeInteger(w*ratio[1])||w*ratio[1]!==h*ratio[0])return false;
  }else if(f.orientation&&(!w||!h||f.orientation!==(w===h?'square':w>h?'landscape':'portrait')))return false;
  if(f.minWidth!==''&&w<Number(f.minWidth)||f.minHeight!==''&&h<Number(f.minHeight))return false;
  if(!include.length&&!exclude.length&&!q&&!f.untagged)return true;
  const ts=Array.isArray(x.tags)?x.tags.filter(t=>typeof t==='string'):[];
  if(f.untagged&&ts.length)return false;
  if(include.length+exclude.length===1){
   // A single selected tag needs no per-item Set or normalized tag array.
   const needle=include[0]??exclude[0];
   const present=ts.some(t=>tagKey(t)===needle);
   if(present!==Boolean(include.length))return false;
  }else if(include.length||exclude.length){
   const keys=new Set(ts.map(tagKey));
   if(include.length&&!(f.match==='any'?include.some(t=>keys.has(t)):include.every(t=>keys.has(t))))return false;
   if(exclude.some(t=>keys.has(t)))return false;
  }
  if(!q)return true;
  if(f.field==='website')return !!website&&sourceHost(x.url)===website;
  if(f.field==='tags')return ts.some(tag=>tag.toLowerCase().includes(q));
  if(f.field){
   const value=f.field==='title'?x.name:f.field==='description'?x.annotation:x.url;
   return typeof value==='string'&&value.toLowerCase().includes(q);
  }
  return [x.name,x.annotation,x.url,...ts].join(' ').toLowerCase().includes(q);
 };
}
export function setTag(f,t,mode){
 const g=normalizeFilter(f),key=mode==='exclude'?'exclude':'include',other=key==='include'?'exclude':'include';
 if(!validFilterTag(t))return g;
 if(hasTag(g[key],t))g[key]=g[key].filter(x=>tagKey(x)!==tagKey(t));
 else if(g[key].length<40){g[key].push(t);g[other]=g[other].filter(x=>tagKey(x)!==tagKey(t));if(key==='include')g.untagged=false}
 return normalizeFilter(g);
}
export function normalizeSearches(raw){
 if(!Array.isArray(raw))return [];
 const ids=new Set(),out=[];
 for(const a of raw.slice(0,50)){
  if(!a||typeof a.id!=='string'||!/^[a-z0-9-]{1,64}$/.test(a.id)||ids.has(a.id)||typeof a.name!=='string'||!a.name.trim()||a.name.length>100)continue;
  if(a.filter?.days!==undefined && (!windows.has(a.filter.days)||!date(a.filter.from)||!date(a.filter.to)||
      Date.parse(a.filter.to)-Date.parse(a.filter.from)!==(a.filter.days-1)*86400000))continue;
  const filter=normalizeFilter(a.filter);
  try{filterParams(filter)}catch{continue}
  ids.add(a.id);out.push({id:a.id,name:a.name.trim(),favorite:a.favorite===true,filter,sort:typeof a.sort==='string'?a.sort:'import-desc'});
 }
 return out;
}

// Human-readable rules also form the local saved-search index. No item queries.
export function describeSearch({filter:f,sort},folders=new Map(),sorts=new Map()){
 const parts=[];
 if(f.q)parts.push((fieldLabels[f.field]||'Text')+' “'+f.q+'”');
 if(f.folder)parts.push('Folder '+(folders.get(f.folder)||f.folder));
 if(f.type!=='all')parts.push({image:'Images',gif:'GIFs',video:'Videos',other:'Other'}[f.type]);
 if(f.include.length)parts.push((f.match==='any'?'Any':'All')+' tags · '+f.include.join(', '));
 for(const tag of f.exclude)parts.push('Not '+tag);
 if(f.untagged)parts.push('Untagged');
 if(f.missingSource)parts.push('Missing source link');
 if(f.missingDescription)parts.push('Missing description');
 if(f.uncategorized)parts.push('No folders');
 if(f.offlineOnly)parts.push('Offline only');
 if(f.days)parts.push(periodLabel(f.days));
 for(const [key,label] of [['extension','Format'],['orientation','Shape'],['minWidth','Width ≥'],['maxWidth','Width ≤'],
   ['minHeight','Height ≥'],['maxHeight','Height ≤'],['minRating','Stars ≥'],['maxRating','Stars ≤'],
   ['minSize','MiB ≥'],['maxSize','MiB ≤'],['from','Imported from'],['to','Imported through']]){
  if(f.days&&(key==='from'||key==='to'))continue;
  if(f[key]!=='')parts.push(label+' '+f[key]);
 }
 return [...(parts.length?parts:['All media']),sorts.get(sort)||sort].join(' · ');
}

export function changeSearch(profiles,original,name,rules){
 const index=profiles.findIndex(p=>p.id===original.id);
 if(index<0||JSON.stringify(profiles[index])!==JSON.stringify(original))throw Error('Search changed. Reopen it to review.');
 if(name===null)return profiles.filter((_,i)=>i!==index);
 if(!name.trim()||name.length>100)throw Error('Enter a search name (1–100 characters).');
 const updated={...original,name:name.trim()};
 if(rules){updated.filter=rules.filter;updated.sort=rules.sort}
 return profiles.map((p,i)=>i===index?updated:p);
}

// Best-effort detection of intervening changes in another browser tab.
// localStorage has no atomic compare-and-set operation.
export function storeSearches(storage,revision,profiles){
 const key='ws-saved-searches';
 if(storage.getItem(key)!==revision)throw Error('Saved searches changed. Reopen the list and try again.');
 const raw=JSON.stringify(profiles);
 storage.setItem(key,raw);
 return raw;
}

// Scope the picker only. A group is never added to the media query implicitly.
export function tagPage(names,text,group,index){
 const q=tagKey(text.trim()),allowed=group&&new Set(group.filter(validFilterTag).map(tagKey));
 const matches=[],seen=new Set();
 let exact;
 for(const name of names){
  if(!validFilterTag(name))continue;
  const key=tagKey(name);
  if(seen.has(key)||!key.includes(q)||(allowed&&!allowed.has(key)))continue;
  seen.add(key);
  if(key===q)exact=name;else matches.push(name);
 }
 if(exact)matches.unshift(exact);
 const total=matches.length,page=Math.max(0,Math.min(index,Math.ceil(total/40)-1)),start=page*40;
 return {names:matches.slice(start,start+40),total,page,start};
}
