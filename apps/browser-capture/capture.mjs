// Runs in the active tab only after the user opens the action. Keep this function self-contained.
export function collectLinks(mode) {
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
  function file(url) {
    return /\.(mp4|m4v|mov|webm|mkv)$/i.test(url.pathname)
  }
  const posters = new Map()
  const images = document.images
  for (let i = 0; i < Math.min(images?.length || 0, 1000); i++) {
    const img = images[i]
    if (img.complete && img.naturalWidth) posters.set(img.currentSrc || img.src, img)
  }
  function add(raw, kind, title, node, linked = false, alternate = false) {
    const url = publicUrl(raw)
    if (kind === 'Video') {
      if (linked && (!url || !file(url))) return
      if (!url || /\.(m4s|ts|cmfv|cmfa|m4a|aac|mp3|html?)$/i.test(url.pathname) ||
          /[?&](bytestart|byteend|range|segment)=/i.test(url.search) ||
          (node?.tagName === 'META' && !file(url))) {
        links.get(page.href).blockedVideo = true
        return
      }
    }
    if (!url) return
    const prior = links.get(url.href)
    if (prior?.kind === 'Page') return
    if (!prior && links.size >= 81) {
      if (kind !== 'Video') return
      const entries = [...links.values()]
      if (entries.filter(item => item.kind === 'Video').length >= 12) return
      const last = entries.reverse().find(item => item.kind === 'Image' && !item.picked)
      if (!last) return
      links.delete(last.url)
    }
    const name = Array.from((title || document.title || page.hostname).trim()).slice(0, 180).join('')
    const width = node?.naturalWidth || node?.videoWidth || 0
    const height = node?.naturalHeight || node?.videoHeight || 0
    if (prior?.picked || prior && (!width || !height || prior.thumbnail)) return
    let thumbnail = ''
    const poster = kind === 'Video' && !(node?.readyState >= 2) && posters.get(node?.poster)
    const frame = poster || node
    const w = poster?.naturalWidth || width, h = poster?.naturalHeight || height
    // Draw only a decoded image already present in this document. Tainted canvases stay private.
    if (poster || (width && height && ((kind === 'Image' && node?.complete) || (kind === 'Video' && node?.readyState >= 2)))) {
      try {
        const canvas = document.createElement('canvas')
        const scale = Math.min(1, 256 / Math.max(w, h))
        canvas.width = Math.max(1, Math.round(w * scale))
        canvas.height = Math.max(1, Math.round(h * scale))
        canvas.getContext('2d').drawImage(frame, 0, 0, canvas.width, canvas.height)
        const data = canvas.toDataURL('image/jpeg', 0.74)
        if (data.length <= 65536) thumbnail = data
      } catch { /* Cross-origin or unavailable canvas. */ }
    }
    links.set(url.href, { kind, title: name, url: url.href, source, width, height, thumbnail, alternate, poster:!!(poster && thumbnail) })
  }
  add(page.href, 'Page')
  const meta = document.querySelector?.('meta[property="og:description"], meta[name="description"]')
  links.get(page.href).description = (meta?.content || '').trim().slice(0, 500)
  const summary = links.get(page.href)
  function inspect(node) {
    if (node.tagName === 'IMG') add(node.currentSrc || node.src, 'Image', node.alt, node)
    else if (node.tagName === 'A') add(node.href, 'Video', node.title, node, true)
    else if (node.tagName === 'META') {
      const prop = node.getAttribute?.('property') || node.getAttribute?.('name') || ''
      add(node.content, /video|player:stream/.test(prop) ? 'Video' : 'Image', '', node)
    } else {
      const media = node.tagName === 'SOURCE' ? node.parentElement : node
      const raw = node.currentSrc || node.src
      if (media?.mediaKeys || media?.srcObject) {
        summary.blockedVideo = true
        return
      }
      // Never associate a decoded frame with an alternate rendition.
      const active = media?.currentSrc || media?.src
      const alternate = !!active && active !== raw
      add(raw, 'Video', media?.title, alternate ? null : media, false, alternate)
    }
  }

  // executeScript's isolated world survives popup closure in a live document.
  // No DOM attributes, page messages, extension storage or network requests.
  const key = '__wingShelfChoice106'
  const pending = globalThis[key]
  pending?.stop()
  if (mode === 'pick') {
    const layer = document.createElement('div')
    layer.style.cssText = 'position:fixed;inset:0;z-index:2147483647;cursor:crosshair;touch-action:pan-y;display:block'
    const shadow = layer.attachShadow({mode:'closed'})
    const bar = document.createElement('div')
    bar.style.cssText = 'position:absolute;bottom:12px;left:3%;width:94%;padding:12px;box-sizing:border-box;background:#101b30;color:white;border-radius:14px;font:16px/1.4 system-ui'
    const message = document.createElement('span')
    message.textContent = 'Tap an image or video, then reopen WingShelf.'
    const cancel = document.createElement('button')
    cancel.textContent = 'Cancel'
    cancel.style.cssText = 'float:right;min-height:46px;padding:0 16px;margin-left:8px'
    const mark = document.createElement('div')
    mark.style.cssText = 'position:fixed;outline:4px solid #88d4ff;pointer-events:none'
    bar.append(cancel,message)
    shadow.append(mark,bar)
    const state = {page:location.href, stop}
    globalThis[key] = state
    let timer
    function stop() {
      clearTimeout(timer)
      layer.remove()
      window.removeEventListener('keydown',escape,true)
      window.removeEventListener('pagehide',dispose)
    }
    function dispose() {
      stop()
      if (globalThis[key] === state) delete globalThis[key]
    }
    function escape(e) { if (e.key === 'Escape') dispose() }
    function under(e) {
      return document.elementsFromPoint(e.clientX,e.clientY).find(n => n.matches('img,video'))
    }
    function highlight(node) {
      if (!node) { mark.hidden = true; return }
      const box = node.getBoundingClientRect()
      mark.hidden = false
      Object.assign(mark.style,{left:box.left+'px',top:box.top+'px',width:box.width+'px',height:box.height+'px'})
    }
    cancel.onclick = dispose
    layer.onpointermove = e => highlight(under(e))
    layer.onclick = e => {
      e.preventDefault()
      e.stopPropagation()
      if (!e.isTrusted || e.target !== layer || state.choice) return
      if (location.href !== state.page) return dispose()
      const node = under(e)
      if (!node) { message.textContent = 'No image or video here. Tap another spot.'; return }
      highlight(node)
      inspect(node)
      // A source child may be an unrelated fallback. Never infer a picked
      // URL from an inactive rendition, especially on blob-backed players.
      const options = [...links.values()].slice(1)
      state.choice = {options,blocked:!!summary.blockedVideo}
      message.textContent = options.length ? 'Picked. Reopen WingShelf to review.' : 'No direct file. Reopen WingShelf for options.'
      clearTimeout(timer)
      timer = setTimeout(dispose,60000)
      setTimeout(()=>layer.remove(),1300)
    }
    window.addEventListener('keydown',escape,true)
    window.addEventListener('pagehide',dispose)
    timer = setTimeout(dispose,60000)
    document.documentElement.append(layer)
    cancel.focus({preventScroll:true})
    return true
  }
  if (pending) {
    delete globalThis[key]
    if (pending.page === location.href && pending.choice) {
      for (const item of pending.choice.options) links.set(item.url,{...item,picked:true})
      summary.blockedVideo = pending.choice.blocked
      summary.missed = !pending.choice.options.length
    }
  }
  // Reserve space for video on pages containing hundreds of image tiles.
  const candidates = document.querySelectorAll('img, video, video source, meta[property="og:image"], meta[property^="og:video"]:not([property="og:video:width"]):not([property="og:video:height"]):not([property="og:video:type"]), meta[name="twitter:player:stream"], a[href]')
  for (let i=0;i<Math.min(3000,candidates.length);i++) inspect(candidates[i])
  return [...links.values()]
}

export function matches(item, kind, minimum) {
  return (!kind || item.kind === kind) && Math.max(item.width, item.height) >= minimum
}

export function merge(previous, incoming, selected = new Set()) {
  if (!incoming?.length || (previous.length && previous[0].url !== incoming[0].url)) {
    throw new Error('Page changed')
  }
  const links = new Map(previous.map(item => [item.url, item]))
  for (const item of incoming) {
    const prior = links.get(item.url)
    if (prior?.picked) continue
    if (prior?.width && (!item.width || !item.height)) continue
    if (links.size === 81 && !prior && item.kind === 'Video') {
      const entries = [...links.values()]
      const last = entries.reverse().find(row => row.kind === 'Image' && !row.picked && !selected.has(row.url))
      if (last && entries.filter(row => row.kind === 'Video').length < 12) links.delete(last.url)
    }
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
