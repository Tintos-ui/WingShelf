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
const powershell=()=>path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
const windowApi=String.raw`Add-Type -TypeDefinition @'
using System;
using System.Text;
using System.Runtime.InteropServices;
public static class WingShelfWindow {
 [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
 [DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
 [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
 [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint msg, UIntPtr w, IntPtr l);
}
'@
`;
const validateWindow=String.raw`
[uint32]$owner=0; [void][WingShelfWindow]::GetWindowThreadProcessId($h,[ref]$owner)
if ($owner -eq 0) { exit 1 }
$p=Get-Process -Id $owner -ErrorAction Stop
if ($p.Path -ine $env:WINGSHELF_EAGLE_EXE) { exit 1 }
$info=Get-CimInstance Win32_Process -Filter ("ProcessId = "+$owner) -ErrorAction Stop
if (!$info -or $info.CommandLine -match '(?:^|\s)--type=') { exit 1 }
$title=New-Object System.Text.StringBuilder 512
[void][WingShelfWindow]::GetWindowText($h,$title,512)
if (!$title.Length -or $title.ToString() -match 'WingShelf|Eagle Mobile Connect') { exit 1 }
`;
// Eagle.app.show() brings the main application window forward. Capture the
// actual foreground handle, instead of guessing Process.MainWindowHandle
// (which may name the plugin window itself).
function captureMainWindow(executable,run=execFileSync){
 if(!validExecutable(executable))return null;
 const script=windowApi+'\n$h=[WingShelfWindow]::GetForegroundWindow()\n'+validateWindow+'\n[Console]::WriteLine(("$owner,"+$h.ToInt64()))';
 try{const value=String(run(powershell(),['-NoProfile','-NonInteractive','-Command',script],{env:{...process.env,WINGSHELF_EAGLE_EXE:executable},encoding:'utf8',windowsHide:true,timeout:10000})).trim(),m=/^(\d+),(\d+)$/.exec(value);return m?{pid:Number(m[1]),handle:m[2]}:null}catch{return null}
}
function requestGracefulClose(executable,window,run=execFileSync){
 if(!validExecutable(executable)||!Number.isInteger(window?.pid)||window.pid<=0||!/^\d+$/.test(window.handle)||window.handle==='0')return false;
 const script=windowApi+'\n$h=[IntPtr]([Int64]$env:WINGSHELF_WINDOW)\n'+validateWindow+String.raw`
if ($owner -ne [uint32]$env:WINGSHELF_WINDOW_PID -or $h -ne [WingShelfWindow]::GetForegroundWindow()) { exit 1 }
# Normal system Close command, equivalent to Alt+F4 on the verified window.
if ([WingShelfWindow]::PostMessage($h,0x0112,[UIntPtr]0xF060,[IntPtr]::Zero)) { exit 0 }
exit 1
`;
 try{run(powershell(),['-NoProfile','-NonInteractive','-Command',script],{env:{...process.env,WINGSHELF_EAGLE_EXE:executable,WINGSHELF_WINDOW:window.handle,WINGSHELF_WINDOW_PID:String(window.pid)},windowsHide:true,timeout:10000,stdio:'ignore'});return true}catch{return false}
}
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
$l.Text="Eagle is still running. Exit Eagle completely using its tray icon > Quit. WingShelf will install the verified update and restart Eagle automatically. Cancel leaves the installed plugin unchanged."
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
// Renderer process.execPath is normally Eagle.exe. If an Electron host
// reports a different executable, resolve only a live Eagle ancestor.
function resolveExecutable(executable=process.execPath,pid=process.pid,run=execFileSync){
 if(validExecutable(executable))return executable;
 if(!Number.isInteger(pid)||pid<=0)return null;
 const ps=path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
 const script='$id=[int]$env:WINGSHELF_PLUGIN_PID; for($i=0;$i -lt 12 -and $id -gt 0;$i++){ $p=Get-CimInstance Win32_Process -Filter ("ProcessId = "+$id) -ErrorAction Stop; if(!$p){break}; if($p.Name -ieq "Eagle.exe" -and $p.ExecutablePath){[Console]::WriteLine($p.ExecutablePath);exit 0}; $id=[int]$p.ParentProcessId };exit 1';
 try{const found=String(run(ps,['-NoProfile','-NonInteractive','-Command',script],{env:{...process.env,WINGSHELF_PLUGIN_PID:String(pid)},encoding:'utf8',windowsHide:true,timeout:10000})).trim();return validExecutable(found)?found:null}catch{return null}
}
// Electron's own normal quit (if the host exposes the app object) is superior
// to WM_CLOSE: the latter may just minimize Eagle into the notification area.
// Never access private IPC, kill a process or call an undocumented Eagle API.
function requestApplicationQuit(executable,load=require){
 if(!validExecutable(executable))return false;
 for(const loadApp of [()=>{const e=load('electron');return e.app||e.remote?.app},()=>load('@electron/remote').app]){
  try{const app=loadApp();if(app&&typeof app.quit==='function'&&typeof app.getPath==='function'&&path.resolve(app.getPath('exe')).toLowerCase()===path.resolve(executable).toLowerCase()){app.quit();return true}}catch{}
 }
 return false
}
function eagleRunning(run=execFileSync){
 const tasklist=path.join(process.env.SystemRoot||'C:\\Windows','System32','tasklist.exe');
 const output=String(run(tasklist,['/FO','CSV','/NH'],{encoding:'utf8',windowsHide:true,timeout:10000}));
 if(!/^"[^"\r\n]+","?\d+"?,/m.test(output))throw Error('Could not safely determine Eagle process status.');
 return /^"Eagle\.exe",/im.test(output)
}
function launchOptions(executable,env=process.env){
 const clean={...env};
 // A renderer or Node child may inherit flags that make Electron launch as
 // plain Node, or point it at boot scripts. Start a normal GUI process instead.
 for(const k of Object.keys(clean))if(/^(?:ELECTRON_RUN_AS_NODE|ELECTRON_NO_ASAR|NODE_OPTIONS|NODE_PATH)$/i.test(k))delete clean[k];
 return {cwd:path.dirname(executable),env:clean,detached:true,stdio:'ignore',windowsHide:false}
}
async function restartEagle(executable,{start=spawn,running=eagleRunning,pause=sleep}={}){
 if(!validExecutable(executable))throw Error('Could not identify the Eagle executable. Start Eagle manually.');
 const p=start(executable,[],launchOptions(executable));
 await new Promise((resolve,reject)=>{p.once('spawn',resolve);p.once('error',reject)});p.unref();
 // spawn alone does not mean the GUI really started. Require two successive
 // process checks; startup of the new plugin will confirm the version.
 let consecutive=0;
 for(let i=0;i<20;i++){await pause(1000);if(running()){if(++consecutive>=2)return true}else consecutive=0}
 throw Error('Eagle did not stay running after restart. Start it manually.');
}
async function run(job){
 const root=U.ROOT(),plugins=path.join(process.env.APPDATA,'Eagle','Plugins');
 const j=JSON.parse(U.boundedFile(job,32768)),current=checkTarget(j.target,plugins);
 const pkg=U.verifyPackage(U.boundedFile(path.join(path.dirname(job),'package.emcupdate')));
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Update is not newer than the installed plugin.');
 history(root,{state:'waiting',version:pkg.m.version,message:'Waiting for Eagle to exit normally. If Eagle remains in the tray, choose Quit from the tray menu.'});
 // Give the renderer a moment to request app.quit() before the normal
 // CloseMainWindow fallback. Neither path forcibly terminates Eagle.
 await sleep(1200);
 if(eagleRunning())requestGracefulClose(j.executable,j.window);
 for(let i=0;i<12&&eagleRunning();i++)await sleep(1000);
 if(eagleRunning()&&!promptExit())throw Error('Eagle did not exit or update was cancelled. Installed plugin unchanged.');
 if(eagleRunning())throw Error('Eagle is still running. Installation cancelled.');
 const now=checkTarget(j.target,plugins);if(now.version!==current.version)throw Error('The plugin version has changed.');
 const backup=swap(j.target,pkg,path.join(root,'backups'));
 const installed={version:pkg.m.version,from:current.version,backup};
 history(root,{state:'restarting',...installed,message:'Update installed. Restarting Eagle…'});
 try{
  await restartEagle(j.executable);
  // Respect an early confirmation from the new plugin.
  let confirmed=false;try{const last=JSON.parse(U.boundedFile(path.join(root,'last-install.json'),32768));confirmed=last.state==='confirmed'&&last.version===pkg.m.version}catch{}
  if(!confirmed)history(root,{state:'restarted',...installed,message:'Update installed. Eagle process restarted. Previous version backed up.'});
 }catch(e){history(root,{state:'restart-required',...installed,message:'Update installed. Automatic restart failed: '+e.message+' Previous version backed up.'})}
}
function confirmStartup(version,root=U.ROOT()){
 try{const j=JSON.parse(U.boundedFile(path.join(root,'last-install.json'),32768));
  if(j.version===version&&['restarting','restarted','restart-required','installed'].includes(j.state)){
   history(root,{...j,state:'confirmed',message:'Update installed. WingShelf Connect v'+version+' loaded successfully. Previous version backed up.'});return true;
  }
 }catch{}
 return false
}
function queue(target,node,root=U.ROOT(),executable=resolveExecutable(),window=null){
 if(process.platform!=='win32')throw Error('Installation is available only on Windows.');
 const current=checkTarget(target,path.join(process.env.APPDATA,'Eagle','Plugins')),raw=U.boundedFile(path.join(root,'available.emcupdate')),pkg=U.verifyPackage(raw);
 if(U.compare(pkg.m.version,current.version)<=0)throw Error('Already installed or not newer.');
 if(!validExecutable(executable))throw Error('Could not identify the running Eagle executable. Install the plugin manually or reopen Eagle and retry.');
 if(fs.existsSync(path.join(root,'install.lock')))throw Error('An installation is already prepared.');
 const jobs=path.join(root,'jobs');fs.mkdirSync(jobs,{recursive:true});const dir=fs.mkdtempSync(path.join(jobs,'job-'));
 for(const f of ['updates.cjs','update-install.cjs'])fs.copyFileSync(path.join(__dirname,f),path.join(dir,f));
 U.atomic(path.join(dir,'package.emcupdate'),raw);U.atomic(path.join(dir,'job.json'),JSON.stringify({target,executable,window}));
 const p=spawn(node,[path.join(dir,'update-install.cjs'),path.join(dir,'job.json')],{cwd:dir,detached:true,stdio:'ignore',windowsHide:true});
 return new Promise((resolve,reject)=>{p.once('error',reject);p.once('spawn',()=>{p.unref();resolve({executable})})});
}
if(require.main===module){
 const root=U.ROOT(),lock=path.join(root,'install.lock');
 let fd;try{fd=fs.openSync(lock,'wx');fs.writeFileSync(fd,String(process.pid));fs.closeSync(fd)}catch{process.exit(1)}
 run(process.argv[2]).catch(e=>{try{history(root,{state:'error',message:e.message})}catch{}process.exitCode=1})
 .finally(()=>{try{fs.unlinkSync(lock)}catch{}try{fs.rmSync(path.dirname(process.argv[2]),{recursive:true,force:true})}catch{}});
}
module.exports={checkTarget,swap,queue,captureMainWindow,promptExit,requestGracefulClose,validExecutable,resolveExecutable,requestApplicationQuit,launchOptions,restartEagle,eagleRunning,confirmStartup};
