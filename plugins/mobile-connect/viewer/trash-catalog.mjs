// Read-only compatibility reader for Eagle's item metadata layout. Never
// change library files. The caller must enforce pairing and active scope.
import path from 'node:path';
import {constants} from 'node:fs';
import {lstat,realpath,readdir,open} from 'node:fs/promises';

const validId=id=>typeof id==='string'&&/^[a-zA-Z0-9_-]{1,100}$/.test(id);
const error=(status,message)=>Object.assign(Error(message),{status});
const stillTypes={jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',webp:'image/webp',avif:'image/avif',bmp:'image/bmp',ico:'image/x-icon'};
const types={...stillTypes,gif:'image/gif',mp4:'video/mp4',webm:'video/webm',m4v:'video/mp4',mov:'video/quicktime',ogv:'video/ogg',mkv:'video/x-matroska',avi:'video/x-msvideo',flv:'video/x-flv','3gp':'video/3gpp','3g2':'video/3gpp2'};
const extOf=name=>path.extname(name).slice(1).toLowerCase();
const stem=name=>path.parse(name).name.toLowerCase();
const isThumbnail=name=>/(?:^|_)(?:thumbnail|thumb)$/i.test(stem(name));
const strList=x=>Array.isArray(x)?x.filter(t=>typeof t==='string').slice(0,1000).map(t=>t.slice(0,512)):[];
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
function publicRow(x){return {id:x.id,name:String(x.name??'').slice(0,512),ext:String(x.ext??'').slice(0,32).toLowerCase(),folders:x.folders,width:Number(x.width)||0,height:Number(x.height)||0,size:Number(x.size)||0,rating:Number(x.star??x.rating)||0,modifiedAt:Number(x.modificationTime??x.mtime)||0}}
export async function trashItem(root,id,folderIds){
 const {row}=await metadata(await imagesDirectory(root),id);
 if(!row.isDeleted||!allowed(row,folderIds))throw error(404,'Trash item unavailable.');
 return {...publicRow(row),tags:strList(row.tags),annotation:String(row.annotation??'').slice(0,65536),url:typeof row.url==='string'&&/^https?:\/\//i.test(row.url)?row.url.slice(0,8192):''};
}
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
// Choose a unique original even when Eagle shortens the on-disk name. Prefer
// the existing poster matched to its actual stem, not only the display name.
// A name supplied by metadata/API is never used as a filesystem path.
export async function trashAsset(root,id,folderIds,mode,apiThumbnail){
 const images=await imagesDirectory(root),{dir,row}=await metadata(images,id);
 if(!row.isDeleted||!allowed(row,folderIds))throw error(404,'Trash item unavailable.');
 const entries=(await readdir(dir,{withFileTypes:true})).filter(e=>e.isFile()&&!e.isSymbolicLink()).map(e=>e.name);
 const ext=String(row.ext??'').toLowerCase(),name=String(row.name??'');
 const originals=entries.filter(n=>extOf(n)===ext&&!isThumbnail(n));
 const exact=entries.find(n=>extOf(n)===ext&&n.toLowerCase()===(name+'.'+ext).toLowerCase());
 const original=exact??(originals.length===1?originals[0]:null);
 const thumbnails=entries.filter(n=>n!==original&&stillTypes[extOf(n)]&&isThumbnail(n));
 const bases=[name,original?path.parse(original).name:'',original??''].filter(Boolean).map(n=>n.toLowerCase());
 const matched=thumbnails.filter(n=>bases.some(b=>[b+'_thumbnail',b+'_thumb'].includes(stem(n))));
 const apiName=typeof apiThumbnail==='string'&&path.isAbsolute(apiThumbnail)&&equal(path.dirname(apiThumbnail),dir)?path.basename(apiThumbnail):null;
 const apiPoster=apiName&&entries.includes(apiName)&&stillTypes[extOf(apiName)]&&apiName!==original&&isThumbnail(apiName)?apiName:null;
 const poster=apiPoster??(matched.length===1?matched[0]:thumbnails.length===1?thumbnails[0]:null);
 // Static posters never return a video or animated GIF. The client requests
 // the original explicitly when animation is enabled.
 const selected=mode==='media'?original:poster??(stillTypes[ext]?original:null);
 const type=selected&&types[extOf(selected)];
 if(!type)throw error(mode==='media'?415:404,'Media or preview unavailable.');
 const file=path.join(dir,selected),before=await lstat(file);
 if(!before.isFile()||before.isSymbolicLink()||!equal(file,await realpath(file)))throw error(404,'Eagle file is unavailable.');
 const handle=await open(file,constants.O_RDONLY|(constants.O_NOFOLLOW||0));
 try{
  const stat=await handle.stat();
  if(!stat.isFile()||stat.dev!==before.dev||stat.ino!==before.ino||!equal(file,await realpath(file)))throw error(404,'Eagle file is unavailable.');
  // Bound fallback gallery images. Original playback is streamed in ranges,
  // never buffered wholesale. GIF decoding has its own existing client limit.
  if(mode==='poster'&&stat.size>12*1024*1024||mode==='thumb'&&stat.size>12*1024*1024)throw error(404,'Static preview is too large. Open the media to view it.');
  const after=await metadata(images,id);
  if(!after.row.isDeleted||!allowed(after.row,folderIds))throw error(404,'Trash item unavailable.');
  return {handle,stat,type,folders:after.row.folders};
 }catch(e){await handle.close();throw e}
}
