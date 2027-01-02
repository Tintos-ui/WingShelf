import { collectLinks, captureLink, matches, merge, maxSelection } from './capture.mjs'

const api = globalThis.browser || globalThis.chrome
const get = id => document.getElementById(id)
const status = get('status'), choices = get('choices')
const selected = new Set()
let links = [], tabId, page = 0
const pageSize = 12

function visible() {
  return [...links.slice(1),...links.slice(0,1)].filter(item => matches(item, get('kind').value, Number(get('minimum').value)))
}

function current() {
  return visible().slice(page * pageSize, (page + 1) * pageSize)
}

function selection() {
  return links.filter(item => selected.has(item.url))
}

function update() {
  const items = selection()
  const post = visible().filter(item=>item.post)
  get('post').hidden = !post.length
  get('post').textContent = 'Select post links ('+post.length+')'
  get('post').disabled = post.every(item=>selected.has(item.url)) || new Set([...selected,...post.map(item=>item.url)]).size>maxSelection
  if (post.length>maxSelection) get('post').textContent = 'Use smaller groups (12 max)'
  get('count').textContent = items.length + ' of ' + maxSelection + ' selected across filters'
  get('selection').hidden = !items.length
  get('clear').disabled = !items.length
  get('select').disabled = items.length >= maxSelection || !current().some(item => !selected.has(item.url))
  for (const input of choices.querySelectorAll('input')) {
    input.checked = selected.has(input.value)
    input.disabled = !input.checked && items.length >= maxSelection
  }
  get('url').value = items.map(item => item.url).join('\n')
  get('open').hidden = true
  get('alternative').hidden = true
  get('open').removeAttribute('href')
  get('share').textContent = items.length > 1 ? 'Share selection…' : 'Share link…'
  get('share').hidden = !items.length || typeof navigator.share !== 'function'
  get('delivery').textContent = get('share').hidden ?
    'Copy these links into Web capture or try direct opening.' :
    'Choose WingShelf, check the count and load each preview. Save in the app to finish.'
  if (!items.length) return
  try {
    get('open').href = captureLink(items, get('include').checked ? links[0].description : '')
    get('open').hidden = false
    get('alternative').hidden = false
  } catch {
    get('count').textContent += ' · Links too long. Select fewer items.'
  }
}

function preview(item) {
  if (item.thumbnail) {
    const img = document.createElement('img')
    img.alt = ''
    img.src = item.thumbnail
    return img
  }
  const fallback = document.createElement('span')
  fallback.className = 'fallback'
  fallback.textContent = item.kind === 'Page' ? 'Page link' : item.kind === 'Video' ? 'Video · No frame' : 'No preview'
  return fallback
}

function render() {
  choices.replaceChildren()
  choices.scrollTop = 0
  const pages = Math.ceil(visible().length / pageSize)
  page = Math.max(0,Math.min(page,pages - 1))
  get('paging').hidden = pages < 2
  get('page').textContent = (page + 1) + ' / ' + pages
  get('prev').disabled = !page
  get('next').disabled = page + 1 >= pages
  for (const item of current()) {
    const card = document.createElement('article')
    const label = document.createElement('label')
    const input = document.createElement('input')
    input.type = 'checkbox'
    input.value = item.url
    const address = new URL(item.url)
    const name = item.title || address.hostname
    const number = links.indexOf(item)
    const size = item.width ? item.width + ' × ' + item.height : address.hostname
    const caption = (item.picked ? 'Picked · ' : item.post ? 'Post · ' : item.alternate ? 'Alt · ' : item.poster ? 'Poster · ' : '') + (item.manifest ? item.manifest+' manifest' : item.kind) + ' ' + number
    input.setAttribute('aria-label', 'Select ' + caption + ' ' + name)
    input.onchange = () => {
      if (input.checked) selected.add(item.url)
      else selected.delete(item.url)
      update()
    }
    const badge = document.createElement('strong')
    badge.textContent = caption
    label.append(preview(item),input,badge)
    const details = document.createElement('button')
    details.textContent = 'View · ' + size
    details.setAttribute('aria-label', 'Preview ' + caption + ' ' + size)
    details.onclick = () => {
      get('large').replaceChildren(preview(item))
      get('detail-name').textContent = name
      get('address').textContent = (item.manifest ? item.manifest+' manifest · Review public VOD in WingShelf\n' : item.kind === 'Video' ? 'File candidate · Check in WingShelf\n' : '') + caption + (item.alternate ? ' (alternate source, not playing)' : '') + ' · ' + size + '\n' + item.url
      get('toggle').textContent = input.checked ? 'Deselect' : 'Select'
      get('toggle').disabled = input.disabled
      get('toggle').onclick = () => { input.click(); get('details').close() }
      get('details').showModal()
    }
    card.append(label,details)
    choices.append(card)
  }
  if (!choices.childElementCount) choices.textContent = 'No matching links. Try Any size for unknown dimensions.'
  update()
}

get('close').onclick = () => get('details').close()
get('prev').onclick = () => { page--; render() }
get('next').onclick = () => { page++; render() }
function suspendReview() {
  get('review').hidden = true
  get('open').hidden = get('share').hidden = true
  get('open').removeAttribute('href')
}

function scanFailed(reason) {
  links = []
  selected.clear()
  tabId = undefined
  page = 0
  get('choices').replaceChildren()
  get('url').value = ''
  get('include').checked = false
  get('source').textContent = get('description').textContent = ''
  get('review').hidden = get('pick').disabled = get('collect').disabled = true
  get('open').removeAttribute('href')
  status.textContent = reason === 'Page changed' ? 'Page changed. Scan again to start a new list.' :
    reason === 'Unsupported page' ? 'Open a public HTTPS page. Local addresses, credentials, custom ports and playlist tabs are unsupported. You can share a saved file from Android.' :
    'Could not scan this tab. Retry with Scan again or reopen on a public HTTPS page.'
}

get('pick').onclick = async () => {
  suspendReview()
  try {
    const [tab] = await api.tabs.query({currentWindow:true,active:true})
    if (tab?.id !== tabId) return scanFailed('Page changed')
    const [reply] = await api.scripting.executeScript({target:{tabId},func:collectLinks,args:['pick', links[0].url]})
    if (reply.result === 'Page changed') return scanFailed('Page changed')
    if (reply.result === null) return scanFailed('Unsupported page')
    if (reply.result !== true) throw Error()
    status.textContent = 'Tap media and share directly on the page.'
    window.close()
  } catch {
    status.textContent = 'Picker unavailable here. Scan again to use the grid or share a public link.'
  }
}

async function scan(scroll) {
  const first = !links.length
  suspendReview()
  get('pick').disabled = get('collect').disabled = get('scan').disabled = true
  status.textContent = scroll ? 'Waiting for the next screen…' : 'Reading the active page…'
  try {
    const [tab] = await api.tabs.query({currentWindow: true, active: true})
    if (tabId !== undefined && tab.id !== tabId) throw new Error('Page changed')
    if (tab.url && !tab.url.startsWith('https:')) throw new Error('Unsupported page')
    tabId = tab.id
    const target = {tabId}
    if (scroll) {
      await api.scripting.executeScript({target, func: () => window.scrollBy(0, Math.round(window.innerHeight * 0.85))})
      await new Promise(resolve => setTimeout(resolve, 700))
    }
    const [{ result }] = await api.scripting.executeScript({target, func: collectLinks})
    links = merge(links, result, selected)
    const videos = links.filter(item => item.kind === 'Video')
    const picked = links.filter(item => item.picked)
    get('video').hidden = !videos.length && !links[0].blockedVideo && !links[0].missed
    get('video').textContent = [
      videos.length ? videos.length + (videos.length===1?' video link.':' video links.') + ' Review each link in WingShelf. For missing frames, play and scan again.' : '',
      links[0].blockedVideo || links[0].missed ? 'Embedded or unavailable media detected. Protected players and blobs cannot be imported. Share a permitted page link or a saved file instead.' : ''
    ].filter(Boolean).join(' ')
    if (scroll) page = Math.floor((visible().length - 1) / pageSize)
    if (picked.length && first) {
      for (const item of picked) selected.add(item.url)
      get('hint').textContent = 'Picked on page. Check the highlighted source before sending.'
    }
    const count = links.filter(item => item.kind !== 'Page').length
    status.textContent = count + (count === 1 ? ' media link' : ' media links') + (links.length === 81 ? ' · Limit reached' : ' · Closing clears this list')
    get('source').textContent = 'Source page · ' + links[0].source
    if (get('description').textContent !== links[0].description) get('include').checked = false
    get('description').textContent = links[0].description
    get('metadata').hidden = !links[0].description
    get('review').hidden = false
    render()
  } catch (error) {
    scanFailed(error?.message)
  } finally {
    get('scan').disabled = false
    get('pick').disabled = !links.length
    get('collect').disabled = !links.length || links.length >= 81
  }
}

get('scan').onclick = () => scan(false)
get('collect').onclick = () => scan(true)
get('kind').onchange = get('minimum').onchange = () => { page = 0; render() }
get('include').onchange = update
get('select').onclick = () => {
  for (const item of current()) {
    if (selected.size >= maxSelection) break
    selected.add(item.url)
  }
  update()
}
get('post').onclick = () => {
  const next = new Set([...selected,...visible().filter(item=>item.post).map(item=>item.url)])
  if (next.size>maxSelection) return
  for (const url of next) selected.add(url)
  update()
}
get('clear').onclick = () => { selected.clear(); update() }
const delivery = get('delivery')
get('copy').onclick = async () => {
  const text = get('url').value
  if (!text || text.length > 16384) { delivery.textContent = 'Choose fewer links to paste.'; return }
  try {
    await navigator.clipboard.writeText(text)
    if (text === get('url').value) delivery.textContent = 'Copied. In Web capture, choose Paste a list of links.'
  } catch {
    get('url').focus()
    get('url').select()
    delivery.textContent = 'Copy the selected addresses manually.'
  }
}
get('share').onclick = async () => {
  const text = get('url').value
  const button = get('share')
  if (button.disabled) return
  if (!text || text.length > 16384) { delivery.textContent = 'Choose fewer links for Android sharing.'; return }
  button.disabled = true
  delivery.textContent = 'Choose WingShelf. Only links are shared.'
  try {
    await navigator.share(selected.size === 1 ? {url:text} : {text})
    if (text === get('url').value) delivery.textContent = 'Import unconfirmed. Check the count in WingShelf, load previews and save.'
  } catch (e) {
    if (text === get('url').value) delivery.textContent = e.name === 'AbortError' ?
      'Share canceled. Your selection is unchanged.' : 'Sharing unavailable. Copy links or share a saved file from Downloads.'
  } finally { button.disabled = false }
}
scan(false)
