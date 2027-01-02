// Runs in the active tab only after the user opens the action. Keep this function self-contained.
export function collectLinks(mode, items, description) {
  function encodeSelection(links, description='') {
    if (!links.length || links.length > 12 || links.some(item => item.source !== links[0].source)) {
      throw new Error('Invalid selection')
    }
    const clean = text => Array.from(text, part => part.length === 1 && /[\ud800-\udfff]/.test(part) ? '\ufffd' : part).join('')
    const fields = [['source', links[0].source]]
    if (description) fields.push(['description', description])
    for (const link of links) fields.push(['url', link.url], ['title', link.title])
    const query = fields.map(([k, v]) => k + '=' + encodeURIComponent(clean(v))).join('&')
    if (query.length > 31800) throw new Error('Selection too long')
    return 'wingshelf://capture?' + query
  }
  if (mode === 'encode') return encodeSelection(items,description)
  const links = new Map()
  function publicUrl(raw, allowManifest=false) {
    if (!raw || typeof raw !== 'string' || raw.length > 4096) return null
    try {
      const url = new URL(raw, document.baseURI)
      if (url.protocol !== 'https:' || url.username || url.password || url.port ||
        !/^[a-z0-9.-]+\.[a-z][a-z0-9-]*$/.test(url.hostname) ||
        /\.(?:localhost|local|internal|home|lan|arpa|onion|invalid)$/.test(url.hostname)) return null
      url.hash = ''
      if (url.href.length > 4096 || /%(0a|0d|00)/i.test(url.href) || (!allowManifest && /\.(m3u8?|mpd)$/i.test(url.pathname))) return null
      return url
    } catch { return null }
  }
  const page = publicUrl(location.href)
  if (!page) return null
  if (mode === 'pick' && items && page.href !== items) return 'Page changed'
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
  function decoded(query) {
    try { return decodeURIComponent(query) } catch { return '?range=' }
  }
  function add(raw, kind, title, node, linked = false, alternate = false, declared = node?.type) {
    const url = publicUrl(raw, kind === 'Video')
    const manifest = url && (/\.mpd$/i.test(url.pathname) ? 'DASH' : /\.m3u8$/i.test(url.pathname) ? 'HLS' : '')
    if (kind === 'Video') {
      const mime = (declared || '').split(';')[0].trim().toLowerCase()
      const supported = /^video\/(mp4|webm|quicktime|x-m4v|x-matroska)$/.test(mime)
      const stream = /mpegurl|dash\+xml|mp2t|iso\.segment/.test(mime)
      if (linked && !manifest && !supported && !stream && !(url && file(url))) return
      const matchesManifest = manifest === 'DASH' ? mime === 'application/dash+xml' : manifest === 'HLS' && /^(application|audio)\/(vnd\.apple\.|x-)?mpegurl$/.test(mime)
      if (/\.m3u$/i.test(url?.pathname || '') || (mime && mime !== 'application/octet-stream' && (manifest ? !matchesManifest : !supported))) {
        links.get(page.href).blockedVideo = true
        return
      }
      if (!url || /\.(m4s|ts|cmfv|cmfa|m4a|aac|mp3|html?)$/i.test(url.pathname) ||
          /[?&;](bytestart|byteend|range|segment)(=|[&;]|$)/i.test(decoded(url.search)) ||
          (node?.tagName === 'META' && !file(url))) {
        links.get(page.href).blockedVideo = true
        return
      }
    }
    if (!url) return
    const prior = links.get(url.href)
    // Firefox creates an IMG or VIDEO element for a file opened in its own tab.
    // Only promote the page when the document and the element agree.
    const direct = prior?.kind === 'Page'
    if (direct && !(kind === 'Video' && node?.tagName === 'VIDEO' &&
        /^video\/(mp4|webm|quicktime|x-m4v|x-matroska)$/i.test(document.contentType) ||
        kind === 'Image' && node?.tagName === 'IMG' &&
        /^image\/(jpeg|png|webp|gif|avif)$/i.test(document.contentType))) return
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
    if (prior?.picked || !direct && prior && ((!width || !height) && !node?.poster || prior.thumbnail && !prior.poster)) return
    let thumbnail = ''
    // Only reuse pixels already decoded in the tab. A failed draw/read may
    // taint a canvas, so the optional matching poster gets a fresh canvas.
    const image = kind === 'Image' && node?.complete
    const video = kind === 'Video' && node?.readyState >= 2 && !node.error
    const fallback = kind === 'Video' && posters.get(node?.poster)
    let poster = false
    for (const frame of [image || video ? node : null, fallback]) {
      if (!frame) continue
      const w = frame.naturalWidth || frame.videoWidth, h = frame.naturalHeight || frame.videoHeight
      if (!w || !h) continue
      try {
        const canvas = document.createElement('canvas')
        const scale = Math.min(1, 256 / Math.max(w, h))
        canvas.width = Math.max(1, Math.round(w * scale))
        canvas.height = Math.max(1, Math.round(h * scale))
        canvas.getContext('2d').drawImage(frame, 0, 0, canvas.width, canvas.height)
        const data = canvas.toDataURL('image/jpeg', 0.74)
        if (data && data.length <= 65536) {
          thumbnail = data
          poster = frame === fallback
          break
        }
      } catch { /* No extra request for inaccessible pixels. */ }
    }
    if (prior?.thumbnail && !thumbnail) return
    links.set(url.href, { ...prior, kind, ...(manifest ? {manifest} : {}), title: name, url: url.href, source, width, height, thumbnail, alternate, post:!!prior?.post, poster:!!(poster && thumbnail) })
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
      const raw = node.currentSrc || node.src || node.querySelector?.('source[src]')?.src
      if (media?.mediaKeys || media?.srcObject || (node.tagName === 'SOURCE' && /^(blob|data):/i.test(media?.currentSrc || media?.src || ''))) {
        summary.blockedVideo = true
        return
      }
      // Never associate a decoded frame with an alternate rendition.
      const active = media?.currentSrc || media?.src
      const alternate = !!active && active !== raw
      const declared = node.tagName === 'SOURCE' ? node.type :
        Array.from(media?.querySelectorAll?.('source[type]') || []).find(child=>child.src===raw)?.type
      add(raw, 'Video', media?.title, alternate ? null : media, false, alternate, declared)
    }
  }

  // Keep choices in the isolated world. Never expose URLs as page attributes.
  const key = '__wingShelfChoice107'
  const pending = globalThis[key]
  pending?.stop()
  if (mode === 'pick') {
    const layer = document.createElement('div')
    layer.style.cssText = 'all:initial;position:fixed;inset:0;z-index:2147483647;display:block'
    const shadow = layer.attachShadow({mode:'closed'})
    function element(parent, tag, css, text = '') {
      const el = document.createElement(tag)
      el.style.cssText = css
      el.textContent = text
      parent.append(el)
      return el
    }
    const plane = element(shadow,'div','position:absolute;inset:0;cursor:crosshair;touch-action:pan-x pan-y pinch-zoom')
    const bar = element(shadow,'section','position:absolute;z-index:1;bottom:max(8px,env(safe-area-inset-bottom));left:2%;width:96%;max-width:520px;max-height:48vh;overflow:auto;padding:10px;box-sizing:border-box;background:#101b30;color:white;border-radius:16px;box-shadow:0 2px 14px #0006;font:14px/1.35 system-ui')
    bar.setAttribute('aria-label','WingShelf media picker')
    const row = 'display:flex;align-items:center;gap:6px;flex-wrap:wrap'
    const top = element(bar,'div',row)
    const count = element(top,'strong','flex:1;font-size:16px')
    const style = 'font:600 14px system-ui;background:#243852;color:white;border:0;border-radius:10px;padding:0 10px;min-height:44px;cursor:pointer'
    const dock = element(top,'button',style+';min-width:44px','↑')
    dock.setAttribute('aria-label','Move controls to top')
    dock.onclick = ()=>{
      const atTop = dock.textContent === '↑'
      bar.style.top = atTop ? 'max(8px,env(safe-area-inset-top))' : 'auto'
      bar.style.bottom = atTop ? 'auto' : 'max(8px,env(safe-area-inset-bottom))'
      dock.textContent = atTop ? '↓' : '↑'
      dock.setAttribute('aria-label',atTop?'Move controls to bottom':'Move controls to top')
    }
    const undo = element(top,'button',style,'Undo')
    const cancel = element(top,'button',style,'Cancel')
    const message = element(bar,'div','margin:6px 2px;color:#d3e4fa;overflow-wrap:anywhere')
    message.setAttribute('role','status')
    const send = element(bar,'a','background:#80e1cd;color:#10263a;padding:13px 8px;border-radius:10px;text-align:center;font:bold 16px system-ui;text-decoration:none','Send to WingShelf')
    send.rel = 'noreferrer noopener'
    const backups = element(bar,'div',row+';margin-top:6px')
    const share = element(backups,'button',style+';flex:1')
    const copy = element(backups,'button',style+';flex:1','Copy links')
    const manual = element(bar,'textarea','width:100%;box-sizing:border-box')
    manual.readOnly = true
    manual.setAttribute('aria-label','Selected HTTPS links')
    bar.insertBefore(backups,send)
    bar.insertBefore(manual,send)
    share.style.background = '#80e1cd'
    share.style.color = '#10263a'
    share.style.flex = '1.7'
    send.style.background = '#243852'
    send.style.color = 'white'
    send.style.marginTop = '6px'
    const selected = new Map()
    const state = {page:location.href, stop}
    globalThis[key] = state
    let timer, watch, frame, target
    const cursor = marker('')
    function marker(label) {
      return element(shadow,'div','position:fixed;pointer-events:none;outline:4px solid #80e1cd;outline-offset:-4px;background:#14655528;color:white;font:bold 20px system-ui;text-shadow:0 1px 5px black;box-sizing:border-box;padding:6px;overflow:hidden',label)
    }
    function position(mark,node) {
      const rect = node?.isConnected && node.getBoundingClientRect()
      mark.hidden = !rect || !rect.width || !rect.height
      if (!mark.hidden) Object.assign(mark.style,{left:rect.left+'px',top:rect.top+'px',width:rect.width+'px',height:rect.height+'px'})
    }
    function refresh() {
      frame = 0
      let i = 0
      for (const [url,{mark,node}] of selected) {
        mark.textContent = String(++i)
        position(mark,address(node) === url ? node : null)
      }
      position(cursor,target)
    }
    function redraw() {
      target = null
      if (!frame) frame = requestAnimationFrame(refresh)
    }
    function stop() {
      clearTimeout(timer)
      clearInterval(watch)
      cancelAnimationFrame(frame)
      layer.remove()
      window.removeEventListener('keydown',keyboard,true)
      window.removeEventListener('pagehide',dispose)
      window.removeEventListener('scroll',redraw,true)
      window.removeEventListener('resize',redraw)
    }
    function dispose() {
      stop()
      selected.clear()
      if (globalThis[key] === state) delete globalThis[key]
    }
    function active() {
      if (location.href === state.page && layer.isConnected) return true
      dispose()
      return false
    }
    function address(node) {
      const raw = node.currentSrc || node.src || node.href || (!node.srcObject && node.querySelector?.('source[src]')?.src)
      return publicUrl(raw,true)?.href
    }
    function update(note) {
      const options = [...selected.values()].map(entry=>entry.item)
      state.choice = {options,blocked:!!summary.blockedVideo}
      count.textContent = options.length+' selected'
      undo.disabled = !options.length
      undo.style.opacity = undo.disabled ? '0.5' : '1'
      manual.hidden = true
      manual.value = ''
      backups.style.display = options.length ? 'flex' : 'none'
      share.textContent = options.length === 1 ? 'Share link' : 'Share selection'
      share.hidden = typeof navigator.share!=='function'
      send.style.display = 'none'
      send.removeAttribute('href')
      if (options.length) {
        try {
          send.href = encodeSelection(options)
          send.style.display = 'block'
        } catch { note = 'Links too long. Undo or deselect a few.' }
      }
      message.textContent = note || (options.length ? (share.hidden ? 'Try Send or copy the links for Web capture.' : 'Share to WingShelf. Check the link count before saving.') : 'Tap media to select or remove. Scroll for more.')
      refresh()
    }
    function remove(url) {
      selected.get(url).mark.remove()
      selected.delete(url)
      update()
    }
    function choose(node) {
      if (!active()) return
      if (!node) return update('Tap an image, video or direct video link.')
      const url = address(node)
      if (selected.has(url)) return remove(url)
      links.clear()
      links.set(page.href,summary)
      inspect(node)
      const item = links.get(url)
      if (!item || item === summary) return update(node.tagName === 'VIDEO' ?
        'Video detected, no direct file. Protected players and blobs cannot be imported. Share a permitted saved file instead.' : 'No supported public link here.')
      if (selected.size >= 12) return update('12 selected. Send these first or remove one.')
      selected.set(url,{item,node,mark:marker('')})
      update(item.manifest ? item.manifest+' manifest selected. Review in WingShelf.' : item.kind === 'Video' ? 'Video link selected. Check for a complete file in the app.' : '')
    }
    function keyboard(e) {
      if (!e.isTrusted || !active()) return
      if (e.key === 'Tab') { target=null; refresh() }
      if (e.key === 'Escape') return dispose()
      if (e.target === layer && shadow.activeElement === manual) return
      if (e.key === 'Enter' && target) {
        e.preventDefault()
        choose(target)
        target = null
        return refresh()
      }
      if (!['ArrowRight','ArrowLeft'].includes(e.key)) return
      e.preventDefault()
      const nodes = [...document.querySelectorAll('img,video')].slice(0,3000).filter(n=>{
        const b=n.getBoundingClientRect()
        return b.width && b.height && b.right>0 && b.left<innerWidth && b.bottom>0 && b.top<innerHeight && (b.bottom>bar.getBoundingClientRect().bottom || b.top<bar.getBoundingClientRect().top)
      })
      if (!nodes.length) return
      const i = nodes.indexOf(target)
      target = nodes[(i<0 ? (e.key==='ArrowRight'?0:nodes.length-1) : i+(e.key==='ArrowRight'?1:-1)+nodes.length)%nodes.length]
      message.textContent = 'Enter to toggle '+(target.alt || target.title || target.tagName).slice(0,80)
      refresh()
    }
    plane.onclick = e=>{
      e.preventDefault()
      e.stopPropagation()
      if (!e.isTrusted) return
      target = null
      const stack = document.elementsFromPoint(e.clientX,e.clientY)
      choose(stack.find(n=>n.matches('img,video')) || stack.find(n=>n.matches('a[href]')))
    }
    undo.onclick = ()=>{if (selected.size) remove([...selected.keys()].pop())}
    cancel.onclick = dispose
    send.onclick = e=>{
      if (!e.isTrusted || !active()) return e.preventDefault()
      message.textContent = 'Choose WingShelf and verify the count. Still here? Try sharing or copying.'
    }
    function lines() { return [...selected.keys()].join('\n') }
    let sharing = false
    share.onclick = async e=>{
      if (!e.isTrusted || !active() || !selected.size) return
      if (sharing) return
      const text = lines()
      if (text.length > 16384) return update('Too long for Android sharing. Select fewer links.')
      sharing = true
      share.disabled = true
      message.textContent = 'Choose WingShelf. Only links are shared.'
      try {
        await navigator.share(selected.size===1 ? {url:text} : {text})
        if (text === lines()) message.textContent = 'Check the count in WingShelf. Load preview, then Save. Import unconfirmed.'
      } catch (err) {
        if (text === lines()) message.textContent = err.name === 'AbortError' ?
          'Share canceled. Selection kept.' : 'Cannot share here. Copy links or share a saved file from Downloads.'
      } finally { sharing = false; share.disabled = false }
    }
    copy.onclick = async e=>{
      if (!e.isTrusted || !active() || !selected.size) return
      const text = lines()
      if (text.length > 16384) return update('Too long to paste. Select fewer links.')
      try {
        await navigator.clipboard.writeText(text)
        message.textContent = 'Copied. Web capture → Paste a list of links.'
      } catch {
        manual.hidden = false
        manual.value = text
        manual.focus()
        manual.select()
        message.textContent = 'Copy these links manually.'
      }
    }
    window.addEventListener('keydown',keyboard,true)
    window.addEventListener('pagehide',dispose)
    window.addEventListener('scroll',redraw,true)
    window.addEventListener('resize',redraw)
    document.documentElement.append(layer)
    update()
    watch = setInterval(active,500)
    timer = setTimeout(dispose,180000)
    cancel.focus({preventScroll:true})
    return true
  }
  // Resolve only public metadata for this page. Never fetch post APIs or inspect player traffic.
  function postLinks() {
    const instagram = /^(?:www\.|m\.)?instagram\.com$/.test(page.hostname)
    const code = instagram && /^\/(?:p|reel|tv)\/([\w-]+)\/?$/.exec(page.pathname)?.[1]
    if (instagram && !code) return
    let budget = 1048576, visits = 3000, remaining = 20
    function offer(raw,kind) {
      if (!remaining || typeof raw !== 'string' || !/^https:\/\//i.test(raw)) return false
      const url = publicUrl(raw)
      if (!url || url.href === page.href) return false
      add(raw,kind,document.title,null)
      const entry = links.get(url.href)
      if (!entry || entry.kind!==kind) return false
      if (!entry.post) { entry.post=true; remaining-- }
      return true
    }
    function slide(item) {
      if (!item || item.is_private || item.user?.is_private || item.owner?.is_private || item.is_drm_protected) return
      if (item.video_url || Array.isArray(item.video_versions) || item.is_video || item.media_type===2) {
        if (offer(item.video_url,'Video')) return
        for (const v of (Array.isArray(item.video_versions)?item.video_versions:[]).slice(0,8))
          if (offer(v?.url,'Video')) return
        summary.blockedVideo = true
      } else offer(item.display_url || item.image_versions2?.candidates?.[0]?.url,'Image')
    }
    function visit(obj,depth,structured) {
      if (!obj || typeof obj!=='object' || depth>12 || --visits<0 || !remaining ||
          obj.is_private || obj.owner?.is_private || obj.user?.is_private || obj.is_drm_protected) return
      if (structured) {
        const identity = publicUrl(obj.url || obj['@id'])
        if (identity?.href===page.href &&
            ['VideoObject','ImageObject'].includes(obj['@type'])) {
          offer(obj.contentUrl,obj['@type']==='VideoObject'?'Video':'Image')
        }
      } else if (code && (obj.code===code || obj.shortcode===code) &&
                 (obj.user?.is_private===false || obj.owner?.is_private===false)) {
        const slides = obj.carousel_media || obj.edge_sidecar_to_children?.edges
        if (Array.isArray(slides)) {
          for (const child of slides.slice(0,20)) slide(child?.node || child)
        } else slide(obj)
        return
      }
      for (const key of Object.keys(obj).slice(0,100)) {
        if (visits<=0 || !remaining) break
        visit(obj[key],depth+1,structured)
      }
    }
    const scripts = document.querySelectorAll(code ? 'script[type="application/ld+json"],script[type="application/json"]' : 'script[type="application/ld+json"]')
    for (let i=0;i<Math.min(scripts.length,24) && visits>0 && remaining;i++) {
      const script=scripts[i]
      if (script.src || !['application/json','application/ld+json'].includes(script.type)) continue
      const text=script.textContent || ''
      if (!text || text.length>budget || text.length>524288) continue
      budget-=text.length
      if (script.type==='application/json' && (!code || !text.includes(code))) continue
      try { visit(JSON.parse(text),0,script.type==='application/ld+json') } catch { /* malformed metadata */ }
    }
  }
  postLinks()
  // A single visible player on a watch page can lead the grid. Never
  // manufacture an address from a poster, ID, URL pattern or hidden player.
  if (/^(?:www\.)?redgifs\.com$/.test(page.hostname) && /^\/watch\/[\w-]+\/?$/.test(page.pathname)) {
    const players=document.querySelectorAll('.Player-Video > video')
    if (players.length===1) {
      const video=players[0], rect=video.getBoundingClientRect()
      if (rect.width && rect.height && rect.bottom>0 && rect.top<innerHeight && rect.left<innerWidth && rect.right>0) {
        inspect(video)
        const candidate=links.get(publicUrl(video.currentSrc || video.src)?.href)
        if (candidate?.kind==='Video') candidate.post=true
      }
    }
  }
  if (pending) {
    delete globalThis[key]
    if (pending.page === location.href && pending.choice) {
      for (const item of pending.choice.options) links.set(item.url,{...item,post:!!links.get(item.url)?.post,picked:true})
      summary.blockedVideo = pending.choice.blocked
      summary.missed = !pending.choice.options.length && !!pending.choice.blocked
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
  if (incoming === null) throw new Error('Unsupported page')
  if (!incoming?.length) throw new Error('Scan unavailable')
  if (previous.length && (previous[0].url !== incoming[0].url || previous[0].kind !== incoming[0].kind)) {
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
    if (links.size < 81 || prior) {
      const keep = prior?.thumbnail && (!item.thumbnail || (item.poster && !prior.poster))
      links.set(item.url, keep ? {...item,thumbnail:prior.thumbnail,poster:prior.poster} : item)
    }
  }
  return [...links.values()]
}

export const maxSelection = 12

// Keep the single-link contract. Repeated URL/title pairs preserve review order.
export function captureLink(items,description='') {
  return collectLinks('encode',items,description)
}

export function batchIntent(items,description='') {
  return captureLink(items,description).replace(/^wingshelf:/,'intent:') + '#Intent;scheme=wingshelf;package=de.eaglemobile.viewer;end'
}

export function intentFor(link) {
  return batchIntent([link])
}
