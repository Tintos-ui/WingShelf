import http from 'node:http';
import {mkdtemp,mkdir,copyFile,rm,writeFile} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {scryptSync,randomBytes,randomInt} from 'node:crypto';
import {createApp} from '../server.mjs';
const fixtures=path.join(path.dirname(fileURLToPath(import.meta.url)),'fixtures');
export async function makeFixture({ai=null,metadataScope=null,extra=0,testMode=false,mobileFactory=null,updateSource=null,metadataFactory=null,organizationBridge=null,importFactory=null,pairedOnly=false,protectedFolders=true,liveFolderRows=null,hideDeletedFromApi=false,omitDeletedInfoFlag=false,emulator=false,beforeEagle=null}={}){
 const root=await mkdtemp(path.join(tmpdir(),'eagle-test-')),lib=path.join(root,'Demo.library');
 const data=[
 ['MOUNTAIN','Mountain Study','mountain.jpg','jpg',480,640,'Landscape tests\nComplete second line.',['Nature'],['NATURE']],
 ['COAST','Coastal Light','coast.jpg','jpg',640,420,'A long description of the coastal light.',['Nature','Color'],['NATURE']],
 ['MOTION','Motion Study','motion.gif','gif',320,220,'Animated GIF: moving circle.',['Motion'],['MOVING']],
 ['CLIP','Video Study','clip.mp4','mp4',320,240,'Video with range playback.',['Motion'],['MOVING']],
 ['FOREST','Forest Study','forest.jpg','jpg',420,580,'Quiet forest color palette.',['Nature'],['NATURE']],
 ['LOCKED','Hidden','forest.jpg','jpg',420,580,'Secret',['Secret'],['LOCKCHILD']]
 ];
 if(!protectedFolders)data.pop();
 for(let i=0;i<extra;i++)data.push(['EXTRA'+i,'Extra '+i,'coast.jpg','jpg',640,420,'Additional page entry',['Nature'],['NATURE']]);
 const items=[],paths=new Map();
 for(const [id,name,fixture,ext,width,height,annotation,tags,folders] of data){
  const dir=path.join(lib,'images',id+'.info');await mkdir(dir,{recursive:true});
  const original=path.join(dir,name+'.'+ext);await copyFile(path.join(fixtures,fixture),original);
  let thumbnail=original;if(ext==='mp4'||ext==='gif'){thumbnail=path.join(dir,name+'_thumbnail.jpg');await copyFile(path.join(fixtures,'coast.jpg'),thumbnail)}
  paths.set(id,thumbnail);const n=items.length;items.push({id,name,ext,width,height,annotation,tags,folders,star:id==='CLIP'?5:id==='MOUNTAIN'?2:4,size:id==='CLIP'?500000:10000+n*1000,importedAt:1800000000000-n*1000,mtime:id==='MOTION'?undefined:1700000000000+n*1000,isDeleted:false});await writeFile(path.join(dir,'metadata.json'),JSON.stringify(items.at(-1)));
 }
 const calls=[];const mock=http.createServer(async(req,res)=>{
  const u=new URL(req.url,'http://localhost');calls.push([req.method,u.pathname]);let data;
  if(beforeEagle && await beforeEagle(u,res))return;
  if(u.pathname==='/api/library/info')data={folders:[{id:'NATURE',name:'Nature',children:[]},{id:'MOVING',name:'Motion',children:[]},...(protectedFolders?[{id:'LOCK',name:'Locked',password:'hash',children:[{id:'LOCKCHILD',name:'Hidden'}]}]:[])]};
  else if(u.pathname==='/api/folder/list'&&liveFolderRows)data=liveFolderRows();
  else if(u.pathname==='/api/item/list')data=(hideDeletedFromApi?items.filter(x=>!x.isDeleted):items).slice(Number(u.searchParams.get('offset'))||0,(Number(u.searchParams.get('offset'))||0)+(Number(u.searchParams.get('limit'))||200));
  else if(u.pathname==='/api/item/info'){data=items.find(x=>x.id===u.searchParams.get('id')&&(!hideDeletedFromApi||!x.isDeleted));if(data?.isDeleted&&omitDeletedInfoFlag){const {isDeleted,...rest}=data;data=rest}}
  else if(u.pathname==='/api/item/thumbnail')data=paths.get(u.searchParams.get('id'));
  res.setHeader('content-type','application/json');res.end(JSON.stringify({status:data?'success':'error',data}));
 });
 await new Promise(r=>mock.listen(0,'127.0.0.1',r));
 // Synthetic isolated test addresses and credentials, never derived from the host network.
 const salt=randomBytes(16).toString('hex'),password=randomBytes(24).toString('hex');
 const fixtureLanAddress=emulator?'10.0.2.2':[192,168,randomInt(1,255),randomInt(2,255)].join('.');
 const fixtureVpnAddress=[10,randomInt(1,255),randomInt(1,255),randomInt(2,255)].join('.');
 const mobile=mobileFactory?.(lib);
 const metadataEditor=metadataFactory?.({items,libraryRoot:lib});
 const importAdapter=importFactory?.({items,paths,libraryRoot:lib});
 const app=createApp(testMode?{host:'0.0.0.0'}:{salt,passwordHash:scryptSync(password,salt,64).toString('hex'),host:'0.0.0.0'},{ai,metadataScope,mobile,testMode,pairedOnly,restrictLAN:emulator,updateSource,metadataEditor,organizationBridge,importAdapter,expectedLibraryRoot:lib,apiBase:'http://127.0.0.1:'+mock.address().port,networkInterfaces:()=>({WLAN:[{family:'IPv4',internal:false,address:fixtureLanAddress,netmask:'255.255.255.0'}],TestVPN:[{family:'IPv4',internal:false,address:fixtureVpnAddress,netmask:'255.255.255.0'}]})});
 await new Promise(r=>app.listen(0,'127.0.0.1',r));
 return {mobile,items,paths,importAdapter,fixtureLanAddress,url:'http://127.0.0.1:'+app.address().port,apiBase:'http://127.0.0.1:'+mock.address().port,libraryRoot:lib,password,calls,close:async()=>{app.closeAllConnections();mock.closeAllConnections();await Promise.all([new Promise(r=>app.close(r)),new Promise(r=>mock.close(r))]);await rm(root,{recursive:true,force:true})}};
}
if(process.argv.includes('--serve')){const f=await makeFixture();console.log(f.url);process.on('SIGTERM',async()=>{await f.close();process.exit()})}
