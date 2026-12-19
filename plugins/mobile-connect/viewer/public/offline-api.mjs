// Same viewer queries over an immutable, local snapshot. No network fallback.
import {sortCatalog} from './offline-sort.mjs';
import {imageExts,videoExts} from './navigation.mjs';
export function createOfflineApi(snapshot){
  const rows=snapshot.items,folders=snapshot.folders,byId=new Map(rows.map(x=>[x.id,x]));
  const tags=[...new Set(rows.flatMap(r=>r.tags))].sort((a,b)=>a.localeCompare(b));
  const kind=e=>e==='gif'?'gif':videoExts.has(e)?'video':imageExts.has(e)?'image':'other';
  const cache=new Map();
  return function api(url,options){
    if(options?.method&&options.method!=='GET')throw Error('Offline library is read-only.');
    const u=new URL(url,'https://offline.eagle.invalid'),p=u.searchParams;
    if(u.pathname==='/api/session')return {authenticated:true,testMode:false,paired:true,offline:true};
    if(u.pathname==='/api/catalog')return {folders,tags,total:rows.length};
    if(u.pathname==='/api/connection')return {options:[],localOnly:true};
    if(u.pathname==='/api/items-by-id')return {items:[...new Set((p.get('ids')||'').split(','))].map(id=>byId.get(id)).filter(Boolean)};
    const detail=u.pathname.match(/^\/api\/item\/([a-zA-Z0-9_-]{1,100})$/);
    if(detail){const x=byId.get(detail[1]);if(!x)throw Error('Media item unavailable offline.');return x;}
    if(u.pathname==='/api/items'||u.pathname==='/api/item-ids'){
      const q=(p.get('q')||'').toLowerCase(),folder=p.get('folder'),tag=p.get('tag'),type=p.get('type')||'all',sort=p.get('sort')||'import-desc';
      const key=JSON.stringify([q,folder,tag,type,sort]);
      let ordered=cache.get(key);
      if(!ordered){
        ordered=sortCatalog(rows.filter(x=>(!folder||x.folders.includes(folder))&&(!tag||x.tags.includes(tag))&&(type==='all'||kind(x.ext)===type)&&(!q||[x.name,x.annotation,...x.tags].join(' ').toLowerCase().includes(q))),sort);
        cache.set(key,ordered);if(cache.size>4)cache.delete(cache.keys().next().value);
      }
      if(u.pathname==='/api/item-ids')return {ids:ordered.map(x=>x.id)};
      const offset=Math.max(0,parseInt(p.get('offset'))||0),limit=Math.min(100,Math.max(1,parseInt(p.get('limit'))||60));
      return {total:ordered.length,items:ordered.slice(offset,offset+limit)};
    }
    throw Error('Unavailable offline.');
  };
}
