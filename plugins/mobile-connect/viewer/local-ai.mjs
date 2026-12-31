import {createHash} from 'node:crypto';
import http from 'node:http';
import {provider} from './ollama.mjs';

const reject=status=>{throw Object.assign(Error('Local AI unavailable.'),{status})};
const remote=x=>!x || typeof x!=='object'||'remote_host' in x||'remote_model' in x||'error' in x;

// A port is injectable for isolated loopback fixtures only. No proxy or redirect.
export function loopback(port=11434){
  return (url,body,signal)=>new Promise((resolve,fail)=>{
    if(!['/api/status','/api/tags','/api/show','/api/chat'].includes(url.pathname))return fail(Error());
    const request=http.request({hostname:'127.0.0.1',port,path:url.pathname,agent:false,signal,
      method:body?'POST':'GET',headers:{'Content-Type':'application/json',Accept:'application/json'}},async response=>{
      try{
        if(response.statusCode!==200)throw Error();
        const chunks=[];
        let size=0;
        const limit=url.pathname==='/api/show'?4194304:262144;
        for await(const data of response){
          if((size+=data.length)>limit)throw Error();
          chunks.push(data);
        }
        resolve(JSON.parse(Buffer.concat(chunks).toString('utf8')));
      }catch{response.destroy();fail(Error('Local response unavailable.'))}
    });
    request.on('error',()=>fail(Error('Local service unavailable.')));
    request.end(body?JSON.stringify(body):undefined);
  });
}

const endpoint=path=>new URL(path,'http://127.0.0.1:11434');
async function localModels(send,signal){
  const {models}=await send(endpoint('/api/tags'),null,signal);
  if(!Array.isArray(models)||models.length>256)reject(503);
  return models.filter(m=>!remote(m)&&typeof m.name==='string'&&/^[a-zA-Z0-9][a-zA-Z0-9_./:-]{0,159}$/.test(m.name)
    &&!m.name.includes('..')&&!/cloud/i.test(m.name)&&typeof m.digest==='string'&&/^[a-f0-9]{64}$/.test(m.digest)
    &&models.filter(x=>x?.name===m.name).length===1).map(({name,digest})=>({name,digest}));
}

function checked(send,check,checkImage){
  return async(url,body,signal)=>{
    signal.throwIfAborted();
    await check();
    const status=await send(endpoint('/api/status'),null,signal);
    if(remote(status)||status.cloud?.disabled!==true)reject(503);
    await check();
    signal.throwIfAborted();
    if(url.pathname==='/api/chat'&&checkImage){
      await checkImage();
      await check();
      signal.throwIfAborted();
    }
    const value=await send(url,body,signal);
    if(remote(value))reject(503);
    return value;
  };
}

// Leave shared Eagle requests alone but free this device's slot immediately.
async function interruptible(action,signal){
  let abort;
  const cancelled=new Promise((_,fail)=>{
    abort=()=>fail(Error('Cancelled'));
    signal.addEventListener('abort',abort,{once:true});
  });
  try{
    signal.throwIfAborted();
    return await Promise.race([action(),cancelled]);
  }finally{signal.removeEventListener('abort',abort)}
}

export function localAI(send=loopback()){
  const grants=new Map();
  let busy=false;
  function revoke(id){
    grants.get(id)?.controller.abort();
    grants.delete(id);
  }
  function allowed(id){return Boolean(grants.get(id)?.models)}
  async function allow(id,check=async()=>{}){
    revoke(id);
    const grant={controller:new AbortController(),times:[]};
    grants.set(id,grant);
    try{
      const signal=AbortSignal.any([grant.controller.signal,AbortSignal.timeout(5000)]);
      const guard=()=>interruptible(check,signal);
      const models=await localModels(checked(send,guard),signal);
      await guard();
      signal.throwIfAborted();
      if(!models.length)reject(503);
      grant.models=models;
    }catch(e){if(grants.get(id)===grant)revoke(id);throw e}
  }
  async function run(device,input,check,disconnected,readPreview,checkItem=async()=>{}){
    if(!allowed(device))reject(403);
    if(busy)reject(429);
    const grant=grants.get(device),now=Date.now();
    grant.times=grant.times.filter(t=>now-t<60000);
    if(grant.times.length>=20)reject(429);
    grant.times.push(now);
    const {op,name,digest,text,id,reviewed,revision}=input??{};
    const signal=AbortSignal.any([disconnected,grant.controller.signal,AbortSignal.timeout(35000)]);
    const guard=async()=>{await interruptible(check,signal);signal.throwIfAborted()};
    const checkImage=op==='suggest'?()=>interruptible(()=>checkItem(id,signal),signal):null;
    const transport=checked(send,guard,checkImage);
    const match=m=>m.name===name&&m.digest===digest;
    busy=true;
    try{
      if(op==='list'){
        const present=await localModels(transport,signal);
        await guard();
        return {models:present.filter(m=>grant.models.some(g=>g.name===m.name&&g.digest===m.digest))};
      }
      let bytes;
      if(op==='preview'||op==='suggest'){
        if(typeof id!=='string'||!/^[a-zA-Z0-9_-]{1,100}$/.test(id)||'poster' in input)reject(400);
        await guard();
        const image=await interruptible(()=>readPreview(id,signal),signal);
        bytes=image.bytes;
        const original=image.original===true;
        await guard();
        const hash=createHash('sha256').update(id).update(original?'1':'0').update('\0').update(bytes).digest('hex');
        if(op==='preview')return {original,poster:bytes.toString('base64'),revision:hash};
        if(reviewed!==true||revision!==hash)reject(409);
      }
      const approved=grant.models.find(match);
      if(!approved)reject(409);
      const api=provider({approved,localOnly:true,transport,authorize:()=>!signal.aborted});
      let result;
      if(op==='inspect'){
        if(!(await api.list(signal)).length)reject(409);
        const {capabilities}=await transport(endpoint('/api/show'),{model:name},signal);
        if(!Array.isArray(capabilities)||!capabilities.includes('completion'))reject(422);
        result={name,digest,vision:capabilities.includes('vision')};
      }else if(op==='chat'){
        result=await api.ask({model:approved,text,signal});
      }else if(op==='suggest'){
        result=await api.ask({model:approved,poster:bytes,reviewed,signal});
      }else reject(400);
      if(checkImage)await checkImage();
      await guard();
      return result;
    }finally{busy=false}
  }
  return {allow,revoke,allowed,run,close(){for(const id of grants.keys())revoke(id)}};
}

// Bound decoded dimensions before returning any file to the requesting phone.
export function boundedStill(bytes){
  const fits=(w,h)=>w>0&&h>0&&w<=4096&&h<=4096&&w*h<=4194304;
  if(bytes.length<24||bytes.length>524288)return false;
  if(bytes.subarray(0,16).toString('hex')==='89504e470d0a1a0a0000000d49484452'){
    for(let p=8;p+12<=bytes.length;){
      const length=bytes.readUInt32BE(p),type=bytes.toString('ascii',p+4,p+8);
      if(type==='acTL'||p+length+12>bytes.length)return false;
      if(type==='IEND')return fits(bytes.readUInt32BE(16),bytes.readUInt32BE(20));
      p+=length+12;
    }
    return false;
  }
  if(bytes.readUInt16BE(0)!==0xffd8||bytes.readUInt16BE(bytes.length-2)!==0xffd9)return false;
  for(let p=2;p+9<=bytes.length;){
    if(bytes[p++]!==255)return false;
    const marker=bytes[p++],length=bytes.readUInt16BE(p);
    if(length<2||p+length>bytes.length||marker===0xda)return false;
    if([0xc0,0xc1,0xc2].includes(marker))
      return length>=8&&fits(bytes.readUInt16BE(p+5),bytes.readUInt16BE(p+3));
    p+=length;
  }
  return false;
}
