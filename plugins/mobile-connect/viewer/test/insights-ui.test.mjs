import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';

const html = await readFile(new URL('../public/index.html',import.meta.url),'utf8');
const deviceRoute = '/__eagle_mobile/insights';
let sequence = 0;
async function until(check) {
  for (let i=0;i<200;i++) {
    if (check()) return;
    await delay(15);
  }
  assert.fail('Timed out waiting for gallery');
}
async function setup(t,offline=false,standalone=false,thirdImage=false,twoStills=false,extraTags=[]) {
  const local = {id:'LOCAL',name:'Pines',annotation:'Green',url:'https://example.test/forest',
    tags:['Forest'],folders:['B'],ext:'jpg',width:320,height:240,size:1000,rating:3,importedAt:2};
  const other = {...local,id:'OTHER',name:'Dunes',tags:[],folders:[],annotation:'',url:'',ext:twoStills?'png':'gif',importedAt:1};
  const snapshot = {folders:[{id:'A',name:'Nature'},{id:'B',name:'Alpine',parentId:'A'}],
    items:standalone?[local,other,{...other,id:'V',ext:thirdImage?'jpg':'mp4',name:thirdImage?'Hills':other.name}]:offline?[local]:[local,other],
    localLibrary:standalone,savedTags:['Forest','Water']};
  const api = createOfflineApi(snapshot), document = createDom(html);
  const state = {ready:true,online:!offline,ids:['LOCAL'],libraryKey:'demo',libraryName:'Sketchbook',
    folders:{},libraryInsights:true,edits:{},editRevision:1};
  if(standalone)Object.assign(state,{ids:['LOCAL','OTHER','V'],standalone,editing:true,
    mediaTools:true,bulkMetadata:true,metadataVersion:'snapshot-01.json'});
  const responses = {device:{localBytes:2048,totalImports:1,
    history:[{name:'<img src=untrusted>',ext:'png',importedAt:1760000000000}]}};
  const calls = [], original = {}, storage=new Map();
  const globals = {
    document, location:new URL(offline ? 'https://offline-'+'a'.repeat(24)+'.eagle.invalid/?native=1' :
      'http://192.0.2.1:41732/?native=1'),
    window:{localStorage:{getItem:key=>storage.get(key),removeItem:key=>storage.delete(key),setItem:(k,v)=>storage.set(k,v)},innerWidth:390,innerHeight:850,visualViewport:{scale:1},
      scrollY:0,scrollTo(x,y){this.scrollY=y;},scrollBy(){},
      requestAnimationFrame:cb=>setTimeout(cb,5),cancelAnimationFrame:clearTimeout},
    matchMedia:()=>({matches:false,addEventListener(){}}),requestAnimationFrame:cb=>setTimeout(cb,0),
    async fetch(url,options) {
      calls.push({url,options});
      if (url === '/__eagle_mobile/status') return Response.json(state);
      if (url.startsWith('/__eagle_mobile/organization')) return Response.json(standalone?
        {organization:{canManage:true,folderManage:true,globalAllowed:true,...(extraTags.length?{counts:Object.fromEntries(extraTags.map(t=>[t,1])),groups:[{id:"demo",name:"Trees",tags:["Forest"]}]}:{})},searches:[]}:{searches:[]});
      if (url === deviceRoute) return Response.json(await responses.device);
      if (url === '/api/offline/snapshot') return Response.json(snapshot);
      if (url === '/api/insights' && responses.catalog) return Response.json(await responses.catalog);
      return Response.json(api(url,options));
    }
  };
  for (const [k,v] of Object.entries(globals)) { original[k]=globalThis[k]; globalThis[k]=v; }
  t.after(async()=>{
    await delay(25);
    for(const [k,v] of Object.entries(original)) if (v===undefined) delete globalThis[k]; else globalThis[k]=v;
  });
  const $ = id=>document.getElementById(id);
  const ids = ()=>$('gallery').children.map(node=>node.dataset.itemId);
  await import('../public/app.js?insights-test='+ ++sequence);
  await until(()=>ids().length===snapshot.items.length);
  const update = async changes=>{Object.assign(state,changes);await window.eagleMobileRefreshStatus();};
  const open = ()=>{$('open-sidebar').click();return $('open-insights').click();};
  return {$,ids,calls,responses,update,open,snapshot,dialog:$('insights-dialog')};
}

test('standalone actions, offline editors, dynamic review collection and a version-bound local bulk action',async t=>{
  const {$,ids,open,update}=await setup(t,true,true);
  assert.equal($('library-switcher').dataset.state,'On this device');
  assert(!$('local-import').hidden);
  for(const [id,kind] of [['local-import','local-import'],['local-add','local-actions'],['local-sync','sync-settings']]){
    $(id).click();
    assert.deepEqual(window.eagleMobileTakeAction(),{kind,ids:[]});
  }
  assert.equal($('folders').querySelector('.folder-remove'),null);
  assert(!$('folder-create-root').disabled);
  $('tag-manager-open').click();
  assert(!$('manager-create').disabled);
  $('manager-close').click();
  await open();
  assert.equal($('insights-scope').textContent,'On-device library');
  assert.match($('insights-unused-list').textContent,/Water/);
  $('insights-suggestions').querySelector('[data-key="untagged"]').click();
  await until(()=>ids().join()==='OTHER,V'&&!$('review-feed').disabled);
  assert(!$('review-actions').hidden);
  await $('review-feed').click();
  assert.equal($('feed-position').textContent,'1 / 2');
  assert(window.eagleMobileBack());
  $('review-collect').click();
  $('saved-add').click();
  const save=window.eagleMobileTakeAction();
  assert.equal(save.kind,'searches-save');
  assert.equal(save.searches[0].name,'Without tags');
  assert(save.searches[0].filter.untagged);
  window.eagleMobileOrganizationResult({kind:save.kind,ok:true});
  $('saved-close').click();
  $('review-organize').click();
  await $('select-all').click();
  assert(!$('bulk-metadata-open').hidden);
  assert($('remove-offline-selection').hidden);
  $('bulk-metadata-open').click();
  $('bulk-choose-rating').click();
  $('bulk-rating').value='4';
  $('bulk-metadata-apply').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'bulk-metadata',libraryKey:'demo',
    ids:['OTHER','V'],field:'rating',value:4,mode:'replace',version:'snapshot-01.json'});
  window.eagleMobileOrganizationResult({kind:'bulk-metadata',ok:false,error:'Try again.'});
  assert.equal($('bulk-metadata-feedback').textContent,'Try again.');
  await update({metadataVersion:'snapshot-02.json'});
  $('bulk-metadata-apply').click();
  assert.equal(window.eagleMobileTakeAction(),null);
  assert.match($('bulk-metadata-feedback').textContent,/changed/);
  assert(window.eagleMobileBack());
});

test('local video and still image actions open the right tools while GIFs stay excluded',async t=>{
  const {$}=await setup(t,true,true);
  $('gallery').children.find(tile=>tile.dataset.itemId==='V').querySelector('.tile-hit').click();
  await until(()=>$('detail').open&&!$('media-tools').hidden);
  assert($('detail-offline-action').hidden);
  assert.equal($('media-tools').title,'Video tools');
  $('media-tools').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'media-tools',ids:['V']});
  assert(window.eagleMobileBack());
  $('gallery').children.find(tile=>tile.dataset.itemId==='LOCAL').querySelector('.tile-hit').click();
  await until(()=>$('detail').open&&!$('media-tools').hidden&&$('media-tools').title==='Image tools');
  assert.equal(window.eagleMobileTakeAction(),null);
  $('media-tools').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'media-tools',ids:['LOCAL']});
  assert(window.eagleMobileBack());
  $('gallery').children.find(tile=>tile.dataset.itemId==='OTHER').querySelector('.tile-hit').click();
  await until(()=>$('detail').open&&$('media-tools').hidden);
  assert(window.eagleMobileBack());
});

test('confirmed folder shortcuts reopen a scoped review without sending an edit automatically',async t=>{
  const {$}=await setup(t,true,true);
  $('edit-gallery').click();
  await $('select-all').click();
  assert($('bulk-repeat').hidden);
  $('bulk-metadata-open').click();
  $('bulk-folder').value='B';
  $('bulk-metadata-apply').click();
  assert.equal(window.eagleMobileTakeAction().value,'B');
  window.eagleMobileOrganizationResult({kind:'bulk-metadata',ok:true});
  await until(()=>!$('bulk-repeat').hidden&&!$('select-all').disabled);
  assert.match($('bulk-repeat').textContent,/Alpine/);
  $('bulk-repeat').click();
  assert.equal($('bulk-folder').value,'B');
  assert($('bulk-metadata-dialog').open);
  assert.equal(window.eagleMobileTakeAction(),null);
  assert(window.eagleMobileBack());
});

test('Scoped counts, nested folders and confirmed receipts lead to read-only previews and restore the offline-only gallery',async t=>{
  const {$,ids,calls,open,dialog} = await setup(t);
  assert(!calls.some(c=>c.url.includes('insights')));
  $('offline-only').click();
  await until(()=>ids().join()==='LOCAL');
  window.scrollY=127;
  await open();
  assert.equal(dialog.dataset.state,'ready');
  assert.equal($('insights-library').textContent,'Sketchbook');
  assert.equal($('insights-scope').textContent,'Authorized live catalog');
  assert.equal($('insights-total').textContent,'2');
  assert.match($('insights-folders').textContent,/Nature \/ Alpine/);
  assert.match($('insights-formats').textContent,/GIF/);
  assert.match($('insights-types').textContent,/Images1/);
  assert.equal($('insights-imports').textContent,'1');
  assert.equal($('insights-bytes').textContent,'2 KiB');
  assert.match($('insights-history').textContent,/<img src=untrusted>PNG.*2025/);
  assert.equal($('insights-history').querySelector('img'),null);
  $('insights-storage').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'storage-overview',ids:[]});
  assert(dialog.open);
  for (const key of ['untagged','uncategorized','description','source']) {
    const button=$('insights-suggestions').querySelector('[data-key="'+key+'"]');
    assert.equal(button.querySelector('[data-count]').dataset.count,'1');
    button.click();
    assert(!dialog.open);
    await until(()=>ids().join()==='OTHER');
    assert(!$('return-gallery').hidden);
    assert.equal(window.eagleMobileBack(),true);
    await until(()=>ids().join()==='LOCAL'&&window.scrollY===127);
    assert.equal($('offline-only').getAttribute('aria-pressed'),'true');
    assert.equal(window.eagleMobileTakeAction(),null);
    if (key!=='source') await open();
  }
  assert(calls.every(c=>!c.options?.method||c.options.method==='GET'));
  assert(!calls.some(c=>c.url.includes('/api/media/')));
});

test('Offline insights use only the selected snapshot, keep receipts independent and distinguish unknown values from zero',async t=>{
  const {$,ids,calls,open,dialog,responses} = await setup(t,true);
  responses.device.localBytes=null;
  await open();
  assert.equal($('insights-scope').textContent,'Downloaded offline subset');
  assert.equal($('insights-bytes').textContent,'Unavailable');
  assert.equal($('insights-total').textContent,'1');
  assert.equal($('insights-imports').textContent,'1');
  assert($('insights-suggestions').querySelector('[data-key="untagged"]').disabled);
  $('insights-folders').querySelector('[data-key="B"]').click();
  await until(()=>ids().join()==='LOCAL');
  assert.equal($('heading').textContent,'Nature / Alpine');
  $('return-gallery').click();
  await open();
  responses.device={status:'unavailable'};
  await $('insights-refresh').click();
  assert.equal(dialog.dataset.state,'ready');
  assert.equal($('insights-imports').textContent,'Unavailable');
  assert.equal($('insights-history').textContent,'');
  assert(calls.every(c=>c.url.startsWith('/__eagle_mobile/')||c.url==='/api/offline/snapshot'));
});

test('Back, a pairing change or a catalog revision discards old requests and clears stale buttons',async t=>{
  const {$,open,dialog,calls,update,responses} = await setup(t);
  let deliver;
  responses.device=new Promise(resolve=>{deliver=resolve;});
  const first=open();
  assert.equal(dialog.dataset.state,'loading');
  assert.equal(window.eagleMobileBack(),true);
  assert(calls.find(c=>c.url===deviceRoute).options.signal.aborted);
  responses.device={totalImports:0,history:[],localBytes:0};
  await open();
  deliver({totalImports:1,history:[{name:'Private',ext:'jpg',importedAt:10}]});
  await first;
  assert.equal($('insights-bytes').textContent,'0 B');
  assert.equal($('insights-imports').textContent,'0');
  assert(!dialog.textContent.includes('Private'));
  const button=$('insights-types').querySelector('[data-key="image"]');
  await update({editRevision:2});
  assert.equal(dialog.dataset.state,'stale');
  button.click();
  assert(dialog.open);
  assert.equal($('insights-types').children.length,0);
  responses.device=new Promise(resolve=>{deliver=resolve;});
  const late=$('insights-refresh').click();
  await update({libraryKey:'other',libraryName:'Other'});
  deliver({totalImports:0,history:[],localBytes:200});
  await late;
  assert(!dialog.open);
  assert($('open-insights').hidden);
  assert.equal($('insights-library').textContent,'');
  assert.equal($('insights-bytes').textContent,'');
});

test('Missing catalogs do not become empty results, and long lists have bounded pages and search',async t=>{
  const {$,open,dialog,responses} = await setup(t);
  responses.catalog={};
  await open();
  assert.equal(dialog.dataset.state,'error');
  assert.equal($('insights-total').textContent,'');
  assert.equal($('insights-imports').textContent,'1');
  responses.catalog={rows:[],folders:[]};
  await $('insights-refresh').click();
  assert.equal($('insights-total').textContent,'0');
  responses.catalog={folders:[],rows:[{id:'A',ext:'jpg',tags:Array.from({length:120},(_,i)=>'Tag '+i),
    folders:[],hasSource:null,hasDescription:true}]};
  await $('insights-refresh').click();
  const unknown=$('insights-suggestions').querySelector('[data-key="source"]');
  assert(unknown.disabled);
  assert.match(unknown.textContent,/Unavailable/);
  const tags=$('insights-tags'),rows=()=>tags.querySelectorAll('[data-count]');
  assert.equal(rows().length,8);
  tags.querySelector('[aria-label="Next tags"]').click();
  assert.match(tags.textContent,/9–16 of 120/);
  const search=tags.querySelector('input');
  search.value='TAG 119';search.oninput();
  assert.equal(rows().length,1);
  assert.match(tags.textContent,/Tag 119/);
  search.value='none';search.oninput();
  assert.match(tags.textContent,/No matching tags/);
});

test('selection previews names and quick tags before an explicit local commit',async t=>{
  const {$}=await setup(t,true,true);
  $('edit-gallery').click();
  await $('select-all').click();
  $('bulk-metadata-open').click();
  $('bulk-choose-name').click();
  $('bulk-name').value='Field';$('bulk-name').oninput();
  await until(()=>$('bulk-metadata-review').textContent.includes('Field 003'));
  assert.match($('bulk-metadata-review').textContent,/Pines → Field 001/);
  $('bulk-choose-tags').click();
  $('bulk-tag-values').value='Travel, Travel';$('bulk-tag-values').oninput();
  $('quick-save').click();
  assert.equal(window.eagleMobileTakeAction(),null);
  $('bulk-choose-rating').click();
  $('quick-list').querySelector('button').click();
  assert.equal(window.eagleMobileTakeAction(),null);
  $('bulk-metadata-apply').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'bulk-metadata',libraryKey:'demo',
    ids:['LOCAL','OTHER','V'],field:'tags',mode:'add',value:['Travel'],version:'snapshot-01.json'});
});

test('import inbox reuses the active library review and never sends writes on open',async t=>{
  const {$,ids,open}=await setup(t,true,true);
  await open();
  $('insights-suggestions').querySelector('[data-key="inbox"]').click();
  await until(()=>ids().join()==='LOCAL,OTHER,V'&&!$('review-organize').hidden);
  assert.equal(window.eagleMobileTakeAction(),null);
});

test('visual search is opt-in, offline only and returns a scoped color gallery',async t=>{
  const {$,open,ids,calls}=await setup(t,true,true);
  const original=globalThis.fetch,create=document.createElement;
  globalThis.fetch=async(url,options)=>{
    if(!url.startsWith('/api/poster/'))return original(url,options);
    calls.push({url,options});
    return new Response(new Uint8Array([1]),{headers:{'Content-Type':'image/png','Content-Length':'1'}});
  };
  const old=globalThis.createImageBitmap;
  globalThis.createImageBitmap=async()=>({close(){}});
  t.after(()=>{if(old)globalThis.createImageBitmap=old;else delete globalThis.createImageBitmap;});
  document.createElement=tag=>{
    const node=create(tag);
    if(tag==='canvas')node.getContext=()=>({drawImage(){},getImageData:()=>({data:new Uint8ClampedArray(324).fill(255)})});
    return node;
  };
  const scans=()=>calls.filter(x=>x.url.startsWith('/api/poster/'));
  await open();
  assert(!scans().length);
  await $('visual-scan').click();
  assert.deepEqual(scans().map(x=>x.url),['/api/poster/LOCAL','/api/poster/OTHER']);
  assert(scans().every(x=>x.options.redirect==='error'&&x.options.credentials==='omit'));
  $('visual-colors').querySelector('[data-key="White"]').click();
  await until(()=>ids().join()==='LOCAL,OTHER');
  assert($('review-collect').hidden);
});

test('a live catalog cannot request visual previews',async t=>{
  const {$,open,calls}=await setup(t);
  await open();
  assert($('visual-search').hidden);
  assert(!calls.some(x=>x.url.startsWith('/api/poster/')));
});

test('cancel and library changes discard late poster responses',async t=>{
  const {$,open,update}=await setup(t,true,true);
  const original=globalThis.fetch;
  let release,signal;
  globalThis.fetch=(url,options)=>{
    if(!url.startsWith('/api/poster/'))return original(url,options);
    signal=options.signal;
    return new Promise(resolve=>{release=()=>resolve(new Response(null,{status:404}));});
  };
  await open();
  const first=$('visual-scan').click();
  await $('visual-scan').click();
  assert(signal.aborted);
  release();
  await first;
  assert.match($('visual-progress').textContent,/canceled/);
  const second=$('visual-scan').click();
  await update({libraryKey:'another'});
  assert(signal.aborted);
  release();
  await second;
  assert($('visual-results').hidden);
  assert.equal($('visual-progress').textContent,'');
});

test('local image search requires an explicit detail action and passes only its ID, including GIF posters',async t=>{
  const {$,update}=await setup(t,true,true);
  await update({imageSearch:true});
  for(const id of ['LOCAL','OTHER','V']){
    $('gallery').querySelector('[data-item-id="'+id+'"]').querySelector('.tile-hit').click();
    await until(()=>$('detail').open);
    assert.equal(window.eagleMobileTakeAction(),null);
    assert.equal($('image-search').hidden,id==='V');
    if(id!=='V'){
      $('image-search').click();
      assert.deepEqual(window.eagleMobileTakeAction(),{kind:'image-search',ids:[id]});
    }
    assert(window.eagleMobileBack());
    await until(()=>!$('detail').open);
  }
});

test('open a source host as a temporary gallery without navigating to the source',async t=>{
 const {$,ids,open,calls}=await setup(t,true,true);
 await open();
 assert.equal($('insights-sources-section').hidden,false);
 const row=$('insights-sources').querySelector('button');
 assert.match(row.textContent,/example\.test/);
 row.click();
 await until(()=>ids().join()==='LOCAL');
 assert(!calls.some(c=>String(c.url).includes('example.test')));
});

test('undo offers only the current local batch when idle and sends no prior values',async t=>{
  const {$,update}=await setup(t,true,true);
  const undo=$('undo-batch');
  assert(undo.hidden);
  const batchUndo={count:2,version:'snapshot-01.json'};
  await update({batchUndo});
  assert(!undo.hidden);
  undo.click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'undo-batch',libraryKey:'demo',version:batchUndo.version});
  for(const key of ['metadataBusy','syncing','inlineBusy']){
    await update({[key]:true});
    assert(undo.hidden);
    await update({[key]:false});
  }
  await update({metadataVersion:'new'});
  assert(undo.hidden);
  await update({metadataVersion:batchUndo.version,batchUndo:{...batchUndo,count:0}});
  assert(undo.hidden);
  await update({batchUndo,standalone:false});
  assert(undo.hidden);
});

test('local title replacement previews only matches, refuses a collision and sends only reviewed IDs',async t=>{
  const {$}=await setup(t,true,true);
  $('edit-gallery').click();
  await $('select-all').click();
  $('bulk-metadata-open').click();
  $('bulk-choose-name').click();
  $('rename-mode').value='replace';$('rename-mode').onchange();
  $('rename-find').value='Pines';$('rename-replacement').value='DUNES';$('rename-find').oninput();
  await until(()=>$('bulk-metadata-review').textContent.includes('already in use'));
  assert($('bulk-metadata-apply').hidden);
  $('rename-replacement').value='Trees';$('rename-replacement').oninput();
  assert.match($('bulk-metadata-review').textContent,/Pines → Trees/);
  assert.equal(window.eagleMobileTakeAction(),null);
  $('rename-replacement').value='Unreviewed';
  $('bulk-metadata-apply').click();
  assert.equal(window.eagleMobileTakeAction(),null);
  $('rename-replacement').value='Trees';$('rename-replacement').oninput();
  $('bulk-metadata-apply').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'bulk-metadata',libraryKey:'demo',version:'snapshot-01.json',
    ids:['LOCAL'],field:'name',mode:'sequence',value:['Trees']});
});

test('name conflicts include other active local titles but never come from paired catalogs',()=>{
 const rows=[{id:'a',name:'North'},{id:'b',name:'Café'}];
 const local=createOfflineApi({items:rows,localLibrary:true,folders:[]});
 const taken=local('/api/local-title-index',{exclude:['a']});
 assert(taken.has('café')&&!taken.has('north'));
 const paired=createOfflineApi({items:rows,folders:[]});
 assert.throws(()=>paired('/api/local-title-index',{exclude:[]}));
});

async function reviewSelection($){
  assert($('shortlist-open').hidden);
  await $('shortlist-open').click();
  assert(!$('shortlist').open);
  $('open-sidebar').click();
  await $('open-organization').click();
  assert(!$('compare-selection').hidden);
  await $('compare-selection').click();
  assert(!$('insights-dialog').open);
}

test('duplicate review context follows the result source and expires on Back',async t=>{
  const {$,ids}=await setup(t,true,true,true);
  $('open-sidebar').click();
  await $('open-organization').click();
  assert($('compare-selection').hidden);
  $('insights-duplicates').querySelector('[data-key="duplicates-1"]').click();
  await until(()=>ids().join()==='LOCAL,V');
  $('review-organize').click();
  await $('select-all').click();
  assert(!$('shortlist-open').hidden);
  await $('shortlist-open').click();
  assert($('shortlist').open);
  assert($('shortlist-nav').hidden);
  assert($('shortlist-pin').hidden);
  assert.match($('shortlist-note').textContent,/selection/);
  $('shortlist-cancel').click();
  $('selection-done').click();
  $('return-gallery').click();
  await until(()=>ids().length===3);
  $('edit-gallery').click();await $('select-all').click();
  assert($('shortlist-open').hidden);
  await $('shortlist-open').click();
  assert(!$('shortlist').open);
});

test('shortlist compares two local posters, pins and narrows only after confirmation',async t=>{
  const {$,calls,update}=await setup(t,true,true);
  $('edit-gallery').click();await $('select-all').click();
  assert.equal($('selection-count').textContent,'3 selected');
  await reviewSelection($);
  assert($('shortlist').open);
  assert($('shortlist-apply').disabled);
  const left=$('shortlist-left'),right=$('shortlist-right');
  assert.match(left.textContent,/Pines/);
  assert.match(right.textContent,/Dunes/);
  right.querySelector('img').onerror();
  assert.match(right.textContent,/Preview unavailable/);
  $('shortlist-pick-right').click();
  assert.equal($('shortlist-pick-right').getAttribute('aria-pressed'),'true');
  $('shortlist-pin').click();
  assert.match(left.textContent,/Dunes/);
  assert.equal($('shortlist-pick-left').getAttribute('aria-pressed'),'true');
  $('shortlist-next').click();
  assert.equal(right.querySelector('img').src,'/__eagle_mobile/frame/V');
  assert.match(left.textContent,/Dunes/);
  assert.match($('shortlist-count').textContent,/1 of 3/);
  window.eagleMobileBack();
  assert(!$('shortlist').open);
  assert.equal($('selection-count').textContent,'3 selected');
  await reviewSelection($);
  $('shortlist-pick-right').click();$('shortlist-apply').click();
  assert.equal($('selection-count').textContent,'1 selected');
  assert(!calls.some(c=>c.options?.method==='POST'));
  assert(!$('selection-secondary').hidden);
  $('shortlist-undo').click();
  assert.equal($('selection-count').textContent,'3 selected');
  assert($('shortlist-undo').hidden);
  await reviewSelection($);
  $('shortlist-pick-left').click();
  await update({editRevision:2});
  assert(!$('shortlist').open);
  assert($('shortlist-open').hidden);
  await reviewSelection($);
  await until(()=>$('shortlist').open&&!$('shortlist-controls').hidden);
  assert(!$('shortlist-nav').hidden);
  assert(!$('shortlist-pin').hidden);
  $('shortlist-cancel').click();
  assert.equal($('selection-count').textContent,'3 selected');

});
test('duplicate review rejects a stale selection and stays out of metadata results',async t=>{
  const {$,ids}=await setup(t,true,true);
  $('edit-gallery').click();await $('select-all').click();
  $('open-sidebar').click();await $('open-organization').click();
  const stale=$('compare-selection').onclick;
  $('deselect-all').click();
  await stale();
  assert(!$('shortlist').open);
  assert($('compare-selection').hidden);
  assert.match($('insights-status').textContent,/Selection changed/);
  $('insights-suggestions').querySelector('[data-key="untagged"]').click();
  await until(()=>ids().length===2);
  $('review-organize').click();await $('select-all').click();
  assert($('shortlist-open').hidden);
  await $('shortlist-open').click();
  assert(!$('shortlist').open);
});

test('shortlist stays unavailable in paired and downloaded Eagle views',async t=>{
  const {$}=await setup(t,true);
  $('edit-gallery').click();await $('select-all').click();
  assert($('shortlist-open').hidden);
  await $('shortlist-open').click();
  assert(!$('shortlist').open);
});

test('shortlist reads two cards at once in a 20k library, guards late responses and missing rows',async t=>{
  const {$}=await setup(t,true,true);
  const {createShortlist}=await import('../public/insights-ui.mjs');
  const items=Array.from({length:20000},(_,i)=>({id:'item'+i,name:'Sample '+i,ext:'png',size:i+1}));
  const local=createOfflineApi({items,folders:[],localLibrary:true});
  const ids=items.filter((_,i)=>i%200===0).map(x=>x.id);
  let mode='delay',resolve,chosen;
  const selection=()=>({ids,key:'local-v1'});
  const el=(tag,cls,text)=>{const n=document.createElement(tag);if(text)n.textContent=text;return n};
  const view=createShortlist({$,el,selection,inGroup:()=>true,replace:next=>{chosen=next},
    api:url=>mode==='delay'?new Promise(r=>{resolve=r}):mode==='missing'?{items:[]}:local(url)});
  view.update(100,true);
  const pending=$('shortlist-open').click();
  view.reset();
  mode='missing';await $('shortlist-open').click();
  resolve({items});await pending;
  assert.match($('shortlist-count').textContent,/Cannot review/);
  assert($('shortlist-controls').hidden);
  view.close();mode='ready';await $('shortlist-open').click();
  for(let i=0;i<198;i++){
    assert.equal($('shortlist').querySelectorAll('img').length,2);
    assert.match($('shortlist-right').textContent,new RegExp('Sample '+((i%99+1)*200)));
    $('shortlist-next').click();
  }
  $('shortlist-prev').click();$('shortlist-pick-right').click();$('shortlist-pick-left').click();
  $('shortlist-apply').click();
  assert.deepEqual(chosen,[ids[0],ids[99]]);
  view.update(101,true);
  assert($('shortlist-open').disabled);
});

test('coverage previews missing media and restores the offline filter without transfers',async t=>{
 const {$,open,ids,calls,update,dialog}=await setup(t);
 await update({offlineIndexReady:true,appBuild:923,androidApi:37});
 $('offline-only').click();await until(()=>ids().join()==='LOCAL');
 await open();
 const report=$('coverage-report');
 assert.match(report.value,/Build 923 · API 37/);
 assert.match(report.value,/Not downloaded: 1/);
 assert.doesNotMatch(report.value,/Sketchbook|Pines|Dunes|LOCAL|OTHER|https|example|Forest|demo/);
 const missing=$('coverage-groups').querySelector('[data-key="missing"]');
 assert.match(missing.getAttribute('aria-label'),/Not downloaded/);
 missing.click();
 await until(()=>ids().join()==='OTHER');
 assert.match($('heading').textContent,/Not downloaded · Snapshot/);
 assert($('review-collect').hidden);
 assert.equal(window.eagleMobileBack(),true);
 await until(()=>ids().join()==='LOCAL');
 assert.equal($('offline-only').getAttribute('aria-pressed'),'true');
 assert.equal(window.eagleMobileTakeAction(),null);
 await open();
 const stale=$('coverage-groups').querySelector('[data-key="missing"]');
 await update({syncing:true});
 stale.click();
 assert.equal(dialog.dataset.state,'stale');
 assert.equal(report.value,'');
 await $('insights-refresh').click();
 assert.equal($('coverage-groups').children.length,0);
 assert.match($('coverage-note').textContent,/sync/i);
 assert(!calls.some(c=>c.options?.method==='POST'||c.url.startsWith('/api/media/')));
});

test('offline report does not extrapolate live coverage or include library identifiers',async t=>{
 const {$,open,update}=await setup(t,true);
 await update({offlineIndexReady:true,appBuild:'private',androidApi:37});
 await open();
 assert.equal($('coverage-groups').children.length,0);
 assert.match($('coverage-report').value,/Downloaded subset/);
 assert.doesNotMatch($('coverage-report').value,/private|Sketchbook|Not downloaded|LOCAL|demo/);
 assert.match($('coverage-note').textContent,/live catalog/);
});

test('one local reference reaches Compare & pick and opens picks without changing the source selection',async t=>{
 const {$,ids,calls,update}=await setup(t,true,true,true);
 await update({offlineIndexReady:true});
 const original=globalThis.fetch,create=document.createElement,decoder=globalThis.createImageBitmap;
 globalThis.fetch=async(url,options)=>{
   if(!url.startsWith('/api/poster/'))return original(url,options);
   calls.push({url,options});
   return new Response(new Uint8Array([1]),{headers:{'X-WingShelf-Preview-Type':'image/png','X-WingShelf-Preview-Bytes':'1'}});
 };
 globalThis.createImageBitmap=async()=>({close(){}});
 t.after(()=>{if(decoder)globalThis.createImageBitmap=decoder;else delete globalThis.createImageBitmap});
 document.createElement=tag=>{
   const node=create(tag);
   const data=Uint8ClampedArray.from(Array.from({length:81},(_,i)=>[65+20*(i%9),15+5*(i%9),15,255]).flat());
   if(tag==='canvas')node.getContext=()=>({drawImage(){},getImageData:()=>({data})});
   return node;
 };
 $('edit-gallery').click();$('selection-more').click();
 $('gallery').querySelector('[data-item-id="LOCAL"]').querySelector('.tile-hit').click();
 const toggleOther=()=>$('gallery').querySelector('[data-item-id="OTHER"]').querySelector('.tile-hit').click();
 toggleOther();await reviewSelection($);
 assert($('shortlist-next').disabled);
 $('shortlist-cancel').click();toggleOther();
 assert.equal($('shortlist-open').textContent,'Find similar images');
 await $('shortlist-open').click();
 assert.deepEqual(calls.filter(x=>x.url.startsWith('/api/poster/')).map(x=>x.url),['/api/poster/LOCAL','/api/poster/OTHER','/api/poster/V']);
 assert($('reference-more').hidden);
 assert(!$('reference-review').hidden);
 await $('reference-review').click();
 assert.match($('shortlist-left').textContent,/Pines/);
 assert.match($('shortlist-right').textContent,/Dunes/);
 assert(!$('shortlist-next').disabled);
 $('shortlist-next').click();
 assert.match($('shortlist-right').textContent,/Hills/);
 $('shortlist-prev').click();
 $('shortlist-pick-right').click();$('shortlist-apply').click();
 await until(()=>ids().join()==='OTHER');
 assert($('review-collect').hidden);
 window.eagleMobileBack();
 await until(()=>ids().length===3);
 assert.equal($('selection-count').textContent,'1 selected');
 assert.equal($('gallery').querySelector('[data-item-id="LOCAL"]').querySelector('.tile-hit').getAttribute('aria-pressed'),'true');
 assert.equal(window.eagleMobileTakeAction(),null);
});

test('reference search aborts when Back or library switch interrupts a pending local poster',async t=>{
 const {$,update}=await setup(t,true,true);
 await update({offlineIndexReady:true});
 $('edit-gallery').click();$('gallery').querySelector('[data-item-id="LOCAL"]').querySelector('.tile-hit').click();
 const original=globalThis.fetch;
 let release,signal;
 globalThis.fetch=(url,options)=>{
   if(!url.startsWith('/api/poster/'))return original(url,options);
   signal=options.signal;
   return new Promise(resolve=>{release=()=>resolve(new Response(null,{status:404}))});
 };
 for(const switchLibrary of [false,true]){
   release=null;
   const pending=$('shortlist-open').click();
   await until(()=>release);
   if(switchLibrary)await update({libraryKey:'other'});
   else window.eagleMobileBack();
   assert(signal.aborted);
   release();await pending;
   assert(!$('shortlist').open);
   assert.equal($('shortlist-count').textContent,'');
   assert($('reference-review').hidden);
 }
});

test('gap selection drops hidden items after a metadata edit',async t=>{
 const {$,ids,snapshot}=await setup(t,true,true);
 const box=$('filter-missingDescription');
 box.checked=true;box.onchange();
 await until(()=>ids().length===2);
 $('edit-gallery').click();
 await $('select-all').click();
 assert.equal($('selection-count').textContent,'2 selected');
 snapshot.items.find(row=>row.id==='OTHER').annotation='Complete';
 window.eagleMobileOrganizationResult({kind:'bulk-metadata',ok:true});
 await until(()=>ids().length===1);
 assert.deepEqual(ids(),['V']);
 assert.equal($('selection-count').textContent,'0 selected');
 await $('select-all').click();
 assert.equal($('selection-count').textContent,'1 selected');
});

test('unconfirmed metadata filter cannot expose an older server’s full catalog',async t=>{
 const {$,ids}=await setup(t);
 const box=$('filter-missingSource');
 box.checked=true;box.onchange();
 await until(()=>$('status').textContent.includes('did not confirm'));
 assert.deepEqual(ids(),[]);
});

for(const [key,label,field] of [['source','Missing source link','missingSource'],['description','Missing description','missingDescription']]){
 test('save local Insights '+key+' rule from a temporary gallery',async t=>{
  const {$,open,ids}=await setup(t,true,true);
  await open();
  $('insights-suggestions').querySelector('[data-key="'+key+'"]').click();
  await until(()=>ids().join()==='OTHER,V'&&!$('review-feed').disabled);
  $('review-collect').click();
  $('saved-add').click();
  const save=window.eagleMobileTakeAction();
  assert.equal(save.kind,'searches-save');
  assert.equal(save.searches[0].name,label);
  assert(save.searches[0].filter[field]);
 });
}

test('PC image review excludes mixed image and GIF selections',async t=>{
 const {$,snapshot,update,calls}=await setup(t);
 await update({localAI:true,aiReview:true});
 $('edit-gallery').click();await $('select-all').click();
 assert($('ai-review').hidden);
 assert.equal(window.eagleMobileTakeAction(),null);
 assert(!calls.some(c=>c.url.includes('local-ai')));
});

test('PC image review forwards only scoped IDs on explicit action and rejects stale taps',async t=>{
 const {$,update,calls}=await setup(t,false,false,false,true);
 await update({localAI:true,aiReview:true});
 $('edit-gallery').click();await $('select-all').click();
 const review=$('ai-review');
 assert(!review.hidden);
 assert.equal(window.eagleMobileTakeAction(),null);
 review.click();
 assert.deepEqual(window.eagleMobileTakeAction(),{kind:'ai-review',ids:['LOCAL','OTHER'],libraryKey:'demo'});
 const stale=review.onclick;
 await update({online:false});
 assert(review.hidden);
 stale({preventDefault(){}});
 assert.equal(window.eagleMobileTakeAction(),null);
 assert(!calls.some(c=>c.url.includes('local-ai')));
});

test('website rule saves only the normalized host without navigating',async t=>{
 const {$,open,ids,calls}=await setup(t,true,true);
 await open();
 $('insights-sources').querySelector('button').click();
 await until(()=>ids().join()==='LOCAL'&&!$('review-feed').disabled);
 assert(!$('review-collect').hidden);
 $('review-collect').click();$('saved-add').click();
 const save=window.eagleMobileTakeAction();
 assert.equal(save.searches[0].filter.field,'website');
 assert.equal(save.searches[0].filter.q,'example.test');
 assert(!JSON.stringify(save).includes('/forest'));
 assert(!calls.some(c=>String(c.url).includes('example.test')));
});

test('unconfirmed search field blocks results on an older Connect server',async t=>{
 const {$,ids}=await setup(t);
 const field=$('filter-field');field.value='title';field.onchange();
 $('search').value='Pines';$('search').oninput();
 await until(()=>$('status').textContent.includes('did not confirm the search field'));
 assert.deepEqual(ids(),[]);
});

test('scoped text follows typing, switching fields and clearing in a local gallery',async t=>{
 const {$,ids}=await setup(t,true,true);
 const field=$('filter-field');field.value='title';field.onchange();
 $('search').value='Green';$('search').oninput();
 await until(()=>$('status').textContent==='No matching media found.');
 field.value='description';field.onchange();
 await until(()=>ids().join()==='LOCAL');
 $('search-clear').click();
 await until(()=>ids().length===3);
 assert.equal(field.value,'description');
});

test('tag picker pages, narrows the list without changing the filter and recovers after no results',async t=>{
 const {$,ids}=await setup(t,true,true,false,false,Array.from({length:120},(_,i)=>'A'+i));
 $('filter-open').click();
 await until(()=>$('filter-tags').children.length===40);
 $('tag-next').click();
 assert.match($('tag-summary').textContent,/41–80/);
 $('tag-prev').click();
 assert.match($('tag-summary').textContent,/1–40/);
 const group=$('tag-scope');
 group.value='demo';group.onchange();
 assert.equal($('filter-tags').children.length,1);
 assert.equal(ids().length,3);
 $('filter-tags').children[0].click();
 await until(()=>ids().length===1);
 const input=$('filter-tag-search');
 input.value='missing';input.oninput();
 assert.match($('tag-summary').textContent,/No matching/);
 input.value='';input.oninput();
 assert.equal($('selected-search-tags').children.length,1);
 $('selected-search-tags').children[0].click();
 await until(()=>ids().length===3);
});

test('tag limit leaves removal available and the other mode independent',async t=>{
 const {$}=await setup(t,true,true,false,false,Array.from({length:41},(_,i)=>'A'+i));
 $('filter-open').click();
 await until(()=>$('filter-tags').children.length===40);
 for(let i=0;i<40;i++)$('filter-tags').children[i].click();
 assert.match($('tag-summary').textContent,/40 max/);
 $('tag-next').click();
 assert.equal($('filter-tags').children[0].disabled,true);
 const mode=$('filter-tag-mode');
 mode.value='exclude';mode.onchange();
 assert.equal($('filter-tags').children[0].disabled,false);
 mode.value='include';mode.onchange();
 $('selected-search-tags').children[0].click();
 assert.equal($('filter-tags').children[0].disabled,false);
 await delay(150);
});

test('organization and health share scope but expose different actions',async t=>{
 const {$,open}=await setup(t,true,true);
 await open();
 assert.equal($('insights-review').hidden,true);
 assert.equal($('insights-overview').hidden,false);
 $('insights-close').click();
 $('open-sidebar').click();
 await $('open-organization').click();
 assert.equal($('insights-title').textContent,'Media Organization');
 assert.equal($('insights-review').hidden,false);
 assert.equal($('insights-overview').hidden,true);
 assert.equal($('insights-device').hidden,true);
});

for(const field of ['annotation','url'])test('Fill only missing '+field+' after explicit review',async t=>{
 const {$}=await setup(t,true,true);
 $('edit-gallery').click();await $('select-all').click();$('bulk-metadata-open').click();
 $('bulk-choose-'+field).click();
 const input=$('bulk-'+field),value=field==='annotation'?'Field note':'https://example.test/new';
 assert.equal($('bulk-text-mode').value,'fill');
 assert($('bulk-metadata-apply').hidden);
 input.value=value;input.oninput();
 await until(()=>$('bulk-metadata-review').textContent.includes('2 of 3'));
 assert.match($('bulk-metadata-review').textContent,/Keep · Pines/);
 assert.equal(window.eagleMobileTakeAction(),null);
 input.value='unreviewed';$('bulk-metadata-apply').click();
 assert.equal(window.eagleMobileTakeAction(),null);
 $('bulk-text-mode').value='replace';input.value=value;$('bulk-text-mode').onchange();
 assert.match($('bulk-metadata-review').textContent,/3 of 3/);
 $('bulk-text-mode').value='fill';$('bulk-text-mode').onchange();$('bulk-metadata-apply').click();
 assert.deepEqual(window.eagleMobileTakeAction(),{kind:'bulk-metadata',field,value,mode:'fill',ids:['OTHER','V'],version:'snapshot-01.json',libraryKey:'demo'});
});

test('Text batch has a hard selection bound, skips repeated final notes and rejects partial input',async()=>{
 const {planTextBatch:plan}=await import('../public/workbench.mjs');
 const rows=Array.from({length:100},(_,i)=>({id:String(i),name:'Plate '+i,annotation:i%2?'':'Origin\nNote',url:''}));
 const before=JSON.stringify(rows);
 assert.equal(plan(rows,'annotation','append','Note').action.ids.length,50);
 assert.equal(plan(rows,'url','fill','https://example.test/').action.ids.length,100);
 assert.equal(plan([{...rows[0],annotation:' '}],'annotation','fill','new').action.ids.length,0);
 assert.throws(()=>plan([...rows,rows[0]],'annotation','fill','x'));
 assert.throws(()=>plan([{}],'annotation','fill','x'));
 assert.throws(()=>plan(rows,'annotation','append','x'.repeat(65536)));
 assert.throws(()=>plan(rows,'url','append','https://example.test/'));
 assert.throws(()=>plan(rows,'url','fill','file:///bad'));
 assert.equal(JSON.stringify(rows),before);
});

test('all six edit actions are visible before choosing, with one active editor and no edits',async t=>{
 const {$}=await setup(t,true,true);
 $('edit-gallery').click();await $('select-all').click();$('bulk-metadata-open').click();
 const buttons=$('bulk-fields').querySelectorAll('button');
 assert.equal(buttons.length,6);
 for(const field of ['name','tags','annotation','url','folders','rating']){
   const button=$('bulk-choose-'+field);
   assert(!button.hidden);
   button.click();
   assert.equal(button.getAttribute('aria-pressed'),'true');
   assert.equal(buttons.filter(el=>el.getAttribute('aria-pressed')==='true').length,1);
   assert(!$(button.getAttribute('aria-controls')).hidden);
   assert.equal(window.eagleMobileTakeAction(),null);
 }
 $('bulk-metadata-close').click();
 assert.equal(window.eagleMobileTakeAction(),null);
});

for(const field of ['annotation','url'])test('Clear only reviewed nonempty '+field+' with explicit confirmation',async t=>{
 const {$}=await setup(t,true,true);
 $('edit-gallery').click();await $('select-all').click();$('bulk-metadata-open').click();
 $('bulk-choose-'+field).click();
 $('bulk-text-mode').value='clear';$('bulk-text-mode').onchange();
 await until(()=>$('bulk-metadata-review').textContent.includes('Clear · Pines'));
 assert.match($('bulk-metadata-review').textContent,/1 of 3/);
 assert($('bulk-metadata-apply').hidden);
 $('bulk-metadata-apply').click();
 assert.equal(window.eagleMobileTakeAction(),null);
 $('bulk-confirm').checked=true;$('bulk-confirm').onchange();
 assert(!$('bulk-metadata-apply').hidden);
 $('bulk-choose-rating').click();
 $('bulk-choose-'+field).click();
 assert.equal($('bulk-text-mode').value,'fill');
 $('bulk-text-mode').value='clear';$('bulk-text-mode').onchange();
 assert(!$('bulk-confirm').checked);
 $('bulk-confirm').checked=true;$('bulk-confirm').onchange();
 $('bulk-metadata-apply').click();
 const action=window.eagleMobileTakeAction();
 assert.equal(action.mode,'clear');assert.equal(action.value,'');assert.equal(action.field,field);
 assert.deepEqual(action.ids,['LOCAL']);
});

for (const [mode, offline, local] of [['device',true,true],['Eagle download',true,false],['Eagle live',false,false]]) {
  test('manual labels via gallery and organization · '+mode, async t=>{
    const {$,update,calls}=await setup(t,offline,local);
    await update({localTrashReady:true,offlineIndexReady:true,metadataVersion:'snapshot-42.json'});
    $('open-sidebar').click();
    await $('open-organization').click();
    assert.equal($('people-library').hidden,!offline);
    if(offline){
      $('people-library').click();
      assert.deepEqual(window.eagleMobileTakeAction(),{kind:'people',libraryKey:'demo',metadataVersion:'snapshot-42.json',ids:[]});
      assert.equal(window.wingShelfPeople('other',['LOCAL']),false);
      assert.equal(window.wingShelfPeople('demo',['unknown']),false);
      assert.equal(window.wingShelfPeople('demo',['LOCAL']),true);
      await until(()=>$('gallery').children.length===1&&!$('return-gallery').hidden);
    }else window.eagleMobileBack();
    await until(()=>$('gallery').children.some(tile=>tile.dataset.itemId==='LOCAL'));
    $('gallery').children.find(tile=>tile.dataset.itemId==='LOCAL').querySelector('.tile-hit').click();
    await until(()=>$('detail').open);
    assert.equal($('people-item').hidden,!offline);
    if(offline){
      $('people-item').click();
      assert.deepEqual(window.eagleMobileTakeAction(),{kind:'people',libraryKey:'demo',metadataVersion:'snapshot-42.json',ids:['LOCAL']});
    }
    assert(!calls.some(c=>c.options?.method==='POST'&&c.url.includes('metadata')));
  });
}

test('single and batch manual selections carry only the reviewed snapshot and exact IDs',async t=>{
  const {$,update}=await setup(t,true,true);
  await update({localTrashReady:true,offlineIndexReady:true,metadataVersion:'snapshot-01.json'});
  $('edit-gallery').click();
  $('gallery').children[0].querySelector('.tile-hit').click();
  await until(()=>!$('people-selection').hidden);
  $('people-selection').click();
  const single=window.eagleMobileTakeAction();
  assert.equal(single.kind,'people');
  assert.deepEqual(single.ids,[$('gallery').children[0].dataset.itemId]);
  assert.equal(single.metadataVersion,'snapshot-01.json');
  await $('select-all').click();
  $('people-selection').click();
  const batch=window.eagleMobileTakeAction();
  assert.equal(batch.kind,'people-batch');
  assert.equal(batch.ids.length,3);
  const stale=$('people-selection').onclick;
  await update({metadataVersion:'snapshot-02.json'});
  let prevented=false;
  stale({preventDefault(){prevented=true;}});
  assert(prevented);
  assert.equal(window.eagleMobileTakeAction(),null);
  await update({syncing:true});
  assert($('people-selection').hidden);
});

test('the last action shortcut and saved rating are independently removable',async t=>{
  const {$}=await setup(t,true,true);
  $('edit-gallery').click();
  await $('select-all').click();
  $('bulk-metadata-open').click();
  $('bulk-choose-rating').click();
  $('bulk-rating').value='5';
  $('bulk-metadata-apply').click();
  assert.equal(window.eagleMobileTakeAction().value,5);
  window.eagleMobileOrganizationResult({kind:'bulk-metadata',ok:true});
  await until(()=>!$('bulk-repeat').hidden&&!$('select-all').disabled);
  $('bulk-repeat').click();
  assert.match($('quick-list').textContent,/Last action shortcut/);
  $('quick-save').click();
  $('quick-list').querySelector('[aria-label="Clear last action shortcut Rate 5 / 5…"]').click();
  assert($('bulk-repeat').hidden);
  assert.match($('quick-list').textContent,/Rating · 5/);
  $('quick-list').querySelector('[aria-label="Remove Rating · 5"]').click();
  assert.equal($('quick-list').textContent,'');
  assert.equal(window.eagleMobileTakeAction(),null);
});

test('review a local folder removal, cancel, then request a snapshot-bound undo',async t=>{
  const {$,update}=await setup(t,true,true);
  $('folder-manager-open').click();
  await until(()=>!$('folder-create-root').disabled);
  $('folder-manager-list').querySelector('[aria-label="Edit Alpine"]').click();
  assert(!$('folder-remove').hidden);
  $('folder-remove').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'folder-remove',id:'B',libraryKey:'demo',version:'snapshot-01.json'});
  window.eagleMobileOrganizationResult({kind:'folder-remove',ok:false,error:'Cancelled.'});
  assert.equal($('folder-edit-feedback').textContent,'Cancelled.');
  $('folder-edit-close').click();
  await update({folderUndo:'Alpine',metadataVersion:'snapshot-02.json'});
  $('folder-manager-status').querySelector('a').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'folder-undo',libraryKey:'demo',version:'snapshot-02.json'});
});
