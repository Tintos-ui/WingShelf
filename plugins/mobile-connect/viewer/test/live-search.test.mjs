import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';

const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}

test('live search debounces, rejects stale responses, preserves advanced filters and unwinds on Back',async()=>{
 const item=(id,name,ext,rating,importedAt)=>({id,name,ext,rating,importedAt,tags:['Travel'],folders:[],annotation:'',width:320,height:240,size:100,url:''});
 const local=createOfflineApi({folders:[],items:[
  item('CAR','Car','mp4',5,4),item('BIKE','Bike','mp4',4,3),
  item('PHOTO','Car','jpg',5,2),item('LOW','Car detail','mp4',1,1)
 ]});
 const nativeFetch=globalThis.fetch,store=new Map(),requested=[],held=new Map();
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8'));
 globalThis.document=document;
 globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.matchMedia=()=>({matches:false,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 globalThis.fetch=async (url,options)=>{
  const u=new URL(String(url),location.origin);
  if(u.pathname==='/api/items'){
   const q=u.searchParams.get('q');requested.push(q);
   if(held.has(q))await held.get(q);
  }
  const data=url==='/__eagle_mobile/status'?{ready:true,online:true,ids:[],folders:{}}:
   u.pathname==='/__eagle_mobile/organization'?{organization:{groups:[],counts:{}},searches:[{id:'profile',name:'Car videos',filter:{q:'Car',type:'video',minRating:'4'},sort:'import-desc'}]}:
   url==='/api/session'?{authenticated:true,paired:true}:local(url,options);
  return new Response(JSON.stringify(data),{headers:{'Content-Type':'application/json'}});
 };
 const $=id=>document.getElementById(id),search=$('search'),ids=()=>$('gallery').children.map(n=>n.dataset.itemId).join();
 const type=value=>{search.value=value;search.oninput()};
 const waitIds=expected=>until(()=>ids()===expected&&!$('status').textContent.includes('Loading'),'items '+expected);
 const hold=q=>{let release;held.set(q,new Promise(r=>{release=r}));return release};
 try{
  await import('../public/app.js?live-search');
  await waitIds('CAR,BIKE,PHOTO,LOW');
  assert(!$('filter-dialog').contains(search),'search is in the gallery, outside the filter dialog');
  $('filter-open').click();
  $('filters').onclick({target:$('filters').querySelector('[data-type="video"]')});
  $('filter-minRating').value='4';$('filter-minRating').onchange();
  await waitIds('CAR,BIKE');$('filter-done').click();
  assert.equal($('search-filter-count').textContent,'2');
  document.activeElement=search;search.blur=()=>{document.activeElement=null};
  const releaseCar=hold('car');
  search.value='c';search.oninput({isComposing:true});search.value='ca';search.oninput({isComposing:true});search.value='car';search.oninput({isComposing:true});
  await until(()=>requested.includes('car'),'debounced request');
  assert(!requested.includes('c')&&!requested.includes('ca'));
  type('bi');
  releaseCar();await delay(40);
  assert.notEqual(ids(),'CAR','superseded response is ignored even before the next request');
  await waitIds('BIKE');
  assert.equal(document.activeElement,search);
  assert.equal(search.value,'bi');
  assert.equal(store.get('ws-search-history:test'),undefined,'live debounce must not record partial queries');
  search.onkeydown({key:'Enter',preventDefault(){}});
  assert.deepEqual(JSON.parse(store.get('ws-search-history:test')),['bi']);
  document.activeElement=search;
  assert.equal($('search-filter-count').textContent,'2','text is not an advanced filter');
  assert(!$('search-clear').hidden);
  const releaseOld=hold('CAR');type('CAR');
  await until(()=>requested.includes('CAR'),'second delayed request');
  type('Bike');await waitIds('BIKE');releaseOld();await delay(35);
  assert.equal(ids(),'BIKE','late response cannot replace newer results');
  $('search-clear').click();await waitIds('CAR,BIKE');
  assert.equal(search.value,'');assert($('search-clear').hidden);
  assert.equal(document.activeElement,search);assert.equal($('search-filter-count').textContent,'2');
  type('CAR');$('filter-open').click();await waitIds('CAR');
  assert($('filter-dialog').open);assert.equal($('filter-minRating').value,'4');
  assert.equal(search.value,'CAR');assert(window.eagleMobileBack());assert(!$('filter-dialog').open);
  // Back first leaves the active field, then clears the query. The video/rating filters remain.
  assert(window.eagleMobileBack());assert.equal(document.activeElement,null);assert.equal(search.value,'CAR');
  assert(window.eagleMobileBack());await waitIds('CAR,BIKE');
  assert.equal(search.value,'');assert.equal($('search-filter-count').textContent,'2');
  type('bi');$('active-filters').children[0].click();await waitIds('BIKE');
  assert.equal(search.value,'bi');assert.equal($('search-filter-count').textContent,'1','removing a chip during typing preserves the draft');
  $('saved-nav').children[0].click();await waitIds('CAR');
  assert.equal(search.value,'Car');assert.equal($('search-filter-count').textContent,'2');
  type('Bike');$('search-clear').click();await waitIds('CAR,BIKE');await delay(250);
  assert.equal(ids(),'CAR,BIKE','clearing cancels a queued query');
  window.eagleMobileHome();await waitIds('CAR,BIKE,PHOTO,LOW');assert.equal(search.value,'');assert.equal($('search-filter-count').textContent,'0');assert($('search-filter-count').hidden);
 }finally{globalThis.fetch=nativeFetch;delete globalThis.location;}
});
