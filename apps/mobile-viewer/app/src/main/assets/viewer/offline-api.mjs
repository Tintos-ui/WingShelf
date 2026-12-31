// Same viewer queries over an immutable, local snapshot. No network fallback.
import {titleKey} from './workbench.mjs';
import {insightsProjection,sourceHost} from './library-insights.mjs';
import {imageExts,videoExts} from './navigation.mjs';
import {sortCatalog} from './offline-sort.mjs';
import {readFilter,makePredicate} from './search.mjs';
export function createOfflineApi(snapshot){
  const standalone=snapshot.localLibrary===true;
  const rows=standalone?snapshot.items.map(x=>videoExts.has(x.ext)?{...x,localVideo:true}:x):snapshot.items;
  const folders=snapshot.folders,byId=new Map(rows.map(x=>[x.id,x]));
  const saved=standalone&&Array.isArray(snapshot.savedTags)?snapshot.savedTags:[];
  // Build once without flattening and copying every assignment in large libraries.
  const uniqueTags=new Set(saved);
  for(const row of rows)if(Array.isArray(row.tags))for(const tag of row.tags)uniqueTags.add(tag);
  const tags=[...uniqueTags].sort((a,b)=>a.localeCompare(b));
  const cache=new Map();
  return function api(url,options){
    if(options?.method&&options.method!=='GET')throw Error('Offline library is read-only.');
    const u=new URL(url,'https://offline.eagle.invalid'),p=u.searchParams;
    if(u.pathname==='/api/session')return {authenticated:true,testMode:false,paired:true,offline:true,...(standalone?{standalone}:null)};
    if(standalone&&u.pathname==='/api/local-animation-ids')
      return rows.filter(row=>!row.isDeleted&&['gif','webp'].includes(row.ext)).map(row=>row.id);
    if(standalone&&u.pathname==='/api/local-visual-ids')
      return rows.filter(row=>!row.isDeleted&&imageExts.has(row.ext)).map(row=>row.id);
    if(standalone&&u.pathname==='/api/local-title-index'){
      const excluded=new Set(options?.exclude),used=new Set();
      for(const row of rows)if(!excluded.has(row.id))used.add(titleKey(row.name||''));
      return used;
    }
    if(u.pathname==='/api/insights'){
      const projection=insightsProjection(rows,folders,{local:standalone});
      if(standalone){
        projection.knownTags=saved;
        // Keep the lookup inside this snapshot. It never goes over the wire.
        projection.sourceHostFor=id=>{const row=byId.get(id);return row&&!row.isDeleted?sourceHost(row.url):''};
      }
      return projection;
    }
    if(u.pathname==='/api/catalog')return {folders,tags,total:rows.length};
    if(u.pathname==='/api/connection')return {options:[],localOnly:true};
    if(u.pathname==='/api/items-by-id')return {items:[...new Set((p.get('ids')||'').split(','))].map(id=>byId.get(id)).filter(Boolean)};
    const detail=u.pathname.match(/^\/api\/item\/([a-zA-Z0-9_-]{1,100})$/);
    if(detail){const x=byId.get(detail[1]);if(!x)throw Error('Media item unavailable offline.');return x;}
    if(u.pathname==='/api/items'||u.pathname==='/api/item-ids'){
      const filter=readFilter(p),sort=p.get('sort')||'import-desc';
      const key=JSON.stringify([filter,sort]);
      let ordered=cache.get(key);
      if(!ordered){
        ordered=sortCatalog(rows.filter(makePredicate(filter)),sort);
        cache.set(key,ordered);if(cache.size>4)cache.delete(cache.keys().next().value);
      }
      if(u.pathname==='/api/item-ids')return {ids:ordered.map(x=>x.id)};
      const offset=Math.max(0,parseInt(p.get('offset'))||0),limit=Math.min(100,Math.max(1,parseInt(p.get('limit'))||60));
      return {total:ordered.length,items:ordered.slice(offset,offset+limit)};
    }
    throw Error('Unavailable offline.');
  };
}
