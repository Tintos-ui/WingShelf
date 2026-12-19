import test from 'node:test';
import assert from 'node:assert/strict';
import {readOrder,saveOrder,orderedIds,mergeKnown,moveGroup,replaceFiltered} from '../public/gallery-order.mjs';
import {makeFixture} from './mock.mjs';
test('custom rank persists per browser and incorporates new imports without rearranging known IDs',()=>{
  const memory=new Map(),storage={getItem:k=>memory.get(k),setItem:(k,v)=>memory.set(k,v)};
  assert.deepEqual(readOrder(storage),[]);
  assert(saveOrder(storage,['C','A','B','A','invalid id']));
  assert.deepEqual(readOrder(storage),['C','A','B']);
  assert.deepEqual(orderedIds(['NEW','A','B','C'],readOrder(storage)),['C','A','B','NEW']);
  assert.deepEqual(mergeKnown(readOrder(storage),['A','B','C','NEW']),['C','A','B','NEW']);
  assert(!saveOrder({setItem(){throw Error('quota')}},['A']));
});
test('selected group moves in gallery order and changes only filtered positions, preserving hidden media',()=>{
  const all=['A','hidden1','B','C','hidden2','D','E','F'];
  const filtered=['A','B','C','D','E','F'];
  const moved=moveGroup(filtered,['E','B'],'D',true);
  assert.deepEqual(moved,['A','C','D','B','E','F']);
  assert.deepEqual(replaceFiltered(all,filtered,moved),['A','hidden1','C','D','hidden2','B','E','F']);
  assert.deepEqual(moveGroup(filtered,['C','A'],'E'),['B','D','A','C','E','F']);
  assert.deepEqual(moveGroup(filtered,['C','A'],'A'),filtered);
  assert.deepEqual(moveGroup(filtered,['not-present'],'A'),filtered);
});
test('all filtered IDs include unloaded pages, ordered lookup returns requested subset only, blocked items stay hidden, no writes',async()=>{
  const f=await makeFixture({extra:130,testMode:true});
  try{
    const get=async route=>{const r=await fetch(f.url+route);assert.equal(r.status,200);return r.json()};
    const {ids}=await get('/api/item-ids?folder=NATURE&sort=name-asc');
    assert.equal(ids.length,133);assert.equal(ids[0],'COAST');assert(!ids.includes('LOCKED'));
    const requested=[ids.at(-1),ids[60],ids[0],'LOCKED','UNKNOWN'];
    const {items}=await get('/api/items-by-id?'+new URLSearchParams({ids:requested.join(',')}));
    assert.deepEqual(items.map(x=>x.id),requested.slice(0,3));
    assert.equal((await fetch(f.url+'/api/items-by-id?ids=A%2F..%2FB')).status,400);
    assert.equal((await fetch(f.url+'/api/items-by-id?ids='+Array.from({length:101},(_,i)=>'A'+i).join(','))).status,400);
    assert.equal((await fetch(f.url+'/api/items-by-id',{method:'POST'})).status,405);
    assert(f.calls.every(([method])=>method==='GET'));
  }finally{await f.close()}
});
test('new ID endpoints remain behind regular login',async()=>{
  const f=await makeFixture();
  try{for(const r of ['/api/item-ids','/api/items-by-id?ids=MOTION'])assert.equal((await fetch(f.url+r)).status,401)}
  finally{await f.close()}
});

test('shuffle complete snapshot: no repeats or omissions; each repeat changes order and original custom rank is unchanged',async()=>{
  const {shuffleIds,restrictIds}=await import('../public/gallery-order.mjs');
  const ids=Array.from({length:145},(_,i)=>'ID'+i),old=[...ids];
  let seed=5;const random=()=>((seed=(seed*1664525+1013904223)>>>0)/2**32);
  const a=shuffleIds(ids,random),b=shuffleIds(a,random,a[0]);
  assert.deepEqual(ids,old);assert.equal(new Set(a).size,145);assert.deepEqual([...a].sort(),[...old].sort());
  assert.notDeepEqual(a,old);assert.notDeepEqual(b,a);assert.notEqual(b[0],a[0]);
  assert.deepEqual(shuffleIds(['A','B'],()=>.99),['B','A']);
  assert.deepEqual(shuffleIds(['A','B'],()=>.99,'B'),['A','B']);
  assert.deepEqual(shuffleIds(['A','A','B'],()=>0),['B','A']);
  assert.deepEqual(restrictIds(['C','A','B'],['X','B','C']),['B','C']);
  assert.deepEqual(restrictIds(['C','A','B'],['X','B','C'],{keepSelectionOrder:true}),['C','B']);
});
