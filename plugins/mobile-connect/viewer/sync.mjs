import {createHash,randomBytes} from 'node:crypto';
import {stat} from 'node:fs/promises';
const cap=50_000, planLife=60*60_000;
const err=(status,message)=>Object.assign(new Error(message),{status});
export function syncCatalog(c,isSupported){
  // One marker per folder, reused for each supported row. Keep markers
  // separate from API data and stop at repeated ancestors, including cycles.
  const summary=new Map(c.folders.map(f=>[f.id,{row:{...f,count:0,bytes:0},seen:0}]));
  let total=0,bytes=0;
  for(const x of c.items.values()){
    if(!isSupported(x.ext))continue;
    const size=Math.max(0,x.size||0);
    total++;bytes+=size;
    for(const id of x.folders){
      let entry=summary.get(id);
      while(entry&&entry.seen!==total){
        entry.seen=total;
        entry.row.count++;
        entry.row.bytes+=size;
        entry=summary.get(entry.row.parentId);
      }
    }
  }
  return {folders:Array.from(summary.values(),entry=>entry.row),total,bytes,maxItems:cap};
}
const validId=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
function ids(value,max){
  if(!Array.isArray(value)||value.length>max||value.some(id=>!validId(id)))throw err(400,'Invalid sync selection.');
  return new Set(value);
}
export function selectSyncRows(c,selection,supported){
  if(typeof selection?.all!=='boolean')throw err(400,'Invalid folder selection.');
  const known=new Map(c.folders.map(f=>[f.id,f]));
  const chosen=ids(selection.folders,500),excluded=ids(selection.excludeFolders??[],500);
  const individual=ids(selection.items??[],5000),excludedItems=ids(selection.excludeItems??[],5000);
  if(individual.size+excludedItems.size>5000)throw err(413,'More than 5,000 individual media rules.');
  // Formerly selected folders may have been deleted. Keep a safe empty
  // result rather than implicitly expanding the selection.
  if(!selection.all&&!chosen.size&&!individual.size&&!excludedItems.size&&!excluded.size)throw err(400,'Select valid folders or media.');
  if(!selection.all&&chosen.size&&[...chosen].some(id=>!known.has(id)))throw err(400,'Select valid folders.');
  const included=new Set();
  for(const f of c.folders){
    const inherited=f.parentId?included.has(f.parentId):selection.all;
    if(!excluded.has(f.id)&&(chosen.has(f.id)||inherited))included.add(f.id);
  }
  const matches=x=>!excludedItems.has(x.id)&&(individual.has(x.id)||(x.folders.length?x.folders.some(id=>included.has(id)):selection.all));
  const rows=[...c.items.values()].filter(x=>supported(x.ext)&&matches(x));
  if(rows.length>cap)throw err(413,'More than 50,000 media items selected. Sync a smaller selection.');
  const visible=new Set(included);
  // Individual media need their real folders too, and ancestors for navigation.
  for(const x of rows)for(const id of x.folders)if(known.has(id))visible.add(id);
  for(const id of [...visible]){let parent=known.get(id)?.parentId;while(parent&&known.has(parent)&&!visible.has(parent)){visible.add(parent);parent=known.get(parent).parentId;}}
  const folders=c.folders.filter(f=>visible.has(f.id));
  return {rows,folders,included,all:selection.all,matches,estimatedBytes:rows.reduce((n,x)=>n+Math.max(0,x.size||0),0)};
}
export async function fileRevision(file,type){
  const s=await stat(file,{bigint:true});
  if(!s.isFile()||s.size<=0n||s.size>BigInt(Number.MAX_SAFE_INTEGER))throw err(404,'File unavailable.');
  // Size and high-resolution file timestamps detect normal replacements without hashing the entire library.
  const revision=createHash('sha256').update(JSON.stringify([file,type,String(s.size),String(s.mtimeNs),String(s.ctimeNs)])).digest('hex');
  return {revision,size:Number(s.size),type};
}
export class SyncPlans{
  constructor(now=Date.now){this.now=now;this.plans=new Map();}
  create(device,c,selection,supported){
    const s=selectSyncRows(c,selection,supported),id=randomBytes(24).toString('hex'),now=this.now();
    for(const [key,p] of this.plans)if(p.expires<=now||p.device===device)this.plans.delete(key);
    // Keep at most eight active sync snapshots per local PC.
    if(this.plans.size>=8)throw err(429,'Too many simultaneous sync operations. Try again later.');
    const plan={...s,id,device,expires:now+planLife,ids:new Set(s.rows.map(x=>x.id))};this.plans.set(id,plan);
    return plan;
  }
  get(id,device){
    const p=this.plans.get(id);if(!p||p.device!==device||p.expires<=this.now())throw err(404,'Sync expired. Start again.');
    p.expires=this.now()+planLife;return p;
  }
}
