import {preset,merge,session,probe} from './core.mjs'
import {ids,sample} from './samples.mjs'
const $=id=>document.getElementById(id)
function add(parent,type,text=''){
  const el=document.createElement(type);el.textContent=text;parent.append(el);return el
}
function action(parent,text,fn,primary=false){
  const b=add(parent,'button',text)
  if(primary)b.className='primary'
  b.onclick=()=>{try{$('notice').textContent='';fn()}catch(e){$('notice').textContent=e.message}}
  return b
}
const catalog=session(ids.map(id=>({id,revision:1,title:id,description:'Original caption',tags:['Sample']})))
const choices=ids.map(id=>{
  const label=add($('choices'),'label'),box=add(label,'input')
  box.type='checkbox';box.value=id;box.onchange=count;label.append(id);return box
})
const selected=()=>choices.filter(x=>x.checked).map(x=>x.value)
function count(){
  const n=selected().length
  $('status').textContent=n+' selected · up to '+$('frames').value+' samples per animation or video'
  $('preview').disabled=!n
  $('all').textContent=n===ids.length?'Clear selection':'Select six'
}
$('all').onclick=()=>{const next=selected().length!==ids.length;choices.forEach(b=>b.checked=next);count()}
$('frames').onchange=count
const csv=s=>s.split(',').map(t=>t.trim()).filter(Boolean)
function read(){
  const values={}
  for(const [key,def] of Object.entries(preset({}))){
    if(key==='version')continue
    const el=$(key)
    values[key]=typeof def==='boolean'?el.checked:typeof def==='number'?Number(el.value):Array.isArray(def)?csv(el.value):el.value
  }
  return preset(values)
}
$('export').onclick=()=>{
  try{$('json').value=JSON.stringify(read());$('notice').textContent=''}catch(e){$('notice').textContent=e.message}
}
$('import').onclick=()=>{
  try{
    const next=preset(JSON.parse($('json').value))
    for(const [k,v] of Object.entries(next)){
      if(k==='version')continue
      if(typeof v==='boolean')$(k).checked=v
      else $(k).value=Array.isArray(v)?v.join(', '):v
    }
    count();$('notice').textContent=''
  }catch{$('notice').textContent='Invalid preset. Check fields and limits.'}
}
let rows=[],settings,epoch=0,busy=false,undos=0
const jobs=new Set()
function stop(){
  epoch++;for(const controller of jobs)controller.abort();jobs.clear()
  busy=false
  for(const row of rows)if(row.state==='loading')row.state='pending'
}
function reset(){stop();rows=[];$('setup').disabled=false;render();count()}
window.addEventListener('pagehide',stop)
function field(parent,label,value){
  const input=add(add(parent,'label',label),'input')
  input.value=value;input.maxLength=1024;input.autocomplete='off';return input
}
function render(){
  const cards=$('cards'),actions=$('actions')
  cards.replaceChildren();actions.replaceChildren()
  const marked=()=>rows.filter(row=>row.state==='review'&&row.approved)
  const replace=settings?.mode==='replace'&&settings.tags
  const submit=action(actions,'',()=>{
    const group=marked()
    if(group.length<2)return
    catalog.commitReviewed(group.map(r=>({id:r.id,revision:r.revision,value:{...r.edit,tags:csv(r.edit.tags)}})),settings)
    undos++
    for(const row of group)row.state='applied'
    render()
  },true)
  function updateGroup(){
    const n=marked().length
    submit.hidden=busy||n<2
    submit.textContent=(replace?'Replace tags in ':'Apply to ')+n+' reviewed samples'
  }
  updateGroup()
  for(const row of rows){
    const el=add(cards,'article'),old=catalog.read(row.id)
    add(el,'h2',row.id+' · '+row.state)
    add(el,'p',[old.title,old.tags.join(', '),old.description].join(' · '))
    if(row.frames){
      const strip=add(el,'div');strip.className='frames'
      for(const f of row.frames){
        const figure=add(strip,'figure')
        f.canvas.setAttribute('aria-label',row.id+' at '+f.ms+' milliseconds')
        figure.append(f.canvas);add(figure,'figcaption',(f.ms/1000).toFixed(2)+' s')
      }
    }
    if(row.state==='error')add(el,'p','Preview unavailable. Check decoder support, retry or skip.')
    if(busy)continue
    if(row.state==='error')action(el,'Retry',()=>{row.state='pending';run()})
    if(row.state==='review'){
      add(el,'small','Local color probe v1 · sample measurements only')
      const mark=action(el,'',()=>{row.approved=!row.approved;syncMark()})
      function syncMark(){
        mark.setAttribute('aria-pressed',String(!!row.approved))
        mark.textContent=row.approved?'Remove from batch':'Include in batch'
        updateGroup()
      }
      syncMark()
      for(const k of ['tags','title','description'])if(settings[k]){
        const input=field(el,k==='tags'?settings.mode==='replace'?'Replace all tags':'Tags to merge':k,row.edit[k])
        input.oninput=()=>{row.edit[k]=input.value;row.approved=false;syncMark()}
      }
      action(el,settings.mode==='replace'&&settings.tags?'Replace in sample':'Apply to sample',()=>{
        catalog.commit(row.id,{...row.edit,tags:csv(row.edit.tags)},settings,row.revision)
        undos++;row.state='applied';render()
      },true)
    }
    if(!['applied','skipped'].includes(row.state))action(el,'Skip',()=>{row.state='skipped';row.frames=null;render()})
  }
  const done=rows.filter(r=>!['pending','loading'].includes(r.state)).length
  $('status').textContent=done+' / '+rows.length+' processed · '+rows.filter(r=>r.state==='applied').length+' applied'
  if(busy){action(actions,'Cancel',()=>{stop();render()});return}
  if(rows.some(r=>r.state==='pending'))action(actions,'Resume',run)
  const ready=rows.filter(r=>r.state==='ready')
  if(ready.length)action(actions,'Measure '+ready.length+' locally',()=>{
    for(const r of ready){
      const proposal=probe(r.frames.map(f=>f.canvas.getContext('2d').getImageData(0,0,f.canvas.width,f.canvas.height).data))
      const tags=merge([],proposal.tags,{...settings,mode:'merge'})
      r.edit={...proposal,tags:tags.join(', ')};r.state='review'
    }
    render()
  },true)
  if(undos)action(actions,'Undo last edit',()=>{catalog.undo();undos--;reset()})
  if(rows.length)action(actions,'New selection',reset)
}
async function run(){
  if(busy)return
  busy=true
  const generation=++epoch
  const todo=rows.filter(r=>r.state==='pending')
  async function worker(){
    while(generation===epoch&&todo.length){
      const r=todo.shift(),controller=new AbortController()
      jobs.add(controller);r.state='loading';render()
      const timer=setTimeout(()=>controller.abort(),8000)
      try{
        const frames=await sample(r.id,settings,controller.signal)
        if(generation!==epoch)return
        r.frames=frames;r.state='ready'
      }catch{if(generation===epoch)r.state='error'}
      finally{clearTimeout(timer);jobs.delete(controller)}
    }
  }
  await Promise.all(Array.from({length:settings.parallel},worker))
  if(generation===epoch){busy=false;render()}
}
$('preview').onclick=()=>{
  try{
    settings=read();$('notice').textContent=''
    rows=selected().map(id=>({id,state:'pending',revision:catalog.read(id).revision}))
    $('setup').disabled=true;run()
  }catch(e){$('notice').textContent=e.message}
}
count()
