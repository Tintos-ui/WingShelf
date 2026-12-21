'use strict';
// All mutations go through Eagle's documented native API. No library files are written.
const {tagKey,canonicalName}=require('./tag-names.cjs');
const merged=require('./merged-tags.cjs');
const folders=require('./folder-management.cjs');
const {applyTrash}=require('./trash.cjs');
const fail=(status,message)=>{throw Object.assign(Error(message),{status})};
const colors=['red','orange','yellow','green','aqua','blue','purple','pink'];
const valid=s=>typeof s==='string'&&s.trim()===s&&s.length>0&&s.length<=256&&!/[\x00-\x1f]/.test(s);
const names=a=>Array.isArray(a)?[...new Set(a.map(t=>typeof t==='string'?t:t?.name).filter(valid))]:[];
const base=g=>({id:String(g.id??''),name:String(g.name??''),color:String(g.color??''),tags:names(g.tags)});
const same=(a,b)=>a&&b&&Array.isArray(b.tags)&&a.id===b.id&&a.name===b.name&&a.color===b.color&&JSON.stringify([...a.tags].sort())===JSON.stringify([...b.tags].sort());
async function applyOrganization({api,request,visibleTags,globalAllowed,isAuthorized,sameScope,mergeStore=null}){
 const scope=()=>{if(!sameScope())fail(409,'Authorized library changed.')};
 const authorized=()=>{scope();if(!isAuthorized())fail(403,'Library editing is disabled.')};
 scope();
 const visible=new Set(names(visibleTags)),op=request?.op;
 if(op==='trash-list'||op==='trash-move')return applyTrash({api,request,globalAllowed,isAuthorized,sameScope});
 if(op==='folder-create'||op==='folder-save'){
  if(!globalAllowed)fail(403,'Folder changes are unavailable while protected folders exist.');
  return folders.applyFolder({api,request,isAuthorized,sameScope});
 }
 if(globalAllowed&&api.tag?.get){const all=await api.tag.get();for(const t of names(all))visible.add(t);scope();}
 if(!['list','tag-rename','tag-merge','tag-merge-preview','tag-merge-many','tag-split-preview','tag-split-finish','group-create','group-save','group-delete'].includes(op))fail(400,'Unknown tag operation.');
 const groups=api.tagGroup?.get?await api.tagGroup.get():[];
 scope();
 if(!Array.isArray(groups))fail(502,'Invalid tag group catalog.');
 if(op==='list'){
  const groupRows=groups.map(base).filter(g=>g.id&&g.name).map(g=>({...g,restricted:g.tags.some(t=>!visible.has(t)),tags:g.tags.filter(t=>visible.has(t))})).filter(g=>g.tags.length||!g.restricted);
  const recent=api.tag?.getRecentTags?await api.tag.getRecentTags().catch(()=>[]):[];
  const starred=api.tag?.getStarredTags?await api.tag.getStarredTags().catch(()=>[]):[]; // Legacy clients; v0.8.8 hides tag favorites.
  scope();
  return {groups:groupRows,tags:[...visible],recent:names(recent).filter(t=>visible.has(t)),starred:names(starred).filter(t=>visible.has(t)),merged:globalAllowed&&mergeStore?mergeStore.read().filter(r=>visible.has(r.target)):[],canManage:!!api.tagGroup?.create&&isAuthorized(),globalAllowed:!!globalAllowed&&!!api.tag?.get&&isAuthorized(),batchMerge:typeof api.tag?.merge==='function',splitMerge:!!mergeStore,trashManage:!!globalAllowed&&typeof api.item?.getById==='function'&&isAuthorized(),trashList:!!globalAllowed,folderManage:!!globalAllowed&&folders.supported(api)&&isAuthorized()};
 }
 authorized();
 if(op.startsWith('tag-')){
  if(!globalAllowed)fail(403,'Global changes are unavailable while protected folders exist.');
  if(op==='tag-split-preview'||op==='tag-split-finish'){
   if(!mergeStore||!valid(request.target))fail(400,'Unknown merged tag.');
   const record=mergeStore.read().find(r=>r.target===request.target);
   if(!record)fail(409,'Merge record is unavailable.');
   if(op==='tag-split-preview')return {...record,replacement:merged.replacement(record.constituents,[...visible])};
   if(JSON.stringify(record.constituents)!==JSON.stringify(request.constituents))fail(409,'Merge record changed.');
   authorized();mergeStore.remove(record.target,record.constituents);return {ok:true};
  }
  if(op==='tag-merge-preview'||op==='tag-merge-many'){
   if(!Array.isArray(request.sources)||!request.sources.length||request.sources.length>20||request.sources.some(t=>!valid(t))||new Set(request.sources).size!==request.sources.length||!valid(request.target))fail(400,'Choose 1–20 different source tags and a distinct destination.');
   if(typeof api.tag?.get!=='function'||typeof api.tag?.merge!=='function')fail(501,'Tag merge requires a newer Eagle build.');
   const all=await api.tag.get();authorized();
   if(!Array.isArray(all))fail(502,'Invalid tag catalog.');
   const sources=request.sources,target=canonicalName(request.target,names(all));
   if(target===null)fail(409,'More than one existing tag matches. Choose its exact spelling.');
   if(sources.every(t=>t===target))fail(400,'Choose at least one other source tag.');
   const existing=all.find(t=>t.name===target);
   if(sources.some(t=>!all.some(x=>x.name===t)))fail(409,'A source tag no longer exists. Refresh and retry.');
   if(!existing&&typeof all.find(t=>t.name===sources[0])?.save!=='function')fail(501,'Creating a merged destination requires tag rename support.');
   const prior=mergeStore?.read().find(r=>r.target===target)?.constituents||[];
   if(new Set([...prior,...sources]).size>500)fail(400,'Too many constituent tags.');
   if(op==='tag-merge-preview')return {existing:!!existing,target,...(mergeStore?{prior}:{})};
   if(request.expectedExisting!==!!existing)fail(409,'Destination changed. Preview the merge again.');
   mergeStore?.check();
   const applied=[];
   for(const source of sources.filter(t=>t!==target)){
    try{
     authorized();
     const live=await api.tag.get();authorized();
     const tag=live.find(t=>t.name===source);if(!tag)fail(409,'Source tag changed.');
     const destination=live.find(t=>t.name===target);
     if(!existing&&!applied.length){
      if(live.some(t=>tagKey(String(t.name))===tagKey(target)))fail(409,'Destination appeared during merge.');
      tag.name=target;if(await tag.save()===false)fail(502,'Eagle did not save the new tag.');
     }else{
      if(destination?.name!==target)fail(409,'Destination changed during merge.');
      const result=await api.tag.merge({source,target});if(!result||result.sourceRemoved!==true)fail(502,'Eagle did not confirm the merge.');
     }
     applied.push(source);
     authorized();
     if(mergeStore)mergeStore.add(target,[source,...(sources.includes(target)?[target]:[])]);
    }catch(error){return {ok:false,applied,remaining:sources.filter(t=>t!==target&&!applied.includes(t)),error:'Merge stopped: '+error.message+'. Refresh before retrying.'}}
   }
   scope();return {ok:true,applied,remaining:[]};
  }
  const source=request.source,target=op==='tag-rename'?request.name:request.target;
  if(!valid(source)||!valid(target)||source===target||!visible.has(source))fail(400,'Invalid source or target tag.');
  if(!api.tag?.get)fail(501,'This Eagle version does not support tag management.');
  const all=await api.tag.get();if(!Array.isArray(all))fail(502,'Invalid tag catalog.');
  const tag=all.find(t=>t.name===source);if(!tag)fail(409,'Source tag no longer exists.');
  authorized();
  if(op==='tag-rename'){
   if(all.some(t=>t.name!==source&&tagKey(String(t.name))===tagKey(target)))fail(409,'Target tag exists. Use Merge instead.');
   if(typeof tag.save!=='function')fail(501,'Tag rename requires a newer Eagle build.');
   if(mergeStore?.read().some(r=>r.target===target))fail(409,'Destination has a dormant merge record.');
   mergeStore?.check();
   tag.name=target;const result=await tag.save();if(result===false)fail(502,'Eagle did not save the tag.');
   authorized();mergeStore?.rename(source,target);
  }else{
   const destination=canonicalName(target,names(all));
   if(!destination||destination===source||!visible.has(destination)||!all.some(t=>t.name===destination))fail(409,'Choose a different existing destination tag.');
   if(typeof api.tag.merge!=='function')fail(501,'Tag merge requires a newer Eagle build.');
   mergeStore?.check();
   const result=await api.tag.merge({source,target:destination});if(!result||result.sourceRemoved!==true)fail(502,'Eagle did not confirm the merge.');
   authorized();mergeStore?.add(destination,[source]);
  }
 }else{
  if(!api.tagGroup?.create)fail(501,'Tag groups require a newer Eagle build.');
  const group=groups.find(g=>String(g.id)===request.id);
  if(op!=='group-create'){
   if(!group||!same(base(group),request.base))fail(409,'Group changed. Refresh and retry.');
   if(base(group).tags.some(t=>!visible.has(t)))fail(403,'Group contains unavailable tags.');
  }
  authorized();
  if(op==='group-delete'){
   if(typeof group.remove!=='function')fail(501,'Group deletion is unavailable.');
   if(await group.remove()===false)fail(502,'Eagle did not delete the group.');
  }else{
   if(!valid(request.name)||!colors.includes(request.color)||!Array.isArray(request.tags)||request.tags.length>5000||request.tags.some(t=>!valid(t)))fail(400,'Invalid group details.');
   const members=request.tags.map(t=>canonicalName(t,visible));
   if(members.some(t=>!t||!visible.has(t)))fail(400,'Choose an available tag with its exact spelling.');
   if(groups.some(g=>g!==group&&String(g.name).toLowerCase()===request.name.toLowerCase()))fail(409,'A group with this name already exists.');
   const changes={name:request.name,color:request.color,tags:names(members)};
   if(op==='group-create'){if(!await api.tagGroup.create(changes))fail(502,'Eagle did not create the group.')}
   else{if(typeof group.save!=='function')fail(501,'Group editing is unavailable.');Object.assign(group,changes);if(await group.save()===false)fail(502,'Eagle did not save the group.')}
  }
 }
 scope();return {ok:true};
}
module.exports={applyOrganization};
