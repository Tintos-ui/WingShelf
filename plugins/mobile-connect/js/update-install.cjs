'use strict';
// Runs outside Eagle's plugin directory. The user manually quits and restarts Eagle.
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto'),{execFileSync,spawn}=require('node:child_process');
const U=require('./updates.cjs');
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
const powershell=()=>path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
function promptExit(run=execFileSync){
 // A visible, cancellable fallback; no forced termination. The timer closes
 // the notice once the last Eagle process exits.
 const script=String.raw`
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$f=New-Object Windows.Forms.Form
$f.Text='WingShelf Connect update';$f.Size=New-Object Drawing.Size(490,210)
$f.StartPosition='CenterScreen';$f.TopMost=$true
$l=New-Object Windows.Forms.Label;$l.Location=New-Object Drawing.Point(18,18);$l.Size=New-Object Drawing.Size(440,100)
$l.Text="Eagle is still running. Exit Eagle completely using its tray icon > Quit. WingShelf will install the verified update. Wait for the confirmation, then start Eagle manually. Cancel leaves the installed plugin unchanged."
$f.Controls.Add($l)
$b=New-Object Windows.Forms.Button;$b.Text='Cancel update';$b.Location=New-Object Drawing.Point(18,120);$b.Size=New-Object Drawing.Size(140,32)
$b.Add_Click({$f.DialogResult=[Windows.Forms.DialogResult]::Cancel;$f.Close()});$f.Controls.Add($b)
$timer=New-Object Windows.Forms.Timer;$timer.Interval=1000
$deadline=[DateTime]::UtcNow.AddMinutes(4)
$timer.Add_Tick({if (!(Get-Process -Name Eagle -ErrorAction SilentlyContinue)) {$f.DialogResult=[Windows.Forms.DialogResult]::OK;$f.Close()} elseif ([DateTime]::UtcNow -gt $deadline) {$f.Close()}})
$timer.Start();$result=$f.ShowDialog();$timer.Stop();$f.Dispose()
if($result -eq [Windows.Forms.DialogResult]::OK){exit 0};exit 1
`;
 try{run(powershell(),['-NoProfile','-STA','-Command',script],{windowsHide:true,timeout:250000,stdio:'ignore'});return true}catch{return false}
}
function eagleRunning(run=execFileSync){
 const tasklist=path.join(process.env.SystemRoot||'C:\\Windows','System32','tasklist.exe');
 const output=String(run(tasklist,['/FO','CSV','/NH'],{encoding:'utf8',windowsHide:true,timeout:10000}));
 if(!/^"[^"\r\n]+","?\d+"?,/m.test(output))throw Error('Could not safely determine Eagle process status.');
 return /^"Eagle\.exe",/im.test(output)
}
function waitForManualExit(running=eagleRunning,prompt=promptExit){
 if(running()&&!prompt())throw Error('Eagle did not exit or update was cancelled. Installed plugin unchanged.');
 if(running())throw Error('Eagle is still running. Installation cancelled.');
}
async function run(job){
 const root=U.ROOT(),plugins=path.join(process.env.APPDATA,'Eagle','Plugins');
 const j=JSON.parse(U.boundedFile(job,32768)),current=checkTarget(j.target,plugins);
 const pkg=U.verifyPackage(U.boundedFile(path.join(path.dirname(job),'package.emcupdate')));
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Update is not newer than the installed plugin.');
 history(root,{state:'waiting',version:pkg.m.version,message:'Waiting for Eagle to exit normally. If Eagle remains in the tray, choose Quit from the tray menu.'});
 // The user controls application shutdown and restart. Wait visibly
 // rather than requesting a quit or guessing the correct main window.
 waitForManualExit();
 const now=checkTarget(j.target,plugins);if(now.version!==current.version)throw Error('The plugin version has changed.');
 const backup=swap(j.target,pkg,path.join(root,'backups'));
 const installed={version:pkg.m.version,from:current.version,backup};
 history(root,{state:'installed',...installed,message:'Update installed. Start Eagle manually. Previous version backed up.'});
 try{notifyInstalled(pkg.m.version)}catch{}
}
function notifyInstalled(version,run=execFileSync){
 if(!U.validVersion(version))return;
 const script=String.raw`Add-Type -AssemblyName System.Windows.Forms
[void][System.Windows.Forms.MessageBox]::Show("WingShelf Connect " + $env:WINGSHELF_VERSION + " is installed. Start Eagle again now.","WingShelf Connect update",'OK','Information')`;
 run(powershell(),['-NoProfile','-STA','-Command',script],{env:{...process.env,WINGSHELF_VERSION:version},windowsHide:true,timeout:240000,stdio:'ignore'});
}
function confirmStartup(version,root=U.ROOT()){
 try{const j=JSON.parse(U.boundedFile(path.join(root,'last-install.json'),32768));
  if(j.version===version&&['restarting','restarted','restart-required','installed'].includes(j.state)){
   history(root,{...j,state:'confirmed',message:'Update installed. WingShelf Connect v'+version+' loaded successfully. Previous version backed up.'});return true;
  }
 }catch{}
 return false
}
function queue(target,node,root=U.ROOT()){
 if(process.platform!=='win32')throw Error('Installation is available only on Windows.');
 const current=checkTarget(target,path.join(process.env.APPDATA,'Eagle','Plugins')),raw=U.boundedFile(path.join(root,'available.emcupdate')),pkg=U.verifyPackage(raw);
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Already installed or not newer.');
 if(fs.existsSync(path.join(root,'install.lock')))throw Error('An installation is already prepared.');
 const jobs=path.join(root,'jobs');fs.mkdirSync(jobs,{recursive:true});const dir=fs.mkdtempSync(path.join(jobs,'job-'));
 for(const f of ['updates.cjs','update-install.cjs'])fs.copyFileSync(path.join(__dirname,f),path.join(dir,f));
 U.atomic(path.join(dir,'package.emcupdate'),raw);U.atomic(path.join(dir,'job.json'),JSON.stringify({target}));
 const p=spawn(node,[path.join(dir,'update-install.cjs'),path.join(dir,'job.json')],{cwd:dir,detached:true,stdio:'ignore',windowsHide:true});
 return new Promise((resolve,reject)=>{p.once('error',reject);p.once('spawn',()=>{p.unref();resolve({queued:true})})});
}
if(require.main===module){
 const root=U.ROOT(),lock=path.join(root,'install.lock');
 let fd;try{fd=fs.openSync(lock,'wx');fs.writeFileSync(fd,String(process.pid));fs.closeSync(fd)}catch{process.exit(1)}
 run(process.argv[2]).catch(e=>{try{history(root,{state:'error',message:e.message})}catch{}process.exitCode=1})
 .finally(()=>{try{fs.unlinkSync(lock)}catch{}try{fs.rmSync(path.dirname(process.argv[2]),{recursive:true,force:true})}catch{}});
}
module.exports={checkTarget,swap,queue,promptExit,waitForManualExit,eagleRunning,notifyInstalled,confirmStartup};
