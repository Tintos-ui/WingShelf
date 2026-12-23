import {loadInsights} from './library-insights.mjs';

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

export function createInsights({$, el, icon, api, offline, current, openMenu, nativeLink, preview}) {
  const dialog = $('insights-dialog'), opener = $('open-insights'), status = $('insights-status');
  const sections = ['overview','review','breakdown','device'].map(key => $('insights-' + key));
  const lists = ['types','suggestions','formats','folders','tags','history'].map(key => $('insights-' + key));
  let request = null, scope = null;
  opener.replaceChildren(icon('insights'), el('span','folder-name','Library Insights'));
  $('insights-close').replaceChildren(icon('close'));
  $('insights-refresh').replaceChildren(icon('refresh'));
  nativeLink($('insights-storage'), 'storage-overview', [], 'Storage overview · All libraries');

  function reset() {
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

  function statRow(stat, token) {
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
        if (preview(stat.ids.slice(), stat.label)) close();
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

  function renderCatalog(data, token) {
    if (!known(data?.total)) return false;
    $('insights-total').textContent = number(data.total);
    $('insights-overview').hidden = false;
    const render = stat => statRow(stat, token);
    for (const key of ['types','suggestions']) {
      const root = $('insights-' + key);
      for (const stat of data[key]) root.append(render(stat));
    }
    if (!data.total) {
      status.textContent = 'No media in this catalog.';
      return true;
    }
    $('insights-review').hidden = $('insights-breakdown').hidden = false;
    for (const key of ['formats','folders','tags']) paged($('insights-' + key),data[key],key,render);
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
    $('insights-scope').textContent = offline ? 'Downloaded offline subset' : 'Authorized live catalog';
    $('insights-refresh').disabled = true;
    status.textContent = 'Reading library…';
    dialog.dataset.state = 'loading';
    dialog.setAttribute('aria-busy','true');
    const [catalog,device] = await Promise.allSettled([
      loadInsights({api,hidden:new Set(hidden),edits:state.edits,signal}), deviceInfo(signal)
    ]);
    if (!dialog.open || request !== token || current().status?.libraryKey !== scope) return;
    status.textContent = '';
    const ok = renderCatalog(catalog.value,token);
    if (!ok) status.textContent = 'Catalog unavailable. Refresh to try again.';
    renderDevice(device.value);
    $('insights-refresh').disabled = false;
    dialog.dataset.state = ok ? 'ready' : 'error';
    dialog.setAttribute('aria-busy','false');
  }

  opener.onclick = () => {
    if (opener.hidden) return;
    openMenu(dialog.id);
    return refresh();
  };
  $('insights-refresh').onclick = refresh;
  return {
    close,
    update(state,changed) {
      opener.hidden = !state?.libraryInsights || !state.libraryName || !state.libraryKey;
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
