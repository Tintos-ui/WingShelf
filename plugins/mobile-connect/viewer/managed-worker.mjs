// Launched only through the private parent/child IPC channel by Eagle.
// No externally accessible administrative HTTP routes, no plaintext password.
import {createApp} from './server.mjs';
import updates from '../js/updates.cjs';
import {randomBytes} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {localAI} from './local-ai.mjs';
import {MobilePairing} from './mobile-pairing.mjs';
import {connectionOptions,qrMatrix} from './connection.mjs';
import {testNetworkInterfaces} from './test-network.mjs';
import os from 'node:os';
import path from 'node:path';
import {realpath,stat} from 'node:fs/promises';
let server=null,timer=null,started=false,closing=false,config=null,statusPending=false,mobile=null;
let editEnabled=false,editPending=null,importReserved=false;
// Scope probes only read the active native library path. Keep them independent
// of the serialized mutation slot, including on read-only connections.
const ai=localAI();
const scopePending=new Map();
function checkLibraryScope(){
 if(closing||!process.connected||scopePending.size>=128)throw Object.assign(Error('Library check unavailable.'),{status:503});
 return new Promise((resolve,reject)=>{
  const requestId=randomBytes(16).toString('hex');
  const finish=ok=>{
   clearTimeout(timeout);scopePending.delete(requestId);
   if(ok)resolve();else reject(Object.assign(Error('The authorized library is not active.'),{status:409}));
  };
  const timeout=setTimeout(()=>finish(false),3500);
  scopePending.set(requestId,finish);
  try{process.send({type:'metadata-edit',requestId,scopeOnly:true},e=>{if(e)finish(false)})}
  catch{finish(false)}
 });
}
function editBridge(request,allowedFolders,organization=false,mediaImport=false){
 if((!editEnabled&&!(organization&&['list','trash-list'].includes(request?.op)))||closing||!process.connected)throw Object.assign(Error('Desktop editing is disabled.'),{status:403});
 if(editPending||(importReserved&&!mediaImport))throw Object.assign(Error('Another edit is in progress. Try again.'),{status:429});
 return new Promise((resolve,reject)=>{
  const requestId=randomBytes(16).toString('hex');
  const timeout=setTimeout(()=>reject(Object.assign(Error('Eagle did not confirm the edit. Retry safely.'),{status:504})),mediaImport||['tag-merge-many','trash-move','trash-list'].includes(request?.op)?90000:20000);
  editPending={requestId,resolve,reject,timeout};
  try{process.send({type:'metadata-edit',requestId,request,allowedFolders,organization,mediaImport},e=>{if(e&&editPending?.requestId===requestId){clearTimeout(timeout);editPending=null;reject(e)}})}
  catch(e){clearTimeout(timeout);editPending=null;reject(e)}
 });
}
const send=message=>{if(process.connected)try{process.send(message,()=>{})}catch{}};
function close(){
 if(closing)return;closing=true;ai.close();clearInterval(timer);
 if(server){try{server.close();server.closeAllConnections()}catch{}}
 process.exit(0);
}
function reportError(message){send({type:'error',message});clearInterval(timer);setTimeout(()=>process.exit(1),100).unref()}
function safeInterfaces(){try{return testNetworkInterfaces(os.networkInterfaces())}catch{return {}}}
async function status(type='status'){
 if(closing||!server?.listening||statusPending)return;
 statusPending=true;
 try{
  const {port}=server.address();
  const options=connectionOptions({host:config.host,port,interfaces:safeInterfaces()}).map(({name,address})=>({name,address}));
  const active=mobile?.active();
  const pairing=active?{expires:active.expires,options:options.map(o=>{
    const uri='eaglemobile://pair?host='+o.address+'&port='+port+'&code='+active.value;
    return {address:o.address,uri,matrix:qrMatrix(uri)};
  })}:null;
  let eagleOnline=false;
  try{const response=await fetch('http://127.0.0.1:41595/api/application/info',{signal:AbortSignal.timeout(2500),redirect:'error'});const body=await response.json();eagleOnline=response.ok&&body.status==='success'}catch{}
  if(!closing)send({type,info:{port,options,eagleOnline,metadataEditing:editEnabled,devices:mobile?.list().map(d=>ai.allowed(d.id)?{...d,localAI:true}:d)||[],pairing}});
 }catch{if(!closing)send({type,info:{port:server.address().port,options:[],eagleOnline:false,metadataEditing:editEnabled,devices:[]}})}finally{statusPending=false}
}
async function start(settings,libraryPath){
 if(started||closing)return;started=true;
 try{
  if(!settings||!['0.0.0.0','127.0.0.1'].includes(settings.host)||!Number.isInteger(settings.port)||settings.port<1024||settings.port>65535)throw Error('Invalid settings.');
  if(typeof libraryPath!=='string'||!path.isAbsolute(libraryPath)||!libraryPath.toLowerCase().endsWith('.library'))throw Error('No valid Eagle library is open.');
  const root=await realpath(libraryPath);if(!(await stat(root)).isDirectory())throw Error('Library unavailable.');
  if(closing)return;
  config=settings;
  editEnabled=typeof settings.editLibrary==='string'&&path.relative(path.resolve(settings.editLibrary),path.resolve(libraryPath))===''&&!!settings.editLibrary;
  mobile=new MobilePairing({libraryRoot:root});
  // Only private IPC gets the synthetic basename. The native host independently
  // resolves the payload below its own app-data directory, never a client path.
  const importAdapter=editEnabled && settings.importCapable===true &&
   typeof settings.importLibrary==='string' && settings.importLibrary &&
   path.relative(path.resolve(settings.importLibrary),path.resolve(libraryPath))==='' ? {
    libraryRoot:root,
    authorized:()=>!closing && process.connected && editEnabled,
    reserve:()=>{
      if(editPending||importReserved)throw Object.assign(Error('Another edit is in progress. Try again.'),{status:429});
      importReserved=true;
      return ()=>{importReserved=false};
    },
    importInto:({key,deviceId,file})=>editBridge({op:'commit',key,deviceId,name:path.basename(file)},[],false,true),
    lookup:(key,{deviceId})=>editBridge({op:'lookup',key,deviceId},[],false,true)
   } : null;
  server=createApp(settings,{ai,importAdapter,pairedOnly:true,restrictLAN:true,expectedLibraryRoot:root,mobile,metadataEditor:editEnabled?editBridge:null,metadataScope:checkLibraryScope,organizationBridge:(request,visibleTags,globalAllowed)=>editBridge({...request,globalAllowed},visibleTags,true),updateSource:updates.source(JSON.parse(readFileSync(new URL('../manifest.json',import.meta.url),'utf8')).version)});
  server.once('error',error=>reportError(error.code==='EADDRINUSE'?'Port '+settings.port+' is in use. Stop the other service or select a different port.':error.code==='EACCES'?'Could not open the port. Select a different port.':'Could not start connection service.'));
  server.listen(settings.port,settings.host,()=>{status('ready');timer=setInterval(()=>status(),5000)});
 }catch(e){reportError(e.code==='ENOENT'?'The authorized library was not found.':e.message)}
}
if(!process.send)throw Error('This service is launched only by the Eagle plugin.');
process.on('message',message=>{
 if(message?.type==='metadata-result'&&scopePending.has(message.requestId)){
  scopePending.get(message.requestId)(!message.error&&message.result===true);
 }else if(message?.type==='metadata-result'&&editPending?.requestId===message.requestId){
 const p=editPending;editPending=null;clearTimeout(p.timeout);
 if(message.error)p.reject(Object.assign(Error(message.error.message),{status:message.error.status}));else p.resolve(message.result);
 }else if(['allow-ai','stop-ai'].includes(message?.type)&&mobile&&server?.listening){
   const id=message.id;
   if(!mobile.list().some(d=>d.id===id))return;
   if(message.type==='stop-ai'){ai.revoke(id);void status();return}
   void ai.allow(id,checkLibraryScope).catch(()=>send({type:'pairing-error',message:'Local AI unavailable. Check the active library, installed local models and cloud-disabled Ollama status.'})).finally(()=>status());
 }else if(message?.type==='start')void start(message.settings,message.libraryPath);else if(message?.type==='stop')close();else if(message?.type==='status')void status();else if(['pair','revoke'].includes(message?.type)&&mobile&&server?.listening){
 try{if(message.type==='pair')mobile.issue();else {ai.revoke(message.id);mobile.revoke(message.id)}void status()}catch(e){send({type:'pairing-error',message:'Could not save device management data.'})}
}});
process.on('disconnect',close);
process.on('SIGTERM',close);
