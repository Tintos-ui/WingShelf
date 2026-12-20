'use strict';
// This helper runs outside Eagle's plugin directory. Only requests a normal window close.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto'),{execFileSync,spawn}=require('node:child_process');
const U=require('./updates.cjs');
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
function checkTarget(target,plugins){
 const base=fs.realpathSync(plugins),actual=fs.realpathSync(target);
 if(path.dirname(actual).toLowerCase()!==base.toLowerCase()||actual.toLowerCase()!==path.resolve(target).toLowerCase()||fs.lstatSync(target).isSymbolicLink())throw Error('Only plugins installed directly in Eagle can be updated.');
 const m=JSON.parse(U.boundedFile(path.join(actual,'manifest.json'),32768));if(m.id!==U.ID||!U.validVersion(m.version))throw Error('Unknown plugin installation.');return m;
}
function swap(target,pkg,backupRoot,rename=fs.renameSync){
 const id=Date.now()+'-'+crypto.randomBytes(5).toString('hex'),stage=path.join(backupRoot,'stage-'+id),backup=path.join(backupRoot,'backup-'+id);
 fs.mkdirSync(stage,{recursive:true});
 try {
  for(const [name,bytes] of pkg.files){const out=path.join(stage,...name.split('/'));fs.mkdirSync(path.dirname(out),{recursive:true});fs.writeFileSync(out,bytes,{flag:'wx'})}
  rename(target,backup);
  try{rename(stage,target)}catch(e){try{rename(backup,target)}catch{throw Error('Recovery required: '+backup)}throw e}
  return backup;
 }finally{fs.rmSync(stage,{recursive:true,force:true})}
}
function history(root,status){U.atomic(path.join(root,'last-install.json'),JSON.stringify({...status,time:new Date().toISOString()}))}
function validExecutable(executable){
 return typeof executable==='string'&&path.basename(executable).toLowerCase()==='eagle.exe'&&path.isAbsolute(executable)&&fs.existsSync(executable);
}
function requestGracefulClose(executable,run=execFileSync){
 if(!validExecutable(executable))return false;
 const ps=path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
 // Only close the installed Eagle executable whose path was captured by the plugin.
 // CloseMainWindow sends the conventional window-close request; never Stop-Process.
 const script='$target=$env:WINGSHELF_EAGLE_EXE; $closed=$false; Get-Process -Name Eagle -ErrorAction SilentlyContinue | ForEach-Object { if ($_.Path -eq $target -and $_.MainWindowHandle -ne 0) { if ($_.CloseMainWindow()) { $closed=$true } } }; if ($closed) { exit 0 } else { exit 1 }';
 try{run(ps,['-NoProfile','-NonInteractive','-Command',script],{env:{...process.env,WINGSHELF_EAGLE_EXE:executable},windowsHide:true,timeout:10000,stdio:'ignore'});return true}catch{return false}
}
async function run(job){
 const root=U.ROOT(),plugins=path.join(process.env.APPDATA,'Eagle','Plugins');
 const j=JSON.parse(U.boundedFile(job,32768)),current=checkTarget(j.target,plugins);
 const pkg=U.verifyPackage(U.boundedFile(path.join(path.dirname(job),'package.emcupdate')));
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Update is not newer than the installed plugin.');
 history(root,{state:'waiting',version:pkg.m.version,message:'Preparing update. If Eagle remains in the tray, exit it completely to continue.'});
 requestGracefulClose(j.executable);
 const tasklist=path.join(process.env.SystemRoot||'C:\\Windows','System32','tasklist.exe');
 const deadline=Date.now()+5*60000;while(true){
  const output=execFileSync(tasklist,['/FO','CSV','/NH'],{encoding:'utf8',windowsHide:true,timeout:10000});
  if(!/^"[^"\r\n]+","?\d+"?,/m.test(output))throw Error('Could not safely determine Eagle process status.');
  if(!/^"Eagle\.exe",/im.test(output))break;
  if(Date.now()>deadline)throw Error('Eagle did not exit in time. Installation cancelled.');await sleep(1000);
 }
 const now=checkTarget(j.target,plugins);if(now.version!==current.version)throw Error('The plugin version has changed.');
 const backup=swap(j.target,pkg,path.join(root,'backups'));
 history(root,{state:'installed',version:pkg.m.version,from:current.version,backup,message:'Update installed. Restart Eagle. The previous version was backed up.'});
 // Only restart the exact running Eagle application supplied by the local plugin.
 if(validExecutable(j.executable)){
  try{const p=spawn(j.executable,[],{detached:true,stdio:'ignore',windowsHide:false});await new Promise((resolve,reject)=>{p.once('spawn',resolve);p.once('error',reject)});p.unref();history(root,{state:'installed',version:pkg.m.version,from:current.version,backup,message:'Update installed. Eagle restart requested. Previous version backed up.'});}catch{}
 }
}
function queue(target,node,root=U.ROOT(),executable=process.execPath){
 if(process.platform!=='win32')throw Error('Installation is available only on Windows.');
 const current=checkTarget(target,path.join(process.env.APPDATA,'Eagle','Plugins')),raw=U.boundedFile(path.join(root,'available.emcupdate')),pkg=U.verifyPackage(raw);
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Already installed or not newer.');
 if(fs.existsSync(path.join(root,'install.lock')))throw Error('An installation is already prepared.');
 const jobs=path.join(root,'jobs');fs.mkdirSync(jobs,{recursive:true});const dir=fs.mkdtempSync(path.join(jobs,'job-'));
 for(const f of ['updates.cjs','update-install.cjs'])fs.copyFileSync(path.join(__dirname,f),path.join(dir,f));
 U.atomic(path.join(dir,'package.emcupdate'),raw);U.atomic(path.join(dir,'job.json'),JSON.stringify({target,executable}));
 const p=spawn(node,[path.join(dir,'update-install.cjs'),path.join(dir,'job.json')],{cwd:dir,detached:true,stdio:'ignore',windowsHide:true});
 return new Promise((resolve,reject)=>{p.once('error',reject);p.once('spawn',()=>{p.unref();resolve()})});
}
if(require.main===module){
 const root=U.ROOT(),lock=path.join(root,'install.lock');
 let fd;try{fd=fs.openSync(lock,'wx');fs.writeFileSync(fd,String(process.pid));fs.closeSync(fd)}catch{process.exit(1)}
 run(process.argv[2]).catch(e=>{try{history(root,{state:'error',message:e.message})}catch{}process.exitCode=1})
 .finally(()=>{try{fs.unlinkSync(lock)}catch{}try{fs.rmSync(path.dirname(process.argv[2]),{recursive:true,force:true})}catch{}});
}
module.exports={checkTarget,swap,queue,requestGracefulClose,validExecutable};
