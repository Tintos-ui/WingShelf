import {imageExts, videoExts} from './navigation.mjs';
import {tagKey} from './search.mjs';

const validId = id => typeof id === 'string' && /^[a-zA-Z0-9_-]{1,100}$/.test(id);
const present = value => typeof value === 'string' ? Boolean(value.trim()) : null;
const list = value => Array.isArray(value) && value.every(v => typeof v === 'string') ? value : null;
function unavailable() { throw Error('Catalog unavailable. Refresh the library and try again.'); }

// One compact response keeps all comparisons within the same catalog. Neither
// descriptions nor links, titles, local paths or media are sent for analysis.
export function insightsProjection(items, folders, {local=false}={}) {
  const data = {folders:[], rows:[]};
  const exact = new Map(), possible = new Map();
  data.uncompared=[];
  // Reject the whole analysis instead of reporting totals for a truncated set.
  let remaining = 16 * 1024 * 1024;
  function add(target, value) {
    remaining -= JSON.stringify(value).length + 1;
    if (remaining < 0) throw Object.assign(Error('Catalog too large for on-device analysis.'), {status:413});
    target.push(value);
  }
  for (const {id, name, parentId} of folders) add(data.folders, {id,name,parentId:parentId || null});
  for (const row of items) {
    if (row.isDeleted) continue;
    add(data.rows, {id:row.id, ext:row.ext, tags:list(row.tags), folders:list(row.folders),
      hasSource:present(row.url), hasDescription:present(row.annotation)});
    // Original revisions on an Eagle download are not content hashes.
    // A real local SHA-256 can establish equality. Other views may only
    // suggest files with the same nonzero size, extension and dimensions.
    const digest = local && typeof row.sha256==='string' && /^[a-f0-9]{64}$/.test(row.sha256);
    if (!digest && !(typeof row.ext==='string' && row.ext &&
      [row.size,row.width,row.height].every(n=>Number.isSafeInteger(n)&&n>0))) {
      add(data.uncompared,row.id);
      continue;
    }
    const index = digest ? exact : possible;
    const key = digest ? row.sha256 : [row.ext.toLowerCase(),row.size,row.width,row.height].join(':');
    let ids = index.get(key);
    if (!ids) index.set(key,ids=[]);
    ids.push(row.id);
  }
  data.duplicates=[];
  // Return the reviewed IDs only. Do not expose hashes or media details.
  for (const index of [exact,possible]) for (const ids of index.values()) {
    if (ids.length>1) add(data.duplicates,{exact:index===exact,ids});
  }
  return data;
}

const stat = (key, label) => ({key,label,count:0,ids:[]});
function include(group, id) {
  if (group.count !== null) group.count = group.ids.push(id);
}
function unknown(group) {
  group.count = null;
  group.ids = [];
}
function missing(group, flag, id) {
  if (flag === false) include(group, id);
  else if (flag !== true) unknown(group);
}
function group(map, key, label, id) {
  if (!map.has(key)) map.set(key, stat(key,label));
  include(map.get(key), id);
}
function sorted(map) {
  const compare = new Intl.Collator('en',{numeric:true}).compare;
  return [...map.values()].sort((a,b) => (b.count ?? -1) - (a.count ?? -1) ||
    compare(a.label,b.label) || compare(a.key,b.key));
}
function folderGroups(folders) {
  const source = new Map(), result = new Map();
  let labelBudget = 2 * 1024 * 1024;
  for (const f of folders) {
    if (!validId(f?.id) || source.has(f.id)) unavailable();
    source.set(f.id,f);
  }
  function visit(id, depth) {
    if (result.has(id)) return result.get(id);
    const f = source.get(id);
    if (!f || depth > 256) unavailable();
    const prefix = f.parentId ? visit(f.parentId, depth + 1).label + ' / ' : '';
    const label = prefix + (typeof f.name === 'string' && f.name || 'Untitled folder');
    // Paths can expand quadratically when a tree degenerates into a chain.
    if (label.length > 4096 || (labelBudget -= label.length) < 0) unavailable();
    const entry = stat(id,label);
    result.set(id,entry);
    return entry;
  }
  for (const id of source.keys()) visit(id,0);
  return result;
}
function check(signal) {
  if (signal?.aborted) throw signal.reason || new DOMException('Analysis cancelled.', 'AbortError');
}

// The active source is the authorized desktop catalog, a downloaded snapshot
// or one on-device library. Caller-provided journal overlays never add rows.
export async function loadInsights({api, hidden = new Set(), edits = {}, signal, knownTags}) {
  check(signal);
  const data = await api('/api/insights', {signal});
  check(signal);
  if (!Array.isArray(data?.rows) || !Array.isArray(data.folders)) unavailable();
  const types = [stat('image','Images'),stat('gif','GIFs'),stat('video','Videos'),stat('other','Other')];
  const formats = new Map(), tags = new Map(), folders = folderGroups(data.folders);
  const untagged = stat('untagged','Without tags'), uncategorized = stat('uncategorized','Without a folder');
  const description = stat('description','Missing description'), source = stat('source','Missing source link');
  const seen = new Set();
  let total = 0;
  for (const row of data.rows) {
    if (!validId(row?.id) || seen.has(row.id)) unavailable();
    const id = row.id;
    seen.add(id);
    if (seen.size % 1024 === 0) {
      // Allow WebView to paint and process Back on large catalogs.
      await new Promise(resolve => setTimeout(resolve,0));
      check(signal);
    }
    if (hidden.has(id)) continue;
    total++;
    const entry = edits instanceof Map ? edits.get(id) : edits?.[id];
    const patch = entry?.patch || {};
    const ext = typeof row.ext === 'string' ? row.ext.trim().toLowerCase() : '';
    include(types[ext === 'gif' ? 1 : imageExts.has(ext) ? 0 : videoExts.has(ext) ? 2 : 3],id);
    group(formats,ext || '(unknown)',ext ? ext.toUpperCase() : 'Unknown format',id);
    const keywords = list('tags' in patch ? patch.tags : row.tags);
    const assigned = list('folders' in patch ? patch.folders : row.folders);
    missing(untagged,keywords && keywords.length > 0,id);
    missing(uncategorized,assigned && assigned.length > 0,id);
    missing(description,'annotation' in patch ? present(patch.annotation) : row.hasDescription,id);
    missing(source,'url' in patch ? present(patch.url) : row.hasSource,id);
    // Match the gallery's case-insensitive search while preserving the first
    // observed spelling. An item containing two variants still counts once.
    if (keywords) {
      const keys = new Set();
      for (const name of keywords) {
        const key = tagKey(name);
        if (!keys.has(key)) group(tags,key,name,id);
        keys.add(key);
      }
    }
    // Count direct assignments only. Never label an invisible folder.
    if (assigned) for (const key of new Set(assigned)) if (folders.has(key)) include(folders.get(key),id);
  }
  if (untagged.count === null) for (const item of tags.values()) unknown(item);
  if (uncategorized.count === null) for (const item of folders.values()) unknown(item);
  const duplicates=[], reported=new Set();
  if (Array.isArray(data.duplicates)) for (const match of data.duplicates) {
    if (!Array.isArray(match?.ids)) unavailable();
    const ids=[];
    for (const id of match.ids) {
      if (!seen.has(id)||reported.has(id)) unavailable();
      reported.add(id);
      if (!hidden.has(id)) ids.push(id);
    }
    if (ids.length<2) continue;
    const key='duplicates-'+(duplicates.length+1);
    const label=(match.exact===true?'Identical files':'Possible match')+' · '+(duplicates.length+1);
    duplicates.push({key,label,ids,count:ids.length});
  }
  const parents=new Set(data.folders.map(f=>f.parentId).filter(Boolean));
  const empty=uncategorized.count===null?null:sorted(folders).filter(f=>!f.count&&!parents.has(f.key));
  const declared=list(data.knownTags)||list(knownTags);
  const unused=declared&&untagged.count!==null?new Map():null;
  if (unused) for (const name of declared) {
    const key=tagKey(name);
    if(name.trim()&&!tags.has(key)) unused.set(key,stat(key,name));
  }
  let compared=null;
  if(Array.isArray(data.uncompared)){
    compared=total;
    for(const id of data.uncompared){
      if(!seen.has(id)||reported.has(id))unavailable();
      reported.add(id);
      if(!hidden.has(id))compared--;
    }
  }
  return {total, types, formats:sorted(formats), tags:sorted(tags), folders:sorted(folders),
    duplicates,compared,empty,unused:unused?sorted(unused):null,
    suggestions:[untagged,uncategorized,description,source]};
}
