// Runs in the active tab only after the user opens the action. Keep this function self-contained.
export function collectLinks() {
  const links = new Map()
  function publicUrl(raw) {
    if (!raw || typeof raw !== 'string' || raw.length > 4096) return null
    try {
      const url = new URL(raw, document.baseURI)
      if (url.protocol !== 'https:' || url.username || url.password || url.port ||
        !/^[a-z0-9.-]+\.[a-z][a-z0-9-]*$/.test(url.hostname) ||
        /\.(?:localhost|local|internal|home|lan|arpa|onion|invalid)$/.test(url.hostname)) return null
      url.hash = ''
      if (url.href.length > 4096 || /%(0a|0d|00)/i.test(url.href) || /\.(m3u8?|mpd)$/i.test(url.pathname)) return null
      return url
    } catch { return null }
  }
  const page = publicUrl(location.href)
  if (!page) return null
  const source = page.origin + page.pathname
  function add(raw, kind, title, node) {
    const url = publicUrl(raw)
    if (!url) return
    const prior = links.get(url.href)
    if (prior?.kind === 'Page' || (!prior && links.size >= 81)) return
    const name = Array.from((title || document.title || page.hostname).trim()).slice(0, 180).join('')
    const width = node?.naturalWidth || node?.videoWidth || 0
    const height = node?.naturalHeight || node?.videoHeight || 0
    if (prior && (!width || !height || prior.thumbnail)) return
    let thumbnail = ''
    // Draw only a decoded image already present in this document. Tainted canvases stay private.
    if (kind === 'Image' && node?.complete && width && height) {
      try {
        const canvas = document.createElement('canvas')
        const scale = Math.min(1, 88 / Math.max(width, height))
        canvas.width = Math.max(1, Math.round(width * scale))
        canvas.height = Math.max(1, Math.round(height * scale))
        canvas.getContext('2d').drawImage(node, 0, 0, canvas.width, canvas.height)
        thumbnail = canvas.toDataURL('image/jpeg', 0.65)
      } catch { /* Cross-origin or unavailable canvas. */ }
    }
    links.set(url.href, { kind, title: name, url: url.href, source, width, height, thumbnail })
  }
  add(page.href, 'Page')
  const meta = document.querySelector?.('meta[property="og:description"], meta[name="description"]')
  links.get(page.href).description = (meta?.content || '').trim().slice(0, 500)
  const candidates = document.querySelectorAll('img, video, video source, meta[property="og:image"], meta[property="og:video"]')
  for (let i = 0; i < Math.min(candidates.length, 1000); i++) {
    const node = candidates[i]
    if (node.tagName === 'IMG') add(node.currentSrc || node.src, 'Image', node.alt, node)
    else if (node.tagName === 'META') add(node.content, node.getAttribute?.('property') === 'og:video' ? 'Video' : 'Image')
    else add(node.currentSrc || node.src, 'Video', node.title, node)
  }
  return [...links.values()]
}

export function matches(item, kind, minimum) {
  return (!kind || item.kind === kind) && Math.max(item.width, item.height) >= minimum
}

export function merge(previous, incoming) {
  if (!incoming?.length || (previous.length && previous[0].url !== incoming[0].url)) {
    throw new Error('Page changed')
  }
  const links = new Map(previous.map(item => [item.url, item]))
  for (const item of incoming) {
    const prior = links.get(item.url)
    if (prior?.width && (!item.width || !item.height)) continue
    if (links.size < 81 || prior) links.set(item.url, {...item, thumbnail:item.thumbnail || prior?.thumbnail || ''})
  }
  return [...links.values()]
}

export const maxSelection = 12

// Keep the single-link contract. Repeated URL/title pairs preserve review order.
export function batchIntent(links, description = '') {
  if (!links.length || links.length > maxSelection || links.some(item => item.source !== links[0].source)) {
    throw new Error('Invalid selection')
  }
  const clean = text => Array.from(text, part => part.length === 1 && /[\ud800-\udfff]/.test(part) ? '\ufffd' : part).join('')
  const fields = [['source', links[0].source]]
  if (description) fields.push(['description', description])
  for (const link of links) fields.push(['url', link.url], ['title', link.title])
  const query = fields.map(([k, v]) => k + '=' + encodeURIComponent(clean(v))).join('&')
  if (query.length > 31800) throw new Error('Selection too long')
  return 'intent://capture?' + query + '#Intent;scheme=wingshelf;package=de.eaglemobile.viewer;end'
}

export function intentFor(link) {
  return batchIntent([link])
}
