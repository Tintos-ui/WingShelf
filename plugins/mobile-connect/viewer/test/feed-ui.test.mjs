import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {settingsKey} from '../public/preferences.mjs';

const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
const rankKey='eagle-mobile-viewer.custom-order.v1:demo';
let sequence=0;
async function until(check,label){
  for(let n=0;n<200;n++){
    if(check())return;
    await delay(15);
  }
  assert.fail('Timed out waiting for '+label);
}
async function fixture(t,{offline=false,custom=false,extra=0,standalone=false}={}){
  const media=[
    ['COAST','Shore','jpg','SEA'],['CLIP','Blue hour','mp4','SEA'],
    ['MOTION','Blue waves','gif','SEA'],['PINE','Blue spruce','jpg','LAND']
  ];
  for(let i=0;i<extra;i++)media.push(['P'+i,'Pine '+i,'jpg','LAND']);
  const snapshot={
    folders:[{id:'SEA',name:'Ocean'},{id:'LAND',name:'Forest'}],
    items:media.map(([id,name,ext,folder],i)=>({id,name,ext,folders:[folder],tags:[],width:360,height:640,
      size:1000,annotation:'',url:'',rating:0,importedAt:1000-i}))
  };
  const state={ready:true,online:!offline,libraryKey:'demo',libraryName:'Demo',folders:{},
    ids:offline?snapshot.items.map(x=>x.id):['COAST','MOTION'],edits:{},editRevision:1};
  if(standalone){
    state.standalone=state.offlineIndexReady=state.localTrashReady=snapshot.localLibrary=true;state.trashHidden=[];
    state.metadataVersion='fixture-1';
  }
  const prefs={sort:custom?'custom':'import-desc',videoAutoplay:false,videoLoop:true,videoMuted:true,
    videoRate:1.5,gifDetail:false,gifGallery:true,fit:'cover',keepAwake:true};
  const storage=new Map([[settingsKey,JSON.stringify(prefs)],[rankKey,JSON.stringify(['PINE','MOTION','COAST','CLIP'])]]);
  const api=createOfflineApi(snapshot),calls=[],wake=[],hooks={};
  const document=createDom(html),byId=new Map(document.querySelectorAll('[id]').map(node=>[node.id,node]));
  const lookup=document.getElementById;
  document.getElementById=id=>byId.get(id)||lookup(id);
  const $=document.getElementById,dialog=$('feed-dialog'),stream=$('feed-stream');
  const globals={
    document,location:new URL(offline?'https://offline-'+'a'.repeat(24)+'.eagle.invalid/?native=1':'http://192.0.2.1:41732/?native=1'),
    window:{localStorage:{getItem:key=>storage.get(key),setItem:(key,value)=>storage.set(key,value)},
      innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollY:0,scrollTo(x,y){this.scrollY=y},scrollBy(){},
      requestAnimationFrame:cb=>setTimeout(cb,5),cancelAnimationFrame:clearTimeout,eagleMobileNativeWake:on=>wake.push(on)},
    matchMedia:()=>({matches:false,addEventListener(){}}),requestAnimationFrame:cb=>setTimeout(cb,0),
    async fetch(url,options){
      calls.push({url,options});
      if(url==='/__eagle_mobile/status'){if(options?.signal)await hooks.status?.(options);return Response.json(state)}
      if(url==='/__eagle_mobile/organization')return Response.json({searches:state.searches});
      if(url==='/api/offline/snapshot')return Response.json(snapshot);
      if(url.startsWith('/api/item-ids?'))await hooks.ids?.(options);
      if(url.startsWith('/api/items-by-id?'))await hooks.rows?.(options);
      return Response.json(api(url,options));
    }
  };
  const original=new Map();
  for(const [k,v] of Object.entries(globals)){original.set(k,globalThis[k]);globalThis[k]=v}
  t.after(async()=>{
    if(dialog.open)$('feed-close').click();
    await delay(20);
    for(const [k,v] of original)if(v===undefined)delete globalThis[k];else globalThis[k]=v;
  });
  const ids=()=>$('gallery').children.map(n=>n.dataset.itemId);
  const open=()=>{
    $('gallery-menu-open').click();
    assert($('gallery-dialog').open);
    assert(!$('feed-open').disabled);
    return $('feed-open').click();
  };
  await import('../public/app.js?feed-ui='+ ++sequence);
  await until(()=>ids().length===Math.min(60,snapshot.items.length),'initial gallery');
  assert(!dialog.open);
  return {$,dialog,stream,ids,open,calls,wake,hooks,state,storage};
}

test('the feed inherits custom rank, folder, search, temporary selection and shuffle without changing the gallery',async t=>{
  const {$,dialog,ids,open,storage}=await fixture(t,{custom:true});
  const stored=storage.get(rankKey);
  assert.deepEqual(ids(),['PINE','MOTION','COAST','CLIP']);
  $('folders').querySelector('.folder').click();
  await until(()=>ids().length===3,'folder');
  assert.deepEqual(ids(),['MOTION','COAST','CLIP']);
  $('search').value='Blue';$('search').oninput();
  await until(()=>ids().length===2,'filtered custom order');
  assert.deepEqual(ids(),['MOTION','CLIP']);
  const gif=$('gallery').querySelector('[data-item-id="MOTION"]').querySelector('img');
  const source=gif.src;
  assert(source.endsWith('/thumb/MOTION'));
  window.scrollY=127;
  await open();
  assert.equal(dialog.dataset.active,'MOTION');
  assert.equal(gif.src,'','animated thumbnail released under modal');
  assert.equal($('feed-position').textContent,'1 / 2');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'CLIP');
  window.scrollY=0;
  assert.equal(window.eagleMobileBack(),true);
  assert(!dialog.open);
  assert.equal(window.scrollY,127);
  assert.equal($('search').value,'Blue');
  assert.equal(gif.src,source);
  await $('shuffle-gallery').click();
  await until(()=>$('shuffle-gallery').getAttribute('aria-pressed')==='true'&&!$('feed-open').disabled,'shuffled gallery');
  const shuffled=ids();
  await open();
  assert.equal(dialog.dataset.active,shuffled[0]);
  await $('feed-shuffle').click();
  assert.equal(dialog.dataset.active,shuffled[1]);
  $('feed-close').click();
  assert.deepEqual(ids(),shuffled);
  assert.equal($('shuffle-gallery').getAttribute('aria-pressed'),'true');
  assert.equal(storage.get(rankKey),stored);
  $('edit-gallery').click();
  $('gallery').children[1].querySelector('.tile-hit').click();
  $('open-selection').click();
  await until(()=>ids().length===1&&!$('feed-open').disabled,'temporary gallery');
  await open();
  assert.equal(dialog.dataset.active,shuffled[1]);
  assert($('feed-auto').disabled&&$('feed-next').disabled);
  assert(window.eagleMobileBack());
  assert(!$('return-gallery').hidden);
  assert(window.eagleMobileBack());
  assert.deepEqual(ids(),shuffled);
  assert.match($('selection-count').textContent,/1 selected/);
});

test('native and document visibility release playback and timing while Fit, GIF and video settings remain effective offline',async t=>{
  const {$,dialog,stream,open,calls,wake}=await fixture(t,{offline:true});
  await open();
  assert.equal(dialog.dataset.fit,'cover');
  assert.equal(dialog.dataset.auto,'false');
  $('feed-fit').click();
  assert.equal(dialog.dataset.fit,'contain');
  $('feed-snap').click();
  assert.equal(dialog.dataset.snap,'true');
  assert.equal(wake.at(-1),true);
  await $('feed-next').click();
  const clip=stream.querySelector('video');
  assert.equal(clip.src,'/api/media/CLIP');
  assert(!clip.autoplay&&clip.controls&&clip.muted&&clip.loop);
  assert.equal(clip.playbackRate,1.5);
  await clip.play();
  $('feed-auto').click();
  assert.equal(dialog.dataset.auto,'true');
  window.eagleMobilePlaybackActive(false);
  assert.equal(wake.at(-1),false);
  assert(clip.paused);
  assert.equal(clip.src,'');
  assert.equal(dialog.dataset.auto,'false');
  assert.equal(stream.querySelectorAll('.feed-item').length,0);
  window.eagleMobilePlaybackActive(true);
  await until(()=>stream.querySelector('video'),'video after resume');
  assert.equal(dialog.dataset.active,'CLIP');
  assert.equal(dialog.dataset.auto,'false');
  assert.notEqual(clip,stream.querySelector('video'));
  await $('feed-next').click();
  assert.equal(stream.querySelector('.feed-gif-toggle').textContent,'Play GIF');
  document.hidden=true;document.dispatch('visibilitychange');
  assert.equal(stream.querySelectorAll('img').length,0);
  document.hidden=false;document.dispatch('visibilitychange');
  await until(()=>stream.querySelector('.feed-gif-toggle'),'GIF resume');
  assert(window.eagleMobileBack());
  assert.equal(stream.children.length,0);
  assert.equal(wake.at(-1),false);
  assert(!calls.some(c=>c.url.startsWith('/api/items-by-id')||c.url.startsWith('/api/item-ids')));
});

test('the feed includes unloaded pages and leaving the scope aborts pending metadata',async t=>{
  const {$,open,hooks,dialog,stream,calls,state,ids}=await fixture(t,{extra:65});
  const original=ids();
  const pending=Promise.withResolvers();
  let signal;
  hooks.rows=options=>{signal=options.signal;return pending.promise};
  const launch=open();
  await until(()=>signal,'first metadata request');
  assert.equal($('feed-position').textContent,'1 / 69');
  assert(calls.filter(c=>c.url.startsWith('/api/items-by-id')).every(c=>
    new URL(c.url,location.href).searchParams.get('ids').split(',').length<=5));
  state.libraryKey='other';
  await window.eagleMobileRefreshStatus();
  assert(signal.aborted);
  assert(!dialog.open);
  pending.resolve();
  await launch;
  assert.equal(stream.children.length,0);
  assert.deepEqual(ids(),original);
  assert(!document.body.classList.contains('feed-open'));
});

test('Back cancels launch while the filtered ID request is pending',async t=>{
  const {open,hooks,dialog}=await fixture(t);
  const pending=Promise.withResolvers();
  let signal;
  hooks.ids=options=>{signal=options.signal;return pending.promise};
  const launch=open();
  await until(()=>signal,'ID request');
  assert(window.eagleMobileBack());
  assert(signal.aborted);
  pending.resolve();await launch;
  assert(!dialog.open);
  hooks.ids=null;
  await open();
  assert(dialog.open);
});

test('continue feed resumes by ID, honors the current filter and restores native focus on Back',async t=>{
  const {$,open,dialog}=await fixture(t,{offline:true});
  const focus=[];
  window.eagleMobileNativeFocus=on=>focus.push(on);
  $('gallery-menu-open').click();
  assert($('feed-resume').hidden);
  $('gallery-menu-close').click();
  await open();
  assert.match($('feed-resume-help').textContent,/Continue feed/);
  await until(()=>focus.at(-1)===true,'native focus');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert(window.eagleMobileBack());
  await until(()=>focus.at(-1)===false,'toolbar restored');
  $('gallery-menu-open').click();
  assert(!$('feed-resume').hidden);
  await $('feed-resume').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert(window.eagleMobileBack());
  $('search').value='spruce';$('search').oninput();
  await until(()=>$('gallery').children.length===1,'filter excludes last item');
  $('gallery-menu-open').click();
  await $('feed-resume').click();
  assert(!dialog.open);
  assert.match($('status').textContent,/outside this view/);
  await open();assert.equal(dialog.dataset.active,'PINE');
  assert(window.eagleMobileBack());
});

test('Saved searches → Feed reapplies the current library folder and type',async t=>{
  const {$,state,dialog,ids}=await fixture(t,{offline:true});
  state.searches=[{id:'sea',name:'Sea',filter:{folder:'SEA',type:'video'}}];
  $('saved-open').click();
  await until(()=>$('saved-list').querySelector('.saved-row'),'saved profile');
  $('saved-close').click();$('saved-open').click();await delay(20);
  await $('saved-list').querySelector('.saved-feed').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert.equal($('feed-position').textContent,'1 / 1');
  assert(window.eagleMobileBack());
  assert.deepEqual(ids(),['CLIP']);
});

test('Saved feed resumes independently of other profiles and never opens a filtered-out bookmark',async t=>{
 const {$,state,dialog,storage}=await fixture(t,{offline:true});
 state.searches=[{id:'sea',name:'Ocean views',filter:{folder:'SEA'}},{id:'land',name:'Pines',filter:{folder:'LAND'}}];
 const rows=()=>$('saved-list').querySelectorAll('.saved-row');
 async function show(){
   $('saved-open').click();
   await until(()=>rows().length===2,'profiles');
   await delay(25);
 }
 await show();
 await rows()[0].querySelector('.saved-feed').click();
 assert.match($('feed-resume-help').textContent,/Saved search/);
 await $('feed-next').click();
 assert.equal(dialog.dataset.active,'CLIP');
 assert(window.eagleMobileBack());
 await show();
 assert(rows()[0].querySelector('.saved-resume'));
 assert(!rows()[1].querySelector('.saved-resume'));
 await rows()[1].querySelector('.saved-feed').click();
 assert.equal(dialog.dataset.active,'PINE');
 assert(window.eagleMobileBack());
 await show();
 await rows()[0].querySelector('.saved-resume').click();
 assert.equal(dialog.dataset.active,'CLIP');
 assert.equal($('feed-position').textContent,'2 / 3');
 assert.equal(dialog.dataset.auto,'false');
 assert(window.eagleMobileBack());
 assert(!JSON.stringify([...storage]).includes('Ocean views'));
 state.searches[0].filter.type='image';
 await show();
 await rows()[0].querySelector('.saved-resume').click();
 assert(!dialog.open);
 assert.match($('status').textContent,/outside/);
 await show();
 await rows()[0].querySelector('.saved-feed').click();
 assert.equal(dialog.dataset.active,'COAST');
 assert(window.eagleMobileBack());
});

test('Saved feed positions are bounded, scoped, removable and tolerate unavailable storage',async()=>{
 const {profilePositions}=await import('../public/media-feed.mjs');
 const data=new Map(),store={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
 const a=profilePositions(store,'one');
 for(let i=0;i<55;i++)a.remember('search-'+i,'item-'+i);
 assert.equal(a.get('search-0'),null);
 assert.equal(a.get('search-54'),'item-54');
 assert.equal(profilePositions(store,'two').get('search-54'),null);
 assert.equal(profilePositions(store,null).get('search-54'),null);
 a.remember('search-54','https://example.test/');
 assert.equal(a.get('search-54'),'item-54');
 a.retain(['search-54']);assert.equal(a.get('search-53'),null);
 a.forget('search-54');assert.equal(a.get('search-54'),null);
 const key=[...data.keys()][0];data.set(key,'invalid');
 assert.equal(a.get('search-54'),null);
 assert.equal(profilePositions(null,'one').get('search-54'),null);
});

test('Renaming preserves a profile position and forgetting it leaves gallery Continue intact',async t=>{
 const {$,state,dialog}=await fixture(t,{offline:true});
 state.searches=[{id:'sea',name:'Ocean',filter:{folder:'SEA'}}];
 const row=()=>$('saved-list').querySelector('.saved-row');
 $('saved-open').click();
 await until(row,'initial search');
 await row().querySelector('.saved-feed').click();
 await $('feed-next').click();
 assert(window.eagleMobileBack());
 state.searches[0].name='Coastline';
 $('saved-open').click();
 await until(()=>row()?.querySelector('.org-row-name').textContent==='Coastline','renamed profile');
 assert(row().querySelector('.saved-resume'));
 const buttons=node=>Array.from(node.querySelectorAll('button'));
 buttons(row()).find(b=>b.textContent==='Edit').click();
 buttons($('saved-list')).find(b=>b.textContent==='Forget feed position').click();
 $('saved-close').click();$('saved-open').click();
 assert(!row().querySelector('.saved-resume'));
 $('saved-close').click();$('gallery-menu-open').click();
 await $('feed-resume').click();assert.equal(dialog.dataset.active,'CLIP');
});

test('selected feed follows the gallery across pages without changing Continue or the selection',async t=>{
  const {$,dialog,storage,calls,ids}=await fixture(t,{extra:65});
  const key='eagle-mobile-viewer.feed.v1:last:demo';
  storage.set(key,'PINE');
  $('edit-gallery').click();
  assert($('feed-selection').disabled);
  await $('select-all').click();
  assert.equal(ids().length,60);
  await $('feed-selection').click();
  assert.equal($('feed-position').textContent,'1 / 69');
  assert(window.eagleMobileBack());
  $('deselect-all').click();
  const pick=i=>$('gallery').children[i].querySelector('.tile-hit').click();
  pick(2);pick(0);pick(1);
  window.scrollY=650;
  const offset=calls.length;
  await $('feed-selection').click();
  assert.equal($('feed-position').textContent,'1 / 3');
  assert.equal(dialog.dataset.active,'COAST');
  const queried=calls.slice(offset).filter(c=>c.url.startsWith('/api/items-by-id')).flatMap(c=>new URL(c.url,location.href).searchParams.get('ids').split(','));
  assert.deepEqual(new Set(queried),new Set(['COAST','CLIP','MOTION']));
  $('feed-interval').onchange({target:{value:'3'}});
  $('feed-auto').click();
  for(const id of ['CLIP','MOTION']){
    for(let n=0;n<100&&dialog.dataset.active!==id;n++)await delay(45);
    assert.equal(dialog.dataset.active,id);
  }
  assert.equal(dialog.dataset.auto,'false');
  window.scrollY=0;
  assert(window.eagleMobileBack());
  assert.equal(window.scrollY,650);
  assert.equal($('selection-count').textContent,'3 selected');
  assert.equal(storage.get(key),'PINE');
  assert(!$('open-selection').disabled);
});

test('selected feed cancels pending launch on Back and library switch',async t=>{
  const {$,hooks,dialog,state}=await fixture(t);
  $('edit-gallery').click();
  $('gallery').children[2].querySelector('.tile-hit').click();
  for(const action of ['back','switch']){
    const pending=Promise.withResolvers();
    let signal;
    hooks.ids=options=>{signal=options.signal;return pending.promise};
    const launch=$('feed-selection').click();
    await until(()=>signal,'selection IDs');
    if(action==='back')assert(window.eagleMobileBack());
    else{state.libraryKey='other';await window.eagleMobileRefreshStatus()}
    assert(signal.aborted);
    pending.resolve();await launch;
    assert(!dialog.open);
  }
});

test('offline selected feed retains saved positions and closes on library change',async t=>{
  const {$,dialog,state,storage}=await fixture(t,{offline:true,custom:true});
  const bookmark='eagle-mobile-viewer.feed.v1:last:demo';
  storage.set(bookmark,'PINE');
  const positions='eagle-mobile-viewer.feed.v1:profiles:demo';
  storage.set(positions,JSON.stringify([['study','COAST']]));
  const before=[storage.get(bookmark),storage.get(positions)];
  $('edit-gallery').click();
  for(const n of [3,1])$('gallery').children[n].querySelector('.tile-hit').click();
  await $('feed-selection').click();
  assert.equal(dialog.dataset.active,'MOTION');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert.match($('feed-resume-help').textContent,/One-time selection/);
  state.libraryKey='elsewhere';
  await window.eagleMobileRefreshStatus();
  assert(!dialog.open);
  assert.deepEqual([storage.get(bookmark),storage.get(positions)],before);
  assert(!storage.has('eagle-mobile-viewer.feed.v1:last:elsewhere'));
});

async function temporary($,picks){
  $('edit-gallery').click();
  if(picks)for(const i of picks)$('gallery').children[i].querySelector('.tile-hit').click();
  else await $('select-all').click();
  await $('open-selection').click();
  assert(!$('return-gallery').hidden);
}
function fixedMenu($){
  $('gallery-menu-open').click();
  assert(!$('fixed-open').hidden);
  $('fixed-open').click();
  assert(!$('fixed-panel').hidden);
  return $('fixed-list').querySelectorAll('.fixed-row');
}
function saveFixed($,name){
  $('fixed-name').value=name;
  $('fixed-save').click();
  return $('fixed-list').querySelector('.fixed-row');
}

test('a named feed preserves reordered local IDs, resumes independently, and Back restores both galleries',async t=>{
  const {$,storage,dialog,ids,calls}=await fixture(t,{offline:true,standalone:true});
  const key='eagle-mobile-viewer.feed.v1:last:demo',profiles='eagle-mobile-viewer.feed.v1:profiles:demo';
  storage.set(key,'PINE');storage.set(profiles,'[["travel","CLIP"]]');
  const before=[storage.get(key),storage.get(profiles),storage.get(rankKey)];
  await temporary($,[2,0,1]);
  $('edit-gallery').click();
  $('gallery').children[1].querySelector('.tile-hit').click();
  await $('move-up').click();
  $('selection-done').click();
  assert.deepEqual(ids(),['CLIP','COAST','MOTION']);
  window.scrollY=112;
  assert.equal(fixedMenu($).length,0);
  const row=saveFixed($,'Weekend');
  assert.match(row.textContent,/Weekend/);
  assert.equal(row.querySelector('.fixed-resume'),null);
  await row.querySelector('.fixed-start').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert.match($('feed-resume-help').textContent,/Saved feed/);
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'COAST');
  assert(window.eagleMobileBack());
  assert.equal(window.scrollY,112);
  assert.deepEqual(ids(),['CLIP','COAST','MOTION']);
  assert(window.eagleMobileBack());
  await until(()=>$('selection-count').textContent==='3 selected','selection restored');
  $('selection-done').click();
  $('search').value='spruce';$('search').oninput();
  await until(()=>ids().length===1,'different filter');
  const [saved]=fixedMenu($);
  assert($('fixed-editor').hidden);
  const offset=calls.length;
  await saved.querySelector('.fixed-resume').click();
  assert.equal(dialog.dataset.active,'COAST');
  assert.equal($('feed-position').textContent,'2 / 3');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'MOTION');
  assert($('feed-next').disabled);
  assert(window.eagleMobileBack());
  assert.deepEqual(ids(),['PINE']);
  assert.equal($('search').value,'spruce');
  assert.deepEqual([storage.get(key),storage.get(profiles),storage.get(rankKey)],before);
  assert(calls.slice(offset).every(({url})=>!url.includes('PINE')));
});

test('fixed feed saves the whole visible order beyond the loaded page',async t=>{
  const {$,ids,dialog}=await fixture(t,{offline:true,standalone:true,extra:64});
  await temporary($);
  assert.equal(ids().length,60);
  fixedMenu($);
  assert.match($('fixed-scope').textContent,/68 items/);
  const row=saveFixed($,'All picks');
  await row.querySelector('.fixed-start').click();
  assert.equal($('feed-position').textContent,'1 / 68');
  assert.equal(dialog.dataset.active,'COAST');
  assert(window.eagleMobileBack());
  fixedMenu($);
  saveFixed($,' all PICKS ');
  assert.match($('fixed-status').textContent,/already/);
  assert.equal($('fixed-list').querySelectorAll('.fixed-row').length,1);
});

test('saved feed excludes Trash, distinguishes missing positions and supports deliberate removal',async t=>{
  const {$,dialog,state,storage,ids}=await fixture(t,{offline:true,standalone:true});
  await temporary($,[0,1,2]);
  fixedMenu($);
  await saveFixed($,'Study').querySelector('.fixed-start').click();
  await $('feed-next').click();
  assert(window.eagleMobileBack());
  state.trashHidden=['CLIP'];
  await window.eagleMobileRefreshStatus();
  await until(()=>ids().length===2&&!$('feed-open').disabled,'refreshed');
  const [row]=fixedMenu($);
  assert.match(row.textContent,/1 unavailable/);
  assert(!row.querySelector('.fixed-resume'));
  await row.querySelector('.fixed-start').click();
  assert.equal($('feed-position').textContent,'1 / 2');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'MOTION');
  assert(window.eagleMobileBack());
  const [again]=fixedMenu($);
  again.querySelector('.fixed-remove').click();
  again.querySelector('.fixed-cancel').click();
  assert.match($('fixed-list').textContent,/Study/);
  $('fixed-list').querySelector('.fixed-remove').click();
  $('fixed-list').querySelector('.fixed-confirm').click();
  assert.equal($('fixed-list').querySelector('.fixed-row'),null);
  assert(!JSON.stringify([...storage]).includes('Study'));
});

test('saved feed launch cancels during a scope change and cannot cross libraries',async t=>{
  const {$,dialog,state,hooks,storage}=await fixture(t,{offline:true,standalone:true});
  await temporary($,[0,1]);
  fixedMenu($);
  const row=saveFixed($,'Before');
  const before=[...storage];
  const pending=Promise.withResolvers();
  let signal;
  hooks.status=options=>{signal=options.signal;return pending.promise};
  const launch=row.querySelector('.fixed-start').click();
  await until(()=>signal,'new catalog intersection');
  state.libraryKey='other';await window.eagleMobileRefreshStatus();
  assert(signal.aborted);
  pending.resolve();await launch;
  assert(!dialog.open);
  assert.deepEqual([...storage],before);
});

for(const options of [{},{offline:true},{standalone:true}])test('no fixed feed storage outside a standalone offline origin '+JSON.stringify(options),async t=>{
  const {$}=await fixture(t,options);
  $('gallery-menu-open').click();
  assert($('fixed-open').hidden);
});

test('saved feed checks current native scope at launch and closes on revocation',async t=>{
  const {$,dialog,state,storage}=await fixture(t,{offline:true,standalone:true});
  await temporary($,[0,1,2]);
  fixedMenu($);
  const row=saveFixed($,'Private');
  const before=[...storage];
  state.libraryKey='other';
  await row.querySelector('.fixed-start').click();
  assert(!dialog.open);
  assert.match($('status').textContent,/unavailable/);
  state.libraryKey='demo';
  state.ids=['MOTION','COAST','PINE','LATER'];
  const [saved]=fixedMenu($);
  await saved.querySelector('.fixed-start').click();
  assert.equal(dialog.dataset.active,'COAST');
  assert.equal($('feed-position').textContent,'1 / 2');
  await $('feed-next').click();
  assert.equal(dialog.dataset.active,'MOTION');
  state.offlineIndexReady=false;
  await window.eagleMobileRefreshStatus();
  assert(!dialog.open);
  assert.deepEqual([...storage],before);
  $('gallery-menu-open').click();
  assert($('fixed-open').hidden);
});

test('unsaved temporary playback leaves Continue alone and a saved filtered subset stays fixed',async t=>{
  const {$,ids,storage,dialog,open}=await fixture(t,{offline:true,standalone:true});
  const key='eagle-mobile-viewer.feed.v1:last:demo';
  storage.set(key,'PINE');
  await temporary($,[0,1,2]);
  await open();
  assert($('feed-resume').hidden);
  assert.match($('feed-resume-help').textContent,/Temporary gallery/);
  assert(window.eagleMobileBack());
  assert.equal(storage.get(key),'PINE');
  $('search').value='hour';$('search').oninput();
  await until(()=>ids().length===1,'temporary filter');
  fixedMenu($);
  const row=saveFixed($,'Only the clip');
  await row.querySelector('.fixed-start').click();
  assert.equal(dialog.dataset.active,'CLIP');
  assert.equal($('feed-position').textContent,'1 / 1');
  assert(window.eagleMobileBack());
  assert.equal(storage.get(key),'PINE');
});

test('open saved order as a working copy, filter unavailable items and restore original search without changing the saved feed',async t=>{
  const {$,storage,state,ids}=await fixture(t,{offline:true,standalone:true});
  await temporary($,[0,1,2]);
  fixedMenu($);
  const draft=saveFixed($,'Field notes');
  assert(!draft.querySelector('.fixed-gallery'),'no nested temporary gallery');
  window.eagleMobileBack();
  window.eagleMobileBack();
  await until(()=>$('selection-count').textContent==='3 selected','selection restored');
  $('selection-done').click();
  $('search').value='spruce';$('search').oninput();
  await until(()=>ids().length===1,'unrelated filter');
  const key='eagle-mobile-viewer.feed.v1:fixed:demo',before=storage.get(key);
  const [saved]=fixedMenu($);
  state.trashHidden=['CLIP'];
  await saved.querySelector('.fixed-gallery').click();
  assert.deepEqual(ids(),['COAST','MOTION']);
  assert(!$('return-gallery').hidden);
  fixedMenu($);
  const copy=saveFixed($,'Available');
  assert.match(copy.textContent,/2 available/);
  const data=JSON.parse(storage.get(key));
  assert.deepEqual(data.feeds[0].ids,['COAST','MOTION']);
  assert.deepEqual(data.feeds[1],JSON.parse(before).feeds[0]);
  window.eagleMobileBack();
  window.eagleMobileBack();
  assert.equal($('search').value,'spruce');
  assert.deepEqual(ids(),['PINE']);
  const [current]=fixedMenu($);
  state.libraryKey='another';
  await current.querySelector('.fixed-gallery').click();
  assert($('return-gallery').hidden);
  assert.deepEqual(ids(),['PINE']);
  assert.match($('status').textContent,/unavailable/);
});

test('revocation cancels an in-flight working copy even if the catalog later recovers',async t=>{
  const {$,state,hooks,storage}=await fixture(t,{offline:true,standalone:true});
  await temporary($,[0,1]);
  fixedMenu($);
  saveFixed($,'Before');
  window.eagleMobileBack();window.eagleMobileBack();
  await until(()=>!$('selection-done').hidden,'selection');
  $('selection-done').click();
  const [row]=fixedMenu($);
  const pending=Promise.withResolvers(),before=[...storage];
  let signal;
  hooks.status=options=>{signal=options.signal;return pending.promise};
  const launch=row.querySelector('.fixed-gallery').click();
  await until(()=>signal,'new catalog intersection');
  state.localTrashReady=false;
  await window.eagleMobileRefreshStatus();
  const cancelled=signal.aborted;
  state.localTrashReady=true;
  pending.resolve();await launch;
  assert(cancelled);
  assert($('return-gallery').hidden);
  assert.deepEqual([...storage],before);
});
