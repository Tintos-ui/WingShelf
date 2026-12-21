// Merge the live folder endpoint with the library-info protection snapshot.
// A protected/unknown/cyclic ancestor must never grant access to descendants.
const valid=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
function flatten(list){
 const entries=new Map();
 function walk(rows,parent=null,ancestors=new Set()){
  if(!Array.isArray(rows))return;
  for(const f of rows){
   if(!valid(f?.id)||ancestors.has(f.id))continue;
   const provided=f.parentId??f.parent;
   const p=parent??(provided===null||provided===undefined||provided===''?null:provided);
   const locked=Boolean(f.password||f.isLocked||f.isPasswordProtected);
   const old=entries.get(f.id);
   entries.set(f.id,{id:f.id,name:String(f.name??''),description:String(f.description??''),parentId:p??old?.parentId??null,locked:locked||Boolean(old?.locked)});
   walk(f.children,f.id,new Set([...ancestors,f.id]));
  }
 }
 walk(list);return entries;
}
export function normalizeFolders(libraryRows,liveRows=libraryRows){
 const baseline=flatten(libraryRows),live=flatten(liveRows),blocked=new Set(),folders=[];
 // If either source flags a folder as protected, block it and its descendants.
 for(const rows of [baseline,live])for(const row of rows.values())if(row.locked)blocked.add(row.id);
 // Also preserve blocked descendants from the older library snapshot, even
 // when the live folder endpoint omits them.
 let changed=true;
 while(changed){changed=false;for(const f of baseline.values())if(blocked.has(f.parentId)&&!blocked.has(f.id)){blocked.add(f.id);changed=true}}
 const children=new Map();
 for(const row of live.values()){
  const parent=row.parentId;
  if(!children.has(parent))children.set(parent,[]);
  children.get(parent).push(row);
 }
 const visited=new Set();
 function visit(parent,depth,locked){
  for(const row of children.get(parent)??[]){
   if(visited.has(row.id))continue;visited.add(row.id);
   const denied=locked||blocked.has(row.id);
   if(denied)blocked.add(row.id);
   else {const {locked:_,...f}=row;folders.push({...f,depth});}
   visit(row.id,depth+1,denied);
  }
 }
 visit(null,0,false);
 for(const id of live.keys())if(!visited.has(id))blocked.add(id);
 return {blocked,folders:folders.filter(f=>!blocked.has(f.id))};
}
