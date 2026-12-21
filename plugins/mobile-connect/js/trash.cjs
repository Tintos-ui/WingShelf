'use strict';
// Only supported Eagle item methods: no file writes or permanent deletion.
const valid=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
const fail=(status,message)=>{throw Object.assign(Error(message),{status})};
async function applyTrash({api,request,globalAllowed,isAuthorized,sameScope}){
 const scope=()=>{if(!sameScope())fail(409,'Authorized library changed.')};
 const authorize=()=>{scope();if(!isAuthorized())fail(403,'Library editing is disabled.')};
 scope();
 if(!globalAllowed)fail(403,'Trash is unavailable while protected folders exist.');
 const allowed=new Set(request.allowedFolderIds||[]);
 const visible=x=>x&&valid(x.id)&&Array.isArray(x.folders)&&x.folders.every(id=>allowed.has(id));
 if(request.op==='trash-list'){
  // Eagle documents getAll() and the read-only isDeleted attribute, but not a
  // dedicated trash enumeration endpoint. Some builds may omit deleted rows.
  if(typeof api.item?.getAll!=='function')fail(501,'Trash listing is unavailable in this Eagle build.');
  const rows=await api.item.getAll();scope();
  if(!Array.isArray(rows))fail(502,'Invalid Eagle item list.');
  const deleted=rows.filter(x=>visible(x)&&x.isDeleted===true);
  return {items:deleted.slice(0,1000).map(x=>({id:x.id,name:String(x.name??'').slice(0,512),ext:String(x.ext??'').slice(0,32)})),total:deleted.length,limited:deleted.length>1000};
 }
 authorize();
 if(request.op!=='trash-move'||!Array.isArray(request.ids)||request.ids.length<1||request.ids.length>100||request.ids.some(id=>!valid(id))||new Set(request.ids).size!==request.ids.length)fail(400,'Invalid media selection.');
 if(typeof api.item?.getById!=='function')fail(501,'Trash requires a newer Eagle build.');
 // Validate every selected item before making any changes.
 for(const id of request.ids){
  const x=await api.item.getById(id);authorize();
  if(!visible(x)||x.id!==id||typeof x.moveToTrash!=='function')fail(403,'A selected item is unavailable or cannot be moved to Trash.');
 }
 const applied=[];
 for(const id of request.ids){
  try{
   authorize();const x=await api.item.getById(id);authorize();
   if(!visible(x)||x.id!==id)fail(403,'Item is no longer available.');
   if(!x.isDeleted){
    const accepted=await x.moveToTrash();authorize();
    if(accepted!==true){
     if(accepted===false)fail(502,'Eagle did not confirm moving the item.');
     const after=await api.item.getById(id);authorize();
     if(after?.id!==id||after.isDeleted!==true)fail(502,'Eagle has not confirmed the Trash status. Refresh before retrying.');
    }
   }
   applied.push(id);
  }catch(e){return {ok:false,appliedIds:applied,appliedCount:applied.length,error:'Trash operation stopped: '+e.message};}
 }
 return {ok:true,appliedIds:applied,appliedCount:applied.length};
}
module.exports={applyTrash};
