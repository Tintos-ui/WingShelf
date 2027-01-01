// Pure previews. The native store remains responsible for validating and committing edits.
export const titleKey=name=>name.trim().normalize('NFC').toLowerCase();

function valid(name){
  if(!name||name.length>240||name!==name.trim()||/[\\/:*?"<>|\x00-\x1f\x7f]/.test(name)||
      name.endsWith('.')||/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(name))
    throw Error('Use a valid title of up to 240 characters without path characters.');
  return name;
}

export function sequence(prefix,count,start='1',digits='3'){
  const stem=prefix.trim();
  if(!stem||!Number.isInteger(count)||count<1||count>100)throw Error('Enter a title prefix.');
  if(!/^[0-9]{1,6}$/.test(start)||Number(start)+count-1>999999||!/^([1-6])$/.test(digits))
    throw Error('Use whole numbers from 0 to 999999 and 1–6 digits.');
  return Array.from({length:count},(_,i)=>valid(stem+' '+String(Number(start)+i).padStart(Number(digits),'0')));
}

// Bound expansion even for long titles from older libraries. No regular expressions.
function replaceText(text,find,replacement){
  if(!find)throw Error('Enter text to find. Matching is case-sensitive.');
  let at=0,output='',next=text.indexOf(find);
  if(next<0)return text;
  while(next>=0){
    output+=text.slice(at,next)+replacement;
    if(output.length>240)throw Error('A replacement exceeds 240 characters.');
    at=next+find.length;
    next=text.indexOf(find,at);
  }
  return output+text.slice(at);
}

export function renamePlan(rows,{mode,prefix='',suffix='',find='',replacement='',start,digits},taken){
  if(!rows.length||rows.length>100||!['number','affix','replace'].includes(mode))throw Error('Review the selection.');
  const numbered=mode==='number'?sequence(prefix,rows.length,start,digits):null;
  const changes=[],unchanged=new Set(),targets=new Set();
  for(const [i,{id,name:before}] of rows.entries()){
    const after=numbered?numbered[i]:mode==='affix'?prefix+before+suffix:replaceText(before,find,replacement);
    if(before===after){unchanged.add(titleKey(before));continue}
    valid(after);
    const key=titleKey(after);
    if(targets.has(key))throw Error('Several items would have the same title: '+after);
    targets.add(key);
    changes.push({id,before,after});
  }
  if(!changes.length)throw Error('No titles would change.');
  for(const {after} of changes){
    const key=titleKey(after);
    if(taken.has(key)||unchanged.has(key))throw Error('Title already in use: '+after);
  }
  return changes;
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

export function planTextBatch(rows,field,mode,value){
  if(!['url','annotation'].includes(field)||!rows?.length||rows.length>100)throw Error('Choose 1–100 items.');
  const clear=mode==='clear'&&value==='';
  if(!clear&&!value)throw Error(field==='url'?'Enter a source link.':'Enter a description.');
  if(!clear&&field==='url'&&!/^https?:\/\/[^\s]+$/i.test(value))throw Error('Enter an HTTP or HTTPS source link.');
  if(!clear&&!['replace','fill'].includes(mode)&&!(mode==='append'&&field==='annotation'))throw Error('Choose a valid update.');
  const ids=[],lines=[],limit=field==='url'?4096:65536;
  for(const row of rows){
    const old=row[field];
    if(typeof old!=='string')throw Error('Missing field data. Reopen the selection.');
    const change=mode==='fill'?old==='':mode==='append'?old!==value&&!old.endsWith('\n'+value):old!==value;
    const label=change?(clear?'Clear':mode==='append'&&old?'Append':old?'Replace':'Fill'):'Keep';
    if(change){
      if(value.length+(mode==='append'&&old?old.length+1:0)>limit)
        throw Error('Text too long for '+row.name+'. Shorten it before applying.');
      ids.push(row.id);
    }
    const excerpt=old.slice(0,80).replace(/\s+/g,' ')+(old.length>80?'…':'');
    lines.push(label+' · '+String(row.name).replace(/\s+/g,' ')+(old?' · '+excerpt:''));
  }
  return {action:{field,mode,value,ids},lines};
}
