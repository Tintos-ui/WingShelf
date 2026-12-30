import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import { collectLinks, intentFor } from '../../../../apps/browser-capture/capture.mjs'

test('Web capture requests only active-tab access and preserves an explicit target', () => {
  const manifest = JSON.parse(readFileSync(new URL('../../../../apps/browser-capture/manifest.json', import.meta.url)))
  assert.deepEqual(manifest.permissions, ['activeTab', 'scripting'])
  assert.equal(manifest.host_permissions, undefined)
  assert.equal(manifest.content_scripts, undefined)
  const link = {url:'https://assets.example/media.jpg?width=1&quality=2', source:'https://a.example/path', title:'#Intent;package=test;end'}
  const intent = intentFor(link)
  assert.match(intent, /^intent:\/\/capture\?[^#]+#Intent;scheme=wingshelf;package=de\.eaglemobile\.viewer;end$/)
  assert.deepEqual(Object.fromEntries(new URL(intent).searchParams), link)
})

test('Web capture lists the current responsive source once, removes fragments and bounds candidates', () => {
  const page = 'https://a.example/album?tab=2#local'
  const doc = {baseURI: page, title: 'Album', querySelectorAll: () => [
    {tagName:'IMG', currentSrc:'/full.jpg#one', src:'/preview.jpg', alt:'Sample'},
    {tagName:'IMG', src:'/full.jpg'},
    {tagName:'IMG', src:'data:image/png;base64,xyz'},
    {tagName:'VIDEO', src:'blob:https://a.example/tmp'},
    {tagName:'SOURCE', src:'https://cdn.example/clip.mp4'},
    {tagName:'IMG', src:'https://127.0.0.1/x'},
    {tagName:'META', content:'https://name:password@other.example/private'}
  ]}
  const inspect = Function('document', 'location', 'return ('+collectLinks.toString()+')()')
  const found = inspect(doc, {href:page})
  assert.deepEqual(found.map(x=>x.url), ['https://a.example/album?tab=2','https://a.example/full.jpg','https://cdn.example/clip.mp4'])
  assert.equal(found[1].title,'Sample')
  assert.ok(found.every(x=>x.source==='https://a.example/album'))
  assert.equal(inspect(doc, {href:'http://a.example'}), null)
  doc.querySelectorAll = () => Array.from({length:2000}, (_,index)=>({tagName:'IMG',src:'/'+index+'.jpg'}))
  assert.equal(inspect(doc,{href:page}).length,81)
})
