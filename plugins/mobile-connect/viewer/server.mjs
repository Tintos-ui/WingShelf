import {boundedStill} from './local-ai.mjs';
import http from 'node:http';
import {open,readFile,stat,realpath,readdir} from 'node:fs/promises';
import {createReadStream} from 'node:fs';
import {randomBytes,scryptSync,timingSafeEqual,createHash} from 'node:crypto';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import os from 'node:os';
import {connectionOptions} from './connection.mjs';
import {sortCatalog} from './sort.mjs';
import {insightsProjection} from './public/library-insights.mjs';
import {sortProjection} from './public/live-restored.mjs';
import {readFilter,makePredicate} from './public/search.mjs';
import metadata from '../js/metadata.cjs';
import merged from '../js/merged-tags.cjs';
import {SyncPlans,syncCatalog,fileRevision} from './sync.mjs';
import {normalizeFolders} from './folder-tree.mjs';
import {mediaImports} from './media-import.mjs';
import {scanTrash,trashAsset,trashItem} from './trash-catalog.mjs';
import {allowTestRequest,testNetworkInterfaces} from './test-network.mjs';

const here=path.dirname(fileURLToPath(import.meta.url));
// Network enumeration may fail in restricted environments. In test mode
// this fails closed to loopback rather than crashing or allowing any subnet.
function safeInterfaces(get=os.networkInterfaces){try{return get()??{}}catch{return {}}}
const mime={jpg:'image/jpeg',jpeg:'image/jpeg',png:'image/png',gif:'image/gif',webp:'image/webp',avif:'image/avif',bmp:'image/bmp',ico:'image/x-icon',mp4:'video/mp4',webm:'video/webm',m4v:'video/mp4',mov:'video/quicktime',ogv:'video/ogg',mkv:'video/x-matroska',avi:'video/x-msvideo',flv:'video/x-flv','3gp':'video/3gpp','3g2':'video/3gpp2'};
const validId=id=>typeof id==='string' && /^[a-zA-Z0-9_-]{1,100}$/.test(id);
const strs=v=>Array.isArray(v)?v.filter(x=>typeof x==='string'):[];
const clean=x=>({id:x.id,name:String(x.name??''),annotation:String(x.annotation??''),tags:strs(x.tags),folders:strs(x.folders),ext:String(x.ext??'').toLowerCase(),width:Number(x.width)||0,height:Number(x.height)||0,size:Number(x.size)||0,rating:Number(x.star??x.rating)||0,url:typeof x.url==='string'&&/^https?:\/\//i.test(x.url)?x.url:'',mtime:Number(x.modificationTime??x.mtime)||0,importedAt:Number(x.importedAt)||null,modifiedAt:Number(x.modifiedAt??x.mtime)||null});
const kind=e=>e==='gif'?'gif':mime[e]?.startsWith('video/')?'video':mime[e]?.startsWith('image/')?'image':'other';
function fail(status,msg){throw Object.assign(new Error(msg),{status})}
const inside=(parent,child)=>{const rel=path.relative(parent,child);return rel!==''&&!rel.startsWith('..'+path.sep)&&rel!=='..'&&!path.isAbsolute(rel)};
export function createApp(config,{apiBase='http://127.0.0.1:41595',networkInterfaces=os.networkInterfaces,testMode=false,restrictLAN=false,expectedLibraryRoot=null,onAccess=null,mobile=null,ai=null,updateSource=null,metadataEditor=null,metadataScope=null,organizationBridge=null,importAdapter=null,pairedOnly=false}={}){
  const sessions=new Map(),attempts=new Map(),syncPlans=new SyncPlans();let snapshot=null,pending=null,organizationBusy=false,trashBusy=false;
  const passwordHash=Buffer.from(config.passwordHash??'','hex');
  if(!pairedOnly&&!testMode&&(passwordHash.length!==64||!config.salt))throw Error('Invalid password configuration');
  async function eagle(endpoint,params={}){
    const u=new URL('/api/'+endpoint,apiBase);for(const [k,v] of Object.entries(params))u.searchParams.set(k,String(v));
    let r,data;try{r=await fetch(u,{signal:AbortSignal.timeout(15000),redirect:'error'});data=await r.json()}catch{fail(502,'Eagle is unreachable. Start Eagle and open your library.')}
    if(!r.ok||data.status!=='success')fail(502,'Eagle API returned an error.');
    return data.data;
  }
  async function folderInfo(strict=false){
      const info=await eagle('library/info');
      if(!Array.isArray(info?.folders))fail(502,'Eagle did not return a valid folder list.');
      // /folder/list reflects native-created subfolders independently of the
      // library-info snapshot. Retain the latter's protection flags.
      let live=info.folders;
      try{
        const rows=await eagle('folder/list');
        if(Array.isArray(rows))live=rows;
        else if(strict)fail(502,'Invalid live destination folders.');
      }catch(error){if(strict)throw error}
      return normalizeFolders(info.folders,live);
  }
  // Import access requires the managed worker's private adapter, never a
  // raw SDK object, request option or public transport capability.
  const imports=mediaImports({
    mobile, libraryRoot:expectedLibraryRoot, adapter:importAdapter, folderInfo,
    invalidate:async()=>{snapshot=null;if(pending)await pending.catch(()=>{});snapshot=null}
  });
  async function catalog(force=false){
    if(!force&&snapshot&&Date.now()-snapshot.time<60000)return snapshot;
    if(pending)return pending;
    pending=(async()=>{
      // A desktop switch can race the worker shutdown. Never cache a catalog
      // collected across a change of the active, authorized native library.
      if(metadataScope)await metadataScope();
      const {blocked,folders}=await folderInfo();
      const allowed=new Set(folders.map(f=>f.id));
      const items=new Map();let offset=0,stable=true;
      for(let page=0;page<2000;page++){
        const rows=await eagle('item/list',{limit:200,offset,orderBy:'-CREATEDATE'});
        if(metadataScope)await metadataScope();
        if(!Array.isArray(rows))fail(502,'Invalid Eagle item list.');
        for(const x of rows){
          if(!validId(x?.id)||x.isDeleted)continue;
          // Repeated rows across pages can indicate a moving catalog. The
          // gallery still deduplicates, but analysis cannot assert exact totals.
          if(items.has(x.id)){stable=false;continue}
          if(x.folders!=null&&(!Array.isArray(x.folders)||!x.folders.every(validId))){stable=false;continue}
          if(strs(x.folders).some(f=>blocked.has(f)||!allowed.has(f)))continue;
          items.set(x.id,clean(x));
        }
        if(rows.length<200)break;
        if(page===1999)fail(502,'Library exceeds the prototype limit of 400,000 items.');
        offset+=rows.length;
      }
      const tags=[...new Set([...items.values()].flatMap(x=>x.tags))].sort((a,b)=>a.localeCompare(b));
      snapshot={time:Date.now(),items,folders,blocked,tags,stable,ordered:new Map()};return snapshot;
    })().finally(()=>pending=null);
    return pending;
  }
  async function item(id){
    if(!validId(id))fail(404,'Not found.');
    const c=await catalog();if(!c.items.has(id))fail(404,'Not found.');
    const x=await eagle('item/info',{id});
    if(x?.id!==id||x.isDeleted||strs(x.folders).some(f=>c.blocked.has(f)))fail(404,'Not found.');
    return clean(x);
  }
  async function resolveMedia(id){
    const x=await item(id);
    const raw=await eagle('item/thumbnail',{id});
    if(typeof raw!=='string'||!path.isAbsolute(raw))fail(404,'Eagle did not provide a file path.');
    const dir=path.dirname(raw),images=path.dirname(dir),root=path.dirname(images);
    if(path.basename(dir)!==id+'.info'||path.basename(images).toLowerCase()!=='images'||!root.toLowerCase().endsWith('.library'))fail(404,'Unknown Eagle file structure.');
    const realRoot=await realpath(root),realImages=await realpath(images),realDir=await realpath(dir);
    if(expectedLibraryRoot&&path.relative(expectedLibraryRoot,realRoot)!=='')fail(404,'The authorized library has changed.');
    if(!inside(realRoot,realImages)||!inside(realImages,realDir)||path.basename(realDir)!==id+'.info')fail(404,'Invalid library path.');
    const files=await readdir(dir,{withFileTypes:true});
    const expected=x.name+'.'+x.ext;
    const originals=files.filter(f=>f.isFile()&&path.extname(f.name).toLowerCase()==='.'+x.ext&&!/_thumbnail$/i.test(path.parse(f.name).name));
    const exact=files.find(f=>f.isFile()&&f.name.toLowerCase()===expected.toLowerCase());
    const original=exact?.name??(originals.length===1?originals[0].name:null);
    async function variant(mode){
    const thumb=mode!=='media';
    if(!mime[x.ext]&&!thumb)fail(415,'File format is not supported by the browser.');
    let name=thumb&&x.ext!=='gif'?path.basename(raw):original;
    if(mode==='poster'){
      // Prefer a small real still preview. Never preload a full animated GIF or video.
      const base=original?path.parse(original).name:x.name;
      const candidates=[path.basename(raw),...files.filter(f=>f.isFile()&&[base.toLowerCase()+'_thumbnail',String(original??'').toLowerCase()+'_thumbnail'].includes(path.parse(f.name).name.toLowerCase())).map(f=>f.name)];
      name=candidates.find(n=>files.some(f=>f.isFile()&&f.name===n)&&/\.(?:jpe?g|png|webp|avif)$/i.test(n));
      if(!name)fail(404,'No static preview available.');
    }
    if(!name||!files.some(f=>f.isFile()&&f.name===name)||!mime[path.extname(name).slice(1).toLowerCase()])name=original;
    if(!name||!mime[path.extname(name).slice(1).toLowerCase()])fail(404,'Media item not found.');
    const file=await realpath(path.join(dir,name));
    if(!inside(realDir,file))fail(404,'Invalid file path.');
    return {file,type:mime[path.extname(name).slice(1).toLowerCase()],
      ...(mode==='poster'?{original:!original||name===original||!/_thumbnail$/i.test(path.parse(name).name)}:{})};
    }
    return {item:x,variant};
  }
  async function mediaFile(id,mode){return (await resolveMedia(id)).variant(mode)}
  const headers={'X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','X-Frame-Options':'DENY','Content-Security-Policy':"default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; media-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'",'Cache-Control':'no-store'};
  function json(res,status,data,extra={}){res.writeHead(status,{'Content-Type':'application/json; charset=utf-8',...extra});res.end(JSON.stringify(data))}
  async function body(req,max=4096){const chunks=[];let size=0;for await(const chunk of req){size+=chunk.length;if(size>max)fail(413,'Request is too large.');chunks.push(chunk)}try{return JSON.parse(Buffer.concat(chunks).toString('utf8'))}catch{fail(400,'Invalid request.')}}
  function authenticated(req){const token=(req.headers.cookie??'').match(/(?:^|;\s*)eagle_session=([a-f0-9]{64})(?:;|$)/)?.[1];const expiry=sessions.get(token);if(expiry>Date.now())return token;if(token)sessions.delete(token);return null}
  function streamFile(req,res,file,type,s,extra={},handle=null){
      if(handle){const release=()=>handle.close().catch(()=>{});res.once('finish',release);res.once('close',release)}
      const range=req.headers.range;let start=0,end=s.size-1,status=200;
      if(range){const m=/^bytes=(\d*)-(\d*)$/.exec(range);if(!m||(!m[1]&&!m[2])){res.writeHead(416,{'Content-Range':'bytes */'+s.size});return res.end()}
        if(!m[1])start=Math.max(0,s.size-Number(m[2]));else {start=Number(m[1]);if(m[2])end=Math.min(end,Number(m[2]));}
        if(!Number.isSafeInteger(start)||!Number.isSafeInteger(end)||start>=s.size||start>end){res.writeHead(416,{'Content-Range':'bytes */'+s.size});return res.end()}status=206;
      }
      const h={...extra,'Content-Type':type,'Accept-Ranges':'bytes','Content-Length':Math.max(0,end-start+1)};
      if(status===206)h['Content-Range']=`bytes ${start}-${end}/${s.size}`;
      res.writeHead(status,h);if(req.method==='HEAD'||s.size===0)return res.end();
      const stream=handle?handle.createReadStream({start,end,autoClose:false}):createReadStream(file,{start,end});stream.on('error',()=>res.destroy());res.on('close',()=>stream.destroy());stream.pipe(res);
  }
  return http.createServer(async(req,res)=>{
    for(const [k,v] of Object.entries(headers))res.setHeader(k,v);
    try{
      const u=new URL(req.url,'http://localhost'),route=u.pathname,method=req.method;
      if((testMode||restrictLAN)&&!allowTestRequest({remoteAddress:req.socket.remoteAddress,localPort:req.socket.localPort,host:req.headers.host,fetchSite:req.headers['sec-fetch-site'],pathname:route,interfaces:safeInterfaces(networkInterfaces)}))fail(403,'This connection service is available only on the local network.');
      if(method==='POST'&&req.headers.origin&&req.headers.origin!=='http://'+req.headers.host)fail(403,'Cross-origin request blocked.');
      if(route==='/api/mobile/pair'&&method==='POST'&&mobile){
        if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
        const b=await body(req);
        if(metadataScope)await metadataScope();
        return json(res,200,mobile.pair(b?.code,b?.name));
      }
      const mobileAuth=mobile?.authenticate(req)??{present:false,device:null};
      const checkAccess=async()=>{
        if(!mobileAuth.device)return;
        if(metadataScope)await metadataScope();
        if(mobile.authenticate(req).device?.id!==mobileAuth.device.id)fail(401,'Device not paired.');
      };
      if(route==='/api/mobile/status'&&method==='GET'&&mobile){
        if(!mobileAuth.device)fail(401,'Device not paired.');
        await checkAccess();
        return json(res,200,{...mobile.status(mobileAuth.device),importSupported:!!imports,metadataEditing:!!metadataEditor,metadataSync:true,tagCatalog:true,tagOrganization:!!organizationBridge});
      }
      if(route.startsWith('/api/mobile/import/')){
        if(!mobileAuth.device||!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
        if(!imports)fail(501,'Check mobile editing and import access in Connect. Your file remains on the device.');
        const match=route.match(/^\/api\/mobile\/import\/(upload|status|reconcile)\/([a-f0-9]{64})$/);
        const operation=route==='/api/mobile/import/prepare'?'prepare':match?.[1];
        if(!operation||method!==(operation==='status'?'GET':'POST'))fail(404,'Unknown import endpoint.');
        await checkAccess();
        let input;
        if(operation==='prepare'){
          if(!/^application\/json(?:;|$)/i.test(req.headers['content-type']??''))fail(415,'JSON expected.');
          input=await body(req,768000);
        }
        if(operation==='reconcile' && (req.headers['content-length']!=='0'||req.headers['transfer-encoding']))
          fail(400,'Expected an empty reconciliation request.');
        const result=await imports({operation,id:match?.[2]??input?.id,input,request:req,
          deviceId:mobileAuth.device.id,checkAccess,disconnected:()=>res.destroyed});
        await checkAccess();
        return json(res,200,result);
      }
      if(route.startsWith('/api/mobile/update/')){
        if(!mobileAuth.device)fail(401,'Device not paired.');
        if(!updateSource||method!=='GET')fail(404,'Update unavailable.');
        if(route==='/api/mobile/update/status')return json(res,200,updateSource.status());
        if(route==='/api/mobile/update/apk'){
          const apk=updateSource.apk(u.searchParams.get('version'),u.searchParams.get('sha256'));
          if(!apk)fail(404,'Update unavailable.');
          res.writeHead(200,{'Content-Type':'application/vnd.android.package-archive','Content-Length':apk.length,'Cache-Control':'no-store'});return res.end(apk);
        }
        fail(404,'Unknown update endpoint.');
      }
      if(route.startsWith('/api/mobile/sync/')){
        if(!mobileAuth.device)fail(401,'Device not paired.');
        mobile.touch(mobileAuth.device);
        const device=mobileAuth.device.id;
        if(route==='/api/mobile/sync/local-ai'){
          if(method!=='POST'||!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??'')||req.headers.origin)fail(401,'Native device required.');
          if(!ai?.allowed(device)||!metadataScope||!expectedLibraryRoot||!pairedOnly)fail(403,'Local AI is disabled.');
          if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
          const input=await body(req,40000),cancel=new AbortController();
          if(res.destroyed)return;
          res.once('close',()=>cancel.abort());
          async function checkItem(id,signal){
            await checkAccess();
            signal.throwIfAborted();
            const {folders,blocked}=await folderInfo();
            signal.throwIfAborted();
            const current=await eagle('item/info',{id});
            const visible=new Set(folders.map(f=>f.id));
            if(current?.id!==id||current.isDeleted||!Array.isArray(current.folders)||
              !current.folders.every(f=>visible.has(f)&&!blocked.has(f)))fail(404,'Item unavailable.');
            await checkAccess();
          }
          async function readPreview(id,signal){
            const fresh=await catalog(true);
            if(!['jpg','jpeg','png'].includes(fresh.items.get(id)?.ext))fail(404,'Preview unavailable.');
            signal.throwIfAborted();
            await checkAccess();
            signal.throwIfAborted();
            const {file,type,original}=await mediaFile(id,'poster');
            signal.throwIfAborted();
            if(!['image/jpeg','image/png'].includes(type))fail(415,'Unsupported preview.');
            const handle=await open(file,'r');
            try{
              const info=await handle.stat();
              if(!info.isFile()||info.size<8||info.size>524288)fail(413,'Preview unavailable.');
              const bytes=Buffer.alloc(info.size);
              if((await handle.read(bytes,0,bytes.length,0)).bytesRead!==bytes.length)fail(409,'Preview changed.');
              signal.throwIfAborted();
              if(!boundedStill(bytes))fail(415,'Unsupported preview.');
              return {bytes,original};
            }finally{await handle.close()}
          }
          try{
            const result=await ai.run(device,input,checkAccess,cancel.signal,readPreview,checkItem);
            if(!res.destroyed)return json(res,200,result);
            return;
          }catch(e){
            if(res.destroyed)return;
            fail([400,401,403,404,409,413,415,422,429].includes(e.status)?e.status:503,'Local AI unavailable.');
          }
        }
        if(route==='/api/mobile/sync/metadata'&&method==='POST'){
          if(!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
          if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
          if(metadataScope)await metadataScope();
          const b=await body(req,40000);
          if(!Array.isArray(b?.ids)||b.ids.length>100||b.ids.some(id=>!validId(id)))fail(400,'Invalid media selection.');
          const c=await catalog(b.refresh===true);
          const fresh=await folderInfo(),visible=new Set(fresh.folders.map(f=>f.id));
          if(metadataScope)await metadataScope();
          return json(res,200,{items:[...new Set(b.ids)].map(id=>c.items.get(id)).filter(x=>x&&x.folders.every(f=>visible.has(f))),...(b.folders===true?{folders:fresh.folders}:{})});
        }
        if(route==='/api/mobile/sync/edit-context'&&method==='POST'){
          if(!metadataEditor)fail(403,'Editing is disabled on the desktop.');
          if(!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
          if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
          if(metadataScope)await metadataScope();
          const b=await body(req),{folders,blocked}=await folderInfo();
          if(!validId(b?.id))fail(400,'Invalid item.');
          const x=await eagle('item/info',{id:b.id});
          if(!x||x.id!==b.id||x.isDeleted||strs(x.folders).some(f=>blocked.has(f)||!folders.some(y=>y.id===f)))fail(404,'Item is unavailable.');
          if(expectedLibraryRoot){
            const raw=await eagle('item/thumbnail',{id:b.id});
            if(!metadata.insideLibrary(expectedLibraryRoot,raw,b.id))fail(404,'Item is outside the authorized library.');
          }
          if(metadataScope)await metadataScope();
          return json(res,200,{item:{id:x.id,...metadata.metadata(x)},folders});
        }
        if(route==='/api/mobile/sync/edit'&&method==='POST'){
          if(!metadataEditor)fail(403,'Editing is disabled on the desktop.');
          if(!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
          if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
          const edit=metadata.validate(await body(req,768000));
          const {folders,blocked}=await folderInfo(),allowed=new Set(folders.map(f=>f.id));
          const x=await eagle('item/info',{id:edit.id});
          if(!x||x.id!==edit.id||x.isDeleted||strs(x.folders).some(f=>blocked.has(f)||!allowed.has(f)))fail(404,'Item is unavailable.');
          if(edit.patch.folders?.some(f=>!allowed.has(f)))fail(403,'A folder is unavailable or protected.');
          if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
          // The parent validates again against the actual native Item and library path.
          // This flag is computed here, never supplied by the device. It
          // controls whether a canonical spelling may reveal a catalog name.
          const result=await metadataEditor({...edit,tagCatalogVisible:blocked.size===0},[...allowed]);
          snapshot=null;
          if(pending)await pending.catch(()=>{});
          snapshot=null;
          return json(res,200,result);
        }
        if((route==='/api/mobile/sync/organization'&&['GET','POST'].includes(method))||(route==='/api/mobile/sync/organization/preview'&&method==='POST')){
          let operation;
          if(!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
          if(!organizationBridge)fail(501,'Tag management requires an updated desktop plugin.');
          if(metadataScope)await metadataScope();
          if(method==='POST'){
            if(!metadataEditor)fail(403,'Editing is disabled on the desktop.');
            if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
            const command=await body(req,512000);
            if(!command||typeof command.op!=='string'||command.op.startsWith('trash-')&&command.op!=='trash-move'||['list','tag-merge-preview','tag-split-preview','tag-split-finish'].includes(command.op))fail(400,'Invalid tag operation.');
            if(organizationBusy)fail(409,'Another organization operation is running.');
            organizationBusy=true;
            try{
            const c=await catalog(true),fresh=await folderInfo(),allowed=new Set(fresh.folders.map(f=>f.id));
            const visible=[...new Set([...c.items.values()].filter(x=>x.folders.every(id=>allowed.has(id))).flatMap(x=>x.tags))];
            if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
            const global=c.blocked.size===0&&fresh.blocked.size===0&&[...c.items.values()].every(row=>row.folders.every(id=>allowed.has(id)));
            if(command.op==='tag-merge-many'){
              if(!global)fail(403,'Global changes are unavailable while protected folders exist.');
              const validation=await organizationBridge({...command,op:'tag-merge-preview'},visible,global);
              if(typeof validation.target==='string')command.target=validation.target;
              const sources=new Set(command.sources),matched=[...c.items.values()].filter(row=>row.tags.some(t=>sources.has(t)));
              const fingerprint=createHash('sha256').update(JSON.stringify([command.sources,command.target,validation.existing,validation.prior||[],matched.map(row=>[row.id,row.tags.filter(t=>sources.has(t)||t===command.target).sort()]).sort((a,b)=>a[0].localeCompare(b[0]))])).digest('hex');
              if(route.endsWith('/preview'))return json(res,200,{fingerprint,affected:matched.length,sourceCount:sources.size,existing:validation.existing,sources:command.sources,target:command.target});
              if(command.fingerprint!==fingerprint||command.affected!==matched.length)fail(409,'The tag catalog changed. Preview the merge again.');
              if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
              operation=await organizationBridge({...command,expectedExisting:validation.existing},visible,global);
            }else if(command.op==='tag-split'){
              if(!global)fail(403,'Global changes are unavailable while protected folders exist.');
              const record=await organizationBridge({op:'tag-split-preview',target:command.target},visible,true);
              const matched=[...c.items.values()].filter(row=>row.tags.includes(record.target));
              const changes=matched.map(row=>({id:row.id,base:{tags:row.tags},patch:{tags:merged.splitTags(row.tags,record.target,record.replacement)}})).filter(row=>!metadata.equal(row.base.tags,row.patch.tags));
              for(const edit of changes)metadata.validate(edit);
              const fingerprint=createHash('sha256').update(JSON.stringify([record,matched.map(row=>[row.id,[...row.tags].sort()]).sort((a,b)=>a[0].localeCompare(b[0]))])).digest('hex');
              if(route.endsWith('/preview'))return json(res,200,{...record,fingerprint,affected:matched.length,changed:changes.length});
              if(command.fingerprint!==fingerprint||command.affected!==matched.length)fail(409,'Affected items changed. Preview the split again.');
              let applied=0;
              const deadline=Date.now()+75000;
              try{
                for(const edit of changes){
                  if(res.destroyed||Date.now()>deadline)fail(409,'Split paused to keep the connection responsive.');
                  if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
                  const live=await folderInfo(),liveAllowed=new Set(live.folders.map(f=>f.id));
                  if(live.blocked.size)fail(403,'Protected folders appeared during split.');
                  const result=await metadataEditor({...edit,tagCatalogVisible:true},[...liveAllowed]);
                  if(result?.status!=='saved')fail(409,'An item changed during the split.');
                  applied++;
                }
                snapshot=null;if(pending)await pending.catch(()=>{});snapshot=null;
                const after=await catalog(true),live=await folderInfo(),liveAllowed=new Set(live.folders.map(f=>f.id));
                if(after.blocked.size||live.blocked.size||[...after.items.values()].some(row=>!row.folders.every(id=>liveAllowed.has(id))||row.tags.includes(record.target)&&!metadata.equal(row.tags,merged.splitTags(row.tags,record.target,record.replacement))))fail(409,'The library changed. Preview the remaining split.');
                if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
                operation=await organizationBridge({op:'tag-split-finish',target:record.target,constituents:record.constituents},visible,true);
              }catch(error){operation={ok:false,appliedCount:applied,error:'Split stopped: '+error.message+'. Refresh and preview the remaining items.'}}
            }else if(command.op==='tag-remove-media'){
              if(!global)fail(403,'Global changes are unavailable while protected folders exist.');
              const tags=command.tags;
              if(!Array.isArray(tags)||tags.length<1||tags.length>20||new Set(tags).size!==tags.length||tags.some(t=>typeof t!=='string'||!t||t.length>256||!visible.includes(t)))fail(400,'Choose 1–20 assigned tags with their exact spelling.');
              const chosen=new Set(tags),matched=[...c.items.values()].filter(row=>row.tags.some(t=>chosen.has(t)));
              const changes=matched.map(row=>({id:row.id,base:{tags:row.tags},patch:{tags:row.tags.filter(t=>!chosen.has(t))}}));
              for(const edit of changes)metadata.validate(edit);
              const fingerprint=createHash('sha256').update(JSON.stringify([tags,matched.map(row=>[row.id,[...row.tags].sort()]).sort((a,b)=>a[0].localeCompare(b[0]))])).digest('hex');
              if(route.endsWith('/preview'))return json(res,200,{tags,fingerprint,affected:changes.length});
              if(command.fingerprint!==fingerprint||command.affected!==changes.length)fail(409,'Affected items changed. Preview the removal again.');
              let appliedCount=0;const deadline=Date.now()+75000;
              try{
                for(const edit of changes){
                  if(res.destroyed||Date.now()>deadline)fail(409,'Removal paused to keep the connection responsive.');
                  if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
                  const live=await folderInfo(),liveAllowed=new Set(live.folders.map(f=>f.id));
                  if(live.blocked.size)fail(403,'Protected folders appeared during removal.');
                  const result=await metadataEditor({...edit,tagCatalogVisible:true},[...liveAllowed]);
                  if(result?.status!=='saved')fail(409,'An item changed during removal.');
                  appliedCount++;
                }
                operation={ok:true,appliedCount};
              }catch(error){operation={ok:false,appliedCount,error:'Removal stopped: '+error.message+'. Refresh and preview remaining items.'}}
            }else if(command.op==='trash-move'){
               if(route.endsWith('/preview')||!global)fail(403,'Trash operations require the unrestricted live library.');
               if(!Array.isArray(command.ids)||!command.ids.length||command.ids.length>100||new Set(command.ids).size!==command.ids.length||command.ids.some(id=>!validId(id)||!c.items.has(id)))fail(400,'Select 1–100 available media items.');
               operation=await organizationBridge({op:'trash-move',ids:command.ids,allowedFolderIds:[...allowed]},visible,global);
             }else if(command.op==='folder-create'||command.op==='folder-save'){
              if(route.endsWith('/preview')||!global)fail(403,'Folder editing requires the unrestricted live library.');
              const parent=command.parentId??null;
              if(parent!==null&&!allowed.has(parent))fail(403,'Parent folder is unavailable.');
              if(command.op==='folder-save'){
                const row=fresh.folders.find(f=>f.id===command.id);
                if(!row||row.parentId!==parent||row.name!==command.base?.name||row.description!==command.base?.description)fail(409,'Folder changed. Refresh and retry.');
              }
              operation=await organizationBridge({...command,parentId:parent,allowedFolderIds:[...allowed]},visible,global);
              snapshot=null;if(pending)await pending.catch(()=>{});snapshot=null;
              const updated=await folderInfo();
              if(!updated.folders.some(f=>f.id===operation.id&&f.parentId===parent&&f.name===command.name&&f.description===command.description))fail(409,'Folder changes could not be verified. Refresh before retrying.');
            }else{
              if(route.endsWith('/preview'))fail(400,'Invalid preview request.');
              operation=await organizationBridge(command,visible,global);
            }
            snapshot=null;if(pending)await pending.catch(()=>{});snapshot=null;
            }finally{organizationBusy=false}
          }
          const c=await catalog(method==='POST'||u.searchParams.get('refresh')==='1'),fresh=await folderInfo(),allowed=new Set(fresh.folders.map(f=>f.id)),counts=Object.create(null);
          for(const row of c.items.values())if(row.folders.every(id=>allowed.has(id)))for(const t of new Set(row.tags))counts[t]=(counts[t]||0)+1;
          const org=await organizationBridge({op:'list'},Object.keys(counts),c.blocked.size===0&&fresh.blocked.size===0&&[...c.items.values()].every(row=>row.folders.every(id=>allowed.has(id))));
          for(const t of org.tags||[])if(typeof t==='string'&&!Object.hasOwn(counts,t))counts[t]=0;
          const result={...org,counts,...(operation?{operation}:{})};if(Buffer.byteLength(JSON.stringify(result))>4*1024*1024)fail(413,'Tag organization exceeds 4 MiB.');
          return json(res,200,result);
        }
        if(route==='/api/mobile/sync/tags'&&method==='GET'){
          if(!/^Bearer [a-f0-9]{64}$/.test(req.headers.authorization??''))fail(401,'Native device credentials required.');
          if(metadataScope)await metadataScope();
          const c=await catalog(u.searchParams.get('refresh')==='1');
          if(metadataScope)await metadataScope();
          const tags=c.tags;
          if(Buffer.byteLength(JSON.stringify({tags}),'utf8')>4*1024*1024)fail(413,'Tag catalog exceeds 4 MiB.');
          return json(res,200,{tags});
        }
        if(route==='/api/mobile/sync/catalog'&&method==='GET'){
          const c=await catalog(true);
          await checkAccess();
          return json(res,200,syncCatalog(c,ext=>Boolean(mime[ext])));
        }
        if(route==='/api/mobile/sync/plan'&&method==='POST'){
          if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
          const selection=await body(req,1500000),c=await catalog(true);
          await checkAccess();
          const p=syncPlans.create(device,c,selection,ext=>Boolean(mime[ext]));
          return json(res,200,{planId:p.id,total:p.rows.length,estimatedBytes:p.estimatedBytes,folders:p.folders});
        }
        if(route==='/api/mobile/sync/page'&&method==='GET'){
          const p=syncPlans.get(u.searchParams.get('plan'),device);
          const offset=Number(u.searchParams.get('offset'));
          if(!Number.isSafeInteger(offset)||offset<0||offset>p.rows.length)fail(400,'Invalid page.');
          const page=p.rows.slice(offset,offset+20),rows=[],skipped=[];
          // Modest concurrency to keep Eagle responsive on large libraries.
          for(let i=0;i<page.length;i+=4){
            const group=await Promise.all(page.slice(i,i+4).map(async row=>{
              try{
                const r=await resolveMedia(row.id),files={};
                if(!p.matches(r.item))return {skip:row.id};
                for(const variant of ['media','thumb','poster']){
                  try{
                    const f=await r.variant(variant),v=await fileRevision(f.file,f.type);
                    if(variant==='poster'&&(v.size>2*1024*1024||!v.type.startsWith('image/')))continue;
                    if(variant==='thumb'&&!v.type.startsWith('image/'))continue;
                    files[variant]=v;
                  }catch(e){if(variant==='media'||(e.status!==404&&e.code!=='ENOENT'))throw e;}
                }
                return {item:r.item,files};
              }catch(e){if([404,415].includes(e.status)||e.code==='ENOENT')return {skip:row.id};throw e;}
            }));
            for(const r of group)if(r.skip)skipped.push(r.skip);else rows.push(r);
          }
          await checkAccess();
          return json(res,200,{rows,skipped,next:offset+page.length,total:p.rows.length});
        }
        if(route==='/api/mobile/sync/file'&&(method==='GET'||method==='HEAD')){
          const p=syncPlans.get(u.searchParams.get('plan'),device),id=u.searchParams.get('id'),variant=u.searchParams.get('variant'),revision=u.searchParams.get('revision');
          if(!p.ids.has(id)||!['media','thumb','poster'].includes(variant)||!/^([a-f0-9]{64})$/.test(revision??''))fail(404,'File is not in the sync plan.');
          const resolved=await resolveMedia(id);
          if(!p.matches(resolved.item))fail(404,'Media item is no longer in the selected folder group.');
          const f=await resolved.variant(variant),v=await fileRevision(f.file,f.type);
          if(v.revision!==revision)fail(409,'File changed during sync. Please sync again.');
          if(variant==='poster'&&(v.size>2*1024*1024||!v.type.startsWith('image/'))||variant==='thumb'&&!v.type.startsWith('image/'))fail(404,'Preview unavailable.');
          const st=await stat(f.file);
          if(st.size!==v.size)fail(409,'File changed.');
          await checkAccess();
          return streamFile(req,res,f.file,f.type,st,{ETag:'"'+v.revision+'"'});
        }
        fail(404,'Not found.');
      }
      // In production WingShelf Connect has no browser sign-in or anonymous
      // test mode. The shared web assets are only available to paired devices.
      if(pairedOnly){
        if(route==='/api/session'&&method==='GET')return json(res,200,{testMode:false,authenticated:Boolean(mobileAuth.device),...(mobileAuth.device?{paired:true}:{})});
        if(route==='/api/login'||route==='/api/logout')fail(404,'Browser access has been retired. Pair in the WingShelf Android app.');
        if(!mobileAuth.device)fail(401,'Pair in the WingShelf Android app.');
      }
      if(route==='/api/session'&&method==='GET')return json(res,200,{testMode,authenticated:mobileAuth.present?Boolean(mobileAuth.device):testMode||Boolean(authenticated(req)),...(mobileAuth.device?{paired:true}:{})});
      if(route==='/api/login'&&method==='POST'){
        if(testMode)fail(405,'Sign-in is not required in test mode.');
        if(!req.headers['content-type']?.startsWith('application/json'))fail(415,'JSON expected.');
        const now=Date.now(),ip=req.socket.remoteAddress;
        for(const [key,a] of attempts)if(a.until<now)attempts.delete(key);
        for(const [key,expiry] of sessions)if(expiry<now)sessions.delete(key);
        const a=attempts.get(ip)??{n:0,until:now+60000};
        if(a.n>=5)fail(429,'Too many attempts. Wait one minute.');
        const b=await body(req);
        if(typeof b.password!=='string'||b.password.length>512||!timingSafeEqual(scryptSync(b.password,config.salt,64),passwordHash)){
          a.n++;attempts.set(ip,a);fail(401,'Incorrect password.');
        }
        attempts.delete(ip);const token=randomBytes(32).toString('hex');sessions.set(token,now+12*3600000);
        return json(res,200,{ok:true},{'Set-Cookie':'eagle_session='+token+'; HttpOnly; SameSite=Strict; Path=/; Max-Age=43200'});
      }
      const assets={'/native-video.mjs':['native-video.mjs','text/javascript; charset=utf-8'],'/media-feed.mjs':['media-feed.mjs','text/javascript; charset=utf-8'],'/library-insights.mjs':['library-insights.mjs','text/javascript; charset=utf-8'],'/workbench.mjs':['workbench.mjs','text/javascript; charset=utf-8'],'/insights-ui.mjs':['insights-ui.mjs','text/javascript; charset=utf-8'],'/metadata-inspector.mjs':['metadata-inspector.mjs','text/javascript; charset=utf-8'],'/live-restored.mjs':['live-restored.mjs','text/javascript; charset=utf-8'],'/search.mjs':['search.mjs','text/javascript; charset=utf-8'],'/video-previews.mjs':['video-previews.mjs','text/javascript; charset=utf-8'],'/app-icon.png':['app-icon.png','image/png'],'/mobile-sync-ui.mjs':['mobile-sync-ui.mjs','text/javascript; charset=utf-8'],'/offline-api.mjs':['offline-api.mjs','text/javascript; charset=utf-8'],'/offline-sort.mjs':['offline-sort.mjs','text/javascript; charset=utf-8'],'/':['index.html','text/html; charset=utf-8'],'/app.js':['app.js','text/javascript; charset=utf-8'],'/style.css':['style.css','text/css; charset=utf-8'],'/navigation.mjs':['navigation.mjs','text/javascript; charset=utf-8'],'/gestures.mjs':['gestures.mjs','text/javascript; charset=utf-8'],'/preferences.mjs':['preferences.mjs','text/javascript; charset=utf-8'],'/fullscreen.mjs':['fullscreen.mjs','text/javascript; charset=utf-8'],'/gif.mjs':['gif.mjs','text/javascript; charset=utf-8'],'/zoom.mjs':['zoom.mjs','text/javascript; charset=utf-8'],'/gallery-order.mjs':['gallery-order.mjs','text/javascript; charset=utf-8'],'/gallery-drag.mjs':['gallery-drag.mjs','text/javascript; charset=utf-8'],'/media-wall.mjs':['media-wall.mjs','text/javascript; charset=utf-8']};
      if(method==='GET'&&assets[route]){const [f,t]=assets[route];res.writeHead(200,{'Content-Type':t});return res.end(await readFile(path.join(here,'public',f)))}
      if(mobileAuth.present&&!mobileAuth.device)fail(401,'Device pairing is no longer valid.');
      if(!pairedOnly&&!testMode&&!mobileAuth.device&&!authenticated(req))fail(401,'Please sign in.');
      if(mobileAuth.device)mobile.touch(mobileAuth.device);
      if(route==='/api/logout'&&method==='POST'){if(testMode)fail(405,'Sign-in is not required in test mode.');sessions.delete(authenticated(req));return json(res,200,{ok:true},{'Set-Cookie':'eagle_session=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0'})}
      if(method!=='GET'&&method!=='HEAD')fail(405,'Read-only access.');
      if(onAccess&&!mobileAuth.device&&method==='GET'&&/^\/api\/(catalog|items(?:-by-id)?|item-ids|item\/|media\/|thumb\/|poster\/)/.test(route)){
        res.once('finish',()=>{if(res.statusCode>=200&&res.statusCode<300)try{onAccess({address:req.socket.remoteAddress,agent:req.headers['user-agent']||'',route})}catch{}});
      }
      if(route==='/api/connection'){
        const options=connectionOptions({host:config.host??'127.0.0.1',port:req.socket.localPort,localAddress:req.socket.localAddress,interfaces:(testMode||restrictLAN)?testNetworkInterfaces(safeInterfaces(networkInterfaces)):safeInterfaces(networkInterfaces)});
        return json(res,200,{options,localOnly:options.length===0});
      }
      const trashMatch=route.match(/^\/api\/trash\/(item|media|thumb|poster)\/([a-zA-Z0-9_-]{1,100})$/);
      if((route==='/api/trash'&&method==='GET')||(trashMatch&&['GET','HEAD'].includes(method))){
        if(!mobileAuth.device||!organizationBridge||!expectedLibraryRoot)fail(403,'Connect a paired device to an updated desktop.');
        if(metadataScope)await metadataScope();
        const {blocked,folders}=await folderInfo();
        if(blocked.size)fail(403,'Trash is unavailable while protected folders exist.');
        const allowed=new Set(folders.map(f=>f.id));
        const recheck=async(rows)=>{
          if(metadataScope)await metadataScope();
          const fresh=await folderInfo(),live=new Set(fresh.folders.map(f=>f.id));
          if(fresh.blocked.size||rows.some(x=>x.folders.some(id=>!live.has(id))))fail(409,'Library permissions changed. Refresh Trash.');
          if(metadataScope)await metadataScope();
          if(!mobile.authenticate(req).device)fail(401,'Device not paired.');
        };
        if(trashMatch){
          const [,variant,id]=trashMatch;
          // Some Eagle builds omit isDeleted from item/info even for deleted
          // rows. Only an explicit false is authoritative; disk metadata must
          // independently confirm true and authorized membership each time.
          const current=await eagle('item/info',{id}).catch(()=>null);
          if(current?.id===id&&current.isDeleted===false)fail(404,'Trash item unavailable.');
          if(snapshot?.items.has(id)&&current?.isDeleted!==true)fail(404,'Trash item unavailable. Refresh Trash.');
          if(variant==='item'){
            const row=await trashItem(expectedLibraryRoot,id,allowed).catch(e=>{if(e.status)throw e;fail(404,'Trash item unavailable.');});
            await recheck([row]);return json(res,200,row);
          }
          // Use Eagle's thumbnail hint where available, but only inside the
          // exact authorized item directory; disk lookup still handles old APIs.
          const hint=variant==='media'?null:await eagle('item/thumbnail',{id}).catch(()=>null);
          const asset=await trashAsset(expectedLibraryRoot,id,allowed,variant,hint).catch(e=>{if(e.status)throw e;fail(404,'Trash media unavailable.');});
          try{
            await recheck([asset]);
            return streamFile(req,res,null,asset.type,asset.stat,{'Cache-Control':'no-store'},asset.handle);
          }catch(e){await asset.handle.close();throw e}
        }
        const offset=Number(u.searchParams.get('offset')||0);
        if(!Number.isSafeInteger(offset)||offset<0||offset>400000)fail(400,'Invalid Trash page.');
        if(trashBusy)fail(409,'Trash is already being refreshed. Retry in a moment.');
        trashBusy=true;
        try{
          const c=await catalog(true);
          if(c.blocked.size)fail(403,'Trash is unavailable while protected folders exist.');
          const result=await scanTrash(expectedLibraryRoot,new Set(c.items.keys()),allowed);
          await recheck(result.items);
          return json(res,200,{items:result.items.slice(offset,offset+120).map(({folders,...row})=>row),total:result.items.length,skipped:result.skipped,offset,more:offset+120<result.items.length});
        }finally{trashBusy=false}
      }
      if(route==='/api/insights'){
        if(method!=='GET')fail(405,'Read-only access.');
        await checkAccess();
        // Never answer from the minute-long gallery cache. Check the live
        // protection tree again after all Eagle item pages have arrived.
        const current=await catalog(true);
        try{
          const {folders}=await folderInfo(true);
          await checkAccess();
          if(!current.stable||snapshot!==current||JSON.stringify(current.folders)!==JSON.stringify(folders))
            fail(409,'Catalog changed. Refresh the library and try again.');
        }catch(error){
          if(snapshot===current)snapshot=null;
          throw error;
        }
        return json(res,200,insightsProjection(current.items.values(),current.folders));
      }
      if(route==='/api/catalog'){const c=await catalog(u.searchParams.get('refresh')==='1');await checkAccess();const folders=mobileAuth.device?syncCatalog(c,ext=>Boolean(mime[ext])).folders:c.folders.map(({parentId,...f})=>f);return json(res,200,{folders,tags:c.tags,total:c.items.size})}
      if(route==='/api/items-by-id'){
        const c=await catalog(),ids=(u.searchParams.get('ids')??'').split(',').filter(Boolean);
        if(ids.length>100||ids.some(id=>!validId(id)))fail(400,'Invalid media selection.');
        await checkAccess();
        return json(res,200,{items:[...new Set(ids)].map(id=>c.items.get(id)).filter(Boolean)});
      }
      if(route==='/api/items'||route==='/api/item-ids'){
        const c=await catalog();await checkAccess();let filter;try{filter=readFilter(u.searchParams)}catch(e){fail(400,e.message)}
        const offset=Math.max(0,parseInt(u.searchParams.get('offset'))||0),limit=Math.min(100,Math.max(1,parseInt(u.searchParams.get('limit'))||60));
        const sort=u.searchParams.get('sort')??'import-desc',cacheKey=JSON.stringify([filter,sort]);
        let ordered=c.ordered.get(cacheKey);
        if(!ordered){
          const rows=[...c.items.values()].filter(makePredicate(filter));
          ordered=sortCatalog(rows,sort);
        }else c.ordered.delete(cacheKey);
        c.ordered.set(cacheKey,ordered);
        if(c.ordered.size>4)c.ordered.delete(c.ordered.keys().next().value);
        const applied=filter.orientation.includes(':')?{appliedRatio:filter.orientation}:{};
        if(filter.field)applied.appliedField=filter.field;
        if(filter.missingSource||filter.missingDescription)
          applied.appliedMetadata={missingSource:filter.missingSource,missingDescription:filter.missingDescription};
        if(filter.maxWidth||filter.maxHeight)applied.appliedBounds={maxWidth:filter.maxWidth,maxHeight:filter.maxHeight};
        if(route==='/api/item-ids')return json(res,200,{...applied,ids:ordered.map(x=>x.id),...(mobileAuth.device&&u.searchParams.get('restoredSortRows')==='1'?{sortRows:ordered.map(x=>sortProjection(x,sort))}:{})});
        return json(res,200,{...applied,total:ordered.length,items:ordered.slice(offset,offset+limit)});
      }
      const match=route.match(/^\/api\/(item|media|thumb|poster)\/([a-zA-Z0-9_-]{1,100})$/);
      if(!match)fail(404,'Not found.');
      const [,what,id]=match;
      if(what==='item'){
        const row=await item(id);
        await checkAccess();
        return json(res,200,row);
      }
      const {file,type}=await mediaFile(id,what),s=await stat(file);
      if(!s.isFile())fail(404,'File not found.');
      if(what==='poster'&&s.size>2*1024*1024)fail(404,'Static preview is too large.');
      // Versioned original identity for the native bounded preview cache.
      // No filename, library path or credentials are exposed.
      const etag='"'+s.size.toString(16)+'-'+Math.trunc(s.mtimeMs).toString(16)+'"';
      await checkAccess();
      return streamFile(req,res,file,type,s,{ETag:etag});
    }catch(e){if(res.headersSent)return res.destroy();json(res,e.status??500,{error:e.status?e.message:'Could not read file or Eagle connection.'});}
  });
}
if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){
  console.error('WingShelf is started from the WingShelf Connect Eagle plugin. The standalone browser viewer has been retired.');
  process.exitCode=1;
}
