import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {access} from 'node:fs/promises';
import {fileURLToPath} from 'node:url';
import {virtualEagle} from './virtual-eagle.mjs';

const bearer = token => ({authorization: 'Bearer ' + token});
const cookie = token => ({cookie: 'eagle_device=' + token});
const authenticate = fx => fx.mobile.pair(fx.mobile.issue().value, 'Synthetic device');
const post = (fx, token, route, body) => fetch(fx.url + '/api/mobile/sync/' + route, {
  method: 'POST', headers: {...bearer(token), 'content-type': 'application/json'}, body: JSON.stringify(body)
});
const read = (fx, token, route) => fetch(fx.url + route, {headers: bearer(token)});

async function library(t, options) {
  const fx = await virtualEagle(options);
  t.after(() => fx.close());
  return fx;
}

// http.request preserves the emulator's actual Host header on loopback.
function android(port, route, {token, code, host = '10.0.2.2'} = {}) {
  const headers = {host: host + ':' + port};
  if (token) Object.assign(headers, bearer(token));
  if (code) headers['content-type'] = 'application/json';
  return new Promise((resolve, reject) => {
    const req = http.request({hostname: '127.0.0.1', port, path: route,
      method: code ? 'POST' : 'GET', headers, agent: false}, res => {
      const chunks = [];
      res.on('data', chunk => chunks.push(chunk));
      res.on('error', reject);
      res.on('end', () => resolve({status: res.statusCode, data: Buffer.concat(chunks)}));
    });
    req.on('error', reject);
    req.end(code ? JSON.stringify({code, name: 'Virtual phone'}) : undefined);
  });
}

test('Virtual Eagle Android launch, one-time pairing, guarded Host, sync, shutdown', {timeout: 30000}, async t => {
  const service = spawn(process.execPath, [fileURLToPath(new URL('./virtual-eagle.mjs', import.meta.url)), '--android'],
    {stdio: ['ignore', 'pipe', 'inherit']});
  t.after(() => { if (service.exitCode === null) service.kill('SIGKILL'); });
  const firstLine = await Promise.race([
    once(service.stdout, 'data').then(([chunk]) => chunk),
    once(service, 'exit').then(() => { throw Error('Virtual Eagle stopped before startup'); })
  ]);
  const {port, code, pairUrl} = JSON.parse(firstLine);
  const target = new URL(pairUrl);
  assert.equal(target.searchParams.get('host'), '10.0.2.2');
  assert.equal(Number(target.searchParams.get('port')), port);
  assert(target.searchParams.get('code') === code && /^[0-9a-f]{64}$/.test(code));
  assert.equal((await android(port, '/api/mobile/status', {host: 'example.org'})).status, 403);
  assert.equal((await android(port, '/api/items')).status, 401);
  const paired = await android(port, '/api/mobile/pair', {code});
  assert.equal(paired.status, 200);
  const {token} = JSON.parse(paired.data);
  assert.equal((await android(port, '/api/mobile/pair', {code})).status, 401);
  for (const route of ['/api/mobile/status', '/?native=1', '/api/media/MOUNTAIN']) {
    assert.equal((await android(port, route, {token})).status, 200, route);
  }
  for (const route of ['/api/items', '/api/mobile/sync/catalog']) {
    assert.equal(JSON.parse((await android(port, route, {token})).data).total, 5);
  }
  const exit = once(service, 'exit');
  service.kill('SIGTERM');
  assert.deepEqual(await exit, [0, null]);
  await assert.rejects(android(port, '/api/items', {token}), {code: 'ECONNREFUSED'});
});

test('Virtual Eagle browser cookie loads active media and deleted previews in a separate deck', async t => {
  const fx = await library(t);
  const {token} = authenticate(fx);
  const get = route => fetch(fx.url + route, {headers: cookie(token)});
  assert.equal((await get('/?native=1')).status, 200);
  const active = await (await get('/api/items')).json();
  assert.equal(active.total, 5);
  const trashed = await (await get('/api/trash')).json();
  assert.deepEqual(trashed.items.map(x => x.id), ['TRASHJPG', 'TRASHGIF', 'TRASHMP4']);
  for (const [id, type] of [['TRASHJPG','image/jpeg'], ['TRASHGIF','image/gif'], ['TRASHMP4','video/mp4']]) {
    assert.equal((await get('/api/media/' + id)).status, 404);
    for (const kind of ['thumb', 'poster', 'media']) {
      const response = await get('/api/trash/' + kind + '/' + id);
      assert.equal(response.status, 200);
      assert.equal(response.headers.get('content-type'), kind === 'media' ? type : 'image/jpeg');
      assert((await response.arrayBuffer()).byteLength > 32);
    }
  }
  assert.equal((await post(fx, token, 'edit', {})).status, 403);
  fx.mobile.revoke(fx.mobile.list()[0].id);
  assert.equal((await get('/api/items')).status, 401);
  assert.equal((await get('/api/trash/thumb/TRASHJPG')).status, 401);
});

test('Virtual Eagle isolates overlapping item IDs and blocks protected-library Trash', async t => {
  const first = await library(t, {profile:'protected'});
  const second = await library(t, {profile:'secondary'});
  const a = authenticate(first), b = authenticate(second);
  assert.notEqual(first.libraryRoot, second.libraryRoot);
  assert.equal((await read(second, a.token, '/api/items')).status, 401);
  assert.equal((await read(first, b.token, '/api/media/MOUNTAIN')).status, 401);
  assert.equal((await read(first, a.token, '/api/media/LOCKED')).status, 404);
  assert.equal((await read(first, a.token, '/api/trash')).status, 403);
  assert.equal((await (await read(first, a.token, '/api/item/MOUNTAIN')).json()).name, 'Mountain Study');
  assert.equal((await (await read(second, b.token, '/api/item/MOUNTAIN')).json()).name, 'Second Library');
});

test('Virtual Eagle upstream failure, retry, conflicting edits, denied writes and partial Trash', async t => {
  const fx = await library(t, {editing:true});
  const {token} = authenticate(fx);
  fx.faults.offline = true;
  assert.equal((await read(fx, token, '/api/catalog?refresh=1')).status, 502);
  fx.faults.offline = false;
  fx.faults.delayMs = 5;
  assert.equal((await read(fx, token, '/api/catalog?refresh=1')).status, 200);
  fx.faults.delayMs = 0;
  const [row] = fx.items;
  const request = {id:row.id, base:{annotation:row.annotation}, patch:{annotation:'Phone edit'}};
  row.annotation = 'Concurrent desktop edit';
  const conflicting = await post(fx, token, 'edit', request);
  assert.equal((await conflicting.json()).status, 'conflict');
  assert.equal(row.annotation, 'Concurrent desktop edit');
  request.base.annotation = row.annotation;
  fx.faults.denyWrites = true;
  assert.equal((await post(fx, token, 'edit', request)).status, 403);
  fx.faults.denyWrites = false;
  assert.equal((await (await post(fx, token, 'edit', request)).json()).status, 'saved');
  assert.equal(row.annotation, 'Phone edit');
  fx.faults.rejectTrashId = 'MOTION';
  const result = await post(fx, token, 'organization', {op:'trash-move',ids:['COAST', 'MOTION']});
  const {operation} = await result.json();
  assert.equal(operation.ok, false);
  assert.deepEqual(operation.appliedIds, ['COAST']);
  assert.equal((await read(fx, token, '/api/trash/thumb/COAST')).status, 200);
  assert.equal((await read(fx, token, '/api/media/MOTION')).status, 200);
  assert(fx.calls.every(([method]) => method === 'GET'));
});

test('Virtual Eagle edge cases include nested and empty folders, Unicode collisions and corrupt bytes', async t => {
  const fx = await library(t, {profile:'edge'});
  const {token} = authenticate(fx);
  const catalog = await (await read(fx, token, '/api/mobile/sync/catalog')).json();
  assert.equal(catalog.folders.find(f => f.id === 'ALPINE').parentId, 'NATURE');
  assert.equal(catalog.folders.find(f => f.id === 'EMPTY').count, 0);
  const result = await (await read(fx, token, '/api/items?q=' + encodeURIComponent('雪'))).json();
  assert.equal(result.total, 2);
  assert.equal(await (await read(fx, token, '/api/media/FOREST')).text(), 'invalid JPEG fixture');
});

test('Virtual Eagle 10k deterministic stress catalog keeps active media usable and cleans up', async () => {
  const fx = await virtualEagle({profile:'stress'});
  try {
    const {token} = authenticate(fx);
    const catalog = await (await read(fx, token, '/api/catalog')).json();
    assert.equal(catalog.total, 10000);
    const end = await (await read(fx, token, '/api/items?offset=9999')).json();
    assert.deepEqual(end.items.map(x => x.id), ['STRESS09999']);
    assert.equal((await read(fx, token, '/api/media/MOUNTAIN')).status, 200);
  } finally { await fx.close(); }
  await assert.rejects(access(fx.libraryRoot), {code:'ENOENT'});
});
