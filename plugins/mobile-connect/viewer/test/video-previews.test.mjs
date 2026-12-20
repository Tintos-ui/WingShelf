import test from 'node:test';
import assert from 'node:assert/strict';
import {createDom} from './dom-fixture.mjs';
import {createVideoPreviews,previewPolicy} from '../public/video-previews.mjs';
import {defaults,normalizePreferences} from '../public/preferences.mjs';

test('video preview policy respects local availability and migrates gallery preferences',()=>{
 assert.equal(previewPolicy('visible',false,false),'play');
 assert.equal(previewPolicy('offline',false,true),'');
 assert.equal(previewPolicy('offline',true,false),'play');
 assert.equal(previewPolicy('static',true,false),'');
 assert.equal(previewPolicy('static',false,true),'still');
 assert.equal(normalizePreferences({}).galleryVideo,'visible');
 assert.equal(normalizePreferences({galleryVideo:'offline',galleryVideoLoop:false}).galleryVideoLoop,false);
});
test('lazy video previews cap decoders, use video originals, retain poster fallback, stop when modal or hidden',async()=>{
 const document=createDom('<html><body></body></html>');let callback,blocked=false,p={...defaults,galleryVideoLimit:"2"};
 class Observer{constructor(cb){callback=cb}observe(){}unobserve(){}}
 const manager=createVideoPreviews({document,preferences:()=>p,isLocal:id=>id==='A',blocked:()=>blocked,max:2,Observer,Mutation:null});
 const tiles=['A','B','C'].map((id,i)=>{const thumb=document.createElement('div'),image=document.createElement('img');thumb.append(image);document.body.append(thumb);manager.watch(thumb,{id,ext:i===0?'mp4':'webm'},image);return thumb});
 await Promise.resolve();assert(tiles.every(t=>!t.querySelector('video')));
 callback(tiles.map(target=>({target,isIntersecting:true,intersectionRatio:1})));await Promise.resolve();
 assert.equal(tiles[0].querySelector('video').src,'/api/media/A');assert.equal(tiles[1].querySelector('video').src,'/api/media/B');assert(!tiles[2].querySelector('video'));
 assert(tiles[0].querySelector('video').muted&&tiles[0].querySelector('video').loop);
 p={...p,galleryVideoLimit:'unlimited'};manager.refresh();assert(tiles.every(t=>t.querySelector('video')));p={...p,galleryVideoLimit:'2'};manager.refresh();assert(!tiles[2].querySelector('video'));
 tiles[0].querySelector('video').onloadeddata();assert.equal(tiles[0].querySelector('video').hidden,false);
 callback([{target:tiles[0],isIntersecting:false,intersectionRatio:0}]);await Promise.resolve();assert(!tiles[0].querySelector('video'));assert(tiles[2].querySelector('video'));
 blocked=true;manager.refresh();assert(tiles.every(t=>!t.querySelector('video')));
 blocked=false;p={...p,galleryVideo:'offline'};callback([{target:tiles[0],isIntersecting:true,intersectionRatio:1}]);await Promise.resolve();assert(tiles[0].querySelector('video'));assert(!tiles[1].querySelector('video'));
 p={...p,galleryVideo:'static'};manager.refresh();assert(!tiles[0].querySelector('video'));
 tiles[0].querySelector('img').onerror();await Promise.resolve();
 const still=tiles[0].querySelector('video');assert(still);assert(!still.autoplay);still.onloadeddata();assert(still.paused);
 still.onerror();assert(!tiles[0].querySelector('video'));assert(tiles[0].querySelector('img'));
});
