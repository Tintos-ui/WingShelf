import { collectLinks, batchIntent, matches, merge, maxSelection } from './capture.mjs'

const api = globalThis.browser || globalThis.chrome
const get = id => document.getElementById(id)
const status = get('status'), choices = get('choices')
const selected = new Set()
let links = [], tabId

function visible() {
  return links.filter(item => matches(item, get('kind').value, Number(get('minimum').value)))
}

function selection() {
  return links.filter(item => selected.has(item.url))
}

function update() {
  const items = selection()
  get('count').textContent = items.length + ' of ' + maxSelection + ' selected across filters'
  get('selection').hidden = !items.length
  get('clear').disabled = !items.length
  get('select').disabled = items.length >= maxSelection || !visible().some(item => !selected.has(item.url))
  for (const input of choices.querySelectorAll('input')) {
    input.checked = selected.has(input.value)
    input.disabled = !input.checked && items.length >= maxSelection
  }
  get('url').value = items.map(item => item.title + '\n' + item.url).join('\n\n')
  get('open').hidden = true
  get('open').removeAttribute('href')
  get('share').hidden = items.length !== 1 || typeof navigator.share !== 'function'
  if (!items.length) return
  try {
    get('open').href = batchIntent(items, get('include').checked ? links[0].description : '')
    get('open').hidden = false
  } catch {
    get('count').textContent += ' · Links too long. Select fewer items.'
  }
}

function render() {
  choices.replaceChildren()
  for (const item of visible()) {
    const label = document.createElement('label')
    const input = document.createElement('input')
    input.type = 'checkbox'
    input.value = item.url
    input.onchange = () => {
      if (input.checked) selected.add(item.url)
      else selected.delete(item.url)
      update()
    }
    label.append(input)
    if (item.thumbnail) {
      const preview = document.createElement('img')
      preview.alt = ''
      preview.src = item.thumbnail
      label.append(preview)
    }
    const address = new URL(item.url)
    const name = document.createElement('span')
    name.textContent = (address.pathname.split('/').pop() || address.hostname).slice(0, 55)
    const detail = document.createElement('small')
    detail.textContent = item.kind + (item.width ? ' · ' + item.width + ' × ' + item.height : '') + ' · ' + address.hostname
    name.append(detail)
    label.append(name)
    choices.append(label)
  }
  if (!choices.childElementCount) choices.textContent = 'No matching links. Try Any size for unknown dimensions.'
  update()
}

async function scan(scroll) {
  get('collect').disabled = get('scan').disabled = true
  status.textContent = scroll ? 'Waiting for the next screen…' : 'Reading the active page…'
  try {
    const [tab] = await api.tabs.query({currentWindow: true, active: true})
    if (tabId !== undefined && tab.id !== tabId) throw new Error('Tab changed')
    tabId = tab.id
    const target = {tabId}
    if (scroll) {
      await api.scripting.executeScript({target, func: () => window.scrollBy(0, Math.round(window.innerHeight * 0.85))})
      await new Promise(resolve => setTimeout(resolve, 700))
    }
    const [{ result }] = await api.scripting.executeScript({target, func: collectLinks})
    links = merge(links, result)
    status.textContent = (links.length - 1) + ' media links' + (links.length === 81 ? ' · Limit reached' : ' · Closing clears this list')
    get('source').textContent = 'Source page · ' + links[0].source
    if (get('description').textContent !== links[0].description) get('include').checked = false
    get('description').textContent = links[0].description
    get('metadata').hidden = !links[0].description
    get('review').hidden = false
    render()
  } catch {
    status.textContent = 'Could not scan this tab. Retry with Scan again or reopen on a public HTTPS page.'
  } finally {
    get('scan').disabled = false
    get('collect').disabled = !links.length || links.length >= 81
  }
}

get('scan').onclick = () => scan(false)
get('collect').onclick = () => scan(true)
get('kind').onchange = get('minimum').onchange = render
get('include').onchange = update
get('select').onclick = () => {
  for (const item of visible()) {
    if (selected.size >= maxSelection) break
    selected.add(item.url)
  }
  update()
}
get('clear').onclick = () => { selected.clear(); update() }
get('share').onclick = async () => {
  const [{url, title}] = selection()
  try { await navigator.share({title, url}) } catch (e) {
    status.textContent = e.name === 'AbortError' ? 'Share canceled. Your selection is unchanged.' : 'Sharing unavailable. Copy the address instead.'
  }
}
scan(false)
