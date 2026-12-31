import test from 'node:test'
import assert from 'node:assert/strict'
import {provider} from '../ollama.mjs'
const model={name:'local:demo',digest:'a'.repeat(64)}
function setup(overrides={}){
 const calls=[]
 const transport=async(url,body,signal)=>{
  assert.equal(url.origin,'http://127.0.0.1:11434')
  calls.push({path:url.pathname,body})
  if(url.pathname==='/api/tags')return {models:[model,{...model,name:'other:cloud'}]}
  if(url.pathname==='/api/show')return {capabilities:['completion','vision'],...overrides.show}
  if(overrides.chat)return overrides.chat(signal)
  return {done:true,message:{content:body.format?'{"tags":["tree","tree","sky"],"title":"Tree","description":"Sky."}':'Response'}}
 }
 return {calls,api:provider({transport,authorize:overrides.authorize||(()=>true),approved:model,localOnly:overrides.localOnly??true})}
}
test('explicit model and preview, inert suggestions, chat has no implicit context',async()=>{
 const {api,calls}=setup()
 assert.deepEqual(await api.list(),[model])
 assert.equal((await api.ask({model,text:'hello'})).text,'Response')
 assert.equal(calls.find(c=>c.path==='/api/chat').body.messages[0].images,undefined)
 await assert.rejects(api.ask({model,poster:Buffer.from('synthetic')}))
 const result=await api.ask({model,poster:Buffer.from('synthetic'),reviewed:true})
 assert.deepEqual(result.tags,['tree','sky'])
 assert.equal(result.digest,model.digest)
 assert(!calls.some(c=>c.path.includes('pull')))
})
test('deny missing consent, cloud routing, stale model, oversized or unsupported input',async()=>{
 for(const flags of [{localOnly:false},{authorize:()=>false},{show:{remote_host:'remote'}},{show:{capabilities:['completion']}}]){
  const {api,calls}=setup(flags)
  await assert.rejects(api.ask({model,poster:Buffer.from('test'),reviewed:true}))
  assert(!calls.some(c=>c.path==='/api/chat'))
 }
 const {api}=setup()
 await assert.rejects(api.ask({model:{...model,digest:'b'.repeat(64)},text:'test'}))
 await assert.rejects(api.ask({model,text:'x'.repeat(8193)}))
 await assert.rejects(api.ask({model,poster:Buffer.alloc(524289),reviewed:true}))
})
test('single job, abort and permission revocation suppress responses',async()=>{
 const abort=new AbortController()
 const {api}=setup({chat:signal=>new Promise((_,reject)=>signal.addEventListener('abort',()=>reject(signal.reason)))})
 const pending=api.ask({model,text:'test',signal:abort.signal})
 await new Promise(r=>setImmediate(r))
 await assert.rejects(api.ask({model,text:'test'}),/busy/)
 abort.abort()
 await assert.rejects(pending)
 let active=true
 const revoked=setup({authorize:()=>active,chat:()=>{active=false;return {done:true,message:{content:'private'}}}})
 await assert.rejects(revoked.api.ask({model,text:'test'}),/authorization/)
})

test('a review binds the actual bytes before asynchronous discovery',async()=>{
 const {api,calls}=setup()
 const poster=Buffer.from('reviewed')
 const result=api.ask({model,poster,reviewed:true})
 poster.fill(0)
 await result
 assert.equal(calls.find(c=>c.path==='/api/chat').body.messages[0].images[0],Buffer.from('reviewed').toString('base64'))
})
test('reject ambiguous local identity and hide malformed response contents',async()=>{
 const transport=async()=>({models:[model,{...model,digest:'b'.repeat(64)}]})
 const api=provider({transport,authorize:()=>true,approved:model,localOnly:true})
 assert.deepEqual(await api.list(),[])
 const {api:bad}=setup({chat:()=>({done:true,message:{content:'non-json private detail'}})})
 await assert.rejects(bad.ask({model,poster:Buffer.from('demo'),reviewed:true}),/^Error: Invalid suggestions$/)
})
test('do not contact a provider for unreviewed inputs or oversized prompts',async()=>{
 const {api,calls}=setup()
 await assert.rejects(api.ask({model,poster:Buffer.from('demo')}))
 await assert.rejects(api.ask({model,text:'x'.repeat(8193)}))
 assert.equal(calls.length,0)
})

test('empty and truncated completions are not answers',async()=>{
 for(const [content,done_reason] of [['','stop'],['partial','length']]){
  const {api}=setup({chat:()=>({done:true,done_reason,message:{content}})})
  await assert.rejects(api.ask({model,text:'hello'}))
 }
})
