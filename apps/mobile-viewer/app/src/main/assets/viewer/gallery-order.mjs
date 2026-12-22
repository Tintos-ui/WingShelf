const key='eagle-mobile-viewer.custom-order.v1';
export const uniqueIds=ids=>[...new Set((Array.isArray(ids)?ids:[]).filter(id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id)))];
const orderKey=libraryKey=>libraryKey?key+':'+libraryKey:key;
export function readOrder(storage,libraryKey='',legacyLibrary=false){
  if(libraryKey===null)return [];
  try{
    let raw=storage.getItem(orderKey(libraryKey));
    // Only the pairing upgraded from single-library storage may adopt this rank.
    // Keep the original until a scoped copy exists, even after a quota failure.
    if(raw==null&&libraryKey&&legacyLibrary){
      raw=storage.getItem(key);
      if(raw!=null){
        const ids=uniqueIds(JSON.parse(raw));
        saveOrder(storage,ids,libraryKey);
        return ids;
      }
    }
    return uniqueIds(JSON.parse(raw||'[]'));
  }catch{return []}
}
export function saveOrder(storage,ids,libraryKey=''){
  if(libraryKey===null)return false;
  try{storage.setItem(orderKey(libraryKey),JSON.stringify(uniqueIds(ids)));return true}catch{return false}
}
// Retain the saved rank of known items, append newly seen IDs in import order.
export function orderedIds(ids,saved){
  const pool=new Set(ids),result=[];
  for(const id of saved)if(pool.delete(id))result.push(id);
  for(const id of ids)if(pool.delete(id))result.push(id);
  return result;
}
export function mergeKnown(saved,all){const pool=new Set(saved);return [...saved,...all.filter(id=>!pool.has(id))]}
export function moveGroup(ids,moving,target,after=false){
  const group=new Set(moving);
  if(group.has(target)||!ids.includes(target))return [...ids];
  const selected=ids.filter(id=>group.has(id));if(!selected.length)return [...ids];
  const rest=ids.filter(id=>!group.has(id)),i=rest.indexOf(target)+(after?1:0);
  rest.splice(i,0,...selected);return rest;
}
// Replace only the slots occupied by the filtered IDs, leaving the positions
// of all other (hidden/unfiltered/other-library) IDs intact.
export function replaceFiltered(all,oldIds,newIds){
  const set=new Set(oldIds),ordered=[...newIds];let i=0;
  return all.map(id=>set.has(id)?ordered[i++]:id);
}

// Shuffle the complete ID snapshot once, not the currently loaded page.
// Never mutate the input or the stored custom order.
export function shuffleIds(ids,random=Math.random,avoidFirst=null){
  const source=uniqueIds(ids),result=[...source];
  for(let i=result.length-1;i>0;i--){
    const j=Math.floor(random()*(i+1));[result[i],result[j]]=[result[j],result[i]];
  }
  if(result.length>1&&result.every((id,i)=>id===source[i]))[result[0],result[1]]=[result[1],result[0]];
  if(result.length>1&&result[0]===avoidFirst){
    const j=1+Math.floor(random()*(result.length-1));[result[0],result[j]]=[result[j],result[0]];
  }
  return result;
}
export function restrictIds(selection,matching,{keepSelectionOrder=false}={}){
  const base=uniqueIds(selection),hits=uniqueIds(matching);
  if(keepSelectionOrder){const set=new Set(hits);return base.filter(id=>set.has(id))}
  const set=new Set(base);return hits.filter(id=>set.has(id));
}
