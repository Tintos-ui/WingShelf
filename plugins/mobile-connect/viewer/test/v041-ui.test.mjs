import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {makeFixture} from './mock.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<240;i++){if(fn())return;await delay(15)}throw Error('timeout: '+label)}
test('0.4.1 actual handlers: precise GIF default and frame controls, focus Shuffle stays fullscreen, full random paging, independent temp search/type/sort/removal and main order restoration',async()=>{
  const mock=await makeFixture({extra:65,testMode:true});
  // Existing custom rank from 0.4 with no gifEngine field: migrate to precise timing.
  const rank=['MOTION','FOREST','MOUNTAIN','COAST','CLIP'];
  const orderKey='eagle-mobile-viewer.custom-order.v1',prefsKey='eagle-mobile-viewer.preferences.v1';
  const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map([[prefsKey,JSON.stringify({sort:'custom',gifLoop:false,gifRate:.5})],[orderKey,JSON.stringify(rank)]]);
  const nativeFetch=globalThis.fetch,requests=[];
  globalThis.document=document;
  globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
  globalThis.fetch=(url,options)=>{requests.push(String(url));return nativeFetch(new URL(url,mock.url),options)};
  globalThis.matchMedia=()=>({matches:false,addEventListener(){}});
  globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
  globalThis.ImageData=class {constructor(data,width,height){this.data=data;this.width=width;this.height=height}};
  const $=id=>document.getElementById(id);
  const gallery=$('gallery'),ids=()=>gallery.children.map(n=>n.dataset.itemId),card=id=>gallery.querySelector('[data-item-id="'+id+'"]'),click=id=>$(id).click();
  async function sort(value){$('sort-select').value=value;$('sort-select').onchange({target:$('sort-select')});await until(()=>$('status').textContent!=='Loading media …'&&!$('shuffle-gallery').disabled||ids().length<2&&$('count').textContent.startsWith(ids().length+' Media'),'sort settled')}
  async function search(value,expected){$('search').value=value;$('search').oninput();await until(()=>ids().length===expected&&!$('status').textContent.includes('loaded'),'search '+value)}
  function filter(value){const button=$('filters').querySelector('[data-type="'+value+'"]');$('filters').onclick({target:button})}
  try{
    await import('../public/app.js?v041-dom');
    await until(()=>ids().length===60,'first custom page');
    assert.deepEqual(ids().slice(0,5),rank);
    assert.equal($('pref-gif-engine').value,'precise');assert(!$('gif-loop-setting').hidden);assert(!$('gif-rate-setting').hidden);
    card('MOTION').querySelector('.tile-hit').click();
    assert($('detail').open);
    await until(()=>$('media').querySelector('canvas')?.pixels?.length>0,'first GIF frame');
    assert(!$('gif-controls').hidden && !$('gif-prev').hidden);
    assert(requests.includes('/api/media/MOTION'));
    click('gif-toggle');assert.equal($('gif-toggle').textContent,'Play');
    const before=$('gif-frame').textContent;
    click('gif-next');assert.notEqual($('gif-frame').textContent,before);
    click('gif-prev');assert.equal($('gif-frame').textContent,before);
    click('gif-toggle');assert.equal($('gif-toggle').textContent,'Pause');
    click('fullscreen');await until(()=>document.fullscreenElement===$('viewer'),'fullscreen');
    click('focus-shuffle');
    await until(()=>$('shuffle-gallery').getAttribute('aria-pressed')==='true'&&$('media').dataset.itemId!=='MOTION'&&!$('focus-shuffle').disabled,'focus random');
    assert.equal(document.fullscreenElement,$('viewer'));assert($('detail').open);assert.equal($('position').textContent,'1 / 70');
    click('exit-immersive');click('close-detail');assert(!$('detail').open);
    assert.equal(ids().length,60);click('more');await until(()=>ids().length===70,'all random IDs');
    assert.equal(new Set(ids()).size,70);assert(!ids().includes('LOCKED'));
    const firstShuffle=ids();click('shuffle-gallery');await until(()=>ids().length===60&&!$('shuffle-gallery').disabled,'second shuffle');
    click('more');await until(()=>ids().length===70,'second shuffled full page');
    assert.notDeepEqual(ids(),firstShuffle);assert.equal(store.get(orderKey),JSON.stringify(rank));
    // Keep Shuffle while changing the filter to two matching media.
    await search('Motion',2);assert.deepEqual([...ids()].sort(),['CLIP','MOTION']);
    click('shuffle-gallery');await until(()=>!$('shuffle-gallery').disabled,'filtered shuffle');
    assert.deepEqual([...ids()].sort(),['CLIP','MOTION']);
    click('clear');await until(()=>ids().length===60,'clear search');
    await sort('custom');await until(()=>ids().length===60&&ids()[0]==='MOTION','custom restored after shuffle');
    assert.deepEqual(ids().slice(0,5),rank);
    click('edit-gallery');assert.equal($('edit-gallery').textContent,'Select & manage');
    for(const id of ['MOTION','MOUNTAIN','COAST'])card(id).querySelector('.tile-hit').click();
    assert.match($('select-all').textContent,/Select all \(70\)/);
    click('open-selection');await until(()=>ids().length===3,'temporary gallery');
    assert.equal($('heading').textContent,'Temporary gallery');assert.deepEqual([...ids()].sort(),['COAST','MOTION','MOUNTAIN']);
    await search('Motion',1);assert.deepEqual(ids(),['MOTION'],'CLIP is not in this selected gallery');
    click('clear');await until(()=>ids().length===3,'clear temporary search');
    await search('description of the coastal light',1);assert.deepEqual(ids(),['COAST']);
    click('clear');await until(()=>ids().length===3,'second clear temp search');
    filter('gif');await until(()=>ids().length===1,'temporary media type');assert.deepEqual(ids(),['MOTION']);
    click('edit-gallery');click('select-all');await until(()=>$('selection-count').textContent==='1 selected','select all within temp filter');
    click('remove-selection');await until(()=>ids().length===0,'removed from view');click('selection-done');
    click('clear');await until(()=>ids().length===2,'remaining selection');assert.deepEqual([...ids()].sort(),['COAST','MOUNTAIN']);
    await sort('name-asc');await until(()=>ids()[0]==='COAST','temporary sort A–Z');assert.deepEqual(ids(),['COAST','MOUNTAIN']);
    click('shuffle-gallery');await until(()=>$('shuffle-gallery').getAttribute('aria-pressed')==='true'&&!$('shuffle-gallery').disabled,'temporary shuffle');assert.deepEqual(ids(),['MOUNTAIN','COAST']);
    click('return-gallery');await until(()=>ids().length===60&&ids()[0]==='MOTION','return previous primary gallery');
    assert.equal($('sort-select').value,'custom');assert.equal($('search').value,'');assert.equal(store.get(orderKey),JSON.stringify(rank));assert(card('MOTION'));
    assert.equal(JSON.parse(store.get(prefsKey)).sort,'custom');
    assert(mock.calls.every(([method])=>method==='GET'));
  }finally{if($('detail').open)click('close-detail');await mock.close();globalThis.fetch=nativeFetch}
});
