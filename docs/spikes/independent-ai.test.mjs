// Design model only. No network, model, Eagle, disk reads or real images.
// The policy flags represent independent trusted enforcement, never phone input.
import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const pixels=Buffer.from([255,0,0,255,0,0,255,255]);
const bundle=hash('synthetic-vision-fixture');

function fixture(){
  const trusted={
    authenticated:true,encrypted:true,paired:true,nonce:1,peer:'lab-pc',
    isolated:true,egressDenied:true,cloudDisabled:true,controlledEndpoint:true,
    installed:new Map([['vision',bundle]]),model:'vision',digest:bundle,vision:true,
    library:'mobile',revision:3,media:'two-pixels',granted:true
  };
  let job;
  const calls=[];
  function guard(ticket){
    const s=trusted;
    for(const key of ['authenticated','encrypted','paired','isolated','egressDenied','cloudDisabled',
      'controlledEndpoint','vision','granted'])if(s[key]!==true)throw Error(key);
    if('remote_host' in s||'remote_model' in s||s.installed.get(s.model)!==s.digest||!s.digest)
      throw Error('unknown provider');
    for(const key of ['library','media','revision','model','digest','nonce','peer'])
      if(s[key]!==ticket[key])throw Error('context changed');
  }
  function approve(bytes){
    const {library,media,revision,model,digest,nonce,peer}=trusted;
    const ticket={library,media,revision,model,digest,nonce,peer,hash:hash(bytes),spent:false};
    guard(ticket);
    return async function send(bytes,run){
      if(ticket.spent||job||!bytes.length||bytes.length>2**20)throw Error('request rejected');
      ticket.spent=true;
      const copy=Buffer.from(bytes);
      guard(ticket);
      if(hash(copy)!==ticket.hash)throw Error('preview changed');
      job=new AbortController();
      const {signal}=job;
      try{
        calls.push(hash(copy));
        const result=await run(copy,signal);
        signal.throwIfAborted();
        guard(ticket);
        return result;
      }finally{job=null;copy.fill(0)}
    };
  }
  return {trusted,calls,approve,cancel(){job?.abort()},revoke(){trusted.granted=false;trusted.nonce++;job?.abort()}};
}

test('transport and runner are independent preconditions before dispatch',async()=>{
  for(const patch of [{authenticated:false},{encrypted:false},{paired:false},{egressDenied:undefined},
    {isolated:false},{controlledEndpoint:false},{cloudDisabled:false},{cloudDisabled:undefined},
    {remote_host:'example.invalid'},{remote_model:'vision'},{model:'unknown'},{digest:hash('replaced')},
    {library:'other'},{revision:4},{peer:'another-pc'},{vision:false}]){
    const f=fixture(),send=f.approve(pixels);
    Object.assign(f.trusted,patch);
    await assert.rejects(send(pixels,async()=>{}));
    assert.deepEqual(f.calls,[]);
  }
});

test('only the reviewed synthetic buffer is consumed once',async()=>{
  const f=fixture(),send=f.approve(pixels);
  await assert.rejects(send(Buffer.alloc(8),async()=>{}),/preview changed/);
  assert.deepEqual(f.calls,[]);
  const again=f.approve(pixels),input=Buffer.from(pixels);
  const answer=again(input,async bytes=>{await Promise.resolve();return hash(bytes)});
  input.fill(0);
  assert.equal(await answer,hash(pixels));
  await assert.rejects(again(pixels,async()=>{}));
  assert.deepEqual(f.calls,[hash(pixels)]);
});

test('cancel and revoke discard delayed output; changed context never receives a reply',async()=>{
  for(const action of ['cancel','revoke','change']){
    const f=fixture(),{promise,resolve}=Promise.withResolvers();
    const response=f.approve(pixels)(pixels,()=>promise);
    if(action==='change')f.trusted.revision++;else f[action]();
    resolve('late result');
    await assert.rejects(response);
    if(action==='revoke')assert.throws(()=>f.approve(pixels));
    else assert.equal(await f.approve(pixels)(pixels,async()=>'new suggestion'),'new suggestion');
  }
});
