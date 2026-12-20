// Launched only through the private parent/child IPC channel by Eagle.
// No externally accessible administrative HTTP routes, no plaintext password.
import {createApp} from './server.mjs';
import updates from '../js/updates.cjs';
import {randomBytes} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {MobilePairing} from './mobile-pairing.mjs';
import {connectionOptions,qrMatrix} from './connection.mjs';
import {testNetworkInterfaces} from './test-network.mjs';
import os from 'node:os';
import path from 'node:path';
import {realpath,stat} from 'node:fs/promises';
const clients=new Map();let server=null,timer=null,started=false,closing=false,config=null,statusPending=false,mobile=null;
let editEnabled=false,editPending=null;
function editBridge(request,allowedFolders,scopeOnly=false){
 if((!scopeOnly&&!editEnabled)||closing||!process.connected)throw Object.assign(Error('Desktop editing is disabled.'),{status:403});
 if(editPending)throw Object.assign(Error('Another edit is in progress. Try again.'),{status:429});
 return new Promise((resolve,reject)=>{
  const requestId=randomBytes(16).toString('hex');
  const timeout=setTimeout(()=>reject(Object.assign(Error('Eagle did not confirm the edit. Retry safely.'),{status:504})),20000);
  editPending={requestId,resolve,reject,timeout};
  try{process.send({type:'metadata-edit',requestId,request,allowedFolders,scopeOnly},e=>{if(e&&editPending?.requestId===requestId){clearTimeout(timeout);editPending=null;reject(e)}})}
  catch(e){clearTimeout(timeout);editPending=null;reject(e)}
 });
}
const send=message=>{if(process.connected)try{process.send(message,()=>{})}catch{}};
function close(){
 if(closing)return;closing=true;clearInterval(timer);
 if(server){try{server.close();server.closeAllConnections()}catch{}}
 process.exit(0);
}
function reportError(message){send({type:'error',message});clearInterval(timer);setTimeout(()=>process.exit(1),100).unref()}
function safeInterfaces(){try{return testNetworkInterfaces(os.networkInterfaces())}catch{return {}}}
function access({address,agent,route}){
 const ip=String(address||'').replace(/^::ffff:/,'');
 const device=/Android/i.test(agent)?'Android':/iPhone|iPad/i.test(agent)?'iOS':/Windows/i.test(agent)?'Windows':/Macintosh/i.test(agent)?'macOS':'Browser';
 const browser=/Firefox/i.test(agent)?'Firefox':/Edg\//i.test(agent)?'Edge':/Chrome/i.test(agent)?'Chrome':/Safari/i.test(agent)?'Safari':'Browser';
 const key=ip+'|'+device+'|'+browser;
 const previous=clients.get(key);
 clients.delete(key);clients.set(key,{ip,device,browser,lastSeen:Date.now(),requests:(previous?.requests||0)+1,media:(previous?.media||0)+Number(/^\/api\/(media|thumb|poster)\//.test(route))});
 while(clients.size>100)clients.delete(clients.keys().next().value);
}
async function status(type='status'){
 if(closing||!server?.listening||statusPending)return;
 statusPending=true;
 try{
  const {port}=server.address(),now=Date.now();
  const options=connectionOptions({host:config.host,port,interfaces:safeInterfaces()});
  const active=mobile?.active();
  const pairing=active?{expires:active.expires,options:options.map(o=>{
    const uri='eaglemobile://pair?host='+o.address+'&port='+port+'&code='+active.value;
    return {address:o.address,uri,matrix:qrMatrix(uri)};
  })}:null;
  let eagleOnline=false;
  try{const response=await fetch('http://127.0.0.1:41595/api/application/info',{signal:AbortSignal.timeout(2500),redirect:'error'});const body=await response.json();eagleOnline=response.ok&&body.status==='success'}catch{}
  for(const [key,value] of clients)if(now-value.lastSeen>20*60_000)clients.delete(key);
  if(!closing)send({type,info:{port,pcUrl:'http://localhost:'+port,options,eagleOnline,testMode:config.mode==='test',metadataEditing:editEnabled,clients:[...clients.values()].reverse(),devices:mobile?.list()||[],pairing}});
 }catch{if(!closing)send({type,info:{port:server.address().port,pcUrl:'http://localhost:'+server.address().port,options:[],eagleOnline:false,testMode:config.mode==='test',metadataEditing:editEnabled,clients:[]}})}finally{statusPending=false}
}
async function start(settings,libraryPath){
 if(started||closing)return;started=true;
 try{
  if(!settings||!['0.0.0.0','127.0.0.1'].includes(settings.host)||!Number.isInteger(settings.port)||settings.port<1024||settings.port>65535||!['test','password'].includes(settings.mode))throw Error('Invalid settings.');
  if(typeof libraryPath!=='string'||!path.isAbsolute(libraryPath)||!libraryPath.toLowerCase().endsWith('.library'))throw Error('No valid Eagle library is open.');
  const root=await realpath(libraryPath);if(!(await stat(root)).isDirectory())throw Error('Library unavailable.');
  if(closing)return;
  config=settings;
  editEnabled=typeof settings.editLibrary==='string'&&path.relative(path.resolve(settings.editLibrary),path.resolve(libraryPath))===''&&!!settings.editLibrary;
  mobile=new MobilePairing({libraryRoot:root});
  server=createApp(settings,{testMode:settings.mode==='test',restrictLAN:true,expectedLibraryRoot:root,onAccess:access,mobile,metadataEditor:editEnabled?editBridge:null,metadataScope:()=>editBridge(null,null,true),updateSource:updates.source(JSON.parse(readFileSync(new URL('../manifest.json',import.meta.url),'utf8')).version)});
  server.once('error',error=>reportError(error.code==='EADDRINUSE'?'Port '+settings.port+' is in use. Stop the old viewer version or select a different port.':error.code==='EACCES'?'Could not open the port. Select a different port.':'Could not start connection service.'));
  server.listen(settings.port,settings.host,()=>{status('ready');timer=setInterval(()=>status(),5000)});
 }catch(e){reportError(e.code==='ENOENT'?'The authorized library was not found.':e.message)}
}
if(!process.send)throw Error('This service is launched only by the Eagle plugin.');
process.on('message',message=>{if(message?.type==='metadata-result'&&editPending?.requestId===message.requestId){
 const p=editPending;editPending=null;clearTimeout(p.timeout);
 if(message.error)p.reject(Object.assign(Error(message.error.message),{status:message.error.status}));else p.resolve(message.result);
 }else if(message?.type==='start')void start(message.settings,message.libraryPath);else if(message?.type==='stop')close();else if(message?.type==='status')void status();else if(['pair','revoke'].includes(message?.type)&&mobile&&server?.listening){
 try{if(message.type==='pair')mobile.issue();else mobile.revoke(message.id);void status()}catch(e){send({type:'pairing-error',message:'Could not save device management data.'})}
}});
process.on('disconnect',close);
process.on('SIGTERM',close);
