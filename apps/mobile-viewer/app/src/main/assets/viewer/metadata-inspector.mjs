import {canonicalTagName, hasTag} from './search.mjs';

// Explicit allowlist. Unknown fields (including location) never reach the DOM.
const labels = {
  name:'Title', annotation:'Description', tags:'Keywords', url:'Source link',
  creator:'Creator', created:'Created', modified:'Modified', format:'Format',
  width:'Width', height:'Height', duration:'Duration', bytes:'Size',
  orientation:'Orientation', model:'Camera model', make:'Camera maker', frames:'Frames', codec:'Codec'
};
const targets = {name:'Name', annotation:'Description', tags:'Tags', url:'Source link'};
const messages = {
  loading:'Reading the local original…',
  unavailable:'Original unavailable on this device. Save it offline to inspect its metadata.',
  malformed:'Could not read the file metadata. The file may be damaged.',
  unsupported:'Metadata is unavailable for this format.',
  partial:'Only some metadata could be read from this file.',
  ok:'Read from the local original. Your file stays unchanged.'
};
const display = value => Array.isArray(value) ? value.join(' · ') : String(value ?? '');
const text = value => typeof value === 'string' && value.trim() && value.length <= 65536 && !value.includes('\0');
function safeLink(value) {
  try {
    const url = new URL(value);
    return /^https?:$/.test(url.protocol) && !url.username && !url.password && !/\s/.test(value);
  } catch { return false; }
}
function readable(key, value) {
  if (key === 'tags') return Array.isArray(value) && value.length > 0 && value.length <= 500 &&
    value.every(tag => text(tag) && tag.length <= 256 && !/[\x00-\x1f]/.test(tag));
  if (key === 'url') return text(value) && safeLink(value);
  if (['width','height','duration','bytes','frames'].includes(key)) return Number.isFinite(value) && value >= 0;
  return text(value) || key === 'orientation' && Number.isFinite(value);
}
function format(key, value) {
  if (key === 'bytes') return value.toLocaleString('en-US') + ' bytes';
  if (key === 'duration') return value + ' s';
  if (key === 'width' || key === 'height') return value + ' px';
  return display(value);
}
function mapped(key, original, current, catalog) {
  if (key === 'tags') {
    // Preserve all assigned tags, including existing legacy case variants.
    const result = [...current], names = catalog();
    for (const tag of original) {
      if (hasTag(result, tag.trim())) continue;
      const canonical = canonicalTagName(tag, names);
      if (!canonical || result.length >= 500) return null;
      result.push(canonical);
    }
    return result;
  }
  if (key === 'name') {
    const name = original.trim();
    if (name.length > 240 || /[\\/:*?"<>|\x00-\x1f]/.test(name) || /\.$/.test(name) ||
        /^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\.|$)/i.test(name)) return null;
    return name;
  }
  if (key === 'url' && original.length > 4096) return null;
  return original;
}

// The existing detail editor owns authorization, the save gesture and the
// native journal. This view only reads locally and previews one field at a time.
export function createMetadataInspector({$, el, observe, ready, bind, equal, catalog}) {
  const panel = $('metadata-inspector'), toggle = $('metadata-toggle'), body = $('metadata-body');
  const fields = $('metadata-fields'), status = $('metadata-status'), preview = $('metadata-preview');
  const apply = $('metadata-apply'), cancel = $('metadata-cancel');
  let context = null, load = null, result = null, selected = null, lastView = '';

  function dismiss(focus = false) {
    if (!selected) return false;
    const {button} = selected;
    selected = null;
    preview.hidden = true;
    apply.removeAttribute('href');
    apply.onclick = null;
    $('metadata-comparison').replaceChildren();
    if (focus) button.focus();
    return true;
  }
  function collapse() {
    dismiss();
    load?.abort();
    load = null;
    result = null;
    lastView = '';
    toggle.setAttribute('aria-expanded', 'false');
    body.hidden = true;
    fields.replaceChildren();
    panel.dataset.status = 'closed';
    status.textContent = '';
  }
  function compare(label, value) {
    const row = el('div', 'metadata-comparison-row');
    row.append(el('small', 'muted', label), el('div', 'metadata-value', display(value) || 'Empty'));
    return row;
  }
  function choose(key, button) {
    if (!ready() || !fields.contains(button)) return;
    const observed = observe(key);
    if (observed.draft) return;
    const value = mapped(key, result.values[key], observed.value, catalog);
    if (value === null || equal(observed.value, value)) return;
    const choice = {button, key, observed, value};
    selected = choice;
    $('metadata-preview-title').textContent = key === 'tags' ? 'Add keywords to Tags?' : 'Use file value for ' + targets[key] + '?';
    $('metadata-comparison').replaceChildren(compare(observed.label, observed.value), compare('After saving', value));
    preview.hidden = false;
    bind(apply, key, value, observed.value);
    const save = apply.onclick;
    apply.onclick = event => {
      if (choice !== selected) { event.preventDefault(); return; }
      const current = observe(key);
      if (!ready() || current.draft || current.label !== observed.label ||
          !equal(current.value, observed.value) || !equal(mapped(key, result.values[key], current.value, catalog), value)) {
        event.preventDefault();
        dismiss();
        refresh();
        status.textContent = 'The edit changed. Review the current value again.';
        return;
      }
      save(event);
      lastView = '';
      // Keep the native action anchor connected until WebView consumes it.
      apply.setAttribute('aria-disabled', 'true');
    };
    cancel.focus();
    preview.scrollIntoView?.({block:'nearest'});
  }
  function refresh() {
    if (!result || body.hidden) return;
    const allowed = ready();
    const snapshot = Object.keys(targets).map(observe);
    const version = JSON.stringify([allowed, snapshot]);
    if (version === lastView) return;
    lastView = version;
    const changed = dismiss();
    fields.replaceChildren();
    const missing = [];
    for (const [key,label] of Object.entries(labels)) {
      const value = result.values[key];
      if (!readable(key, value)) {
        if (targets[key] || key === 'created' || key === 'creator') missing.push(label);
        continue;
      }
      const row = el('div', 'metadata-row');
      row.dataset.metadataField = key;
      const heading = el('div', 'metadata-heading'), source = result.sources?.[key];
      heading.append(el('strong', '', label), el('small', 'metadata-source',
        typeof source === 'string' && /^(?:EXIF|IPTC|XMP|File|Container|Video|Image|JPEG|PNG|GIF|WebP|MP4|WebM|MOV|3GP)$/i.test(source) ? source : 'File'));
      row.append(heading, el('div', 'metadata-value', format(key, value)));
      if (targets[key]) {
        const {value:current,label:origin,draft} = observe(key);
        row.append(compare(origin, current));
        const desired = allowed && !draft ? mapped(key, value, current, catalog) : null;
        if (draft) row.append(el('small','muted','Save or cancel your draft before using a file value.'));
        else if (allowed && desired === null) row.append(el('small','muted','This value cannot be applied directly.'));
        else if (allowed && !equal(current, desired)) {
          const button = el('button', 'quiet', 'Preview ' + targets[key]);
          button.type = 'button';
          button.dataset.metadataUse = key;
          button.onclick = () => choose(key, button);
          row.append(button);
        }
      }
      fields.append(row);
    }
    if (missing.length) fields.append(el('p', 'muted', 'Not available in file · ' + missing.join(', ')));
    if (changed) status.textContent = 'Review the current values before saving.';
  }
  function show(state) {
    panel.dataset.status = state;
    status.textContent = messages[state];
  }
  async function expand() {
    body.hidden = false;
    toggle.setAttribute('aria-expanded', 'true');
    if (!context?.local) return show('unavailable');
    const active = load = new AbortController();
    show('loading');
    try {
      const response = await fetch('/__eagle_mobile/embedded/' + encodeURIComponent(context.id),
        {signal:active.signal, cache:'no-store', redirect:'error'});
      if (!response.ok) throw Error();
      const data = await response.json();
      if (active !== load) return;
      if (!['ok','partial'].includes(data?.status)) {
        show(['malformed','unsupported'].includes(data?.status) ? data.status : 'unavailable');
        return;
      }
      if (!data.values || typeof data.values !== 'object' || Array.isArray(data.values)) return show('malformed');
      result = data;
      show(data.status);
      refresh();
    } catch { if (active === load) show('unavailable'); }
  }
  toggle.onclick = () => body.hidden ? expand() : collapse();
  cancel.onclick = () => dismiss(true);
  return {
    update(next) {
      if (context?.id !== next?.id || context?.scope !== next?.scope || context?.local !== next?.local) collapse();
      context = next;
      panel.hidden = !context;
      refresh();
    },
    refresh,
    back:() => dismiss(true)
  };
}
