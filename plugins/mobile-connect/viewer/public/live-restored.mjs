// A read-only overlay for explicitly restored local originals. Eagle remains
// authoritative for IDs currently in its active catalog. Only when the local
// overlay is non-empty do we request compact sort projections from the server.
import {readFilter,makePredicate} from './search.mjs';
import {sortCatalog,sortKeys} from './offline-sort.mjs';

export function sortProjection(row,key){
  const field=(sortKeys.has(key)?key:'import-desc').split('-')[0];
  const props={name:['name'],type:['ext','name'],import:['importedAt'],modified:['modifiedAt'],rating:['rating'],size:['size'],resolution:['width','height']}[field];
  return Object.fromEntries(['id',...props].map(k=>[k,row[k]??null]));
}
export function mergeRestoredOrder(remote,local,key){
  if(!local.length)return remote.ids;
  if(!remote.ids.length)return sortCatalog(local,key).map(x=>x.id);
  // Older Connect versions cannot provide sort keys. Keep the existing live
  // order and show the marked local restores first until Connect is updated.
  if(!Array.isArray(remote.sortRows)||remote.sortRows.length!==remote.ids.length||remote.sortRows.some((x,i)=>x.id!==remote.ids[i]))return [...sortCatalog(local,key).map(x=>x.id),...remote.ids];
  const rows=remote.sortRows,valid=sortKeys.has(key)?key:'import-desc';
  // Eagle's import-date fallback uses catalog order if dates are incomplete.
  // Keep that remote order intact; put recent local restores at the new end.
  if(valid.startsWith('import-')&&[...rows,...local].some(x=>!(Number(x.importedAt)>0))){
    const ids=sortCatalog(local,valid).map(x=>x.id);
    return valid==='import-asc'?[...remote.ids,...ids]:[...ids,...remote.ids];
  }
  return sortCatalog([...rows,...local],valid).map(x=>x.id);
}
export async function createLiveRestoredApi(snapshot,request,hidden=new Set()){
  const all=await request('/api/item-ids?sort=import-desc');
  const active=new Set(all.ids),byId=new Map(snapshot.items.filter(x=>!active.has(x.id)&&!hidden.has(x.id)).map(x=>[x.id,{...x,localRestoredOnly:true}]));
  const localIds=new Set(byId.keys()),rows=()=>[...byId.values()];
  const preferLive=id=>{byId.delete(id);localIds.delete(id)};
  const localFolders=new Map(snapshot.folders.map(f=>[f.id,f]));
  async function order(params){
    const p=new URLSearchParams(params);p.delete('limit');p.delete('offset');
    const key=p.get('sort')||'import-desc',matching=rows().filter(makePredicate(readFilter(p)));
    if(matching.length)p.set('restoredSortRows','1');
    const result=await request('/api/item-ids?'+p);
    const ids=result.ids.filter(id=>!hidden.has(id)),present=new Set(ids);
    for(const id of ids)if(byId.has(id))preferLive(id);
    // Concurrent desktop restoration during a query is handled without duplicates.
    const live={ids,sortRows:result.sortRows?.filter(row=>!hidden.has(row.id))};
    return mergeRestoredOrder(live,matching.filter(row=>!present.has(row.id)),key);
  }
  async function selected(ids){
    const remoteIds=ids.filter(id=>!hidden.has(id));
    const remote=remoteIds.length?await request('/api/items-by-id?'+new URLSearchParams({ids:remoteIds.join(',')})):{items:[]};
    const map=new Map(remote.items.map(x=>[x.id,x]));for(const id of map.keys())if(byId.has(id))preferLive(id);
    return [...new Set(ids)].map(id=>byId.get(id)||map.get(id)).filter(Boolean);
  }
  function catalog(c){
    const folders=new Map(c.folders.map(f=>[f.id,{...f}]));
    for(const row of rows()){const seen=new Set();for(const id of row.folders||[]){let current=id;while(current&&!seen.has(current)){
      const existing=folders.get(current)||localFolders.get(current);if(!existing)break;seen.add(current);
      folders.set(current,{...existing,count:(folders.get(current)?.count||0)+1});current=existing.parentId;
    }}}
    return {...c,folders:[...folders.values()],tags:[...new Set([...c.tags,...rows().flatMap(row=>row.tags||[])])].sort((a,b)=>a.localeCompare(b)),total:c.total+byId.size};
  }
  return {ids:localIds,async api(url,options){
    const u=new URL(url,'https://mobile.invalid'),p=u.searchParams;
    if(options?.method&&options.method!=='GET')return request(url,options);
    if(u.pathname==='/api/catalog')return catalog(await request(url,options));
    if(u.pathname==='/api/item-ids')return {ids:await order(p)};
    if(u.pathname==='/api/items'){
      const ids=await order(p),offset=Math.max(0,parseInt(p.get('offset'))||0),limit=Math.min(100,Math.max(1,parseInt(p.get('limit'))||60));
      return {total:ids.length,items:await selected(ids.slice(offset,offset+limit))};
    }
    if(u.pathname==='/api/items-by-id')return {items:await selected((p.get('ids')||'').split(',').filter(Boolean))};
    const detail=u.pathname.match(/^\/api\/item\/([a-zA-Z0-9_-]{1,100})$/);
    if(detail&&hidden.has(detail[1]))throw Error('Media is in local Trash or excluded.');
    if(detail&&byId.has(detail[1]))return byId.get(detail[1]);
    return request(url,options);
  }};
}
