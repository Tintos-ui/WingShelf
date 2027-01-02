import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createMediaFeed,feedSettings,feedBookmark,fixedFeeds} from '../public/media-feed.mjs';
import {defaults} from '../public/preferences.mjs';
import {createDom} from './dom-fixture.mjs';

const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
const settle=()=>new Promise(resolve=>setImmediate(resolve));
function fixture({fetchRows,prefs={},storage}={}){
  const document=createDom(html),$=id=>document.getElementById('feed-'+id);
  const timers=new Map(),idle=new Map(),log=[],events=[],saved=new Map();
  let tick=0;
  storage??={getItem:key=>saved.get(key),setItem:(key,value)=>saved.set(key,value)};
  const feed=createMediaFeed({
    document,storage,getPreferences:()=>({...defaults,...prefs}),
    fetchRows:async(ids,options)=>{
      log.push(ids);
      if(fetchRows)return fetchRows(ids,options);
      return ids.map(id=>({id,name:'Name '+id,ext:id==='V'?'mp4':id==='G'?'gif':'jpg',
        localRestoredOnly:id==='R'})).reverse();
    },
    random:()=>.5,
    onState:()=>events.push($('dialog').open),
    schedule:(fn,delay)=>{timers.set(++tick,{fn,delay});return tick},
    cancel:token=>timers.delete(token),
    idleSchedule:(fn,delay)=>{idle.set(++tick,{fn,delay});return tick},
    idleCancel:token=>idle.delete(token)
  });
  const cards=()=>$('stream').querySelectorAll('.feed-item');
  const current=()=>cards().find(card=>card.dataset.active==='true');
  function advance(expected){
    assert.equal(timers.size,1);
    const [key,task]=[...timers][0];
    assert.equal(task.delay,expected);
    timers.delete(key);task.fn();
  }
  async function scroll(position){
    $('stream').scrollTop=position;
    $('stream').dispatch('scroll');
    await settle();
  }
  function fade(){
    assert.equal(idle.size,1);
    const [key,task]=[...idle][0];
    assert.equal(task.delay,2500);
    idle.delete(key);task.fn();
  }
  return {document,$,feed,storage,log,cards,current,timers,idle,fade,advance,scroll,events};
}

test('idle hides GIF controls even while paused, swiping or auto-advancing never reveals controls or unpauses clips',async()=>{
  const {feed,$,current,idle,fade,scroll,advance}=fixture({prefs:{videoAutoplay:false}});
  const dialog=$('dialog'),stream=$('stream');
  await feed.open(['G','V','A','B']);
  const toggle=current().querySelector('.feed-gif-toggle');
  assert.equal(toggle.textContent,'Still image');
  toggle.click();
  stream.dispatch('click',{target:toggle});
  assert.equal(dialog.dataset.controls,'visible');
  assert.equal(toggle.textContent,'Play GIF');
  const still=current().querySelector('img');
  fade();
  assert.equal(dialog.dataset.controls,'hidden');
  assert.equal(current().querySelector('img'),still);
  assert.equal(still.src,'/api/poster/G');
  dialog.dispatch('pointerdown',{clientX:35,clientY:200,pointerId:1});
  dialog.dispatch('pointermove',{clientX:35,clientY:18,pointerId:1});
  dialog.dispatch('pointerup',{pointerId:1});
  await scroll(369);
  stream.dispatch('click');
  const video=current().querySelector('video');
  assert.equal(dialog.dataset.controls,'hidden');
  assert(!video.controls&&!video.autoplay);
  dialog.dispatch('pointerdown',{pointerId:2});
  dialog.dispatch('pointerup',{pointerId:2});
  stream.dispatch('click');
  assert.equal(dialog.dataset.controls,'visible');
  assert(video.controls);
  video.pause();
  stream.dispatch('click',{target:video,clientY:242});
  assert(video.controls,'native transport controls stay usable');
  $('auto').click();
  fade();
  assert(!video.controls&&video.paused);
  const poster=stream.querySelector('[data-item-id="A"]').querySelector('img');
  advance(5000);
  assert.equal(dialog.dataset.controls,'hidden');
  assert.equal(current().querySelector('img'),poster,'reuse the neighboring image');
  assert.equal(poster.src,'/api/media/A');
  assert(!idle.size);
  feed.close();
});

test('interactive controls suspend the fade, always-visible preference survives reopen, and Back clears pending idle work',async()=>{
  const {feed,$,storage,idle,fade}=fixture();
  await feed.open(['A']);
  $('dialog').dispatch('pointerdown',{pointerId:1});
  assert.equal(idle.size,0);
  $('dialog').dispatch('pointercancel',{pointerId:1});
  assert.equal(idle.size,1);
  $('more').click();
  assert.equal($('keep-visible').checked,false);
  assert($('dialog').querySelector('.feed-bar').inert);
  $('keep-visible').checked=true;$('keep-visible').onchange();
  $('done').click();
  assert.equal(storage.getItem('eagle-mobile-viewer.feed.v1:pin'),'true');
  assert(!$('dialog').querySelector('.feed-bar').inert);
  assert.equal(idle.size,0);
  feed.close();
  const next=fixture({storage});
  await next.feed.open(['A']);
  assert.equal(next.idle.size,0);
  next.$('stream').dispatch('click');
  assert.equal(next.$('dialog').dataset.controls,'visible');
  next.$('more').click();
  assert.equal(next.$('keep-visible').checked,true);
  next.$('keep-visible').checked=false;next.$('keep-visible').onchange();
  assert.equal(next.idle.size,0);
  next.feed.back();
  assert.equal(storage.getItem('eagle-mobile-viewer.feed.v1:pin'),'false');
  next.fade();
  assert.equal(next.$('dialog').dataset.controls,'hidden');
  next.$('dialog').dispatch('keydown',{key:'Tab'});
  assert.equal(next.$('dialog').dataset.controls,'visible');
  assert.equal(next.idle.size,0);
  next.$('dialog').dispatch('pointerdown',{pointerId:5});
  next.$('dialog').dispatch('pointerup',{pointerId:5});
  assert.equal(next.idle.size,1);
  next.feed.back();
  assert.equal(next.idle.size,0);
});

test('feed bookmark is one scoped ID, remains optional and ignores invalid data',()=>{
  const {storage}=fixture();
  assert.equal(feedBookmark(storage,'A','ID_123'),'ID_123');
  assert.equal(feedBookmark(storage,'B'),null);
  assert.equal(feedBookmark(storage,'A','bad/id'),'ID_123');
  assert.equal(feedBookmark(storage,null,'ID_123'),null);
  assert.equal(feedBookmark({getItem(){throw Error('Storage unavailable')}},'A'),null);
});

test('feed sanitizes its private order and settings, stays closed if empty and preserves the current ID on rotation',async()=>{
  assert.deepEqual(feedSettings(null),{fit:null,seconds:5,snap:false});
  assert.deepEqual(feedSettings({fit:'bad',seconds:-1,snap:1,auto:true}),feedSettings());
  const {feed,$,cards,current,events,storage,scroll}=fixture();
  await feed.open(['a/b',3,null]);
  assert(!feed.opened);
  const source=['A','B','B','V','bad/id','G','R','C'];
  await feed.open(source,'V');
  assert.equal($('title').textContent,'Name V');
  assert.equal($('position').textContent,'3 / 6');
  assert.deepEqual(cards().map(card=>card.dataset.itemId),['A','B','V','G','R']);
  const clip=current().querySelector('video');
  $('fit').click();$('snap').click();
  assert.equal($('dialog').dataset.fit,'cover');
  assert.equal($('dialog').dataset.snap,'true');
  assert.equal($('stream').scrollTop,900);
  $('stream').clientHeight=210;
  await scroll(410);
  assert.equal($('stream').scrollTop,420);
  assert.equal(current().querySelector('video'),clip);
  assert.equal($('dialog').dataset.active,'V');
  await $('shuffle').click();
  assert.notEqual($('dialog').dataset.active,'V');
  assert.equal($('position').textContent,'1 / 6');
  assert.deepEqual(source,['A','B','B','V','bad/id','G','R','C']);
  assert(feed.back());assert(!feed.back());
  assert.deepEqual(events,[true,false]);
  const reopened=fixture({storage});
  await reopened.feed.open(['A']);
  assert.equal(reopened.$('dialog').dataset.snap,'true');
  assert.equal(reopened.$('dialog').dataset.fit,'cover');
  assert.equal(reopened.$('auto').disabled,true);
  reopened.$('dialog').dispatch('cancel');
  assert(!reopened.feed.opened);
});

test('one visible original, two neighboring stills and no playback or timers in background',async()=>{
  const {feed,$,current,document,timers}=fixture({prefs:{videoAutoplay:true,videoLoop:true,videoMuted:true,videoRate:1.75}});
  await feed.open(['A','V','G','R','B']);
  assert.equal($('stream').querySelectorAll('video').length,0);
  await $('next').click();
  const video=current().querySelector('video');
  assert(video.controls&&video.playsInline&&video.loop&&video.muted&&!video.paused);
  assert.equal(video.playbackRate,1.75);
  assert.equal(video.src,'/api/media/V');
  assert.deepEqual($('stream').querySelectorAll('img').map(img=>img.src),['/api/poster/A','/api/poster/G']);
  await $('next').click();
  assert(video.paused);assert.equal(video.src,'');
  const gif=current().querySelector('img');
  assert.equal(gif.src,'/api/media/G');
  current().querySelector('.feed-gif-toggle').click();
  assert.equal(gif.src,'');
  assert.equal(current().querySelector('img').src,'/api/poster/G');
  current().querySelector('.feed-gif-toggle').click();
  const animated=current().querySelector('img');
  assert.equal(animated.src,'/api/media/G');
  $('auto').click();assert.equal(timers.size,1);
  document.hidden=true;document.dispatch('visibilitychange');
  assert.equal(timers.size,0);
  assert.equal(animated.src,'');
  assert.equal($('stream').querySelectorAll('video,img,canvas').length,0);
  feed.setActive(false);
  document.hidden=false;document.dispatch('visibilitychange');
  assert.equal($('stream').querySelectorAll('video,img,canvas').length,0);
  await feed.setActive(true);
  assert.equal($('dialog').dataset.auto,'false');
  assert.equal(current().querySelector('img').src,'/api/media/G');
  await $('next').click();
  assert.equal(current().querySelector('img').src,'/__eagle_mobile/restored/media/R');
  $('close').click();
  assert.equal($('stream').children.length,0);
});

test('browser-only video restores a paused seek and mute choice without autoplay after page hide',async()=>{
  const {feed,current,document}=fixture({prefs:{videoAutoplay:true,videoMuted:true}});
  await feed.open(['V']);
  const clip=current().querySelector('video');
  clip.currentTime=1.75;clip.muted=false;clip.pause();
  document.hidden=true;document.dispatch('visibilitychange');
  assert.equal(clip.src,'');
  document.hidden=false;document.dispatch('visibilitychange');
  await settle();
  const resumed=current().querySelector('video');
  assert.notEqual(resumed,clip);
  assert(!resumed.autoplay&&!resumed.muted);
  resumed.duration=5;resumed.dispatch('loadedmetadata');
  assert.equal(resumed.currentTime,1.75);
  feed.close();
});

test('scrolling through a long feed bounds the viewport, metadata requests and decoder count',async()=>{
  const {feed,$,current,cards,log,scroll}=fixture();
  const ids=Array.from({length:50000},(_,i)=>'I'+i);
  await feed.open(ids,'I20000');
  $('snap').click();
  assert(parseFloat($('stream').firstElementChild.style.height)<3_000_000);
  for(const delta of [1,1,-1,40,-37,2,2000,44,-3,-1,-50]){
    const old=Number(current().dataset.itemId.slice(1));
    await scroll($('stream').scrollTop+delta*450);
    assert.equal(current().dataset.itemId,'I'+(old+delta));
    assert.deepEqual(cards().map(card=>card.dataset.itemId),ids.slice(old+delta-2,old+delta+3));
    const mounts=$('stream').querySelectorAll('img');
    assert(mounts.length<=3);
    assert.equal(mounts.filter(n=>n.dataset.original==='true').length,1);
  }
  assert(log.every(batch=>batch.length<=5));
  feed.close();
  await feed.open(ids,ids.at(-1));
  assert($('next').disabled);
  assert.equal(current().dataset.itemId,ids.at(-1));
  feed.close();
});

test('rapid scroll coalesces pending work, stale data cannot attach after close or a same-ID reopen',async()=>{
  const requests=[];
  const {feed,$,current,scroll,log}=fixture({fetchRows:(ids,{signal})=>new Promise(resolve=>requests.push({ids,signal,resolve}))});
  const opening=feed.open(['A','B','C','D','E','F','G','H','I']);
  assert(feed.opened);
  $('snap').click();
  await scroll(1500);await scroll(3200);
  assert.equal(log.length,1);
  requests[0].resolve([{id:'A',ext:'mp4'},{id:'H',ext:'mp4'}]);
  await opening;
  assert.equal(log.length,2);
  assert.equal($('stream').querySelectorAll('video').length,0);
  feed.close();
  assert(requests[1].signal.aborted);
  const reopened=feed.open(['H']);
  requests[2].resolve([{id:'H',name:'Current',ext:'jpg'}]);
  await reopened;
  requests[1].resolve([{id:'H',name:'Previous',ext:'mp4'}]);
  await settle();
  assert.equal($('title').textContent,'Current');
  assert.equal(current().querySelector('img').src,'/api/media/H');
  assert.equal($('stream').querySelectorAll('video').length,0);
  feed.close();
});

test('failed metadata or media stays navigable and revalidates the exact item on retry',async()=>{
  let failed=true;
  const {feed,$,current,log}=fixture({fetchRows:async ids=>{
    if(failed)throw Error('offline');
    return ids.map(id=>({id,ext:'jpg'}));
  }});
  await feed.open(['A','B']);
  assert(current().querySelector('.feed-message'));
  failed=false;
  current().querySelector('.feed-retry').click();
  await settle();
  assert.deepEqual(log.at(-1),['A']);
  current().querySelector('img').onerror();
  assert(current().querySelector('.feed-message'));
  await $('next').click();
  assert.equal($('dialog').dataset.active,'B');
  current().querySelector('.feed-retry').click();
  await settle();
  assert.equal(current().querySelector('img').src,'/api/media/B');
  feed.close();
});

test('automatic advance starts off, pauses while interacting and stops at the last entry or on Back',async()=>{
  const {feed,$,advance,timers}=fixture();
  await feed.open(['A','B','C']);
  assert.equal(timers.size,0);
  assert.equal($('auto').getAttribute('aria-pressed'),'false');
  $('auto').click();
  $('dialog').dispatch('pointerdown',{pointerId:5});
  assert.equal(timers.size,0);
  $('dialog').dispatch('pointerup',{pointerId:5});
  advance(5000);
  assert.equal($('dialog').dataset.active,'B');
  $('interval').value='3';$('interval').dispatch('change');
  $('auto').click();
  assert.equal(timers.size,0);
  $('auto').click();advance(3000);
  assert.equal($('dialog').dataset.active,'C');
  assert.equal(timers.size,0);
  assert.equal($('auto').getAttribute('aria-pressed'),'false');
  $('prev').click();$('auto').click();
  assert.equal(timers.size,1);
  feed.back();assert.equal(timers.size,0);
  await feed.open(['A','B','C']);
  assert.equal(timers.size,0);
  assert.equal($('interval').value,'3');
  feed.close();
});

test('experimental GIF uses the bounded viewer decoder, respects pause and releases pending work on exit',async t=>{
  const original=globalThis.ImageData;
  globalThis.ImageData=class {constructor(data){this.data=data}};
  t.after(()=>{if(original)globalThis.ImageData=original;else delete globalThis.ImageData});
  const data=await readFile(new URL('./fixtures/motion.gif',import.meta.url));
  let signal,finish;
  t.mock.method(globalThis,'fetch',async(url,options)=>{
    assert.equal(url,'/api/media/G');
    signal=options.signal;
    if(finish===null)return new Promise(resolve=>{finish=resolve});
    return new Response(data);
  });
  const {feed,$,current}=fixture({prefs:{gifEngine:'experimental',gifDetail:false,gifRate:1.75,gifLoop:false}});
  t.after(()=>feed.close());
  await feed.open(['G','V']);await settle();
  const canvas=current().querySelector('canvas'),toggle=current().querySelector('.feed-gif-toggle');
  assert.equal(canvas.pixels.length,320*220*4);
  assert.equal(toggle.textContent,'Play GIF');
  toggle.click();assert.equal(toggle.textContent,'Pause GIF');
  await $('next').click();
  assert(signal.aborted);
  assert.equal(current().querySelector('canvas'),null);
  finish=null;
  await $('prev').click();
  assert(!signal.aborted);
  feed.close();
  assert(signal.aborted);
  finish(new Response(data));await settle();
  assert.equal($('stream').children.length,0);
});

test('Feed options hide redundant navigation, wait for actual video end and repeat only on request',async()=>{
  const {feed,$,current,timers,advance}=fixture({prefs:{videoLoop:true}});
  await feed.open(['V','B']);
  assert($('options').hidden);
  $('more').click();
  assert(!$('options').hidden);
  $('until-end').checked=true;
  $('until-end').onchange();
  assert(feed.back()&&$('dialog').open&&$('options').hidden);
  $('auto').click();
  const clip=current().querySelector('video');
  assert.equal(clip.loop,false);
  assert.equal(timers.size,0);
  clip.dispatch('ended');
  assert.equal($('dialog').dataset.active,'B');
  assert($('auto').disabled);
  $('repeat').checked=true;
  $('repeat').onchange();
  $('auto').click();
  advance(5000);
  assert.equal($('dialog').dataset.active,'V');
  $('auto').click();
  assert.equal(current().querySelector('video').loop,true);
  feed.close();
});

test('legacy pin setting, a failed preference write and session-scoped help',async()=>{
 const storage={getItem:key=>key.endsWith(':pin')?'true':null,setItem:()=>{throw Error('quota')}};
 const {feed,$,idle}=fixture({storage});
 await feed.open(['A','B'],null,'selected');
 $('more').click();
 assert.equal($('keep-visible').checked,true);
 assert.match($('resume-help').textContent,/One-time selection/);
 $('keep-visible').checked=false;$('keep-visible').onchange();
 assert.match($('controls-help').textContent,/this session/);
 $('done').click();
 assert.equal(idle.size,1);
 feed.close();
 await feed.open(['B']);
 assert.doesNotMatch($('resume-help').textContent,/selection/);
 feed.close();
});

test('fixed feeds persist independent positions and reject stale writes after deletion and recreation',()=>{
  const data=new Map(),storage={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  const one=fixedFeeds(storage,'local1'),two=fixedFeeds(storage,'local2');
  one.create('Order A',['z','a','b']);
  one.create('Order B',['a','b','z']);
  two.create('Order A',['b','z']);
  const [b,a]=one.list();
  assert(one.remember(a,'b'));
  assert(one.remember(b,'a'));
  assert(!one.remember(b,'not-a-member'));
  assert(!two.remember(a,'b'));
  assert.equal(two.list()[0].last,null);
  const reopened=fixedFeeds(storage,'local1');
  assert.deepEqual(reopened.list().map(r=>[r.ids,r.last]),[[['a','b','z'],'a'],[['z','a','b'],'b']]);
  assert(!one.remove({...a,ids:['b','z','a']}));
  assert(one.remove(a));
  one.create('Order A',a.ids);
  assert(!one.remember(a,'b'));
  assert(!one.remove(a));
  assert.equal(one.list()[0].last,null);
  assert.equal(one.list()[1].last,'a');
});

test('fixed feeds enforce limits, reject corrupted or foreign data and preserve storage on failure',()=>{
  let raw;
  const storage={getItem:()=>raw,setItem:(_,v)=>{raw=v}};
  const feeds=fixedFeeds(storage,'one');
  const ids=Array.from({length:500},(_,i)=>'id'+i);
  for(const invalid of [[],['a','a'],['bad id'],[...ids,'extra']])assert.throws(()=>feeds.create('Demo',invalid));
  for(const invalid of [' ','x'.repeat(61),'unsafe\nname'])assert.throws(()=>feeds.create(invalid,['a']));
  for(let i=0;i<12;i++)feeds.create('ok '+i,ids);
  const original=raw;
  assert.throws(()=>feeds.create('overflow',ids));
  assert.throws(()=>fixedFeeds(storage,'foreign').list());
  const row=feeds.list()[0];
  storage.setItem=()=>{throw Error('Quota')};
  assert.throws(()=>feeds.remember(row,'id2'),/storage/);
  assert.equal(raw,original);
  for(raw of ['{','',JSON.stringify({library:'one',feeds:[{...row,last:'unexpected'}]})]){
    assert.throws(()=>feeds.list(),/unavailable/);
    assert.throws(()=>feeds.create('new',['x']),/unavailable/);
  }
});
