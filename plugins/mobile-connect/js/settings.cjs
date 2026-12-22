'use strict';
const fs=require('fs');
const path=require('path');
const os=require('os');
const {randomBytes,scrypt}=require('crypto');
const {promisify}=require('util');
const derive=promisify(scrypt);
const defaults=Object.freeze({host:'0.0.0.0',port:41732,mode:'password',autoStart:false,autoLibrary:'',editLibrary:'',importLibrary:'',nodePath:'',salt:'',passwordHash:''});
function normalize(raw={}){
  const validHash=typeof raw.passwordHash==='string'&&/^[a-f0-9]{128}$/.test(raw.passwordHash)&&typeof raw.salt==='string'&&/^[a-f0-9]{32}$/.test(raw.salt);
  const editLibrary=typeof raw.editLibrary==='string'&&path.isAbsolute(raw.editLibrary)&&/\.library$/i.test(raw.editLibrary)?raw.editLibrary:'';
  return {host:raw.host==='127.0.0.1'?'127.0.0.1':'0.0.0.0',
    port:Number.isInteger(raw.port)&&raw.port>=1024&&raw.port<=65535?raw.port:41732,
    // Only an explicitly saved test mode is password-free. Missing/invalid values fail closed.
    mode:raw.mode==='test'?'test':'password',
    autoStart:raw.autoStart===true&&typeof raw.autoLibrary==='string'&&!!raw.autoLibrary,
    autoLibrary:typeof raw.autoLibrary==='string'?raw.autoLibrary:'',
    editLibrary,
    importLibrary:typeof raw.importLibrary==='string'&&path.isAbsolute(raw.importLibrary)&&sameLibrary(raw.importLibrary,editLibrary)?editLibrary:'',
    nodePath:typeof raw.nodePath==='string'?raw.nodePath:'',
    salt:validHash?raw.salt:'',passwordHash:validHash?raw.passwordHash:''};
}
function location(){return path.join(process.env.APPDATA||path.join(os.homedir(),'AppData','Roaming'),'EagleMobileConnect','settings.json')}
function load(file=location()){
  try{return normalize(JSON.parse(fs.readFileSync(file,'utf8')))}
  catch(e){if(e.code==='ENOENT')return {...defaults};throw new Error('Could not read settings. Check the file: '+file)}
}
function save(settings,file=location()){
  const clean=normalize(settings);
  fs.mkdirSync(path.dirname(file),{recursive:true,mode:0o700});
  const tmp=file+'.'+randomBytes(8).toString('hex')+'.tmp';
  try{fs.writeFileSync(tmp,JSON.stringify(clean,null,2)+'\n',{mode:0o600,flag:'wx'});fs.renameSync(tmp,file)}
  finally{try{fs.unlinkSync(tmp)}catch{}}
  return clean;
}
function sameLibrary(a,b){
  if(!a||!b)return false;
  return path.relative(path.resolve(a),path.resolve(b))==='';
}
function mayAutostart(settings,library){
  return settings.autoStart&&sameLibrary(settings.autoLibrary,library);
}
async function withPassword(settings,password){
  if(!password)return normalize(settings);
  if(typeof password!=='string'||password.length<12||password.length>512)throw Error('The password must contain 12–512 characters.');
  const salt=randomBytes(16).toString('hex');
  const hash=await derive(password,salt,64);
  return normalize({...settings,salt,passwordHash:hash.toString('hex')});
}
module.exports={defaults,normalize,load,save,location,sameLibrary,mayAutostart,withPassword};
