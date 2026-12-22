import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash, randomBytes} from 'node:crypto';
import fs, {readFile, readdir, writeFile} from 'node:fs/promises';
import {request} from 'node:http';
import {once} from 'node:events';
import path from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import {createApp} from '../server.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import {virtualEagle} from './virtual-eagle.mjs';

const read = file => readFile(new URL(file, import.meta.url));
const jpg = await read('./fixtures/coast.jpg');
const hash = bytes => createHash('sha256').update(bytes).digest('hex');
const prefix = '/api/mobile/import/';
const binary = 'application/octet-stream';
const makeId = () => randomBytes(32).toString('hex');
const bearer = token => ({authorization:'Bearer ' + token});
const pair = fx => fx.mobile.pair(fx.mobile.issue().value, 'Synthetic phone');
const imported = fx => fx.items.filter(row => row.importKey);
const records = fx => path.join(path.dirname(fx.mobile.file), 'imports');
const payload = (fx, bytes = jpg, ext = 'jpg') => ({
  id: makeId(), serverId: fx.mobile.data.serverId, libraryId: fx.mobile.scope,
  folderId: 'NATURE', name: 'Spring – 雪', ext, bytes: bytes.length, sha256: hash(bytes),
  website: 'https://example.org/study', annotation: 'Line one\nLine two', tags: ['Art','Snow'], confirmed: true
});
function client(url, token) {
  function send(route, body, type) {
    return fetch(url + prefix + route, {
      method: body ? 'POST' : 'GET', headers: {...bearer(token), ...(type ? {'content-type': type} : {})}, body
    });
  }
  return {
    capability: async () => {
      const response = await fetch(url + '/api/mobile/status', {headers: bearer(token)});
      assert.equal(response.status, 200);
      return (await response.json()).importSupported;
    },
    prepare: data => send('prepare', JSON.stringify(data), 'application/json'),
    upload: (data, bytes = jpg, type = binary) => send('upload/' + data.id, bytes, type),
    status: data => send('status/' + data.id)
  };
}
async function receipt(response, state, data) {
  const result = await response.json();
  assert.equal(response.status, 200, result.error);
  const {id, serverId, libraryId, folderId, sha256, bytes} = data;
  assert.deepEqual(result, {id, serverId, libraryId, folderId, sha256, bytes, state,
    ...(state === 'complete' ? {itemId: result.itemId} : {})});
  if (state === 'complete') assert.match(result.itemId, /^IMPORT[a-f0-9]+$/);
  return result.itemId;
}
async function setup(t, options = {}) {
  const fx = await virtualEagle({editing:true, ...options});
  t.after(() => fx.close());
  const phone = pair(fx);
  return {fx, phone, api: client(fx.url, phone.token), data: payload(fx)};
}
async function freshService(t, fx, phone, adapter) {
  // A new server and pairing store have no in-memory state from the first transfer.
  const mobile = new MobilePairing({file:fx.mobile.file, libraryRoot:fx.libraryRoot});
  const server = createApp({}, {pairedOnly:true, expectedLibraryRoot:fx.libraryRoot,
    mobile, apiBase:fx.apiBase, importAdapter:adapter});
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => { server.closeAllConnections(); server.close(); });
  return client('http://127.0.0.1:' + server.address().port, phone.token);
}

test('Confirmed transfers preserve originals, metadata and byte-identical media for all six formats', async t => {
  const {fx, phone, api} = await setup(t);
  const get = route => fetch(fx.url + '/api/' + route, {headers: bearer(phone.token)});
  const count = async () => (await (await get('catalog')).json()).total;
  assert.equal(await count(), 5);
  assert.equal(await api.capability(), true);
  // One gray frame encoded as WebP and WebM, no external codecs needed at test time.
  const formats = {
    jpg, png: await read('../public/app-icon.png'), gif: await read('./fixtures/motion.gif'),
    mp4: await read('./fixtures/clip.mp4'),
    webp: Buffer.from('UklGRiQAAABXRUJQVlA4IBgAAABQAQCdASoQABAAAgA0JaQABHQAAORAAAA=', 'base64'),
    webm: Buffer.from('GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwH/////////EU2bdKtNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIG7TbuMU6uEElTDZ1OsggEI7AEAAAAAAABoAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmlSrXsYMPQkBNgIRMYXZmV0GETGF2ZhZUrmvIrgEAAAAAAAA/14EBc8WIAAAAAAAAAAGcgQAitZyDdW5kiIEAhoVWX1ZQOYOBASPjg4Q7msoA4JCwgRC6gRCagQJVsIRVuYEBElTDZ7Bzc61jwItjxYgAAAAAAAAAAWfInEWjh0VOQ09ERVJEh49MYXZjIGxpYnZweC12cDkfQ7Z1oueBAKOdgQAAgIJJg0IAAPAA9gA4JBwYSgAAMGAAADBqAAA=', 'base64')
  };
  let total = 5;
  for (const [ext, bytes] of Object.entries(formats)) {
    const data = payload(fx, bytes, ext);
    await receipt(await api.prepare(data), 'ready', data);
    assert.equal(await count(), total);
    const id = await receipt(await api.upload(data, bytes), 'complete', data);
    assert.equal(await count(), ++total);
    assert.equal(await receipt(await api.status(data), 'complete', data), id);
    const row = await (await get('item/' + id)).json();
    assert.deepEqual(row.folders, [data.folderId]);
    assert.deepEqual(row.tags, data.tags);
    assert.equal(row.url, data.website);
    assert.equal(row.annotation, data.annotation);
    assert.equal(row.name, data.name);
    assert.deepEqual(Buffer.from(await (await get('media/' + id)).arrayBuffer()), bytes);
  }
  assert.deepEqual(await read('./fixtures/coast.jpg'), jpg);
  assert((await readdir(records(fx))).every(name => /\.(json|attempt|done)$/.test(name)));
});

test('Raw addFromPath cannot replace the scoped import adapter even when its active library initially matches', async t => {
  const {fx, phone, data} = await setup(t);
  // This fake SDK resolves its destination at commit time, so an earlier
  // path check would have authorized an import that actually writes to B.
  let active = 'A';
  const effects = [];
  const unsafe = {libraryRoot:fx.libraryRoot, item:{async addFromPath() {
    await Promise.resolve();
    effects.push(active);
  }}};
  const pending = unsafe.item.addFromPath();
  active = 'B';
  await pending;
  assert.deepEqual(effects, ['B']);
  active = 'A';
  for (const adapter of [null, unsafe, {...fx.importAdapter,libraryRoot:fx.libraryRoot + '-B'}]) {
    const api = await freshService(t, fx, phone, adapter);
    assert.equal(await api.capability(), false);
    assert.equal((await api.prepare(data)).status, 501);
    assert.equal((await api.upload(data)).status, 501);
    assert.equal((await api.status(data)).status, 501);
  }
  assert.deepEqual(effects, ['B']);
  assert.equal(imported(fx).length, 0);
  await assert.rejects(readdir(records(fx)), {code:'ENOENT'});
});

test('Native credentials, device binding, explicit confirmation and current folder access are required', async t => {
  const {fx, phone, api, data} = await setup(t, {profile:'protected'});
  for (const headers of [{}, {cookie:'eagle_device=' + phone.token}]) {
    const response = await fetch(fx.url + prefix + 'prepare', {method:'POST',
      headers:{...headers, 'content-type':'application/json'}, body:JSON.stringify(data)});
    assert.equal(response.status, 401);
  }
  for (const [patch, code] of [
    [{serverId:makeId()},409], [{libraryId:makeId()},409], [{folderId:'LOCKCHILD'},403],
    [{folderId:'MISSING'},403], [{folderId:''},400], [{confirmed:false},400], [{name:'../new'},400],
    [{website:'file:///tmp/file'},400], [{website:'https://user@example.com'},400],
    [{ext:'exe'},415], [{bytes:256 * 1024 * 1024 + 1},413], [{bytes:0},400],
    [{sha256:'bad'},400], [{id:'../id'},400], [{path:'anything'},400], [{tags:['\u0000']},400]
  ]) assert.equal((await api.prepare({...data,...patch})).status, code, Object.keys(patch)[0]);
  assert.equal((await api.status(data)).status, 404);
  await receipt(await api.prepare(data), 'ready', data);
  const second = client(fx.url, pair(fx).token);
  assert.equal((await second.status(data)).status, 404);
  assert.equal((await second.upload(data)).status, 404);
  assert.equal((await api.prepare({...data,name:'Changed'})).status, 409);
  const parent = fx.folders.find(f => f.id === 'NATURE');
  const nested = {...payload(fx),folderId:'ALPINE'};
  await receipt(await api.prepare(nested), 'ready', nested);
  parent.isLocked = true;
  assert.equal((await api.upload(nested)).status, 403);
  parent.isLocked = false;
  fx.faults.denyWrites = true;
  assert.equal((await api.upload(data)).status, 403);
  fx.faults.denyWrites = false;
  fx.mobile.revoke(phone.deviceId);
  assert.equal((await api.upload(data)).status, 401);
  assert.equal((await api.status(data)).status, 401);
  assert.equal(imported(fx).length, 0);
  const readOnly = await setup(t, {editing:false});
  assert.equal((await readOnly.api.prepare(readOnly.data)).status, 403);
});

test('Interrupted, malformed and changed uploads leave no attempt and the original transfer can be retried', async t => {
  const {fx, phone, api, data} = await setup(t);
  await receipt(await api.prepare(data), 'ready', data);
  assert.equal((await api.upload(data, jpg, 'image/jpeg')).status, 415);
  assert.equal((await api.upload(data, jpg.subarray(0, 100))).status, 400);
  assert.equal((await api.upload(data, Buffer.alloc(jpg.length))).status, 400);
  const malformed = payload(fx, jpg, 'png');
  await receipt(await api.prepare(malformed), 'ready', malformed);
  assert.equal((await api.upload(malformed)).status, 415);

  const upload = request(fx.url + prefix + 'upload/' + data.id, {method:'POST',
    headers:{...bearer(phone.token), 'content-type':binary, 'content-length':jpg.length}});
  upload.on('error', () => {});
  upload.write(jpg.subarray(0, 100));
  const hasStage = async () => (await readdir(records(fx))).some(name => name.endsWith('.jpg'));
  try {
    for (let i=0; i<200 && !await hasStage(); i++) await delay(10);
    assert(await hasStage());
    assert.equal((await api.upload(data)).status, 409);
  } finally { upload.destroy(); }
  for (let i=0; i<200 && await hasStage(); i++) await delay(10);
  assert(!await hasStage());
  await receipt(await api.status(data), 'ready', data);
  assert.equal(imported(fx).length, 0);
  await receipt(await api.upload(data), 'complete', data);
  assert.equal(imported(fx).length, 1);
});

test('Lost acknowledgements survive a restart and reconcile by operation and bytes without a second write', async t => {
  const {fx, phone, api, data} = await setup(t);
  fx.faults.lostImportReply = true;
  await receipt(await api.prepare(data), 'ready', data);
  await receipt(await api.upload(data), 'uncertain', data);
  assert.equal(imported(fx).length, 1);
  const [row] = imported(fx);
  const restart = await freshService(t, fx, phone, fx.importAdapter);
  fx.faults.lookupUnavailable = true;
  await receipt(await restart.status(data), 'uncertain', data);
  await receipt(await restart.upload(data), 'uncertain', data);
  fx.faults.lookupUnavailable = false;
  row.folders = ['MOVING'];
  await receipt(await restart.status(data), 'uncertain', data);
  row.folders = [data.folderId];
  const file = fx.paths.get(row.id);
  await writeFile(file, Buffer.alloc(jpg.length));
  await receipt(await restart.status(data), 'uncertain', data);
  await writeFile(file, jpg);
  assert.equal(await receipt(await restart.status(data), 'complete', data), row.id);
  assert.equal(await receipt(await api.prepare(data), 'complete', data), row.id);
  assert.equal(await receipt(await api.upload(data), 'complete', data), row.id);
  assert.equal(imported(fx).length, 1);
});

test('Library switches before dispatch or during a bound write cannot redirect content into the second library', async t => {
  const {fx, api, data} = await setup(t);
  const second = await setup(t, {profile:'secondary'});
  assert.equal((await second.api.status(data)).status, 404);
  assert.equal((await second.api.prepare(data)).status, 409);
  await receipt(await api.prepare(data), 'ready', data);
  fx.faults.beforeImport = () => { fx.faults.switched = true; };
  await receipt(await api.upload(data), 'uncertain', data);
  assert.equal(imported(fx).length, 0);
  fx.faults.switched = false;
  delete fx.faults.beforeImport;
  await receipt(await api.status(data), 'uncertain', data);
  const other = payload(fx);
  await receipt(await api.prepare(other), 'ready', other);
  fx.faults.duringImport = () => { fx.faults.switched = true; };
  await receipt(await api.upload(other), 'uncertain', other);
  assert.equal(imported(fx).length, 1);
  assert.equal(imported(second.fx).length, 0);
  fx.faults.switched = false;
  const id = await receipt(await api.status(other), 'complete', other);
  assert.deepEqual(await readFile(fx.paths.get(id)), jpg);
  assert(!second.fx.paths.has(id));
});

test('Low storage blocks both prepare and upload before staging and grants no receipt for unconfirmed bytes', async t => {
  const {fx, api, data} = await setup(t);
  const filesystem = fs.statfs;
  let low = true;
  t.mock.method(fs, 'statfs', dir => low ? {bavail:0, bsize:4096} : filesystem(dir));
  assert.equal((await api.prepare(data)).status, 507);
  assert.equal((await api.status(data)).status, 404);
  low = false;
  await receipt(await api.prepare(data), 'ready', data);
  low = true;
  assert.equal((await api.upload(data)).status, 507);
  assert((await readdir(records(fx))).every(name => name.endsWith('.json')));
  assert.equal(imported(fx).length, 0);
  low = false;
  await receipt(await api.upload(data), 'complete', data);
});

test('Corrupt dispatch records never clear uncertainty or authorize a second write', async t => {
  const {fx, phone, api, data} = await setup(t);
  await receipt(await api.prepare(data), 'ready', data);
  fx.faults.lostImportReply = true;
  await receipt(await api.upload(data), 'uncertain', data);
  const marker = (await readdir(records(fx))).find(file => file.endsWith('.attempt'));
  const restarted = await freshService(t, fx, phone, fx.importAdapter);
  for (const invalid of ['{', 'null', '{}']) {
    await writeFile(path.join(records(fx), marker), invalid);
    assert.equal((await restarted.status(data)).status, 503);
    assert.equal((await restarted.upload(data)).status, 503);
  }
  assert.equal(imported(fx).length, 1);
});
