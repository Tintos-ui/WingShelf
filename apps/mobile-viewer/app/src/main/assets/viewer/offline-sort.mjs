const collator=new Intl.Collator('de',{numeric:true,sensitivity:'base'});
export const sortKeys=new Set(['import-desc','import-asc','name-asc','name-desc','rating-desc','rating-asc','size-desc','size-asc','resolution-desc','resolution-asc','modified-desc','modified-asc','type-asc']);
export function sortCatalog(rows,key='import-desc'){
  const result=[...rows];
  if(!sortKeys.has(key))key='import-desc';
  // The HTTP API already supplies the snapshot in -CREATEDATE order.
  // Use an explicit importedAt only if it exists for every relevant item.
  if(key.startsWith('import-')&&!result.every(x=>Number(x.importedAt)>0)){
    return key==='import-asc'?result.reverse():result;
  }
  const desc=key.endsWith('-desc')?-1:1;
  const field=key.split('-')[0];
  const value=x=>{
    switch(field){
      case 'import':return x.importedAt;
      case 'rating':return x.rating;
      case 'size':return x.size;
      case 'resolution':return x.width*x.height;
      case 'modified':return x.modifiedAt||null;
      default:return null;
    }
  };
  return result.sort((a,b)=>{
    if(field==='name')return desc*collator.compare(a.name,b.name)||a.id.localeCompare(b.id);
    if(field==='type')return collator.compare(a.ext,b.ext)||collator.compare(a.name,b.name)||a.id.localeCompare(b.id);
    const av=value(a),bv=value(b);
    // Missing file timestamps always sort last, regardless of direction.
    if(av==null||bv==null)return av==null&&bv==null?a.id.localeCompare(b.id):av==null?1:-1;
    return desc*(Number(av)-Number(bv))||a.id.localeCompare(b.id);
  });
}
