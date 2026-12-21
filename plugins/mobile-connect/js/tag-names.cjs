'use strict';
// Match names independently of case while retaining actual Eagle tag identities.
const tagKey=t=>t.toLowerCase();
function canonicalName(name,catalog){
 const matches=[...new Set(catalog)].filter(t=>tagKey(t)===tagKey(name));
 return matches.includes(name)?name:matches.length===1?matches[0]:matches.length?null:name;
}
function addedTags(base,desired,current,catalog,allowNameDisclosure){
 const original=new Set(base),used=new Set(desired.filter(t=>original.has(t)).map(tagKey));
 const known=[...new Set([...current,...base,...catalog])],out=[];
 for(const name of desired){
  if(original.has(name)){out.push(name);continue}
  const key=tagKey(name);
  if(used.has(key))continue; // do not add another spelling to this item
  const canonical=canonicalName(name,known);
  if(canonical===null||canonical!==name&&!allowNameDisclosure&&!current.includes(canonical)&&!base.includes(canonical)){
   // Never disclose a name from a protected-only tag catalog.
   throw Object.assign(Error('Tag spelling conflicts with the library. Refresh tags and choose an existing spelling.'),{status:409});
  }
  out.push(canonical);used.add(key);known.push(canonical);
 }
 return out;
}
module.exports={tagKey,canonicalName,addedTags};
