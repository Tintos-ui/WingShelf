import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {bindTagPress,helpTopics} from '../public/mobile-sync-ui.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}
test('tag manager opens groups, stages changes, and unwinds selection before navigating',async()=>{
 const snapshot={folders:[{id:'P',name:'Parent',depth:0,parentId:null,count:2},{id:'F',name:'Folder',depth:1,parentId:'P',count:2}],items:[
  {id:'GIF',name:'GIF',annotation:'Full notes',tags:['Motion'],folders:['F'],ext:'gif',width:320,height:220,size:1000,rating:3,importedAt:2,url:''},
  {id:'VIDEO',name:'Video',annotation:'Video notes',tags:['Motion'],folders:['F'],ext:'mp4',width:320,height:240,size:1000,rating:4,importedAt:1,url:''}
 ]};
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map();
 const nativeFetch=globalThis.fetch,local=createOfflineApi(snapshot);
 const organization={groups:[{id:'a',name:'Colors',tags:['Motion','Blue'],color:'blue'},{id:'b',name:'Other',tags:[...Array.from({length:40},(_,i)=>'Color '+i),'Motion']},{id:'c',name:'Locked',tags:['Motion'],restricted:true}],counts:{Motion:2,Blue:1,blue:1,Yellow:1},canManage:true,globalAllowed:true,batchMerge:true,splitMerge:true,folderManage:true,merged:[{target:'Yellow',constituents:['Sun','Gold']}],starred:['Blue']};
 let folderDecorations={};
 const status={editing:true,inlineEditing:true,ready:true,online:true,syncing:false,videoFrames:true,ids:['GIF'],time:Date.now(),folders:{F:1,P:1}};
 globalThis.document=document;
 globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.fetch=async (url,options)=>new Response(JSON.stringify(String(url).startsWith('/__eagle_mobile/organization')?{organization,folderDecorations}:url==='/__eagle_mobile/status'?status:url==='/api/session'?{authenticated:true,paired:true}:local(url,options)),{headers:{'Content-Type':'application/json'}});
 globalThis.matchMedia=()=>({matches:false,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 const $=id=>document.getElementById(id),gallery=$('gallery'),ids=()=>gallery.children.map(n=>n.dataset.itemId);

 try{
  await import('../public/app.js?tag-manager');
  await until(()=>ids().length===2,'native boot');
  $('tag-manager-open').click();
  assert.equal($('manager-title').textContent,'Tag Manager');assert.ok(!$('manager-tags').parentNode.hidden);document.querySelector('[data-manager-tab="folders"]').click();
  const groups=$('manager-groups'),grid=$('group-grid'),back=()=>window.eagleMobileBack();
  await until(()=>groups.children.length===3,'tag groups');
  const help=$('help-dialog'),info=key=>document.querySelector('[data-help-topic="'+key+'"]');
  const verifyHelp=key=>{
   assert.equal(help.open,true);
   assert.equal($('help-title').textContent,helpTopics[key].title);
   assert.equal($('help-description').textContent,helpTopics[key].description);
   assert.equal($('help-example').textContent,helpTopics[key].example);
  };
  $('manager-help').click();verifyHelp($('manager-help').dataset.helpTopic);
  assert.equal(back(),true);assert.equal(help.open,false);assert.equal($('tag-manager-dialog').open,true);
  $('manager-search').value='colo';$('manager-search').oninput();groups.scrollTop=14;
  groups.children[0].click();
  assert.equal($('manager-title').textContent,'Colors');
  assert.equal(grid.children.length,2);
  $('group-help').click();verifyHelp('groups');
  $('help-done').click();assert.equal(help.open,false);assert.equal($('manager-title').textContent,'Colors');
  $('manager-edit').click();assert.equal($('manager-name').value,'Colors');assert.equal($('manager-colors').children.length,8);$('manager-colors').children[0].click();assert.equal($('manager-color').value,'red');back();
  const first=grid.children[0].querySelector('.manager-tag');
  first.onpointerdown({pointerId:1,clientX:5,clientY:2,button:0});
  await delay(550);first.onpointerup();first.onclick({detail:1});
  assert.equal($('manager-count').textContent,'1 selected');
  grid.children[1].querySelector('.manager-tag').click();assert.equal($('manager-count').textContent,'2 selected');
  $('group-help').click();verifyHelp('groups');back();
  assert.equal($('manager-count').textContent,'2 selected');
  $('manager-merge').click();assert.equal($('merge-source-selected').children.length,2);
  $('merge-target').value='Vehicle';$('manager-help').click();verifyHelp('merge');
  help.dispatch('cancel');assert.equal(help.open,false);
  assert.equal($('merge-target').value,'Vehicle');assert.equal($('merge-source-selected').children.length,2);
  assert.equal($('merge-apply').hidden,true);
  $('merge-target').value='yellow';$('merge-target').oninput();$('merge-preview').click();
  const preview=window.eagleMobileTakeAction();assert.equal(preview.command.target,'Yellow');assert.equal($('merge-target').value,'Yellow');
  window.eagleMobileOrganizationResult({kind:'tag-preview',ok:true,preview:{sources:preview.command.sources,target:'Yellow',affected:2,sourceCount:2,existing:true,fingerprint:'test'}});
  assert.equal($('merge-apply').hidden,false);$('merge-apply').click();
  assert.equal(window.eagleMobileTakeAction().command.target,'Yellow');
  window.eagleMobileOrganizationResult({kind:'tag-command',ok:false,error:'Cancelled'});back();
  $('manager-group').click();assert.equal($('group-targets').children.length,2);
  $('group-targets').children[1].click();assert.equal($('manager-name').value,'Other');
  assert.equal($('manager-members').querySelectorAll('.selected').length,42);back();
  grid.children[1].querySelector('.manager-tag').click();$('manager-remove').click();
  assert.match($('manager-editor-title').textContent,/Remove 1/);
  $('manager-save').click();
  const action=window.eagleMobileTakeAction();
  assert.equal(action.command.op,'group-save');assert.deepEqual(action.command.tags,['Blue']);
  assert.deepEqual(action.command.base.tags,['Motion','Blue']);
  window.eagleMobileOrganizationResult({kind:'tag-command',ok:false,error:'Cancelled'});
  back();back();assert.equal($('manager-batch').hidden,true);
  back();assert.equal($('manager-search').value,'colo');assert.equal(groups.scrollTop,14);
  $('manager-search').value='';$('manager-search').oninput();groups.children[2].click();
  assert.equal($('manager-edit').disabled,true);back();
  groups.children[1].click();$('group-show').click();
  await until(()=>$('heading').textContent.includes('Other')&&ids().length===2,'second filter batch');
  back();$('tag-manager-open').click();document.querySelector('[data-manager-tab="folders"]').click();
  groups.children[0].click();grid.children[0].querySelector('.manager-tag').click();
  assert.equal($('tag-manager-dialog').open,false);
  assert.match($('active-filters').textContent,/Motion/);
  $('filter-open').click();
  $('filter-tag-search').value='BLUE';$('filter-tag-search').oninput();
  assert.equal($('filter-tags').children.length,1,'legacy spellings are one search filter');
  info('filters').click();verifyHelp('filters');back();assert.equal($('filter-dialog').open,true);
  info('offline').click();verifyHelp('offline');$('help-close').click();
  assert.equal($('filter-dialog').open,true);back();
  $('settings').click();info('gif').click();verifyHelp('gif');back();
  assert.equal($('settings-dialog').open,true);back();
  assert.equal($('settings-dialog').open,false);
  await until(()=>ids().length===2,'gallery ready for bulk tags');
  $('gallery-menu-open').click();$('edit-gallery').click();gallery.children[0].querySelector('.tile-hit').click();
  $('bulk-tags-mode').value='add';$('bulk-tags-open').click();$('bulk-tags-search').value='BLUE';$('bulk-tags-search').oninput();
  const options=$('bulk-tags-options').children;
  assert.deepEqual(options.map(x=>x.textContent).sort(),['+ Blue','+ blue'],'explicit variants, no duplicate creation');
  options.find(x=>x.textContent==='+ Blue').click();
  assert.equal($('bulk-tags-options').children.length,0,'both spellings represent the selected tag');
  $('bulk-tags-save').click();assert.deepEqual(window.eagleMobileTakeAction().tags,['Blue']);
  window.eagleMobileOrganizationResult({kind:'bulk-tags',ok:false,error:'Cancelled'});
  $('bulk-tags-search').value='';$('bulk-tags-mode').value='remove';$('bulk-tags-mode').onchange();
  await until(()=>$('bulk-tags-options').children.length===1,'assigned tags only');
  assert.match($('bulk-tags-options').children[0].textContent,/Motion · 1\/1/);
  back();back();
  $('tag-manager-open').click();
  document.querySelector('[data-manager-tab="other"]').click();
  assert.ok($('manager-tags').children.some(x=>x.dataset.tagName==='Yellow'));
  assert.ok(!$('manager-tags').children.some(x=>x.dataset.tagName==='Motion'));
  assert.equal(document.querySelector('[data-manager-tab="starred"]'),null);
  const yellow=$('manager-tags').children.find(x=>x.dataset.tagName==='Yellow');
  yellow.querySelector('.manager-check').click();assert.equal($('manager-count').textContent,'1 selected');
  $('manager-unassign').click();$('unassign-preview').click();
  assert.deepEqual(window.eagleMobileTakeAction().command,{op:'tag-remove-media',tags:['Yellow']});
  window.eagleMobileOrganizationResult({kind:'tag-preview',ok:true,preview:{tags:['Yellow'],affected:1,fingerprint:'test-preview'}});
  assert.equal($('unassign-apply').hidden,false);$('unassign-apply').click();
  assert.equal(window.eagleMobileTakeAction().command.fingerprint,'test-preview');
  window.eagleMobileOrganizationResult({kind:'tag-command',ok:false,error:'Cancelled'});back();back();

  back();$('manager-menu').click();document.querySelector('[data-manager-tab="merged"]').click();
  $('merged-list').children[0].click();assert.equal($('merged-name').textContent,'Yellow · 1 media');
  $('split-preview').click();assert.deepEqual(window.eagleMobileTakeAction().command,{op:'tag-split',target:'Yellow'});
  window.eagleMobileOrganizationResult({kind:'tag-preview',ok:true,preview:{target:'Yellow',replacement:['Sun','Gold'],affected:1,changed:1,fingerprint:'test'}});
  assert.equal($('split-apply').hidden,false);$('split-apply').click();assert.equal(window.eagleMobileTakeAction().command.fingerprint,'test');
  window.eagleMobileOrganizationResult({kind:'tag-command',ok:false,error:'Cancelled'});back();back();
  $('folder-manager-open').click();
  const appearance=$('folder-manager-list').querySelector('[aria-label="Appearance of Folder"]');assert(appearance);
  appearance.click();assert($('folder-appearance-dialog').open);
  $('folder-color-options').querySelector('[data-value="purple"]').click();$('folder-symbol-options').querySelector('[data-value="camera"]').click();$('folder-pin').checked=true;
  assert.equal($('folder-color-options').querySelector('[data-value="purple"]').getAttribute('aria-pressed'),'true');
  $('appearance-save').click();const appearanceAction=window.eagleMobileTakeAction();
  assert.deepEqual(appearanceAction,{kind:'folder-appearance-save',id:'F',appearance:{color:'purple',symbol:'camera',pinned:true}});
  folderDecorations={F:appearanceAction.appearance};window.eagleMobileOrganizationResult({kind:'folder-appearance-save',ok:true});
  await until(()=>$('folder-manager-dialog').open&&$('quick-access').children.length===1,'folder appearance refreshed');
  assert.match($('quick-access').textContent,/Folder/);
  $('folder-create-root').click();assert.match($('folder-edit-parent').textContent,/Library root/);
  $('folder-edit-name').value='Test folder';$('folder-edit-save').click();
  assert.deepEqual(window.eagleMobileTakeAction().command,{op:'folder-create',name:'Test folder',description:'',parentId:null});
  window.eagleMobileOrganizationResult({kind:'tag-command',ok:false,error:'Cancelled'});back();back();
  await until(()=>gallery.children.length===2,'gallery after folder dialog');
  gallery.children[0].querySelector('.tile-hit').click();await until(()=>$('detail').open&&!$('copy-item-tags').hidden,'copy tags from detail');
  $('copy-item-tags').click();$('paste-item-tags').click();
  assert.match($('paste-preview').textContent,/Motion/);
  $('paste-replace').click();const paste=window.eagleMobileTakeAction();assert.equal(paste.kind,'bulk-tags');assert.equal(paste.mode,'replace');assert.deepEqual(paste.tags,['Motion']);assert.equal(paste.paste,true);
  window.eagleMobileOrganizationResult({kind:'bulk-tags',ok:false,error:'Cancelled'});
  back();back();
  await delay(25);
 }finally{globalThis.fetch=nativeFetch;delete globalThis.location;}
});

test('every help topic includes a title, explanation and example',()=>{
 for(const [key,topic] of Object.entries(helpTopics)){
  for(const field of ['title','description','example'])
   assert.ok(topic[field]?.trim(),key+' missing '+field);
 }
});

test('scrolling and pointer cancellation never select a tag',async()=>{
 const b={};let held=0,tapped=0;
 bindTagPress(b,()=>tapped++,()=>held++);
 const start=()=>b.onpointerdown({button:0,pointerId:4,clientX:1,clientY:0});
 start();b.onpointermove({pointerId:4,clientX:2,clientY:30});b.onpointerup();b.onclick({detail:1});
 start();b.onpointercancel();await delay(530);
 assert.equal(held,0);assert.equal(tapped,0);
 start();b.onpointerup();b.onclick({detail:1});assert.equal(tapped,1);
});
