'use strict';
// Only supported metadata fields may cross the privileged Eagle bridge.
const path=require('path');
const {addedTags}=require('./tag-names.cjs');
const id=v=>typeof v==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(v);
const fields=['name','annotation','tags','rating','url','folders'];
const err=(status,message)=>Object.assign(new Error(message),{status});
const equal=(a,b)=>Array.isArray(a)&&Array.isArray(b)?JSON.stringify([...a].sort())===JSON.stringify([...b].sort()):a===b;
function metadata(x){
  return {name:String(x.name??''),annotation:String(x.annotation??''),tags:Array.isArray(x.tags)?[...x.tags]:[],rating:Number(x.star??x.rating)||0,url:String(x.url??''),folders:Array.isArray(x.folders)?[...x.folders]:[]};
}
function value(k,v){
  if(k==='rating')return Number.isInteger(v)&&v>=0&&v<=5;
  if(k==='tags'||k==='folders')return Array.isArray(v)&&v.length<=500&&new Set(v).size===v.length&&v.every(x=>k==='folders'?id(x):typeof x==='string'&&x.trim().length>0&&x.length<=256&&!/[\x00-\x1f]/.test(x));
  if(typeof v!=='string')return false;
  if(k==='name')return v.length<=240&&v.trim()===v&&v.length>0&&!/[\\/:*?"<>|\x00-\x1f]/.test(v)&&!/[. ]$/.test(v)&&!/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(v);
  if(k==='annotation')return v.length<=65536&&!v.includes('\0');
  if(k==='url')return v.length<=4096&&(v===''||/^https?:\/\/[^\s]+$/i.test(v));
  return false;
}
function validate(request){
  if(!request||!id(request.id)||!request.base||!request.patch||typeof request.patch!=='object'||Array.isArray(request.patch)||typeof request.base!=='object'||Array.isArray(request.base))throw err(400,'Invalid edit.');
  const keys=Object.keys(request.patch);
  if(!keys.length||keys.length>fields.length||Object.keys(request.base).length!==keys.length||keys.some(k=>!fields.includes(k)||!Object.prototype.hasOwnProperty.call(request.base,k)||!value(k,request.patch[k])))throw err(400,'Invalid metadata field or value.');
  // A legacy desktop value may not pass modern mobile validation; it can still
  // be used as the expected baseline without ever being written back.
  for(const k of keys){const v=request.base[k];if(k==='rating'?typeof v!=='number':k==='tags'||k==='folders'?!Array.isArray(v)||v.length>2000||v.some(x=>typeof x!=='string'||x.length>4096):typeof v!=='string'||v.length>131072)throw err(400,'Invalid baseline.');}
  const edit={id:request.id,base:request.base,patch:request.patch};
  if(request.expectedFolders!==undefined){
    if(!value('folders',request.expectedFolders)||keys.includes('folders'))throw err(400,'Invalid folder precondition.');
    edit.expectedFolders=request.expectedFolders;
  }
  return edit;
}
function plan(current,request,allowed){
  const r=validate(request),conflicts=[],changes={};
  if(current.folders.some(f=>!allowed.has(f))||r.patch.folders?.some(f=>!allowed.has(f)))throw err(403,'A folder is unavailable or protected.');
  if(r.expectedFolders&&!equal(current.folders,r.expectedFolders))return {conflicts:['folders'],changes};
  for(const [k,v] of Object.entries(r.patch)){
    if(equal(current[k],v))continue; // safe retry after lost acknowledgement
    if(!equal(current[k],r.base[k]))conflicts.push(k);
    else changes[k]=v;
  }
  return {conflicts,changes};
}
function insideLibrary(root,file,id){
  if(typeof file!=='string'||!path.isAbsolute(file))return false;
  const rel=path.relative(path.resolve(root),path.resolve(file));
  const parts=rel.split(path.sep);
  return parts.length===3&&parts[0].toLowerCase()==='images'&&parts[1]===id+'.info'&&parts[2]!==''&&parts[2]!=='..';
}
async function applyEdit({api,request,allowedFolders,libraryRoot,isAuthorized}){
  const r=validate(request),allowed=new Set(allowedFolders);
  if(!isAuthorized())throw err(403,'Editing is not enabled for this library.');
  const item=await api.item.getById(r.id);
  if(!isAuthorized()||!item||item.id!==r.id||item.isDeleted||!insideLibrary(libraryRoot,item.filePath,r.id))throw err(404,'Item is unavailable in the authorized library.');
  const current=metadata(item);
  if(current.folders.some(f=>!allowed.has(f))||r.patch.folders?.some(f=>!allowed.has(f)))throw err(403,'A folder is unavailable or protected.');
  // Resolve only new assignments. Existing case variants remain untouched
  // unless explicitly removed, and conflict baselines retain exact spelling.
  if(r.patch.tags?.some(t=>!r.base.tags.includes(t))){
    const catalog=typeof api.tag?.get==='function'?await api.tag.get():[];
    if(!Array.isArray(catalog))throw err(502,'Invalid tag catalog.');
    if(!isAuthorized())throw err(403,'Editing is no longer authorized.');
    const names=catalog.map(t=>typeof t==='string'?t:t?.name).filter(t=>typeof t==='string');
    r.patch={...r.patch,tags:addedTags(r.base.tags,r.patch.tags,current.tags,names,request.tagCatalogVisible===true)};
  }
  // Linked items may have moved during a batch, including during tag lookup.
  const p=plan(metadata(item),r,allowed);
  if(p.conflicts.length)return {status:'conflict',current,fields:p.conflicts};
  if(Object.keys(p.changes).length){
    if(!isAuthorized())throw err(403,'Editing is no longer authorized.');
    for(const [k,v] of Object.entries(p.changes))item[k==='rating'?'star':k]=v;
    if(await item.save()!==true)throw err(502,'Eagle could not save the changes.');
  }
  if(!isAuthorized())throw err(409,'Library changed during the edit. Reconnect and verify.');
  const saved=await api.item.getById(r.id);
  if(!saved||saved.isDeleted||!insideLibrary(libraryRoot,saved.filePath,r.id)||!isAuthorized())throw err(409,'Could not verify the saved item.');
  const after=metadata(saved),unverified=Object.keys(r.patch).filter(k=>!equal(after[k],r.patch[k]));
  if(r.expectedFolders&&!equal(after.folders,r.expectedFolders))unverified.push('folders');
  if(unverified.length)return {status:'conflict',current:after,fields:unverified};
  return {status:'saved',current:after};
}
module.exports={metadata,validate,plan,applyEdit,fields,equal,insideLibrary};
