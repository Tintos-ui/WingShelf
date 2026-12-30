import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {mobileBack,folderLocalLabel} from '../public/mobile-sync-ui.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}
test('native status and Android back: actual UI handlers, hold selects, short tap opens, focus/detail/drawer/settings/organize unwind, offline selection and folder actions',async()=>{
 const snapshot={folders:[{id:'P',name:'Parent',depth:0,parentId:null,count:2},{id:'F',name:'Folder',depth:1,parentId:'P',count:2}],items:[
  {id:'GIF',name:'GIF',annotation:'Full notes',tags:['Motion'],folders:['F'],ext:'gif',width:320,height:220,size:1000,rating:3,importedAt:2,url:''},
  {id:'VIDEO',name:'Video',annotation:'Video notes',tags:['Motion'],folders:['F'],ext:'mp4',width:320,height:240,size:1000,rating:4,importedAt:1,url:''}
 ]};
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map();
 const nativeFetch=globalThis.fetch,local=createOfflineApi(snapshot);
 let status={ready:true,online:true,syncing:false,videoFrames:true,ids:['GIF'],time:Date.now(),folders:{F:1,P:1}};
 globalThis.document=document;
 globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.fetch=async (url,options)=>new Response(JSON.stringify(url==='/__eagle_mobile/status'?status:url==='/__eagle_mobile/tags'?{tags:['Motion','Landscape','Car','car']}:url==='/api/session'?{authenticated:true,paired:true}:local(url,options)),{headers:{'Content-Type':'application/json'}});
 globalThis.matchMedia=()=>({matches:false,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 const $=id=>document.getElementById(id),gallery=$('gallery'),ids=()=>gallery.children.map(n=>n.dataset.itemId);
 const tile=id=>gallery.querySelector('[data-item-id="'+id+'"]'),hit=id=>tile(id).querySelector('.tile-hit');
 const touch=(name,x,y,target=hit('GIF'))=>gallery.dispatch(name,{target,touches:name==='touchend'?[]:[{identifier:0,clientX:x,clientY:y}],changedTouches:[{identifier:0,clientX:x,clientY:y}]});
 try{
  await import('../public/app.js?v071-native-ui');
  await until(()=>ids().length===2,'native boot');await delay(20);
  assert(!tile('GIF').querySelector('.tile-offline').hidden);assert(!tile('VIDEO').querySelector('.tile-offline').hidden);assert.equal(tile('GIF').querySelector('.tile-offline').dataset.state,'saved');assert.equal(tile('VIDEO').querySelector('.tile-offline').dataset.state,'cloud');
  assert.match($('folders').textContent,/1 \/ 2 saved/);

  $('filter-open').click();assert($('filter-dialog').open);
  $('filters').onclick({target:$('filters').querySelector('[data-type="gif"]')});await until(()=>ids().join()==='GIF','GIF filter from menu');
  assert.match($('active-filters').textContent,/GIFs/);assert(window.eagleMobileBack());assert(!$('filter-dialog').open);
  $('active-filters').children[0].click();await until(()=>ids().length===2,'individual filter clear');
  $('open-sidebar').click();assert(!$('sidebar-backdrop').hidden);$('sidebar-backdrop').click();assert($('sidebar-backdrop').hidden);assert(!$('sidebar').classList.contains('open'));assert(!$('detail').open);
  $('gallery-menu-open').click();assert($('gallery-dialog').open);$('gallery-pure-toggle').click();assert(!$('gallery-dialog').open);assert(tile('GIF').querySelector('.format').hidden);
  $('gallery-menu-open').click();$('gallery-pure-toggle').click();assert(!tile('GIF').querySelector('.format').hidden);
  window.eagleMobileOpenSettings();assert($('settings-dialog').open);
  assert(!$('sync-settings').hidden);
  $('sync-settings').click();assert(!$('settings-dialog').open);
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'sync-settings',ids:[]});
  window.eagleMobileOpenSettings();
  $('pref-spacing').onchange({target:{value:'seamless'}});assert.equal(gallery.dataset.spacing,'seamless');
  $('pref-focus-controls').onchange({target:{value:'0'}});
  $('close-settings').click();

  const oldTile=tile('GIF');$('settings').click();$('gallery-pure').click();
  for(const name of ['.format','.tile-offline','.tile-title','.tile-tags','.tile-copy'])assert(oldTile.querySelector(name).hidden,'pure gallery hides '+name);
  assert.strictEqual(tile('GIF'),oldTile,'appearance preferences need no gallery reload');
  assert.match($('folders').textContent,/1 \/ 2 saved/,'folder status stays available');
  $('pref-show-title').checked=true;$('pref-show-title').onchange({target:$('pref-show-title')});
  assert(!oldTile.querySelector('.tile-title').hidden);assert(!oldTile.querySelector('.tile-copy').hidden);assert(oldTile.querySelector('.tile-tags').hidden);
  assert([...store.values()].some(v=>{try{const p=JSON.parse(v);return p.showTitle===true&&p.showFormat===false&&p.showSync===false&&p.showTags===false}catch{return false}}),'custom visibility stored');
  $('gallery-info-all').click();
  for(const name of ['.format','.tile-offline','.tile-title','.tile-tags','.tile-copy'])assert(!oldTile.querySelector(name).hidden,'all gallery information restores '+name);
  $('close-settings').click();
  const links=$('folders').querySelectorAll('a');links[0].click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'add-folder',ids:['P']});
  links[1].click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'remove-folder',ids:['P']});
  touch('touchstart',30,100);touch('touchmove',30,150);await delay(420);assert($('selection-bar').hidden,'scroll must not organize');
  touch('touchstart',30,100);await delay(420);assert(!$('selection-bar').hidden);assert.equal($('selection-count').textContent,'1 selected');
  assert(touch('touchend',30,100).prevented);assert(gallery.dispatch('click',{target:hit('GIF')}).prevented);assert(!$('detail').open);
  $('remove-offline-selection').click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'remove-items',ids:['GIF']});
  hit('VIDEO').click();$('download-selection').click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'add-items',ids:['GIF','VIDEO']});
  assert(window.eagleMobileBack());assert($('selection-bar').hidden);
  hit('GIF').click();await until(()=>$('detail').open,'detail');$('fullscreen').click();await delay(20);
  assert(document.fullscreenElement);assert(!$('detail').classList.contains('focus-ui'),'immediate hiding preference');assert(!$('gif-controls').hidden&&$('gif-prev').hidden,'basic GIF offers a poster without frame controls');assert.match($('detail-offline-status').textContent,/Saved offline/);assert($('detail-offline-status').querySelector('svg'));assert(window.eagleMobileBack());assert(!document.fullscreenElement);assert($('detail').open);
  assert(window.eagleMobileBack());assert(!$('detail').open);
  hit('VIDEO').click();await until(()=>$('detail').open,'detail 2');assert.equal($('media').querySelector('video').poster,'/__eagle_mobile/frame/VIDEO');$('detail-offline-action').click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'add-items',ids:['VIDEO']});
  assert(window.eagleMobileBack());
  // The actual detail button is only shown with the paired native capability.
  await until(()=>ids().length===2,'gallery ready for metadata');
  hit('GIF').click();await until(()=>$('detail').open,'edit target');
  assert($('detail-edit-row').hidden);
  status={...status,editing:true,inlineEditing:true,metadataBusy:false,editRevision:1,edits:{}};
  await window.eagleMobileRefreshStatus();assert(!$('inline-annotation').hidden);assert($('detail-edit-row').hidden);
  $('field-annotation').value='Offline draft';$('field-annotation').oninput();assert(!$('actions-annotation').hidden);
  $('save-annotation').click();let action=window.eagleMobileTakeAction();
  assert.equal(action.kind,'inline-edit');assert.equal(action.field,'annotation');assert.equal(action.observed,'Full notes');assert.equal(action.value,'Offline draft');
  status={...status,edits:{GIF:{patch:{annotation:'Offline draft'},conflict:false}}};
  await window.eagleMobileInlineResult({requestId:action.requestId,ok:true});
  assert($('actions-annotation').hidden);
  $('rating-stars').children[0].children[4].click();action=window.eagleMobileTakeAction();assert.equal(action.field,'rating');assert.equal(action.observed,3);assert.equal(action.value,5);
  await window.eagleMobileInlineResult({requestId:action.requestId,ok:false,error:'Test rejection'});
  assert.match($('inline-feedback').textContent,/Test rejection/);
  const plus=$('item-tags').querySelector('.picker-plus');plus.click();assert($('metadata-picker').open);
  assert(window.eagleMobileBack());assert(!$('metadata-picker').open);assert($('detail').open);
  plus.click();await until(()=>$('picker-options').textContent.includes('Landscape'),'tag catalog');
  $('picker-search').value='MOTION';$('picker-search').oninput();
  assert(!$('picker-options').querySelector('.create-tag'));assert.match($('picker-feedback').textContent,/already selected/);
  $('picker-search').value='LANDSCAPE';$('picker-search').oninput();
  assert(!$('picker-options').querySelector('.create-tag'));assert.equal($('picker-options').children[0].textContent,'+ Landscape');
  $('picker-options').children[0].click();assert.match($('picker-selected').textContent,/Landscape/);
  $('picker-selected').children[1].click();
  $('picker-search').value='CAR';$('picker-search').oninput();assert(!$('picker-options').querySelector('.create-tag'));assert.match($('picker-feedback').textContent,/existing spelling/);
  $('picker-search').value='New tag';$('picker-search').oninput();$('picker-options').querySelector('.create-tag').click();
  $('picker-save').click();action=window.eagleMobileTakeAction();assert.equal(action.field,'tags');assert.deepEqual(action.observed,['Motion']);assert.deepEqual(action.value,['Motion','New tag']);
  await window.eagleMobileInlineResult({requestId:action.requestId,ok:false,error:'Test rejection'});assert($('metadata-picker').open);$('picker-cancel').click();
  status={...status,editRevision:2,edits:{GIF:{patch:{annotation:'Offline draft'},conflict:false}}};
  await window.eagleMobileRefreshStatus();await until(()=>$('annotation').textContent==='Offline draft','draft visible');
  assert.match($('detail-edit-state').textContent,/Pending/);
  status={...status,editing:false,editRevision:3,edits:{}};
  await window.eagleMobileRefreshStatus();await until(()=>$('annotation').textContent==='Full notes','draft cleared');
  assert($('detail-edit-row').hidden);assert($('inline-annotation').hidden);$('close-detail').click();await until(()=>ids().length===2,'gallery after edit');
  $('settings').click();assert($('settings-dialog').open);assert(window.eagleMobileBack());assert(!$('settings-dialog').open);
  $('open-sidebar').click();assert(window.eagleMobileBack());assert(!$('sidebar').classList.contains('open'));
  $('offline-only').click();await until(()=>ids().join()==='GIF','offline filter');
  status={...status,ids:['GIF','VIDEO'],folders:{F:2,P:2}};await window.eagleMobileRefreshStatus();await until(()=>ids().length===2,'status refresh updates filter');
  assert(window.eagleMobileBack());await until(()=>ids().length===2,'leave offline filter');
  assert.equal(window.eagleMobileBack(),false,'root returns false only when nothing left to close');
 }finally{if($('detail').open)$('close-detail').click();globalThis.fetch=nativeFetch;delete globalThis.location;}
});
test('back helper prioritizes visible topmost state and folder timestamp never asserts current PC data',()=>{
 const called=[];assert(mobileBack({closeSettings:()=>{called.push('settings');return true},detailBack:()=>{called.push('detail');return true}}));
 assert.deepEqual(called,['settings']);assert(!mobileBack({detailBack:()=>false}));
 assert.match(folderLocalLabel(2,5,1700000000000),/^2 \/ 5 saved · /);
 assert.equal(folderLocalLabel(0,5,1700000000000),'Not saved offline');
});
