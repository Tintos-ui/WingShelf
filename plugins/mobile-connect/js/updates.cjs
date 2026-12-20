'use strict';
const fs=require('fs'),path=require('path'),crypto=require('crypto'),os=require('os');
const {spawn}=require('child_process');
const {URL}=require('url');
const ROOT=()=>path.join(process.env.APPDATA||path.join(os.homedir(),'AppData','Roaming'),'EagleMobileConnect','updates');
const MAX=64*1024*1024, APK_MAX=24*1024*1024, DESKTOP_MAX=16*1024*1024;
const REPO='Tintos-ui/WingShelf', ID='EMC05A9N7K2P4', PACKAGE='de.eaglemobile.viewer';
const PUBLIC_KEY=`
-----BEGIN PUBLIC KEY-----
MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEA0hgLE7qGeiKLq/HCJ1Oz
kSYB7ug7h9jDFIIkwKXZJNTpXELlcaaGecyEuspLJ7vrKEvHh0a7jnvqyrWr/H0j
CvTgnJjQWkicOdZyfQxVDMHc1tMnbjs76uonh4IaehmGofxokEVV/Enc1q6OqtO4
pbyeROh0OriwSrd/+vYxEFe8El4NbaEPXXXSi45tFJG4OLikAKHbmJvJPYo1rY/K
/98wyw/mb2379Tcgy7lRIRLACnrz6q45Whi1Wi8tso1DUHnPali8K6PudMIVJWbE
ZpoMSMsMMvPolF4pqmWyiujwOgbj7idjkvbev6N0glTVf36vKdtv8CAeQoSnRVBV
VCo8dDapJr252wkEp8HMPYW3GRQ2l0xYQfS2f5/XFxsFkjuFLbVeIqmzJK08n15V
y+SmSEN7a/9mI/muHzIeLWLJofs+dY4V1mtel/Sy7+uFY4wYZinACaZ2SFugyjzG
eP0HT1GPHNH8dD2HwIs6i7rUzYh8h0Md+YH7ni9notrzAgMBAAE=
-----END PUBLIC KEY-----
`.trim();
const sha=b=>crypto.createHash('sha256').update(b).digest('hex');
const validVersion=v=>typeof v==='string'&&/^(0|[1-9]\d{0,3})\.(0|[1-9]\d{0,3})\.(0|[1-9]\d{0,3})$/.test(v);
function compare(a,b){if(!validVersion(a)||!validVersion(b))throw Error('Invalid version number.');const x=a.split('.').map(Number),y=b.split('.').map(Number);for(let i=0;i<3;i++)if(x[i]!==y[i])return Math.sign(x[i]-y[i]);return 0}
function decode(s,max){if(typeof s!=='string'||s.length>Math.ceil(max/3)*4||s.length%4||!/^[A-Za-z0-9+/]*={0,2}$/.test(s))throw Error('Invalid package data.');const b=Buffer.from(s,'base64');if(b.length>max||b.toString('base64')!==s)throw Error('Invalid package data.');return b}
function manifestOf(envelope,key=PUBLIC_KEY){
 const raw=decode(envelope.manifest,8192),signature=decode(envelope.signature,1024);
 if(!crypto.verify('sha256',raw,key,signature))throw Error('Invalid update signature.');
 const m=JSON.parse(raw);
 if((m.channel!==undefined&&!['stable','beta'].includes(m.channel))||m.schema!==1||m.pluginId!==ID||m.packageId!==PACKAGE||!validVersion(m.version)||!Number.isSafeInteger(m.versionCode)||m.versionCode<1||typeof m.notes!=='string'||m.notes.length>4000)throw Error('Unknown update format.');
 for(const [name,max] of [['desktop',DESKTOP_MAX],['apk',APK_MAX]])if(!/^[a-f0-9]{64}$/.test(m[name+'Sha256'])||!Number.isSafeInteger(m[name+'Bytes'])||m[name+'Bytes']<1||m[name+'Bytes']>max)throw Error('Invalid package size or checksum.');
 return m;
}
function allowed(name){
 if(typeof name!=='string'||name.length>220||!name.split('/').every(p=>/^[A-Za-z0-9_][A-Za-z0-9_.-]*$/.test(p)&&!p.endsWith('.')&&!/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(p)))return false;
 if(/(?:^|\/)(?:config\.json|settings\.json|github\.token|node_modules|\.git)(?:\/|$)/i.test(name))return false;
 return /^(manifest\.json|index\.html|logo\.png|style\.css|js\/[\w.-]+\.(?:cjs|js)|viewer\/(?:[\w.-]+\.(?:mjs|cmd|ps1)|package\.json)|viewer\/(?:public|vendor)\/(?:[\w.-]+\/)*[\w.-]+\.(?:js|mjs|json|html|css|png|svg|txt))$/.test(name);
}
function verifyPackage(raw,key=PUBLIC_KEY){
 if(!Buffer.isBuffer(raw)||raw.length>MAX)throw Error('Update package is too large.');
 const e=JSON.parse(raw),m=manifestOf(e,key),desktop=decode(e.desktop,DESKTOP_MAX),apk=decode(e.apk,APK_MAX);
 if(desktop.length!==m.desktopBytes||sha(desktop)!==m.desktopSha256||apk.length!==m.apkBytes||sha(apk)!==m.apkSha256)throw Error('File checksums do not match.');
 const files=JSON.parse(desktop),seen=new Set(),out=new Map();
 if(!files||Array.isArray(files)||typeof files!=='object'||Object.keys(files).length>1000)throw Error('Invalid file list.');
 let total=0;for(const [name,data] of Object.entries(files)){if(!allowed(name)||seen.has(name.toLowerCase()))throw Error('Disallowed update path.');seen.add(name.toLowerCase());const b=decode(data,DESKTOP_MAX);total+=b.length;if(total>DESKTOP_MAX)throw Error('Plugin is too large.');out.set(name,b)}
 for(const n of ['manifest.json','index.html','logo.png','style.css','js/plugin.js','js/updates.cjs','js/update-install.cjs','viewer/managed-worker.mjs','viewer/server.mjs','viewer/public/index.html'])if(!out.has(n))throw Error('Incomplete update package.');
 const plugin=JSON.parse(out.get('manifest.json'));if(plugin.id!==ID||plugin.version!==m.version)throw Error('Plugin version mismatch.');
 return {m,e,files:out,apk};
}
function atomic(file,bytes){fs.mkdirSync(path.dirname(file),{recursive:true,mode:0o700});const tmp=file+'.'+crypto.randomBytes(8).toString('hex')+'.tmp';try{fs.writeFileSync(tmp,bytes,{flag:'wx',mode:0o600});fs.renameSync(tmp,file)}finally{try{fs.unlinkSync(tmp)}catch{}}}
function boundedFile(file,max=MAX){const s=fs.statSync(file);if(!s.isFile()||s.size>max)throw Error('Invalid file size.');return fs.readFileSync(file)}
function staged(root=ROOT()){return verifyPackage(boundedFile(path.join(root,'available.emcupdate')))}
function stage(raw,current,root=ROOT()){const pkg=verifyPackage(raw);if(compare(pkg.m.version,current)<0)throw Error('Downgrades are not allowed.');atomic(path.join(root,'available.emcupdate'),raw);return pkg.m}
function source(current,root=ROOT()){
 let cache=null,stamp='';
 function load(){try{const p=path.join(root,'available.emcupdate'),s=fs.statSync(p),next=s.size+':'+s.mtimeMs+':'+s.ino;if(next!==stamp){cache=staged(root);stamp=next}return cache?.m.version===current?cache:null}catch{cache=null;stamp='';return null}}
 return {status(){const p=load();return p?{available:true,desktopVersion:current,manifest:p.e.manifest,signature:p.e.signature}:{available:false,desktopVersion:current}},apk(version,hash){const p=load();return p&&p.m.version===version&&p.m.apkSha256===hash?p.apk:null}};
}
function dpapi(value,decrypt=false){
 if(process.platform!=='win32')throw Error('GitHub sign-in is available only on Windows.');
 const command=decrypt?'[System.Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect([Convert]::FromBase64String($s),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))':'[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::UTF8.GetBytes($s),$null,[Security.Cryptography.DataProtectionScope]::CurrentUser))';
 const exe=path.join(process.env.SystemRoot||'C:\\Windows','System32','WindowsPowerShell','v1.0','powershell.exe');
 return new Promise((resolve,reject)=>{const p=spawn(exe,['-NoProfile','-NonInteractive','-Command',"$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Security; $s=[Console]::In.ReadToEnd(); "+command],{windowsHide:true,stdio:['pipe','pipe','ignore']});let out='';p.stdout.on('data',b=>{out+=b;if(out.length>16000)p.kill()});let timer=setTimeout(()=>p.kill(),10000);p.on('error',()=>{clearTimeout(timer);reject(Error('Windows key store is unavailable.'))});p.on('close',code=>{clearTimeout(timer);code===0?resolve(out.trim()):reject(Error('Windows key store operation failed.'))});p.stdin.on('error',()=>{});p.stdin.end(value)});
}
function tokenPath(root=ROOT()){return path.join(root,'github.token')}
async function saveToken(token,root=ROOT()){if(!token){try{fs.unlinkSync(tokenPath(root))}catch(e){if(e.code!=='ENOENT')throw e}return}if(!/^[A-Za-z0-9_]{20,300}$/.test(token))throw Error('Invalid GitHub token.');atomic(tokenPath(root),await dpapi(token))}
async function readToken(root=ROOT()){try{return await dpapi(boundedFile(tokenPath(root),16384).toString('utf8'),true)}catch(e){if(e.code==='ENOENT')return '';throw e}}
// Use Node HTTPS even in Eagle's Electron renderer: no browser CORS,
// cookie jar, opaque redirects, or implicit credential forwarding.
function httpsFetch(url,{headers}){
 return new Promise((resolve,reject)=>{
  // Electron's DOM URL is not always recognized as a Node URL. The options
  // object can then be interpreted as a listener. Pass a primitive string,
  // and use Node-owned timeouts instead of a renderer AbortSignal.
  const req=require('https').get(String(url),{headers},res=>resolve({status:res.statusCode,ok:res.statusCode>=200&&res.statusCode<300,headers:{get:n=>res.headers[n.toLowerCase()]??null},body:res}));
  const deadline=setTimeout(()=>req.destroy(Error('GitHub request timed out.')),90000);
  req.once('close',()=>clearTimeout(deadline));req.on('error',reject);
  req.setTimeout(30000,()=>req.destroy(Error('GitHub request timed out.')));
 });
}
async function cancelBody(body){if(body?.cancel)await body.cancel();else body?.destroy?.()}
async function github(url,token,{binary=false,fetcher=httpsFetch,maxBytes}={}){
 let u=new URL(url);
 for(let i=0;i<4;i++){
  const api=u.hostname==='api.github.com';
  if(u.protocol!=='https:'||u.port||u.username||u.password||(!api&&!(binary&&(u.hostname==='github-releases.githubusercontent.com'||u.hostname==='release-assets.githubusercontent.com'||u.hostname==='objects.githubusercontent.com'))))throw Error('Disallowed GitHub redirect.');
  const headers={'Accept':binary?'application/octet-stream':'application/vnd.github+json','User-Agent':'WingShelf'};
  if(api){if(token)headers.Authorization='Bearer '+token;headers['X-GitHub-Api-Version']='2022-11-28'}
  const r=await fetcher(String(u),{headers,redirect:'manual'});
  if([301,302,303,307,308].includes(r.status)){const next=r.headers.get('location');await cancelBody(r.body);if(!next)throw Error('Missing GitHub redirect.');u=new URL(next,u);continue}
  if(!r.ok){await cancelBody(r.body);throw Error(r.status===404?'No release available or read access denied.':'GitHub returned HTTP '+r.status+'.')}
  const max=maxBytes??(binary?MAX:1024*1024);if(Number(r.headers.get('content-length'))>max){await cancelBody(r.body);throw Error('GitHub file is too large.')}
  const chunks=[];let size=0;for await(const b of r.body){size+=b.length;if(size>max)throw Error('GitHub file is too large.');chunks.push(Buffer.from(b))}
  const result=Buffer.concat(chunks);return binary?result:JSON.parse(result);
 }throw Error('Too many GitHub redirects.');
}
const channelOf=c=>c==='beta'?'beta':'stable';
const INTERVAL=6*60*60*1000;
function preferences(root=ROOT()){
 try{const p=JSON.parse(boundedFile(path.join(root,'update-preferences.json'),4096));return {channel:channelOf(p.channel),checked:{stable:Number(p.checked?.stable)||0,beta:Number(p.checked?.beta)||0}}}
 catch{return {channel:'stable',checked:{stable:0,beta:0}}}
}
function savePreferences(p,root=ROOT()){
 const v={channel:channelOf(p.channel),checked:{stable:Number(p.checked?.stable)||0,beta:Number(p.checked?.beta)||0}};
 atomic(path.join(root,'update-preferences.json'),JSON.stringify(v));return v;
}
function shouldCheck(p,now=Date.now()){const last=p.checked[p.channel];return now<last||now-last>=INTERVAL}
function selectRelease(releases,current,channel='stable'){
 if(!Array.isArray(releases)||!['stable','beta'].includes(channel))throw Error('Invalid release list or channel.');
 let best=null;
 for(const r of releases){
  if(r?.draft!==false||typeof r.prerelease!=='boolean'||(channel==='stable'&&r.prerelease)||typeof r.tag_name!=='string'||!r.tag_name.startsWith('v'))continue;
  const version=r.tag_name.slice(1);
  if(!validVersion(version)||compare(version,current)<0||best&&compare(version,best.version)<=0)continue;
  const assets=Array.isArray(r.assets)?r.assets.filter(x=>x?.name==='WingShelf-v'+version+'.emcupdate'):[];
  if(assets.length!==1)continue;
  const a=assets[0];if(a.state!=='uploaded'||!Number.isSafeInteger(a.id)||a.id<=0||!Number.isSafeInteger(a.size)||a.size<=0||a.size>MAX)continue;
  const manifests=r.assets.filter(x=>x?.name==='WingShelf-v'+version+'.update.json'&&x.state==='uploaded'&&Number.isSafeInteger(x.id)&&x.id>0&&Number.isSafeInteger(x.size)&&x.size>0&&x.size<=16384);
  best={version,channel:r.prerelease?'beta':'stable',asset:a.id,size:a.size,available:true,...(manifests.length===1?{manifestAsset:manifests[0].id}:{})};
 }
 return best||{available:false};
}
async function latest(token,current,channel='stable',options={}){
 const r=await github('https://api.github.com/repos/'+REPO+'/releases?per_page=30',token,options);
 const release=selectRelease(r,current,channel);
 if(release.available&&release.manifestAsset&&compare(release.version,current)>0){
  const raw=await github('https://api.github.com/repos/'+REPO+'/releases/assets/'+release.manifestAsset,token,{...options,binary:true,maxBytes:16384});
  const m=manifestOf(JSON.parse(raw));if(m.version!==release.version||m.channel!==release.channel)throw Error('Release notes do not match the signed release.');
  release.notes=m.notes;
 }
 return release;
}
async function download(release,token,current,root=ROOT(),options={}){
 if(!release?.available||!Number.isSafeInteger(release.asset)||release.asset<=0)throw Error('No update selected.');
 const b=await github('https://api.github.com/repos/'+REPO+'/releases/assets/'+release.asset,token,{...options,binary:true});
 const p=verifyPackage(b);if(p.m.version!==release.version||p.m.channel!==release.channel||b.length!==release.size)throw Error('Release version, size or channel does not match the signed package.');
 return stage(b,current,root);
}
module.exports={ROOT,MAX,ID,PACKAGE,REPO,PUBLIC_KEY,validVersion,compare,sha,allowed,manifestOf,verifyPackage,atomic,boundedFile,stage,staged,source,saveToken,readToken,tokenPath,github,latest,download,preferences,savePreferences,shouldCheck,selectRelease};
