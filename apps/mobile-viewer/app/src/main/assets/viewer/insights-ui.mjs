import {mediaAsset} from './navigation.mjs';
import {parseGif,webpTimeline,fetchGif} from './gif.mjs';
import {animationSearch,sampleIndices,referenceSearch,offlineCoverage,loadInsights, scanLimit, scanPreviews, previewRange} from './library-insights.mjs';
import {normalizeFilter,hasTag} from './search.mjs';

// Only offer dynamic collections when the saved-search schema can faithfully
// represent the preview. A duplicate group is a snapshot, not a filter.
function ruleFor(section,stat){
  if(section==='sources')return {field:'website',q:stat.key};
  if(section==='types')return {type:stat.key};
  if(section==='formats'&&/^[a-z0-9]{1,16}$/i.test(stat.key))return {extension:stat.key};
  if(section==='tags')return {include:[stat.label]};
  if(section==='folders')return {folder:stat.key};
  if(section==='suggestions'&&stat.key==='source')return {missingSource:true};
  if(section==='suggestions'&&stat.key==='description')return {missingDescription:true};
  if(section==='suggestions'&&['untagged','uncategorized'].includes(stat.key))return {[stat.key]:true};
  return null;
}
export function collectionFilter(current,rule){
  const filter=normalizeFilter(current);
  if(!rule)return filter;
  if(rule.field==='website'&&(filter.missingSource||filter.q.trim()&&(filter.field!=='website'||filter.q.trim().toLowerCase()!==rule.q)))
    throw Error('Clear the conflicting text or missing source filter before saving a website.');
  for(const field of ['folder','extension','type']){
    if(rule[field]&&filter[field]&&filter[field]!=='all'&&filter[field]!==rule[field])
      throw Error('Remove the conflicting filter before saving.');
  }
  if(rule.include){
    const [tag]=rule.include;
    if(filter.untagged||hasTag(filter.exclude,tag)||filter.include.length&&filter.match==='any')
      throw Error('Remove conflicting tags or select Match all before saving.');
    if(!hasTag(filter.include,tag))filter.include.push(tag);
    if(filter.include.length>40||!hasTag(normalizeFilter(filter).include,tag))
      throw Error('This filter cannot be saved. Check the selected tags.');
    return filter;
  }
  if(rule.untagged&&filter.include.length||rule.uncategorized&&filter.folder)
    throw Error('Remove the conflicting filter before saving.');
  return normalizeFilter({...filter,...rule});
}

const known = value => Number.isSafeInteger(value) && value >= 0;
const number = value => known(value) ? value.toLocaleString('en-US') : 'Unavailable';
function size(bytes) {
  if (!known(bytes)) return 'Unavailable';
  const power = bytes ? Math.min(4, Math.floor(Math.log2(bytes) / 10)) : 0;
  return (bytes / (1024 ** power)).toLocaleString('en-US', {maximumFractionDigits:2}) +
    ' ' + ['B','KiB','MiB','GiB','TiB'][power];
}

// The native endpoint reports local receipts and storage only. The catalog
// remains usable if local accounting fails, and vice versa.
async function deviceInfo(signal) {
  const response = await fetch('/__eagle_mobile/insights', {signal, cache:'no-store', redirect:'error'});
  if (!response.ok) return null;
  const data = await response.json();
  return data?.status === 'unavailable' ? null : data;
}

// Only the Android offline origin serves a local poster without network fallback.
async function localAnimation(id,signal){
  if(!/^https:\/\/offline-[a-f0-9]{24}\.eagle\.invalid$/.test(location.origin))return null;
  const limits={bytes:8*1024*1024,pixels:2097152,frames:720,work:96000000};
  const bytes=new Uint8Array(await fetchGif('/api/media/'+encodeURIComponent(id),{
    signal,max:limits.bytes,fetcher:(url,options)=>fetch(url,{...options,cache:'no-store',redirect:'error',credentials:'omit',mode:'same-origin'})
  }));
  signal.throwIfAborted();
  const gif=bytes[0]===71;
  const info=gif?parseGif(bytes,limits):webpTimeline(bytes,limits);
  if(!info)return null;
  const delays=info.delays??info.frames.map(f=>f.delay);
  if(delays.length<2||info.width*info.height*delays.length>limits.work)return null;
  const decoder=new ImageDecoder({data:bytes,type:gif?'image/gif':'image/webp',preferAnimation:true});
  const close=()=>decoder.close();
  signal.addEventListener('abort',close,{once:true});
  try{
    await decoder.tracks.ready;
    if(decoder.tracks.selectedTrack?.frameCount!==delays.length)return null;
    const canvas=document.createElement('canvas');canvas.width=canvas.height=9;
    const ctx=canvas.getContext('2d',{willReadFrequently:true});
    ctx.imageSmoothingQuality='medium';
    const samples=[];
    let previous=-1;
    for(const frameIndex of sampleIndices(delays)){
      signal.throwIfAborted();
      if(previous===frameIndex){samples.push(samples.at(-1));continue}
      const {image}=await decoder.decode({frameIndex});
      try{
        if(image.displayWidth!==info.width||image.displayHeight!==info.height)return null;
        ctx.clearRect(0,0,9,9);ctx.drawImage(image,0,0,9,9);
        samples.push(ctx.getImageData(0,0,9,9).data);
        previous=frameIndex;
      }finally{image.close()}
    }
    return samples;
  }finally{signal.removeEventListener('abort',close);if(!signal.aborted)close()}
}

async function localPoster(id,signal) {
  if(!/^https:\/\/offline-[a-f0-9]{24}\.eagle\.invalid$/.test(location.origin))return null;
  const response=await fetch('/api/poster/'+encodeURIComponent(id),{
    signal,cache:'no-store',redirect:'error',credentials:'omit',mode:'same-origin'
  });
  const length=Number(response.headers.get('x-wingshelf-preview-bytes')??response.headers.get('content-length'));
  if(!response.ok||!/^image\/(png|jpeg|webp)$/i.test(response.headers.get('x-wingshelf-preview-type')??response.headers.get('content-type'))||
     !Number.isSafeInteger(length)||length<1||length>2*1024*1024){
    await response.body?.cancel();
    return null;
  }
  const blob=await response.blob();
  if(signal.aborted||blob.size!==length)return null;
  const frame=await createImageBitmap(blob,{resizeWidth:9,resizeHeight:9,resizeQuality:'medium'});
  try{
    if(signal.aborted)return null;
    const canvas=document.createElement('canvas');
    canvas.width=canvas.height=9;
    const context=canvas.getContext('2d');
    context.drawImage(frame,0,0,9,9);
    return context.getImageData(0,0,9,9).data;
  }finally{frame.close();}
}

export function createInsights({$, el, icon, api, offline, current, openMenu, nativeLink, preview, manualReview}) {
  const dialog = $('insights-dialog'), opener = $('open-insights'), status = $('insights-status');
  const sections = ['overview','coverage','review','breakdown','device'].map(key => $('insights-' + key));
  const lists = ['types','suggestions','sources','formats','folders','tags','history','duplicates','empty-list','unused-list'].map(key => $('insights-' + key));
  let request = null, scope = null;
  const organize=$('open-organization');
  let tools=false;
  organize.replaceChildren(icon('folder'),el('span','folder-name','Media Organization'));
  opener.replaceChildren(icon('insights'), el('span','folder-name','Library Insights'));
  $('insights-close').replaceChildren(icon('close'));
  $('insights-refresh').replaceChildren(icon('refresh'));
  nativeLink($('insights-storage'), 'storage-overview', [], 'Storage overview · All libraries');

  let scan=null;
  const scanButton=$('visual-scan'),progress=$('visual-progress');
  function clearVisual() {
    scan?.abort();
    scan=null;
    scanButton.onclick=$('visual-previous').onclick=$('visual-next').onclick=null;
    $('visual-range').textContent=scanButton.textContent='';
    $('visual-search').hidden=$('visual-results').hidden=true;
    $('visual-colors').replaceChildren();
    $('visual-similar').replaceChildren();
    progress.textContent='';
  }

  function reset() {
    clearVisual();
    $('compare-selection').hidden=$('compare-help').hidden=true;
    $('compare-selection').onclick=null;
    $('coverage-groups').replaceChildren();
    $('coverage-report').value=$('coverage-note').textContent='';
    $('coverage-details').open=false;
    request?.abort();
    request = null;
    for (const section of sections) section.hidden = true;
    for (const list of lists) list.replaceChildren();
    for (const id of ['total','recent','imports','bytes','library','scope']) $('insights-' + id).textContent = '';
    $('insights-refresh').disabled = false;
    dialog.setAttribute('aria-busy','false');
    dialog.dataset.state = 'closed';
    status.textContent = '';
  }
  function close() {
    if (!dialog.open) return false;
    reset();
    dialog.close();
    return true;
  }
  dialog.onclose = () => { if (!dialog.open) reset(); };
  dialog.addEventListener('cancel', event => { event.preventDefault(); close(); });
  $('insights-close').onclick = close;

  function statRow(stat, token, section) {
    const button = el('button','insights-row');
    button.type = 'button';
    button.dataset.key = stat.key;
    const count = el('strong','',number(stat.count));
    count.dataset.count = known(stat.count) ? String(stat.count) : '';
    button.append(el('span','',stat.label), count);
    button.disabled = !known(stat.count) || !stat.count || stat.ids?.length !== stat.count;
    if (!button.disabled) {
      button.setAttribute('aria-label','View '+stat.label+', '+count.textContent+' items');
      button.onclick = () => {
        if (!dialog.open || request !== token || current().status?.libraryKey !== scope) return;
        const label=section==='coverage'?stat.label+' · Snapshot':stat.label;
        if (preview(stat.ids.slice(), label, ruleFor(section,stat), section==='duplicates'||section==='similar')) close();
        else status.textContent = 'The gallery is loading. Try again in a moment.';
      };
    }
    return button;
  }

  // Keep the DOM bounded even for libraries with thousands of distinct tags.
  function paged(root, rows, label, render, limit=8) {
    if (!rows.length) {
      root.append(el('p','muted','No '+label+'.'));
      return;
    }
    const list = el('div', label === 'imports' ? '' : 'insights-list');
    const pages = el('div','insights-pager'), summary = el('span');
    const prev = el('button','icon-btn'), next = el('button','icon-btn');
    prev.type = next.type = 'button';
    prev.setAttribute('aria-label','Previous '+label);
    next.setAttribute('aria-label','Next '+label);
    prev.append(icon('back'));
    next.append(icon('next'));
    summary.setAttribute('role','status');
    pages.append(prev, summary, next);
    let offset = 0, visible = rows;
    function draw() {
      const shown = visible.slice(offset,offset+limit);
      list.replaceChildren(...shown.map(row => render(row)));
      pages.hidden = rows.length <= limit;
      prev.disabled = offset === 0;
      next.disabled = offset + limit >= visible.length;
      summary.textContent = shown.length ? (offset+1)+'–'+(offset+shown.length)+' of '+number(visible.length) :
        'No matching '+label+'.';
    }
    if (rows.length > limit && label !== 'imports') {
      const input = el('input');
      input.type = 'search';
      input.placeholder = 'Search '+label;
      input.setAttribute('aria-label', input.placeholder);
      input.oninput = () => {
        const query = input.value.toLowerCase().trim();
        visible = query ? rows.filter(row => row.label.toLowerCase().includes(query)) : rows;
        offset = 0;
        draw();
      };
      root.append(input);
    }
    prev.onclick = () => { offset -= limit; draw(); };
    next.onclick = () => { offset += limit; draw(); };
    root.append(list,pages);
    draw();
  }

  function renderDevice(data) {
    $('insights-device').hidden = false;
    $('insights-bytes').textContent = size(data?.localBytes);
    const history = data?.history, total = data?.totalImports;
    const valid = Array.isArray(history) && known(total) && history.length <= total &&
      (total === 0 || history.length > 0) && history.every(row => typeof row?.name === 'string' &&
        row.name.trim() && typeof row.ext === 'string' && known(row.importedAt) && row.importedAt > 0 &&
        Number.isFinite(new Date(row.importedAt).getTime()));
    $('insights-imports').textContent = valid ? number(total) : 'Unavailable';
    if (!valid) return;
    $('insights-recent').textContent = !total ? 'No completed imports on this device.' :
      history.length < total ? 'Latest '+history.length+' completed imports on this device.' : 'Completed imports on this device.';
    if (!total) return;
    paged($('insights-history'),history,'imports',entry => {
      const row = el('article');
      const date = new Date(entry.importedAt).toLocaleString('en-US',{dateStyle:'medium',timeStyle:'short'});
      row.append(el('span','',entry.name),el('small','muted',entry.ext.toUpperCase()+' · '+date));
      return row;
    },5);
  }

  function visualSearch(data,token){
    const [images,gifs]=data.types;
    const count=images.count+gifs.count;
    if(!offline||!count)return;
    const previous=$('visual-previous'),next=$('visual-next');
    const active=()=>dialog.open&&request===token&&current().status?.libraryKey===scope;
    let offset=0,ids,label;
    function selectRange(start){
      if(scan||!active()||start<0||start>=count)return;
      offset=start;
      ids=previewRange(data.types,start);
      label='Scan '+ids.length+' local preview'+(ids.length===1?'':'s');
      scanButton.textContent=label;
      $('visual-pages').hidden=count<=scanLimit;
      $('visual-range').textContent=number(start+1)+'–'+number(start+ids.length)+' of '+number(count);
      previous.disabled=!start;
      next.disabled=start+ids.length>=count;
      $('visual-results').hidden=true;
      $('visual-colors').replaceChildren();
      $('visual-similar').replaceChildren();
      progress.textContent=count>scanLimit?'Only previews in this range are compared.':'';
    }
    $('visual-search').hidden=false;
    previous.onclick=()=>selectRange(offset-scanLimit);
    next.onclick=()=>selectRange(offset+scanLimit);
    selectRange(0);
    scanButton.onclick=async()=>{
      if(!active())return;
      if(scan){
        scan.abort();
        $('visual-pages').hidden=count<=scanLimit;
        scan=null;
        progress.textContent='Scan canceled. No results retained.';
        scanButton.textContent=label;
        return;
      }
      const task=scan=new AbortController();
      $('visual-results').hidden=true;
      $('visual-colors').replaceChildren();
      $('visual-similar').replaceChildren();
      $('visual-pages').hidden=true;
      scanButton.textContent='Cancel scan';
      progress.textContent='Reading local previews…';
      try{
        const result=await scanPreviews(ids,localPoster,task.signal,n=>{
          if(active()&&scan===task)progress.textContent='Checking '+n+' of '+ids.length;
        });
        if(!active()||scan!==task)return;
        progress.textContent='Analyzed '+result.checked+' of '+result.attempted+' previews · '+
          (result.attempted-result.checked)+' unavailable';
        if(!result.checked)return;
        paged($('visual-colors'),result.colors,'colors',stat=>{
          const row=statRow(stat,token,'colors');
          const dot=el('span','visual-color');
          dot.style.backgroundColor=stat.key.toLowerCase();
          dot.setAttribute('aria-hidden','true');
          row.prepend(dot);
          return row;
        },12);
        paged($('visual-similar'),result.similar,'similar sets',stat=>statRow(stat,token,'similar'));
        $('visual-results').hidden=false;
      }catch{
        if(active()&&scan===task)progress.textContent='Scan interrupted. Try again.';
      }finally{
        if(scan===task){scan=null;scanButton.textContent=label;$('visual-pages').hidden=count<=scanLimit;}
      }
    };
  }

  $('coverage-select').onclick=()=>{
    const field=$('coverage-report');
    field.focus();field.select();
  };
  function renderCoverage(data,token){
    const state=current().status,groups=$('coverage-groups');
    const plan=offlineCoverage(data,state,offline);
    const mode=state.standalone?'On-device library':offline?'Downloaded subset':'Authorized live catalog';
    const lines=['WingShelf · '+mode,'Build '+number(state.appBuild)+' · API '+number(state.androidApi),
      'Visible items: '+number(data.total),data.types.map(row=>row.label+' '+number(row.count)).join(' · ')];
    let note;
    if(state.syncing)note='Sync in progress. Refresh after it finishes.';
    else if(!state.ready||state.offlineIndexReady!==true)
      note='Offline index unavailable. Check the library and storage, then refresh.';
    else if(state.standalone)
      note='Local catalog only. Use Media health to verify the original files.';
    else if(offline)
      note='Only the downloaded subset is visible. Open the live catalog to check what is missing.';
    else if(!plan)note='Comparison unavailable. Reopen the live catalog and refresh.';
    else{
      note='Current catalog IDs only. Index matches do not verify file contents. '+
        (plan.missing.count?'Preview missing items, then use Select & manage → Save offline.':
          data.total?'All visible items are indexed.':'No visible items to compare.');
      const rows=[plan.saved,plan.missing];
      const categories=plan.byType.filter(group=>group.count>0);
      if(categories.length>1)rows.push(...categories);
      for(const group of rows)groups.append(statRow(group,token,'coverage'));
      lines.push('In offline index: '+number(plan.saved.count),'Not downloaded: '+number(plan.missing.count));
      if(categories.length)lines.push('Missing by type: '+categories.map(group=>
        group.label.split(' · ')[0]+' '+number(group.count)).join(' · '));
    }
    if(!plan)lines.push(state.syncing?'Sync in progress':state.ready&&state.offlineIndexReady===true?
      'Offline index loaded. No live comparison.':'Offline index unavailable');
    lines.push('Catalog counts only. File integrity untested.');
    $('coverage-note').textContent=note;
    $('coverage-report').value=lines.join('\n');
    $('insights-coverage').hidden=false;
  }

  function renderCatalog(data, token) {
    if (!known(data?.total)) return false;
    $('insights-total').textContent = number(data.total);
    $('insights-overview').hidden = false;
    const render = section => stat => statRow(stat, token, section);
    for (const key of ['types','suggestions']) {
      const root = $('insights-' + key);
      for (const stat of data[key]) root.append(render(key)(stat));
    }
    if (!data.total) status.textContent = 'No media in this catalog.';
    renderCoverage(data,token);
    $('insights-review').hidden = false;
    visualSearch(data,token);
    $('insights-breakdown').hidden = !data.total;
    $('insights-duplicate-summary').textContent = data.compared===null?'Comparison unavailable. Update WingShelf Connect.':
      'Compared '+number(data.compared)+' of '+number(data.total)+' items. Possible matches share file size, format and dimensions. Review the originals before removing anything.';
    if(data.compared!==null)paged($('insights-duplicates'),data.duplicates,'duplicate groups',render('duplicates'));
    for(const [key,label] of [['empty','Empty folders'],['unused','Unused tags']]){
      const details=$('insights-'+key),entries=data[key];
      details.open=false;
      details.querySelector('summary').textContent=label+' · '+number(entries?.length);
      const list=$('insights-'+key+'-list');
      if(entries)paged(list,entries,label.toLowerCase(),item=>el('div','review-name',item.label));
      else list.append(el('p','muted','This catalog does not include a complete list.'));
    }
    $('insights-sources-section').hidden=!data.sourceLimit&&!data.sources?.length;
    if(data.sourceLimit)$('insights-sources').append(el('p','muted','More than 4,096 hosts. Website groups are unavailable.'));
    else if(data.sources?.length)paged($('insights-sources'),data.sources,'websites',render('sources'));
    for (const key of ['formats','folders','tags']) paged($('insights-' + key),data[key],key,render(key));
    return true;
  }

  async function refresh() {
    reset();
    const {status:state, hidden} = current();
    if (!dialog.open || !state?.libraryInsights || state.libraryKey !== scope) return close();
    const token = request = new AbortController();
    const signal = token.signal;
    $('insights-body').scrollTop = 0;
    $('insights-library').textContent = state.libraryName;
    $('insights-scope').textContent = state.standalone ? 'On-device library' : offline ? 'Downloaded offline subset' : 'Authorized live catalog';
    $('insights-refresh').disabled = true;
    status.textContent = 'Reading library…';
    dialog.dataset.state = 'loading';
    dialog.setAttribute('aria-busy','true');
    const [catalog,device] = await Promise.allSettled([
      loadInsights({api,hidden:new Set(hidden),edits:state.edits,knownTags:current().knownTags,signal}), deviceInfo(signal)
    ]);
    if (!dialog.open || request !== token || current().status?.libraryKey !== scope) return;
    status.textContent = '';
    const ok = renderCatalog(catalog.value,token);
    if (!ok) status.textContent = 'Catalog unavailable. Refresh to try again.';
    if(tools){
      $('insights-overview').hidden=$('insights-coverage').hidden=$('insights-breakdown').hidden=true;
      $('people-library').hidden=!offline||!state.localTrashReady||!ok||state.syncing||
        state.offlineIndexReady!==true||!state.metadataVersion;
      if(!$('people-library').hidden)nativeLink($('people-library'),'people',[],'People & Characters',!state.metadataBusy);
      if(ok&&state.standalone){
        const manual=manualReview(),button=$('compare-selection');
        $('compare-help').hidden=false;
        if(manual){
          button.hidden=false;
          button.textContent='Compare & pick · '+number(manual.count)+' selected';
          button.onclick=()=>{
            if(!dialog.open||request!==token)return;
            if(!manual.valid()){
              button.hidden=true;
              status.textContent='Selection changed. Refresh to review it.';
              return;
            }
            close();
            return manual.start();
          };
        }
      }
      $('organization-help').textContent=state.standalone?
        'Select one image in the gallery for Find similar images. Use selection actions for tags and bulk rename.':
        offline?'Check downloaded previews only. Compare & pick requires an on-device library.':
        'Review authorized catalog metadata. Open downloaded media offline for color search. Local comparisons require an on-device library.';
    }else{
      $('insights-review').hidden=true;
      renderDevice(device.value);
    }
    $('insights-refresh').disabled = false;
    dialog.dataset.state = ok ? 'ready' : 'error';
    dialog.setAttribute('aria-busy','false');
  }

  function enter(organization){
    tools=organization;
    $('insights-title').textContent=tools?'Media Organization':'Library Insights';
    if (opener.hidden) return;
    openMenu(dialog.id);
    return refresh();
  };
  opener.onclick=()=>enter(false);
  organize.onclick=()=>enter(true);
  $('insights-refresh').onclick = refresh;
  return {
    close,
    update(state,changed) {
      organize.hidden = opener.hidden = !state?.libraryInsights || !state.libraryName || !state.libraryKey;
      if (opener.hidden || scope !== state.libraryKey) close();
      else if (dialog.open && changed) {
        reset();
        dialog.dataset.state = 'stale';
        $('insights-library').textContent = state.libraryName;
        status.textContent = 'Library changed. Refresh to see the latest insights.';
      }
      scope = state?.libraryKey;
    }
  };
}

// A temporary selection, never a catalog mutation. Reuse the gallery's local
// snapshot, including its revision and hidden-item checks, even in Insights.
export function createShortlist({$,el,api,selection,replace,canSearch=()=>false,inGroup=()=>false,allowed,showPicks}){
  const motion=$('motion-scan'),hint=$('motion-note');
  const search=$('reference-search'),more=$('reference-more'),review=$('reference-review');
  const note=$('shortlist-note'),originalNote=note.textContent;
  const dialog=$('shortlist'),open=$('shortlist-open'),undo=$('shortlist-undo');
  const apply=$('shortlist-apply'),status=$('shortlist-count'),controls=$('shortlist-controls');
  const sides=['left','right'],card=side=>$('shortlist-'+side),pick=side=>$('shortlist-pick-'+side);
  let session=null,history=null;
  function current(scope){
    const now=selection();
    return !!now&&now.key===scope.key&&now.ids.length===scope.ids.length&&
      now.ids.every((id,i)=>scope.ids[i]===id);
  }
  function close(){
    session?.task?.abort();
    motion.hidden=hint.hidden=search.hidden=more.hidden=review.hidden=true;
    session=null;
    for(const side of sides)card(side).replaceChildren();
    controls.hidden=true;
    status.textContent='';
    if(dialog.open)dialog.close();
  }
  function reset(){
    history=null;
    undo.hidden=true;
    close();
  }
  function update(count,available){
    if(history&&!current(history.after)){history=null;undo.hidden=true}
    if(session&&!current(session.scope))close();
    const single=count===1&&available&&canSearch();
    open.hidden=!single&&(!available||!inGroup()||count<2);
    open.textContent=single?'Find similar images':'Compare & pick (2–100)';
    open.disabled=!single&&(count<2||count>100);
  }
  function render(){
    const {rows,ref,index,picks}=session;
    for(const side of sides){
      const pos=side==='left'?ref:index,row=rows[pos],root=card(side);
      const title=row.name||'Untitled',marked=picks.has(row.id);
      const button=pick(side);
      button.setAttribute('aria-pressed',String(marked));
      button.setAttribute('aria-label','Pick '+(side==='left'?'reference':'candidate')+' '+(pos+1)+', '+title);
      button.textContent=marked?'✓ Picked':'Pick';
      if(root.dataset.id===row.id&&root.children.length)continue;
      root.dataset.id=row.id;
      const image=el('img'),missing=el('p','shortlist-missing','Preview unavailable');
      image.alt='Preview of '+title;
      image.onerror=()=>image.replaceWith(missing);
      image.src=mediaAsset(row,'poster');
      const dimensions=row.width>0&&row.height>0?row.width+' × '+row.height:'Unknown dimensions';
      root.replaceChildren(image,el('strong','',title),el('span','',dimensions),
        el('span','',String(row.ext||'').toUpperCase()+' · '+size(row.size)),
        el('span','',row.rating?row.rating+' / 5':'Unrated'));
    }
    status.textContent=picks.size+' of '+rows.length+' picked.'+
      (rows.length>2?' Reference '+(ref+1)+' · Candidate '+(index+1)+'.':'');
    if(session.evidence){
      const n=session.evidence.get(rows[index].id);
      status.textContent+=n?' '+n+'/8 consecutive samples resemble the original selection.':' Original search image.';
    }
    $('shortlist-nav').hidden=$('shortlist-pin').hidden=$('shortlist-cycle').hidden=rows.length===2;
    $('shortlist-prev').disabled=$('shortlist-next').disabled=rows.length===2;
    if(session.task){
      apply.disabled=!picks.size;
      apply.textContent=picks.size?'View '+picks.size+' picked':'View picked items';
      return;
    }
    apply.disabled=!picks.size||picks.size===rows.length;
    apply.textContent=picks.size?'Select '+picks.size+' picked':'Select picked items';
  }
  function step(delta){
    if(!session?.rows)return;
    const s=session,n=s.rows.length;
    do{s.index=(s.index+n+delta)%n}while(s.index===s.ref);
    render();
  }
  $('shortlist-prev').onclick=()=>step(-1);
  $('shortlist-next').onclick=()=>step(1);
  $('shortlist-pin').onclick=()=>{
    if(!session?.rows)return;
    [session.ref,session.index]=[session.index,session.ref];
    render();
  };
  for(const side of sides)pick(side).onclick=()=>{
    if(!session?.rows)return;
    const {ref,index,picks,rows}=session,id=rows[side==='left'?ref:index].id;
    if(!picks.delete(id))picks.add(id);
    render();
  };
  $('shortlist-cancel').onclick=close;
  dialog.onclose=()=>{if(!dialog.open)close()};
  function live(s){
    if(session!==s||!dialog.open)return false;
    if(current(s.scope)&&(!s.task||canSearch()))return true;
    close();
    return false;
  }
  async function scanMore(s){
    if(!s||!s.task||s.scanning||!live(s))return;
    s.scanning=true;
    more.hidden=review.hidden=true;
    motion.disabled=true;
    status.textContent=s.motion?'Sampling animations on this device…':'Reading local previews…';
    try{
      if(!s.scan){
        const ids=await api(s.motion?'/api/local-animation-ids':'/api/local-visual-ids');
        if(!live(s))return;
        s.scan=s.motion?await animationSearch(s.scope.ids[0],ids.filter(allowed),localAnimation,s.task.signal):
          await referenceSearch(s.scope.ids[0],ids.filter(allowed),localPoster,s.task.signal);
      }
      const result=await s.scan.next((done,total)=>{
        if(session===s)status.textContent='Checking '+number(done)+' of '+number(total)+'…';
      });
      if(!live(s))return;
      s.ids=result.ids;s.evidence=result.evidence;
      const {checked,total,unavailable,matches}=result;
      status.textContent=number(checked)+' of '+number(total)+' checked · '+number(unavailable)+
        ' unavailable or low detail. '+(matches?number(matches)+(matches===1?' possible match.':' possible matches.'):'No matches so far.')+
        (matches>99?' Showing the closest 99.':'');
      more.hidden=checked===total;
      more.textContent='Scan next '+number(Math.min(total-checked,s.motion?12:2*scanLimit));
      review.hidden=!matches;
      review.textContent='Compare & pick ('+number(s.ids.length)+')';
    }catch(e){
      if(live(s))status.textContent=e.message||'Search unavailable. Try again.';
    }finally{s.scanning=false;if(session===s)motion.disabled=false}
  }
  async function compare(s){
    if(!s||!live(s)||s.scanning||!s.ids||s.ids.length<2)return;
    search.hidden=true;
    $('shortlist-title').textContent='Compare & pick';
    note.textContent=s.task?'Visual suggestions only. Picks open in a temporary gallery. Back restores the original selection.':originalNote;
    status.textContent='Reading selected items…';
    try{
      const {items}=await api('/api/items-by-id?ids='+s.ids.join(','));
      if(!live(s))return;
      if(items.length!==s.ids.length||items.some((row,i)=>row.id!==s.ids[i]||row.isDeleted||
          (s.task&&!allowed(row.id))))throw Error('Selection unavailable');
      s.rows=items;
      controls.hidden=false;
      render();
      if(s.task)pick('left').focus();
    }catch{
      if(session!==s)return;
      controls.hidden=true;
      s.rows=null;
      status.textContent='Cannot review these items. Close and reselect them.';
    }
  }
  motion.onclick=()=>{
    const s=session;
    if(!s?.task||s.scanning||!live(s)||motion.hidden)return;
    s.motion=!s.motion;s.scan=null;s.ids=null;
    motion.textContent=s.motion?'Back to still previews':'Compare animation frames';
    return scanMore(s);
  };
  more.onclick=()=>scanMore(session);
  review.onclick=()=>compare(session);
  function manualReview(){
    const scope=selection();
    if(!scope||scope.ids.length<2||scope.ids.length>100)return null;
    return {count:scope.ids.length,valid:()=>current(scope),start:()=>current(scope)&&begin(scope)};
  }
  open.onclick=()=>{
    const scope=selection();
    if(scope&&(scope.ids.length===1||inGroup()))return begin(scope);
  };
  async function begin(scope){
    if(!scope||session||!scope.ids.length||scope.ids.length>100)return;
    const single=scope.ids.length===1;
    if(single&&!canSearch())return;
    const s=session={scope,picks:new Set(),ref:0,index:1,ids:scope.ids};
    controls.hidden=true;
    $('shortlist-help').open=false;
    search.hidden=!single;
    $('shortlist-title').textContent=single?'Find similar images':'Compare & pick';
    dialog.showModal();
    if(!single)return compare(s);
    s.task=new AbortController();
    motion.hidden=hint.hidden=true;
    if(typeof ImageDecoder!=='undefined'){
      try{
        const {items}=await api('/api/items-by-id?ids='+scope.ids[0]);
        if(!live(s))return;
        motion.hidden=hint.hidden=!['gif','webp'].includes(items[0]?.ext);
        motion.textContent='Compare animation frames';
      }catch{if(!live(s))return}
    }
    return scanMore(s);
  };
  apply.onclick=()=>{
    if(!session?.rows||apply.disabled||!live(session))return;
    const {scope,picks}=session;
    const ids=session.ids.filter(id=>picks.has(id));
    if(session.task){
      if(!ids.length||!ids.every(allowed))return reset();
      reset();
      showPicks(ids);
      return;
    }
    history={before:scope.ids,after:{key:scope.key,ids}};
    close();
    undo.hidden=false;
    replace(ids);
    undo.focus();
  };
  undo.onclick=()=>{
    if(!history||!current(history.after))return reset();
    const ids=history.before;
    reset();
    replace(ids);
    (open.hidden?$('selection-more'):open).focus();
  };
  return {update,reset,close,manualReview};
}
