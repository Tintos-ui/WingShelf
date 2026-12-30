// Pure previews. The native store remains responsible for validating and committing edits.
export function sequence(prefix,count){
  const stem=prefix.trim();
  if(!stem||stem.length>236||/[\\/:*?"<>|\x00-\x1f]/.test(stem)||!Number.isInteger(count)||count<1||count>100)
    throw Error('Enter a filename prefix without path characters.');
  return Array.from({length:count},(_,i)=>stem+' '+String(i+1).padStart(3,'0'));
}

export function suggestions(rows){
  const words=new Map();
  for(const row of rows){
    const tokens=String(row.name||'').toLowerCase().match(/[\p{L}]{3,32}/gu)||[];
    for(const token of new Set(tokens)){
      if(!['img','dsc','jpg','jpeg','png','gif','mp4','video','screenshot'].includes(token))
        words.set(token,(words.get(token)||0)+1);
    }
  }
  return [...words].filter(([,n])=>n>=2).sort((a,b)=>b[1]-a[1]||a[0].localeCompare(b[0]))
    .slice(0,6).map(([word])=>word);
}

export function related(item,rows){
  const tags=new Set((item.tags||[]).map(t=>t.toLowerCase()));
  const folders=new Set(item.folders||[]);
  return rows.filter(x=>x.id!==item.id).map(x=>{
    const shared=(x.tags||[]).filter(t=>tags.has(t.toLowerCase()));
    const folder=(x.folders||[]).some(f=>folders.has(f));
    const reason=[...shared.slice(0,3),folder?'Same folder':''].filter(Boolean).join(' · ');
    return {id:x.id,reason,score:shared.length*3+Number(folder)};
  }).filter(x=>x.score).sort((a,b)=>b.score-a.score).slice(0,8);
}
