'use strict';
// Privileged half of the Android import protocol. Only the active controller
// can reach this module, through its private IPC channel.
const fs = require('fs');
const path = require('path');
const {createHash} = require('crypto');
const metadata = require('./metadata.cjs');
const {location, sameLibrary} = require('./settings.cjs');

const digest = value => createHash('sha256').update(value).digest('hex');
const hex = value => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const id = value => typeof value === 'string' && /^[a-zA-Z0-9_-]{1,100}$/.test(value);
function requireState(ok) {
  if (!ok) throw Error('Native import could not be verified.');
}
function supports(api) {
  return typeof api?.item?.addFromPath === 'function' && typeof api.item.getById === 'function' &&
    typeof api.folder?.getById === 'function';
}
function regular(file, limit) {
  const stat = fs.lstatSync(file);
  requireState(stat.isFile() && stat.nlink === 1 && stat.size <= limit &&
    sameLibrary(fs.realpathSync.native(file), file));
  return stat;
}
function record(file) {
  regular(file, 800000);
  return JSON.parse(fs.readFileSync(file, 'utf8'));
}

function scopeFor(libraryRoot) {
  const root = fs.realpathSync.native(libraryRoot);
  return digest(process.platform === 'win32' ? root.toLowerCase() : root);
}

// Do not accept a filesystem path, library, metadata or file URL from IPC.
// Resolve the immutable, confirmed request and device grant independently.
function resolveRequest(libraryRoot, request) {
  const {key, deviceId} = request;
  requireState(hex(key) && hex(deviceId));
  const home = fs.realpathSync.native(path.dirname(location()));
  const dir = path.join(home, 'imports');
  requireState(sameLibrary(fs.realpathSync.native(dir), dir));
  const base = path.join(dir, key);
  const data = record(base + '.json');
  const attempt = record(base + '.attempt');
  const fingerprint = digest(JSON.stringify(data));
  requireState(!attempt.retired && attempt.fingerprint === fingerprint && data.confirmed === true &&
    hex(data.id) && hex(data.sha256) && Number.isSafeInteger(data.bytes) && data.bytes > 0 &&
    data.bytes <= 256 * 1024 * 1024 && ['jpg','png','gif','webp','mp4','webm','mkv','mov','avi','flv','ogv','3gp','3g2','bmp','ico','avif'].includes(data.ext) &&
    digest(JSON.stringify([data.serverId, data.libraryId, deviceId, data.id])) === key);
  const fields = {name:data.name, annotation:data.annotation, url:data.website, folders:[data.folderId], tags:data.tags};
  metadata.validate({id:data.id, base:fields, patch:fields});
  function assertPair() {
    const devices = record(path.join(home, 'devices.json'));
    requireState(scopeFor(libraryRoot) === data.libraryId && devices.serverId === data.serverId &&
      devices.devices.some(d => d.id === deviceId && d.scope === data.libraryId));
  }
  assertPair();
  return {data, dir, receipt:base + '.native', fingerprint, fields, assertPair};
}

async function verifyCopy(dir, name, data) {
  requireState(typeof name === 'string' && /^[a-f0-9]{48}\.(jpg|png|gif|webp|mp4|webm|mkv|mov|avi|flv|ogv|3gp|3g2|bmp|ico|avif)$/.test(name) &&
    path.extname(name) === '.' + data.ext);
  const file = path.join(dir, name);
  const {ino, mtimeMs} = regular(file, data.bytes);
  const hash = createHash('sha256');
  let length = 0;
  for await (const chunk of fs.createReadStream(file, {end:data.bytes - 1})) {
    hash.update(chunk);
    length += chunk.length;
  }
  requireState(length === data.bytes && hash.digest('hex') === data.sha256);
  return () => {
    const stat = regular(file, data.bytes);
    requireState(stat.ino === ino && stat.mtimeMs === mtimeMs && stat.size === data.bytes);
    return file;
  };
}

async function destination(api, folderId, authorize) {
  // The worker has just checked the live and library-info protection trees.
  // Confirm the current native folder and its ancestors again before dispatch.
  const visited = new Set();
  for (let current = folderId; current != null && current !== '';) {
    requireState(id(current) && !visited.has(current) && visited.size < 256);
    visited.add(current);
    const folder = await api.folder.getById(current);
    authorize();
    requireState(folder?.id === current && !folder.isLocked && !folder.password && !folder.isPasswordProtected);
    current = folder.parent;
  }
}

function create() {
  let busy = false;
  return async ({api, request, libraryRoot, isAuthorized}) => {
    const authorize = () => requireState(supports(api) && isAuthorized());
    authorize();
    requireState(!busy && ['commit','lookup'].includes(request?.op));
    busy = true;
    try {
      const {data, dir, receipt, fingerprint, fields, assertPair} = resolveRequest(libraryRoot, request);
      if (request.op === 'lookup') {
        const saved = record(receipt);
        requireState(saved.fingerprint === fingerprint && id(saved.itemId));
        const item = await api.item.getById(saved.itemId);
        assertPair();
        authorize();
        requireState(item?.id === saved.itemId && !item.isDeleted &&
          metadata.insideLibrary(libraryRoot, item.filePath, item.id));
        const actual = metadata.metadata(item);
        requireState(Object.keys(fields).every(k => metadata.equal(actual[k], fields[k])));
        // Only the worker reads the original, after a realpath scope check.
        return {id:item.id, ext:String(item.ext).toLowerCase(), folders:actual.folders, filePath:item.filePath};
      }
      const copy = await verifyCopy(dir, request.name, data);
      authorize();
      await destination(api, data.folderId, authorize);
      // A native API call can outlive the worker. Reserve this operation once
      // before dispatch. An empty sidecar deliberately means outcome unknown.
      const fd = fs.openSync(receipt, 'wx', 0o600);
      try {
        fs.fsyncSync(fd);
        const file = copy();
        assertPair();
        authorize();
        const itemId = await api.item.addFromPath(file, {
          name:data.name, website:data.website, tags:data.tags, folders:[data.folderId], annotation:data.annotation
        });
        authorize();
        assertPair();
        requireState(id(itemId));
        fs.writeFileSync(fd, JSON.stringify({fingerprint, itemId}));
        fs.fsyncSync(fd);
        return itemId;
      } finally { fs.closeSync(fd); }
    } finally { busy = false; }
  };
}
module.exports = {supports, create};
