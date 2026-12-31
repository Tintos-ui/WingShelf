import test from 'node:test'

test('Scratch review validates an entire marked batch before writing and undo restores all rows', async()=>{
  await import('../../../../docs/spikes/auto-tagger.test.mjs')
})
