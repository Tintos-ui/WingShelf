import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}
test('Trash opens the regular viewer with a separate read-only deck and returns to the same page',async()=>{
 const active={id:'ACTIVE',name:'Active',tags:[],folders:[],ext:'jpg',width:320,height:240,size:1000,annotation:'Active note'};
 const rows=[{...active,id:'IMAGE',name:'Deleted image',tags:['A'],annotation:'Original note'},{...active,id:'GIF',name:'Deleted GIF',ext:'gif'},{...active,id:'VIDEO',name:'Deleted video',ext:'mp4'}];
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map(),origFetch=globalThis.fetch,requests=[];
 const local=createOfflineApi({folders:[],items:[active]});
 const status={ready:true,online:true,editing:true,inlineEditing:true,syncing:false,videoFrames:true,ids:['GIF'],time:Date.now(),folders:{},edits:{IMAGE:{patch:{name:'Do not overlay'}}}};
 globalThis.document=document;globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,0),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.fetch=async (url,options)=>{requests.push(String(url));const data=url==='/__eagle_mobile/status'?status:String(url).startsWith('/__eagle_mobile/organization')?{organization:{groups:[],counts:{},trashManage:true}}:url==='/api/session'?{authenticated:true,paired:true}:String(url).startsWith('/api/trash?')?{items:rows,total:3,offset:0,more:false}:String(url).startsWith('/api/trash/item/')?rows.find(x=>x.id===url.split('/').at(-1)):local(url,options);return new Response(JSON.stringify(data),{headers:{'Content-Type':'application/json'}})};
 globalThis.matchMedia=()=>({matches:true,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 const $=id=>document.getElementById(id);
 try{
  await import('../public/app.js?trash-viewer');await until(()=>$('gallery').children.length===1,'active gallery');
  const open=$('library-links').querySelectorAll('button').find(b=>b.textContent==='Trash');assert.ok(open);open.click();
  await until(()=>$('trash-list').children.length===3,'trash cards');assert.match($('trash-list').children[0].querySelector('img').src,/\/api\/trash\/thumb\/IMAGE/);
  $('trash-dialog').querySelector('.action-body').scrollTop=123;
  $('trash-list').children[0].click();await until(()=>$('detail').open&&requests.includes('/api/trash/item/IMAGE'),'trash detail');
  assert.equal($('trash-dialog').open,false);assert.equal($('position').textContent,'Trash · 1 / 3');assert.equal($('media').querySelector('img').src,'/api/trash/media/IMAGE');
  await until(()=>$('annotation').textContent==='Original note','trash metadata');assert.equal($('item-title').textContent,'Deleted image');assert.equal($('inline-name').hidden,true);assert.equal($('legacy-editor').hidden,true);assert.equal($('detail-offline').hidden,true);assert.equal($('trash-item').hidden,true);assert.equal($('detail-shuffle').disabled,true);
  $('next').click();await until(()=>$('media').dataset.itemId==='GIF'&&!$('next').disabled,'gif swipe');assert.equal($('media').querySelector('img').src,'/api/trash/media/GIF');
  $('next').click();await until(()=>$('media').querySelector('video')!==null,'video swipe');assert.equal($('media').querySelector('video').src,'/api/trash/media/VIDEO');assert.notEqual($('media').querySelector('video').poster,'/__eagle_mobile/frame/VIDEO');assert.equal($('next').disabled,true);
  assert(window.eagleMobileBack());assert(!$('detail').open);assert($('trash-dialog').open);assert.equal($('trash-dialog').querySelector('.action-body').scrollTop,123);assert.equal($('trash-list').children.length,3);
  assert(window.eagleMobileBack());assert(!$('trash-dialog').open);assert.equal($('gallery').children.length,1);$('gallery').children[0].querySelector('.tile-hit').click();await until(()=>$('detail').open,'regular gallery still available');
  assert.equal($('position').textContent,'1 / 1');assert.equal($('media').querySelector('img').src,'/api/media/ACTIVE');assert.equal($('inline-name').hidden,false);
 }finally{if($('detail').open)$('close-detail').click();globalThis.fetch=origFetch;delete globalThis.location}
});
