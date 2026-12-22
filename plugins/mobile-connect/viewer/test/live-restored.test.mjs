import test from 'node:test';
import assert from 'node:assert/strict';
import {createLiveRestoredApi,sortProjection,mergeRestoredOrder} from '../public/live-restored.mjs';
import {sortCatalog} from '../public/offline-sort.mjs';
import {readFilter,makePredicate} from '../public/search.mjs';
import {mediaAsset} from '../public/navigation.mjs';
import {gifGallerySource} from '../public/preferences.mjs';
const row=(id,name,extra={})=>({id,name,ext:'jpg',tags:[],folders:[],importedAt:100,modifiedAt:100,rating:0,size:1,width:10,height:10,...extra});
function fixture(){
 const active=[row('A','Alpha',{rating:4,importedAt:100}),row('C','Charlie',{rating:2,importedAt:300}),row('D','Delta',{tags:['live'],importedAt:400})];
 const local=[row('B','Bravo',{tags:['local'],folders:['F'],importedAt:200,rating:3,ext:'gif'}),row('C','Stale local Charlie',{importedAt:10}),row('H','Hidden')];
 const calls=[];
 const api=async url=>{calls.push(url);const u=new URL(url,'https://eagle.invalid'),p=u.searchParams;
  if(u.pathname==='/api/catalog')return {folders:[],tags:['live'],total:active.length};
  if(u.pathname==='/api/item-ids'){const key=p.get('sort')||'import-desc',rows=sortCatalog(active.filter(makePredicate(readFilter(p))),key);return {ids:rows.map(x=>x.id),...(p.has('restoredSortRows')?{sortRows:rows.map(x=>sortProjection(x,key))}:{})}}
  if(u.pathname==='/api/items-by-id')return {items:(p.get('ids')||'').split(',').map(id=>active.find(x=>x.id===id)).filter(Boolean)};
  throw Error('Unexpected '+url);
 };
 return {active,local,calls,api,snapshot:{items:local,folders:[{id:'P',name:'Parent',parentId:null},{id:'F',name:'Folder',parentId:'P'}]}};
}
test('connected All Media includes restored local media, pages and sorts without duplicates; remote data wins',async()=>{
 const f=fixture(),o=await createLiveRestoredApi(f.snapshot,f.api,new Set(['H','D']));
 assert.deepEqual([...o.ids],['B']);
 for(const sort of ['name-asc','name-desc','rating-desc','import-desc','size-desc','resolution-asc','type-asc','modified-desc']){
  const expected=sortCatalog([f.active[0],f.active[1],f.local[0]],sort).map(x=>x.id);
  assert.deepEqual((await o.api('/api/item-ids?sort='+sort)).ids,expected);
  assert.deepEqual((await o.api('/api/items?sort='+sort+'&offset=1&limit=1')).items.map(x=>x.id),expected.slice(1,2));
 }
 const {items}=await o.api('/api/items-by-id?ids=B,C,H,A,B');assert.deepEqual(items.map(x=>x.id),['B','C','A']);assert.equal(items[0].localRestoredOnly,true);assert.equal(items[1].name,'Charlie');
 assert.equal((await o.api('/api/item/B')).localRestoredOnly,true);await assert.rejects(o.api('/api/item/H'));
});
test('restored rows remain searchable by name, tags, type and folder; local catalog folders and tags are discoverable',async()=>{
 const f=fixture(),o=await createLiveRestoredApi(f.snapshot,f.api,new Set(['H']));
 for(const filter of ['q=Bravo','include=local','type=gif','folder=F','minRating=3&maxRating=3'])assert.deepEqual((await o.api('/api/item-ids?'+filter)).ids,['B']);
 assert.deepEqual((await o.api('/api/item-ids?q=Stale')).ids,[]);
 const c=await o.api('/api/catalog');assert.equal(c.total,4);assert.deepEqual(c.tags,['live','local']);assert.deepEqual(c.folders.map(f=>[f.id,f.count]),[['F',1],['P',1]]);
});
test('a desktop restoration takes precedence on refresh and never creates a duplicate',async()=>{
 const f=fixture(),o=await createLiveRestoredApi(f.snapshot,f.api,new Set(['H']));f.active.push(row('B','Desktop restored'));
 assert.equal((await o.api('/api/items-by-id?ids=B')).items[0].name,'Desktop restored');assert(!o.ids.has('B'));
 const again=await createLiveRestoredApi(f.snapshot,f.api,new Set(['H']));assert(!again.ids.has('B'));assert.equal((await again.api('/api/item-ids')).ids.filter(x=>x==='B').length,1);
});
test('only explicit local rows use the native resource namespace; older desktop builds preserve live order',()=>{
 const local=row('B','Bravo',{ext:'gif',localRestoredOnly:true});assert.equal(mediaAsset(local,'media'),'/__eagle_mobile/restored/media/B');assert.equal(gifGallerySource(local,{gifGallery:false}),'/__eagle_mobile/restored/poster/B');assert.equal(mediaAsset(row('A','Alpha'),'thumb'),'/api/thumb/A');
 assert.deepEqual(mergeRestoredOrder({ids:['C','A']},[local],'name-asc'),['B','C','A']);
});
