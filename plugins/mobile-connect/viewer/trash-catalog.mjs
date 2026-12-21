// Read-only compatibility reader for Eagle's item metadata layout. Never
// change library files. The caller must enforce pairing and active scope.
import path from 'node:path';
import {constants} from 'node:fs';
import {lstat,realpath,readdir,open} from 'node:fs/promises';

const validId=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
const error=(status,message)=>Object.assign(Error(message),{status});
const types={jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',avif:'image/avif'};
const equal=(a,b)=>path.relative(a,b)==='';
async function exactDirectory(dir){
 const s=await lstat(dir);
 if(!s.isDirectory()||s.isSymbolicLink()||!equal(dir,await realpath(dir)))throw error(404,'Eagle directory is not available.');
 return dir;
}
async function imagesDirectory(root){
 if(typeof root!=='string'||!path.isAbsolute(root)||!root.toLowerCase().endsWith('.library'))throw error(501,'Trash requires an authorized Eagle library.');
 await exactDirectory(root);
 return exactDirectory(path.join(root,'images'));
}
async function boundedRead(file,max){
 // Reject redirects and special files. Validate the actual opened handle and
 // bound every read, including if Eagle updates the file concurrently.
 const info=await lstat(file);
 if(!info.isFile()||info.isSymbolicLink()||info.size>max||!equal(file,await realpath(file)))throw error(404,'Eagle file is unavailable.');
 const f=await open(file,constants.O_RDONLY|(constants.O_NOFOLLOW||0));
 try{
  const s=await f.stat();
  if(!s.isFile()||s.size>max||!equal(file,await realpath(file)))throw error(404,'Eagle file is unavailable.');
  const bytes=Buffer.alloc(s.size+1);
  const {bytesRead}=await f.read(bytes,0,bytes.length,0);
  if(bytesRead!==s.size)throw error(409,'Eagle file changed. Refresh.');
  return bytes.subarray(0,bytesRead);
 }finally{await f.close()}
}
async function metadata(images,id){
 if(!validId(id))throw error(404,'Invalid item.');
 const dir=await exactDirectory(path.join(images,id+'.info'));
 const row=JSON.parse((await boundedRead(path.join(dir,'metadata.json'),2*1024*1024)).toString('utf8'));
 if(!row||row.id!==id||typeof row.isDeleted!=='boolean'||!Array.isArray(row.folders)||row.folders.some(f=>!validId(f)))throw error(404,'Unrecognized item metadata.');
 return {dir,row};
}
const allowed=(row,ids)=>row.folders.every(id=>ids.has(id));
function publicRow(x){return {id:x.id,name:String(x.name??'').slice(0,512),ext:String(x.ext??'').slice(0,32).toLowerCase(),folders:x.folders,modifiedAt:Number(x.modificationTime??x.mtime)||0}}
export async function scanTrash(root,activeIds,folderIds){
 const images=await imagesDirectory(root),entries=await readdir(images,{withFileTypes:true});
 const missing=entries.filter(e=>e.name.endsWith('.info')&&validId(e.name.slice(0,-5))&&!activeIds.has(e.name.slice(0,-5)));
 if(missing.length>400000)throw error(413,'Trash scan exceeds the library limit.');
 const items=[];let skipped=0;
 // An updated live catalog excludes active IDs; only missing IDs require disk
 // inspection. No media data is read here, including on very large libraries.
 const deadline=Date.now()+45000;
 for(let i=0;i<missing.length;i+=16){
  if(Date.now()>deadline)throw error(503,'Trash scan timed out. Refresh when Eagle is idle.');
  const group=await Promise.all(missing.slice(i,i+16).map(async entry=>{
   try{
    if(!entry.isDirectory()||entry.isSymbolicLink())throw Error('Unsupported directory');
    const {row}=await metadata(images,entry.name.slice(0,-5));
    if(!row.isDeleted)return null;
    if(!allowed(row,folderIds))throw Error('Unknown folder membership');
    return publicRow(row);
   }catch{skipped++;return null}
  }));
  items.push(...group.filter(Boolean));
 }
 items.sort((a,b)=>b.modifiedAt-a.modifiedAt||a.name.localeCompare(b.name)||a.id.localeCompare(b.id));
 return {items,skipped};
}
export async function trashPreview(root,id,folderIds){
 const images=await imagesDirectory(root),{dir,row}=await metadata(images,id);
 if(!row.isDeleted||!allowed(row,folderIds))throw error(404,'Trash item unavailable.');
 const entries=await readdir(dir,{withFileTypes:true});
 const ext=String(row.ext??'').toLowerCase(),name=String(row.name??'');
 const candidates=entries.filter(e=>e.isFile()&&!e.isSymbolicLink()&&types[path.extname(e.name).slice(1).toLowerCase()]);
 const thumbnails=candidates.filter(e=>/_thumbnail$/i.test(path.parse(e.name).name));
 const preview=thumbnails.find(e=>[name+'_thumbnail',name+'.'+ext+'_thumbnail'].map(s=>s.toLowerCase()).includes(path.parse(e.name).name.toLowerCase()))||
  (thumbnails.length===1?thumbnails[0]:null)||
  (types[ext]?candidates.find(e=>e.name.toLowerCase()===(name+'.'+ext).toLowerCase()):null);
 if(!preview)throw error(404,'No static preview available.');
 const type=types[path.extname(preview.name).slice(1).toLowerCase()],bytes=await boundedRead(path.join(dir,preview.name),5*1024*1024);
 // Verify membership/status again after the read; never serve active media
 // through the separate Trash route.
 const after=await metadata(images,id);
 if(!after.row.isDeleted||!allowed(after.row,folderIds))throw error(404,'Trash item unavailable.');
 return {type,bytes,folders:after.row.folders};
}
