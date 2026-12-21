'use strict';
const validId=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
const validName=name=>typeof name==='string'&&name.trim()===name&&name.length>0&&name.length<=240&&!/[\x00-\x1f]/.test(name);
const fail=(status,message)=>{throw Object.assign(Error(message),{status})};
function supported(api){return typeof api.folder?.getById==='function'&&typeof api.folder?.create==='function'&&typeof api.folder?.createSubfolder==='function'}
async function applyFolder({api,request,isAuthorized,sameScope}){
 const authorize=()=>{if(!sameScope()||!isAuthorized())fail(403,'Folder editing is no longer authorized.')};
 authorize();
 if(!supported(api))fail(501,'Folder editing requires a newer Eagle build.');
 if(!validName(request.name)||typeof request.description!=='string'||request.description.length>10000||request.description.includes('\0'))fail(400,'Invalid folder name or description.');
 const available=new Set(request.allowedFolderIds||[]),parent=request.parentId??null;
 const get=async id=>{
  if(!validId(id)||!available.has(id))fail(403,'Folder is unavailable.');
  const f=await api.folder.getById(id);authorize();
  if(!f||f.id!==id||f.password||f.isLocked||f.isPasswordProtected)fail(403,'Folder is unavailable or protected.');
  return f;
 };
 if(parent!==null)await get(parent);
 authorize();
 let created;
 if(request.op==='folder-create'){
  const props={name:request.name,description:request.description};
  created=parent===null?await api.folder.create(props):await api.folder.createSubfolder(parent,props);
  if(!validId(created?.id)||available.has(created.id))fail(502,'Folder creation was not confirmed.');
 }else if(request.op==='folder-save'){
  const current=await get(request.id);
  if(current.name!==request.base?.name||String(current.description??'')!==request.base?.description)fail(409,'Folder changed. Refresh and retry.');
  if(typeof current.save!=='function')fail(501,'Folder editing is unavailable.');
  authorize();current.name=request.name;current.description=request.description;
  if(await current.save()===false)fail(502,'Eagle did not save the folder.');
  created=current;
 }else fail(400,'Unknown folder operation.');
 authorize();
 const saved=await api.folder.getById(created.id);authorize();
 if(!saved||saved.name!==request.name||String(saved.description??'')!==request.description)fail(502,'Folder changes could not be verified.');
 return {ok:true,id:saved.id};
}
module.exports={supported,applyFolder};
