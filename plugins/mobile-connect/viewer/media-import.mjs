// Device-scoped import protocol. Only an authorized adapter can own the
// native write and later look up that operation without writing again.
import {createHash, randomBytes} from 'node:crypto';
import {createReadStream} from 'node:fs';
import fs, {link, mkdir, open, readFile, realpath, stat, unlink, writeFile} from 'node:fs/promises';
import path from 'node:path';
import metadata from '../js/metadata.cjs';

const MAX_BYTES = 256 * 1024 * 1024;
const formats = new Set(['jpg', 'png', 'gif', 'webp', 'mp4', 'webm', 'mkv', 'mov', 'avi', 'flv', 'ogv', '3gp', '3g2', 'bmp', 'ico', 'avif']);
const hex = value => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const itemId = value => typeof value === 'string' && /^[a-zA-Z0-9_-]{1,100}$/.test(value);
const digest = value => createHash('sha256').update(value).digest('hex');
function fail(status, message) { throw Object.assign(new Error(message), {status}); }

function validate(input, mobile) {
  const {id, serverId, libraryId, folderId, name, ext, bytes, sha256, website, annotation, tags, confirmed} = input ?? {};
  const data = {id, serverId, libraryId, folderId, name, ext, bytes, sha256, website, annotation, tags, confirmed};
  if (!hex(id) || !hex(sha256) || confirmed !== true || !Number.isSafeInteger(bytes) || bytes < 1 ||
      Object.keys(input).some(k => !Object.hasOwn(data, k))) fail(400, 'Invalid or unconfirmed import.');
  if (serverId !== mobile.data.serverId || libraryId !== mobile.scope) fail(409, 'Import destination changed.');
  if (bytes > MAX_BYTES) fail(413, 'Imports are limited to 256 MiB.');
  if (!formats.has(ext)) fail(415, 'Unsupported media format.');
  const fields = {name, annotation, tags, url: website, folders: [folderId]};
  metadata.validate({id, base: fields, patch: fields});
  if (website) {
    const url = URL.parse(website);
    if (!url || url.username || url.password) fail(400, 'Provide a public HTTP or HTTPS source URL.');
  }
  return data;
}

// Keep bounded header/trailer windows. These are container checks, not a
// substitute for decoding untrusted input in the receiving media application.
function matchesFormat(ext, size, head, tail) {
  const ascii = (at, count) => head.toString('latin1', at, at + count);
  if (size < 16) return false;
  switch (ext) {
    case 'jpg': return size >= 32 && ascii(0, 3) === '\xff\xd8\xff' &&
      tail.readUInt16BE(tail.length - 2) === 0xffd9;
    case 'gif': return /^GIF8[79]a$/.test(ascii(0, 6)) && head.readUInt16LE(6) > 0 &&
      head.readUInt16LE(8) > 0 && tail.at(-1) === 0x3b;
    case 'png': return size >= 57 && ascii(0, 8) === '\x89PNG\r\n\x1a\n' &&
      head.readUInt32BE(8) === 13 && ascii(12, 4) === 'IHDR' &&
      head.readUInt32BE(16) > 0 && head.readUInt32BE(20) > 0 && tail.toString('latin1', 4, 8) === 'IEND';
    case 'webp': return size >= 24 && ascii(0, 4) === 'RIFF' && head.readUInt32LE(4) === size - 8 &&
      ascii(8, 4) === 'WEBP' && /^VP8[ LX]$/.test(ascii(12, 4));
    case 'avi': return size>=24 && ascii(0,4)==='RIFF' && ascii(8,4)==='AVI ';
    case 'flv': return ascii(0,4)==='FLV\x01';
    case 'ogv': return ascii(0,5)==='OggS\x00' && head.includes('theora');
    case 'mkv': return head.readUInt32BE(0)===0x1a45dfa3 && head.includes('matroska');
    case 'bmp': return size>=26 && ascii(0,2)==='BM';
    case 'ico': return size>=22 && head.readUInt32BE(0)===0x00000100;
    case 'mov': return ascii(4,8)==='ftypqt  ' || (['wide','moov','mdat'].includes(ascii(4,4)) && head.readUInt32BE(0)<=size);
    case 'avif': return /^ftypavi[fs]$/.test(ascii(4,8));
    case '3gp': return /^ftyp3g[pr]/.test(ascii(4,7));
    case '3g2': return ascii(4,7)==='ftyp3g2';
    case 'mp4': return ascii(4, 4) === 'ftyp' && head.readUInt32BE(0) >= 16 &&
      head.readUInt32BE(0) < size && /^(?:isom|iso[0-9]|mp4[12]|avc1|M4V[ HP]|dash|MSNV|av01|hvc1|hev1|XAVC)$/.test(ascii(8, 4));
    case 'webm': return head.readUInt32BE(0) === 0x1a45dfa3 && head.includes('webm');
    default: return false;
  }
}

async function stage(request, file, data) {
  const head = Buffer.alloc(4096);
  let length = 0, tail = Buffer.alloc(0);
  const hash = createHash('sha256');
  const target = await open(file, 'wx', 0o600);
  try {
    for await (const chunk of request) {
      if (length + chunk.length > data.bytes) fail(413, 'Upload exceeds the confirmed size.');
      if (length < head.length) chunk.copy(head, length);
      tail = chunk.length >= 12 ? chunk.subarray(-12) : Buffer.concat([tail, chunk]).subarray(-12);
      length += chunk.length;
      hash.update(chunk);
      await target.writeFile(chunk);
    }
    if (!request.complete || length !== data.bytes || hash.digest('hex') !== data.sha256)
      fail(400, 'Incomplete or changed media. Review the original file.');
    if (!matchesFormat(data.ext, length, head, tail)) fail(415, 'Media does not match the selected format.');
    await target.sync();
  } finally { await target.close(); }
}

async function readRecord(file) {
  try {
    const record = JSON.parse(await readFile(file, 'utf8'));
    if (!record || typeof record !== 'object' || Array.isArray(record)) throw Error('Invalid record.');
    return record;
  }
  catch (error) {
    if (error.code === 'ENOENT') return null;
    fail(503, 'Import record is unreadable. Do not retry the transfer.');
  }
}

// Publish a flushed record once, without ever replacing a previous attempt.
// The durable dispatch marker precedes any call that could write to Eagle.
async function publish(file, record) {
  const temp = file + '.' + randomBytes(12).toString('hex') + '.tmp';
  try {
    await writeFile(temp, JSON.stringify(record), {flag: 'wx', mode: 0o600, flush: true});
    await link(temp, file);
    if (process.platform !== 'win32') {
      const dir = await open(path.dirname(file), 'r');
      try { await dir.sync(); } finally { await dir.close(); }
    }
  } catch (error) {
    if (error.code === 'EEXIST') fail(409, 'Another transfer is in progress. Check import status.');
    throw error;
  } finally { await unlink(temp).catch(() => {}); }
}

async function checkSpace(directory, library, bytes) {
  const free = async dir => {
    const {bavail, bsize} = await fs.statfs(dir);
    return bavail * bsize;
  };
  const reserve = 16 * 1024 * 1024;
  if (await free(directory) < bytes * 2 + reserve || await free(library) < bytes + reserve)
    fail(507, 'Insufficient desktop storage for this import.');
}

// A receipt is valid only for the actual bytes in the authorized library.
// An item ID by itself could equally well exist in another collection.
async function verify(row, data, library) {
  if (!itemId(row?.id) || row.isDeleted || row.ext !== data.ext ||
      !metadata.equal(row.folders, [data.folderId]) || !metadata.insideLibrary(library, row.filePath, row.id))
    return false;
  const file = await realpath(row.filePath);
  if (!metadata.insideLibrary(library, file, row.id)) return false;
  const info = await stat(file);
  if (!info.isFile() || info.size !== data.bytes) return false;
  const hash = createHash('sha256');
  let length = 0;
  for await (const chunk of createReadStream(file, {end: data.bytes - 1})) {
    length += chunk.length;
    hash.update(chunk);
  }
  return length === data.bytes && hash.digest('hex') === data.sha256;
}

export function mediaImports({mobile, libraryRoot, adapter, folderInfo, invalidate}) {
  if (!mobile || !libraryRoot || adapter?.libraryRoot !== libraryRoot ||
      !['importInto', 'lookup', 'authorized'].every(key => typeof adapter[key] === 'function')) return null;
  const directory = path.join(path.dirname(mobile.file), 'imports');
  let busy = false;

  async function handle({operation, id, input, request, deviceId, checkAccess, disconnected}) {
    const key = digest(JSON.stringify([mobile.data.serverId, mobile.scope, deviceId, id]));
    const base = path.join(directory, key);
    const prepared = operation === 'prepare' ? validate(input, mobile) : null;
    const saved = await readRecord(base + '.json');
    if (!saved && !prepared) fail(404, 'Unknown import.');
    const data = saved ? validate(saved, mobile) : prepared;
    if (data.id !== id || (prepared && JSON.stringify(data) !== JSON.stringify(prepared)))
      fail(409, 'This import ID is already bound to another request.');
    const fingerprint = digest(JSON.stringify(data));
    const result = (state, extra) => ({
      id, serverId: data.serverId, libraryId: data.libraryId, folderId: data.folderId,
      sha256: data.sha256, bytes: data.bytes, state, ...extra
    });
    const check = async () => {
      await checkAccess();
      const {folders, blocked} = await folderInfo(true);
      if (blocked.has(data.folderId) || !folders.some(f => f.id === data.folderId))
        fail(403, 'Destination folder is unavailable or protected.');
      await checkAccess();
      if (adapter.authorized() !== true) fail(403, 'Import permission is unavailable.');
      if (disconnected()) fail(409, 'Import cancelled.');
    };
    await check();

    const complete = await readRecord(base + '.done');
    if (complete) {
      if (!saved || complete.fingerprint !== fingerprint || !itemId(complete.itemId))
        fail(503, 'Invalid import receipt.');
      return result('complete', {itemId: complete.itemId});
    }
    const reconcile = async expectedId => {
      try {
        const row = await adapter.lookup(key, {deviceId});
        if ((!expectedId || row?.id === expectedId) && await verify(row, data, libraryRoot)) {
          await check();
          await publish(base + '.done', {fingerprint, itemId: row.id});
          return result('complete', {itemId: row.id});
        }
      } catch {
        // Verification is read-only. Even on restart or after a lost reply,
        // never turn an inconclusive lookup into permission to re-import.
      }
      return result('uncertain');
    };
    const attempt = await readRecord(base + '.attempt');
    if (attempt) {
      if (!saved || attempt.fingerprint !== fingerprint) fail(503, 'Invalid import record.');
      if (attempt.retired === true) return result('failed');
      return reconcile();
    }
    if (operation === 'status') return result('ready');
    if (operation === 'reconcile') {
      // Retire an undelivered upload by claiming exactly the same exclusive
      // marker needed for dispatch. Late packets cannot race a fresh review.
      await publish(base + '.attempt', {fingerprint, retired:true});
      return result('failed');
    }
    await mkdir(directory, {recursive: true, mode: 0o700});
    await checkSpace(directory, libraryRoot, data.bytes);
    if (operation === 'prepare') {
      if (!saved) await publish(base + '.json', data);
      return result('ready');
    }

    if (request.headers['content-type'] !== 'application/octet-stream' || request.headers['content-encoding'])
      fail(415, 'Send unencoded binary media.');
    if (request.headers['content-length'] !== String(data.bytes)) fail(400, 'Incorrect upload size.');
    const file = path.join(directory, randomBytes(24).toString('hex') + '.' + data.ext);
    let release;
    try {
      await stage(request, file, data);
      await check();
      // Reserve the shared mutation slot before committing the one-shot
      // dispatch marker. A busy metadata bridge is still safe to retry.
      release = adapter.reserve?.();
      await publish(base + '.attempt', {fingerprint});
      try {
        await check();
        const newId = await adapter.importInto({key, deviceId, libraryRoot, file, data, check});
        return itemId(newId) ? await reconcile(newId) : result('uncertain');
      } catch {
        return result('uncertain');
      } finally { await invalidate(); }
    } finally {
      release?.();
      await unlink(file).catch(() => {});
    }
  }

  return async options => {
    if (busy) fail(409, 'Another import is in progress. Check status again shortly.');
    busy = true;
    try { return await handle(options); }
    catch (error) {
      if (error.code === 'ENOSPC' || error.code === 'EDQUOT') fail(507, 'Insufficient desktop storage.');
      throw error;
    } finally { busy = false; }
  };
}
