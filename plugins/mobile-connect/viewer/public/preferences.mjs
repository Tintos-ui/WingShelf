import {mediaAsset} from './navigation.mjs';
export const settingsKey='eagle-mobile-viewer.preferences.v1';
export const sortOptions=[
 ['import-desc','Import date · newest first'],
 ['import-asc','Import date · oldest first'],
 ['name-asc','Name · A–Z'],
 ['name-desc','Name · Z–A'],
 ['rating-desc','Rating · highest first'],
 ['rating-asc','Rating · lowest first'],
 ['size-desc','File size · largest first'],
 ['size-asc','File size · smallest first'],
 ['resolution-desc','Resolution · highest first'],
 ['resolution-asc','Resolution · lowest first'],
 ['modified-desc','Modified date · newest first'],
 ['modified-asc','Modified date · oldest first'],
 ['type-asc','File type · A–Z'],
 ['custom','Custom']
];
export const defaults=Object.freeze({
 columns:'auto',landscapeColumns:'same',startup:'all',autoToolbar:false,keepAwake:false,haptics:false,rememberHistory:true,wallTitles:true,sidebarHidden:[],sidebarOrder:['all','offline','untagged','uncategorized','trash'],spacing:'standard',focusControls:'4',wallControls:'2',fit:'contain',sort:'import-desc',
 showFormat:true,showSync:true,showTitle:true,showTags:true,
 galleryVideo:'visible',galleryVideoLimit:'4',galleryVideoLoop:true,galleryVideoMuted:true,
 gifGallery:true,gifDetail:true,gifEngine:'precise',gifLoop:true,gifRate:1,videoAutoplay:false,videoLoop:false,videoMuted:false,videoRate:1
});
const oneOf=(x,values,fallback)=>values.includes(x)?x:fallback;
export function normalizePreferences(raw={}){
  if(!raw||typeof raw!=='object')raw={};
  return {
    columns:oneOf(raw.columns,['auto','1','2','3','4','5','6'],defaults.columns),
    landscapeColumns:oneOf(raw.landscapeColumns,['same','auto','1','2','3','4','5','6'],defaults.landscapeColumns),
    startup:oneOf(raw.startup,['all','offline','untagged','uncategorized'],defaults.startup),
    autoToolbar:raw.autoToolbar===true,
    keepAwake:raw.keepAwake===true,
    haptics:raw.haptics===true,
    rememberHistory:raw.rememberHistory!==false,
    wallTitles:raw.wallTitles!==false,
    sidebarHidden:Array.isArray(raw.sidebarHidden)?[...new Set(raw.sidebarHidden.filter(v=>defaults.sidebarOrder.includes(v)&&v!=='all'))]:[],
    sidebarOrder:[...new Set([...(Array.isArray(raw.sidebarOrder)?raw.sidebarOrder.filter(v=>defaults.sidebarOrder.includes(v)):[]),...defaults.sidebarOrder])],
    spacing:oneOf(raw.spacing,['standard','compact','seamless'],defaults.spacing),
    focusControls:oneOf(raw.focusControls,['0','2','4','8','always'],defaults.focusControls),
    wallControls:oneOf(raw.wallControls,['0','2','4','8','always'],defaults.wallControls),
    fit:oneOf(raw.fit,['contain','cover'],defaults.fit),
    sort:oneOf(raw.sort,sortOptions.map(x=>x[0]),defaults.sort),
    showFormat:typeof raw.showFormat==='boolean'?raw.showFormat:defaults.showFormat,
    showSync:typeof raw.showSync==='boolean'?raw.showSync:defaults.showSync,
    showTitle:typeof raw.showTitle==='boolean'?raw.showTitle:defaults.showTitle,
    showTags:typeof raw.showTags==='boolean'?raw.showTags:defaults.showTags,
    galleryVideo:oneOf(raw.galleryVideo,['static','visible','offline'],defaults.galleryVideo),
    galleryVideoLimit:oneOf(raw.galleryVideoLimit,['1','2','4','8','16','unlimited'],defaults.galleryVideoLimit),
    galleryVideoLoop:typeof raw.galleryVideoLoop==='boolean'?raw.galleryVideoLoop:defaults.galleryVideoLoop,
    galleryVideoMuted:typeof raw.galleryVideoMuted==='boolean'?raw.galleryVideoMuted:defaults.galleryVideoMuted,
    gifGallery:typeof raw.gifGallery==='boolean'?raw.gifGallery:defaults.gifGallery,
    gifDetail:typeof raw.gifDetail==='boolean'?raw.gifDetail:defaults.gifDetail,
    gifEngine:raw.gifEngine==='basic'?'basic':defaults.gifEngine,
    gifLoop:typeof raw.gifLoop==='boolean'?raw.gifLoop:defaults.gifLoop,
    gifRate:oneOf(Number(raw.gifRate),[.25,.5,.75,1,1.25,1.5,1.75,2],defaults.gifRate),
    videoAutoplay:typeof raw.videoAutoplay==='boolean'?raw.videoAutoplay:defaults.videoAutoplay,
    videoLoop:typeof raw.videoLoop==='boolean'?raw.videoLoop:defaults.videoLoop,
    videoMuted:typeof raw.videoMuted==='boolean'?raw.videoMuted:defaults.videoMuted,
    videoRate:oneOf(Number(raw.videoRate),[.25,.5,.75,1,1.25,1.5,1.75,2],defaults.videoRate)
  };
}
export function readPreferences(storage){
  try{return normalizePreferences(JSON.parse(storage.getItem(settingsKey)||'{}'))}
  catch{return {...defaults}}
}
export function savePreferences(storage,prefs){
  try{storage.setItem(settingsKey,JSON.stringify(normalizePreferences(prefs)));return true}
  catch{return false}
}
export function gifGallerySource(item,prefs){
  return mediaAsset(item,item.ext==='gif'&&!prefs.gifGallery?'poster':'thumb');
}
export function applyVideoPreferences(video,prefs){
  video.controls=true;video.playsInline=true;
  video.autoplay=prefs.videoAutoplay;
  video.loop=prefs.videoLoop;
  video.defaultMuted=prefs.videoMuted;video.muted=prefs.videoMuted;
  video.defaultPlaybackRate=prefs.videoRate;video.playbackRate=prefs.videoRate;
  video.preload='auto';
}

// Accept only allowlisted appearance values; never interpret stored CSS or SVG.
export const folderColors=Object.freeze({default:'',red:'#f38686',orange:'#f2a15c',yellow:'#eed363',green:'#73c991',aqua:'#69d1ce',blue:'#85baff',purple:'#be9cef',pink:'#ed94bd'});
export const folderSymbols=Object.freeze(['folder','camera','image','film','music','archive','download','star','book']);
export function folderDecoration(raw){
 return {color:Object.hasOwn(folderColors,raw?.color)?raw.color:'default',symbol:folderSymbols.includes(raw?.symbol)?raw.symbol:'folder',pinned:raw?.pinned===true};
}
export function normalizeDecorations(raw){
 const result=Object.create(null);
 if(raw&&typeof raw==='object'&&!Array.isArray(raw))for(const [id,value] of Object.entries(raw).slice(0,2000)){
  if(/^[a-zA-Z0-9_-]{1,100}$/.test(id))result[id]=folderDecoration(value);
 }
 return result;
}
export function normalizeHistory(raw){
 if(!Array.isArray(raw))return [];
 const seen=new Set(),out=[];
 for(const text of raw){
  if(typeof text!=='string')continue;
  const q=text.trim().slice(0,1024),key=q.toLowerCase();
  if(!q||seen.has(key))continue;
  seen.add(key);out.push(q);if(out.length===20)break;
 }
 return out;
}
export function galleryColumns(prefs,orientation){
 return orientation==='landscape'&&prefs.landscapeColumns!=='same'?prefs.landscapeColumns:prefs.columns;
}

// Keep unavailable shortcuts in their original slots for other library modes.
export function shortcutKeys(order,native,local=false){
 return order.filter(key=>key==='offline'?native&&!local:key!=='trash'||native);
}
export function moveShortcut(order,key,delta,native,local=false){
 const rows=shortcutKeys(order,native,local),at=rows.indexOf(key);
 if(at<0||Math.abs(delta)!==1||!rows[at+delta])return order;
 const result=[...order],i=result.indexOf(key),j=result.indexOf(rows[at+delta]);
 [result[i],result[j]]=[result[j],result[i]];
 return result;
}
