import { collectLinks, intentFor } from './capture.mjs'
const api = globalThis.browser || globalThis.chrome
const get = id => document.getElementById(id)
const status = get('status'), choices = get('choices')
try {
  const [tab] = await api.tabs.query({currentWindow: true, active: true})
  const [{ result }] = await api.scripting.executeScript({target: {tabId: tab.id}, func: collectLinks})
  if (!result?.length) throw new Error('No public link')
  status.textContent = result.length === 1 ? 'Page link only' : (result.length - 1) + ' media links on this page'
  result.forEach(({kind, url}, index) => {
    const address = new URL(url)
    const name = address.pathname.split('/').pop() || address.hostname
    choices.add(new Option(kind + ' · ' + name.slice(0, 55), String(index)))
  })
  function update() {
    const link = result[choices.selectedIndex]
    get('url').value = link.url
    get('open').href = intentFor(link)
  }
  choices.addEventListener('change', update)
  update()
  get('review').hidden = false
  get('share').hidden = typeof navigator.share !== 'function'
  get('share').addEventListener('click', async () => {
    const {url, title} = result[choices.selectedIndex]
    try { await navigator.share({title, url}) } catch (e) {
      if (e.name !== 'AbortError') status.textContent = 'Sharing unavailable. Copy the address instead.'
    }
  })
} catch {
  status.textContent = 'Open a public HTTPS page first. For restricted pages, share the media file from your browser.'
}
