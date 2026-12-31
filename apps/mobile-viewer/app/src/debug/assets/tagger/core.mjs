// Scratch catalog only. No provider, credential or path fields are accepted.
function check(ok){if(!ok)throw Error('Check your selection or preset.')}
const key=x=>x.normalize('NFC').toLowerCase()
function clean(x,n=48){
  check(typeof x==='string' && x.length<=n && !/[\x00-\x1f\x7f]/.test(x))
  return x.trim().normalize('NFC')
}
function list(xs){
  check(Array.isArray(xs)&&xs.length<=48)
  const out=new Map()
  for(const raw of xs){
    const x=clean(raw)
    check(x&&!x.includes(','))
    if(!out.has(key(x)))out.set(key(x),x)
  }
  return [...out.values()]
}
export function preset(input){
  const base={version:1,frames:3,side:96,parallel:1,mode:'merge',tags:true,title:false,description:false,vocabulary:[],skip:[]}
  check(input&&typeof input==='object'&&!Array.isArray(input)&&Object.keys(input).every(k=>Object.hasOwn(base,k)))
  const p={...base,...input}
  check(p.version===1&&[1,3,5].includes(p.frames)&&[64,96,160].includes(p.side)&&[1,2].includes(p.parallel))
  check(['merge','replace'].includes(p.mode))
  const toggles=[p.tags,p.title,p.description]
  check(toggles.every(t=>typeof t==='boolean')&&toggles.some(Boolean))
  for(const k of ['vocabulary','skip'])p[k]=Object.freeze(list(p[k]))
  return Object.freeze(p)
}
export function plan(input,count){
  check(Number.isInteger(count)&&count>0&&count<=5)
  const animation=Array.isArray(input)
  if(animation)check(input.length>0&&input.length<=240&&input.every(n=>Number.isSafeInteger(n)&&n>0))
  const duration=animation?input.reduce((a,b)=>a+b,0):input
  check(Number.isSafeInteger(duration)&&duration>0&&duration<=600000)
  const result=[]
  for(let k=0;k<count;k++){
    const ms=Math.floor(duration*(k+.5)/count)
    if(!animation){if(result.at(-1)?.ms!==ms)result.push({ms});continue}
    let t=0
    const index=input.findIndex(n=>(t+=n)>ms)
    if(result.at(-1)?.index!==index)result.push({index,ms})
  }
  return result
}
export function merge(existing,proposed,p){
  const names=new Map(p.vocabulary.map(x=>[key(x),x]))
  const skipped=new Set(p.skip.map(key))
  const fresh=list(proposed).filter(x=>!skipped.has(key(x))&&(!names.size||names.has(key(x)))).map(x=>names.get(key(x))||x)
  if(p.mode==='replace'){check(fresh.length>0);return list(fresh)}
  return list([...existing,...fresh])
}
export function probe(frames){
  check(frames.length>0&&frames.length<=5)
  const colors=new Set()
  for(const data of frames){
    check(data.length%4===0&&data.length<=160*160*4)
    const mean=[0,0,0]
    let weight=0
    for(let i=0;i<data.length;i+=4){
      for(let j=0;j<3;j++)mean[j]+=data[i+j]*data[i+3]
      weight+=data[i+3]
    }
    check(weight>0)
    const max=Math.max(...mean)
    colors.add(max-Math.min(...mean)<20*weight?'neutral':['red','green','blue'][mean.indexOf(max)])
  }
  const tags=[...colors]
  return {tags,title:tags.join(' / '),description:'Mean color channels in '+frames.length+' samples: '+tags.join(', ')+'.'}
}
export function session(items){
  check(items.length>0&&items.length<=6)
  const copy=x=>({...x,tags:[...x.tags]})
  const rows=new Map(items.map(x=>[x.id,copy(x)])),history=[]
  check(rows.size===items.length)
  return {
    read(id){return copy(rows.get(id))},
    commit(id,value,p,revision){
      this.commitReviewed([{id,value,revision}],p)
    },
    commitReviewed(entries,p){
      check(entries.length>0&&entries.length<=rows.size)
      check(new Set(entries.map(x=>x.id)).size===entries.length)
      const staged=entries.map(({id,value,revision})=>{
        const old=rows.get(id)
        check(old&&old.revision===revision)
        const next=copy(old)
        if(p.tags)next.tags=merge(old.tags,value.tags,p)
        if(p.title){next.title=clean(value.title,120);check(next.title)}
        if(p.description){next.description=clean(value.description,500);check(next.description)}
        if(next.title===old.title&&next.description===old.description&&JSON.stringify(next.tags)===JSON.stringify(old.tags))
          throw Error('No changes. Check the allowed and skipped tags.')
        next.revision++
        return {old,next}
      })
      history.push(staged.map(x=>x.old))
      for(const {next} of staged)rows.set(next.id,next)
    },
    undo(){
      check(history.length)
      for(const old of history.pop())rows.set(old.id,{...old,revision:rows.get(old.id).revision+1})
    }
  }
}
