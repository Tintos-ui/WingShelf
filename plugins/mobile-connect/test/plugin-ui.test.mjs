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
test('Eagle entry handlers: initialization, start, QR/address, observed browser, reopen, library switch, autostart scope, exit',async()=>{
 const html=await readFile(new URL('../index.html',import.meta.url),'utf8'),js=await readFile(new URL('../js/plugin.js',import.meta.url),'utf8');
 const manifest=JSON.parse(await readFile(new URL('../manifest.json',import.meta.url),'utf8'));
 assert.equal(manifest.main.serviceMode,true);assert.equal(manifest.platform,'win');assert.equal(manifest.version,'0.8.0');
 const doc=createDom(html),$=id=>doc.getElementById(id);
 // DOM fixture models a subset of browser DOM; add the standard parentElement alias.
 Object.defineProperty(Object.getPrototypeOf($('url')),'parentElement',{get(){return this.parentNode}});
 for(const [,id] of js.matchAll(/\$\('([^']+)'\)/g))assert($(id),'control exists: '+id);
 let current={...realStore.defaults},controller,opened='',copied='',unload,allowTest=false,confirmations=0;
 const calls={starts:0,stops:0,refresh:0,disposed:0,pair:[],revoked:[]};
 const store={...realStore,load:()=>current,save:s=>(current=realStore.normalize(s))};
 const fakeInfo={pcUrl:'http://localhost:41732',eagleOnline:true,testMode:true,options:[{name:'WLAN',address:'192.0.2.21',url:'http://192.0.2.21:41732',matrix:[[true,false],[false,true]]}],clients:[{device:'Android',browser:'Chrome',ip:'192.0.2.22',lastSeen:Date.now(),requests:4}]};
 class Fake extends EventEmitter{
  constructor(worker){super();assert(worker.endsWith('managed-worker.mjs'));controller=this;this.state={phase:'stopped',message:'Off'};}
  set(state){this.state=state;this.emit('change',state)}
  start(settings,library){calls.starts++;assert.equal(settings.port,41732);assert.equal(library,path.resolve(eagle.library.path));fakeInfo.metadataEditing=realStore.sameLibrary(settings.editLibrary,library);this.set({phase:'running',message:'läuft',nodeVersion:'v26.15.1',info:fakeInfo});return Promise.resolve()}
  stop(reason){calls.stops++;this.set({phase:'stopped',message:reason||'Off'})}
  pairing(type,id){if(type==='pair'){calls.pair.push(type);fakeInfo.pairing={expires:Date.now()+180000,options:[{address:'192.0.2.21',uri:'eaglemobile://pair?host=192.0.2.21&port=41732&code='+'a'.repeat(64),matrix:[[true,false],[false,true]]}]};this.set({...this.state,info:fakeInfo})}else {calls.revoked.push(id);fakeInfo.devices=[];this.set({...this.state,info:fakeInfo})}}
  refresh(){calls.refresh++}
  dispose(){calls.disposed++}
 }
 const events={},eagle={library:{name:'Demo',path:path.resolve('Demo.library')},shell:{openExternal:async url=>{opened=url}}};
 for(const n of ['onPluginCreate','onPluginShow','onLibraryChanged','onPluginBeforeExit'])eagle[n]=f=>events[n]=f;
 const realUpdates=require('../js/updates.cjs');let updatePrefs={channel:'stable',checked:{stable:0,beta:0}},nextRelease={available:true,version:'0.8.1',channel:'stable'},updateError=null;
 const mockUpdates={...realUpdates,preferences:()=>updatePrefs,savePreferences:p=>(updatePrefs=p),shouldCheck:()=>false,staged:()=>{throw Error('not staged')},boundedFile:()=>{throw Error('not installed')},readToken:async()=>'',latest:async()=>{if(updateError)throw updateError;return nextRelease}};
 const wrappedRequire=name=>name.endsWith('updates.cjs')?mockUpdates:name.endsWith('settings.cjs')?store:name.endsWith('controller.cjs')?{Controller:Fake}:require(name);
 vm.runInNewContext(js,{document:doc,eagle,require:wrappedRequire,window:{addEventListener:(name,f)=>{if(name==='unload')unload=f}},navigator:{clipboard:{writeText:async value=>{copied=value}}},console,confirm:m=>{if(m.startsWith('Enable password-free')){confirmations++;return allowTest}return true},setTimeout,clearTimeout});
 await events.onPluginCreate({path:root});
 assert.match($('update-last-check').textContent,/Never/);assert(!$('update-check').disabled);
 await $('update-repository').click();assert.equal(opened,'https://github.com/Tintos-ui/WingShelf/releases');
 await $('update-check').click();assert.match($('update-status').textContent,/Release v0.8.1 available/);assert.equal($('update-feedback').dataset.state,'available');assert(!$('update-download').disabled);assert(updatePrefs.checked.stable>0);assert.doesNotMatch($('update-last-check').textContent,/Never/);
 updateError=Error('getaddrinfo ENOTFOUND api.github.com');await $('update-check').click();assert.match($('update-status').textContent,/Could not reach GitHub/);assert.equal($('update-feedback').dataset.state,'error');assert($('update-download').disabled);assert(!$('update-check').disabled);
 updateError=null;nextRelease={available:true,version:'0.8.0',channel:'stable'};await $('update-check').click();assert.match($('update-status').textContent,/You are up to date/);assert.equal($('update-feedback').dataset.state,'success');
 assert.equal(calls.starts,0,'manual start default');assert.equal($('library-name').textContent,'Demo');assert(!$('start').disabled);
 assert(!$('allow-editing').checked);assert.equal($('mode').value,'password');assert(!$('password-box').hidden);assert.match($('mode-hint').textContent,/Recommended/);
 await $('start').click();assert.equal(calls.starts,0);assert.match($('settings-status').textContent,/at least 12/);
 $('auto-start').checked=true;$('auto-start').onchange();assert(!current.autoStart);assert(!$('auto-start').checked);
 $('password').value='App-specific-test-password';await $('start').click();assert.equal(calls.starts,1);assert.equal(current.mode,'password');assert(current.passwordHash);assert(!$('password').value);
 $('stop').click();assert.equal(calls.stops,1);
 $('mode').value='test';$('mode').onchange();assert.match($('mode-hint').textContent,/without signing in/);
 await $('start').click();assert.equal(confirmations,1);assert.equal(calls.starts,1);assert.equal(current.mode,'password');
 allowTest=true;await $('start').click();assert.equal(confirmations,2);assert.equal(current.mode,'test');assert.equal(calls.starts,2);
 $('stop').click();assert.equal(calls.stops,2);
 // An existing explicit password-free configuration remains usable (no repeat confirmation).
 calls.starts=0;calls.stops=0;
 $('allow-editing').checked=true;await $('save').onclick?.();await $('settings-form').onsubmit({preventDefault(){}});await new Promise(r=>setTimeout(r,10));assert.equal(current.editLibrary,eagle.library.path);
 $('auto-start').checked=true;$('auto-start').onchange();assert(current.autoStart,'checkbox immediately persisted without starting or saving');assert.equal(calls.starts,0);await $('start').click();assert.equal(calls.starts,1);assert.equal(confirmations,2);assert(current.autoStart);assert.equal(current.autoLibrary,eagle.library.path);
 assert.equal($('edit-access').textContent,'Paired devices can edit');assert($('allow-editing').disabled);assert.equal($('status-label').textContent,'Active');assert.equal($('api-status').textContent,'Reachable');assert.equal($('url').value,fakeInfo.options[0].url);
 assert(!$('connect-active').hidden);assert.match($('clients-list').textContent,/Android.*Chrome/);
 await $('copy').click();assert.equal(copied,fakeInfo.options[0].url);await $('open-pc').click();assert.equal(opened,fakeInfo.pcUrl);
 $('pair-create').click();assert.deepEqual(calls.pair,['pair']);assert(!$('pair-panel').hidden);assert.match($('pair-uri').value,/^eaglemobile:\/\/pair/);
 fakeInfo.devices=[{id:'dev1',name:'Pixel',lastSeen:Date.now()}];fakeInfo.pairing=null;controller.set({...controller.state,info:fakeInfo});
 assert($('pair-panel').hidden);assert.match($('devices-list').textContent,/Pixel/);
 $('devices-list').querySelector('button').click();assert.deepEqual(calls.revoked,['dev1']);assert($('devices-list').hidden===false);
 events.onPluginShow();assert.equal(calls.refresh,1);assert.equal(calls.stops,0);
 assert(!$('auto-start').disabled,'autostart editable while service runs');$('auto-start').checked=false;$('auto-start').onchange();assert(!current.autoStart);assert.equal(calls.stops,0);$('auto-start').checked=true;$('auto-start').onchange();assert(current.autoStart);
 eagle.library={name:'Other',path:path.resolve('Other.library')};events.onLibraryChanged();assert.equal(calls.stops,1);assert.equal(current.autoStart,false);assert.equal(current.editLibrary,'');assert.equal($('status-label').textContent,'Off');assert($('connect-active').hidden);assert.equal($('library-name').textContent,'Other');
 events.onPluginBeforeExit();unload();assert.equal(calls.disposed,1);
});
