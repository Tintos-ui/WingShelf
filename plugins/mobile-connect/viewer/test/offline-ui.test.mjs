import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}
test('actual viewer boots from local snapshot alone, searches descriptions, opens native GIF/video detail and hides browser connection controls',async()=>{
 const snapshot={folders:[{id:'F',name:'Offline Folder',depth:0}],items:[
  {id:'GIF',name:'Offline GIF',annotation:'Full offline description\nSecond line',tags:['Motion'],folders:['F'],ext:'gif',width:320,height:220,size:1000,rating:3,importedAt:2,url:''},
  {id:'VIDEO',name:'Offline Video',annotation:'Playable video',tags:['Motion'],folders:['F'],ext:'mp4',width:320,height:240,size:1000,rating:4,importedAt:1,url:''}
 ]};
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map(),calls=[];
 const nativeFetch=globalThis.fetch;
 globalThis.document=document;
 globalThis.location=new URL('https://offline-'+'a'.repeat(24)+'.eagle.invalid/');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,10),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.fetch=async url=>{calls.push(url);assert.equal(url,'/api/offline/snapshot','must not contact live API');return new Response(JSON.stringify(snapshot),{headers:{'Content-Type':'application/json'}})};
 globalThis.matchMedia=()=>({matches:false,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 const $=id=>document.getElementById(id),gallery=$('gallery'),ids=()=>gallery.children.map(n=>n.dataset.itemId);
 const click=id=>gallery.querySelector('[data-item-id="'+id+'"]').querySelector('.tile-hit').click();
 try{
  await import('../public/app.js?v070-offline-ui');
  await until(()=>ids().length===2,'offline boot');
  assert.equal($('brand-subtitle').textContent,'Offline library');assert($('connect').hidden);
  assert.match($('folders').textContent,/Offline Folder/);assert.match($('tags').textContent,/Motion/);
  $('search').value='Second line';$('search').oninput();await until(()=>ids().join()==='GIF','full description search');
  click('GIF');await until(()=>$('detail').open&&$('annotation').textContent.includes('Second line'),'GIF description');
  assert.equal($('media').querySelector('img').src,'/api/media/GIF');
  $('close-detail').click();
  $('filter-open').click();$('filters').onclick({target:$('filters').querySelector('[data-type="gif"]')});
  await until(()=>ids().join()==='GIF'&&!$('status').textContent.includes('Loading'),'offline filter');
  $('filter-done').click();$('search-clear').click();
  await until(()=>ids().join()==='GIF'&&!$('status').textContent.includes('Loading'),'clear text while keeping GIF filter');
  assert.equal($('search').value,'');assert.equal($('search-filter-count').textContent,'1');
  $('clear').click();await until(()=>ids().length===2,'clear all');
  click('VIDEO');await until(()=>$('media').querySelector('video'),'video detail');
  assert.equal($('media').querySelector('video').src,'/api/media/VIDEO');
  $('close-detail').click();assert.deepEqual(calls,['/api/offline/snapshot']);
 }finally{if($('detail').open)$('close-detail').click();globalThis.fetch=nativeFetch;delete globalThis.location;}
});
