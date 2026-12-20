'use strict';
// Keep this module compatible with the older Node.js runtime inside Eagle.
const {EventEmitter}=require('events');
const {spawn,execFile}=require('child_process');
const path=require('path');
const fs=require('fs');
function nodeCandidates(custom=''){
  if(custom){
    if(!path.isAbsolute(custom)||!/^node(?:\.exe)?$/i.test(path.basename(custom)))throw Error('Enter the full path to node.exe.');
    return [custom];
  }
  const candidates=[];
  if(process.platform==='win32'){
    for(const root of [process.env.ProgramFiles,process.env['ProgramFiles(x86)'],process.env.LOCALAPPDATA])if(root){
      const p=path.join(root,'nodejs','node.exe');if(fs.existsSync(p))candidates.push(p);
    }
    candidates.push('node.exe');
  }else candidates.push('node');
  return [...new Set(candidates)];
}
function childEnv(){
  const env={...process.env};
  for(const name of ['NODE_OPTIONS','NODE_PATH','ELECTRON_RUN_AS_NODE','ELECTRON_NO_ASAR','ELECTRON_ENABLE_LOGGING','NODE_CHANNEL_FD','NODE_CHANNEL_SERIALIZATION_MODE'])delete env[name];
  return env;
}
function checkNode(exe){
  return new Promise((resolve,reject)=>execFile(exe,['--version'],{windowsHide:true,timeout:5000,env:childEnv()},(err,out)=>{
    if(err)return reject(err);
    const version=String(out).trim(),major=Number(/^v(\d+)\./.exec(version)?.[1]);
    if(!(major>=22))return reject(Error('Node.js 22 or later required (found: '+version+').'));
    resolve({exe,version});
  }));
}
async function findNode(custom){
  let error;
  for(const exe of nodeCandidates(custom))try{return await checkNode(exe)}catch(e){error=e}
  if(error?.message.startsWith('Node.js 22'))throw error;
  throw Error('Could not start Node.js. Check the path to node.exe or restart Eagle after installing Node.js.');
}
class Controller extends EventEmitter{
  constructor(worker,{find=findNode,spawnProcess=spawn,editHandler=null}={}){
    super();this.worker=worker;this.editHandler=editHandler;this.find=find;this.spawnProcess=spawnProcess;this.child=null;this.revision=0;this.timer=null;this.stopTimer=null;
    this.state={phase:'stopped',message:'Service is stopped.',nodeVersion:'',info:null};this.reason='';
  }
  update(patch){this.state={...this.state,...patch};this.emit('change',this.state)}
  async start(settings,libraryPath){
    if(this.child||this.state.phase==='starting'||this.state.phase==='stopping')return;
    if(!libraryPath){this.update({phase:'error',message:'Open an Eagle library first.'});return}
    if(settings.mode==='password'&&!settings.passwordHash){this.update({phase:'error',message:'Set a password first.'});return}
    const rev=++this.revision;this.reason='';this.update({phase:'starting',message:'Checking Node.js …',info:null});
    let node;
    try{node=await this.find(settings.nodePath)}catch(e){if(rev===this.revision)this.update({phase:'error',message:e.message});return}
    if(rev!==this.revision)return;
    let child;
    try{child=this.spawnProcess(node.exe,[this.worker],{cwd:path.dirname(this.worker),windowsHide:true,shell:false,env:childEnv(),stdio:['ignore','pipe','pipe','ipc']})}
    catch(e){this.update({phase:'error',message:'Could not start service: '+e.message});return}
    this.child=child;this.update({nodeVersion:node.version,message:'Starting connection service …'});
    // Consume every pipe, but do not expose raw child output or library paths.
    child.stdout?.resume();child.stderr?.resume();
    let failure='';
    const end=(code,signal)=>{
      if(this.child!==child)return;
      clearTimeout(this.timer);clearTimeout(this.stopTimer);this.child=null;
      const stopping=this.state.phase==='stopping';const message=stopping?(this.reason||'Service stopped.'):(failure||'Connection service exited unexpectedly (code '+(code??signal??'unbekannt')+').');
      this.update({phase:stopping?'stopped':'error',message,info:null});
    };
    child.once('error',e=>{failure='Could not start Node.js process: '+e.code;end(null,null)});
    child.once('exit',end);
    child.on('message',m=>{
      if(this.child!==child||!m||this.state.phase==='stopping')return;
      if(m.type==='metadata-edit'&&typeof m.requestId==='string'&&this.editHandler){
        // Requests are serialized by the worker. Never expose the privileged API to HTTP or the renderer page.
        Promise.resolve().then(()=>this.editHandler(m,()=>this.child===child&&this.state.phase==='running'&&rev===this.revision)).then(
          result=>{if(this.child===child&&child.connected)child.send({type:'metadata-result',requestId:m.requestId,result},()=>{})},
          e=>{if(this.child===child&&child.connected)child.send({type:'metadata-result',requestId:m.requestId,error:{status:e.status||502,message:e.status?e.message:'Eagle rejected the edit.'}},()=>{})}
        ).catch(()=>{});
      }else if(m.type==='ready'){clearTimeout(this.timer);this.update({phase:'running',message:'Connection service is running.',info:m.info})}
      else if(m.type==='status'&&this.state.phase==='running')this.update({info:m.info});
      else if(m.type==='pairing-error')this.update({message:String(m.message)});
      else if(m.type==='error'){failure=String(m.message||'Connection service reported an error.');this.update({message:failure});try{child.kill()}catch{}}
    });
    this.timer=setTimeout(()=>{if(this.child===child&&this.state.phase==='starting'){failure='Service is not responding. Check Node.js and Eagle.';try{child.kill()}catch{}}},12000);
    child.once('spawn',()=>{
      if(this.child!==child||this.state.phase==='stopping')return;
      try{child.send({type:'start',settings,libraryPath},err=>{if(err&&this.child===child&&this.state.phase!=='stopping'){failure='IPC connection to service failed.';try{child.kill()}catch{}}})}catch{try{child.kill()}catch{}}
    });
  }
  pairing(type,id){if(this.child?.connected&&this.state.phase==='running'&&['pair','revoke'].includes(type))try{this.child.send({type,id},()=>{})}catch{}}
  refresh(){if(this.child?.connected&&this.state.phase==='running')try{this.child.send({type:'status'},()=>{})}catch{}}
  stop(reason='Service stopped.'){
    ++this.revision;clearTimeout(this.timer);this.reason=reason;
    const child=this.child;
    if(!child){this.update({phase:'stopped',message:reason,info:null});return}
    if(this.state.phase==='stopping')return;
    this.update({phase:'stopping',message:'Stopping service …',info:null});
    try{if(child.connected)child.send({type:'stop'},err=>{if(err)try{child.kill()}catch{}});else child.kill()}catch{try{child.kill()}catch{}}
    this.stopTimer=setTimeout(()=>{if(this.child===child)try{child.kill()}catch{}},2000);
  }
  dispose(){++this.revision;clearTimeout(this.timer);clearTimeout(this.stopTimer);const child=this.child;this.child=null;if(child){try{if(child.connected)child.disconnect()}catch{}try{child.kill()}catch{}}}
}
module.exports={Controller,findNode,checkNode,nodeCandidates};
