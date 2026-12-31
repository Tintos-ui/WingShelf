import test from 'node:test';
import assert from 'node:assert/strict';
import {defaults,settingsKey,sortOptions,normalizePreferences,readPreferences,savePreferences,gifGallerySource,applyVideoPreferences,folderDecoration,normalizeDecorations,normalizeHistory,galleryColumns} from '../public/preferences.mjs';
import {sortKeys} from '../sort.mjs';

test('device preferences persist, validate invalid data, and reset without touching login config',()=>{
 const map=new Map(),storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
 assert.deepEqual(readPreferences(storage),defaults);
 const value={...defaults,columns:'4',fit:'cover',sort:'rating-desc',gifGallery:false,gifDetail:false,videoAutoplay:true,videoLoop:true,videoMuted:true,videoRate:1.75};
 assert(savePreferences(storage,value));
 assert.deepEqual([...map.keys()],[settingsKey]);assert.deepEqual(readPreferences(storage),value);
 map.set(settingsKey,'{broken');assert.deepEqual(readPreferences(storage),defaults);
 map.set(settingsKey,JSON.stringify({columns:"99",fit:"stretch",sort:"unknown",gifGallery:"false",videoRate:900,videoMuted:"true",password:"secret"}));
 assert.deepEqual(readPreferences(storage),defaults);
 assert(!savePreferences({setItem(){throw Error('disabled')}},value));
 assert.deepEqual(readPreferences(undefined),defaults);
 assert.deepEqual(new Set(sortOptions.map(x=>x[0]).filter(key=>key!=='custom')),sortKeys);
 assert.deepEqual(normalizePreferences(null),defaults);
 assert(savePreferences(storage,defaults));assert.deepEqual(readPreferences(storage),defaults);
});
test('GIF gallery toggle switches to a static poster; video prefs are applied before playback',()=>{
 assert.equal(gifGallerySource({id:'MOTION',ext:'gif'},defaults),'/api/thumb/MOTION');
 assert.equal(gifGallerySource({id:'MOTION',ext:'gif'},{...defaults,gifGallery:false}),'/api/poster/MOTION');
 assert.equal(gifGallerySource({id:'FOREST',ext:'jpg'},{...defaults,gifGallery:false}),'/api/thumb/FOREST');
 const video={};applyVideoPreferences(video,{...defaults,videoAutoplay:true,videoLoop:true,videoMuted:true,videoRate:1.5});
 assert.deepEqual(video,{controls:true,playsInline:true,autoplay:true,loop:true,defaultMuted:true,muted:true,defaultPlaybackRate:1.5,playbackRate:1.5,preload:'auto'});
 applyVideoPreferences(video,defaults);assert.equal(video.loop,false);assert.equal(video.muted,false);assert.equal(video.playbackRate,1);assert.equal(video.preload,'auto');
});

test('gallery visibility choices are independent, persistent, and migrate old settings with visible defaults',()=>{
 const map=new Map(),storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
 map.set(settingsKey,JSON.stringify({columns:'3',fit:'cover',gifGallery:false}));
 const migrated=readPreferences(storage);
 assert.equal(migrated.columns,'3');assert.equal(migrated.fit,'cover');assert(!migrated.gifGallery);
 for(const key of ['showFormat','showSync','showTitle','showTags'])assert.equal(migrated[key],true);
 const prefs={...migrated,showFormat:false,showSync:false,showTitle:true,showTags:false};
 assert(savePreferences(storage,prefs));assert.deepEqual(readPreferences(storage),prefs);
 assert.equal(normalizePreferences({showFormat:'false'}).showFormat,true);
});

test('spacing and focus controls migrate and persist independently',()=>{
 const map=new Map(),storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
 assert.equal(normalizePreferences({columns:'2'}).spacing,'standard');
 assert.equal(normalizePreferences({focusControls:'bad',spacing:'bad'}).focusControls,'4');
 for(const spacing of ['standard','compact','seamless'])for(const focusControls of ['0','2','4','8','always']){
  const p={...defaults,spacing,focusControls};assert(savePreferences(storage,p));assert.deepEqual(readPreferences(storage),p);
 }
});

test('media wall timing is independent of detail focus and persists',()=>{
 const map=new Map(),storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
 assert.equal(normalizePreferences({focusControls:'8'}).wallControls,'2');
 for(const wallControls of ['0','2','4','8','always']){
  const prefs={...defaults,focusControls:'4',wallControls};
  assert(savePreferences(storage,prefs));assert.deepEqual(readPreferences(storage),prefs);
 }
 assert.equal(normalizePreferences({wallControls:'no'}).wallControls,'2');
});

test('video preview limit normalizes, persists and defaults to four',()=>{for(const n of ['1','2','4','8','16','unlimited'])assert.equal(normalizePreferences({galleryVideoLimit:n}).galleryVideoLimit,n);assert.equal(normalizePreferences({galleryVideoLimit:'999'}).galleryVideoLimit,'4')});

test('refinement preferences migrate safely and folder decoration/history use bounded allowlists',()=>{
 const prefs=normalizePreferences({columns:'3',landscapeColumns:'5',startup:'uncategorized',sidebarOrder:['trash','bad','trash'],sidebarHidden:['all','trash'],rememberHistory:false});
 assert.equal(galleryColumns(prefs,'portrait'),'3');assert.equal(galleryColumns(prefs,'landscape'),'5');
 assert.equal(galleryColumns(normalizePreferences({columns:'2'}),'landscape'),'2');
 assert.deepEqual(prefs.sidebarOrder,['trash','all','offline','untagged','uncategorized']);assert.deepEqual(prefs.sidebarHidden,['trash']);
 assert.deepEqual(folderDecoration({color:'url(foo)',symbol:'bad',pinned:'yes'}),{color:'default',symbol:'folder',pinned:false});
 const filled=normalizeDecorations({'FOLDER':{color:'blue',symbol:'camera',pinned:true},'bad/id':{}});
 assert.deepEqual(Object.keys(filled),['FOLDER']);assert.equal(filled.FOLDER.symbol,'camera');
 assert.deepEqual(normalizeHistory([' Coast ',null,'coast','',42,'Forest']),['Coast','Forest']);
 assert.equal(normalizeHistory(Array.from({length:30},(_,i)=>'query '+i)).length,20);
});

import {shortcutKeys,moveShortcut} from '../public/preferences.mjs';
test('Quick controls move by one available row without disturbing app-only slots',()=>{
 const order=['all','offline','untagged','uncategorized','trash'];
 assert.deepEqual(shortcutKeys(order,false),['all','untagged','uncategorized']);
 assert.deepEqual(moveShortcut(order,'untagged',-1,false),['untagged','offline','all','uncategorized','trash']);
 assert.deepEqual(moveShortcut(order,'all',1,true),['offline','all','untagged','uncategorized','trash']);
 assert.deepEqual(moveShortcut(order,'uncategorized',1,false),order);
 assert.deepEqual(moveShortcut(order,'offline',1,false),order);
 assert.deepEqual(order,defaults.sidebarOrder);
});
test('standalone Quick controls keep Trash and skip Offline library',()=>{
 assert.deepEqual(shortcutKeys(defaults.sidebarOrder,true,true),['all','untagged','uncategorized','trash']);
 assert.deepEqual(moveShortcut(defaults.sidebarOrder,'all',1,true,true),['untagged','offline','all','uncategorized','trash']);
});
