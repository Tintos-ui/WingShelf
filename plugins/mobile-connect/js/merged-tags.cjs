'use strict';
const fs=require('node:fs');
const path=require('node:path');
const {createHash,randomBytes}=require('node:crypto');
const {location}=require('./settings.cjs');
const {tagKey,canonicalName}=require('./tag-names.cjs');
const valid=t=>typeof t==='string'&&t.trim()===t&&t.length>0&&t.length<=256&&!/[\x00-\x1f]/.test(t);
function open(library,root=path.join(path.dirname(location()),'merged-tags')){
 if(!library||!path.isAbsolute(library))throw Error('Missing authorized library.');
 const key=createHash('sha256').update(process.platform==='win32'?path.resolve(library).toLowerCase():path.resolve(library)).digest('hex');
 const file=path.join(root,key+'.json');
 function read(){
  try{
   const bytes=fs.readFileSync(file);
   if(bytes.length>4*1024*1024)throw Error('Merge catalog too large.');
   const rows=JSON.parse(bytes);
   if(!Array.isArray(rows)||rows.some(r=>!valid(r.target)||!Array.isArray(r.constituents)||r.constituents.length<1||r.constituents.length>500||r.constituents.some(t=>!valid(t)))||new Set(rows.map(r=>r.target)).size!==rows.length)throw Error('Invalid merge catalog.');
   return rows;
  }catch(e){if(e.code==='ENOENT')return [];throw e}
 }
 function write(rows){
  const data=JSON.stringify(rows);
  if(Buffer.byteLength(data)>4*1024*1024)throw Error('Merge catalog too large.');
  fs.mkdirSync(root,{recursive:true,mode:0o700});
  const tmp=file+'.'+randomBytes(8).toString('hex')+'.tmp';
  try{fs.writeFileSync(tmp,data,{flag:'wx',mode:0o600});fs.renameSync(tmp,file)}
  finally{try{fs.unlinkSync(tmp)}catch{}}
 }
 return {
  read,
  check(){write(read())},
  add(target,parts){
   const rows=read(),prior=rows.find(r=>r.target===target);
   const constituents=[...new Set([...(prior?.constituents||[]),...parts])];
   if(!valid(target)||constituents.length>500||constituents.some(t=>!valid(t)))throw Error('Invalid merge record.');
   write([...rows.filter(r=>r.target!==target),{target,constituents}]);
  },
  rename(source,target){
   const rows=read(),old=rows.find(r=>r.target===source);
   if(!old)return;
   if(rows.some(r=>r.target===target))throw Error('Destination has a dormant merge record.');
   write(rows.map(r=>r.target===source?{...r,target}:r));
  },
  remove(target,expected){
   const rows=read(),record=rows.find(r=>r.target===target);
   if(JSON.stringify(record?.constituents)!==JSON.stringify(expected))throw Error('Merge record changed. Preview again.');
   write(rows.filter(r=>r.target!==target));
  }
 };
}
function replacement(constituents,catalog){
 const result=[];
 for(const name of constituents){
  const t=canonicalName(name,[...catalog,...result]);
  if(t===null)throw Object.assign(Error('Ambiguous tag spelling in merge record.'),{status:409});
  if(!result.some(x=>tagKey(x)===tagKey(t)))result.push(t);
 }
 return result;
}
function splitTags(tags,target,parts){
 const next=tags.filter(t=>t!==target);
 for(const t of parts)if(!next.some(x=>tagKey(x)===tagKey(t)))next.push(t);
 return next;
}
module.exports={open,replacement,splitTags};
