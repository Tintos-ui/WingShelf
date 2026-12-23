import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
import {createDom} from './dom-fixture.mjs';
import {createOfflineApi} from '../public/offline-api.mjs';
import {makeFixture} from './mock.mjs';

const html = await readFile(new URL('../public/index.html',import.meta.url),'utf8');
const embedded = {
  status:'ok',
  values:{name:'Sunrise',annotation:'<img src="https://invalid.example/photo">',tags:['coast','sea'],
    url:'https://example.test/credits',created:'2025-03-14',creator:'Artist',
    latitude:52,location:'Private address',width:1280,height:720,format:'JPEG',bytes:12000,duration:1.75},
  sources:{name:'XMP',tags:'IPTC',width:'JPEG',height:'JPEG',created:'EXIF',creator:'IPTC'}
};
const route = '/__eagle_mobile/embedded/LOCAL';
const use = key => '[data-metadata-use="'+key+'"]';
let sequence = 0;
async function until(check) {
  for (let i=0;i<200;i++) {
    if (check()) return;
    await delay(15);
  }
  assert.fail('Timed out waiting for the viewer.');
}

async function setup(t, offline=false) {
  const snapshot = {folders:[],items:['LOCAL','CLOUD'].map((id,i)=>({
    id,ext:'jpg',name:'Catalog name',annotation:'Notes',tags:['Coast'],folders:[],url:'',
    width:320,height:240,size:1000,rating:3,importedAt:2-i
  }))};
  const api = createOfflineApi(snapshot), document = createDom(html);
  const status = {ready:true,online:!offline,ids:['LOCAL'],libraryKey:'demo',libraryName:'Synthetic',
    time:Date.now(),folders:{},editing:false,inlineEditing:true,metadataInspector:true,edits:{},editRevision:1};
  const calls = [], responses = {next:embedded};
  const originals = {};
  const globals = {
    document, location:new URL(offline ? 'https://offline-'+'a'.repeat(24)+'.eagle.invalid/?native=1' : 'http://192.0.2.1:41732/?native=1'),
    window:{localStorage:{getItem(){},setItem(){}},innerWidth:390,innerHeight:850,visualViewport:{scale:1},
      scrollY:0,scrollTo(){},scrollBy(){},requestAnimationFrame:cb=>setTimeout(cb,5),cancelAnimationFrame:clearTimeout},
    matchMedia:()=>({matches:false,addEventListener(){}}),requestAnimationFrame:cb=>setTimeout(cb,0),
    async fetch(url,options) {
      calls.push({url,options});
      const data = url==='/__eagle_mobile/status'?status:url===route?await responses.next:
        url==='/api/offline/snapshot'?snapshot:api(url,options);
      return Response.json(data);
    }
  };
  for (const [k,v] of Object.entries(globals)) { originals[k]=globalThis[k]; globalThis[k]=v; }
  const $ = id=>document.getElementById(id);
  const panel = $('metadata-inspector'), fields = $('metadata-fields');
  const open = async id=>{
    const tile = ()=>$('gallery').querySelector('[data-item-id="'+id+'"]');
    await until(tile);
    tile().querySelector('.tile-hit').click();
    await until(()=>$('detail').open && !panel.hidden);
  };
  t.after(async()=>{
    if ($('detail').open) $('close-detail').click();
    await delay(25);
    for(const [k,v] of Object.entries(originals)) if (v===undefined) delete globalThis[k]; else globalThis[k]=v;
  });
  await import('../public/app.js?metadata-tests='+ ++sequence);
  await open('LOCAL');
  return {$,panel,fields,status,calls,responses,open,
    inspect:()=>$('metadata-toggle').click(),
    update:async changes=>{Object.assign(status,changes);await window.eagleMobileRefreshStatus();}
  };
}

test('Inspector is served under viewer CSP, reads only on request and keeps file provenance separate',async t=>{
  const fx = await makeFixture();
  t.after(()=>fx.close());
  const module = await fetch(fx.url+'/metadata-inspector.mjs');
  assert.equal(module.status,200);
  assert.match(module.headers.get('content-security-policy'),/script-src 'self'/);
  const {panel,fields,inspect,calls,$,open} = await setup(t);
  assert.equal(panel.dataset.status,'closed');
  assert(!calls.some(c=>c.url===route));
  await inspect();
  assert.equal(panel.dataset.status,'ok');
  assert.match(fields.textContent,/TitleXMP.*Sunrise/);
  assert.match(fields.textContent,/Eagle catalogCatalog name/);
  assert.match(fields.textContent,/KeywordsIPTC/);
  assert.match(fields.textContent,/CreatedEXIF/);
  assert.match(fields.textContent,/WidthJPEG1280 px/);
  assert.match(fields.textContent,/1.75 s/);
  assert.match(fields.textContent,/<img src=/);
  assert.doesNotMatch(fields.textContent,/Private address|latitude/);
  assert.equal(fields.querySelectorAll('img,a,[data-metadata-use]').length,0);
  assert.equal(window.eagleMobileTakeAction(),null);
  $('close-detail').click();
  await open('CLOUD');
  await inspect();
  assert.equal(panel.dataset.status,'unavailable');
  assert.equal(fields.children.length,0);
  assert.match($('metadata-status').textContent,/offline/);
  assert.deepEqual(calls.map(c=>c.url).filter(u=>u.includes('embedded') || u.includes('/media/') || /^https?:/.test(u)),[route]);
});

test('Offline preview preserves existing values and unsaved drafts, then sends one chosen field through the journal',async t=>{
  const {$,fields,inspect,update,calls} = await setup(t,true);
  await update({editing:true,edits:{LOCAL:{patch:{name:'My pending title',annotation:'Pending notes'}}},editRevision:2});
  await inspect();
  assert.match(fields.textContent,/Your pending editMy pending title/);
  assert.equal(fields.querySelectorAll('[data-metadata-use]').length,4);
  for(const field of ['creator','created','format','width'])assert.equal(fields.querySelector(use(field)),null);
  fields.querySelector(use('name')).click();
  assert.match($('metadata-comparison').textContent,/My pending title.*Sunrise/);
  assert.equal(window.eagleMobileTakeAction(),null);
  assert(window.eagleMobileBack());
  assert($('detail').open && $('metadata-preview').hidden);
  assert.equal($('field-name').value,'My pending title');
  $('field-annotation').value='Unsubmitted note';
  $('field-annotation').oninput();
  assert.equal(fields.querySelector(use('annotation')),null);
  fields.querySelector(use('name')).click();
  $('metadata-cancel').click();
  await inspect();await inspect();
  assert.equal(window.eagleMobileTakeAction(),null);
  assert.equal($('field-annotation').value,'Unsubmitted note');
  fields.querySelector(use('tags')).click();
  assert.match($('metadata-comparison').textContent,/Coast · sea/);
  $('metadata-apply').click();
  const action = window.eagleMobileTakeAction();
  assert.deepEqual(action,{kind:'inline-edit',ids:['LOCAL'],field:'tags',observed:['Coast'],value:['Coast','sea'],
    label:'My pending title',requestId:'1'});
  await window.eagleMobileInlineResult({requestId:action.requestId,ok:false,error:'Permission changed'});
  assert.match($('inline-feedback').textContent,/Permission changed/);
  assert.equal($('field-annotation').value,'Unsubmitted note');
  assert.equal($('field-name').value,'My pending title');
  assert(calls.every(({url,options})=>url.startsWith('/__eagle_mobile/')||url==='/api/offline/snapshot'));
});

test('Late file results, unsafe values and stale permission or edit baselines cannot trigger a write',async t=>{
  const {$,fields,inspect,update,responses,panel} = await setup(t);
  await update({editing:true});
  const delayed = Promise.withResolvers();
  responses.next = delayed.promise;
  const read = inspect();
  assert.equal(panel.dataset.status,'loading');
  await inspect();
  delayed.resolve(embedded);
  await read;
  assert.equal(fields.children.length,0);
  for(const state of ['unsupported','malformed','unavailable']) {
    responses.next = {...embedded,status:state};
    await inspect();
    assert.equal(panel.dataset.status,state);
    assert.equal(fields.children.length,0);
    await inspect();
  }
  responses.next={status:'partial',values:{name:'../illegal',url:'javascript:alert(1)',annotation:'File note'}};
  await inspect();
  assert.equal(panel.dataset.status,'partial');
  assert.match(fields.textContent,/Not available in file/);
  assert.doesNotMatch(fields.textContent,/javascript/);
  assert.equal(fields.querySelectorAll('[data-metadata-use]').length,1);
  fields.querySelector(use('annotation')).click();
  const stale=$('metadata-apply').onclick;
  await update({edits:{LOCAL:{patch:{annotation:'Newer note'}}},editRevision:2});
  assert($('metadata-preview').hidden);
  stale({preventDefault(){}});
  assert.equal(window.eagleMobileTakeAction(),null);
  fields.querySelector(use('annotation')).click();
  await update({editing:false});
  assert($('metadata-preview').hidden);
  assert.equal(fields.querySelectorAll('[data-metadata-use]').length,0);
  assert.equal(window.eagleMobileTakeAction(),null);
});
