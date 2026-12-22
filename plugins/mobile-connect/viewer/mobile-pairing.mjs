import {randomBytes,createHash} from 'node:crypto';
import {readFileSync,writeFileSync,mkdirSync,renameSync,unlinkSync} from 'node:fs';
import path from 'node:path';
import os from 'node:os';
const secret=()=>randomBytes(32).toString('hex');
const hash=value=>createHash('sha256').update(value).digest('hex');
const valid=value=>typeof value==='string'&&/^[a-f0-9]{64}$/.test(value);
const error=(status,message)=>Object.assign(new Error(message),{status});
export function deviceStorePath(){return path.join(process.env.APPDATA||path.join(os.homedir(),'AppData','Roaming'),'EagleMobileConnect','devices.json')}
export class MobilePairing{
  constructor({file=deviceStorePath(),libraryRoot,now=Date.now}){
    if(!libraryRoot)throw Error('Library for device pairing is missing.');
    // Labels are for display only. Credentials and library identity remain scoped
    // to the canonical root even when two directories have the same basename.
    const name=path.win32.basename(libraryRoot).replace(/\.library$/i,'').replace(/[\p{Cc}\u202a-\u202e\u2066-\u2069]/gu,' ').trim();
    this.libraryName=name.slice(0,80).replace(/[\uD800-\uDBFF]$/,'').trim()||'Eagle library';
    this.file=file;this.now=now;this.scope=hash(process.platform==='win32'?path.resolve(libraryRoot).toLowerCase():path.resolve(libraryRoot));this.code=null;
    try{this.data=JSON.parse(readFileSync(file,'utf8'));if(!valid(this.data.serverId)||!Array.isArray(this.data.devices)||this.data.devices.some(d=>!valid(d.scope)||!valid(d.hash)||!valid(d.id)||typeof d.name!=='string'))throw Error()}
    catch(e){if(e.code!=='ENOENT')throw Error('Could not read device file.');this.data={serverId:secret(),devices:[]};this.save()}
  }
  save(){mkdirSync(path.dirname(this.file),{recursive:true,mode:0o700});const tmp=this.file+'.'+secret()+'.tmp';try{writeFileSync(tmp,JSON.stringify(this.data,null,2)+'\n',{flag:'wx',mode:0o600});renameSync(tmp,this.file)}finally{try{unlinkSync(tmp)}catch{}}}
  issue(){return this.code={value:secret(),expires:this.now()+3*60_000}}
  active(){if(this.code?.expires>this.now())return this.code;this.code=null;return null}
  pair(code,name){
    if(!valid(code)||code!==this.active()?.value)throw error(401,'Pairing code invalid or expired. Generate a new QR code.');
    if(typeof name!=='string'||!name.trim()||name.length>80)throw error(400,'Invalid device name.');
    if(this.data.devices.length>=100)throw error(409,'Device list is full. Unpair a device first.');
    const token=secret(),now=this.now(),d={id:secret(),hash:hash(token),scope:this.scope,name:name.trim(),pairedAt:now,lastSeen:now};
    this.data.devices.push(d);try{this.save()}catch(e){this.data.devices.pop();throw e}this.code=null;
    return {token,deviceId:d.id,serverId:this.data.serverId};
  }
  credential(req){
    const header=req.headers.authorization;
    if(header!==undefined)return {present:true,token:typeof header==='string'?/^Bearer ([a-f0-9]{64})$/.exec(header)?.[1]:null};
    const cookie=String(req.headers.cookie??'');
    return {present:/(?:^|;\s*)eagle_device=/.test(cookie),token:cookie.match(/(?:^|;\s*)eagle_device=([a-f0-9]{64})(?:;|$)/)?.[1]};
  }
  authenticate(req){
    const {present,token}=this.credential(req);
    return {present,device:valid(token)?this.data.devices.find(d=>d.scope===this.scope&&d.hash===hash(token))??null:null};
  }
  status(device){this.touch(device);return {serverId:this.data.serverId,deviceId:device.id,readOnly:true,name:device.name,libraryId:this.scope,libraryName:this.libraryName}}
  touch(device){if(!device)return;const now=this.now();if(now-device.lastSeen>=30_000){const previous=device.lastSeen;device.lastSeen=now;try{this.save()}catch{device.lastSeen=previous}}}
  list(){return this.data.devices.filter(d=>d.scope===this.scope).map(({id,name,pairedAt,lastSeen})=>({id,name,pairedAt,lastSeen}))}
  revoke(id){const previous=this.data.devices;this.data.devices=previous.filter(d=>!(d.scope===this.scope&&d.id===id));try{this.save()}catch(e){this.data.devices=previous;throw e}}
}
