import test from 'node:test';
import assert from 'node:assert/strict';
import {wallShuffle,resizeWall,replaceWallTile,normalizeWallSettings,createMediaWall,wallControlDelay} from '../public/media-wall.mjs';
import {createDom} from './dom-fixture.mjs';
import {readFile} from 'node:fs/promises';

test('wall random fill honors cap, uniqueness and filter, keeps fresh media preferred and shuffles the whole small pool',()=>{
  const pool=Array.from({length:70},(_,i)=>'MEDIA'+i);
  const a=wallShuffle([...pool,pool[0],'bad/id'],100,[],()=>.91);
  assert.equal(a.length,8);assert.equal(new Set(a).size,8);assert(a.every(id=>pool.includes(id)));
  const b=wallShuffle(pool,8,a,()=>.91);
  assert.equal(b.length,8);assert(b.every(id=>!a.includes(id)));
  const small=['A','B'];assert.deepEqual(wallShuffle(small,4,small,()=>0),['B','A']);
  assert.deepEqual(wallShuffle([],4),[]);
  assert.deepEqual(wallShuffle(['A'],8),['A']);
});
test('resize preserves existing slots, replacement avoids duplicates and settings reject invalid values',()=>{
  const pool=['A','B','C','D','E'];
  const up=resizeWall(pool,['B','A'],4,()=>.4);
  assert.deepEqual(up.slice(0,2),['B','A']);assert.equal(new Set(up).size,4);
  assert.deepEqual(resizeWall(pool,up,2),['B','A']);
  const replace=replaceWallTile(pool,up,'A',()=>0);
  assert.equal(replace[0],'B');assert(!up.includes(replace[1]));assert.deepEqual(replace.slice(2),up.slice(2));
  assert.deepEqual(replaceWallTile(pool,pool,'A'),pool);
  assert.deepEqual(normalizeWallSettings({count:99,columns:'7',fit:'stretch'}),{count:4,columns:'auto',fit:null});
  assert.deepEqual(normalizeWallSettings({count:8,columns:'3',fit:'cover'}),{count:8,columns:'3',fit:'cover'});
});
test('closing during metadata load prevents old response from reopening wall or attaching media',async()=>{
  const doc=createDom(await readFile(new URL('../public/index.html',import.meta.url),'utf8'));
  let resolve;
  const wall=createMediaWall({document:doc,fetchRows:()=>new Promise(r=>resolve=r),getPreferences:()=>({fit:'contain'})});
  const opening=wall.open(['A','B']);
  assert(wall.opened);wall.close();assert(!wall.opened);
  resolve([{id:'A',ext:'gif',name:'A'},{id:'B',ext:'mp4',name:'B'}]);await opening;
  assert.equal(doc.getElementById('wall-grid').children.length,0);
  assert(!doc.getElementById('app').classList.contains('wall-open'));
});
test('media wall hide timer follows preferences (immediate entry, usable tap reveal)',()=>{
 assert.equal(wallControlDelay('0'),2000);
 assert.equal(wallControlDelay('2'),2000);
 assert.equal(wallControlDelay('4'),4000);
 assert.equal(wallControlDelay('8'),8000);
 assert.equal(wallControlDelay('always'),null);
});
