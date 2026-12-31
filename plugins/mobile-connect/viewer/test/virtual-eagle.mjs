// Test-only service. Both HTTP servers and the device registry belong to a
// single temporary fixture. No configuration is loaded from a desktop install.
import {mkdir, writeFile, readFile, copyFile, stat} from 'node:fs/promises';
import {randomBytes} from 'node:crypto';
import {setTimeout as delay} from 'node:timers/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {localAI} from '../local-ai.mjs';
import {makeFixture} from './mock.mjs';
import {MobilePairing} from '../mobile-pairing.mjs';
import metadata from '../../js/metadata.cjs';
import trash from '../../js/trash.cjs';

const fixtures = fileURLToPath(new URL('./fixtures/', import.meta.url));
const dirFor = (root, id) => path.join(root, 'images', id + '.info');
const persist = (root, row) => writeFile(path.join(dirFor(root, row.id), 'metadata.json'), JSON.stringify(row));

async function populateTrash(fx) {
  // Disk-only deleted entries with shorter filenames model an Eagle build
  // which no longer enumerates trashed records in the active item API.
  for (const [source, id, file] of [
    ['MOUNTAIN', 'TRASHJPG', 'mountain.jpg'],
    ['MOTION', 'TRASHGIF', 'motion.gif'],
    ['CLIP', 'TRASHMP4', 'clip.mp4']
  ]) {
    const row = structuredClone(fx.items.find(item => item.id === source));
    Object.assign(row, {id, name: 'Deleted ' + row.name, isDeleted: true, mtime: 1800000000000 - fx.items.length});
    const dir = dirFor(fx.libraryRoot, id);
    await mkdir(dir);
    const original = path.join(dir, 'Short.' + row.ext);
    await copyFile(path.join(fixtures, file), original);
    row.size = (await stat(original)).size;
    if (row.ext !== 'jpg') await copyFile(path.join(fixtures, 'coast.jpg'), original + '_thumbnail.jpg');
    await persist(fx.libraryRoot, row);
    fx.items.push(row);
  }
}

// Emulate only the Eagle SDK boundary. Authorization, conflict detection,
// metadata validation and partial-trash reporting run in the actual plugin.
function nativeApi(fx, faults) {
  return {
    tag: {get: async () => [...new Set(fx.items.flatMap(row => row.tags))].map(name => ({name}))},
    item: {getById: async id => {
      const row = fx.items.find(x => x.id === id);
      if (!row || !fx.paths.has(id)) return null;
      return {
        ...structuredClone(row), filePath: fx.paths.get(id),
        async save() {
          for (const key of ['name', 'annotation', 'tags', 'folders', 'url', 'star']) row[key] = this[key];
          await persist(fx.libraryRoot, row);
          return true;
        },
        async moveToTrash() {
          if (faults.rejectTrashId === id) return false;
          row.isDeleted = true;
          await persist(fx.libraryRoot, row);
          return true;
        }
      };
    }}
  };
}

// Only this fixture implements an operation whose target is pinned through
// completion. It captures the disposable root when the fixture is created.
// Never take a path, write method or SDK override from a client request.
function boundImports(fx, isAuthorized, faults) {
  const {libraryRoot, paths, items} = fx;
  const authorized = () => isAuthorized() && !faults.offline && !faults.switched;
  return {
    libraryRoot, authorized,
    async importInto({key, libraryRoot: target, file, data, check}) {
      await faults.beforeImport?.();
      await check();
      if (target !== libraryRoot || !authorized()) throw Error('Inactive test destination.');
      // A host switch after dispatch cannot redirect this operation.
      await faults.duringImport?.();
      const id = 'IMPORT' + randomBytes(12).toString('hex');
      const dir = dirFor(libraryRoot, id);
      await mkdir(dir);
      const original = path.join(dir, 'Original.' + data.ext);
      await copyFile(file, original);
      const row = {id, name: data.name, ext: data.ext, folders: [data.folderId], tags: data.tags,
        annotation: data.annotation, url: data.website, size: (await stat(original)).size, star: 0,
        importedAt: Date.now(), mtime: Date.now(), isDeleted: false, importKey: key};
      await persist(libraryRoot, row);
      paths.set(id, original);
      items.push(row);
      if (faults.lostImportReply) throw Error('Simulated lost acknowledgement.');
      return id;
    },
    async lookup(key) {
      if (!authorized() || faults.lookupUnavailable) return null;
      const row = items.find(item => item.importKey === key);
      return row && {...structuredClone(row), filePath: paths.get(row.id)};
    }
  };
}

// Only instantiated by the emulator fixture. Never contacts a model or network.
function syntheticAssistant(){
  const model={name:'lab:vision',digest:'1'.repeat(64)};
  return localAI(async(url,body,signal)=>{
    switch(url.pathname){
      case '/api/status':return {cloud:{disabled:true}};
      case '/api/tags':return {models:[model]};
      case '/api/show':return {capabilities:['completion','vision']};
      case '/api/chat':{
        const message=body.messages[0];
        if(message.images?.length===1&&body.format==='json')
          return {done:true,message:{content:JSON.stringify({title:'Synthetic peaks',description:'Two peaks.',tags:['mountains','sky']})}};
        if(message.content==='lab cancel'&&!message.images){
          signal.throwIfAborted();
          return new Promise((_,reject)=>signal.addEventListener('abort',()=>reject(signal.reason),{once:true}));
        }
        if(message.content==='lab question'&&!message.images)return {done:true,message:{content:'Synthetic answer'}};
      }
    }
    throw Error('Unexpected fixture request.');
  });
}

export async function virtualEagle({ai=null,profile = 'demo', size = 10000, editing = false} = {}) {
  if (!['demo', 'protected', 'secondary', 'edge', 'stress', 'gallery'].includes(profile))
    throw new Error('Unknown virtual library profile');
  if (profile === 'stress' && (!Number.isInteger(size) || size < 5 || size > 50000))
    throw new Error('Stress catalog size must be 5–50000');
  const faults = {offline: false, delayMs: 0, rejectTrashId: null, denyWrites: false};
  const folders = [
    {id: 'NATURE', name: 'Nature', children: [{id: 'ALPINE', name: 'Alpine', children: []}]},
    {id: 'MOVING', name: 'Motion', children: []},
    {id: 'EMPTY', name: 'Empty', children: []}
  ];
  const isAuthorized = () => editing && !faults.denyWrites;
  let api;
  const fx = await makeFixture({
    ai, metadataScope:ai?async()=>{}:null, pairedOnly: true, emulator: true, protectedFolders: profile === 'protected',
    hideDeletedFromApi: true, extra: profile === 'gallery' ? 70 : 0,
    liveFolderRows: () => folders,
    beforeEagle: async (_url, response) => {
      if (faults.delayMs) await delay(faults.delayMs);
      if (!faults.offline) return false;
      response.writeHead(503, {'Content-Type': 'application/json'});
      response.end('{"status":"error"}');
      return true;
    },
    mobileFactory: libraryRoot => new MobilePairing({
      libraryRoot, file: path.join(path.dirname(libraryRoot), 'devices.json')
    }),
    importFactory: fx => boundImports(fx, isAuthorized, faults),
    metadataFactory: editing ? ({libraryRoot}) => (request, allowedFolders) =>
      metadata.applyEdit({api, request, allowedFolders, libraryRoot, isAuthorized}) : null,
    organizationBridge: async (request, tags, globalAllowed) => {
      if (request.op === 'list') return {groups: [], tags, globalAllowed, trashList: globalAllowed,
        trashManage: globalAllowed && isAuthorized()};
      if (request.op === 'trash-move') return trash.applyTrash({
        api, request, globalAllowed, isAuthorized, sameScope: () => true
      });
      throw Object.assign(new Error('Unsupported Virtual Eagle operation'), {status: 501});
    }
  });
  try {
    api = nativeApi(fx, faults);
    if (editing && profile !== 'secondary') {
      // Only the disposable JPEG copy receives metadata. Its pixels and
      // catalog title stay unchanged to expose accidental field overwrites.
      const file = fx.paths.get('MOUNTAIN'), original = await readFile(file);
      const packet = Buffer.from('http://ns.adobe.com/xap/1.0/\0' +
        '<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">' +
        '<rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Summit at dusk</dc:title>' +
        '</rdf:Description></rdf:RDF></x:xmpmeta>');
      const header = Buffer.from([255, 225, 0, 0]);
      header.writeUInt16BE(packet.length + 2, 2);
      const tagged = Buffer.concat([original.subarray(0, 2), header, packet, original.subarray(2)]);
      await writeFile(file, tagged);
      const mountain = fx.items.find(row => row.id === 'MOUNTAIN');
      mountain.size = tagged.length;
      await persist(fx.libraryRoot, mountain);
    }
    await populateTrash(fx);
    if (profile === 'secondary' || profile === 'edge') {
      const [mountain, coast] = fx.items;
      if (profile === 'secondary') {
        mountain.name = 'Second Library';
        mountain.tags = ['Secondary'];
        mountain.annotation = 'Same item ID, separate library';
      } else {
        mountain.name = coast.name = 'Überblick – 雪 🦅';
        mountain.tags = ['Alpine', 'alpine', '日本語'];
        mountain.annotation = 'Long label '.repeat(200);
        mountain.folders = ['ALPINE'];
        coast.folders = [];
        await writeFile(fx.paths.get('FOREST'), Buffer.from('invalid JPEG fixture'));
      }
      await Promise.all([mountain, coast].map(row => persist(fx.libraryRoot, row)));
    }
    if (profile === 'stress') {
      // Metadata-only rows avoid huge disk use. The original five remain
      // playable. Use the gallery profile for real paginated preview I/O.
      for (let i = 5; i < size; i++) {
        const id = 'STRESS' + String(i).padStart(5, '0');
        fx.items.push({...fx.items[0], id, name: 'Study ' + id, importedAt: 1800000000000 - i * 1000,
          tags: ['Landscape', 'Collection ' + (i % 40)], folders: ['ALPINE'], star: i % 6});
      }
    }
    return {...fx, faults, folders};
  } catch (error) {
    await fx.close();
    throw error;
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const mode = process.argv[2];
  if (!['--browser', '--android'].includes(mode) || process.stdout.isTTY)
    throw new Error('Pipe --browser or --android startup JSON to a private test harness');
  const secondary = mode === '--android' && process.argv[3] === '--secondary';
  const ai=mode==='--android'&&!secondary?syntheticAssistant():null;
  const fx = await virtualEagle(secondary ? {profile:'secondary', editing:false} : {editing:mode==='--android',ai});
  if(ai){
    const pair=fx.mobile.pair.bind(fx.mobile);
    fx.mobile.pair=(...args)=>{
      const device=pair(...args);
      void ai.allow(device.deviceId);
      return device;
    };
  }
  const url = fx.url, port = Number(new URL(url).port), code = fx.mobile.issue().value;
  const ready = mode === '--android'
    ? {url, port, code, pairUrl: 'eaglemobile://pair?host=10.0.2.2&port=' + port + '&code=' + code}
    : {url, port, token: fx.mobile.pair(code, 'Test Lab Browser').token};
  let closing;
  const close = () => { closing ??= fx.close(); };
  process.once('SIGINT', close);
  process.once('SIGTERM', close);
  process.stdout.write(JSON.stringify(ready) + '\n');
}
