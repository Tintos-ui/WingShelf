import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {makeFixture} from './mock.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<240;i++){if(fn())return;await delay(15)}throw Error('timeout: '+label)}

test('0.4.2 real app handlers: direct organize after shuffle, independent filtered temp reorder, selected and random wall with native GIF/video, replace/remove/resize/fullscreen and cleanup',async()=>{
  const mock=await makeFixture({extra:65,testMode:true});
  const prefsKey='eagle-mobile-viewer.preferences.v1',orderKey='eagle-mobile-viewer.custom-order.v1';
  const rank=['MOTION','FOREST','MOUNTAIN','COAST','CLIP'];
  const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8'));
  const store=new Map([[prefsKey,JSON.stringify({sort:'name-asc',videoAutoplay:true})],[orderKey,JSON.stringify(rank)]]);
  const nativeFetch=globalThis.fetch;
  globalThis.document=document;
  globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
  globalThis.fetch=(url,options)=>nativeFetch(new URL(url,mock.url),options);
  globalThis.matchMedia=()=>({matches:false,addEventListener(){}});
  globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
  const $=id=>document.getElementById(id);
  const gallery=$('gallery'),grid=$('wall-grid'),ids=()=>gallery.children.map(n=>n.dataset.itemId),wallIds=()=>grid.children.map(n=>n.dataset.wallId),card=id=>gallery.querySelector('[data-item-id="'+id+'"]'),click=id=>$(id).click(),wallCard=id=>grid.querySelector('[data-wall-id="'+id+'"]');
  async function search(value,expected){
    $('search').value=value;$('search').oninput();await until(()=>ids().length===expected&&!$('status').textContent.includes('loaded'),'search '+value);
  }
  function drag(from,to,{touch=false,after=true}={}){
    const hit=card(from).querySelector('.tile-hit');document.hitTarget=card(to);
    const y=after?245:115;
    if(touch){
      gallery.dispatch('touchstart',{target:hit,touches:[{identifier:1,clientX:30,clientY:100}]});
      return delay(400).then(()=>{
        assert(gallery.dispatch('touchmove',{target:hit,touches:[{identifier:1,clientX:90,clientY:y}]}).prevented);
        gallery.dispatch('touchend',{target:hit,touches:[],changedTouches:[{identifier:1,clientX:90,clientY:y}]});
      });
    }
    gallery.dispatch('pointerdown',{target:hit,pointerId:1,button:0,clientX:30,clientY:100});
    gallery.dispatch('pointermove',{target:hit,pointerId:1,clientX:90,clientY:y});
    gallery.dispatch('pointerup',{target:hit,pointerId:1,clientX:90,clientY:y});
  }
  function choose(id,value){$(id).value=value;$(id).onchange({target:$(id)})}
  function settled(){return !$('wall-count').disabled}
  try{
    await import('../public/app.js?v042-dom');
    await until(()=>ids().length===60,'main catalog');
    // Filter to two items while existing custom rank has hidden entries.
    await search('Motion',2);click('shuffle-gallery');await until(()=>$('shuffle-gallery').getAttribute('aria-pressed')==='true'&&!$('shuffle-gallery').disabled,'filtered shuffle');
    const shuffled=ids();click('edit-gallery');assert(gallery.classList.contains('reorder-mode'));
    assert.equal($('sort-select').value,'');assert.equal(store.get(orderKey),JSON.stringify(rank));
    assert(!$('custom-sort'));assert(!card(shuffled[0]).querySelector('.drag-handle'));
    // Dropping before existing neighbor is a no-op, not a sort change.
    drag(shuffled[0],shuffled[1],{after:false});await until(()=>!$('selection-done').disabled,'no-op drag');
    assert.equal($('sort-select').value,'');assert.equal(store.get(orderKey),JSON.stringify(rank));
    await drag(shuffled[0],shuffled[1],{touch:true});
    await until(()=>$('sort-select').value==='custom'&&!$('selection-done').disabled,'first touch move changes to custom');
    assert.deepEqual(ids(),[...shuffled].reverse());
    const saved=JSON.parse(store.get(orderKey));
    assert.deepEqual(saved.filter(id=>rank.includes(id)&&!['MOTION','CLIP'].includes(id)),['FOREST','MOUNTAIN','COAST']);
    assert.deepEqual(saved.filter(id=>['MOTION','CLIP'].includes(id)),ids());
    click('clear');await until(()=>ids().length===60,'main custom rank');
    const main=ids(),savedBytes=store.get(orderKey);
    for(const id of ['MOTION','CLIP','MOUNTAIN','COAST'])card(id).querySelector('.tile-hit').click();
    click('open-selection');await until(()=>ids().length===4&&$('app').classList.contains('selection-view'),'temporary');
    const before=ids();click('edit-gallery');
    // Reorder only the Motion filter; the other two positions stay unchanged.
    await search('Motion',2);const pair=ids();drag(pair[0],pair[1]);
    await until(()=>ids()[0]===pair[1]&&!$('selection-done').disabled,'temp filtered move');
    click('clear');await until(()=>ids().length===4,'clear temp filter');
    const expected=before.map(id=>id===pair[0]?pair[1]:id===pair[1]?pair[0]:id);
    assert.deepEqual(ids(),expected);assert.equal(store.get(orderKey),savedBytes);
    // Wall opens selected items in the temporary gallery's reordered order.
    card('MOTION').querySelector('.tile-hit').click();card('CLIP').querySelector('.tile-hit').click();
    click('wall-selection');await until(()=>wallIds().length===2&&settled(),'selected wall');
    assert.deepEqual(wallIds(),expected.filter(id=>['MOTION','CLIP'].includes(id)));
    assert.equal(wallCard('MOTION').querySelector('img').src,'/api/media/MOTION');
    const video=wallCard('CLIP').querySelector('video');
    assert.equal(video.src,'/api/media/CLIP');assert(video.controls&&video.playsInline&&video.autoplay&&video.muted);
    choose('wall-count','4');await until(()=>wallIds().length===4&&settled(),'wall resize');
    assert.equal(new Set(wallIds()).size,4);assert.deepEqual([...wallIds()].sort(),[...expected].sort());
    assert.equal(wallCard('CLIP').querySelector('video'),video,'unmodified media node survives resize');
    choose('wall-columns','3');assert.equal(grid.dataset.columns,'3');
    click('wall-fit');assert($('wall-stage').classList.contains('wall-cover'));
    click('wall-fullscreen');await until(()=>document.fullscreenElement===$('wall-stage'),'wall fullscreen');
    const first=wallIds();click('wall-shuffle');await until(()=>wallIds().join()!==first.join()&&settled(),'wall full shuffle');
    assert.equal(document.fullscreenElement,$('wall-stage'));assert.deepEqual([...wallIds()].sort(),[...expected].sort());
    wallCard('CLIP').querySelector('.wall-remove').click();assert.equal(wallIds().length,3);assert(video.paused);assert.equal(video.src,'');
    const old=wallIds(),replaced=old[0];wallCard(replaced).querySelector('.wall-replace').click();
    await until(()=>!wallIds().includes(replaced)&&settled(),'tile replace');assert.equal(wallIds()[0],'CLIP');assert.deepEqual(wallIds().slice(1),old.slice(1));
    document.exitFullscreen();assert(!$('wall-dialog').classList.contains('wall-focus'));
    const remainingVideo=wallCard('CLIP').querySelector('video'),remainingImages=grid.querySelectorAll('img');
    click('wall-close');assert(!$('wall-dialog').open);assert.equal(grid.children.length,0);assert(remainingVideo.paused);assert.equal(remainingVideo.src,'');assert(remainingImages.every(img=>img.src===''));
    assert.deepEqual(ids(),expected);assert.equal(store.get(orderKey),savedBytes);
    click('return-gallery');await until(()=>ids().length===60,'return main');assert.deepEqual(ids(),main);
    assert.equal(store.get(orderKey),savedBytes);assert.equal($('sort-select').value,'custom');
    click('selection-done');
    // Random wall uses the complete current filtered pool, without modifying gallery.
    click('wall-open');await until(()=>wallIds().length===4&&settled(),'random main wall');
    assert.equal($('wall-summary').textContent,'4 of 70 items');assert(!wallIds().includes('LOCKED'));
    assert.equal(grid.dataset.columns,'3');assert($('wall-stage').classList.contains('wall-cover'));
    const randomFirst=wallIds();click('wall-shuffle');
    await until(()=>settled()&&wallIds().length===4&&wallIds().every(id=>!randomFirst.includes(id)),'fresh random fill');
    assert.deepEqual(ids(),main);click('wall-close');
    assert(mock.calls.every(([method])=>method==='GET'));
  }finally{if($('wall-dialog').open)click('wall-close');await mock.close();globalThis.fetch=nativeFetch}
});
