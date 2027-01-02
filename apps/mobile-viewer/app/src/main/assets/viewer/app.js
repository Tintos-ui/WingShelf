import {planTextBatch,renamePlan,suggestions,related} from './workbench.mjs';
import {imageExts,videoExts,preloadOriginal,mediaAsset} from './navigation.mjs';
import {attachGestures} from './gestures.mjs';
import {shortcutKeys,moveShortcut,defaults,sortOptions,normalizePreferences,readPreferences,savePreferences,gifGallerySource,applyVideoPreferences,folderColors,folderSymbols,folderDecoration,normalizeDecorations,normalizeHistory,galleryColumns} from './preferences.mjs';
import {makeFullscreen} from './fullscreen.mjs';
import {animationPreviews,webpTimeline,webpFrames,parseGif,makeGifCompositor,makeGifClock,fetchGif} from './gif.mjs';
import {baseZoom,clampZoom,zoomBetween,attachZoomGestures,videoInset} from './zoom.mjs';
import {readOrder,saveOrder,orderedIds,mergeKnown,moveGroup,replaceFiltered,shuffleIds,restrictIds} from './gallery-order.mjs';
import {attachGalleryDrag} from './gallery-drag.mjs';
import {createMediaFeed,feedBookmark,fixedFeeds,profilePositions} from './media-feed.mjs';
import {createMediaWall} from './media-wall.mjs';
import {folderLocalLabel,mobileBack,bindTagPress,helpTopics} from './mobile-sync-ui.mjs';
import {nativeVideoBridge,videoProblem} from './native-video.mjs';
import {createVideoPreviews} from './video-previews.mjs';
import {rollingFilter,periodLabel,undoCreatedSearch,validFilterTag,tagPage,fieldLabels,storeSearches,describeSearch,changeSearch,validPixelLimit,normalizeFilter,filterParams as encodeFilter,hasFilter,makePredicate,setTag,normalizeSearches,tagKey,hasTag,uniqueTagNames,canonicalTagName} from './search.mjs';
import {createMetadataInspector} from './metadata-inspector.mjs';
import {createShortlist,createInsights,collectionFilter} from './insights-ui.mjs';
import {createOfflineApi} from './offline-api.mjs';
import {createLiveRestoredApi} from './live-restored.mjs';

const $=id=>document.getElementById(id);
let folders=[],tags=[],items=[],total=0,folder='',type='all',query='',index=-1;
const collapsedFolders=new Set();
let folderEdit=null,copiedTags=[],pasteIds=[],folderManagerReturn=false,trashEpoch=0,bulkRows=[],bulkEpoch=0;
// Separate deck, never inserted into active media, search or sync.
let trashRows=[],trashDeck=null,trashScroll=0,trashChosen=new Set(),trashHidden=new Set();
const localTrashEnabled=()=>nativeStatus?.localTrash===true;
const viewingTrash=()=>trashDeck!==null;
const viewerRows=()=>trashDeck??items;
const viewerTotal=()=>trashDeck?.length??total;
const detailAsset=(variant,id)=>viewingTrash()?'/api/trash/'+variant+'/'+id:variant==='item'?'/api/item/'+id:mediaAsset(viewerRows().find(x=>x.id===id)||{id},variant);
const managerCollapsed=new Set();
let searchRevision=null,searchesLoaded=false;
let createdRule=null;
let searchExtras=normalizeFilter(),organization={groups:[],counts:{},recent:[]},profiles=[],orgPending=false,orgEpoch=0;
const expandedGroups=new Set();
let generation=0,detailGen=0,viewerEpoch=0,loadingPromise=null,searchTimer=null;
let zoomed=false,zoomValue=baseZoom(),immersive=false,animating=false,anchor=null,initialViewportScale=1,testMode=false;
let resumeAnimation=false,gifPlayer=null,gifAbort=null,gifState=null,gifNative=false,focusTimer=0,viewerStatusTimer=0,lastTap=null,tapTimer=0;
let viewIds=null,editMode=false,chosen=new Set(),selectionView=null,galleryBusy=false,orderReady=false,orderWarning='',customSeedSort='import-desc',shuffled=false,sortContext=null;

let storage;try{storage=window.localStorage}catch{}
let preferences=readPreferences(storage);
let connectionRows=[],connectionEpoch=0,selectionExpanded=false,appearanceRow=null,decorations=normalizeDecorations(),startupApplied=false;
let wakeRequested=false;
function refreshWake(){const wanted=Boolean(preferences.keepAwake&&playbackActive&&($('detail').open||$('feed-dialog').open||$('wall-dialog').open));
 if(wanted!==wakeRequested){wakeRequested=wanted;window.eagleMobileNativeWake?.(wanted)}}
function haptic(){if(preferences.haptics)window.eagleMobileNativeHaptic?.()}
const reducedMotion=()=>matchMedia('(prefers-reduced-motion: reduce)').matches;
const el=(tag,cls,text)=>{const n=document.createElement(tag);if(cls)n.className=cls;if(text!==undefined)n.textContent=text;return n};
const icons={
  pin:['M8 3h8l-1 7 3 3v2H6v-2l3-3-1-7','M12 15v6'],
  plus:['M12 4v16M4 12h16'],
  info:['M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18z','M12 11v5m0-8v.1'],
  star:['m12 3 2.8 5.7 6.2.9-4.5 4.4 1.1 6.2-5.6-2.9-5.6 2.9 1.1-6.2L3 9.6l6.2-.9z'],
  search:['M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14z','m16 16 4 4'],
  camera:['M4 7h4l2-3h4l2 3h4v13H4z','M12 10a3 3 0 1 0 0 6 3 3 0 0 0 0-6z'],
  image:['M4 4h16v16H4z','m4 16 6-6 4 4 2-2 4 4'],
  film:['M4 4h16v16H4z M8 4v16 M16 4v16 M4 9h4 M4 15h4 M16 9h4 M16 15h4'],
  music:['M10 17V5l10-2v12 M10 17a3 3 0 1 1-3-3h3 M20 15a3 3 0 1 1-3-3h3'],
  diagnostics:['M2 12h5l3-8 4 16 3-8h5'],
  archive:['M4 4h16v5H4z M6 9v11h12V9 M10 13h4'],
  book:['M4 4h7v16H4z M13 4h7v16h-7z'],
  palette:['M12 3a9 9 0 1 0 0 18h1a2 2 0 0 0 0-4h-1a2 2 0 0 1 0-4h4a5 5 0 0 0 4-5c0-3-4-5-8-5z M7 9h.1 M11 7h.1 M15 8h.1 M7 14h.1'],
  folder:['M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10H3z'],
  library:['M4 4h6v6H4z M14 4h6v6h-6z M4 14h6v6H4z M14 14h6v6h-6z'],
  feed:['M5 3h14M5 21h14M4 7h16v10H4z','m7 14 3-3 3 3 2-2 2 2'],
  timer:['M9 2h6m-3 0v3m6 2 2-2','M12 5a8 8 0 1 0 0 16 8 8 0 0 0 0-16z','M12 9v4l3 2'],
  up:['m6 15 6-6 6 6'],down:['m6 9 6 6 6-6'],
  insights:['M4 4v16h16','M8 16v-5m5 5V5m5 11V8'],
  cloud:['M7 17a4 4 0 1 1 .8-7.9 6 6 0 0 1 11.4 1.4A3.3 3.3 0 0 1 18 17z'],
  saved:['M7 17a4 4 0 1 1 .8-7.9 6 6 0 0 1 11.4 1.4A3.3 3.3 0 0 1 18 17z','m9 13 2 2 4-4'],
  partial:['M7 17a4 4 0 1 1 .8-7.9 6 6 0 0 1 11.4 1.4A3.3 3.3 0 0 1 18 17z','M9 13h6'],
  download:['M12 3v12m-5-5 5 5 5-5','M4 17v3h16v-3'],
  removeDownload:['M4 17v3h16v-3','M8 8l8 8m0-8-8 8'],
  remove:['M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 10v6m4-6v6'],
  maximize:['M8 3H3v5m13-5h5v5M3 16v5h5m8 0h5v-5'],
  contain:['M4 3H3v5m17-5h1v5M3 16v5h5m8 0h5v-5','M7 7h10v10H7z'],
  cover:['M8 3H3v5m13-5h5v5M3 16v5h5m8 0h5v-5','M3 3l6 6m12-6-6 6M3 21l6-6m12 6-6-6'],
  zoomIn:['M11 8v6m-3-3h6','M17 17l4 4','M17 11a6 6 0 1 1-12 0 6 6 0 0 1 12 0z'],
  zoomOut:['M8 11h6','M17 17l4 4','M17 11a6 6 0 1 1-12 0 6 6 0 0 1 12 0z'],
  close:['m6 6 12 12M18 6 6 18'],
  menu:['M4 6h16M4 12h16M4 18h16'],
  more:['M5 12h.1M12 12h.1M19 12h.1'],
  sliders:['M4 7h16M4 17h16','M8 4v6M16 14v6'],
  organize:['M4 4h6v6H4z M14 4h6v6h-6z M4 14h6v6H4z M14 14h6v6h-6z'],
  shuffle:['M3 7h3c4 0 5 10 10 10h5m-4-4 4 4-4 4M3 17h3c1.5 0 2.7-1.6 3.7-3.5M14 8.5c.6-.9 1.4-1.5 2-1.5h5m-4-4 4 4-4 4'],
  mediaOnly:['M4 4h16v16H4z','m4 16 6-6 4 4 2-2 4 4'],
  refresh:['M20 11a8 8 0 1 0-2 6M20 4v7h-7'],
  filterOffline:['M4 6h16l-6 7v5l-4 2v-7z'],
  back:['m15 6-6 6 6 6'],
  next:['m9 6 6 6-6 6'],
};
function icon(name){
  const n=document.createElementNS('http://www.w3.org/2000/svg','svg');
  for(const [k,v] of Object.entries({viewBox:'0 0 24 24',width:'20',height:'20',fill:'none',stroke:'currentColor','stroke-width':'1.8','stroke-linecap':'round','stroke-linejoin':'round','aria-hidden':'true',focusable:'false'}))n.setAttribute(k,v);
  n.setAttribute('class','ui-icon');
  for(const d of icons[name]||[]){const path=document.createElementNS('http://www.w3.org/2000/svg','path');path.setAttribute('d',d);n.append(path)}
  return n;
}
function folderIcon(id,override){const d=folderDecoration(override??decorations[id]);const n=icon(d.symbol);n.classList.add('decorated-folder-icon');if(folderColors[d.color])n.style.setProperty('--folder-color',folderColors[d.color]);return n}
function iconButton(node,name){if(node.dataset.icon!==name){node.replaceChildren(icon(name));node.dataset.icon=name}return node}
function actionIcon(node,name,label){node.replaceChildren(icon(name),el('span','action-label',label));return node}

// The help dialog sits above the invoking screen. Closing it only unwinds
// this modal, leaving selection, filters, scroll position and edits intact.
function closeHelp(){
 const dialog=$('help-dialog');
 if(!dialog.open)return false;
 dialog.close();
 return true;
}
function openHelp(key){
 const topic=helpTopics[key];
 if(!topic||$('help-dialog').open)return;
 $('help-title').textContent=topic.title;
 $('help-description').textContent=topic.description;
 $('help-example').textContent=topic.example;
 $('help-dialog').showModal();
}
function configureHelpButton(button,key){
 const topic=helpTopics[key];
 if(!topic)return;
 button.type='button';
 button.dataset.helpTopic=key;
 button.setAttribute('aria-label','About '+topic.title);
 iconButton(button,'info');
 button.onclick=()=>openHelp(key);
}
for(const button of document.querySelectorAll('[data-help-topic]'))configureHelpButton(button,button.dataset.helpTopic);
$('help-close').onclick=$('help-done').onclick=closeHelp;
$('help-dialog').addEventListener('cancel',e=>{e.preventDefault();closeHelp()});
$('help-dialog').addEventListener('click',e=>{if(e.target===$('help-dialog'))closeHelp()});

const offlineMode=typeof location!=='undefined'&&location.protocol==='https:'&&/^offline-[a-f0-9]{24}\.eagle\.invalid$/.test(location.hostname);
let offlineApiPromise=null,restoredApiPromise=null,restoredOnlyIds=new Set();
const isRestoredOnly=id=>!offlineMode&&restoredOnlyIds.has(id);
function invalidateRestoredApi(){restoredApiPromise=null;restoredOnlyIds=new Set()}
const nativeMode=typeof location!=='undefined'&&new URLSearchParams(location.search||'').get('native')==='1';
// Android creates a fresh viewer for each pairing. Do not read the previous
// library's ordering while awaiting the native identity on a shared origin.
let orderScope=nativeMode?null:'',customOrder=readOrder(storage,orderScope);
// Android sends its configuration orientation; the web fallback uses Screen
// Orientation, which does not change just because the IME shrinks the viewport.
let nativeOrientation=false;
function setDeviceOrientation(value){
  if(value!=='portrait'&&value!=='landscape')return;
  document.documentElement.dataset.deviceOrientation=value;
}
function detectDeviceOrientation(){
  if(nativeOrientation)return;
  const type=window.screen?.orientation?.type;
  if(type)setDeviceOrientation(type.startsWith('landscape')?'landscape':'portrait');
  else if(window.screen?.width&&window.screen?.height)setDeviceOrientation(screen.width>screen.height?'landscape':'portrait');
}
window.eagleMobileDeviceOrientation=value=>{nativeOrientation=true;const changed=document.documentElement.dataset.deviceOrientation!==value;setDeviceOrientation(value);if(changed)requestAnimationFrame(()=>orientationChanged())};
detectDeviceOrientation();

let nativeStatusEpoch=0,nativeStatus=null,localIds=new Set(),offlineOnly=false,nativeRefreshPending=false,pendingNativeAction=null,metadataRefreshPending=false;
const limitLocal=ids=>offlineOnly&&!offlineMode?ids.filter(id=>localIds.has(id)):ids;
const editFields=['name','annotation','tags','rating','url','folders'];
function withEdits(row){
  const entry=nativeStatus?.edits?.[row?.id];if(!entry||!row)return row;
  const patch={};for(const k of editFields)if(Object.prototype.hasOwnProperty.call(entry.patch||{},k))patch[k]=entry.patch[k];
  return {...row,...patch};
}
const supported=x=>x&&(imageExts.has(x.ext)||videoExts.has(x.ext)||standalone());
let playbackActive=true;
const nativeVideo=nativeVideoBridge(nativeMode?window:null);
const galleryAnimations=animationPreviews({document,blocked:()=>!playbackActive||Boolean(document.querySelector('dialog[open]'))||$('app').hidden});
const videoPreviews=createVideoPreviews({document,preferences:()=>preferences,isLocal:id=>offlineMode||localIds.has(id),blocked:()=>!playbackActive||$('detail').open||$('feed-dialog')?.open||$('wall-dialog')?.open||$('settings-dialog').open||$('app').hidden||$('trash-dialog').open});
const trashVideoPreviews=createVideoPreviews({document,preferences:()=>({...preferences,galleryVideo:!localTrashEnabled()&&preferences.galleryVideo==='offline'?'static':preferences.galleryVideo}),isLocal:()=>localTrashEnabled(),mediaUrl:row=>'/api/trash/media/'+row.id,blocked:()=>!playbackActive||!$('trash-dialog').open||$('detail').open});
const canDownload=()=>nativeStatus?.ready&&nativeStatus.online&&!nativeStatus.syncing;
const canRemove=()=>nativeStatus?.ready&&!nativeStatus.syncing;
const standalone=()=>nativeMode&&nativeStatus?.standalone===true;
const manualLabels=()=>nativeMode&&offlineMode&&nativeStatus?.offlineIndexReady===true&&
  nativeStatus.localTrashReady&&!nativeStatus.syncing&&!!nativeStatus.metadataVersion;
function trashWritable(ids=[]){if(localTrashEnabled()&&ids.length&&ids.every(isRestoredOnly))return Boolean(nativeStatus.localTrashReady&&!nativeStatus.syncing&&!nativeStatus.metadataBusy);if(ids.some(isRestoredOnly))return false;return Boolean(nativeMode&&nativeStatus&&(localTrashEnabled()?nativeStatus.localTrashReady&&!nativeStatus.syncing&&!nativeStatus.metadataBusy&&(offlineMode||nativeStatus.online&&nativeStatus.editing&&organization.trashManage):!offlineMode&&nativeStatus.online&&nativeStatus.editing&&!nativeStatus.syncing&&!nativeStatus.metadataBusy&&organization.trashManage))}
function makeTrashAction(ids){if(!trashWritable(ids)||galleryBusy||ids.length<1||ids.length>100)throw Error('Select 1–100 available media items.');return localTrashEnabled()?{kind:'local-trash',op:'move',ids,...(ids.every(isRestoredOnly)?{localOnly:true}:{})}:{kind:'trash-command',command:{op:'trash-move',ids}}}
function nativeLink(node,kind,ids,label,enabled=true,compact=false){
  const libraries=kind==='libraries',overview=['people','tagger-lab','device-ai','local-ai','storage-overview','media-health','media-diagnostics'].includes(kind);
  if(compact)iconButton(node,kind.startsWith('remove')?'removeDownload':'download');
  else if(overview)actionIcon(node,kind==='storage-overview'?'archive':'diagnostics',label);
  else if(kind==='ai-suggest'||kind==='ai-review')actionIcon(node,'organize',label);
  else if(kind==='image-search')actionIcon(node,'search',label);
  else if(kind==='original-file')actionIcon(node,'archive',label);
  else if(kind==='media-tools')actionIcon(node,label==='Image tools'?'image':'film',label);
  else if(!libraries)actionIcon(node,kind==='edit-item'?'organize':kind.startsWith('remove')?'removeDownload':'download',label);
  node.title=label;node.setAttribute('aria-label',label);
  node.setAttribute('aria-disabled',String(!enabled));
  node.href='eaglemobile://viewer/action';
  const labelScope=kind==='people'?{libraryKey:nativeStatus?.libraryKey,metadataVersion:nativeStatus?.metadataVersion}:null;
  node.onclick=e=>{
    if(labelScope&&(!manualLabels()||nativeStatus.metadataBusy||nativeStatus.libraryKey!==labelScope.libraryKey||
      nativeStatus.metadataVersion!==labelScope.metadataVersion)){e.preventDefault();return}
    if(!enabled||(!libraries&&!overview&&!ids.length)){e.preventDefault();return}
    if(ids.length>5000){e.preventDefault();setStatus('Select no more than 5,000 media items at once.');return}
    if(libraries||node.id==='device-ai'||kind==='tagger-lab')closeSidebar();
    if(['local-ai','ai-suggest','media-tools','original-file','media-health','media-diagnostics'].includes(kind)){nativeVideo.pause();$('media').querySelector('video')?.pause()}
    pendingNativeAction=labelScope?{kind,ids,...labelScope}:{kind,ids};
  };
  return node;
}
const insights=createInsights({$,el,icon,api,offline:offlineMode,openMenu:openActionMenu,nativeLink,
  current:()=>({status:nativeStatus,hidden:trashHidden,
    knownTags:!offlineMode&&nativeStatus?.online&&organization.globalAllowed&&!organization.stale?
      Object.keys(organization.counts||{}):null}),
  manualReview:()=>shortlist.manualReview(),
  preview(ids,label,rule,comparison){
    if(galleryBusy||loadingPromise||selectionView)return false;
    cancelPendingSearch();
    enterTemporaryGallery(ids,label,true,rule,null,comparison);
    return true;
  }
});
// Direct metadata editing stays in the current detail dialog. Only explicit
// gestures submit a single field to the existing native durable edit journal.
let detailRow=null,picker=null,inlinePending=null,inlineSeq=0;
const textDrafts=new Map();
const textFields=['name','annotation','url'];
const inlineAllowed=()=>Boolean(!viewingTrash()&&!detailRow?.localRestoredOnly&&nativeStatus?.inlineEditing&&nativeStatus?.editing&&detailRow&&supported(detailRow)&&!nativeStatus.edits?.[detailRow.id]?.conflict);
const inlineReady=()=>inlineAllowed()&&!(nativeStatus.inlineBusy??nativeStatus.metadataBusy)&&!nativeStatus.syncing&&!inlinePending;
const draftKey=(id,field)=>id+'\0'+field;
const normalizedRating=value=>Math.max(0,Math.min(5,Math.round(Number(value)||0)));
function fieldValue(row,field){return field==='rating'?normalizedRating(row[field]):row[field]??(field==='tags'||field==='folders'?[]:'')}
function sameField(a,b){return Array.isArray(a)&&Array.isArray(b)?JSON.stringify([...a].sort())===JSON.stringify([...b].sort()):a===b}
function inlineFeedback(message=''){const n=$('inline-feedback');n.hidden=!message;n.textContent=message}
function setAction(node,field,value,base,id=detailRow?.id,label=detailRow?.name||''){
  node.href='eaglemobile://viewer/action?edit='+String(inlineSeq+1);
  node.setAttribute('aria-disabled',String(!inlineReady()));
  node.onclick=e=>{
    if(!inlineReady()||detailRow?.id!==id){e.preventDefault();inlineFeedback('Wait for synchronization or enable library editing.');return}
    let desired=typeof value==='function'?value():value;const observed=typeof base==='function'?base():base;
    if(field==='name'||field==='url')desired=String(desired).trim();
    if(sameField(desired,observed)){e.preventDefault();return}
    const requestId=String(++inlineSeq);
    pendingNativeAction={kind:'inline-edit',ids:[id],field,observed,value:desired,label,requestId};
    inlinePending={requestId,id,field,value:desired,timer:setTimeout(async()=>{
      if(inlinePending?.requestId!==requestId)return;
      inlinePending=null;
      await refreshNativeStatus();
      if(detailRow?.id===id){paintMetadata(detailRow);inlineFeedback('No save confirmation received. Check pending changes before retrying.')}
      if(picker?.id===id){paintPicker();$('picker-feedback').textContent='No save confirmation received. Check pending changes before retrying.'}
    },15000)};
    inlineFeedback('Saving locally…');
    // Keep the clicked anchor connected until WebView dispatches its gesture.
  };
  return node;
}
const inspector=createMetadataInspector({$,el,ready:inlineReady,bind:setAction,equal:sameField,catalog:()=>allTags(),
  observe(field){
    const row=withEdits(detailRow),pending=nativeStatus?.edits?.[row.id]?.patch;
    return {value:fieldValue(row,field),draft:textDrafts.has(draftKey(row.id,field)),
      label:Object.prototype.hasOwnProperty.call(pending||{},field)?'Your pending edit':standalone()?'On-device library':'Eagle catalog'};
  }
});
function actionChip(text,label,field,value,base){
  const n=el('a','tag chip-remove',text);n.setAttribute('aria-label',label);
  return setAction(n,field,value,base);
}
function refreshTextControls(x,allowed){
  for(const field of textFields){
    const wrapper=$('inline-'+field),input=$('field-'+field),actions=$('actions-'+field),key=draftKey(x.id,field),current=String(fieldValue(x,field)),draft=textDrafts.get(key);
    wrapper.hidden=!allowed;
    if(!allowed)continue;
    if(input.value!==(draft?.value??current))input.value=draft?.value??current;
    if(field!=='url'){input.maxLength=Math.max(field==='name'?240:65536,current.length);}
    actions.hidden=!draft;
    input.disabled=Boolean(inlinePending?.id===x.id&&inlinePending.field===field);
    input.oninput=()=>{
      const prev=textDrafts.get(key),base=prev?.base??current;
      if(input.value===base)textDrafts.delete(key);else textDrafts.set(key,{base,value:input.value});
      actions.hidden=!textDrafts.has(key);
      if(Boolean(prev)!==textDrafts.has(key))inspector.refresh();
      setAction($('save-'+field),field,()=>textDrafts.get(key)?.value??current,()=>textDrafts.get(key)?.base??current,x.id,x.name);
    };
    $('cancel-'+field).onclick=()=>{textDrafts.delete(key);refreshTextControls(x,allowed);inspector.refresh();inlineFeedback()};
    setAction($('save-'+field),field,()=>textDrafts.get(key)?.value??current,()=>textDrafts.get(key)?.base??current,x.id,x.name);
  }
}
// Keep the same five accessible DOM nodes through catalog/journal refreshes.
function paintRating(x,allowed,rating){
  const host=$('rating-stars');
  if(!host.children.length){
    const row=el('div','rating-buttons');
    for(let i=1;i<=5;i++){
      const star=el('a','rating-star','☆');star.setAttribute('role','button');star.dataset.rating=String(i);
      row.append(star);
    }
    host.append(row,el('span','rating-caption muted'));
  }
  host.hidden=false;
  $('item-rating').hidden=true;
  const row=host.firstElementChild;
  for(let i=1;i<=5;i++){
    const star=row.children[i-1];
    star.textContent=i<=rating?'★':'☆';star.classList.toggle('filled',i<=rating);
    star.setAttribute('aria-label',i===rating?'Clear rating':'Rate '+i+' of 5');
    star.setAttribute('aria-pressed',String(i===rating));
    if(allowed)setAction(star,'rating',()=>normalizedRating(fieldValue(withEdits(detailRow),'rating'))===i?0:i,()=>fieldValue(withEdits(detailRow),'rating'),x.id,x.name);
    else{star.removeAttribute('href');star.setAttribute('aria-disabled','true');star.onclick=null;}
  }
  host.lastElementChild.textContent=rating?rating+'/5':'Not rated';
}
function paintMetadata(x){
  if(!x)return;
  const allowed=inlineAllowed(),rating=normalizedRating(x.rating);
  $('copy-item-tags').hidden=viewingTrash()||!nativeMode||!fieldValue(x,'tags').length;
  $('paste-item-tags').hidden=!allowed||!copiedTags.length;
  $('item-title').hidden=allowed;
  $('annotation').hidden=allowed;
  $('item-rating').hidden=allowed;
  $('rating-stars').hidden=!allowed;
  $('source-empty').hidden=allowed||!!x.url;
  $('source').hidden=!x.url;
  if(x.url)$('source').href=x.url;else $('source').removeAttribute('href');
  $('legacy-editor').hidden=viewingTrash()||x.localRestoredOnly||allowed||!nativeStatus?.editing||nativeStatus?.edits?.[x.id]?.conflict;
  if(!$('legacy-editor').hidden)nativeLink($('legacy-edit'),'edit-item',[x.id],'Edit information',!nativeStatus.metadataBusy&&!nativeStatus.syncing);
  refreshTextControls(x,allowed);
  inspector.update(nativeMode&&nativeStatus?.metadataInspector&&!viewingTrash()?
    {id:x.id,scope:nativeStatus.libraryKey,local:localIds.has(x.id)}:null);
  paintRating(x,allowed,rating);
  for(const field of ['tags','folders']){
    const list=$('item-'+field),values=fieldValue(x,field);list.replaceChildren();
    for(const value of values){
      const found=field==='folders'?folders.find(n=>n.id===value):null;
      // Preserve hidden/unknown folder assignments when editing the visible ones.
      if(field==='folders'&&!found)continue;
      const name=found?.name??value,b=el(viewingTrash()?'span':'button','tag',name);
      if(!viewingTrash())b.onclick=()=>{closeDetail(false);field==='tags'?selectTag(value,'include'):selectFolder(value)};
      if(!allowed){list.append(b);continue}
      const chip=el('span','metadata-chip');chip.append(b,actionChip('×','Remove '+name,field,values.filter(t=>t!==value),[...values]));list.append(chip);
    }
    if(!list.children.length&&!allowed)list.append(el('span','muted',field==='tags'?'No tags':'No folder'));
    if(allowed){
      const add=el('button','picker-plus','+');add.setAttribute('aria-label',field==='tags'?'Add tags':'Add to folder');add.onclick=()=>openMetadataPicker(field);list.append(add);
    }
  }
}
let pickerEpoch=0;
function closeMetadataPicker(){
  if(!$('metadata-picker').open)return false;
  pickerEpoch++;picker=null;$('metadata-picker').close();return true;
}
function paintPicker(){
  if(!picker)return;
  const {field,selected,base,catalog}=picker,q=$('picker-search').value.trim().toLowerCase();
  const picked=$('picker-selected'),options=$('picker-options');picked.replaceChildren();options.replaceChildren();
  const lookup=field==='tags'?v=>v:v=>folders.find(f=>f.id===v)?.name;
  const flip=v=>{if(selected.has(v))selected.delete(v);else if(selected.size<500)selected.add(v);paintPicker()};
  for(const v of selected){const name=lookup(v);if(name===undefined)continue;const b=el('button','tag picker-chip',name+' ×');b.onclick=()=>flip(v);picked.append(b)}
  if(!picked.children.length)picked.append(el('span','muted','Nothing selected'));
  const all=field==='tags'?catalog.map(t=>({id:t,name:t})):folders;
  const selectedKeys=new Set([...selected].map(t=>field==='tags'?t.toLowerCase():t));
  const candidates=all.filter(t=>!selectedKeys.has(field==='tags'?t.id.toLowerCase():t.id)&&t.name.toLowerCase().includes(q));
  const visible=candidates.sort((a,b)=>Number(a.name.toLowerCase()!==q)-Number(b.name.toLowerCase()!==q)||Number(!a.name.toLowerCase().startsWith(q))-Number(!b.name.toLowerCase().startsWith(q))||a.name.localeCompare(b.name)).slice(0,100);
  const quick=new Set();
  const addOption=t=>{const b=el('button','tag picker-chip','+ '+t.name);b.onclick=()=>flip(t.id);options.append(b)};
  if(field==='tags'&&!q){
    for(const [label,entries] of [['Recent',organization.recent||[]]]){
      const byId=new Map(candidates.map(v=>[v.id,v]));
      const rows=entries.map(t=>byId.get(t)).filter(t=>t&&!quick.has(tagKey(t.id))).slice(0,12);
      if(rows.length){options.append(el('span','picker-section-label',label));for(const t of rows){if(quick.has(tagKey(t.id)))continue;quick.add(tagKey(t.id));addOption(t)}}
    }
    if(quick.size)options.append(el('span','picker-section-label','All tags'));
  }
  for(const t of visible)if(!quick.has(tagKey(t.id)))addOption(t);
  const typed=$('picker-search').value.trim();
  if(field==='tags'&&typed&&!picker.catalogLoading&&!hasTag(catalog,typed)&&!hasTag(selected,typed)){
    const b=el('button','tag picker-chip create-tag','Create “'+typed+'”');b.onclick=()=>{if(selected.size>=500)return;catalog.push(typed);selected.add(typed);$('picker-search').value='';paintPicker()};options.append(b);
  }
  $('picker-feedback').textContent=field==='tags'&&typed&&hasTag(selected,typed)?'This tag is already selected.':field==='tags'&&typed&&canonicalTagName(typed,catalog)===null?'Choose an existing spelling.':picker.catalogLoading?'Checking the library tag list…':visible.length===100?'Search to narrow the results.':!options.children.length?'No matching options.':'';
  const save=$('picker-save');setAction(save,field,()=>[...selected],base,picker.id,picker.label);
  const onClick=save.onclick;save.onclick=e=>{if(sameField([...selected],base)){e.preventDefault();closeMetadataPicker();return}onClick(e)};
}
async function openMetadataPicker(field){
  if(!inlineAllowed())return;
  const x=detailRow,base=[...fieldValue(x,field)],epoch=++pickerEpoch;
  picker={id:x.id,label:x.name,field,base,selected:new Set(base),catalog:[...new Set([...allTags(),...base])],catalogLoading:field==='tags'};
  $('picker-title').textContent=field==='tags'?'Add tags':'Folder assignments';$('picker-search').placeholder=field==='tags'?'Search or create a tag…':'Search folders…';$('picker-search').value='';
  $('metadata-picker').showModal();paintPicker();
  if(field==='tags')try{
    const r=await fetch('/__eagle_mobile/tags');if(!r.ok)return;const data=await r.json();
    if(epoch!==pickerEpoch||!picker)return;
    picker.catalog=[...new Set([...picker.catalog,...(Array.isArray(data.tags)?data.tags:[]).filter(t=>typeof t==='string')])];paintPicker();
  }catch{}finally{if(epoch===pickerEpoch&&picker){picker.catalogLoading=false;paintPicker()}}
}
$('picker-search').oninput=paintPicker;
$('picker-close').onclick=$('picker-cancel').onclick=closeMetadataPicker;
$('metadata-picker').addEventListener('cancel',e=>{e.preventDefault();closeMetadataPicker()});
$('metadata-picker').addEventListener('click',e=>{if(e.target===$('metadata-picker'))closeMetadataPicker()});
window.eagleMobileInlineResult=async result=>{
  const pending=inlinePending;if(!pending||result?.requestId!==pending.requestId)return;
  clearTimeout(pending.timer);inlinePending=null;
  if(result.ok){
    textDrafts.delete(draftKey(pending.id,pending.field));
    // Ignore any detail response started before this edit was committed.
    if(detailRow?.id===pending.id)detailGen++;
    metadataRefreshPending=true;
    if(nativeStatus&&Number.isInteger(result.revision)&&result.revision>=(nativeStatus.editRevision??0)){
      const edits={...nativeStatus.edits};
      if(result.entry)edits[pending.id]=result.entry;else delete edits[pending.id];
      nativeStatus={...nativeStatus,edits,editRevision:result.revision};
    }
    if(picker?.id===pending.id&&picker.field===pending.field)closeMetadataPicker();
    if(detailRow?.id===pending.id){detailRow={...detailRow,[pending.field]:pending.value};updateDetail(detailRow);inlineFeedback('Saved locally.')}
    await refreshNativeStatus();
  }else{
    if(detailRow?.id===pending.id){paintMetadata(detailRow);inlineFeedback(result.error||'Could not save changes.')}
    if(picker?.id===pending.id){paintPicker();$('picker-feedback').textContent=result.error||'Could not save changes.'}
  }
};

function updateNativeDetail(){
  if(!nativeMode)return;
  $('trash-detail-actions').hidden=!viewingTrash()||!localTrashEnabled();
  $('people-item').hidden=true;
  if(viewingTrash()){for(const id of ['detail-offline','detail-edit-row','trash-item','detail-edit'])$(id).hidden=true;
    $('trash-detail-restore').setAttribute('aria-disabled',String(Boolean(orgPending||nativeStatus?.syncing||nativeStatus?.metadataBusy||!nativeStatus?.localTrashReady)));return}
  const x=items[index],has=localIds.has(x?.id);
  $('detail-offline').hidden=!x||!nativeStatus||!supported(x);
  const date=has&&nativeStatus?.time?new Date(nativeStatus.time).toLocaleString('en-US',{dateStyle:'short',timeStyle:'short'}):'';
  const status=$('detail-offline-status');status.replaceChildren(icon(standalone()?'library':has?'saved':'cloud'),el('span','',standalone()?'On this device':x?.localRestoredOnly?'Restored on this device · not in Eagle':has?'Saved offline'+(date?' · '+date:''):'Not saved offline'));status.classList.toggle('state-saved',has);
  const draft=nativeStatus?.edits?.[x?.id],editable=Boolean(nativeStatus?.editing&&x&&supported(x));
  $('detail-edit-row').hidden=!x||!draft;
  $('detail-edit-state').textContent=draft?(draft.conflict?'Conflict · review in Sync':'Pending synchronization'):'';
  const enabled=editable&&!nativeStatus?.metadataBusy&&!nativeStatus?.syncing;
  $('detail-edit').hidden=!draft?.conflict;
  nativeLink($('detail-edit'),'edit-item',x?[x.id]:[],'Resolve conflict',enabled);
  if(detailRow?.id===x?.id)paintMetadata(withEdits(detailRow));
  $('trash-item').hidden=!x||!trashWritable(x?[x.id]:[]);
  if(x)orgAction($('trash-item'),()=>makeTrashAction([x.id]));
  $('people-item').hidden=!manualLabels()||!has||!x;
  if(!$('people-item').hidden)nativeLink($('people-item'),'people',[x.id],'People & Characters',!nativeStatus.metadataBusy);
  $('ai-suggest').hidden=!nativeStatus?.localAI||!['jpg','jpeg','png'].includes(x?.ext)||x?.localRestoredOnly===true;
  if(!$('ai-suggest').hidden)nativeLink($('ai-suggest'),'ai-suggest',[x.id],'Suggest metadata',nativeStatus.online&&!nativeStatus.syncing);
  $('image-search').hidden=!nativeStatus?.imageSearch||!standalone()||!has||!imageExts.has(x?.ext);
  if(!$('image-search').hidden)nativeLink($('image-search'),'image-search',[x.id],'Reverse image search',!nativeStatus.syncing&&!nativeStatus.metadataBusy);
  $('original-file').hidden=!nativeStatus?.mediaHealth||!has;
  if(!$('original-file').hidden)nativeLink($('original-file'),'original-file',[x.id],'Original file',!nativeStatus.syncing&&!nativeStatus.metadataBusy);
  const imageTools=['jpg','jpeg','png'].includes(x?.ext);
  $('media-tools').hidden=!nativeStatus?.mediaTools||!has||!(imageTools||videoExts.has(x?.ext));
  if(!$('media-tools').hidden)nativeLink($('media-tools'),'media-tools',[x.id],imageTools?'Image tools':'Video tools',!nativeStatus.syncing&&!nativeStatus.metadataBusy);
  $('detail-offline-action').hidden=standalone()||Boolean(x?.localRestoredOnly);
  nativeLink($('detail-offline-action'),has?'remove-items':'add-items',x?[x.id]:[],has?'Remove Download':'Save offline',has?canRemove():canDownload());
}
function usbVisionLink(node,ids){
  const {libraryKey,metadataVersion}=nativeStatus;
  nativeLink(node,'usb-vision',ids,ids.length?'Auto Tagger · '+ids.length+' selected':'Local AI · USB setup',!galleryBusy&&!nativeStatus.syncing);
  const start=node.onclick;
  node.onclick=e=>{
    if(!nativeStatus?.usbVision||nativeStatus.libraryKey!==libraryKey||nativeStatus.metadataVersion!==metadataVersion||
       galleryBusy||nativeStatus.syncing||(ids.length&&(ids.length!==chosen.size||!ids.every(id=>chosen.has(id))))){
      e.preventDefault();return;
    }
    start(e);
    if(!e.defaultPrevented)pendingNativeAction={kind:'usb-vision',ids,libraryKey,metadataVersion};
  };
}
function updateBatchUndo(){
  const link=$('undo-batch'),receipt=nativeStatus?.batchUndo;
  link.hidden=!(standalone()&&nativeStatus.bulkMetadata&&nativeStatus.editing&&
    !nativeStatus.syncing&&!nativeStatus.inlineBusy&&!nativeStatus.metadataBusy&&
    receipt?.count>0&&receipt.version===nativeStatus.metadataVersion);
  link.onclick=null;
  if(link.hidden)return;
  const libraryKey=nativeStatus.libraryKey,version=receipt.version;
  actionIcon(link,'organize','Undo last batch · '+receipt.count+(receipt.count===1?' item…':' items…'));
  link.onclick=()=>{
    pendingNativeAction={kind:'undo-batch',libraryKey,version};
    closeActionMenus();
  };
}
function updateNativeUI(){
  updateBatchUndo();
  if($('folder-manager-dialog').open)renderFolderManager();
  $('tagger-lab').hidden=!(nativeMode&&nativeStatus?.taggerLab===true);
  if(!$('tagger-lab').hidden)nativeLink($('tagger-lab'),'tagger-lab',[],'Auto Tagger · Lab');
  const deviceLibrary=standalone()&&nativeStatus?.deviceAiStatus===true;
  const pcStatus=nativeStatus?.pcAiStatus===true;
  const pcLabel=pcStatus&&!nativeStatus.localAI?'Pairing unavailable':pcStatus&&!nativeStatus.online?'PC offline':'PC library';
  $('device-ai').hidden=!deviceLibrary&&!pcStatus&&!nativeStatus?.localAI;
  if(!$('device-ai').hidden)nativeLink($('device-ai'),deviceLibrary?'device-ai':'local-ai',[],
    deviceLibrary?'Local AI · Not paired':'Local AI · '+pcLabel);
  $('local-ai').hidden=!nativeStatus?.localAI;
  if(nativeStatus?.localAI)nativeLink($('local-ai'),'local-ai',[],'Local AI · Models and chat');
  $('media-diagnostics').hidden=!nativeStatus?.mediaDiagnostics;
  if(nativeStatus?.mediaDiagnostics)nativeLink($('media-diagnostics'),'media-diagnostics',[],'Media diagnostics');
  $('insights-health').hidden=!nativeStatus?.mediaHealth;
  if(nativeStatus?.mediaHealth)nativeLink($('insights-health'),'media-health',[],'Media health');
  if(!nativeMode)return;
  $('local-actions').hidden=$('local-import').hidden=!standalone();
  $('offline-filter-row').hidden=$('offline-only').hidden=offlineMode||!nativeStatus;
  $('offline-only').setAttribute('aria-pressed',String(offlineOnly));
  const selected=[...chosen],local=selected.filter(id=>localIds.has(id));
  const people=$('people-selection');
  people.hidden=true;people.onclick=null;people.removeAttribute('href');
  if(editMode&&manualLabels()&&selected.length>=1&&selected.every(id=>localIds.has(id)&&!trashHidden.has(id))){
    const {libraryKey,metadataVersion}=nativeStatus;
    people.hidden=false;
    const kind=selected.length===1?'people':'people-batch';
    nativeLink(people,kind,selected,'People & Characters',!galleryBusy&&!nativeStatus.metadataBusy);
    const start=people.onclick;
    people.onclick=e=>{
      if(selected.length>100){e.preventDefault();setStatus('Choose up to 100 items for labels.');return}
      if(!manualLabels()||nativeStatus.libraryKey!==libraryKey||nativeStatus.metadataVersion!==metadataVersion||
        galleryBusy||selected.length!==chosen.size||!selected.every(id=>chosen.has(id))){e.preventDefault();return}
      start(e);
      if(!e.defaultPrevented)pendingNativeAction={kind,ids:selected,libraryKey,metadataVersion};
    };
  }
  const review=$('ai-review');
  review.hidden=true;review.onclick=null;review.removeAttribute('href');
  if(editMode&&nativeStatus?.usbVision&&nativeStatus.editing&&standalone()&&selected.length>=1&&selected.length<=4&&
     !selected.some(isRestoredOnly)&&selected.every(id=>items.some(x=>x.id===id&&!x.localRestoredOnly&&
       ['jpg','jpeg','png','gif','mp4','m4v','mov','webm'].includes(x.ext)))){
    review.hidden=false;
    usbVisionLink(review,selected);
  }
  if(editMode&&nativeStatus?.aiReview&&nativeStatus.localAI&&nativeStatus.online&&!offlineMode&&!standalone()&&
      selected.length>=2&&selected.length<=4&&!selected.some(isRestoredOnly)&&selected.every(id=>items.some(x=>x.id===id&&!x.localRestoredOnly&&['jpg','jpeg','png'].includes(x.ext)))){
    const libraryKey=nativeStatus.libraryKey;
    review.hidden=false;
    nativeLink(review,'ai-review',selected,'Review '+selected.length+' with local AI',!galleryBusy&&!nativeStatus.syncing);
    const start=review.onclick;
    review.onclick=e=>{
      if(!nativeStatus?.online||nativeStatus.libraryKey!==libraryKey||nativeStatus.syncing||galleryBusy||
          selected.length!==chosen.size||!selected.every(id=>chosen.has(id))){e.preventDefault();return}
      start(e);
      if(!e.defaultPrevented)pendingNativeAction={kind:'ai-review',ids:selected,libraryKey};
    };
  }
  $('bulk-tags-open').hidden=!nativeStatus?.editing||!selected.length||selected.some(isRestoredOnly);
  $('paste-selection-tags').hidden=!nativeStatus?.editing||!selected.length||!copiedTags.length||selected.some(isRestoredOnly);
  $('bulk-metadata-open').hidden=!standalone()||!nativeStatus.bulkMetadata||!nativeStatus.editing||!selected.length;
  const repeat=$('bulk-metadata-open').hidden?null:repeatMetadata();
  $('bulk-repeat').hidden=!repeat;
  if(repeat)$('bulk-repeat').textContent=repeat.label;
  $('download-selection').hidden=standalone()||!nativeStatus||offlineMode||selected.some(isRestoredOnly);
  $('remove-offline-selection').hidden=standalone()||!nativeStatus||!local.length||selected.some(isRestoredOnly);
  $('trash-selection').hidden=!trashWritable(selected)||!selected.length;
  orgAction($('trash-selection'),()=>makeTrashAction(selected));
  nativeLink($('download-selection'),'add-items',selected,'Save offline',!!selected.length&&canDownload()&&!galleryBusy);
  nativeLink($('remove-offline-selection'),'remove-items',local,'Remove Download',!!local.length&&canRemove()&&!galleryBusy);
  for(const n of $('gallery').children)updateTileStatus(n);
  updateNativeDetail();
}
function renderLibrarySwitcher(status){
  const node=$('library-switcher');
  node.hidden=!status.libraryName||!status.libraryKey;
  if(node.hidden)return;
  const state=status.standalone?'On this device':offlineMode?'Offline':status.online?'Live':status.time||status.ids.length?'Offline':'Unavailable';
  const info=el('small');info.append(el('span','library-state',state));
  if(status.time>0&&!status.standalone){
    const date=new Date(status.time);
    const detail=date.getFullYear()===new Date().getFullYear()?{hour:'2-digit',minute:'2-digit'}:{year:'numeric'};
    const time=date.toLocaleString('en-GB',{day:'numeric',month:'short',...detail});
    info.append(el('span','',' · Synced '+time));
  }
  const copy=el('span');copy.append(el('strong','',status.libraryName),info);
  node.dataset.state=state;
  node.replaceChildren(icon('library'),copy,icon('next'));
  nativeLink(node,'libraries',[],'Manage libraries, '+status.libraryName+', '+info.textContent);
}
async function refreshNativeStatus(){
  if(!nativeMode)return;
  const epoch=++nativeStatusEpoch;
  try{
    const r=await fetch('/__eagle_mobile/status');if(!r.ok)return;
    const next=await r.json();if(epoch!==nativeStatusEpoch||!Array.isArray(next.ids))return;
    if(nativeStatus?.libraryKey&&next.libraryKey!==nativeStatus.libraryKey){shortlist.reset();insights.update(null);discardFeed();fixedDetached=true;if($('gallery-dialog').open)$('gallery-dialog').close();return}
    if(next.libraryName&&!next.libraryKey)return;
    if(Number.isInteger(next.editRevision)&&next.editRevision<(nativeStatus?.editRevision??0))return;
    if(orderScope===null&&next.libraryKey){
      orderScope=next.libraryKey;
      customOrder=readOrder(storage,orderScope,next.legacyLibrary===true);
    }
    renderLibrarySwitcher(next);
    const changed=next.ids.length!==localIds.size||next.ids.some(id=>!localIds.has(id));
    const organizationChanged=!!nativeStatus&&(next.online!==nativeStatus.online||next.editing!==nativeStatus.editing||next.tagOrganization!==nativeStatus.tagOrganization||nativeStatus.metadataBusy&&!next.metadataBusy);
    const metaChanged=!!nativeStatus&&(next.metadataVersion!==nativeStatus.metadataVersion||next.editRevision!==nativeStatus.editRevision);
    const newTrashHidden=new Set(next.trashHidden||[]),trashChanged=newTrashHidden.size!==trashHidden.size||[...newTrashHidden].some(id=>!trashHidden.has(id));
    if(metaChanged||trashChanged||JSON.stringify(next.restoredIds||[])!==JSON.stringify(nativeStatus?.restoredIds||[]))invalidateRestoredApi();
    if(changed||metaChanged||trashChanged||next.standalone!==nativeStatus?.standalone||
        next.offlineIndexReady!==nativeStatus?.offlineIndexReady)shortlist.reset();
    insights.update(next,changed||metaChanged||trashChanged||nativeStatus?.online!==next.online||
      nativeStatus?.syncing!==next.syncing||nativeStatus?.offlineIndexReady!==next.offlineIndexReady||
      nativeStatus?.ready!==next.ready||nativeStatus?.libraryName!==next.libraryName);
    nativeStatus=next;localIds=new Set(next.ids);trashHidden=newTrashHidden;videoPreviews.refresh();trashVideoPreviews.refresh();if(organizationChanged&&!$('app').hidden)refreshOrganization();
    if((feedRequest?.profile?.fixed||feedReturn?.profile?.fixed)&&
        (changed||trashChanged||!fixedLibrary())){
      cancelFeedRequest();
      if(feedReturn)feedReturn.invalidated=true;
      mediaFeed.close();
    }
    const activeVideo=$('detail').open&&$('media').querySelector('video');
    if(!viewingTrash()&&!items[index]?.localRestoredOnly&&next.videoFrames&&activeVideo&&activeVideo.paused&&!preferences.videoAutoplay&&!activeVideo.hasAttribute('poster')&&!activeVideo.dataset.played&&activeVideo.currentTime<=.1)
      activeVideo.poster='/__eagle_mobile/frame/'+items[index].id;
    if(offlineMode&&(metaChanged||trashChanged||!offlineApiPromise||next.edits&&Object.keys(next.edits).length))offlineApiPromise=null;
    if((metaChanged||trashChanged)&&!$('app').hidden){
      refreshOrganization();
      if($('detail').open&&viewingTrash())metadataRefreshPending=true;
      else if($('detail').open&&items[index]){metadataRefreshPending=true;readFullDetail(items[index]);}
      else if(mediaFeed.opened||mediaWall.opened)metadataRefreshPending=true;
      else refreshMetadataGallery();
    }
    if(!$('app').hidden){renderFilters();updateNativeUI();if(changed&&offlineOnly){if($('detail').open||mediaFeed.opened||mediaWall.opened)nativeRefreshPending=true;else reload({keepSelection:true})}}
  }catch{}
}
if(nativeMode){
  window.eagleMobileRefreshStatus=refreshNativeStatus;
  window.eagleMobilePlaybackActive=active=>{
    playbackActive=!!active;galleryAnimations.refresh();syncGifVisibility();
    if(!playbackActive)cancelFeedRequest();
    // Capture the active feed clip before the host pauses a fallback decoder.
    mediaFeed.setActive(playbackActive);nativeVideo.setActive(playbackActive);
    refreshWake();videoPreviews.refresh();trashVideoPreviews.refresh();
  };
  window.eagleMobileMetadataChanged=async()=>{await refreshNativeStatus();if($('detail').open&&viewingTrash())metadataRefreshPending=true;
      else if($('detail').open&&items[index]){metadataRefreshPending=true;readFullDetail(items[index]);}else if(mediaFeed.opened)metadataRefreshPending=true;else if(!mediaWall.opened&&!$('app').hidden)refreshMetadataGallery();};
  window.eagleMobileOrganizationResult=organizationResult;
  window.wingShelfPeople=(library,ids)=>{
    if(!manualLabels()||nativeStatus.libraryKey!==library||!$('insights-dialog').open||selectionView||
       galleryBusy||loadingPromise||!Array.isArray(ids)||!ids.length||ids.length>1000||
       !ids.every(id=>localIds.has(id)&&!trashHidden.has(id)))return false;
    insights.close();cancelPendingSearch();
    enterTemporaryGallery(ids,'People & Characters',true,null,activeFilter());
    return true;
  };
  window.eagleMobileTakeAction=()=>{const result=pendingNativeAction;pendingNativeAction=null;return result};
}

async function remoteApi(url,options){
  const r=await fetch(url,options),data=await r.json();
  if(!r.ok){if(r.status===401&&url!=='/api/login')showLogin();throw Error(data.error||'Request failed.')}
  // Older Connect servers silently discard unknown orientation values.
  if(url.startsWith('/api/items?')||url.startsWith('/api/item-ids?')){
    const query=new URLSearchParams(url.slice(url.indexOf('?')+1)),ratio=query.get('orientation');
    if(query.has('field')&&data.appliedField!==query.get('field'))
      throw Error('Connect did not confirm the search field. Reload or update Connect.');
    if(query.has('missingSource')||query.has('missingDescription')){
      for(const key of ['missingSource','missingDescription'])if(data.appliedMetadata?.[key]!==query.has(key))
        throw Error('Connect did not confirm the metadata filters. Reload or update Connect.');
    }
    if(query.has('maxWidth')||query.has('maxHeight')){
      for(const key of ['maxWidth','maxHeight'])if(data.appliedBounds?.[key]!==(query.get(key)||''))
        throw Error('Connect did not confirm the dimension limits. Reload or update Connect.');
    }
    if(ratio?.includes(':')&&data.appliedRatio!==ratio)throw Error('Connect did not confirm the exact ratio. Reload or update Connect.');
  }
  return data;
}
async function restoredOverlay(){
  if(!restoredApiPromise){
    const pending=remoteApi('/__eagle_mobile/restored').then(s=>createLiveRestoredApi({...s,items:s.items.map(withEdits)},remoteApi,new Set(trashHidden)));
    restoredApiPromise=pending;
    pending.catch(()=>{if(restoredApiPromise===pending)invalidateRestoredApi()});
  }
  const pending=restoredApiPromise,overlay=await pending;
  if(restoredApiPromise===pending)restoredOnlyIds=overlay.ids;
  return overlay;
}
async function api(url,options){
  if(localTrashEnabled()&&url.startsWith('/api/trash')){
    const r=await fetch(url,options);if(!r.ok)throw Error('Local Trash unavailable.');return r.json();
  }
  if(offlineMode){
    if(!offlineApiPromise)offlineApiPromise=fetch('/api/offline/snapshot').then(r=>{if(!r.ok)throw Error('No offline copy available.');return r.json()}).then(snapshot=>createOfflineApi({...snapshot,items:snapshot.items.filter(x=>!trashHidden.has(x.id)).map(withEdits)}));
    return (await offlineApiPromise)(url,options);
  }
  if(localTrashEnabled()&&nativeStatus?.restoredIds?.length&&/^\/api\/(catalog|item-ids|items(?:-by-id)?|item\/)/.test(url)){
    if(url.startsWith('/api/catalog')){await remoteApi(url,options);invalidateRestoredApi();url='/api/catalog';}
    const overlay=await restoredOverlay(),data=await overlay.api(url,options);
    if(data.items)data.items=data.items.map(withEdits);
    return data.id?withEdits(data):data;
  }
  if(localTrashEnabled()&&trashHidden.size){
    const u=new URL(url,location.href);
    if(u.pathname==='/api/items'){
      const params=new URLSearchParams(u.search);params.delete('offset');params.delete('limit');
      const result=await remoteApi('/api/item-ids?'+params,options);
      const ids=result.ids.filter(id=>!trashHidden.has(id)),offset=Math.max(0,Number(u.searchParams.get('offset'))||0),limit=Math.min(100,Math.max(1,Number(u.searchParams.get('limit'))||60));
      const page=ids.slice(offset,offset+limit);
      const data=page.length?await api('/api/items-by-id?'+new URLSearchParams({ids:page.join(',')})):{items:[]};
      return {total:ids.length,items:data.items};
    }
    if(u.pathname.startsWith('/api/item/')&&trashHidden.has(u.pathname.split('/').pop()))throw Error('Media is in local Trash or excluded.');
  }
  const data=await remoteApi(url,options);
  if(nativeMode&&data?.items&&!url.startsWith('/api/trash'))data.items=data.items.filter(x=>!trashHidden.has(x.id)).map(withEdits);
  if(localTrashEnabled()&&Array.isArray(data?.ids))data.ids=data.ids.filter(id=>!trashHidden.has(id));
  if(nativeMode&&data?.id&&!url.startsWith('/api/trash'))return withEdits(data);
  return data;
}
async function refreshMetadataGallery(force=false){
  // A metadata edit can remove rows from a filtered gallery. Never carry hidden IDs into another batch.
  if(chosen.size&&hasFilter(activeFilter())){chosen.clear();updateSelectionUI()}
  if(offlineMode)offlineApiPromise=null;
  try{const c=await api('/api/catalog'+(force&&!offlineMode?'?refresh=1':''));folders=c.folders;tags=c.tags;if(folder&&!folders.some(f=>f.id===folder))setActiveFilter({...activeFilter(),folder:''});renderFilters();if($('folder-manager-dialog').open)renderFolderManager();await reload({keepSelection:true});}catch(e){setStatus(e.message);}
}
function setStatus(s){$('status').textContent=s}
function viewerStatus(text='',timeout=0){clearTimeout(viewerStatusTimer);$('viewer-status').textContent=text;$('viewer-status').hidden=!text;if(text&&timeout)viewerStatusTimer=setTimeout(()=>viewerStatus(),timeout)}
function showApp(){$('boot').hidden=true;$('login').hidden=true;$('app').hidden=false}
function setPasswordVisible(visible){
  $('password').type=visible?'text':'password';
  $('toggle-password').setAttribute('aria-pressed',String(visible));
  const label=visible?'Hide password':'Show password';
  $('toggle-password').setAttribute('aria-label',label);
  $('toggle-password').title=label;
  $('eye-slash').toggleAttribute('hidden',!visible);
}
function showLogin(){
 copiedTags=[];pasteIds=[];trashChosen.clear();trashHidden.clear();invalidateRestoredApi();collapsedFolders.clear();decorations=normalizeDecorations();startupApplied=false;hideSearchSuggestions();
  generation++;detailGen++;connectionEpoch++;
  cancelPendingSearch();loadingPromise=null;
  closeDetail(false);closeConnection();closeSettings();closeActionMenus();closeSidebar();mediaWall.close();discardFeed();
  $('app').hidden=true;$('gallery').replaceChildren();$('tags').replaceChildren();$('folders').replaceChildren();
  items=[];folders=[];tags=[];total=0;folder=query='';type='all';searchExtras=normalizeFilter();profiles=[];createdRule=null;searchRevision=null;searchesLoaded=false;orgEpoch++;organization={groups:[],counts:{}};
  resetGalleryMode();viewIds=null;galleryBusy=false;orderReady=false;shuffled=false;
  $('search').value='';syncSearchField();
  $('boot').hidden=true;$('login').hidden=false;$('password').value='';setPasswordVisible(false);$('password').focus();
}
function closeSidebar(){$('sidebar').classList.remove('open');document.body.classList.remove('drawer-open');$('sidebar-backdrop').hidden=true}
function closeActionMenus(){let closed=closeHelp();if(insights.close())closed=true;if($('shortlist').open){shortlist.close();closed=true}if($('trash-dialog').open){trashEpoch++;trashRows=[];$('trash-list').replaceChildren();trashVideoPreviews.refresh();}for(const id of ['filter-dialog','gallery-dialog','saved-dialog','tag-manager-dialog','bulk-metadata-dialog','bulk-tags-dialog','folder-manager-dialog','folder-edit-dialog','folder-appearance-dialog','paste-tags-dialog','trash-dialog'])if($(id).open){$(id).close();closed=true}return closed}
function openActionMenu(id){commitSearch();hideSearchSuggestions();closeActionMenus();closeSidebar();$(id).showModal()}
const pureGallery=()=>!preferences.showFormat&&!preferences.showSync&&!preferences.showTitle&&!preferences.showTags;
function renderActiveFilters(){
  const active=$('active-filters');active.replaceChildren();
  const chip=(label,clear)=>{const b=el('button','filter-chip');b.type='button';b.append(el('span','',label),icon('close'));b.setAttribute('aria-label','Remove '+label);b.onclick=()=>{applyPendingSearch();clear();renderFilters();reload()};active.append(b)};
  const f=activeFilter();
  if(activeType()!=='all')chip({image:'Images',gif:'GIFs',video:'Videos',other:'Other'}[activeType()],()=>{if(selectionView)selectionView.type='all';else type='all'});
  for(const t of f.include)chip(t,()=>setActiveFilter({...activeFilter(),include:f.include.filter(x=>x!==t)}));
  for(const t of f.exclude)chip('Not '+t,()=>setActiveFilter({...activeFilter(),exclude:f.exclude.filter(x=>x!==t)}));
  if(f.match==='any'&&f.include.length>1)chip('Any tag',()=>setActiveFilter({...activeFilter(),match:'all'}));
  if(f.field)chip('Search in '+fieldLabels[f.field],()=>setActiveFilter({...activeFilter(),field:''}));
  if(f.untagged)chip('Untagged',()=>setActiveFilter({...activeFilter(),untagged:false}));
  if(f.missingSource)chip('Missing source link',()=>setActiveFilter({...activeFilter(),missingSource:false}));
  if(f.missingDescription)chip('Missing description',()=>setActiveFilter({...activeFilter(),missingDescription:false}));
  if(f.uncategorized)chip('No folders',()=>setActiveFilter({...activeFilter(),uncategorized:false}));
  for(const [k,l] of [['extension','Format'],['orientation',f.orientation.includes(':')?'Ratio':'Orientation'],['minWidth','Width ≥'],['minHeight','Height ≥'],['maxWidth','Width ≤'],['maxHeight','Height ≤']])if(f[k])chip(l+' '+f[k],()=>setActiveFilter({...activeFilter(),[k]:''}));
  if(f.days)chip(periodLabel(f.days),()=>setActiveFilter({...f,days:undefined,from:'',to:''}));
  for(const [k,l] of [['minRating','Stars ≥'],['maxRating','Stars ≤'],['minSize','MiB ≥'],['maxSize','MiB ≤'],['from','Imported from'],['to','Imported through']])if(f[k]!==''&&!(f.days&&(k==='from'||k==='to')))chip(l+' '+f[k],()=>setActiveFilter({...activeFilter(),[k]:''}));
  if(offlineOnly)chip('Offline only',()=>{offlineOnly=false;nativeRefreshPending=false});
  $('clear').hidden=!hasFilter(f);
  active.hidden=!active.children.length;
  const count=active.children.length+Number(!!f.folder);
  $('search-filter-count').hidden=!count;$('search-filter-count').textContent=String(count);
  $('filter-open').classList.toggle('has-filters',!!count);
  $('filter-open').setAttribute('aria-label',count?'Filters, '+count+' active':'Filters');
  $('offline-only').setAttribute('aria-pressed',String(offlineOnly));
}
const activeQuery=()=>selectionView?selectionView.query:query;
const activeType=()=>selectionView?selectionView.type:type;
function activeFilter(){return normalizeFilter({...((selectionView?selectionView.searchExtras:searchExtras)||{}),q:activeQuery(),folder:selectionView?selectionView.folder:folder,type:activeType(),offlineOnly})}
function setActiveFilter(raw){
  cancelPendingSearch();
  const f=normalizeFilter(raw);
  if(selectionView){Object.assign(selectionView,{query:f.q,folder:f.folder,type:f.type,searchExtras:f})}
  else {query=f.q;folder=f.folder;type=f.type;searchExtras=f}
  offlineOnly=f.offlineOnly;syncSearchField();
}
function updateFilter(raw){applyPendingSearch();setActiveFilter({...activeFilter(),...raw});renderFilters();reload();}
function historyKey(){return 'ws-search-history:'+ (nativeStatus?.libraryKey||'test')}
function historyRows(){if(!preferences.rememberHistory||(nativeMode&&!nativeStatus))return [];try{return normalizeHistory(JSON.parse(storage.getItem(historyKey())||'[]'))}catch{return []}}
function putHistory(rows){if(nativeMode&&!nativeStatus)return false;try{storage.setItem(historyKey(),JSON.stringify(normalizeHistory(rows)));return true}catch{return false}}
function recordHistory(q=activeQuery()){if(preferences.rememberHistory&&!selectionView&&q.trim())putHistory([q,...historyRows()])}
function hideSearchSuggestions(){$('search-suggestions').hidden=true}
function renderHistory(){
 const list=$('search-history'),saved=$('suggested-saved'),q=$('search').value.trim().toLowerCase();
 list.replaceChildren();saved.replaceChildren();
 const rows=historyRows();$('history-clear').hidden=!rows.length;
 for(const text of rows.filter(t=>!q||t.toLowerCase().includes(q)).slice(0,6)){
  const row=el('div','suggestion-row'),b=el('button','suggestion-query');b.append(icon('search'),el('span','',text));
  b.onclick=()=>{hideSearchSuggestions();updateFilter({q:text});recordHistory(text);$('search').blur()};
  const remove=el('button','info-btn');iconButton(remove,'close');remove.setAttribute('aria-label','Remove recent search '+text);
  remove.onclick=()=>{putHistory(rows.filter(t=>t!==text));renderHistory()};
  row.append(b,remove);list.append(row)
 }
 if(!list.children.length)list.append(el('p','muted',preferences.rememberHistory?'No matching recent searches.':'Search history is disabled.'));
 const matches=profiles.filter(p=>!q||p.name.toLowerCase().includes(q)).slice(0,6);
 if(matches.length&&!selectionView){saved.append(el('h3','','Saved searches'));for(const p of matches){
  const b=el('button','suggestion-query');b.append(icon(p.favorite?'star':'search'),el('span','',p.name));b.onclick=()=>{hideSearchSuggestions();loadProfile(p);$('search').blur()};saved.append(b)
 }}
}
function clearHistory(){const ok=putHistory([]);renderHistory();$('history-settings-status').textContent=ok?'Recent searches cleared.':'Search history could not be saved.'}
$('history-clear').onclick=$('settings-clear-history').onclick=clearHistory;
$('suggestions-close').onclick=()=>{hideSearchSuggestions();$('search').blur()};

function cancelPendingSearch(){clearTimeout(searchTimer);searchTimer=null}
function updateSearchClear(){$('search-clear').hidden=!$('search').value}
function applyPendingSearch(){
  const next=$('search').value,changed=searchTimer!==null||next!==activeQuery();
  cancelPendingSearch();
  if(selectionView)selectionView.query=next;else query=next;
  updateSearchClear();
  return changed;
}
function commitSearch(){
  if(!applyPendingSearch())return;
  renderFilters();reload();
}
function queueSearch(){
  updateSearchClear();
  if(document.activeElement===$('search')){if($('search').value.trim())hideSearchSuggestions();else{renderHistory();$('search-suggestions').hidden=false}}
  if(searchTimer===null&&$('search').value===activeQuery())return;
  // Invalidate outstanding item requests as soon as the draft changes,
  // not when the debounce ends. Until then old tiles cannot be acted on.
  generation++;loadingPromise=null;galleryDrag.cancel();
  galleryBusy=true;$('more').disabled=true;updateSelectionUI();
  cancelPendingSearch();
  searchTimer=setTimeout(commitSearch,200);
}
function navigateLibrary(patch={}){hideSearchSuggestions();if(!selectionView)resetGalleryMode();setActiveFilter({...normalizeFilter(),...patch});closeSidebar();renderFilters();reload()}
function selectFolder(id){navigateLibrary({folder:id})}
function selectTag(t,mode='include'){
  if(!validFilterTag(t)){setStatus('This tag cannot be used as a filter.');return}
  if(!selectionView)resetGalleryMode();applyPendingSearch();setActiveFilter(setTag(activeFilter(),t,mode));renderFilters();reload();
}
function syncSearchField(){
  if($('search').value!==activeQuery())$('search').value=activeQuery();
  updateSearchClear();
  const field=activeFilter().field;
  $('search').placeholder=field==='website'?'example.com':field?'Search in '+fieldLabels[field]:selectionView?'Search this gallery':'Search library';
  $('search').setAttribute('aria-label',field?'Search in '+fieldLabels[field]:selectionView?'Search temporary gallery':'Search library');
}
function renderFilters(){
  $('folders').replaceChildren();
  const nav=$('library-links'),current=activeFilter();nav.replaceChildren();
  const shortcuts={all:['All media','library',{},!hasFilter(current)],offline:['Offline library','saved',{offlineOnly:true},current.offlineOnly],untagged:['Untagged media','folder',{untagged:true},current.untagged],uncategorized:['Uncategorized media','archive',{uncategorized:true},current.uncategorized],trash:['Trash','remove',{},false]};
  for(const key of shortcutKeys(preferences.sidebarOrder,nativeMode,standalone())){
    if(preferences.sidebarHidden.includes(key))continue;
    const [label,symbol,patch,selected]=shortcuts[key];
    const b=el('button','folder'+(selected?' selected':''));b.append(icon(symbol),el('span','folder-name',label));b.onclick=key==='trash'?openTrash:()=>navigateLibrary(patch);nav.append(b);
  }
  renderQuickAccess();
  renderSavedNav();
  $('folder-create-root').disabled=!folderWritable();
  const parents=new Map(folders.map(f=>[f.id,f.parentId]));
  const hasChildren=new Set(folders.map(f=>f.parentId).filter(Boolean));
  const hiddenByParent=f=>{const visited=new Set();let parent=f.parentId;while(parent&&!visited.has(parent)){if(collapsedFolders.has(parent))return true;visited.add(parent);parent=parents.get(parent)}return false};
  for(const f of folders){
    if(hiddenByParent(f))continue;
    const b=el('button','folder'+(activeFilter().folder===f.id?' selected':''));
    const copy=el('span','folder-copy');copy.append(el('span','folder-name',f.name));
    b.append(folderIcon(f.id),copy);b.onclick=()=>selectFolder(f.id);
    const row=el('div','folder-row');row.style.setProperty('--folder-depth',String(Math.min(f.depth||0,5)));
    if(hasChildren.has(f.id)){
      const toggle=el('button','folder-expand',collapsedFolders.has(f.id)?'▸':'▾');
      toggle.setAttribute('aria-label',(collapsedFolders.has(f.id)?'Expand ':'Collapse ')+f.name);
      toggle.setAttribute('aria-expanded',String(!collapsedFolders.has(f.id)));toggle.onclick=()=>{if(collapsedFolders.has(f.id))collapsedFolders.delete(f.id);else collapsedFolders.add(f.id);renderFilters()};row.append(toggle)
    }else row.append(el('span','folder-expand-spacer'));
    row.append(b);
    if(nativeMode&&nativeStatus&&!standalone()){
      const count=Number(nativeStatus.folders?.[f.id]||0);
      const full=offlineMode?count>0:Number.isFinite(f.count)&&f.count>0&&count>=f.count;
      const state=full?'saved':count?'partial':'cloud';
      const sub=el('small','folder-local');sub.className+=' state-'+state;
      sub.append(icon(state));
      const info=folderLocalLabel(count,f.count,nativeStatus.time,offlineMode);
      const countText=count?(offlineMode||!Number.isFinite(f.count)?count+' saved':count+' / '+f.count+' saved'):Number.isFinite(f.count)?'0 / '+f.count+' saved':'Not saved offline';
      sub.append(el('span','folder-local-label',countText));
      sub.title=info;copy.append(sub);
      if(!offlineMode&&(!count||!Number.isFinite(f.count)||count<f.count))row.append(nativeLink(el('a','folder-action'),'add-folder',[f.id],'Save folder offline · '+f.name,canDownload(),true));
      if(count)row.append(nativeLink(el('a','folder-action folder-remove'),'remove-folder',[f.id],'Remove Download · '+f.name,canRemove(),true));
      $('folders').append(row);
    }else $('folders').append(row);
  }
  renderTagTree();renderSearchControls();
  for(const b of $('filters').querySelectorAll('button')){
    b.classList.toggle('selected',activeType()===b.dataset.type);b.setAttribute('aria-pressed',String(activeType()===b.dataset.type));
  }
  const f=selectionView?selectionView.folder:folder;
  const focus=activeFilter();const title=selectionView?(selectionView.groupName||'Temporary gallery'):(folders.find(row=>row.id===folder)?.name||(focus.offlineOnly?'Offline library':focus.untagged?'Untagged':focus.uncategorized?'Uncategorized media':focus.include.length===1&&!focus.exclude.length?focus.include[0]:focus.minRating==='5'?'5-star media':'All media'));
  $('heading').textContent=title+(selectionView&&f?' · '+(folders.find(row=>row.id===f)?.name||'Folder'):'');
  renderActiveFilters();
}
async function initialize(refresh=false){
  if(!selectionView)resetGalleryMode();showApp();setStatus('Reading library …');
  try{
    const c=await api('/api/catalog'+(refresh?'?refresh=1':''));
    folders=c.folders;tags=c.tags;
    await refreshOrganization(refresh);
    if(!startupApplied){startupApplied=true;const patches={offline:{offlineOnly:nativeMode&&!standalone()},untagged:{untagged:true},uncategorized:{uncategorized:true}};
     if(preferences.startup!=='all')setActiveFilter({...normalizeFilter(),...patches[preferences.startup]})}
    renderFilters();await reload();
  }catch(e){setStatus(e.message)}
}
function setTileImage(thumb,x){
  thumb.querySelector('img,.fallback')?.remove();
  const img=el('img');img.loading='lazy';img.decoding='async';img.alt='';img.draggable=false;
  if(x.width&&x.height){img.width=x.width;img.height=x.height;}
  img.onerror=()=>{
    if(img.parentNode!==thumb)return;
    if(galleryAnimations.missingStill(img)){img.alt=x.ext.toUpperCase()+' · Open to view';return}
    img.replaceWith(el('div','fallback',x.ext.toUpperCase()+(x.ext==='gif'&&!preferences.gifGallery?' · Still preview unavailable':' · Preview unavailable')));
  };
  thumb.prepend(img);
  if(videoExts.has(x.ext)){videoPreviews.watch(thumb,x,img);img.src=mediaAsset(x,'poster');}else if(x.ext==='gif'&&preferences.gifGallery){
    galleryAnimations.watch(img,mediaAsset(x,'thumb'),mediaAsset(x,'poster'));
  }else if(x.ext==='webp'&&standalone()&&preferences.gifGallery){
    galleryAnimations.watch(img,mediaAsset(x,'media'),mediaAsset(x,'thumb'));
  }else img.src=gifGallerySource(x,preferences);
}
function updateTileStatus(card){
  const mark=card.querySelector('.tile-offline');if(!mark)return;
  const local=localIds.has(card.dataset.itemId);
  mark.hidden=standalone()||!preferences.showSync||!nativeStatus?.ready;
  if(mark.dataset.state===(local?'saved':'cloud'))return;
  mark.dataset.state=local?'saved':'cloud';
  mark.classList.toggle('is-local',local);
  mark.title=local?'Saved offline':'Available online only';
  mark.setAttribute('aria-label',mark.title);mark.setAttribute('role','img');
  iconButton(mark,local?'saved':'cloud');
}
function updateTileMetadata(card){
  const format=card.querySelector('.format'),title=card.querySelector('.tile-title'),tags=card.querySelector('.tile-tags'),copy=card.querySelector('.tile-copy');
  if(format)format.hidden=!preferences.showFormat;
  if(title)title.hidden=!preferences.showTitle;
  if(tags)tags.hidden=!preferences.showTags||!tags.textContent;
  if(copy)copy.hidden=(!title||title.hidden)&&(!tags||tags.hidden);
  updateTileStatus(card);
}
function tile(x){
  const card=el('div','tile');card.dataset.itemId=x.id;
  const hit=el('button','tile-hit');hit.setAttribute('aria-label',x.name);hit.onclick=()=>{
    if(galleryBusy)return;
    if(editMode){if(chosen.has(x.id))chosen.delete(x.id);else chosen.add(x.id);haptic();updateSelectionUI();return}
    openDetail(items.findIndex(i=>i.id===x.id));
  };
  const thumb=el('div','thumb');setTileImage(thumb,x);
  if(x.ext)thumb.append(el('span','format',x.ext.toUpperCase()));
  if(nativeMode&&supported(x)){const mark=el('span','tile-offline');mark.hidden=true;thumb.append(mark);if(x.localRestoredOnly){const badge=el('span','restored-badge','Local');badge.title='Restored on this device';thumb.append(badge)}}
  const marker=el('span','tile-select');marker.hidden=true;thumb.append(marker);
  const copy=el('div','tile-copy');copy.append(el('strong','tile-title',x.name||'Untitled'),el('span','tile-tags',x.tags.join(' · ')));
  hit.append(thumb,copy);
  card.append(hit);updateTileMetadata(card);return card;
}
function filterParams(sort=preferences.sort){return encodeFilter(activeFilter(),sort==='custom'?'import-desc':sort)}
async function filteredData(sort=preferences.sort,f=activeFilter(),options){
 const data=await api('/api/item-ids?'+encodeFilter(f,sort==='custom'?'import-desc':sort),options);
 const edited=Object.keys(nativeStatus?.edits||{});
 if(!offlineMode&&edited.length&&hasFilter(f)){
  const rows=await rowsForIds(edited,options),pred=makePredicate(f),known=new Map(rows.map(x=>[x.id,x]));
  const ids=data.ids.filter(id=>!known.has(id)||pred(known.get(id))),seen=new Set(ids);
  for(const row of rows)if(!seen.has(row.id)&&pred(row))ids.push(row.id);
  return {...data,ids};
 }
 return data;
}
async function filteredSelectionIds(options){
  const view=selectionView;if(!view)return [];
  const keepSelectionOrder=view.sort==='selection';
  if(keepSelectionOrder&&!hasFilter(activeFilter()))return limitLocal([...view.ids]);
  const data=await filteredData(keepSelectionOrder?'import-desc':view.sort,activeFilter(),options);
  return limitLocal(restrictIds(view.ids,data.ids,{keepSelectionOrder}));
}
async function idsForFilter({fresh=false,signal}={}){
  if(viewIds&&!fresh)return [...viewIds];
  const options=signal?{signal}:undefined;
  if(selectionView)return filteredSelectionIds(options);
  return limitLocal((await filteredData(preferences.sort,activeFilter(),options)).ids);
}
async function rowsForIds(ids,options){
  if(!ids.length)return [];
  const result=[];
  // Bound requests to a usual page of metadata, even for large selections.
  for(let i=0;i<ids.length;i+=60){
    const data=await api('/api/items-by-id?'+new URLSearchParams({ids:ids.slice(i,i+60).join(',')}),options);
    result.push(...data.items);
  }
  return result;
}
function renderTiles(){
  const nodes=new Map([...$('gallery').children].map(n=>[n.dataset.itemId,n]));
  const frag=document.createDocumentFragment();
  for(const x of items){frag.append(nodes.get(x.id)||tile(x));nodes.delete(x.id)}
  for(const n of nodes.values())n.remove();
  $('gallery').append(frag);updateCount();updateSelectionUI();
}
function updateCount(){
  $('count').textContent=total.toLocaleString('en-US')+(total===1?' item':' items')+(items.length<total?' · '+items.length.toLocaleString('en-US')+' loaded':'');
  $('gallery').dataset.sparse=total<=2?String(total):'';
  $('more').hidden=items.length>=total;
}
function syncSortControl(){
  const context=selectionView?'temporary':'library';
  if(sortContext!==context){
    const select=$('sort-select');
    const choices=selectionView?[['selection','Custom order'],...sortOptions.filter(([k])=>k!=='custom')]:sortOptions;
    const mixed=el('option','','Shuffled – choose sort order');mixed.value='';mixed.disabled=true;select.replaceChildren(mixed,...choices.map(([value,label])=>{const o=el('option','',label);o.value=value;return o}));
    sortContext=context;
  }
  $('sort-select').value=shuffled?'':selectionView?selectionView.sort:preferences.sort;
}
const shortlist=createShortlist({$,el,api,
  inGroup:()=>selectionView?.comparison===true,
  canSearch:()=>!selectionView&&offlineMode&&standalone()&&nativeStatus?.offlineIndexReady===true,
  allowed:id=>localIds.has(id)&&!trashHidden.has(id),
  showPicks(ids){
    cancelPendingSearch();
    enterTemporaryGallery(ids,'Visual picks · Snapshot',true,null,null,true);
  },
  selection(){
    if(!offlineMode||!standalone()||!editMode||galleryBusy||!nativeStatus.libraryKey||
       !nativeStatus.metadataVersion||!chosen.size||chosen.size>100)return null;
    const ids=[...chosen];
    if(ids.some(id=>!/^[a-zA-Z0-9_-]{1,100}$/.test(id)||!localIds.has(id)||trashHidden.has(id)))return null;
    return {ids,key:JSON.stringify([nativeStatus.libraryKey,nativeStatus.metadataVersion,nativeStatus.editRevision,generation])};
  },
  replace(ids){chosen=new Set(ids);selectionExpanded=true;updateSelectionUI()}
});
function updateSelectionUI(){
  shortlist.update(chosen.size,offlineMode&&standalone()&&editMode&&!galleryBusy);
  const reorder=editMode;
  $('app').classList.toggle('selection-view',!!selectionView);
  $('gallery').classList.toggle('selection-mode',editMode);
  $('gallery').classList.toggle('reorder-mode',reorder);
  $('edit-gallery').hidden=editMode;
  $('return-gallery').hidden=!selectionView;
  $('selection-bar').hidden=!editMode;$('app').classList.toggle('editing-gallery',editMode);
  if(!editMode)selectionExpanded=false;
  if(orderWarning&&editMode)selectionExpanded=true;
  $('selection-secondary').hidden=!selectionExpanded;$('selection-hint').hidden=!selectionExpanded;
  $('selection-more').setAttribute('aria-expanded',String(selectionExpanded));
  $('selection-count').textContent=chosen.size.toLocaleString('en-US')+' selected';
  $('open-selection').hidden=!!selectionView;
  $('open-selection').disabled=!chosen.size||galleryBusy;
  $('remove-selection').hidden=!selectionView;
  $('remove-selection').disabled=!chosen.size||galleryBusy;
  $('deselect-all').disabled=!chosen.size||galleryBusy;
  $('select-all').textContent='Select all'+(total?' ('+total.toLocaleString('en-US')+')':'');
  $('select-all').disabled=!total||galleryBusy;
  $('selection-done').disabled=galleryBusy;
  $('feed-open').disabled=galleryBusy||!total;
  $('feed-resume').disabled=$('review-feed').disabled=$('feed-open').disabled;
  $('review-actions').hidden=!selectionView?.previous.insights||editMode;
  $('review-organize').disabled=galleryBusy||!total;
  $('review-collect').hidden=!selectionView?.rule;
  $('wall-open').disabled=galleryBusy||total<2;
  $('feed-selection').disabled=!editMode||!chosen.size||galleryBusy;
  $('wall-selection').disabled=galleryBusy||chosen.size<2;
  $('move-up').hidden=$('move-down').hidden=!reorder;
  $('move-up').disabled=$('move-down').disabled=!chosen.size||galleryBusy;
  $('shuffle-gallery').disabled=galleryBusy||total<2;
  for(const b of [$('shuffle-gallery'),$('detail-shuffle'),$('focus-shuffle')])b.setAttribute('aria-pressed',String(shuffled));
  syncSortControl();
  $('selection-hint').textContent=orderWarning||'Tap to select, drag the image to move (touch: hold briefly). Selected items move together.';
  for(const n of $('gallery').children){
    const selected=editMode&&chosen.has(n.dataset.itemId);
    n.classList.toggle('selected',selected);
    const hit=n.querySelector('.tile-hit');if(editMode)hit.setAttribute('aria-pressed',String(selected));else hit.removeAttribute('aria-pressed');
    const marker=n.querySelector('.tile-select');marker.hidden=!editMode;marker.textContent=selected?'✓':'';
  }
  updateNativeUI();
}
function resetGalleryMode(){
  galleryDrag.cancel();selectionView=null;editMode=false;chosen.clear();orderWarning='';updateSelectionUI();
}
function editGallery(){selectionExpanded=false;editMode=true;chosen.clear();orderWarning='';updateSelectionUI()}
function endEdit(){galleryDrag.cancel();editMode=false;chosen.clear();orderWarning='';updateSelectionUI()}
async function selectAll(){
  if(galleryBusy)return;
  if(applyPendingSearch()){renderFilters();await reload()}
  const g=generation;if(!editMode||galleryBusy)return;
  galleryBusy=true;updateSelectionUI();
  try{const ids=await idsForFilter();if(g===generation&&editMode)chosen=new Set(ids)}
  catch(e){if(g===generation)setStatus(e.message)}
  finally{if(g===generation){galleryBusy=false;updateSelectionUI()}}
}
async function openSelection(){
  if(!chosen.size||galleryBusy||selectionView)return;
  if(applyPendingSearch()){renderFilters();await reload();return}
  const g=generation;galleryBusy=true;updateSelectionUI();
  try{
    const ids=(await idsForFilter()).filter(id=>chosen.has(id));
    if(g!==generation||!ids.length)return;
    await enterTemporaryGallery(ids);
  }catch(e){if(g===generation)setStatus(e.message)}
  finally{if(g===generation){galleryBusy=false;updateSelectionUI()}}
}
async function enterTemporaryGallery(ids,groupName='',fromInsights=false,rule=null,initialFilter=null,comparison=false){
 const previous={items:[...items],total,viewIds,sort:preferences.sort,chosen:new Set(chosen),editMode,scroll:window.scrollY,orderReady,shuffled,orderWarning};
 // Insights covers the full selected catalog, independent of gallery filters.
 if(fromInsights){
  previous.insights={offlineOnly,revision:nativeStatus?.editRevision,version:nativeStatus?.metadataVersion};
  offlineOnly=false;
 }
 selectionView={ids,groupName,rule,comparison,query:'',folder:'',type:'all',searchExtras:normalizeFilter(),sort:'selection',previous};
 if(initialFilter)setActiveFilter(initialFilter);
 shuffled=false;editMode=false;chosen.clear();closeSidebar();syncSearchField();renderFilters();
 await reload({keepSelection:true});
}
function returnGallery(){
  if(!selectionView)return;
  const old=selectionView.previous;selectionView=null;generation++;loadingPromise=null;galleryBusy=false;cancelPendingSearch();
  editMode=old.editMode??true;chosen=old.chosen;orderReady=old.orderReady;shuffled=old.shuffled;orderWarning=old.orderWarning||'';
  if(old.insights)offlineOnly=old.insights.offlineOnly;
  syncSearchField();renderFilters();
  const refresh=old.insights?old.insights.revision!==nativeStatus?.editRevision||
    old.insights.version!==nativeStatus?.metadataVersion||
    old.items.some(row=>trashHidden.has(row.id)||offlineOnly&&!offlineMode&&!localIds.has(row.id)):offlineOnly;
  if(refresh||preferences.sort!==old.sort){shuffled=false;reload({keepSelection:true});return}
  items=old.items;total=old.total;viewIds=old.viewIds;
  $('gallery').replaceChildren();renderTiles();$('more').disabled=false;setStatus(total?'':'No matching media found.');
  requestAnimationFrame(()=>window.scrollTo(0,old.scroll));
}
async function removeFromSelection(){
  if(!selectionView||!chosen.size||galleryBusy)return;
  const old=viewIds;
  selectionView.ids=selectionView.ids.filter(id=>!chosen.has(id));
  chosen.clear();await reload({keepSelection:true,shuffleKeep:old});
}
async function reload({keepSelection=false,shuffleKeep=null}={}){
  if(searchTimer!==null){applyPendingSearch();renderFilters()}
  renderActiveFilters();galleryDrag.cancel();generation++;const g=generation;
  if(!keepSelection){chosen.clear();orderWarning=''}
  items=[];total=0;viewIds=null;orderReady=false;loadingPromise=null;galleryBusy=true;
  $('gallery').replaceChildren();$('more').hidden=true;updateCount();updateSelectionUI();
  window.scrollTo(0,0);setStatus('Loading media …');
  try{
    if(selectionView){
      const ids=await filteredSelectionIds();if(g!==generation)return;
      viewIds=shuffled?(shuffleKeep?orderedIds(ids,shuffleKeep):shuffleIds(ids)):ids;
    }else if(shuffled){
      const ids=(await filteredData()).ids;if(g!==generation)return;
      viewIds=shuffleKeep?orderedIds(ids,shuffleKeep):shuffleIds(ids);
    }else if(preferences.sort==='custom'){
      const seed=customOrder.length?'import-desc':customSeedSort,params=filterParams(seed);
      const [filtered,all]=await Promise.all([filteredData(seed),hasFilter(activeFilter())?api('/api/item-ids?'+new URLSearchParams({sort:seed})):Promise.resolve(null)]);
      if(g!==generation)return;
      customOrder=mergeKnown(customOrder,(all||filtered).ids);
      viewIds=orderedIds(filtered.ids,customOrder);orderReady=true;
    }
    if(offlineOnly||(!offlineMode&&Object.keys(nativeStatus?.edits||{}).length&&hasFilter(activeFilter()))){if(!viewIds){const result=await filteredData();if(g!==generation)return;viewIds=result.ids}viewIds=limitLocal(viewIds)}
    if(viewIds){total=viewIds.length;if(offlineOnly&&!offlineMode)chosen=new Set([...chosen].filter(id=>localIds.has(id)))}
    if(g!==generation)return;
    galleryBusy=false;updateSelectionUI();await loadMore();
  }catch(e){if(g===generation){galleryBusy=false;setStatus(e.message);updateSelectionUI()}}
}
// A shuffle is view-local and nonpersistent. Fetch the complete filtered ID
// list and first page before changing the gallery/deck; native fullscreen
// stays active when using Shuffle from the detail or focus toolbar.
async function shuffleGallery(){
  if(viewingTrash()||galleryBusy||total<2||animating){syncSortControl();return}
  const inDetail=$('detail').open,epoch=viewerEpoch,g=++generation,avoid=inDetail?items[index]?.id:null;
  galleryDrag.cancel();loadingPromise=null;
  const oldQuery=activeQuery(),changed=!inDetail&&applyPendingSearch();
  galleryBusy=true;if(inDetail){animating=true;updateButtons()}
  updateSelectionUI();setStatus('Shuffling gallery …');if(inDetail)viewerStatus('Shuffling gallery …');
  try{
    const original=await idsForFilter({fresh:changed});
    if(g!==generation)return;
    const mixed=shuffleIds(original,Math.random,avoid);
    const first=mixed.slice(0,60),rows=await rowsForIds(first);
    if(g!==generation)return;
    const got=new Set(rows.map(x=>x.id)),missing=new Set(first.filter(id=>!got.has(id)));
    const ids=mixed.filter(id=>!missing.has(id));
    if(inDetail&&epoch===viewerEpoch&&$('detail').open&&!rows.length){
      if(anchor)anchor.generation=g;setStatus('No available media to shuffle.');viewerStatus('No available media to shuffle.',3000);return;
    }
    shuffled=true;orderReady=false;viewIds=ids;items=rows;total=ids.length;
    if(selectionView&&missing.size)selectionView.ids=selectionView.ids.filter(id=>!missing.has(id));
    const valid=new Set(ids);chosen=new Set([...chosen].filter(id=>valid.has(id)));
    orderWarning='';renderTiles();renderFilters();$('more').disabled=false;
    setStatus(total?'':'No matching media found.');
    if(inDetail&&epoch===viewerEpoch&&$('detail').open){
      // Stay in the same fullscreen element; only update the deck and anchor.
      window.scrollTo(0,0);captureAnchor(items[0].id);renderDeck(0);viewerStatus();
    }else window.scrollTo(0,0);
  }catch(e){
    if(g===generation){if(inDetail&&epoch===viewerEpoch&&anchor)anchor.generation=g;if(changed){if(selectionView)selectionView.query=oldQuery;else query=oldQuery;syncSearchField()}setStatus(e.message);if(inDetail&&epoch===viewerEpoch&&$('detail').open)viewerStatus(e.message,3000)}
  }finally{
    if(g===generation){
      galleryBusy=false;if(inDetail&&epoch===viewerEpoch&&$('detail').open){
        animating=false;updateButtons();prefetchPage();
      }
      $('more').disabled=false;updateSelectionUI();
    }
  }
}
function loadMore({quiet=false}={}){
  if(loadingPromise)return loadingPromise;
  if(galleryBusy)return Promise.resolve(false);
  const g=generation;
  if(!quiet)setStatus('Loading media …');
  $('more').disabled=true;
  const job=(async()=>{
    try{
      let data;
      if(viewIds){
        const requested=viewIds.slice(items.length,items.length+60);
        const rows=await rowsForIds(requested);
        if(g!==generation)return false;
        const got=new Set(rows.map(x=>x.id)),missing=new Set(requested.filter(id=>!got.has(id)));
        if(missing.size){viewIds=viewIds.filter(id=>!missing.has(id));if(selectionView)selectionView.ids=selectionView.ids.filter(id=>!missing.has(id));for(const id of missing)chosen.delete(id)}
        data={items:rows,total:viewIds.length};
      }else{
        const p=filterParams();p.set('offset',String(items.length));p.set('limit','60');
        data=await api('/api/items?'+p);
        if(g!==generation)return false;
      }
      items.push(...data.items);total=data.total;
      const frag=document.createDocumentFragment();
      data.items.forEach(x=>frag.append(tile(x)));$('gallery').append(frag);
      updateCount();updateSelectionUI();
      setStatus(total?'':'No matching media found.');
      return data.items.length>0;
    }catch(e){if(g===generation)setStatus(e.message);return false}
    finally{if(g===generation){loadingPromise=null;$('more').disabled=false;updateSelectionUI()}}
  })();
  loadingPromise=job;return job;
}
// Keep the current visible sort until a genuine move. A filtered move only
// replaces that subset's rank slots. Temporary galleries have their own rank.
async function reorderGallery(ids,target,after){
  if(galleryBusy||loadingPromise||!editMode)return;
  if(applyPendingSearch()){renderFilters();await reload();return}
  const g=generation,scroll=window.scrollY,loaded=items.length;
  galleryBusy=true;updateSelectionUI();
  try{
    const visible=await idsForFilter();if(g!==generation)return;
    const next=moveGroup(visible,ids,target,after);
    if(next.every((id,i)=>id===visible[i]))return;
    let rank;
    if(!selectionView){
      const seed=preferences.sort==='custom'?'import-desc':preferences.sort;
      // Preserve existing rank of other items. On the first move, seed it
      // from the active sort across the whole library, not the loaded page.
      const all=hasFilter(activeFilter())
        ?(await api('/api/item-ids?'+new URLSearchParams({sort:seed}))).ids
        :visible;
      if(g!==generation)return;
      rank=replaceFiltered(mergeKnown(mergeKnown(customOrder,all),visible),visible,next);
    }
    const prefix=next.slice(0,loaded),map=new Map(items.map(x=>[x.id,x]));
    for(const x of await rowsForIds(prefix.filter(id=>!map.has(id))))map.set(x.id,x);
    if(g!==generation)return;
    // Keep unavailable entries out of the active view, not the global order.
    viewIds=next.filter((id,i)=>i>=loaded||map.has(id));
    items=prefix.map(id=>map.get(id)).filter(Boolean);total=viewIds.length;shuffled=false;
    if(selectionView){
      const missing=new Set(next.slice(0,loaded).filter(id=>!map.has(id)));
      selectionView.ids=replaceFiltered(selectionView.ids,visible,next).filter(id=>!missing.has(id));
      selectionView.sort='selection';orderReady=false;
      orderWarning='Order changed in this temporary gallery only.';
    }else{
      customOrder=rank;orderReady=true;
      preferences=normalizePreferences({...preferences,sort:'custom'});
      const orderSaved=saveOrder(storage,customOrder,orderScope),prefsSaved=savePreferences(storage,preferences);
      applyPreferences();
      orderWarning=orderSaved&&prefsSaved?'Order saved on this device.':'Order applies only to this session (browser storage full or blocked).';
    }
    renderTiles();window.scrollTo(0,scroll);
  }catch(e){if(g===generation)setStatus(e.message)}
  finally{if(g===generation){galleryBusy=false;updateSelectionUI()}}
}
async function nudgeSelection(dir){
  if(!chosen.size||!editMode||galleryBusy||loadingPromise)return;
  // Selected IDs may be on unloaded pages. Use the same full filtered
  // snapshot as Drag & Drop, with a generation check across the fetch.
  const g=generation;
  try{
    const visible=await idsForFilter();
    if(g!==generation||!editMode||galleryBusy)return;
    const first=visible.findIndex(id=>chosen.has(id));
    if(first<0)return;
    let last=first;for(let i=first+1;i<visible.length;i++)if(chosen.has(visible[i]))last=i;
    const target=dir<0?first-1:last+1;
    if(target>=0&&target<visible.length)await reorderGallery([...chosen],visible[target],dir>0);
  }catch(e){if(g===generation)setStatus(e.message)}
}
const galleryDrag=attachGalleryDrag($('gallery'),{
  canDrag:()=>editMode&&!galleryBusy&&!loadingPromise,
  canHold:()=>nativeMode&&!editMode&&!galleryBusy&&!loadingPromise,
  onHold:id=>{if(editMode||galleryBusy)return false;editGallery();chosen.add(id);haptic();updateSelectionUI();return true},
  groupFor:id=>chosen.has(id)?[...chosen]:[id],onMove:reorderGallery
});

// The gallery stays mounted with its filters, selection and order intact.
// Only the feed gets a private copy of the complete filtered ID list.
let feedRequest=null,feedReturn=null;
function feedStateChanged(){
  const open=$('feed-dialog').open;
  document.body.classList.toggle('feed-open',open);
  refreshWake();
  // Focus and wake are separate WebView navigation signals. Dispatch in
  // distinct frames so one cannot replace the other on a fast open/close.
  if(nativeMode&&window.eagleMobileNativeFocus)requestAnimationFrame(()=>{
    if($('feed-dialog').open===open&&!immersive&&!fullscreenControl.wanted)window.eagleMobileNativeFocus(open);
  });
  videoPreviews.refresh();
  if(open||!feedReturn)return;
  const saved=feedReturn;feedReturn=null;
  if(saved.generation!==generation||$('app').hidden)return;
  for(const [image,src,onerror] of saved.animations){
    if(!$('gallery').contains(image))continue;
    image.onerror=onerror;
    image.src=src;
  }
  if(metadataRefreshPending||nativeRefreshPending&&offlineOnly){
    const metadata=metadataRefreshPending;
    metadataRefreshPending=nativeRefreshPending=false;
    if(metadata)refreshMetadataGallery();else reload({keepSelection:true});
    return;
  }
  $(saved.selected?'feed-selection':'gallery-menu-open').focus({preventScroll:true});
  window.scrollTo(0,saved.y);
}
const mediaFeed=createMediaFeed({document,storage,nativeVideo,fetchRows:rowsForIds,getPreferences:()=>preferences,
  onBookmark:id=>{
    const session=feedReturn;
    if(!session||session.selected||session.temporary||session.invalidated||session.library!==nativeStatus?.libraryKey||session.generation!==generation)return;
    if(session.profile?.fixed){
      try{
        if(!session.profile.available()||!session.profile.remember(id))setStatus('Saved feed changed. Position not saved.');
      }catch{setStatus('Could not save this feed position. Check device storage.')}
      return;
    }
    feedBookmark(storage,session.library,id);
    if(session.profile?.available())profilePositions(storage,session.library).remember(session.profile.id,id);
  },onState:feedStateChanged});
function finishFeedRequest(cancel=false){
  if(!feedRequest)return false;
  const pending=feedRequest;feedRequest=null;
  if(cancel)pending.controller.abort();
  if(pending.generation===generation){galleryBusy=false;updateSelectionUI()}
  return true;
}
function cancelFeedRequest(){return finishFeedRequest(true)}
document.addEventListener('visibilitychange',()=>{if(document.hidden)cancelFeedRequest()});
function discardFeed(){
  cancelFeedRequest();
  feedReturn=null;
  mediaFeed.close();
}
async function openMediaFeed(resume=false,profile=null,selected=false){
  if(galleryBusy||$('detail').open||mediaWall.opened||mediaFeed.opened||(!total&&!profile?.fixed))return;
  if(selected&&(!editMode||!chosen.size))return;
  if(applyPendingSearch()){renderFilters();await reload();if(selected||galleryBusy||!total)return}
  const selection=selected?new Set(chosen):null;
  const request=feedRequest={profile,selected,temporary:!!selectionView&&!profile,library:nativeStatus?.libraryKey,generation,y:window.scrollY,controller:new AbortController(),animations:[]};
  galleryDrag.cancel();galleryBusy=true;updateSelectionUI();
  try{
    const options={signal:request.controller.signal};
    let ordered;
    if(profile?.fixed){
      ordered=await availableFixedOrder(profile.fixed,request.library,options);
      if(!profile.available())return;
    }else ordered=await idsForFilter(options);
    const ids=selected?ordered.filter(id=>selection.has(id)):ordered;
    if(request!==feedRequest||request.generation!==generation||$('app').hidden||document.querySelector('dialog[open]'))return;
    if(selected&&(!editMode||ids.length!==selection.size||chosen.size!==selection.size||ids.some(id=>!chosen.has(id)))){
      setStatus('Selection changed. Review the gallery and try again.');return;
    }
    if(!ids.length){setStatus('No items available in this gallery.');return}
    if(request.library!==nativeStatus?.libraryKey||profile&&!profile.available())return;
    const bookmark=!resume?null:profile?.fixed?profile.fixed.last:profile?profilePositions(storage,request.library).get(profile.id):feedBookmark(storage,request.library);
    if(profile&&resume&&!ids.includes(bookmark)){
      setStatus(profile.fixed?'Last item unavailable. Choose From start in Saved feeds.':'Last item outside this search. Choose From start in Saved searches.');
      return;
    }
    if(resume&&!ids.includes(bookmark)){setStatus('The last feed item is outside this view. Open Media feed to start here.');return}
    // Off-screen animated thumbnails otherwise keep decoding under the modal.
    if(preferences.gifGallery){
      const animated=new Set(items.filter(item=>item.ext==='gif').map(item=>item.id));
      for(const tile of $('gallery').children){
        if(!animated.has(tile.dataset.itemId))continue;
        const image=tile.querySelector('img');
        if(!image?.src)continue;
        request.animations.push([image,image.src,image.onerror]);
        image.onerror=null;image.removeAttribute('src');
      }
    }
    feedReturn=request;
    finishFeedRequest();
    await mediaFeed.open(ids,bookmark,selected?'selected':request.temporary?'temporary':!request.library?'session':profile?.fixed?'fixed':profile?'profile':'gallery');
  }catch(e){
    if(request.generation===generation&&(feedRequest===request||feedReturn===request))setStatus(e.message);
  }finally{
    if(feedRequest===request)finishFeedRequest();
    if(feedReturn===request&&!mediaFeed.opened)feedStateChanged();
  }
}

const mediaWall=createMediaWall({document,storage,fetchRows:rowsForIds,getPreferences:()=>preferences,isLocal:id=>offlineMode||localIds.has(id),onState:refreshWake});
async function openMediaWall(selected=false){
  if(galleryBusy||$('detail').open||mediaFeed.opened||mediaWall.opened||total<2||selected&&chosen.size<2)return;
  if(applyPendingSearch()){renderFilters();await reload();if(selected||galleryBusy||total<2)return}
  const g=generation;
  galleryDrag.cancel();galleryBusy=true;updateSelectionUI();
  try{
    const ids=await idsForFilter();
    if(g!==generation)return;
    const selection=selected?ids.filter(id=>chosen.has(id)):null;
    if(selected&&selection.length<2)return;
    await mediaWall.open(ids,selection);
  }catch(e){if(g===generation)setStatus(e.message)}
  finally{if(g===generation){galleryBusy=false;updateSelectionUI()}}
}

// Preferences live only in browser storage, never in the app config/password.
function closeSettings(){if($('setting-finder').open)$('setting-finder').close();if($('settings-dialog').open)$('settings-dialog').close()}
function applyPreferences(){
  applyGalleryColumns();
  document.body.classList.toggle('auto-toolbar',preferences.autoToolbar);
  document.body.classList.toggle('hide-wall-titles',!preferences.wallTitles);
  const offlineStart=$('pref-startup').querySelector('option[value=offline]');
  if(offlineStart)offlineStart.hidden=offlineStart.disabled=!nativeMode||standalone();
  $('pref-startup').value=preferences.startup==='offline'&&offlineStart?.disabled?'all':preferences.startup;$('pref-auto-toolbar').checked=preferences.autoToolbar;
  $('pref-haptics').checked=preferences.haptics;$('pref-keep-awake').checked=preferences.keepAwake;refreshWake();
  $('pref-history').checked=preferences.rememberHistory;$('pref-wall-titles').checked=preferences.wallTitles;
  $('pref-landscape-columns').value=preferences.landscapeColumns;renderSidebarPreferences();
  $('gallery').dataset.spacing=preferences.spacing;
  $('pref-spacing').value=preferences.spacing;$('pref-focus-controls').value=preferences.focusControls;$('pref-wall-controls').value=preferences.wallControls;
  actionIcon($('gallery-pure-toggle'),'mediaOnly',pureGallery()?'Show all information':'Show media only');$('gallery-pure-toggle').setAttribute('aria-pressed',String(pureGallery()));
  $('viewer').classList.toggle('fit-cover',preferences.fit==='cover');
  const cover=preferences.fit==='cover';
  for(const b of [$('fit-toggle'),$('focus-fit')]){
    iconButton(b,cover?'contain':'cover');b.setAttribute('aria-pressed',String(cover));b.setAttribute('aria-label',cover?'Fit':'Fill');b.title=cover?'Fit':'Fill';
  }
  syncSortControl();
  for(const [id,key] of [['pref-show-format','showFormat'],['pref-show-sync','showSync'],['pref-show-title','showTitle'],['pref-show-tags','showTags']])$(id).checked=preferences[key];
  for(const card of $('gallery').children)updateTileMetadata(card);
  $('pref-columns').value=preferences.columns;
  $('pref-fit').value=preferences.fit;
  $('pref-gif-gallery').checked=preferences.gifGallery;
  $('pref-gif-detail').checked=preferences.gifDetail;
  $('pref-gif-engine').value=preferences.gifEngine;
  $('gif-loop-setting').hidden=$('gif-rate-setting').hidden=preferences.gifEngine==='basic';
  $('pref-gif-loop').checked=preferences.gifLoop;
  $('pref-gif-rate').value=String(preferences.gifRate);
  $('gif-rate').value=String(preferences.gifRate);
  $('pref-gallery-video').value=preferences.galleryVideo;
  $('pref-gallery-video-limit').value=preferences.galleryVideoLimit;
  $('pref-gallery-video-loop').checked=preferences.galleryVideoLoop;
  $('pref-gallery-video-muted').checked=preferences.galleryVideoMuted;
  videoPreviews.refresh();trashVideoPreviews.refresh();
  $('pref-video-autoplay').checked=preferences.videoAutoplay;
  $('pref-video-loop').checked=preferences.videoLoop;
  $('pref-video-muted').checked=preferences.videoMuted;
  $('pref-video-rate').value=String(preferences.videoRate);
}
function applyGalleryColumns(){const columns= galleryColumns(preferences,document.documentElement.dataset.deviceOrientation);$('gallery').dataset.columns=columns;$('trash-list').dataset.columns=columns}
function renderSidebarPreferences(){
 const root=$('sidebar-preferences');root.replaceChildren();
 const labels={all:'All media',offline:'Offline library',untagged:'Untagged media',uncategorized:'Uncategorized media',trash:'Trash'};
 const available=shortcutKeys(preferences.sidebarOrder,nativeMode,standalone());
 for(const [i,key] of available.entries()){
  const row=el('div','shortcut-setting'),label=el('label','check-line'),check=el('input');check.type='checkbox';check.checked=!preferences.sidebarHidden.includes(key);check.disabled=key==='all';
  check.onchange=()=>{
   changePreferences({sidebarHidden:check.checked?preferences.sidebarHidden.filter(v=>v!==key):[...preferences.sidebarHidden,key]});
   root.children[i].querySelector('input').focus();
  };
  label.append(check,el('span','',labels[key]));row.append(label);
  for(const [delta,text] of [[-1,'↑'],[1,'↓']]){
   const b=el('button','icon-btn',text);b.setAttribute('aria-label',(delta<0?'Move up ':'Move down ')+labels[key]);b.disabled=i+delta<0||i+delta>=available.length;
   b.onclick=()=>{
    changePreferences({sidebarOrder:moveShortcut(preferences.sidebarOrder,key,delta,nativeMode,standalone())});
    const row=root.children[i+delta],button=row.children[delta<0?1:2];
    (button.disabled?row.querySelector('button:not(:disabled)'):button).focus();
   };
   row.append(b);
  }root.append(row)
 }
}
let lastSetting=null;
function forgetSetting(){
 lastSetting=null;
 $('undo-setting').hidden=true;
}
function changePreferences(patch,undoing=false){
 if($('settings-dialog').open){
  const keys=Object.keys(patch).filter(key=>JSON.stringify(preferences[key])!==JSON.stringify(patch[key]));
  if(keys.length){
   forgetSetting();
   // History deletion cannot be reversed. Never imply that Undo restores it.
   if(!undoing&&keys.every(key=>settingKeys[settingsTab].includes(key)&&key!=='rememberHistory')){
    lastSetting={tab:settingsTab,values:Object.fromEntries(keys.map(key=>[key,preferences[key]]))};
    $('undo-setting').hidden=false;
   }
  }
 }
  if('haptics' in patch)finishFeedback('');
  const old=preferences;preferences=normalizePreferences({...old,...patch});
  const saved=savePreferences(storage,preferences);
  applyPreferences();
  if(old.rememberHistory&&!preferences.rememberHistory)clearHistory();
  if(JSON.stringify(old.sidebarOrder)!==JSON.stringify(preferences.sidebarOrder)||JSON.stringify(old.sidebarHidden)!==JSON.stringify(preferences.sidebarHidden))renderFilters();
  $('settings-status').textContent=saved?'Saved on this device.':'Settings apply only until the next page load.';
  if(old.sort!==preferences.sort&&!selectionView){if(preferences.sort==='custom')customSeedSort=old.sort;shuffled=false;orderWarning='';applyPendingSearch();reload({keepSelection:true})}
  else if(old.gifGallery!==preferences.gifGallery){
    for(const x of items){if(x.ext==='gif'||x.ext==='webp'){const thumb=findTile(x.id)?.querySelector('.thumb');if(thumb)setTileImage(thumb,x)}}
  }
}
function setGallerySort(value){
  if(!value)return;
  const wasShuffled=shuffled;shuffled=false;
  if(selectionView){
    selectionView.sort=value;applyPendingSearch();reload({keepSelection:true});return;
  }
  if(preferences.sort===value&&wasShuffled){applyPendingSearch();reload({keepSelection:true});return}
  changePreferences({sort:value});
}
if(nativeMode){
  for(const id of ['local-import','local-add','local-sync'])$(id).onclick=e=>{
    if(!standalone()){e.preventDefault();return}
    pendingNativeAction={kind:id==='local-sync'?'sync-settings':id==='local-import'?'local-import':'local-actions',ids:[]};
    closeSidebar();
  };
  iconButton($('local-import'),'plus');
  actionIcon($('local-add'),'library','Library actions');
  actionIcon($('local-sync'),'refresh','Sync');
  const syncSettings=$('sync-settings');
  syncSettings.hidden=false;
  syncSettings.onclick=()=>{closeSettings();pendingNativeAction={kind:'sync-settings',ids:[]};};
}
function openSettings(){closeActionMenus();closeSidebar();applyPreferences();if(!$('settings-dialog').open)$('settings-dialog').showModal()}
function toggleFit(){changePreferences({fit:preferences.fit==='contain'?'cover':'contain'});setZoom(false);revealFocus()}
function updateSessionMode(data){
  testMode=Boolean(data.testMode);
  $('logout').hidden=testMode||Boolean(data.paired);
  $('brand-subtitle').textContent=data.standalone?'On this device':data.offline?'Offline library':data.paired?'Android · paired':testMode?'Test mode · v0.10.54':'Your Eagle library';
  $('settings-mode').textContent=data.standalone?'On this device · v0.10.54':data.offline?'Offline library · v0.10.54':data.paired?'Paired device · v0.10.54':testMode?'Password-free test mode · v0.10.54':'Device settings · v0.10.54';
  $('connect').hidden=Boolean(data.offline);
  $('connection-help').textContent=testMode?'Scan the QR code on the same trusted local network. No sign-in required.':'Scan the QR code with your phone camera. Your app password is still required to sign in.';
}
// Local connection dialog. No third-party request or credential in the QR code.
function drawQr(matrix){
  const canvas=$('qr-canvas'),size=matrix.length,scale=8,border=4;
  canvas.width=canvas.height=(size+border*2)*scale;
  const ctx=canvas.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,canvas.width,canvas.height);ctx.fillStyle='#000';
  matrix.forEach((row,y)=>row.forEach((dark,x)=>{if(dark)ctx.fillRect((x+border)*scale,(y+border)*scale,scale,scale)}));
}
function selectAdapter(){
  const row=connectionRows[Number($('adapter').value)];if(!row)return;
  $('connection-url').value=row.url;drawQr(row.matrix);$('connection-status').textContent='';
}
async function openConnection(){
  if($('connection-dialog').open)return;
  const epoch=++connectionEpoch;
  $('connection-data').hidden=true;$('connection-status').textContent='Detecting network addresses …';
  $('connection-dialog').showModal();
  try{
    const data=await api('/api/connection');
    if(epoch!==connectionEpoch||!$('connection-dialog').open)return;
    connectionRows=data.options;
    if(!connectionRows.length){$('connection-status').textContent=testMode?'No suitable local Wi-Fi/Ethernet address found.':'No reachable private IPv4 address found. Check Wi-Fi and viewer network settings.';return}
    const options=connectionRows.map((row,i)=>{const o=el('option','',row.name+' · '+row.address);o.value=String(i);return o});
    $('adapter').replaceChildren(...options);$('adapter').value='0';
    $('connection-data').hidden=false;selectAdapter();
  }catch(e){if(epoch===connectionEpoch)$('connection-status').textContent=e.message}
}
function closeConnection(){
  connectionEpoch++;if($('connection-dialog').open)$('connection-dialog').close();
  connectionRows=[];$('connection-url').value='';$('adapter').replaceChildren();$('qr-canvas').width=1;
}
async function copyConnection(){
  const input=$('connection-url');if(!input.value)return;
  try{
    if(navigator.clipboard&&window.isSecureContext){await navigator.clipboard.writeText(input.value);$('connection-status').textContent='Address copied.';return}
    input.focus();input.select();input.setSelectionRange(0,input.value.length);
    if(document.execCommand('copy')){$('connection-status').textContent='Address copied.';return}
  }catch{}
  input.focus();input.select();input.setSelectionRange(0,input.value.length);
  $('connection-status').textContent='Address selected. Copy with Ctrl+C or your device copy menu.';
}

// Viewer: a three-panel track is dragged by the finger; the next panel becomes
// the active panel when the animation finishes. Only the active video is loaded.
function findTile(id){return id?$('gallery').querySelector('[data-item-id="'+id+'"]'):null}
function captureAnchor(id){
  const tile=findTile(id);
  anchor={generation,id,y:window.scrollY,loaded:items.length,width:window.innerWidth,top:tile?.getBoundingClientRect().top??80};
}
function restoreAnchor(saved,lastId){
  if(!saved||saved.generation!==generation||$('app').hidden)return;
  const epoch=viewerEpoch;
  requestAnimationFrame(()=>{
    if(epoch!==viewerEpoch||$('detail').open||saved.generation!==generation)return;
    const target=findTile(lastId)||findTile(saved.id);
    if(!target){window.scrollTo(0,saved.y);return}
    // Keep the last viewed item in the viewport, even if loading a new page
    // caused CSS masonry columns to rebalance.
    if(lastId===saved.id&&items.length===saved.loaded&&Math.abs(window.innerWidth-saved.width)<2){window.scrollTo(0,saved.y);target.querySelector('.tile-hit')?.focus({preventScroll:true});return}
    const topbar=document.querySelector('.topbar')?.getBoundingClientRect().height||70;
    const offset=Math.max(topbar+12,Math.min(saved.top,window.innerHeight*.55));
    const y=window.scrollY+target.getBoundingClientRect().top;
    window.scrollTo(0,Math.max(0,y-offset));
    target.querySelector('.tile-hit')?.focus({preventScroll:true});
  });
}
function clearPanel(panel){
  nativeVideo.clear(panel);
  for(const video of panel.querySelectorAll('video')){video.pause();video.removeAttribute('src');video.load()}
  panel.replaceChildren();
}
function placeholder(x,text='Preview unavailable'){
  const p=el('div','media-message');
  if(x){
    p.append(el('span','media-kind',x.ext.toUpperCase()||'FILE'),el('strong','',x.name||'Untitled'),el('span','',text));
  }else p.textContent=text;
  return p;
}
function fillPreview(panel,x){
  clearPanel(panel);panel.dataset.itemId=x?.id??'';
  if(!x)return;
  const img=el('img');img.alt='';img.draggable=false;img.decoding='async';
  const original=preloadOriginal(x);
  img.dataset.original=String(original);
  img.onerror=()=>{if(img.parentNode===panel)img.replaceWith(placeholder(x))};
  img.src=detailAsset(original?'media':'poster',x.id);
  panel.append(img);
}
function syncGifVisibility(){
  if(!gifPlayer)return;
  if(document.hidden||!playbackActive){
    if(gifPlayer.playing){resumeAnimation=true;gifPlayer.pause()}
  }else if(resumeAnimation){resumeAnimation=false;gifPlayer.play()}
}
document.addEventListener('visibilitychange',syncGifVisibility);
function stopGif(){
  resumeAnimation=false;
  gifAbort?.abort();gifAbort=null;gifPlayer?.dispose();gifPlayer=null;gifState=null;gifNative=false;
  $('gif-error').hidden=true;$('gif-error').textContent='';
}
function setGifState(state){
  gifState=state;updateGifControls();
}
function updateGifControls(){
  const ext=viewerRows()[index]?.ext;
  const show=ext==='gif'||(ext==='webp'&&gifState?.total>1); $('gif-controls').hidden=!show;
  if(!show)return;
  const state=gifState;
  for(const b of [$('gif-prev'),$('gif-next'),$('gif-rate'),$('gif-loop'),$('gif-frame')])b.hidden=gifNative;
  $('gif-toggle').disabled=(!state||state.total<2)&&!gifNative;
  $('gif-toggle').textContent=gifNative?(state?.playing?'Still image':'Animate'):!state?'Loading …':state.total<2?'Still image':state.playing?'Pause':'Play';
  $('gif-prev').disabled=$('gif-next').disabled=!state||gifNative||state.total<2;
  $('gif-rate').disabled=$('gif-loop').disabled=!state||gifNative;
  $('gif-frame').textContent=state&&!gifNative?(state.index+1)+'/'+state.total:'';
  const scrub=$('animation-frame');
  scrub.hidden=gifNative||!state||state.total<2;
  if(!scrub.hidden){
    scrub.max=state.total-1;scrub.value=state.index;
    scrub.setAttribute('aria-valuetext',(state.index+1)+' of '+state.total);
  }
  $('gif-loop').setAttribute('aria-pressed',String(state?.loop??preferences.gifLoop));
  $('gif-rate').value=String(state?.rate??preferences.gifRate);
}
function nativeGif(x,playing){
  const panel=$('media'),image=el('img');image.alt=x.name;image.draggable=false;image.dataset.original=String(playing);
  image.onerror=()=>{if(image.parentNode===panel)panel.replaceChildren(placeholder(x,'GIF or still image unavailable.'))};
  image.onload=()=>{if(image.parentNode===panel)applyZoom(zoomValue)};
  panel.replaceChildren(image);image.src=detailAsset(playing?'media':'poster',x.id);
  gifNative=true;setGifState({playing,index:0,total:0,rate:1,loop:false});
}
function startGif(x,existing){
  const webp=x.ext==='webp';
  const panel=$('media'),abort=new AbortController();gifAbort=abort;
  if(!existing){
    const still=el('img');still.alt=x.name;still.draggable=false;
    still.onerror=()=>{if(still.parentNode===panel)still.replaceWith(placeholder(x,'Loading GIF …'))};
    panel.replaceChildren(still);still.src=detailAsset('poster',x.id);
  }
  updateGifControls();
  const valid=()=>!abort.signal.aborted&&gifAbort===abort&&panel.dataset.itemId===x.id;
  function fallback(e){
    if(!valid())return;
    gifPlayer?.dispose();gifPlayer=null;
    if(webp){
      gifState=null;updateGifControls();
      if(e){$('gif-error').textContent='WebP frame controls unavailable. Showing the original.';$('gif-error').hidden=false}
      showOriginal(x,panel,panel.querySelector('img'));return;
    }
    gifNative=true;
    $('gif-error').textContent=e.message+' Using basic playback.';$('gif-error').hidden=false;
    nativeGif(x,preferences.gifDetail);revealFocus();
  }
  (async()=>{
    try{
      const data=await fetchGif(detailAsset('media',x.id),{signal:abort.signal});
      if(!valid())return;
      const gif=webp?webpTimeline(data):parseGif(data);
      if(!gif){fallback();return}
      const render=webp?await webpFrames(data,gif,abort.signal,fallback):null;
      if(!valid())return;
      const compositor=webp?null:makeGifCompositor(gif),canvas=el('canvas');
      canvas.width=gif.width;canvas.height=gif.height;canvas.setAttribute('role','img');canvas.setAttribute('aria-label',x.name);
      canvas.dataset.original='true';canvas.dataset.source=detailAsset('media',x.id);
      const ctx=canvas.getContext('2d');if(!ctx)throw Error('Canvas unavailable.');
      panel.replaceChildren(canvas);
      let bitmap;
      gifPlayer=makeGifClock({
        delays:gif.delays??gif.frames.map(f=>f.delay),rate:preferences.gifRate,loop:preferences.gifLoop,autoplay:preferences.gifDetail,
        draw:render?i=>render(ctx,i,()=>gifPlayer?.playing):i=>{const pixels=compositor.render(i);ctx.putImageData(bitmap??=new ImageData(pixels,gif.width,gif.height),0,0)},
        onChange:state=>{if(valid())setGifState(state)},onError:fallback
      });
      syncGifVisibility();applyZoom(zoomValue);
    }catch(e){fallback(e)}
  })();
}
function showOriginal(x,panel,existing){
    if(existing?.dataset.original==='true'&&(!existing.complete||existing.naturalWidth)){
      existing.alt=x.name;
      existing.onerror=()=>{if(existing.parentNode===panel)existing.replaceWith(placeholder(x,'Could not load original image.'))};
      return;
    }
    const original=el('img');original.alt=x.name;original.draggable=false;original.decoding='async';original.dataset.original='true';
    original.classList.add('media-original-pending');
    if(!panel.children.length)panel.append(placeholder(x,'Loading original …'));
    original.onload=()=>{
      if(original.parentNode!==panel)return;
      // Preserve the currently visible preview until the full image is ready.
      for(const node of [...panel.children])if(node!==original)node.remove();
      original.classList.add('ready');applyZoom(zoomValue);
    };
    original.onerror=()=>{if(original.parentNode===panel)panel.replaceChildren(placeholder(x,'Could not load original image.'))};
    panel.append(original);original.src=detailAsset('media',x.id);
}
function insertActive(x,preview=[]){
  const panel=$('media');stopGif();clearPanel(panel);panel.dataset.itemId=x.id;
  for(const node of preview)panel.append(node);
  const existing=panel.querySelector('img');
  if(x.ext==='gif'){if(preferences.gifEngine!=='basic'&&typeof ImageData!=='undefined')startGif(x,existing);else nativeGif(x,preferences.gifDetail);return}
  if(x.ext==='webp'&&preferences.gifEngine!=='basic'&&typeof ImageDecoder!=='undefined'){
    startGif(x,existing);return;
  }
  if(imageExts.has(x.ext)){
    showOriginal(x,panel,existing);return;
  }else if(videoExts.has(x.ext)){
    if(!viewingTrash()&&nativeVideo.mount(panel,x,preferences,resume=>browserVideo(panel,x,resume)))return;
    browserVideo(panel,x);
  }else{
    panel.replaceChildren(placeholder(x,standalone()?'Original saved. Use Original file to open or export it.':'No preview available for this format.'));
  }
}
function browserVideo(panel,x,resume){
    const video=el('video');
    video.addEventListener('loadedmetadata',()=>{
      if(video.parentNode===panel){applyZoom(zoomValue);updateButtons()}
    });
    const play=resume?.play??preferences.videoAutoplay;
    applyVideoPreferences(video,{...preferences,videoAutoplay:play,videoMuted:resume?.muted??preferences.videoMuted});
    if(resume?.position)video.addEventListener('loadedmetadata',()=>{
      if(video.parentNode===panel&&Number.isFinite(video.duration))video.currentTime=Math.min(video.duration,resume.position/1000);
    },{once:true});
    const nativeFrame=Boolean(!viewingTrash()&&!x.localRestoredOnly&&nativeMode&&nativeStatus?.videoFrames&&!preferences.videoAutoplay);
    // The Android endpoint extracts a bounded real frame from the original,
    // even if WebView never decodes a paused video. No playback is triggered.
    if(nativeFrame){video.preload='metadata';video.poster='/__eagle_mobile/frame/'+x.id;}
    else if(!preferences.videoAutoplay){
      // For an older Android app / browser: explicitly seek a tiny distance
      // once metadata is ready, rather than relying on autoplay.
      video.addEventListener('loadedmetadata',()=>{
        if(video.parentNode===panel&&video.paused&&video.currentTime===0&&Number.isFinite(video.duration)&&video.duration>0){
          try{video.currentTime=Math.min(.1,video.duration/2)}catch{}
        }
      },{once:true});
    }
    // Never use Eagle's generic video-thumbnail icon as a paused poster.
    video.addEventListener('playing',()=>{video.dataset.played='1';video.removeAttribute('poster')},{once:true});
    video.onerror=()=>{
      if(video.parentNode!==panel)return;
      const reason=video.error?.code===2?'source':resume?.reason||({3:'decoder',4:'format'})[video.error?.code];
      const problem=placeholder(x,videoProblem(reason)),retry=el('button');
      retry.type='button';retry.textContent='Retry';
      retry.onclick=()=>{if(problem.parentNode===panel)insertActive(x)};
      problem.append(retry);panel.replaceChildren(problem);
    };
    panel.replaceChildren(video);
    if(!videoZoomAvailable())setZoom(false);
    updateButtons();
    video.src=detailAsset('media',x.id);
    if(play)video.play().catch(()=>{});
}
function videoZoomAvailable(){
  return Boolean($('media').querySelector('[data-native-video]')||
    ($('media').querySelector('video')&&window.CSS?.supports?.('object-view-box','inset(10%)')));
}
function canZoom(){
  const ext=viewerRows()[index]?.ext;
  return imageExts.has(ext)||(videoExts.has(ext)&&videoZoomAvailable());
}
function mediaGeometry(){
  const rect=$('viewer').getBoundingClientRect(),x=viewerRows()[index],media=$('media').querySelector('canvas,img[data-original="true"]');
  const clip=$('media').querySelector('video,[data-native-video]');
  return {left:rect.left,top:rect.top,width:rect.width,height:rect.height,
    media:{width:clip?.videoWidth||Number(clip?.dataset.width)||media?.naturalWidth||(media?.tagName==='CANVAS'?media.width:0)||x?.width||rect.width,height:clip?.videoHeight||Number(clip?.dataset.height)||media?.naturalHeight||(media?.tagName==='CANVAS'?media.height:0)||x?.height||rect.height},fit:preferences.fit};
}
function applyZoom(value){
  const g=mediaGeometry();
  zoomValue=clampZoom(value,g,g.media,g.fit);zoomed=zoomValue.scale>1;
  $('viewer').classList.toggle('zoom-active',zoomed);
  $('viewer').style.setProperty('--media-scale',zoomValue.scale);
  $('viewer').style.setProperty('--pan-x',zoomValue.x+'px');
  $('viewer').style.setProperty('--pan-y',zoomValue.y+'px');
  const panel=$('media'),clip=panel.querySelector('video');
  if(clip)clip.style.setProperty('object-view-box',videoInset(zoomValue,g));
  else nativeVideo.zoom(panel,zoomValue);
  for(const b of [$('zoom'),$('focus-zoom')]){
    iconButton(b,zoomed?'zoomOut':'zoomIn');const label=zoomed?'Zoom out':'Zoom in';b.setAttribute('aria-label',label);b.title=label;
  }
}
function setZoom(value,point){
  if(!value){applyZoom(baseZoom());return}
  if(!canZoom())return;
  const g=mediaGeometry(),p=point?{x:point.x-g.left-g.width/2,y:point.y-g.top-g.height/2}:{x:0,y:0};
  applyZoom(zoomBetween(zoomValue,2.2,p,p,g,g.media,g.fit));
}
function updateButtons(){
  $('position').textContent=(viewingTrash()?'Trash · ':'')+(index+1)+' / '+viewerTotal();
  $('prev').disabled=animating||index<=0;
  $('next').disabled=animating||index>=viewerTotal()-1;
  const video=videoExts.has(viewerRows()[index]?.ext);
  $('zoom').hidden=$('focus-zoom').hidden=!canZoom();
  $('fit-toggle').disabled=$('focus-fit').disabled=animating;
  $('detail-shuffle').hidden=$('focus-shuffle').hidden=viewingTrash();
  $('detail-shuffle').disabled=$('focus-shuffle').disabled=viewingTrash()||animating||galleryBusy||total<2;
  for(const b of [$('detail-shuffle'),$('focus-shuffle')])b.setAttribute('aria-pressed',String(shuffled));
  $('zoom').disabled=$('focus-zoom').disabled=animating;
  $('detail').classList.toggle('has-video',video);$('viewer').classList.toggle('has-video',video);
  updateGifControls();
}
function cancelTap(){lastTap=null;clearTimeout(tapTimer)}
function revealFocus(){
  if(!immersive)return;
  $('detail').classList.add('focus-ui');clearTimeout(focusTimer);
  if(preferences.focusControls!=='always')focusTimer=setTimeout(()=>$('detail').classList.remove('focus-ui'),(Number(preferences.focusControls)||2)*1000);
}
function hideFocus(){clearTimeout(focusTimer);$('detail').classList.remove('focus-ui')}
let focusAnimation=null;
function setImmersive(value){
  if(immersive===value)return;
  const stage=$('slide-viewport'),before=stage.getBoundingClientRect();
  focusAnimation?.cancel();focusAnimation=null;
  cancelTap();immersive=value;$('detail').classList.toggle('immersive',value);
  if(value){$('detail').scrollTop=0;if(preferences.focusControls==='0')hideFocus();else revealFocus()}
  else hideFocus();
  // Same media node: animate its geometry, never fade to black or reload.
  if(!reducedMotion()&&stage.animate){
    const after=stage.getBoundingClientRect();
    if(before.width>0&&before.height>0&&after.width>0&&after.height>0){
      const scale=Math.min(before.width/after.width,before.height/after.height);
      const dx=before.left+before.width/2-after.left-after.width/2,dy=before.top+before.height/2-after.top-after.height/2;
      if(Math.abs(scale-1)>.01||Math.abs(dx)+Math.abs(dy)>2)focusAnimation=stage.animate([{transform:'translate('+dx+'px,'+dy+'px) scale('+scale+')'},{transform:'none'}],{duration:200,easing:'cubic-bezier(.2,.8,.2,1)'});
    }
  }
  requestAnimationFrame(()=>applyZoom(zoomValue));
}
const fullscreenControl=makeFullscreen({document,stage:$('viewer'),setFocus:setImmersive,isOpen:()=>$('detail').open,nativeFocus:value=>nativeMode&&typeof window.eagleMobileNativeFocus==='function'?(window.eagleMobileNativeFocus(value),true):false});
function requestFullscreen(){return fullscreenControl.enter()}
function mediaTap(target,point){
  if(target?.closest('video,[data-native-video]')){revealFocus();return false}
  const now=performance.now(),p=point||{x:0,y:0};
  const double=lastTap&&now-lastTap.time<=340&&Math.hypot(p.x-lastTap.x,p.y-lastTap.y)<60;
  if(double&&imageExts.has(viewerRows()[index]?.ext)){
    cancelTap();
    if(immersive||fullscreenControl.wanted)fullscreenControl.leave();else requestFullscreen();
    return true;
  }
  lastTap={time:now,...p};
  // First tap never enters focus or changes zoom. The second tap invokes
  // fullscreen directly in the real touch/click handler (transient activation).
  clearTimeout(tapTimer);if(immersive)tapTimer=setTimeout(()=>{if(immersive)revealFocus()},345);
  return true;
}
function toggleGif(){
  if(animating)return;
  if(gifNative)nativeGif(viewerRows()[index],!gifState?.playing);else gifPlayer?.toggle();
  revealFocus();
}
function gifStep(dir){try{gifPlayer?.step(dir)}catch(e){$('gif-error').textContent=e.message;$('gif-error').hidden=false}revealFocus()}
function setGifRate(value){changePreferences({gifRate:Number(value)});gifPlayer?.setRate(preferences.gifRate);revealFocus()}
function setGifLoop(value){changePreferences({gifLoop:value});gifPlayer?.setLoop(preferences.gifLoop);revealFocus()}
function offset(x,animate=false){
  $('slide-track').classList.toggle('settling',animate);
  $('slide-track').style.setProperty('--drag-x',x);
}
function updateDetail(x){
  if(detailRow?.id!==x.id)inlineFeedback();
  detailRow=x;x=viewingTrash()?x:withEdits(x);
  $('item-title').textContent=x.name||'Untitled';
  $('item-format').textContent=x.ext.toUpperCase();
  $('item-rating').textContent=x.rating?'★'.repeat(Math.max(0,Math.min(5,Math.round(x.rating))))+' · '+x.rating+'/5':'Not rated';
  $('item-meta').textContent=[x.width&&x.height?x.width+' × '+x.height+' px':'',x.size?(x.size/1048576).toFixed(2)+' MB':''].filter(Boolean).join(' · ');
  $('annotation').textContent=x.annotation||'No description available.';
  paintMetadata(x);updateNativeDetail();
  const more=$('related-items');
  more.hidden=viewingTrash();
  if(more.dataset.item!==x.id){more.open=false;more.dataset.item=x.id}
  more.ontoggle=()=>{
    if(!more.open||viewingTrash())return;
    const list=$('related-list'),rows=viewerRows().filter(r=>!trashHidden.has(r.id)).map(r=>withEdits(r));
    list.replaceChildren(el('p','muted','Shared tags and folders among '+rows.length+' loaded items'));
    for(const hit of related(x,rows)){
      const row=rows.find(r=>r.id===hit.id);
      const button=el('button','tag',row.name+' · '+hit.reason);
      button.onclick=()=>{
        const next=viewerRows().findIndex(r=>r.id===hit.id);
        if(next>=0&&!animating&&!viewingTrash()&&!trashHidden.has(hit.id)&&detailRow?.id===x.id)renderDeck(next);
      };
      list.append(button);
    }
  };
}
function readFullDetail(x){
  const g=++detailGen;
  api(detailAsset('item',x.id)).then(full=>{if(g===detailGen&&$('detail').open)updateDetail(full)})
    .catch(e=>{if(g===detailGen)$('annotation').textContent=(viewingTrash()?x:withEdits(x)).annotation||e.message});
}
function prefetchPage(){
  if(viewingTrash()||index<items.length-3||items.length>=total)return;
  const epoch=viewerEpoch;
  loadMore({quiet:true}).then(()=>{
    if(epoch!==viewerEpoch||!$('detail').open||animating||gestureInput.active)return;
    if($('next-media').dataset.itemId!==(viewerRows()[index+1]?.id??''))fillPreview($('next-media'),viewerRows()[index+1]);
    updateButtons();
  });
}
function renderDeck(i,preview=[]){
  index=i;cancelTap();zoomInput.reset();setZoom(false);
  offset('0px',false);
  insertActive(viewerRows()[i],preview);
  fillPreview($('prev-media'),viewerRows()[i-1]);
  fillPreview($('next-media'),viewerRows()[i+1]);
  if(!viewerRows()[i+1]&&i<viewerTotal()-1)$('next-media').append(placeholder(null,'Loading more media …'));
  updateDetail(viewerRows()[i]);updateButtons();readFullDetail(viewerRows()[i]);prefetchPage();
  if(!immersive){$('detail').scrollTop=0;document.querySelector('.details').scrollTop=0}
}
function openDetail(i){
  if(i<0||i>=viewerRows().length||$('detail').open)return;
  cancelPendingSearch();syncSearchField();
  if(!viewingTrash())captureAnchor(viewerRows()[i].id);viewerEpoch++;detailGen++;
  animating=false;gestureInput.reset();initialViewportScale=window.visualViewport?.scale||1;
  document.body.classList.add('detail-open');
  setImmersive(false);$('detail').showModal();refreshWake();renderDeck(i);$('detail').scrollTop=0;
}
function cleanDetail(restore){
  inspector.update(null);closeMetadataPicker();detailRow=null;$('detail').classList.remove('text-editing');$('detail').style.removeProperty('--edit-media-height');
  const wasTrash=viewingTrash(),saved=anchor,lastId=viewerRows()[index]?.id;
  anchor=null;viewerEpoch++;detailGen++;index=-1;animating=false;gestureInput.reset();
  fullscreenControl.leave();stopGif();viewerStatus();cancelTap();zoomInput.reset();setZoom(false);offset('0px');
  for(const id of ['prev-media','media','next-media'])clearPanel($(id));
  $('item-title').textContent='';$('annotation').textContent='';$('item-tags').replaceChildren();$('item-folders').replaceChildren();$('source').removeAttribute('href');
  document.body.classList.remove('detail-open');refreshWake();
  trashDeck=null;
  if(wasTrash&&restore){$('trash-dialog').showModal();renderTrashCards();$('trash-dialog').querySelector('.action-body').scrollTop=trashScroll;}else if(wasTrash){trashRows=[];$('trash-list').replaceChildren();}
  else if(restore)restoreAnchor(saved,lastId);
}
function closeDetail(restore=true){
  if(!$('detail').open&&!anchor&&!viewingTrash())return;
  // Clean synchronously so a following folder/tag selection cannot race onclose.
  if($('detail').open)$('detail').close();
  cleanDetail(restore);
  if(metadataRefreshPending){metadataRefreshPending=false;nativeRefreshPending=false;refreshMetadataGallery()}
  else if(nativeRefreshPending&&offlineOnly){nativeRefreshPending=false;reload({keepSelection:true})}
}
function animateOffset(x){
  if(reducedMotion()){offset(x,false);return Promise.resolve()}
  const track=$('slide-track');
  // Force the current drag position into layout before enabling transition.
  track.getBoundingClientRect();
  offset(x,true);
  return new Promise(resolve=>{
    let timer;const done=()=>{clearTimeout(timer);track.removeEventListener('transitionend',end);resolve()};
    const end=e=>{if(e.target===track&&e.propertyName==='transform')done()};
    track.addEventListener('transitionend',end);timer=setTimeout(done,290);
  });
}
async function snapBack(){
  if(animating||!$('detail').open)return;
  animating=true;const epoch=viewerEpoch;updateButtons();
  await animateOffset('0px');
  if(epoch!==viewerEpoch)return;
  offset('0px',false);animating=false;updateButtons();
  if(viewerRows()[index+1]&&$('next-media').dataset.itemId!==viewerRows()[index+1].id)fillPreview($('next-media'),viewerRows()[index+1]);
}
async function step(dir){
  if(animating||!$('detail').open||![-1,1].includes(dir))return;
  const target=index+dir;
  if(target<0||target>=viewerTotal()){await snapBack();return}
  animating=true;const epoch=viewerEpoch;updateButtons();
  if(!viewingTrash()&&target>=items.length)await loadMore({quiet:true});
  if(epoch!==viewerEpoch||!$('detail').open)return;
  if(target>=viewerRows().length){animating=false;await snapBack();return}
  const panel=$(dir>0?'next-media':'prev-media');
  if(panel.dataset.itemId!==viewerRows()[target].id)fillPreview(panel,viewerRows()[target]);
  setZoom(false);
  // Pause active video before the slide, so a hidden video never continues.
  nativeVideo.pause();$('media').querySelector('video')?.pause();gifPlayer?.pause();
  await animateOffset(dir>0?'-100%':'100%');
  if(epoch!==viewerEpoch||!$('detail').open)return;
  const preview=[...panel.children];panel.replaceChildren();
  renderDeck(target,preview);
  animating=false;updateButtons();
}
const viewer=$('viewer');
function atBrowserZoom(){
  // Some phones are already scaled by browser/accessibility settings.
  // Only a zoom relative to the scale at opening blocks image swipes.
  return (window.visualViewport?.scale??1)>initialViewportScale*1.05;
}
function eligibleGestureTarget(target,y){
  if(!target?.closest||target.closest('button,a,input,select,textarea,.native-video-controls,.native-video-message')||!target.closest('#slide-viewport'))return false;
  const video=target.closest('video');
  // Do not steal touches on the video player's lower control strip.
  if(video&&Number.isFinite(y)&&y>=video.getBoundingClientRect().bottom-86)return false;
  return true;
}
const gestureInput=attachGestures(viewer,{
  state:()=>({blocked:animating||zoomed||zoomInput.active||atBrowserZoom()||!$('detail').open,width:viewer.clientWidth,canPrev:index>0,canNext:index<viewerTotal()-1}),
  eligible:eligibleGestureTarget,
  onDrag:x=>{cancelTap();offset(x+'px',false)},
  onStep:dir=>step(dir),
  onSnap:()=>snapBack(),
  onCancelTap:cancelTap,
  onTap:mediaTap
});
const zoomInput=attachZoomGestures(viewer,{
  eligible:(target,y)=>!animating&&$('detail').open&&canZoom()&&eligibleGestureTarget(target,y)
    &&(!videoExts.has(viewerRows()[index]?.ext)||target.closest('#media')),
  getZoom:()=>zoomValue,setZoom:applyZoom,getGeometry:mediaGeometry,
  onTakeover:kind=>{gestureInput.reset();offset('0px');if(kind!=='pan')cancelTap()},
  onTap:mediaTap
});
document.addEventListener('fullscreenchange',()=>{fullscreenControl.change();requestAnimationFrame(()=>{initialViewportScale=window.visualViewport?.scale||1;applyZoom(zoomValue)})});
function detailTextFocus(){
  if(document.activeElement?.matches?.('#detail .inline-text :is(input,textarea)')){
    const detail=$('detail');
    if(!detail.classList.contains('text-editing')){
      detail.style.setProperty('--edit-media-height',viewer.getBoundingClientRect().height+'px');
      detail.classList.add('text-editing');
    }
  }else {$('detail').classList.remove('text-editing');$('detail').style.removeProperty('--edit-media-height')}
}
$('detail').addEventListener('focusin',detailTextFocus);
$('detail').addEventListener('focusout',()=>requestAnimationFrame(detailTextFocus));
function orientationChanged(){
  detectDeviceOrientation();applyGalleryColumns();
  $('detail').classList.remove('text-editing');$('detail').style.removeProperty('--edit-media-height');
  if(!$('detail').open)return;
  cancelTap();gestureInput.cancel();zoomInput.reset();
  requestAnimationFrame(()=>requestAnimationFrame(()=>{initialViewportScale=window.visualViewport?.scale||1;applyZoom(zoomValue);detailTextFocus()}));
}
window.screen?.orientation?.addEventListener?.('change',()=>{
  if(nativeOrientation)return;
  const previous=document.documentElement.dataset.deviceOrientation;detectDeviceOrientation();
  if(previous!==document.documentElement.dataset.deviceOrientation)orientationChanged();
});
if(typeof ResizeObserver==='function')new ResizeObserver(()=>{if($('detail').open)applyZoom(zoomValue)}).observe(viewer);
viewer.addEventListener('pointerdown',e=>{if(immersive&&e.target.closest?.('video,[data-native-video]'))revealFocus()},{passive:true});
for(const control of [$('focus-controls'),$('gif-controls')]){
  control.addEventListener('pointerdown',revealFocus);control.addEventListener('focusin',revealFocus);
}
const orgDefault=()=>({groups:[],counts:{},recent:[],merged:[],canManage:false,globalAllowed:false});
const allTags=()=>[...new Set([...tags,...Object.keys(organization.counts||{}),...Object.values(nativeStatus?.edits||{}).flatMap(e=>e.patch?.tags||[])])].sort((a,b)=>a.localeCompare(b));
function tagButton(t){const f=activeFilter(),included=hasTag(f.include,t),excluded=hasTag(f.exclude,t),b=el('button','tag'+(included?' selected':excluded?' excluded':''),t);b.onclick=()=>navigateLibrary({include:[t]});b.setAttribute('aria-pressed',String(included||excluded));return b}
function renderTagTree(){
 const root=$('tags');root.replaceChildren();const visible=allTags(),available=new Set(visible),used=new Set();
 const group=(id,name,ts,color,defaultOpen=false)=>{
  const values=ts.filter(t=>available.has(t));if(!values.length&&id==='ungrouped')return;
  const section=el('section','tag-group'),head=el('button','tag-group-heading'),body=el('div','tag-group-body'),opened=expandedGroups.has(id)||defaultOpen&&!expandedGroups.has('closed:'+id);
  head.append(el('span','',opened?'▾':'▸'));if(['red','orange','yellow','green','aqua','blue','purple','pink'].includes(color)){const dot=el('span','group-dot');dot.style.backgroundColor=({red:'#ea747a',orange:'#e8a269',yellow:'#e9cd71',green:'#71c49e',aqua:'#69c7d1',blue:'#719be8',purple:'#b69de8',pink:'#dc8fbf'})[color];head.append(dot)}
  head.append(el('span','',name+' · '+values.length));head.setAttribute('aria-expanded',String(!!opened));head.onclick=()=>{if(opened){expandedGroups.delete(id);expandedGroups.add('closed:'+id)}else{expandedGroups.add(id);expandedGroups.delete('closed:'+id)}renderTagTree()};
  body.hidden=!opened;for(const t of values)body.append(tagButton(t));
  if(id==='ungrouped'){
   const heading=el('div','help-heading'),info=el('button','info-btn');
   configureHelpButton(info,'other');heading.append(head,info);section.append(heading,body);
  }else section.append(head,body);
  root.append(section);
 };
 for(const g of organization.groups||[]){for(const t of g.tags)used.add(t);group('group:'+g.id,g.name,g.tags,g.color)}
 group('ungrouped','Ungrouped Tags',visible.filter(t=>!used.has(t)),null,false);
}
function renderSearchControls(){
 const f=activeFilter();
 for(const b of $('import-window').querySelectorAll('[data-days]'))
  b.setAttribute('aria-pressed',String(f.days===Number(b.dataset.days)));
 $('window-fixed').hidden=!f.days;
 for(const k of ['from','to'])$('filter-'+k).disabled=!!f.days;
 $('window-preview').textContent=f.days ?
  periodLabel(f.days)+' · '+f.from+' – '+f.to+'. '+(standalone()?'Saved searches recalculate when opened.':'Use fixed dates to save in this library.') :
  'Choose a rolling range including today, or set fixed dates below.';
 const counts=[['tags',f.include.length+f.exclude.length+Number(f.untagged)],['properties',['extension','orientation','minWidth','minHeight','maxWidth','maxHeight','missingSource','missingDescription','uncategorized'].filter(k=>!!f[k]).length],['rating',['minRating','maxRating','minSize','maxSize'].filter(k=>f[k]!=='').length+(f.days?1:Number(!!f.from)+Number(!!f.to))]];
 for(const [key,n] of counts){const label=$('filter-section-'+key);label.textContent=label.dataset.label+(n?' · '+n:'')}
 for(const k of ['field','match','minRating','maxRating','minSize','maxSize','from','to','extension','orientation','minWidth','minHeight','maxWidth','maxHeight'])if(document.activeElement!==$('filter-'+k))$('filter-'+k).value=f[k];
 for(const k of ['missingSource','missingDescription'])$('filter-'+k).checked=f[k];
 $('filter-untagged').checked=f.untagged;$('filter-uncategorized').checked=f.uncategorized;
 if($('filter-dialog').open)renderFilterTags();
}
let tagIndex=0;
function renderFilterTags(){
 const root=$('filter-tags'),q=$('filter-tag-search').value,f=activeFilter();
 const groups=organization.groups||[],scope=$('tag-scope');
 const group=groups.find(g=>String(g.id)===scope.value);
 $('tag-scope-label').hidden=!groups.length;
 scope.replaceChildren(el('option','','All tags'));
 scope.children[0].value='';
 for(const g of groups){
  const option=el('option','',g.name);option.value=String(g.id);scope.append(option);
 }
 scope.value=group?String(group.id):'';
 const result=tagPage(allTags(),q,group?.tags,tagIndex);
 tagIndex=result.page;
 root.replaceChildren();
 const end=result.start+result.names.length;
 $('tag-prev').hidden=$('tag-next').hidden=result.total<=40;
 $('tag-prev').disabled=!tagIndex;
 $('tag-next').disabled=end>=result.total;
 $('tag-summary').textContent=result.total?(result.start+1)+'–'+end+' of '+result.total:'No matching tags';
 const selected=$('selected-search-tags');selected.replaceChildren();
 for(const mode of ['include','exclude'])for(const t of f[mode]){const b=el('button','tag '+(mode==='include'?'selected':'excluded'),(mode==='exclude'?'Not ':'')+t+' ×');b.onclick=()=>selectTag(t,mode);selected.append(b)}
 const mode=$('filter-tag-mode').value==='exclude'?'exclude':'include';
 const full=f[mode].length>=40;
 if(full)$('tag-summary').textContent+=' · Remove a tag to select another (40 max)';
 for(const t of result.names){
  const b=el('button','tag'+(hasTag(f.include,t)?' selected':hasTag(f.exclude,t)?' excluded':''),(mode==='include'?'+ ':'− ')+t);
  b.disabled=full&&!hasTag(f[mode],t);b.setAttribute('aria-pressed',String(hasTag(f[mode],t)));b.onclick=()=>selectTag(t,mode);root.append(b);
 }
}
function orgAction(node,request){
 if(!nativeMode){node.removeAttribute('href');node.tabIndex=0;node.setAttribute('role','button');
  node.onkeydown=e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();node.click()}};
  node.onclick=e=>{
   e.preventDefault();
   try{
    const action=request();
    if(action?.kind!=='searches-save'){setStatus('Connect through the Android app.');return}
    const next=normalizeSearches(action.searches);
    if(!searchesLoaded||next.length!==action.searches.length)throw Error('Cannot save this list. Reopen saved searches.');
    searchRevision=storeSearches(storage,searchRevision,next);
    profiles=next;renderSaved();$('saved-feedback').textContent='Saved on this device.';
   }catch(err){$('saved-feedback').textContent=err.message}
  };
  return;
 }
 node.href='eaglemobile://viewer/action';node.onclick=e=>{
  if(orgPending){e.preventDefault();return}
  try{const action=request();if(!action){e.preventDefault();return}
   if(action.kind==='searches-save'){
    if(!searchesLoaded)throw Error('Reopen saved searches to load the current list.');
    if(searchRevision!==null){action.searchRevision=searchRevision;action.libraryKey=nativeStatus?.libraryKey}
   }
   pendingNativeAction=action;orgPending=true;$('saved-feedback').textContent='Saving…';$('bulk-tags-feedback').textContent='Working…';$('manager-status').textContent=$('bulk-metadata-feedback').textContent='Working…'}
  catch(err){e.preventDefault();$('merge-feedback').textContent=err.message;$('manager-status').textContent=err.message;$('saved-feedback').textContent=err.message;$('bulk-tags-feedback').textContent=err.message;$('bulk-metadata-feedback').textContent=err.message}
 };
}
async function refreshOrganization(force=false){
 const library=nativeStatus?.libraryKey,epoch=++orgEpoch,before=JSON.stringify([organization,profiles,decorations]);
 try{
  if(nativeMode){
   const r=await fetch('/__eagle_mobile/organization'+(force?'?refresh=1':''));if(!r.ok)throw Error('Tag catalog unavailable');
   const data=await r.json();if(epoch!==orgEpoch||library!==nativeStatus?.libraryKey)return;
   organization={...orgDefault(),...data.organization};profiles=normalizeSearches(data.searches);
   searchRevision=data.searchRevision??null;
   searchesLoaded=Array.isArray(data.searches)&&profiles.length===data.searches.length;
   decorations=normalizeDecorations(data.folderDecorations);
   if(searchesLoaded&&searchRevision!==null)
     profilePositions(storage,nativeStatus?.libraryKey).retain(profiles.map(p=>p.id));
  }else {
   searchesLoaded=false;
   const raw=storage.getItem('ws-saved-searches'),rows=JSON.parse(raw??'[]');
   profiles=normalizeSearches(rows);
   searchRevision=raw;
   searchesLoaded=Array.isArray(rows)&&profiles.length===rows.length;
   decorations=normalizeDecorations(JSON.parse(storage.getItem('ws-folder-appearance')||'{}'));
  }
 }catch{return false}
 if(epoch===orgEpoch&&before!==JSON.stringify([organization,profiles,decorations])){renderFilters();updateNativeUI();if($('folder-manager-dialog').open)renderFolderManager();if($('saved-dialog').open&&!$('saved-tools').hidden)renderSaved();if($('tag-manager-dialog').open){renderManager();if(managerTab==='merge')renderMerge()}}
 return epoch===orgEpoch&&searchesLoaded;
}
function organizationResult(result){
 if(result.kind==='searches-save'&&!result.ok)createdRule=null;
 if(result.kind==='searches-save'&&result.ok){
  searchesLoaded=false;
  $('saved-name').value='';
  $('saved-find').value='';
  if($('saved-dialog').open)renderSaved();
 }
 orgPending=false;const msg=result.error||result.message||(result.ok?'Saved.':'Operation failed.');
 for(const id of ['saved-feedback','manager-status','bulk-tags-feedback','bulk-metadata-feedback'])$(id).textContent=msg;
 if(result.kind==='folder-remove'||result.kind==='folder-undo'){
  if(!result.ok){
   $($('folder-edit-dialog').open?'folder-edit-feedback':'folder-manager-status').textContent=msg;
   return;
  }
  if($('folder-edit-dialog').open)finishFolderEditor();
  refreshNativeStatus().then(()=>refreshMetadataGallery(true)).then(()=>setStatus(msg));
  return;
 }
 if(result.kind==='bulk-metadata'){
  if(result.ok){
    if(recentChange&&recentChange.libraryKey===nativeStatus?.libraryKey)try{
      storage.setItem('ws-quick-edit:'+recentChange.libraryKey,JSON.stringify(recentChange));
    }catch{}
    $('bulk-metadata-dialog').close();
    refreshNativeStatus().then(()=>refreshMetadataGallery()).then(()=>setStatus(msg));
  }
  recentChange=null;
  return;
 }
 if(result.kind==='folder-appearance-save'){$('appearance-status').textContent=msg;if(result.ok)refreshOrganization().then(closeAppearance);return}
 if(result.kind==='tag-preview'){
  if(managerTab==='unassign'){
   const same=result.ok&&result.preview&&unassignRequest&&JSON.stringify(result.preview.tags)===JSON.stringify(unassignRequest)&&JSON.stringify([...selectedTags])===JSON.stringify(unassignRequest);
   unassignRequest=null;unassignPreview=same?result.preview:null;
   $('unassign-feedback').textContent=same?result.preview.affected+' active media items affected':msg;
   $('unassign-apply').hidden=!same||!result.preview.affected;return;
  }
  if(splitRequested){
   const target=splitRequested;splitRequested=null;
   splitPreview=result.ok&&result.preview?.target===target&&mergedTarget===target?result.preview:null;
   renderManager();$('split-feedback').textContent=splitPreview?splitPreview.affected+' unique media items · '+splitPreview.changed+' tag lists to update · Restore '+splitPreview.replacement.join(', '):msg;
   return
  }
  const requested=mergePreviewRequest;mergePreviewRequest=null;
  if(result.ok&&result.preview&&requested&&JSON.stringify(result.preview.sources)===JSON.stringify([...mergeSources])&&requested.target===$('merge-target').value.trim()&&typeof result.preview.target==='string'&&tagKey(result.preview.target)===tagKey(requested.target)){
   mergePreview=result.preview;$('merge-target').value=result.preview.target;
   $('merge-feedback').textContent=result.preview.affected+' unique media items · '+result.preview.sourceCount+' source tags · '+(result.preview.existing?'Existing':'New')+' destination';$('merge-apply').hidden=false;
  }else{$('merge-feedback').textContent=result.ok?'Selection changed. Preview again.':msg;$('merge-apply').hidden=true}return
 }
 if(result.kind==='local-trash'){
  if($('detail').open){if(result.ok)closeDetail(viewingTrash());else {viewerStatus(msg,5000);updateNativeDetail()}}
  if($('trash-dialog').open){trashChosen.clear();refreshTrash(trashOffset).then(()=>$('trash-status').textContent += ' · '+msg);}
  refreshNativeStatus().then(()=>refreshMetadataGallery(true)).then(()=>setStatus(msg));return;
 }
 if(result.kind==='trash-command'){if($('detail').open){if(result.ok)closeDetail(false);else viewerStatus(msg,5000)}refreshNativeStatus();refreshMetadataGallery(true).then(()=>setStatus(msg));return}
 if(result.kind==='tag-command'&&$('folder-edit-dialog').open){$('folder-edit-feedback').textContent=msg;if(result.ok){finishFolderEditor();}refreshMetadataGallery(true);refreshOrganization(true);return}
 if(result.kind==='bulk-tags'&&$('paste-tags-dialog').open){$('paste-feedback').textContent=msg;if(result.ok){$('paste-tags-dialog').close();refreshNativeStatus();if($('detail').open&&!viewingTrash()&&items[index])readFullDetail(items[index]);else refreshMetadataGallery()}return}
 if(result.kind==='tag-command'&&managerTab==='unassign'){unassignPreview=null;$('unassign-apply').hidden=true;$('unassign-feedback').textContent=msg;if(result.ok)managerBack()}
 if(result.kind==='tag-command'&&managerTab==='merge'){invalidateMerge();$('merge-feedback').textContent=msg;if(result.ok)mergeSources.clear();renderMerge()}
 if(result.kind==='tag-command'&&managerTab==='merged'){splitPreview=null;$('split-apply').hidden=true;$('split-feedback').textContent=msg;if(result.ok)mergedTarget=null;else refreshOrganization(true)}
 if(!result.ok&&result.kind==='tag-command'&&!/^Cancelled\.?$/.test(msg)){refreshOrganization(true);refreshMetadataGallery()}
 if(result.ok){if(result.kind==='tag-command'){
  managerEdit=null;resetTagSelection();
  if(fromBatch)managerBack();
  if(managerDialog.open){renderManager();$('manager-status').textContent=msg}
  refreshMetadataGallery();
 }if(result.kind==='bulk-tags'){refreshNativeStatus();refreshMetadataGallery()};refreshOrganization(result.kind==='tag-command')}
}
function loadProfile(profile){hideSearchSuggestions();if(selectionView)returnGallery();resetGalleryMode();setActiveFilter(profile.filter.days?rollingFilter(profile.filter,profile.filter.days):profile.filter);preferences.sort=sortOptions.some(x=>x[0]===profile.sort)?profile.sort:'import-desc';shuffled=false;savePreferences(storage,preferences);closeActionMenus();closeSidebar();renderFilters();return reload()}
function renderQuickAccess(){
 const root=$('quick-access');root.replaceChildren();
 for(const f of folders.filter(f=>decorations[f.id]?.pinned)){
  const b=el('button','folder');b.append(folderIcon(f.id),el('span','folder-name',f.name));b.onclick=()=>selectFolder(f.id);root.append(b);
 }
 for(const p of profiles.filter(p=>p.favorite)){
  const b=el('button','folder');b.append(icon('star'),el('span','folder-name',p.name));b.onclick=()=>loadProfile(p);root.append(b);
 }
 $('quick-access-section').hidden=!root.children.length;
}
function renderSavedNav(){
 const root=$('saved-nav');root.replaceChildren();renderQuickAccess();
 for(const profile of [...profiles].sort((a,b)=>Number(b.favorite)-Number(a.favorite)||a.name.localeCompare(b.name))){
  const b=el('button','folder');b.append(icon('search'),el('span','folder-name',profile.name));b.onclick=()=>loadProfile(profile);root.append(b);
 }
 if(!profiles.length)root.append(el('small','muted','No saved searches'));
}
function currentSearchRules(){
 if(selectionView&&!selectionView.rule)throw Error('Return to the library to save a search.');
 applyPendingSearch();
 const filter=collectionFilter(activeFilter(),selectionView?.rule);
 if(filter.days&&(!standalone()||searchRevision===null||!nativeStatus?.libraryKey))
  throw Error('Save rolling dates in an on-device library. Choose Keep these dates fixed for a paired search.');
 if(filter.field&&!filter.q.trim())throw Error('Enter search text before saving a field search.');
 if(filter.field&&!standalone())throw Error('Save field searches in an on-device library. Older paired viewers may ignore the field.');
 // Older paired viewers cannot restore these fields.
 if((filter.missingSource||filter.missingDescription)&&!standalone())throw Error('Save metadata filters in an on-device library. Older paired viewers may ignore them.');
 if((filter.orientation?.includes(':')||filter.maxWidth||filter.maxHeight)&&!standalone())throw Error('Save exact ratios and pixel limits in an on-device library. Older paired viewers may ignore this filter.');
 encodeFilter(filter);
 return {filter,sort:selectionView&&selectionView.sort!=='selection'?selectionView.sort:preferences.sort};
}
function editSearch(profile,describe){
 const list=$('saved-list'),library=nativeStatus?.libraryKey;
 const name=el('input');name.value=profile.name;name.maxLength=100;
 name.setAttribute('aria-label','Search name');
 const choice=el('input');choice.type='checkbox';
 const replace=el('label','saved-choice');replace.append(choice,el('span','','Use current filters and sort'));
 const save=el('a','inline-save','Save changes'),cancel=el('button','quiet','Cancel');
 const remove=el('button','quiet danger-action','Delete…');
 let rules;
 const preview=el('p','muted');
 try{
  rules=currentSearchRules();
  preview.textContent=describe(rules);
  if(JSON.stringify(rules.filter)===JSON.stringify(profile.filter)&&rules.sort===profile.sort){
   choice.disabled=true;preview.textContent='Current rules already match.';
  }
 }catch(error){choice.disabled=true;preview.textContent=error.message}
 const request=(nextName,nextRules)=>{
  if(nativeStatus?.libraryKey!==library||!$('saved-dialog').open)throw Error('Reopen this library.');
  return {kind:'searches-save',searches:changeSearch(profiles,profile,nextName,nextRules)};
 };
 orgAction(save,()=>{
  if(choice.checked&&(!rules||JSON.stringify(currentSearchRules())!==JSON.stringify(rules)))throw Error('Filters changed. Reopen the search.');
  return request(name.value,choice.checked?rules:null);
 });
 cancel.onclick=savedBack;
 const actions=el('div','saved-row-actions');
 actions.append(save,cancel,remove);
 const positions=profilePositions(storage,library);
 if(positions.get(profile.id)){
   const forget=el('button','quiet','Forget feed position');
   forget.onclick=()=>{
     if(library!==nativeStatus?.libraryKey)return;
     if(positions.forget(profile.id)){
       forget.remove();name.focus();
       $('saved-feedback').textContent='Position cleared for this search. Continue feed is unchanged.';
     }else $('saved-feedback').textContent='Could not clear this position.';
   };
   actions.append(forget);
 }
 remove.onclick=()=>{
  const confirm=el('a','offline-action danger-action','Delete search');
  orgAction(confirm,()=>request(null));
  const restore=[...actions.children];
  const undo=el('button','quiet','Keep search');undo.onclick=()=>{actions.replaceChildren(...restore);remove.focus()};
  actions.replaceChildren(el('p','','Delete “'+profile.name+'”? Media stays in the library.'),undo,confirm);
  undo.focus();
 };
 $('saved-feedback').textContent='';
 $('saved-tools').hidden=true;
 list.replaceChildren(el('strong','','Edit saved search'),name,el('strong','','Saved rules'),el('p','muted',describe(profile)),replace,preview,actions);
 name.focus();
}
function savedBack(){
 if(!$('saved-dialog').open)return false;
 if($('saved-tools').hidden||$('saved-find').value){
  if(!$('saved-tools').hidden)$('saved-find').value='';
  renderSaved();$('saved-find').focus();return true;
 }
 return false;
}
function renderSaved(){
 renderSavedNav();$('saved-tools').hidden=false;
 const list=$('saved-list');list.replaceChildren();
 const names=new Map(folders.map(f=>[f.id,f.name])),sorts=new Map(sortOptions);
 const describe=p=>describeSearch(p,names,sorts);
 const f=activeFilter();
 $('saved-preview').hidden=!f.days;
 $('saved-preview').textContent=f.days?'Save a rolling rule · '+describe({filter:f,sort:preferences.sort})+' · '+f.from+' – '+f.to:'';
 $('saved-undo').hidden=true;
 if(createdRule&&searchesLoaded&&searchRevision!==null){
  try{
   undoCreatedSearch(profiles,createdRule,nativeStatus?.libraryKey);
   $('saved-undo').textContent='Undo new search · '+createdRule.added.name;
   $('saved-undo').hidden=false;
  }catch{createdRule=null}
 }
 const q=($('saved-find').value||'').trim().toLowerCase();
 const positions=profilePositions(storage,nativeStatus?.libraryKey).all();
 for(const profile of [...profiles].sort((a,b)=>Number(b.favorite)-Number(a.favorite)||a.name.localeCompare(b.name))){
  const summary=describe(profile);
  if(q&&!(profile.name+' '+summary).toLowerCase().includes(q))continue;
  const row=el('div','org-row'),load=el('button','org-row-name',profile.name);load.onclick=()=>loadProfile(profile);
  const actions=el('div','saved-row-actions'),pin=el('a','offline-action'),edit=el('button','quiet','Edit');
  edit.setAttribute('aria-label','Edit search · '+profile.name);
  edit.onclick=()=>editSearch(profile,describe);
  const pinLabel=profile.favorite?'Unpin from Quick access':'Pin to Quick access';pin.append(icon('star'));pin.setAttribute('aria-label',pinLabel+' · '+profile.name);pin.title=pinLabel;pin.setAttribute('aria-pressed',String(profile.favorite));
  orgAction(pin,()=>({kind:'searches-save',searches:profiles.map(p=>p.id===profile.id?{...p,favorite:!p.favorite}:p)}));
  const feed=el('button','quiet saved-feed','Feed');
  feed.setAttribute('aria-label','Open feed · '+profile.name);
  const library=nativeStatus?.libraryKey;
  const available=()=>nativeStatus?.libraryKey===library&&profiles.some(p=>p.id===profile.id&&JSON.stringify(p)===JSON.stringify(profile));
  const launch=async resume=>{
    if(!available())return;
    if(resume){
      const valid=await refreshOrganization();
      if(!$('saved-dialog').open||document.hidden||library!==nativeStatus?.libraryKey)return;
      if(!valid||!available()){
        $('saved-feedback').textContent='Search changed or unavailable. Review the list and try again.';
        return;
      }
    }
    const pending=loadProfile(profile),epoch=generation;
    await pending;
    if(epoch===generation&&!document.hidden&&available())return openMediaFeed(resume,{id:profile.id,available});
  };
  feed.onclick=()=>launch(false);
  if(positions.has(profile.id)){
    const resume=el('button','quiet saved-resume','Resume');
    resume.setAttribute('aria-label','Resume feed · '+profile.name);
    resume.onclick=()=>launch(true);
    actions.append(resume);
    feed.textContent='From start';
    feed.setAttribute('aria-label','Start feed from first result · '+profile.name);
  }
  actions.append(feed,pin,edit);row.classList.add('saved-row');
  row.append(load,el('small','muted saved-summary',summary),actions);list.append(row);
 }
 if(!list.children.length)list.append(el('p','muted',profiles.length?'No matching searches':'No saved searches yet.'));
}
function openSaved(){openActionMenu('saved-dialog');$('saved-name').value='';$('saved-find').value='';$('saved-feedback').textContent='';renderSaved();refreshOrganization()}
$('saved-find').oninput=renderSaved;
$('saved-dialog').addEventListener('cancel',e=>{if(savedBack())e.preventDefault()});
orgAction($('saved-add'),()=>{
 const name=$('saved-name').value.trim();
 if(!name)throw Error('Enter a search name.');
 if(profiles.length>=50)throw Error('Maximum 50 saved searches.');
 const rules=currentSearchRules();
 const added={id:crypto.randomUUID?.()||Date.now().toString(36)+'-'+Math.random().toString(36).slice(2),name,...rules,favorite:false};
 createdRule=rules.filter.days?{key:nativeStatus.libraryKey,added:normalizeSearches([added])[0]}:null;
 return {kind:'searches-save',searches:[...profiles,added]};
});
orgAction($('saved-undo'),()=>{
 if(searchRevision===null||!$('saved-dialog').open)throw Error('Reopen saved searches.');
 return {kind:'searches-save',searches:undoCreatedSearch(profiles,createdRule,nativeStatus?.libraryKey)};
});
let managerEdit=null,members=new Set(),bulkTags=new Set();
function canOrganize(){return nativeMode&&nativeStatus?.editing&&(standalone()||nativeStatus.online&&!offlineMode)}
function managerWritable(){return Boolean(canOrganize()&&organization.canManage)}
function folderWritable(){return Boolean(canOrganize()&&organization.folderManage)}
function renderFolderManager(){
 const root=$('folder-manager-list'),q=$('folder-manager-search').value.trim().toLowerCase(),writable=folderWritable();
 root.replaceChildren();$('folder-create-root').disabled=!writable;
 const status=$('folder-manager-status');
 status.textContent=writable?'':'Read-only · Connect to an editing-enabled, unrestricted library to make changes.';
 if(!standalone())status.textContent+=' Folder removal is unavailable through WingShelf Connect. Manage it in Eagle Desktop.';
 if(writable&&standalone()&&nativeStatus.folderUndo){
  const undo=el('a','inline-save','Undo removal of '+nativeStatus.folderUndo);
  const {libraryKey,metadataVersion:version}=nativeStatus;
  orgAction(undo,()=>({kind:'folder-undo',libraryKey,version}));
  status.append(undo);
 }
 const parents=new Map(folders.map(f=>[f.id,f.parentId])),hasChildren=new Set(folders.map(f=>f.parentId).filter(Boolean));
 const hidden=f=>{const visited=new Set();let parent=f.parentId;while(parent&&!visited.has(parent)){if(managerCollapsed.has(parent))return true;visited.add(parent);parent=parents.get(parent)}return false};
 for(const f of folders){
  if(q?!f.name.toLowerCase().includes(q):hidden(f))continue;
  const row=el('div','folder-manager-row');row.style.setProperty('--folder-depth',String(Math.min(f.depth||0,5)));
  if(hasChildren.has(f.id)){const toggle=el('button','folder-expand',managerCollapsed.has(f.id)?'▸':'▾');toggle.setAttribute('aria-label',(managerCollapsed.has(f.id)?'Expand ':'Collapse ')+f.name);toggle.setAttribute('aria-expanded',String(!managerCollapsed.has(f.id)));toggle.onclick=()=>{if(managerCollapsed.has(f.id))managerCollapsed.delete(f.id);else managerCollapsed.add(f.id);renderFolderManager()};row.append(toggle)}else row.append(el('span','folder-expand-spacer'));
  const copy=el('button','folder-copy folder-manager-link');copy.append(el('strong','folder-name',f.name),el('small','muted',Number.isFinite(f.count)?f.count+' media':f.description||''));copy.prepend(folderIcon(f.id));copy.onclick=()=>{closeActionMenus();selectFolder(f.id)};row.append(copy);
  const add=el('button','folder-action','+');add.setAttribute('aria-label','New subfolder in '+f.name);add.disabled=!writable;add.onclick=()=>openFolderEditor(null,f.id);
  const edit=el('button','folder-action','✎');edit.setAttribute('aria-label','Edit '+f.name);edit.disabled=!writable;edit.onclick=()=>openFolderEditor(f,f.parentId??null);const appearance=el('button','folder-action');iconButton(appearance,'palette');appearance.setAttribute('aria-label','Appearance of '+f.name);appearance.onclick=()=>openAppearance(f);row.append(add,edit,appearance);root.append(row)
 }
 if(!root.children.length)root.append(el('p','muted','No folders found.'));
}
function renderAppearance(){const d={color:$('folder-color').value,symbol:$('folder-symbol').value,pinned:$('folder-pin').checked};$('appearance-preview').replaceChildren(folderIcon(appearanceRow?.id,d),el('strong','',appearanceRow?.name||''));
 for(const [id,value] of [['folder-color-options',d.color],['folder-symbol-options',d.symbol]])for(const button of $(id).children)button.setAttribute('aria-pressed',String(button.dataset.value===value))}

function openAppearance(f){
 appearanceRow=f;const d=folderDecoration(decorations[f.id]);
 $('folder-color').value=d.color;$('folder-symbol').value=d.symbol;$('folder-pin').checked=d.pinned;$('appearance-status').textContent='';
 $('folder-manager-dialog').close();$('folder-appearance-dialog').showModal();renderAppearance();
}
function closeAppearance(){if(!$('folder-appearance-dialog').open)return false;$('folder-appearance-dialog').close();appearanceRow=null;$('folder-manager-dialog').showModal();renderFolderManager();return true}
for(const [id,values] of [['folder-color',Object.keys(folderColors)],['folder-symbol',folderSymbols]]){
 for(const value of values){
  const button=el('button',id==='folder-color'?'appearance-color':'appearance-symbol');button.type='button';button.dataset.value=value;
  const label=value[0].toUpperCase()+value.slice(1);button.title=label;button.setAttribute('aria-label',label);
  if(id==='folder-color'){const swatch=el('span','appearance-swatch');swatch.style.setProperty('--swatch',folderColors[value]||'var(--muted)');button.append(swatch)}
  else button.append(icon(value));
  button.onclick=()=>{$(id).value=value;renderAppearance()};$(id+'-options').append(button)
 }$(id).onchange=renderAppearance
}
$('folder-pin').onchange=renderAppearance;$('folder-appearance-close').onclick=closeAppearance;
$('folder-appearance-dialog').addEventListener('cancel',e=>{e.preventDefault();closeAppearance()});
$('appearance-reset').onclick=()=>{$('folder-color').value='default';$('folder-symbol').value='folder';$('folder-pin').checked=false;renderAppearance()};
const appearanceSave=$('appearance-save');
if(nativeMode)orgAction(appearanceSave,()=>{
 if(!appearanceRow)throw Error('Folder unavailable.');
 const value=folderDecoration({color:$('folder-color').value,symbol:$('folder-symbol').value,pinned:$('folder-pin').checked});
 return {kind:'folder-appearance-save',id:appearanceRow.id,appearance:value};
});else appearanceSave.onclick=()=>{
 if(!appearanceRow)return;
 const next=normalizeDecorations({...decorations,[appearanceRow.id]:folderDecoration({color:$('folder-color').value,symbol:$('folder-symbol').value,pinned:$('folder-pin').checked})});
 try{storage.setItem('ws-folder-appearance',JSON.stringify(next));decorations=next;renderFilters();closeAppearance()}catch{$('appearance-status').textContent='Could not save appearance.'}
};
function openFolderManager(){openActionMenu('folder-manager-dialog');$('folder-manager-search').value='';renderFolderManager();refreshMetadataGallery(true)}
$('folder-manager-open').onclick=openFolderManager;$('folder-manager-close').onclick=closeActionMenus;
$('folder-manager-refresh').onclick=()=>refreshMetadataGallery(true);$('folder-manager-search').oninput=renderFolderManager;
let trashOffset=0,trashSearchTimer=null;
function trashFilterChanged(){clearTimeout(trashSearchTimer);trashSearchTimer=setTimeout(()=>{if($('trash-dialog').open)refreshTrash(0)},160)}
function toggleTrashRow(id,check){if(trashChosen.has(id))trashChosen.delete(id);else if(trashChosen.size<100)trashChosen.add(id);check.checked=trashChosen.has(id);syncTrashActions()}
function openTrashDetail(i){
 if(i<0||i>=trashRows.length||$('detail').open)return;
 trashScroll=$('trash-dialog').querySelector('.action-body').scrollTop;
 trashDeck=[...trashRows];$('trash-dialog').close();$('trash-list').replaceChildren();trashVideoPreviews.refresh();openDetail(i);
}
function trashAction(op,ids=[...trashChosen]){
 if(!localTrashEnabled()||!nativeStatus.localTrashReady)throw Error('Local Trash storage is unavailable.');
 if(!['empty','reset-deleted'].includes(op)&&(!ids.length||ids.length>100))throw Error('Select 1–100 media items.');
 return {kind:'local-trash',op,ids};
}
function syncTrashActions(){
 const local=localTrashEnabled(),busy=orgPending||nativeStatus?.metadataBusy||nativeStatus?.syncing||!nativeStatus?.localTrashReady;
 $('trash-local-actions').hidden=!local;$('trash-selected-count').textContent=trashChosen.size+' selected';
 $('trash-select-page').disabled=busy||!trashRows.length;$('trash-clear-selection').disabled=!trashChosen.size||busy;
 for(const id of ['trash-restore','trash-delete','trash-empty','trash-reset-deleted'])$(id).setAttribute('aria-disabled',String(busy||(['trash-restore','trash-delete'].includes(id)&&!trashChosen.size)));
}
function renderTrashCards(){
 const list=$('trash-list'),epoch=trashEpoch;list.replaceChildren();list.dataset.columns=galleryColumns(preferences,document.documentElement.dataset.deviceOrientation);list.dataset.spacing=preferences.spacing;
  for(const [i,x] of trashRows.entries()){
   const row=el('button','trash-card tile-hit'),preview=el('div','thumb trash-preview'),image=el('img');
   row.setAttribute('aria-label','View '+x.name);row.onclick=()=>openTrashDetail(i);
   image.alt='';image.loading='lazy';image.decoding='async';image.src='/api/trash/'+(x.ext==='gif'&&preferences.gifGallery?'media/':'thumb/')+encodeURIComponent(x.id)+'?scan='+epoch;
   image.onerror=()=>{if(image.parentNode===preview)image.replaceWith(el('div','fallback',(x.ext||'FILE').toUpperCase()+' · Open to view'))};
   preview.append(image);if(x.ext)preview.append(el('span','format',x.ext.toUpperCase()));
   if(videoExts.has(x.ext))trashVideoPreviews.watch(preview,x,image);
   row.append(preview,el('span','trash-name',x.name));
   if(localTrashEnabled()){
    const wrap=el('div','trash-entry'),check=el('input','trash-check');check.type='checkbox';check.checked=trashChosen.has(x.id);
    check.setAttribute('aria-label','Select '+x.name);
    check.onchange=()=>{if(check.checked&&trashChosen.size<100)trashChosen.add(x.id);else{trashChosen.delete(x.id);check.checked=false}syncTrashActions()};
    let pressTimer=null,start=null,longPressed=false;
    const stopPress=()=>{clearTimeout(pressTimer);pressTimer=null;start=null};
    row.onpointerdown=e=>{if(e.button!==undefined&&e.button!==0)return;longPressed=false;start=[e.clientX,e.clientY];pressTimer=setTimeout(()=>{if(start){longPressed=true;toggleTrashRow(x.id,check);haptic()}},500)};
    row.onpointermove=e=>{if(start&&Math.hypot(e.clientX-start[0],e.clientY-start[1])>9)stopPress()};
    row.onpointerup=row.onpointercancel=row.onpointerleave=stopPress;
    row.oncontextmenu=e=>{e.preventDefault()};
    row.onclick=()=>{if(longPressed){longPressed=false;return}if(trashChosen.size)toggleTrashRow(x.id,check);else openTrashDetail(i)};

    const desktop=x.desktopTrash==='confirmed'?'Eagle Trash confirmed':x.desktopTrash==='local-only'?'Local only':'Eagle move unconfirmed';
    wrap.append(row,check,el('small','muted trash-desktop-status',desktop));list.append(wrap)
   }else list.append(row)
  }
  syncTrashActions();
}
async function refreshTrash(offset=0){
 const epoch=++trashEpoch,list=$('trash-list');trashRows=[];trashChosen.clear();list.replaceChildren();$('trash-more').hidden=true;$('trash-prev').hidden=true;$('trash-status').textContent='Reading Trash…';
 const local=localTrashEnabled();$('trash-filters').hidden=!local;$('trash-overflow').hidden=!local;$('trash-hint').textContent=local?'Stored on this device. Restore and permanent deletion do not change Eagle.':'View deleted media. Restore or permanently delete in Eagle Desktop.';
 $('trash-local-actions').hidden=!local;syncTrashActions();
 if(!local&&(offlineMode||!nativeStatus?.online)){$('trash-status').textContent='Connect to Eagle to view Trash.';return}
 try{
  const params=new URLSearchParams({offset:String(offset)});if(local){params.set('q',$('trash-search').value||'');params.set('type',$('trash-type').value||'all');params.set('sort',$('trash-sort').value||'deleted-desc')}const data=await api('/api/trash?'+params);
  if(epoch!==trashEpoch||!$('trash-dialog').open)return;
  trashOffset=offset;trashRows=data.items||[];
  renderTrashCards();
  const whole=data.trashTotal??data.total??0;$('trash-status').textContent=(data.total||0)+(whole!==data.total?' matching · '+whole+' in Trash':' items in Trash')+(data.total>0?' · '+(offset+1)+'–'+(offset+trashRows.length):'')+(local?' · '+(Number(data.bytes||0)/1048576).toFixed(1)+' MB':(data.skipped?' · '+data.skipped+' unreadable/unknown entries; refresh to retry':''));
  $('trash-empty').hidden=!(whole>0);$('trash-reset-deleted').hidden=!(data.deletedExclusions>0);
  if(offset>0&&!trashRows.length){refreshTrash(Math.max(0,offset-120));return}
  $('trash-more').hidden=!data.more;$('trash-prev').hidden=offset===0;
 }catch(e){if(epoch===trashEpoch)$('trash-status').textContent=e.message}
}
function openTrash(){openActionMenu('trash-dialog');$('trash-search').value='';$('trash-type').value='all';$('trash-sort').value='deleted-desc';$('trash-overflow').removeAttribute('open');refreshTrash()}
$('trash-search').oninput=trashFilterChanged;$('trash-type').onchange=$('trash-sort').onchange=()=>{clearTimeout(trashSearchTimer);refreshTrash(0)};
orgAction($('trash-detail-restore'),()=>$('trash-detail-restore').getAttribute('aria-disabled')==='true'||!viewingTrash()?null:trashAction('restore',[viewerRows()[index].id]));
$('trash-dialog').addEventListener('cancel',e=>{e.preventDefault();closeActionMenus()});
$('trash-refresh').onclick=()=>refreshTrash();$('trash-more').onclick=()=>refreshTrash(trashOffset+120);$('trash-prev').onclick=()=>refreshTrash(Math.max(0,trashOffset-120));$('trash-close').onclick=closeActionMenus;
$('trash-select-page').onclick=()=>{trashChosen=new Set(trashRows.slice(0,100).map(row=>row.id));renderTrashCards()};
$('trash-clear-selection').onclick=()=>{trashChosen.clear();renderTrashCards()};
for(const [id,op] of [['trash-restore','restore'],['trash-delete','delete'],['trash-empty','empty'],['trash-reset-deleted','reset-deleted']]){
 orgAction($(id),()=>$(id).getAttribute('aria-disabled')==='true'?null:trashAction(op));
}
function finishFolderEditor(){const back=folderManagerReturn;folderManagerReturn=false;$('folder-edit-dialog').close();folderEdit=null;if(back){$('folder-manager-dialog').showModal();renderFolderManager()}}
function openFolderEditor(row,parent){
 if(!folderWritable())return;
 folderManagerReturn=$('folder-manager-dialog').open;
 const remove=$('folder-remove');
 remove.hidden=!row||!standalone();
 if(!remove.hidden){
  const {libraryKey,metadataVersion:version}=nativeStatus;
  orgAction(remove,()=>({kind:'folder-remove',id:row.id,libraryKey,version}));
 }
 folderEdit={row,parent};$('folder-edit-title').textContent=row?'Edit folder':parent?'New subfolder':'New folder';
 $('folder-edit-parent').textContent='Parent: '+(folders.find(f=>f.id===parent)?.name||'Library root');
 $('folder-edit-name').value=row?.name||'';$('folder-edit-description').value=row?.description||'';$('folder-edit-feedback').textContent='';openActionMenu('folder-edit-dialog');
}
$('folder-create-root').onclick=()=>openFolderEditor(null,null);
$('folder-edit-close').onclick=finishFolderEditor;
$('folder-edit-dialog').addEventListener('cancel',e=>{e.preventDefault();finishFolderEditor()});
orgAction($('folder-edit-save'),()=>{
 if(!folderWritable()||!folderEdit)throw Error('Folder editing is unavailable.');
 const name=$('folder-edit-name').value.trim(),description=$('folder-edit-description').value,{row,parent}=folderEdit;
 if(!name)throw Error('Enter a folder name.');
 return {kind:'tag-command',command:{op:row?'folder-save':'folder-create',name,description,parentId:parent,...(row?{id:row.id,base:{name:row.name,description:row.description||''}}:{})}}
});
function openPaste(ids){
 if(!copiedTags.length||!ids.length||ids.length>500){setStatus('Select 1–500 media items and copy tags first.');return}
 pasteIds=[...ids];$('paste-summary').textContent=ids.length+' media · '+copiedTags.length+' copied tags';$('paste-preview').textContent=copiedTags.join(' · ');$('paste-feedback').textContent='';$('paste-tags-dialog').showModal();
}
$('copy-item-tags').onclick=()=>{if(!detailRow)return;copiedTags=[...fieldValue(withEdits(detailRow),'tags')];$('paste-item-tags').hidden=!inlineAllowed()||!copiedTags.length;viewerStatus(copiedTags.length+' tags copied',2000)};
$('paste-item-tags').onclick=()=>{if(detailRow)openPaste([detailRow.id])};
$('paste-selection-tags').onclick=()=>openPaste([...chosen]);
$('paste-close').onclick=()=>$('paste-tags-dialog').close();
for(const [id,mode] of [['paste-add','add'],['paste-replace','replace']])orgAction($(id),()=>{if(!nativeStatus?.editing||!pasteIds.length||!copiedTags.length)throw Error('Paste is unavailable.');return {kind:'bulk-tags',ids:pasteIds,tags:copiedTags,mode,paste:true}});
const managerDialog=$('tag-manager-dialog'),managerBody=managerDialog.querySelector('.action-body');
const selectedTags=new Set();
let groupId=null,overview=null,selecting=false,fromBatch=false,batchReturnTab='tags',unassignPreview=null,unassignRequest=null;
const cancelHolds=[];
const currentGroup=()=>organization.groups.find(g=>g.id===groupId);
const firstTag=()=>selectedTags.values().next().value;
function resetTagSelection(){
 selectedTags.clear();
 selecting=false;
 $('group-targets').hidden=true;
}
function updateTagActions(){
 const group=currentGroup(),size=selectedTags.size,can=managerWritable(),global=can&&organization.globalAllowed;
 $('manager-count').textContent=selecting?size+' selected':group?'':'Select tags to manage';
 $('manager-select').textContent=selecting?'Cancel':'Select';
 $('manager-batch').hidden=!selecting||!size;
 $('manager-back').hidden=managerTab==='tags'&&!group&&!selecting;
 $('group-show').hidden=selecting||!group;
 $('group-show').disabled=!group?.tags.length;
 $('manager-group').disabled=!can||!size;
 $('manager-merge').disabled=!global||!organization.batchMerge||!size||size>20;
 if(size>20)$('manager-count').textContent+=' · Merge limit 20';
 $('manager-remove').hidden=!group;
 $('manager-remove').disabled=!size||!can||group?.restricted;
 $('manager-rename').hidden=size!==1;
 $('manager-rename').disabled=!global;
 $('manager-show').disabled=!size||size>40;
 $('manager-unassign').disabled=!global||!size||size>20;
 for(const b of managerDialog.querySelectorAll('.manager-tag')){
  const on=selectedTags.has(b.dataset.tagName);
  b.classList.toggle('selected',on);
  b.setAttribute('aria-pressed',String(on));
  const check=b.parentNode.querySelector('.manager-check');if(check){check.setAttribute('aria-pressed',String(on));check.textContent=on?'✓':'';check.classList.toggle('selected',on)}
 }
}
function toggleManagerTag(t){
 haptic();selecting=true;
 if(selectedTags.has(t))selectedTags.delete(t);else selectedTags.add(t);
 $('group-targets').hidden=true;
 updateTagActions();
}
const tagPalette={red:'#f38686',orange:'#f2a15c',yellow:'#eed363',green:'#73c991',aqua:'#69d1ce',blue:'#85baff',purple:'#be9cef',pink:'#ed94bd'};
function tagCell(t){
 const row=el('div','manager-tag-row'),b=el('button','manager-tag'),check=el('button','manager-check');
 row.dataset.tagName=t;b.dataset.tagName=t;
 check.setAttribute('aria-label','Select '+t);check.onclick=()=>toggleManagerTag(t);
 const dot=el('span','manager-dot'),group=currentGroup()||organization.groups.find(g=>g.tags.includes(t));
 if(group)dot.style.backgroundColor=tagPalette[group.color]||'var(--accent)';
 b.append(dot,el('span','manager-label',t),el('span','manager-usage',String(organization.counts?.[t]??'—')));
 if(organization.merged.some(r=>r.target===t))b.append(el('span','manager-favorite','⇄'));
 const hold=()=>{if(managerDialog.open&&!managerEdit)toggleManagerTag(t)};
 cancelHolds.push(bindTagPress(b,()=>{
  if(selecting){toggleManagerTag(t);return}
  closeActionMenus();navigateLibrary({include:[t]});
 },hold));
 row.append(check,b);return row;
}
function stopTagHolds(){for(const cancel of cancelHolds.splice(0))cancel()}
function openGroup(g){
 overview={q:$('manager-search').value,scroll:managerBody.scrollTop,list:$('manager-groups').scrollTop};
 groupId=g.id;resetTagSelection();$('manager-search').value='';
 renderManager();managerBody.scrollTop=0;
}
function leaveGroup(){
 const pos=overview;
 groupId=null;overview=null;resetTagSelection();
 $('manager-search').value=pos?.q||'';
 renderManager();managerBody.scrollTop=pos?.scroll||0;$('manager-groups').scrollTop=pos?.list||0;
}
function closeManagerMore(){ $('manager-more').hidden=true;$('manager-menu').setAttribute('aria-expanded','false'); }
function managerLayout(){
 const group=currentGroup(),editing=!!managerEdit,detail=!!group&&!editing&&!['merge','unassign'].includes(managerTab),mergedDetail=managerTab==='merged'&&!!mergedTarget;
 const browse=['tags','folders','other'].includes(managerTab)&&!editing&&!detail;
 managerDialog.querySelector('.manager-navigation').hidden=!browse;
 $('manager-title').textContent=editing?(managerEdit.op==='group-create'?'New tag group':managerEdit.op==='group-save'?'Edit tag group':'Rename tag'):detail?group.name:mergedDetail?mergedTarget:({merge:'Merge Tags',unassign:'Remove Tags',merged:'Merge History'}[managerTab]||'Tag Manager');
 const helpKey=editing?(managerEdit.op.startsWith('group-')?'groups':null):managerTab==='merge'?'merge':managerTab==='folders'?'groups':managerTab==='other'?'other':managerTab==='merged'?'merged':'tags';
 $('manager-help').hidden=detail||!helpKey;
 if(helpKey)configureHelpButton($('manager-help'),helpKey);
 $('manager-menu').hidden=!browse;
 if(!browse)closeManagerMore();
 $('manager-edit').hidden=!detail;
 $('manager-edit').disabled=!managerWritable()||group?.restricted;
 $('group-add').disabled=$('manager-edit').disabled;
 $('manager-back').hidden=browse&&managerTab==='tags'&&!selecting;
 $('manager-browse-tools').hidden=editing||['merge','unassign'].includes(managerTab)||mergedDetail;
 $('manager-sort-label').hidden=!['tags','other'].includes(managerTab);
 $('manager-search').placeholder=detail?'Find in this group':managerTab==='folders'?'Find groups':'Search tags';
 $('manager-detail').hidden=!detail;
 for(const p of managerDialog.querySelectorAll('[data-manager-panel]'))p.hidden=editing||detail||p.dataset.managerPanel!==(managerTab==='other'?'tags':managerTab);
 $('manager-actions').hidden=editing||(!detail&&!['tags','other'].includes(managerTab));
 $('manager-editor').hidden=!editing;
}
function renderManager(){
 stopTagHolds();
 if(groupId!==null&&!currentGroup()&&!managerEdit&&!fromBatch){leaveGroup();return}
 managerLayout();
 const q=$('manager-search').value.trim().toLowerCase(),can=managerWritable(),group=currentGroup();
 if(!orgPending)$('manager-status').textContent=can?(organization.globalAllowed?'':'Protected folders are present. Global rename and merge are disabled.'):'Read-only catalog · Connect to an editing-enabled desktop to manage groups.';
 const root=$('manager-groups'),list=$('manager-tags'),grid=$('group-grid');
 root.replaceChildren();list.replaceChildren();grid.replaceChildren();
 $('manager-create').disabled=!can;
 if(['merge','unassign'].includes(managerTab))return;
 if(managerTab==='merged'){
  const mergedList=$('merged-list'),d=$('merged-detail');mergedList.replaceChildren();
  const record=organization.merged.find(r=>r.target===mergedTarget);
  if(!record&&mergedTarget){mergedTarget=null;splitPreview=null;managerLayout()}
  d.hidden=!record;mergedList.hidden=!!record;
  if(record){
   $('merged-name').textContent=record.target+' · '+(organization.counts[record.target]||0)+' media';
   $('merged-constituents').textContent=record.constituents.join(' · ');
   $('split-preview').hidden=!can||!organization.globalAllowed||!organization.splitMerge;
   $('split-apply').hidden=!splitPreview||$('split-preview').hidden;
   $('merged-rename').disabled=!can||!organization.globalAllowed;
  }else{
   for(const r of organization.merged.filter(r=>[r.target,...r.constituents].some(t=>tagKey(t).includes(q)))){
    const b=el('button','org-row-name',r.target+' · '+(organization.counts[r.target]||0)+' media');
    b.append(el('small','muted',r.constituents.join(' · ')));
    b.onclick=()=>{mergedTarget=r.target;splitPreview=null;$('split-feedback').textContent='';renderManager()};mergedList.append(b)
   }
   if(!mergedList.children.length)mergedList.append(el('p','muted','No recorded merges. New merges will appear here.'));
  }return;
 }
 if(group){
  const palette={red:'#f38686',orange:'#f2a15c',yellow:'#eed363',green:'#73c991',aqua:'#69d1ce',blue:'#85baff',purple:'#be9cef',pink:'#ed94bd'};
  grid.style.setProperty('--group-color',palette[group.color]||'var(--accent)');
  $('manager-total').textContent='';
  $('group-size').textContent=group.tags.length+' tags'+(group.restricted?' · Protected':'');
  for(const t of group.tags)if(t.toLowerCase().includes(q))grid.append(tagCell(t));
  if(!grid.children.length)grid.append(el('p','muted',q?'No matching tags':'No tags yet'));
 }else if(managerTab==='folders'){
  $('manager-total').textContent=organization.groups.length+' groups';
  for(const g of organization.groups){
   if(!g.name.toLowerCase().includes(q)&&!g.tags.some(t=>t.toLowerCase().includes(q)))continue;
   const b=el('button','org-row-name',g.name+' · '+g.tags.length+(g.restricted?' · Protected':'')+'  ›');
   b.onclick=()=>openGroup(g);root.append(b);
  }
 }else{
  const mode=$('manager-sort').value,rank=(arr,t)=>{const i=(arr||[]).indexOf(t);return i<0?1e9:i};
  const grouped=new Set(organization.groups.flatMap(g=>g.tags));
  const available=allTags().filter(t=>t.toLowerCase().includes(q)&&(managerTab!=='other'||!grouped.has(t)));
  available.sort((a,b)=>(mode==='count'?(organization.counts[b]||0)-(organization.counts[a]||0):mode==='recent'?rank(organization.recent,a)-rank(organization.recent,b):0)||a.localeCompare(b));
  $('manager-total').textContent=available.length+' tags';
  if(!available.length)list.append(el('p','muted','No matching tags.'));
  for(const t of available.slice(0,250))list.append(tagCell(t));
  if(available.length>250)list.append(el('p','muted','Showing first 250 tags. Search to narrow the list.'));
 }
 if(!managerEdit){
  const visible=new Set(group?.tags||allTags());
  for(const t of selectedTags)if(!visible.has(t))selectedTags.delete(t);
  $('group-targets').hidden=true;
  updateTagActions();
 }
}
function managerBack(){
 if(!managerDialog.open)return false;
 if(!$('manager-more').hidden){closeManagerMore();return true}
 if(managerEdit){managerEdit=null;renderManager();return true}
 if(managerTab==='merged'&&mergedTarget){mergedTarget=null;splitPreview=null;splitRequested=null;renderManager();return true}
 if(fromBatch){
  managerTab=batchReturnTab;fromBatch=false;unassignPreview=null;unassignRequest=null;
  mergeSources.clear();invalidateMerge();setTab('manager',managerTab);renderManager();return true;
 }
 if(!$('group-targets').hidden){$('group-targets').hidden=true;return true}
 if(selecting){resetTagSelection();updateTagActions();return true}
 if(groupId!==null){leaveGroup();return true}
 if(managerTab!=='tags'){setManagerTab('tags');return true}
 return false;
}
function changeGroupMembership(g,remove=false){
 if(!managerWritable()||g?.restricted||!selectedTags.size)return;
 openManagerEditor(g?'group-save':'group-create',g);
 for(const t of selectedTags){if(remove)members.delete(t);else members.add(t)}
 renderMembers();
 $('manager-delete').hidden=true;
 if(remove){$('manager-title').textContent='Remove from group';$('manager-editor-title').textContent='Remove '+selectedTags.size+' from '+g.name+' · Media tags stay unchanged';$('manager-editor-title').classList.add('membership-review')}
 else {$('manager-title').textContent=g?'Add to group':'New tag group';}
}
$('manager-select').onclick=()=>{if(selecting)resetTagSelection();else selecting=true;updateTagActions()};
$('manager-edit').onclick=()=>openManagerEditor('group-save',currentGroup());
$('group-add').onclick=()=>{$('manager-edit').click();$('manager-members-search').focus()};
$('manager-back').onclick=managerBack;
managerDialog.addEventListener('cancel',e=>{if(managerBack())e.preventDefault()});
managerDialog.addEventListener('close',()=>{if(!managerDialog.open)stopTagHolds()});
$('manager-group').onclick=()=>{
 const targets=$('group-targets');
 targets.hidden=!targets.hidden;targets.replaceChildren();
 for(const g of [null,...organization.groups]){
  if(g&&(g.restricted||g.id===groupId))continue;
  const b=el('button','quiet',g?g.name:'+ New tag group');
  b.onclick=()=>changeGroupMembership(g);targets.append(b);
 }
};
$('manager-remove').onclick=()=>changeGroupMembership(currentGroup(),true);
$('manager-rename').onclick=()=>openManagerEditor('tag-rename',firstTag());
$('manager-show').onclick=()=>{
 if(!selectedTags.size||selectedTags.size>40)return;
 const filter={include:[...selectedTags],match:'any'};
 try{encodeFilter(filter)}catch(e){$('manager-status').textContent=e.message;return}
 closeActionMenus();navigateLibrary(filter);
};
$('manager-merge').onclick=()=>{
 fromBatch=true;batchReturnTab=managerTab;managerTab='merge';mergeSources=new Set(selectedTags);
 $('merge-target').value='';$('merge-source-search').value='';
 invalidateMerge();managerLayout();renderMerge();managerBody.scrollTop=0;
};
$('manager-unassign').onclick=()=>{
 if(!selectedTags.size||selectedTags.size>20)return;
 fromBatch=true;batchReturnTab=managerTab;managerTab='unassign';unassignPreview=null;unassignRequest=null;
 $('unassign-summary').textContent=[...selectedTags].join(' · ');
 $('unassign-feedback').textContent='';$('unassign-apply').hidden=true;managerLayout();managerBody.scrollTop=0;
};
orgAction($('unassign-preview'),()=>{unassignPreview=null;$('unassign-apply').hidden=true;unassignRequest=[...selectedTags];return {kind:'tag-preview',command:{op:'tag-remove-media',tags:unassignRequest}}});
orgAction($('unassign-apply'),()=>{if(!unassignPreview)throw Error('Preview removal first.');return {kind:'tag-command',command:{op:'tag-remove-media',tags:unassignPreview.tags,fingerprint:unassignPreview.fingerprint,affected:unassignPreview.affected}}});
// A group may exceed the size of one filter. Use a temporary gallery for
// these groups, retaining library order and deduplicating across requests.
$('group-show').onclick=async()=>{
 const group=currentGroup();if(!group?.tags.length)return;
 const filter={include:group.tags,match:'any'};
 if(group.tags.length<=40){
  let fits=true;
  try{encodeFilter(filter)}catch{fits=false}
  if(fits){closeActionMenus();navigateLibrary(filter);return}
 }
 const g=generation,epoch=viewerEpoch;
 const valid=()=>managerDialog.open&&g===generation&&epoch===viewerEpoch&&group===currentGroup()&&!managerEdit&&!selecting&&!fromBatch;
 $('group-show').disabled=true;
 try{
  const ids=new Set();
  for(let i=0;i<group.tags.length;){
   let size=Math.min(40,group.tags.length-i),chunk;
   for(;;){
    chunk=normalizeFilter({include:group.tags.slice(i,i+size),match:'any'});
    try{encodeFilter(chunk);break}catch(e){if(size===1)throw e;size=Math.floor(size/2)}
   }
   if(!valid())return;
   const page=await filteredData('import-desc',chunk);
   for(const id of page.ids)ids.add(id);
   i+=size;
  }
  if(!valid())return;
  const order=selectionView?selectionView.ids:(await filteredData(preferences.sort,normalizeFilter())).ids;
  if(!valid())return;
  const visible=limitLocal(order.filter(id=>ids.has(id)));
  if(!visible.length){$('manager-status').textContent='No matching media.';return}
  closeActionMenus();cancelPendingSearch();
  if(selectionView)returnGallery();
  await enterTemporaryGallery(visible,group.name);
 }catch(e){if(valid())$('manager-status').textContent=e.message}
 finally{if(managerDialog.open)updateTagActions()}
};
function renderColors(){
 const root=$('manager-colors');root.replaceChildren();
 for(const [color,value] of Object.entries(tagPalette)){
  const b=el('button','manager-color-swatch',$('manager-color').value===color?'✓':'');
  b.type='button';b.style.backgroundColor=value;b.setAttribute('aria-label',color);b.setAttribute('aria-pressed',String($('manager-color').value===color));
  b.onclick=()=>{$('manager-color').value=color;renderColors()};root.append(b);
 }
}
function renderMembers(){
 const root=$('manager-members'),q=$('manager-members-search').value.toLowerCase();root.replaceChildren();
 $('manager-member-count').textContent=members.size+' selected';
 const matches=allTags().filter(t=>t.toLowerCase().includes(q));
 for(const t of [...new Set([...members].filter(t=>t.toLowerCase().includes(q)).concat(matches.slice(0,150)))]){
  const b=el('button','manager-member'+(members.has(t)?' selected':''));b.append(el('span','member-check',members.has(t)?'✓':''),el('span','',t));b.setAttribute('aria-pressed',String(members.has(t)));
  b.onclick=()=>{members.has(t)?members.delete(t):members.add(t);renderMembers()};root.append(b);
 }
 if(matches.length>150)root.append(el('p','muted','Search to narrow the results.'));
}
function openManagerEditor(op,value){
 managerEdit={op,value};const group=op.startsWith('group-'),g=group?value:null;members=new Set(g?.tags||[]);
 managerLayout();managerBody.scrollTop=0;$('manager-editor-title').classList.remove('membership-review');$('manager-editor-title').textContent=op==='group-create'?'New tag group':op==='group-save'?'Edit '+g.name:op==='tag-rename'?'Rename '+value:'Merge '+value;
 $('manager-name').value=g?.name||(op==='tag-rename'?value:'');$('manager-name').parentNode.hidden=op==='tag-merge';
 $('manager-color-label').hidden=!group;$('manager-members-section').hidden=!group;$('manager-target-label').hidden=op!=='tag-merge';$('manager-delete').hidden=op!=='group-save';
 $('manager-color').value=['red','orange','yellow','green','aqua','blue','purple','pink'].includes(g?.color)?g.color:'blue';renderColors();
 $('manager-target').replaceChildren();for(const t of allTags().filter(t=>t!==value)){const o=el('option','',t);o.value=t;$('manager-target').append(o)}
 $('manager-members-search').value='';renderMembers();
}
function managerRequest(remove=false){
 if(!managerWritable()||!managerEdit)throw Error('Tag management is unavailable.');
 const {op,value}=managerEdit,name=$('manager-name').value.trim();
 let command={op};
 if(remove)command={op:'group-delete',id:value.id,base:value};
 else if(op.startsWith('group-')){if(!name)throw Error('Enter a tag folder name.');command={op,id:value?.id,base:value,name,color:$('manager-color').value,tags:[...members]}}
 else if(op==='tag-rename'){if(!name||name===value)throw Error('Enter a different name.');if(allTags().some(t=>t!==value&&tagKey(t)===tagKey(name)))throw Error('A tag with this name already exists. Use Merge instead.');command={op,source:value,name}}
 else {const target=$('manager-target').value;if(!target)throw Error('Choose a target tag.');command={op,source:value,target}}
 return {kind:'tag-command',command}
}
let managerTab='tags',mergeSources=new Set(),mergePreview=null,mergePreviewRequest=null,mergedTarget=null,splitPreview=null,splitRequested=null;
function setManagerTab(tab){
 closeManagerMore();$('manager-search').value='';
 groupId=null;overview=null;fromBatch=false;resetTagSelection();
 mergedTarget=null;splitPreview=null;splitRequested=null;
 managerTab=tab;managerEdit=null;setTab('manager',tab);renderManager();
 if(tab==='merge')renderMerge();
}
for(const b of document.querySelectorAll('[data-manager-tab]'))b.onclick=()=>setManagerTab(b.dataset.managerTab);
function invalidateMerge(){mergePreview=null;mergePreviewRequest=null;$('merge-apply').hidden=true;$('merge-feedback').textContent=''}
function renderMerge(){
 const can=managerWritable()&&organization.globalAllowed&&organization.batchMerge;
 const selected=$('merge-source-selected'),options=$('merge-source-options'),targetOptions=$('merge-target-options'),q=$('merge-source-search').value.toLowerCase();
 selected.replaceChildren();options.replaceChildren();targetOptions.replaceChildren();
 for(const t of mergeSources){const b=el('button','tag selected',t+' ×');b.onclick=()=>{mergeSources.delete(t);invalidateMerge();renderMerge()};selected.append(b)}
 for(const t of allTags().filter(t=>!mergeSources.has(t)&&t.toLowerCase().includes(q)).slice(0,100)){const b=el('button','tag','+ '+t);b.disabled=!can||mergeSources.size>=20;b.onclick=()=>{mergeSources.add(t);invalidateMerge();renderMerge()};options.append(b)}
 for(const t of allTags().slice(0,1000)){const o=el('option');o.value=t;targetOptions.append(o)}
 $('merge-preview').hidden=!can;if(!can)$('merge-feedback').textContent='Connect to an updated desktop with library editing enabled and no protected folders.';
 $('merge-apply').hidden=!can||!mergePreview;
}
$('merge-source-search').oninput=renderMerge;$('merge-target').oninput=invalidateMerge;
function mergeCommand(){
 const target=canonicalTagName($('merge-target').value,allTags()),sources=[...mergeSources];
 if(!managerWritable()||!organization.globalAllowed||!organization.batchMerge)throw Error('Merge is unavailable.');
 if(target===null)throw Error('More than one existing tag matches. Choose its exact spelling.');
 if(!sources.length||!target||sources.every(t=>t===target))throw Error('Choose at least one source other than the destination.');
 $('merge-target').value=target;return {op:'tag-merge-many',sources,target}
}
orgAction($('merge-preview'),()=>{invalidateMerge();mergePreviewRequest=mergeCommand();return {kind:'tag-preview',command:mergePreviewRequest}});
orgAction($('merge-apply'),()=>{
 if(!managerWritable()||!organization.globalAllowed||!organization.batchMerge)throw Error('Merge is unavailable.');
 if(!mergePreview||mergePreview.target!==$('merge-target').value.trim()||JSON.stringify(mergePreview.sources)!==JSON.stringify([...mergeSources]))throw Error('Preview the merge first.');
 return {kind:'tag-command',command:{op:'tag-merge-many',sources:mergePreview.sources,target:mergePreview.target,fingerprint:mergePreview.fingerprint,affected:mergePreview.affected}}
});
$('merged-show').onclick=()=>{if(mergedTarget){closeActionMenus();navigateLibrary({include:[mergedTarget]})}};
$('merged-rename').onclick=()=>{if(mergedTarget)openManagerEditor('tag-rename',mergedTarget)};
orgAction($('split-preview'),()=>{splitPreview=null;splitRequested=mergedTarget;return {kind:'tag-preview',command:{op:'tag-split',target:mergedTarget}}});
orgAction($('split-apply'),()=>{if(!splitPreview||splitPreview.target!==mergedTarget)throw Error('Preview the split first.');return {kind:'tag-command',command:{op:'tag-split',target:mergedTarget,fingerprint:splitPreview.fingerprint,affected:splitPreview.affected}}});
// A bulk action captures the immutable native catalog version seen when the
// panel opens. A changed version requires a new review, even with the same IDs.
let bulkScope=null,recentChange=null;
// Store only the most recently confirmed additive folder or rating action.
// The shortcut always reopens review. Text, links and item IDs stay private.
function repeatMetadata(){
  if(!standalone())return null;
  try{
    const change=JSON.parse(storage.getItem('ws-quick-edit:'+nativeStatus.libraryKey));
    if(!change||change.libraryKey!==nativeStatus.libraryKey)return null;
    if(change.field==='folders'){
      const target=folders.find(f=>f.id===change.value);
      return target?{...change,label:'Add to '+target.name+'…'}:null;
    }
    if(change.field==='rating'&&Number.isInteger(change.value)&&change.value>=0&&change.value<=5)
      return {...change,label:change.value?'Rate '+change.value+' / 5…':'Clear rating…'};
  }catch{}
  return null;
}
function reviewedTagValues(){
  const tags=[...new Set($('bulk-tag-values').value.split(',').map(t=>t.trim()).filter(Boolean))];
  if(!tags.length||tags.length>500||tags.some(t=>t.length>256))throw Error('Enter valid comma-separated tags.');
  return tags;
}
function quickActions(){
  const scope=bulkScope,key='ws-presets:'+scope.libraryKey,list=$('quick-list');
  let presets=[];
  try{
    const saved=JSON.parse(storage.getItem(key));
    if(Array.isArray(saved))presets=saved.filter(x=>x&&(
      x.field==='folders'&&folders.some(f=>f.id===x.value)||
      x.field==='rating'&&Number.isInteger(x.value)&&x.value>=0&&x.value<=5||
      x.field==='tags'&&Array.isArray(x.value)&&x.value.every(t=>typeof t==='string'))).slice(0,12);
  }catch{}
  function commit(next){
    if(scope!==bulkScope||scope.libraryKey!==nativeStatus?.libraryKey||!standalone())return;
    try{storage.setItem(key,JSON.stringify(next));quickActions()}
    catch{$('bulk-metadata-feedback').textContent='Could not save actions on this device.'}
  }
  list.replaceChildren();
  const repeat=repeatMetadata();
  if(repeat&&repeat.libraryKey===scope.libraryKey){
    const row=el('div',''),clear=el('button','tag','Clear');
    clear.type='button';
    clear.setAttribute('aria-label','Clear last action shortcut '+repeat.label);
    clear.onclick=()=>{
      if(scope!==bulkScope||scope.libraryKey!==nativeStatus?.libraryKey||!standalone())return;
      try{
        if(JSON.stringify(repeatMetadata())===JSON.stringify(repeat)){
          storage.removeItem('ws-quick-edit:'+scope.libraryKey);
          $('bulk-repeat').hidden=true;
        }
        quickActions();
      }catch{$('bulk-metadata-feedback').textContent='Could not clear the shortcut.'}
    };
    row.append(el('span','muted','Last action shortcut · '+repeat.label),clear);
    list.append(row);
  }
  if(presets.length)list.append(el('small','muted','Saved actions'));
  for(const action of presets){
    const {field,value}=action;
    const title=field==='rating'?'Rating · '+value:field==='folders'?'Folder · '+folders.find(f=>f.id===value).name:'Tags · '+value.join(', ');
    const row=el('div',''),use=el('button','tag',title),remove=el('button','tag','Remove');
    remove.setAttribute('aria-label','Remove '+title);
    remove.onclick=()=>commit(presets.filter(p=>p!==action));
    use.onclick=()=>{
      bulkField=field;
      $('bulk-folder-mode').value='add';
      $(field==='tags'?'bulk-tag-values':field==='folders'?'bulk-folder':'bulk-rating').value=field==='tags'?value.join(', '):String(value);
      reviewBulkMetadata();
    };
    row.append(use,remove);list.append(row);
  }
  $('quick-save').onclick=()=>{
    try{
      const field=bulkField;
      if(!['tags','folders','rating'].includes(field)||field==='folders'&&($('bulk-folder-mode').value!=='add'||!$('bulk-folder').value))
        throw Error('Choose a rating, folder addition or tags.');
      const value=field==='tags'?reviewedTagValues():field==='folders'?$('bulk-folder').value:Number($('bulk-rating').value);
      const next={field,value};
      if(presets.length>=12)throw Error('Remove an action first. Maximum 12.');
      commit([next,...presets.filter(p=>JSON.stringify(p)!==JSON.stringify(next))]);
    }catch(e){$('bulk-metadata-feedback').textContent=e.message}
  };
}
function plannedTitles(){
  return renamePlan(bulkScope.rows,{
    mode:$('rename-mode').value,prefix:$('bulk-name').value,suffix:$('rename-suffix').value,
    start:$('rename-start').value,digits:$('rename-digits').value,
    find:$('rename-find').value,replacement:$('rename-replacement').value
  },bulkScope.titles.taken);
}
function reviewTitles(){
  const mode=$('rename-mode').value,scope=bulkScope;
  $('rename-prefix').hidden=mode==='replace';
  $('rename-counter').hidden=mode!=='number';
  $('rename-ending').hidden=mode!=='affix';
  $('rename-match').hidden=mode!=='replace';
  const titles=scope.titles;
  titles.preview=null;
  if(!offlineMode||!standalone())throw Error('Open an on-device library.');
  if(!titles.loading){
    titles.loading=true;
    api('/api/local-title-index',{exclude:scope.ids}).then(taken=>{
      if(scope!==bulkScope)return;
      titles.taken=taken;reviewBulkMetadata();
    }).catch(()=>{
      if(scope!==bulkScope)return;
      titles.failed=true;reviewBulkMetadata();
    });
  }
  if(titles.failed)throw Error('Could not check titles. Reopen the selection.');
  if(!scope.rows||!titles.taken)throw Error('Checking titles…');
  const changes=plannedTitles();
  titles.preview=JSON.stringify(changes);
  return changes;
}
let bulkField;
const bulkFields=['name','tags','annotation','url','folders','rating'];
function textReview(field){
  if(!bulkScope?.rows)throw Error('Loading selection…');
  const mode=$('bulk-text-mode').value;
  return planTextBatch(bulkScope.rows,field,mode,mode==='clear'?'':$('bulk-'+field).value.trim());
}
function reviewBulkMetadata(){
  const field=bulkField,mode=$('bulk-folder-mode').value;
  const text=field==='annotation'||field==='url';
  const clear=text&&$('bulk-text-mode').value==='clear';
  for(const key of bulkFields){
    const button=$('bulk-choose-'+key);
    button.setAttribute('aria-pressed',String(field===key));
    $(button.getAttribute('aria-controls')).hidden=field!==key||clear;
  }
  $('bulk-clear-confirm').hidden=true;
  $('quick-save').hidden=text||field==='name';
  $('bulk-text-controls').hidden=!text;
  $('bulk-append').hidden=$('bulk-append').disabled=field!=='annotation';
  if(text){
    const review=$('bulk-metadata-review'),apply=$('bulk-metadata-apply');
    apply.hidden=true;
    $('bulk-metadata-feedback').textContent='';
    if(bulkScope)bulkScope.textReview=null;
    try{
      const {action,lines}=textReview(field),count=action.ids.length;
      review.textContent=count+' of '+lines.length+' will change · '+(lines.length-count)+' kept\n'+lines.join('\n');
      review.scrollTop=0;
      if(count){
        if(clear){
          const label=field==='url'?'source link':'description';
          const target=count+' '+label+(count>1?'s':'');
          $('bulk-clear-confirm').hidden=false;
          $('bulk-confirm-label').textContent='I reviewed the '+target+' to remove.';
          apply.textContent='Clear '+target;
          if(!$('bulk-confirm').checked)return;
          bulkScope.textReview=JSON.stringify(action);
          apply.hidden=false;
          return;
        }
        bulkScope.textReview=JSON.stringify(action);
        apply.textContent=(action.mode==='replace'?'Replace on ':action.mode==='append'?'Append to ':'Fill ')+count+(count===1?' item':' items');
        apply.hidden=false;
      }
    }catch(e){review.textContent=e.message}
    return;
  }
  const note=field==='folders'?(folders.length?
    mode==='remove'?'Only this folder assignment will be removed. The files stay in the library.':
    'Existing folder assignments will be kept.':'Create a folder in Folder Manager first.'):
    'Existing ratings will be replaced for all selected items.';
  const review=$('bulk-metadata-review');
  review.textContent=note;
  if(field==='name'||field==='tags'){
    review.textContent='';$('bulk-metadata-feedback').textContent='';
    try{
      if(field==='name'){
        const changes=reviewTitles();
        review.textContent=changes.length+' of '+bulkScope.ids.length+' selected titles will change.\n'+
          changes.map(({before,after})=>before+' → '+after).join('\n');
        $('bulk-metadata-apply').textContent='Rename '+changes.length+(changes.length===1?' title':' titles');
      }else review.textContent='Keep existing tags and add '+reviewedTagValues().join(', ');
      $('bulk-metadata-apply').hidden=false;
    }catch(e){review.textContent=e.message;$('bulk-metadata-apply').hidden=true}
    if(field==='tags')$('bulk-metadata-apply').textContent='Apply to '+bulkScope.ids.length+' selected';
    return;
  }
  if(field==='rating')review.textContent='Set rating to '+$('bulk-rating').value+' / 5.';
  if(field==='folders'&&folders.length)review.textContent=($('bulk-folder').selectedOptions?.[0]?.textContent||folders.find(f=>f.id===$('bulk-folder').value)?.name||'Folder')+' · '+note;
  $('bulk-metadata-apply').textContent='Apply to '+(bulkScope?.ids.length||0)+' selected';
  $('bulk-metadata-apply').hidden=field==='folders'&&!folders.length;
  $('bulk-metadata-feedback').textContent='';
}
function openBulkMetadata(repeat=null){
  if(!standalone()||!nativeStatus.bulkMetadata||!nativeStatus.editing||!chosen.size||galleryBusy)return;
  if(chosen.size>100){setStatus('Select up to 100 items for metadata changes.');return}
  bulkScope={ids:[...chosen],libraryKey:nativeStatus.libraryKey,version:nativeStatus.metadataVersion};
  $('bulk-metadata-count').textContent=nativeStatus.libraryName+' · '+chosen.size+' selected';
  $('bulk-confirm').checked=false;
  bulkField=folders.length?'folders':'rating';
  $('bulk-text-mode').value='fill';
  $('bulk-rating').value='5';$('bulk-folder-mode').value='add';
  $('bulk-annotation').value=$('bulk-url').value='';
  const names=new Map(folders.map(f=>[f.id,f]));
  const options=folders.map(f=>{
    let parent=f.parentId,name=f.name;
    for(let i=0;parent&&names.has(parent)&&i<64;i++){
      const row=names.get(parent);name=row.name+' / '+name;parent=row.parentId;
    }
    const option=el('option','',name);option.value=f.id;return option;
  });
  $('bulk-folder').replaceChildren(...options);
  $('bulk-folder').value=folders[0]?.id||'';
  if(repeat){
    bulkField=repeat.field;
    $(repeat.field==='folders'?'bulk-folder':'bulk-rating').value=String(repeat.value);
  }
  Object.defineProperty(bulkScope,'textReview',{value:null,writable:true});
  Object.defineProperty(bulkScope,'titles',{value:{}});
  $('rename-mode').value='number';$('rename-start').value='1';$('rename-digits').value='3';
  $('rename-suffix').value=$('rename-find').value=$('rename-replacement').value='';
  $('bulk-name').value=$('bulk-tag-values').value='';
  $('bulk-suggest').replaceChildren();$('quick-actions').open=false;
  quickActions();reviewBulkMetadata();openActionMenu('bulk-metadata-dialog');
  const scope=bulkScope;
  rowsForIds(scope.ids).then(rows=>{
    if(scope!==bulkScope)return;
    const map=new Map(rows.map(r=>[r.id,r]));
    if(scope.ids.some(id=>!map.has(id)))throw Error();
    const ordered=scope.ids.map(id=>map.get(id));
    Object.defineProperty(scope,'rows',{value:ordered});
    const box=$('bulk-suggest');
    for(const word of suggestions(ordered)){
      const b=el('button','tag','+ '+word);
      b.onclick=()=>{const input=$('bulk-tag-values');input.value=[input.value,word].filter(Boolean).join(', ');reviewBulkMetadata()};
      box.append(b);
    }
    if(!box.childElementCount)box.textContent='No repeated words.';
    reviewBulkMetadata();
  }).catch(()=>{if(scope===bulkScope)$('bulk-metadata-feedback').textContent='Could not load titles. Reopen the selection.'});
}
$('bulk-metadata-open').onclick=()=>openBulkMetadata();
$('bulk-repeat').onclick=()=>openBulkMetadata(repeatMetadata());
for(const key of ['bulk-annotation','bulk-url','rename-start','rename-digits','rename-suffix','rename-find','rename-replacement','bulk-name','bulk-tag-values','bulk-rating','bulk-folder'])$(key).oninput=reviewBulkMetadata;
for(const key of bulkFields)$('bulk-choose-'+key).onclick=()=>{
  if(bulkField===key)return;
  bulkField=key;
  $('bulk-confirm').checked=false;
  $('bulk-text-mode').value='fill';
  reviewBulkMetadata();
};
$('bulk-text-mode').onchange=()=>{$('bulk-confirm').checked=false;reviewBulkMetadata()};
$('bulk-confirm').onchange=reviewBulkMetadata;
$('rename-mode').onchange=$('bulk-folder-mode').onchange=reviewBulkMetadata;
$('bulk-metadata-dialog').onclose=()=>{bulkScope=null;$('bulk-metadata-review').textContent='';$('bulk-annotation').value=$('bulk-url').value=''};
$('bulk-metadata-close').onclick=closeActionMenus;
orgAction($('bulk-metadata-apply'),()=>{
  if(!standalone()||!nativeStatus.bulkMetadata||!nativeStatus.editing||nativeStatus.syncing||nativeStatus.metadataBusy)
    throw Error('This library is busy. Try again shortly.');
  if(!bulkScope||bulkScope.libraryKey!==nativeStatus.libraryKey||bulkScope.version!==nativeStatus.metadataVersion||
    bulkScope.ids.length!==chosen.size||bulkScope.ids.some(id=>!chosen.has(id)||trashHidden.has(id)))
    throw Error('Your selection changed. Reopen Edit metadata.');
  const field=bulkField;
  if(field==='name'||field==='tags'){
    recentChange=null;
    if(field==='name'){
      if(!bulkScope.titles.preview)throw Error('Review the titles first.');
      const changes=plannedTitles();
      if(bulkScope.titles.preview!==JSON.stringify(changes))throw Error('Titles changed. Review again.');
      return {kind:'bulk-metadata',...bulkScope,field,mode:'sequence',
        ids:changes.map(x=>x.id),value:changes.map(x=>x.after)};
    }
    return {kind:'bulk-metadata',...bulkScope,field,mode:'add',value:reviewedTagValues()};
  }
  if(field==='annotation'||field==='url'){
    const {action}=textReview(field);
    if((action.mode==='clear'&&!$('bulk-confirm').checked)||!action.ids.length||JSON.stringify(action)!==bulkScope.textReview)throw Error('Review the changed fields again.');
    recentChange=null;
    return {kind:'bulk-metadata',...bulkScope,...action};
  }
  const mode=field==='folders'?$('bulk-folder-mode').value:'replace';
  const value=field==='folders'?$('bulk-folder').value:field==='rating'?Number($('bulk-rating').value):$('bulk-'+field).value.trim();
  if(field==='folders'&&!folders.some(f=>f.id===value))throw Error('Choose a folder.');
  recentChange=field==='rating'||field==='folders'&&mode==='add'?{field,value,libraryKey:bulkScope.libraryKey}:null;
  return {kind:'bulk-metadata',...bulkScope,field,mode,value};
});
function renderBulk(){
 $('bulk-tags-selected').replaceChildren();$('bulk-tags-options').replaceChildren();
 for(const t of bulkTags){const b=el('button','tag selected',t+' ×');b.onclick=()=>{bulkTags.delete(t);renderBulk()};$('bulk-tags-selected').append(b)}
 const q=$('bulk-tags-search').value.trim(),adding=$('bulk-tags-mode').value==='add';
 const counts=new Map();
 for(const row of bulkRows){const perItem=new Set();for(const t of row.tags||[]){const key=tagKey(t);if(!perItem.has(key)){perItem.add(key);const prev=counts.get(key);counts.set(key,{name:prev?.name||t,count:(prev?.count||0)+1})}}}
 const catalog=adding?allTags():[...counts.values()].map(x=>x.name).sort((a,b)=>a.localeCompare(b));
 const options=catalog.filter(t=>!hasTag(bulkTags,t)&&tagKey(t).includes(tagKey(q))).slice(0,120);
 if(q&&!hasTag(catalog,q)&&!hasTag(bulkTags,q)&&adding)options.unshift(q);
 for(const t of options){const b=el('button','tag',adding?'+ '+t:'− '+t+' · '+counts.get(tagKey(t)).count+'/'+chosen.size);b.onclick=()=>{if(bulkTags.size<40&&!hasTag(bulkTags,t))bulkTags.add(t);renderBulk()};$('bulk-tags-options').append(b)}
}
for(const button of $('import-window').querySelectorAll('[data-days]')){
 button.onclick=()=>{
  const days=Number(button.dataset.days);
  const {from,to}=rollingFilter({},days);
  updateFilter(activeFilter().days===days?{days:undefined,from:'',to:''}:{days,from,to});
 };
}
$('window-fixed').onclick=()=>updateFilter({days:undefined});
$('filter-tag-mode').onchange=renderFilterTags;
for(const k of ['field','match','minRating','maxRating','minSize','maxSize','from','to','extension','orientation','minWidth','minHeight'])$('filter-'+k).onchange=()=>updateFilter({[k]:$('filter-'+k).value});
for(const key of ['maxWidth','maxHeight']){
 const input=$('filter-'+key),hint=$('filter-bounds-help');
 input.oninput=()=>{hint.textContent=''};
 input.onchange=()=>{
  if(!validPixelLimit(input.value)){
   input.value=activeFilter()[key];
   hint.textContent='Use whole pixels from 1 to 1,000,000. The previous limit was kept.';
   return;
  }
  hint.textContent='';
  if(input.value)input.value=String(Number(input.value));
  updateFilter({[key]:input.value});
 };
}
for(const k of ['missingSource','missingDescription'])$('filter-'+k).onchange=()=>updateFilter({[k]:$('filter-'+k).checked});
$('filter-uncategorized').onchange=()=>updateFilter({uncategorized:$('filter-uncategorized').checked});
$('filter-untagged').onchange=()=>updateFilter({untagged:$('filter-untagged').checked,include:[]});
function browseTags(index){
 tagIndex=index;renderFilterTags();$('filter-tags').scrollTop=0;
}
$('filter-tag-search').oninput=$('tag-scope').onchange=()=>browseTags(0);
$('tag-prev').onclick=()=>browseTags(tagIndex-1);
$('tag-next').onclick=()=>browseTags(tagIndex+1);
$('saved-open').onclick=$('filter-saved-open').onclick=openSaved;
$('saved-close').onclick=closeActionMenus;
$('tag-manager-open').onclick=()=>{openActionMenu('tag-manager-dialog');mergeSources.clear();invalidateMerge();$('manager-search').value='';setManagerTab('tags');refreshOrganization(true)};
$('manager-menu').onclick=()=>{const n=$('manager-more');n.hidden=!n.hidden;$('manager-menu').setAttribute('aria-expanded',String(!n.hidden))};
$('manager-close').onclick=closeActionMenus;$('manager-refresh').onclick=()=>refreshOrganization(true);
$('manager-search').oninput=$('manager-sort').onchange=renderManager;
$('manager-create').onclick=()=>openManagerEditor('group-create',null);
$('manager-cancel').onclick=managerBack;
$('manager-members-search').oninput=renderMembers;
orgAction($('manager-save'),()=>managerRequest());orgAction($('manager-delete'),()=>managerRequest(true));
$('bulk-tags-open').onclick=()=>{if(chosen.size>500){setStatus('Select up to 500 items for bulk tag editing.');return}bulkTags=new Set();$('bulk-tags-search').value='';$('bulk-tags-feedback').textContent='';$('bulk-tags-summary').textContent=chosen.size+' selected items';openActionMenu('bulk-tags-dialog');refreshBulkMode()};
$('bulk-tags-close').onclick=()=>{bulkEpoch++;closeActionMenus()};$('bulk-tags-search').oninput=renderBulk;
async function refreshBulkMode(){
 const epoch=++bulkEpoch;bulkTags.clear();bulkRows=[];renderBulk();
 if($('bulk-tags-mode').value!=='remove'){$('bulk-tags-feedback').textContent='';return}
 $('bulk-tags-feedback').textContent='Reading selected media…';
 try{
  const rows=await rowsForIds([...chosen]);
  if(epoch!==bulkEpoch||!$('bulk-tags-dialog').open)return;
  if(rows.length!==chosen.size)throw Error('Some selected media are unavailable. Refresh the selection.');
  bulkRows=rows.map(withEdits);$('bulk-tags-feedback').textContent=bulkRows.some(x=>x.tags?.length)?'':'No assigned tags to remove.';renderBulk();
 }catch(e){if(epoch===bulkEpoch)$('bulk-tags-feedback').textContent=e.message}
}
$('bulk-tags-mode').onchange=refreshBulkMode;
orgAction($('bulk-tags-save'),()=>{if(!bulkTags.size)throw Error('Choose at least one tag.');return {kind:'bulk-tags',ids:[...chosen],tags:[...bulkTags],mode:$('bulk-tags-mode').value}});

$('toggle-password').onclick=()=>setPasswordVisible($('password').type==='password');
$('login-form').onsubmit=async e=>{
  e.preventDefault();$('login-error').textContent='';
  try{
    await api('/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:$('password').value})});
    $('password').value='';setPasswordVisible(false);await initialize();
  }catch(e){$('login-error').textContent=e.message}
};
$('logout').onclick=async()=>{if(testMode)return;try{await api('/api/logout',{method:'POST'})}finally{showLogin()}};
$('refresh').onclick=()=>{closeActionMenus();closeSidebar();closeSettings();closeDetail(false);mediaWall.close();discardFeed();applyPendingSearch();initialize(true)};
function libraryHome(){
 if(orgPending||inlinePending)return;
 hideSearchSuggestions();
 closeHelp();closeMetadataPicker();closeActionMenus();closeSettings();closeConnection();closeDetail(false);mediaWall.close();discardFeed();
 resetGalleryMode();setActiveFilter(normalizeFilter());closeSidebar();renderFilters();reload();window.scrollTo(0,0);
}
$('library-home').onclick=libraryHome;window.eagleMobileHome=libraryHome;
window.eagleMobileOpenSettings=openSettings;window.eagleMobileRefreshLibrary=()=>$('refresh').click();
$('connect').onclick=openConnection;$('close-connection').onclick=closeConnection;
$('connection-dialog').onclose=()=>{if(!$('connection-dialog').open){connectionEpoch++;connectionRows=[];$('connection-url').value='';$('adapter').replaceChildren();$('qr-canvas').width=1}};
$('adapter').onchange=selectAdapter;$('copy-url').onclick=copyConnection;
$('open-sidebar').onclick=()=>{commitSearch();hideSearchSuggestions();$('sidebar').classList.add('open');document.body.classList.add('drawer-open');$('sidebar-backdrop').hidden=false};
$('close-sidebar').onclick=$('sidebar-backdrop').onclick=closeSidebar;
// A fixed feed never applies a new search or rewrites gallery order.
let fixedDetached=false;
const fixedLibrary=()=>!fixedDetached&&offlineMode&&standalone()&&nativeStatus.ready&&
  nativeStatus.offlineIndexReady&&nativeStatus.localTrashReady&&nativeStatus.libraryKey;
const fixedAvailable=id=>localIds.has(id)&&!trashHidden.has(id);
async function availableFixedOrder(row,library,options){
  // Read the bound native catalog again. A snapshot alone may still
  // contain a trashed item after the gallery was opened.
  const response=await fetch('/__eagle_mobile/status',options);
  if(!response.ok)throw Error('Could not check the saved feed against this library.');
  const status=await response.json();
  if(!status.standalone||!status.ready||!status.offlineIndexReady||!status.localTrashReady||
    status.libraryKey!==library||!Array.isArray(status.ids)||!Array.isArray(status.trashHidden))
    throw Error('Library changed or unavailable. Reopen Saved feeds.');
  const current=new Set(status.ids);
  for(const id of status.trashHidden)current.delete(id);
  return row.ids.filter(id=>current.has(id)&&fixedAvailable(id));
}
function resetFixedMenu(){
  $('fixed-open').hidden=!fixedLibrary();
  actionIcon($('fixed-open'),'feed',selectionView?'Save gallery as feed…':'Saved feeds');
  $('fixed-open').setAttribute('aria-expanded','false');
  $('fixed-panel').hidden=true;
  $('fixed-list').replaceChildren();
  $('fixed-name').value='';
}
$('fixed-open').onclick=()=>{
  const library=fixedLibrary();
  if(!library||!$('fixed-panel').hidden){resetFixedMenu();return}
  const store=fixedFeeds(storage,library),epoch=generation;
  const valid=()=>library===fixedLibrary()&&epoch===generation;
  const status=message=>{$('fixed-status').textContent=message};
  const guard=action=>()=>{
    if(!valid()||galleryBusy||!$('gallery-dialog').open)return status('Gallery changed. Reopen Saved feeds.');
    try{return action()}catch(e){status(e.message)}
  };
  $('fixed-open').setAttribute('aria-expanded','true');
  $('fixed-panel').hidden=false;
  const ids=selectionView&&viewIds?.slice(0,501);
  $('fixed-editor').hidden=!ids;
  $('fixed-save').disabled=!ids?.length||ids.length>500;
  $('fixed-scope').textContent=ids?.length>500?'Filter to 500 items or fewer.':(ids?.length||0)+' items · Current filtered order';
  function render(message=''){
    const list=$('fixed-list');list.replaceChildren();
    const feeds=store.list();
    status(message||(!ids?'To save a new feed, select items and choose Open gallery.':!feeds.length?'No saved feeds yet.':''));
    for(const row of feeds){
      const live=row.ids.filter(fixedAvailable),missing=row.ids.length-live.length;
      const card=el('div','fixed-row'),actions=el('div','fixed-actions');
      const detail=el('p','muted',live.length+' available'+(missing?' · '+missing+' unavailable':''));
      card.append(el('strong','',row.name),detail,actions);list.append(card);
      function button(cls,label,action){
        const node=el('button','fixed-'+cls,label);
        node.type='button';node.setAttribute('aria-label',label+' · '+row.name);
        node.onclick=guard(action);actions.append(node);return node;
      }
      function play(resume){
        const current=store.current(row);
        if(!current||current.last!==row.last)return render('Feed changed. Review it again.');
        closeActionMenus();
        return openMediaFeed(resume,{fixed:row,available:valid,remember:id=>store.remember(row,id)});
      }
      if(live.includes(row.last))button('resume','Resume',()=>play(true));
      if(live.length)button('start','From start',()=>play(false));
      if(live.length&&!selectionView)button('gallery','Open gallery',async()=>{
        if(applyPendingSearch()){closeActionMenus();renderFilters();await reload();return}
        const controller=new AbortController();
        const pending=feedRequest={controller,generation:epoch,profile:{fixed:row}};
        galleryBusy=true;updateSelectionUI();closeActionMenus();
        try{
          const order=await availableFixedOrder(row,library,{signal:controller.signal});
          if(feedRequest!==pending||!valid()||selectionView||$('app').hidden||document.querySelector('dialog[open]'))return;
          if(!store.current(row))return setStatus('Feed changed. Reopen Saved feeds.');
          if(!order.length)return setStatus('No items available in this feed.');
          finishFeedRequest();
          await enterTemporaryGallery(order,row.name+' · Working copy',true);
        }catch(e){
          if(feedRequest===pending&&valid())setStatus(e.message);
        }finally{if(feedRequest===pending)finishFeedRequest()}
      });
      button('remove','Remove',()=>{
        detail.textContent='Remove this feed and its position? Media stays in your library.';
        actions.replaceChildren();
        button('cancel','Cancel',()=>render()).focus();
        button('confirm','Remove feed',()=>render(store.remove(row)?'Feed removed.':'Feed already removed.'));
      });
    }
  }
  $('fixed-save').onclick=guard(()=>{
    if(!selectionView||!ids||ids.length!==viewIds?.length||!ids.every((id,i)=>fixedAvailable(id)&&viewIds[i]===id))
      return status('Gallery changed. Reopen Saved feeds.');
    store.create($('fixed-name').value,ids);
    $('fixed-name').value='';
    render('Feed saved.');
  });
  try{render()}catch(e){status(e.message)}
};
$('filter-open').onclick=()=>{tagIndex=0;$('filter-tag-search').value=$('tag-scope').value='';openActionMenu('filter-dialog');renderSearchControls();for(const section of $('filter-dialog').querySelectorAll('details'))if(section.querySelector('summary')?.textContent.includes(' · '))section.open=true};$('gallery-menu-open').onclick=()=>{
  openActionMenu('gallery-dialog');resetFixedMenu();
  $('feed-resume').hidden=!!selectionView||!feedBookmark(storage,nativeStatus?.libraryKey);
  $('collection-save').hidden=selectionView?!selectionView.rule:!hasFilter(activeFilter());
};
$('filter-close').onclick=$('filter-done').onclick=$('gallery-menu-close').onclick=closeActionMenus;
for(const id of ['shortlist','filter-dialog','gallery-dialog','saved-dialog','tag-manager-dialog','bulk-metadata-dialog','bulk-tags-dialog'])$(id).addEventListener('click',e=>{if(e.target===$(id))closeActionMenus()});

// Android IMEs can keep composing an entire word until Search is pressed.
// The gallery may use the current draft without ending the composition.
$('search').onfocus=()=>{renderHistory();$('search-suggestions').hidden=false};
$('search').onblur=e=>{if($('search-suggestions').contains(e.relatedTarget))return;commitSearch();recordHistory();hideSearchSuggestions()};
$('search-suggestions').addEventListener('pointerdown',e=>{if(document.activeElement===$('search'))e.preventDefault()});
$('search-suggestions').addEventListener('focusout',e=>{if(e.relatedTarget!==$('search')&&!$('search-suggestions').contains(e.relatedTarget))hideSearchSuggestions()});
$('search').oninput=queueSearch;
$('search').addEventListener('compositionupdate',()=>setTimeout(queueSearch,0));
$('search').addEventListener('compositionend',queueSearch);
$('search').onkeydown=e=>{if(e.isComposing)return;if(e.key==='Enter'||e.key==='Escape'){e.preventDefault();commitSearch();if(e.key==='Enter')recordHistory();hideSearchSuggestions();$('search').blur()}};
$('search-clear').onpointerdown=e=>{if(document.activeElement===$('search'))e.preventDefault()};
$('search-clear').onclick=()=>{$('search').value='';queueSearch();commitSearch()};
$('filters').onclick=e=>{const b=e.target.closest('button[data-type]');if(!b)return;applyPendingSearch();if(selectionView)selectionView.type=b.dataset.type;else type=b.dataset.type;renderFilters();reload()};
$('clear').onclick=()=>{nativeRefreshPending=false;setActiveFilter(normalizeFilter());renderFilters();reload()};
$('more').onclick=()=>loadMore();$('close-detail').onclick=()=>closeDetail();
$('detail').onclose=()=>{if(!$('detail').open&&(anchor||viewingTrash()))cleanDetail(true)};
$('detail').addEventListener('cancel',e=>{e.preventDefault();if(immersive)fullscreenControl.leave();else closeDetail()});
$('prev').onclick=()=>step(-1);$('next').onclick=()=>step(1);
$('zoom').onclick=$('focus-zoom').onclick=()=>{setZoom(!zoomed);revealFocus()};
$('fullscreen').onclick=requestFullscreen;$('exit-immersive').onclick=()=>fullscreenControl.leave();
$('animation-frame').oninput=e=>{
  if(gifPlayer&&gifState)gifStep(Number(e.target.value)-gifState.index);
};
$('gif-toggle').onclick=toggleGif;$('gif-prev').onclick=()=>gifStep(-1);$('gif-next').onclick=()=>gifStep(1);
$('gif-rate').onchange=e=>setGifRate(e.target.value);$('gif-loop').onclick=()=>setGifLoop(!preferences.gifLoop);
$('fit-toggle').onclick=$('focus-fit').onclick=toggleFit;
document.addEventListener('keydown',e=>{
  if(!$('detail').open||$('metadata-picker').open||e.target.closest('video,input,select,textarea,a,button'))return;
  if(e.key==='ArrowLeft'||e.key==='ArrowRight'){e.preventDefault();step(e.key==='ArrowLeft'?-1:1)}
  if(immersive&&(e.key===' '||e.key==='Enter')&&e.target===document.body){e.preventDefault();revealFocus()}
});
for(const select of [$('pref-gif-rate'),$('gif-rate')])for(const rate of [.25,.5,.75,1,1.25,1.5,1.75,2]){
  const option=el('option','',String(rate).replace('.',',')+'×');option.value=String(rate);select.append(option);
}
if(nativeMode){
  window.eagleMobileExitFocus=()=>{if(mediaFeed.opened)mediaFeed.close();if(immersive||fullscreenControl.wanted)fullscreenControl.leave()};
  document.body.classList.add('native-app');
  $('offline-only').onclick=()=>{nativeRefreshPending=false;updateFilter({offlineOnly:!offlineOnly})};
  window.eagleMobileBack=()=>mobileBack({
    closePrompt:()=>mediaFeed.back()||cancelFeedRequest()||closeHelp()||closeMetadataPicker()||closeAppearance()||($('folder-edit-dialog').open?(finishFolderEditor(),true):false)||managerBack()||savedBack()||closeActionMenus(),
    closeSettings:()=>{if($('setting-finder').open){$('setting-finder').close();return true}if(!$('settings-dialog').open)return false;closeSettings();return true},
    closeConnection:()=>{if(!$('connection-dialog').open)return false;closeConnection();return true},
    wallBack:()=>{const consumed=mediaWall.back();if(consumed&&!mediaWall.opened&&nativeRefreshPending&&offlineOnly){nativeRefreshPending=false;reload({keepSelection:true})}return consumed},
    detailBack:()=>{if(!$('detail').open)return false;if(immersive||document.fullscreenElement){fullscreenControl.leave();return true}if(zoomed){setZoom(false);return true}if(inspector.back())return true;closeDetail();return true},
    closeDrawer:()=>{if(!$('sidebar').classList.contains('open'))return false;closeSidebar();return true},
    closeOrganize:()=>{if(!editMode)return false;if(selectionExpanded){selectionExpanded=false;updateSelectionUI();return true}endEdit();return true},
    closeTemporary:()=>{if(!selectionView)return false;returnGallery();return true},
    backFilter:()=>{if(document.activeElement===$('search')){commitSearch();recordHistory();hideSearchSuggestions();$('search').blur();return true}const pending=applyPendingSearch(),f=activeFilter();if(!hasFilter(f)){if(pending){renderFilters();reload();return true}return false}if(f.offlineOnly)f.offlineOnly=false;else if(f.q)f.q='';else if(f.include.length)f.include.pop();else if(f.exclude.length)f.exclude.pop();else if(f.type!=='all')f.type='all';else if(f.uncategorized)f.uncategorized=false;else if(f.folder)f.folder=folders.find(x=>x.id===f.folder)?.parentId||'';else Object.assign(f,normalizeFilter());setActiveFilter(f);renderFilters();reload();return true}
  });
}
for(const [id,name] of [['refresh','refresh'],['close-sidebar','close'],['open-sidebar','menu'],['close-detail','close'],['fullscreen','maximize'],['exit-immersive','close'],['zoom','zoomIn'],['focus-zoom','zoomIn'],['close-settings','close'],['close-connection','close'],['wall-close','close'],['wall-fullscreen','maximize'],['prev','back'],['next','next']])iconButton($(id),name);
for(const [id,name] of [['gallery-menu-open','more'],['filter-close','close'],['gallery-menu-close','close'],['search-symbol','search'],['search-clear','close'],['filter-symbol','sliders']])iconButton($(id),name);
actionIcon($('offline-only'),'filterOffline','Offline only');actionIcon($('edit-gallery'),'organize','Select & manage');iconButton($('selection-more'),'more');$('selection-more').onclick=()=>{selectionExpanded=!selectionExpanded;updateSelectionUI()};
applyPreferences();updateSelectionUI();
$('edit-gallery').onclick=()=>{closeActionMenus();editGallery()};$('selection-done').onclick=endEdit;
$('select-all').onclick=selectAll;$('deselect-all').onclick=()=>{chosen.clear();updateSelectionUI()};
$('open-selection').onclick=openSelection;$('return-gallery').onclick=returnGallery;$('remove-selection').onclick=removeFromSelection;
$('shuffle-gallery').onclick=shuffleGallery;$('detail-shuffle').onclick=$('focus-shuffle').onclick=()=>{revealFocus();shuffleGallery()};
actionIcon($('feed-open'),'feed','Media feed');
actionIcon($('feed-resume'),'refresh','Continue feed');
actionIcon($('collection-save'),'star','Save as dynamic collection');
actionIcon($('feed-auto'),'timer','Auto');
for(const [id,name] of [['feed-close','back'],['feed-shuffle','shuffle']])iconButton($(id),name);
$('feed-selection').onclick=()=>openMediaFeed(false,null,true);
$('feed-open').onclick=$('review-feed').onclick=()=>{closeActionMenus();return openMediaFeed()};
$('feed-resume').onclick=()=>{closeActionMenus();return openMediaFeed(true)};
$('review-organize').onclick=editGallery;
$('collection-save').onclick=$('review-collect').onclick=()=>{openSaved();$('saved-name').value=selectionView?.groupName||'';$('saved-name').focus()};
$('wall-open').onclick=()=>{closeActionMenus();openMediaWall()};$('wall-selection').onclick=()=>openMediaWall(true);
$('move-up').onclick=()=>nudgeSelection(-1);$('move-down').onclick=()=>nudgeSelection(1);
$('settings').onclick=openSettings;$('close-settings').onclick=closeSettings;
$('sort-select').onchange=e=>setGallerySort(e.target.value);
for(const [id,key] of [['pref-show-format','showFormat'],['pref-show-sync','showSync'],['pref-show-title','showTitle'],['pref-show-tags','showTags']])$(id).onchange=e=>changePreferences({[key]:e.target.checked});
$('gallery-pure-toggle').onclick=()=>{closeActionMenus();const next=pureGallery();changePreferences({showFormat:next,showSync:next,showTitle:next,showTags:next})};
$('pref-spacing').onchange=e=>changePreferences({spacing:e.target.value});
$('pref-wall-controls').onchange=e=>changePreferences({wallControls:e.target.value});
$('pref-focus-controls').onchange=e=>{changePreferences({focusControls:e.target.value});if(immersive){if(preferences.focusControls==='0')hideFocus();else revealFocus()}};
$('gallery-pure').onclick=()=>changePreferences({showFormat:false,showSync:false,showTitle:false,showTags:false});
$('gallery-info-all').onclick=()=>changePreferences({showFormat:true,showSync:true,showTitle:true,showTags:true});
$('pref-columns').onchange=e=>changePreferences({columns:e.target.value});
$('pref-landscape-columns').onchange=e=>changePreferences({landscapeColumns:e.target.value});
$('pref-startup').onchange=e=>changePreferences({startup:e.target.value});
for(const [id,key] of [['pref-auto-toolbar','autoToolbar'],['pref-haptics','haptics'],['pref-keep-awake','keepAwake'],['pref-history','rememberHistory'],['pref-wall-titles','wallTitles']])$(id).onchange=e=>changePreferences({[key]:e.target.checked});
let previousScroll=0;
window.addEventListener?.('scroll',()=>{const now=Math.max(0,window.scrollY||0);if(Math.abs(now-previousScroll)>=8||now===0){document.body.classList.toggle('toolbar-scrolled-down',now>80&&now>previousScroll);previousScroll=now}},{passive:true});
$('pref-fit').onchange=e=>changePreferences({fit:e.target.value});
$('pref-gif-gallery').onchange=e=>changePreferences({gifGallery:e.target.checked});
$('pref-gif-detail').onchange=e=>changePreferences({gifDetail:e.target.checked});
$('pref-gif-engine').onchange=e=>changePreferences({gifEngine:e.target.value});
$('pref-gif-loop').onchange=e=>setGifLoop(e.target.checked);
$('pref-gif-rate').onchange=e=>setGifRate(e.target.value);
$('pref-gallery-video').onchange=e=>changePreferences({galleryVideo:e.target.value});
$('pref-gallery-video-limit').onchange=e=>changePreferences({galleryVideoLimit:e.target.value});
$('pref-gallery-video-loop').onchange=e=>changePreferences({galleryVideoLoop:e.target.checked});
$('pref-gallery-video-muted').onchange=e=>changePreferences({galleryVideoMuted:e.target.checked});
$('pref-video-autoplay').onchange=e=>changePreferences({videoAutoplay:e.target.checked});
$('pref-video-loop').onchange=e=>changePreferences({videoLoop:e.target.checked});
$('pref-video-muted').onchange=e=>changePreferences({videoMuted:e.target.checked});
$('pref-video-rate').onchange=e=>changePreferences({videoRate:Number(e.target.value)});
let feedbackTimer=null;
function finishFeedback(text){
 clearTimeout(feedbackTimer);feedbackTimer=null;
 $('try-haptic').disabled=false;
 $('haptic-result').textContent=text;
}
$('try-haptic').hidden=!nativeMode;
$('pref-haptics').disabled=!nativeMode;
if(!nativeMode)$('pref-haptics').closest('label')?.setAttribute('hidden','');
$('settings-dialog').addEventListener('close',()=>finishFeedback(''));
window.eagleMobileHapticResult=accepted=>{
 if(feedbackTimer===null)return;
 finishFeedback(accepted?'Android accepted the request. If you felt nothing, check system touch feedback.':
   'Android declined the request. Check device support and system touch feedback.');
};
$('try-haptic').onclick=()=>{
 if(!preferences.haptics)return finishFeedback('Enable haptic feedback first.');
 if(typeof window.eagleMobileNativeHaptic!=='function')return finishFeedback('Touch feedback is unavailable in this viewer.');
 $('try-haptic').disabled=true;
 $('haptic-result').textContent='Testing touch feedback…';
 feedbackTimer=setTimeout(()=>finishFeedback('No response from Android. Check system touch feedback and app version.'),2500);
 window.eagleMobileNativeHaptic(true);
};
let settingsTab='gallery';
const settingKeys={navigation:['startup','autoToolbar','sidebarHidden','sidebarOrder'],gallery:['columns','landscapeColumns','spacing','showFormat','showSync','showTitle','showTags'],playback:['fit','focusControls','wallControls','wallTitles','gifGallery','gifDetail','gifEngine','gifLoop','gifRate','galleryVideo','galleryVideoLimit','galleryVideoLoop','galleryVideoMuted','videoAutoplay','videoLoop','videoMuted','videoRate'],interaction:['haptics','keepAwake'],privacy:['rememberHistory']};
function setTab(kind,value){for(const b of document.querySelectorAll('[data-'+kind+'-tab]')){const active=b.dataset[kind+'Tab']===value;b.setAttribute('aria-selected',String(active));b.classList.toggle('selected',active)}for(const panel of document.querySelectorAll('[data-'+kind+'-panel]'))panel.hidden=panel.dataset[kind+'Panel']!==value}
const settingsTabs=[...document.querySelectorAll('[data-settings-tab]')];
function selectSettingsTab(tab){
 if(lastSetting&&lastSetting.tab!==tab.dataset.settingsTab)forgetSetting();
 settingsTab=tab.dataset.settingsTab;
 setTab('settings',settingsTab);
 for(const button of settingsTabs)button.tabIndex=button===tab?0:-1;
 $('settings-dialog').querySelector('.settings-body').scrollTop=0;
}
// Index only rendered setting labels, never saved values or library data.
const finder=$('setting-finder'),querySetting=$('setting-query');
function findSettings(){
 const terms=querySetting.value.trim().toLowerCase().split(/\s+/);
 const hits=$('setting-hits');
 hits.replaceChildren();
 for(const tab of settingsTabs){
  const panel=$(tab.getAttribute('aria-controls'));
  for(const row of panel.querySelectorAll('label.setting-row,a.setting-row,#local-ai,.shortcut-setting,#quiet-playback')){
   const control=row.matches('a,button')?row:row.querySelector('input,select');
   if(!control||control.disabled||row.hidden||control.hidden||row.parentElement.closest('section[hidden]'))continue;
   const title=row.querySelector('strong,.check-line span')?.textContent||row.getAttribute('aria-label')||(row.id==='quiet-playback'?'Reduce autoplay':'');
   if(!title)continue;
   const section=row.closest('section')?.querySelector('h3')?.textContent;
   const group=[...new Set([tab.textContent,section].filter(Boolean))].join(' · ');
   const hint=row.querySelector('small')?.textContent||'';
   const text=(title+' '+group+' '+hint).toLowerCase();
   if(!terms.every(word=>text.includes(word)))continue;
   const button=document.createElement('button'),context=document.createElement('small');
   button.type='button';button.textContent=title;context.textContent=group;button.append(context);
   button.onclick=()=>{
    if(row.hidden||control.disabled||!row.isConnected||!control.isConnected){findSettings();return}
    finder.close();selectSettingsTab(tab);
    control.focus({preventScroll:true});row.scrollIntoView({block:'center'});
    row.classList.add('setting-found');
    control.addEventListener('blur',()=>row.classList.remove('setting-found'),{once:true});
   };
   hits.append(button);
  }
 }
 const n=hits.childElementCount;
 $('setting-count').textContent=n?n+' setting'+(n===1?'':'s')+' · Choose to locate':'No matching settings';
 finder.scrollTop=0;
}
$('find-setting').onclick=()=>{querySetting.value='';findSettings();finder.showModal()};
$('end-find').onclick=()=>finder.close();
querySetting.oninput=findSettings;
querySetting.onkeydown=e=>{if(e.key==='Enter'&&!e.isComposing){e.preventDefault();$('setting-hits').firstElementChild?.click()}};
finder.onclose=()=>{querySetting.value='';$('setting-hits').replaceChildren()};
$('settings-dialog').addEventListener('close',()=>{if(finder.open)finder.close()});
settingsTabs.forEach((tab,i)=>{
 tab.tabIndex=tab.dataset.settingsTab===settingsTab?0:-1;
 tab.onclick=()=>selectSettingsTab(tab);
 tab.onkeydown=e=>{
  if(e.altKey||e.ctrlKey||e.metaKey||e.shiftKey)return;
  const n=settingsTabs.length;
  const dest={ArrowLeft:(i+n-1)%n,ArrowRight:(i+1)%n,Home:0,End:n-1}[e.key];
  if(!Number.isInteger(dest))return;
  e.preventDefault();selectSettingsTab(settingsTabs[dest]);settingsTabs[dest].focus();
 };
});
setTab('settings',settingsTab);
$('settings-dialog').addEventListener('close',forgetSetting);
$('quiet-playback').onclick=()=>changePreferences({
 galleryVideo:'static',gifGallery:false,gifDetail:false,videoAutoplay:false,videoMuted:true
});
$('undo-setting').onclick=()=>{
 if(!lastSetting||lastSetting.tab!==settingsTab)return;
 const patch=lastSetting.values;
 forgetSetting();changePreferences(patch,true);
 settingsTabs.find(t=>t.dataset.settingsTab===settingsTab).focus();
};
$('reset-settings').onclick=()=>changePreferences(Object.fromEntries(settingKeys[settingsTab].map(key=>[key,defaults[key]])));
(async()=>{
  try{
    const session=await api('/api/session');updateSessionMode(session);
    if(!session.authenticated){showLogin();return}
    const saved=offlineMode&&/^#saved-gif=([a-f0-9]{32})$/.exec(location.hash);
    if(saved)history.replaceState(null,'',location.pathname+location.search);
    await refreshNativeStatus();await initialize();
    if(saved&&standalone()&&!$('detail').open&&!selectionView){
      const id=saved[1];
      // A startup filter or sort can hide the new item. Preserve that scope for Back.
      if(!items.some(row=>row.id===id)){
        const g=generation;
        const [row]=await rowsForIds([id]);
        if(g!==generation||$('detail').open||selectionView||row?.id!==id||row.ext!=='gif')return;
        await enterTemporaryGallery([id],'Saved GIF');
      }
      const i=items.findIndex(row=>row.id===id&&row.ext==='gif');
      if(i>=0&&!$('detail').open){openDetail(i);viewerStatus('GIF saved to this library',4000)}
    }
  }catch(e){$('boot').hidden=false;$('boot').textContent=e.message+' — Reload the page.'}
})();
