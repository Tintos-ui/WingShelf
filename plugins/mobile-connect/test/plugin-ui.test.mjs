import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createRequire} from 'node:module';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import vm from 'node:vm';
import {EventEmitter} from 'node:events';
import {createDom} from '../viewer/test/dom-fixture.mjs';
const require=createRequire(import.meta.url);
const realStore=require('../js/settings.cjs');
const root=fileURLToPath(new URL('../',import.meta.url));
test('Eagle entry handlers: initialization, start, QR/address, paired-only dashboard, reopen, library switch, autostart scope, exit',async()=>{
 const html=await readFile(new URL('../index.html',import.meta.url),'utf8'),js=await readFile(new URL('../js/plugin.js',import.meta.url),'utf8');
 const manifest=JSON.parse(await readFile(new URL('../manifest.json',import.meta.url),'utf8'));
 assert.equal(manifest.main.serviceMode,true);assert.equal(manifest.platform,'win');assert.equal(manifest.version,'0.10.48');
 const doc=createDom(html),$=id=>doc.getElementById(id);
 // DOM fixture models a subset of browser DOM; add the standard parentElement alias.
 for(const [,id] of js.matchAll(/\$\('([^']+)'\)/g))assert($(id),'control exists: '+id);
 let current={...realStore.defaults},controller,opened='',copied='',unload,allowTest=false,confirmations=0;
 let allowAI=false;
 const calls={ai:[],starts:0,stops:0,refresh:0,disposed:0,pair:[],revoked:[]};
 const store={...realStore,load:()=>current,save:s=>(current=realStore.normalize(s))};
 const fakeInfo={pcUrl:'http://localhost:41732',eagleOnline:true,testMode:true,options:[{name:'WLAN',address:'192.0.2.21',url:'http://192.0.2.21:41732',matrix:[[true,false],[false,true]]}],clients:[{device:'Android',browser:'Chrome',ip:'192.0.2.22',lastSeen:Date.now(),requests:4}]};
 class Fake extends EventEmitter{
  constructor(worker){super();assert(worker.endsWith('managed-worker.mjs'));controller=this;this.state={phase:'stopped',message:'Off'};}
  set(state){this.state=state;this.emit('change',state)}
  start(settings,library){calls.starts++;assert.equal(settings.port,41732);assert.equal(library,path.resolve(eagle.library.path));fakeInfo.metadataEditing=realStore.sameLibrary(settings.editLibrary,library);this.set({phase:'running',message:'läuft',nodeVersion:'v26.15.1',info:fakeInfo});return Promise.resolve()}
  stop(reason){calls.stops++;this.set({phase:'stopped',message:reason||'Off'})}
  pairing(type,id){
   if(type==='allow-ai'||type==='stop-ai'){
     calls.ai.push([type,id]);
     fakeInfo.devices.find(row=>row.id===id).localAI=type==='allow-ai';
     this.set({...this.state,info:fakeInfo});
     return;
   }
   if(type==='pair'){calls.pair.push(type);fakeInfo.pairing={expires:Date.now()+180000,options:[{address:'192.0.2.21',uri:'eaglemobile://pair?host=192.0.2.21&port=41732&code='+'a'.repeat(64),matrix:[[true,false],[false,true]]}]};this.set({...this.state,info:fakeInfo})}else {calls.revoked.push(id);fakeInfo.devices=[];this.set({...this.state,info:fakeInfo})}}
  refresh(){calls.refresh++}
  dispose(){calls.disposed++}
 }
 const events={},eagle={library:{name:'Demo',path:path.resolve('Demo.library')},shell:{openExternal:async url=>{opened=url}}};
 for(const n of ['onPluginCreate','onPluginShow','onLibraryChanged','onPluginBeforeExit'])eagle[n]=f=>events[n]=f;
 // A new package and an installed package must be distinct fixtures across bumps.
 const realUpdates=require('../js/updates.cjs');
 const [major,minor,patch]=manifest.version.split('.').map(Number);
 const future=[major,minor,patch+1].join('.');
 assert.equal(realUpdates.compare(future,manifest.version)>0,true);
 assert.equal(realUpdates.compare(manifest.version,manifest.version),0);
 let updatePrefs={channel:'stable',checked:{stable:0,beta:0}},nextRelease={available:true,version:future,channel:'stable'},updateError=null;
 const mockUpdates={...realUpdates,preferences:()=>updatePrefs,savePreferences:p=>(updatePrefs=p),shouldCheck:()=>false,staged:()=>{throw Error('not staged')},boundedFile:()=>{throw Error('not installed')},readToken:async()=>'',latest:async()=>{if(updateError)throw updateError;return nextRelease}};
 const wrappedRequire=name=>name.endsWith('updates.cjs')?mockUpdates:name.endsWith('settings.cjs')?store:name.endsWith('controller.cjs')?{Controller:Fake}:require(name);
 vm.runInNewContext(js,{document:doc,eagle,require:wrappedRequire,window:{addEventListener:(name,f)=>{if(name==='unload')unload=f}},navigator:{clipboard:{writeText:async value=>{copied=value}}},console,alert:()=>{},confirm:m=>{if(m.includes('Ollama'))return allowAI;if(m.startsWith('Allow mobile editing')){confirmations++;return allowTest}return true},setTimeout,clearTimeout});
 await events.onPluginCreate({path:root});
 assert.match($('update-last-check').textContent,/Never/);assert(!$('update-check').disabled);
 await $('update-repository').click();assert.equal(opened,'https://github.com/Tintos-ui/WingShelf/releases');
 await $('update-check').click();assert.equal($('update-status').textContent,'Release v'+future+' available · stable');assert.equal($('update-feedback').dataset.state,'available');assert(!$('update-download').disabled);assert(updatePrefs.checked.stable>0);assert.doesNotMatch($('update-last-check').textContent,/Never/);
 updateError=Error('getaddrinfo ENOTFOUND api.github.com');await $('update-check').click();assert.match($('update-status').textContent,/Could not reach GitHub/);assert.equal($('update-feedback').dataset.state,'error');assert($('update-download').disabled);assert(!$('update-check').disabled);
 updateError=null;nextRelease={available:true,version:'0.10.48',channel:'stable'};await $('update-check').click();assert.equal($('update-status').textContent,'You are up to date. Current version package available for paired devices.');assert.equal($('update-feedback').dataset.state,'success');
 assert.equal(calls.starts,0,'manual start default');assert.equal($('library-name').textContent,'Demo');assert(!$('start').disabled);
 assert(!$('allow-editing').checked);assert(!$('panel-overview').hidden);assert($('panel-settings').hidden);
 $('nav-settings').click();assert(!$('panel-settings').hidden);assert($('panel-overview').hidden);
 // Permissions are saved immediately only after explicit approval.
 $('allow-editing').checked=true;$('allow-editing').onchange();assert.equal(confirmations,1);assert(!current.editLibrary);assert(!$('allow-editing').checked);
 allowTest=true;$('allow-editing').checked=true;$('allow-editing').onchange();assert.equal(confirmations,2);assert.equal(current.editLibrary,eagle.library.path);
 $('auto-start').checked=true;$('auto-start').onchange();assert(current.autoStart);
 $('nav-overview').click();await $('start').click();assert.equal(calls.starts,1);assert.equal(confirmations,2);assert(current.autoStart);assert.equal(current.autoLibrary,eagle.library.path);
 assert.equal($('edit-access').textContent,'Paired devices can edit');assert($('allow-editing').disabled);assert.equal($('status-label').textContent,'Active');assert.equal($('api-status').textContent,'Reachable');
 assert(!$('connect-active').hidden);assert.equal($('adapter').value,fakeInfo.options[0].address);assert.equal($('open-pc'),null);assert.equal($('clients-list'),null);
 $('go-devices').click();assert(!$('panel-devices').hidden);
 $('pair-create').click();assert.deepEqual(calls.pair,['pair']);assert(!$('pair-panel').hidden);assert.match($('pair-uri').value,/^eaglemobile:\/\/pair/);
 fakeInfo.devices=[{id:'dev1',name:'Pixel',lastSeen:Date.now()}];fakeInfo.pairing=null;controller.set({...controller.state,info:fakeInfo});
 assert($('pair-panel').hidden);assert.match($('devices-list').textContent,/Pixel/);
 const deviceButton=label=>$('devices-list').querySelectorAll('button').find(b=>b.textContent===label);
 deviceButton('Allow local AI').click();
 assert.deepEqual(calls.ai,[]);assert.deepEqual(calls.revoked,[]);
 allowAI=true;
 deviceButton('Allow local AI').click();
 assert.deepEqual(calls.ai,[['allow-ai','dev1']]);
 deviceButton('Stop local AI').click();
 assert.deepEqual(calls.ai,[['allow-ai','dev1'],['stop-ai','dev1']]);
 assert.deepEqual(calls.revoked,[]);
 deviceButton('Unpair').click();assert.deepEqual(calls.revoked,['dev1']);assert($('devices-list').hidden===false);
 events.onPluginShow();assert.equal(calls.refresh,1);assert.equal(calls.stops,0);
 assert(!$('auto-start').disabled,'autostart editable while service runs');$('auto-start').checked=false;$('auto-start').onchange();assert(!current.autoStart);assert.equal(calls.stops,0);$('auto-start').checked=true;$('auto-start').onchange();assert(current.autoStart);
 eagle.library={name:'Other',path:path.resolve('Other.library')};events.onLibraryChanged();assert.equal(calls.stops,1);assert.equal(current.autoStart,false);assert.equal(current.editLibrary,'');assert.equal($('status-label').textContent,'Off');assert($('connect-active').hidden);assert.equal($('library-name').textContent,'Other');
 events.onPluginBeforeExit();unload();assert.equal(calls.disposed,1);
});
