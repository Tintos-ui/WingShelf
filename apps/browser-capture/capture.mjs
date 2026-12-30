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
      if (url.href.length > 4096) return null
      return url
    } catch { return null }
  }
  const page = publicUrl(location.href)
  if (!page) return null
  const source = page.origin + page.pathname
  function add(raw, kind, title) {
    const url = publicUrl(raw)
    if (!url || links.has(url.href)) return
    const name = Array.from((title || document.title || page.hostname).trim()).slice(0, 180).join('')
    links.set(url.href, { kind, title: name, url: url.href, source })
  }
  add(page.href, 'Page')
  const candidates = document.querySelectorAll('img, video, video source, meta[property="og:image"], meta[property="og:video"]')
  for (let i = 0; i < Math.min(candidates.length, 1000) && links.size < 81; i++) {
    const node = candidates[i]
    if (node.tagName === 'IMG') add(node.currentSrc || node.src, 'Image', node.alt)
    else if (node.tagName === 'META') add(node.content, 'Page preview')
    else add(node.currentSrc || node.src, 'Video', node.title)
  }
  return [...links.values()]
}

// Target the installed Android package. All metadata stays inside the URL-encoded query.
export function intentFor({url, source, title}) {
  const clean = text => Array.from(text, part => part.length === 1 && /[\ud800-\udfff]/.test(part) ? '\ufffd' : part).join('')
  const query = [ ['url', url], ['source', source], ['title', title] ]
    .map(([k, v]) => k + '=' + encodeURIComponent(clean(v))).join('&')
  return 'intent://capture?' + query + '#Intent;scheme=wingshelf;package=de.eaglemobile.viewer;end'
}
