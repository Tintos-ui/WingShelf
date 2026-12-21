import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
const delay=ms=>new Promise(r=>setTimeout(r,ms));
async function until(fn,label){for(let i=0;i<150;i++){if(fn())return;await delay(15)}throw Error('timeout '+label)}
test('Local Trash shows native actions, original media and independent restore',async()=>{
 const active={id:'ACTIVE',name:'Active',tags:[],folders:[],ext:'jpg',width:320,height:240,size:1000,annotation:'Active note'};
 let rows=[{...active,id:'IMAGE',name:'Deleted image',tags:['A'],annotation:'Original note'},{...active,id:'GIF',name:'Deleted GIF',ext:'gif'},{...active,id:'VIDEO',name:'Deleted video',ext:'mp4'}];
 const document=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8')),store=new Map(),origFetch=globalThis.fetch,requests=[];
 const local=createOfflineApi({folders:[],items:[active]});
 const status={ready:true,online:true,editing:true,inlineEditing:true,localTrash:true,localTrashReady:true,trashHidden:[],syncing:false,videoFrames:true,ids:['GIF'],time:Date.now(),folders:{},edits:{IMAGE:{patch:{name:'Do not overlay'}}}};
 globalThis.document=document;globalThis.location=new URL('http://192.0.2.2:41732/?native=1');
 globalThis.window={localStorage:{getItem:k=>store.get(k),setItem:(k,v)=>store.set(k,v)},scrollY:0,innerWidth:390,innerHeight:850,visualViewport:{scale:1},scrollTo(x,y){this.scrollY=y},scrollBy(x,y){this.scrollY+=y},requestAnimationFrame:cb=>setTimeout(cb,0),cancelAnimationFrame:id=>clearTimeout(id)};
 globalThis.fetch=async (url,options)=>{requests.push(String(url));const data=url==='/__eagle_mobile/status'?status:String(url).startsWith('/__eagle_mobile/organization')?{organization:{groups:[],counts:{},trashManage:true}}:url==='/api/session'?{authenticated:true,paired:true}:String(url).startsWith('/api/trash?')?{items:rows,total:3,offset:0,more:false}:String(url).startsWith('/api/trash/item/')?rows.find(x=>x.id===url.split('/').at(-1)):local(url,options);return new Response(JSON.stringify(data),{headers:{'Content-Type':'application/json'}})};
 globalThis.matchMedia=()=>({matches:true,addEventListener(){}});globalThis.requestAnimationFrame=cb=>setTimeout(cb,0);
 const $=id=>document.getElementById(id);
 try{
  await import('../public/app.js?local-trash-viewer');await until(()=>$('gallery').children.length===1,'active gallery');
  $('library-links').querySelectorAll('button').find(b=>b.textContent==='Trash').click();
  await until(()=>$('trash-list').children.length===3,'local cards');
  assert.equal($('trash-local-actions').hidden,false);
  const entry=$('trash-list').children[0];assert.match(entry.querySelector('img').src,/\/api\/trash\/thumb\/IMAGE/);
  entry.querySelector('.trash-card').click();
  await until(()=>$('detail').open&&requests.includes('/api/trash/item/IMAGE'),'local original');
  assert.equal($('media').querySelector('img').src,'/api/trash/media/IMAGE');
  assert(window.eagleMobileBack());assert($('trash-dialog').open);
  $('trash-select-page').click();assert.equal($('trash-selected-count').textContent,'3 selected');
  $('trash-delete').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'local-trash',op:'delete',ids:['IMAGE','GIF','VIDEO']});
  window.eagleMobileOrganizationResult({kind:'local-trash',ok:false,message:'Cancelled.'});
  await until(()=>$('trash-list').children.length===3,'cancelled delete');
  $('trash-empty').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'local-trash',op:'empty',ids:[]});
  window.eagleMobileOrganizationResult({kind:'local-trash',ok:false,message:'Cancelled.'});
  await until(()=>$('trash-list').children.length===3,'cancelled empty');
  $('trash-select-page').click();
  $('trash-restore').click();
  assert.deepEqual(window.eagleMobileTakeAction(),{kind:'local-trash',op:'restore',ids:['IMAGE','GIF','VIDEO']});
  rows=[];window.eagleMobileOrganizationResult({kind:'local-trash',ok:true,message:'Restored locally'});
  await until(()=>$('trash-list').children.length===0,'restored list');
  assert.equal($('trash-dialog').open,true);
  assert(window.eagleMobileBack());
  $('gallery').children[0].querySelector('.tile-hit').click();await until(()=>$('detail').open,'active detail');
  await until(()=>$('trash-item').hidden===false,'move action');
  $('trash-item').click();assert.deepEqual(window.eagleMobileTakeAction(),{kind:'local-trash',op:'move',ids:['ACTIVE']});
 }finally{if($('detail').open)$('close-detail').click();globalThis.fetch=origFetch;delete globalThis.location}
});
