// Re-run one benchmark harness against a reviewed historical tree and the candidate.
// Timings are advisory. Incorrect functional results or missing evidence fail the job.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {appendFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync} from 'node:fs';
import {arch, cpus, platform, tmpdir} from 'node:os';
import {join, resolve} from 'node:path';
import {fileURLToPath, pathToFileURL} from 'node:url';
import {parseArgs} from 'node:util';

const root = fileURLToPath(new URL('../../', import.meta.url));
const viewer = 'plugins/mobile-connect/viewer';
const baseline = 'fdc8e28714ea7e05ea3a59a0b59eadba439757af';
const rowCount = 20_000, rounds = 3, warmups = 2, iterations = 7;
const labels = {
  catalog: 'Offline index and tag catalog',
  firstPage: 'First 60 items, uncached query',
  filter: 'Text, rating and tag filter, uncached',
  preview: 'GIF preview decode and composition (12 frames)',
  sync: 'Sync catalog and selection plan',
  memory: 'Node process maximum resident memory'
};
const round = value => Number(value.toFixed(4));
const digest = data => createHash('sha256').update(data).digest('hex');

function dataset() {
  const folders = Array.from({length: 128}, (_, i) => ({
    id: 'F' + i, name: 'Folder ' + i,
    parentId: i % 8 ? 'F' + (i - i % 8) : null, depth: i % 8 ? 1 : 0
  }));
  const items = Array.from({length: rowCount}, (_, i) => ({
    id: 'I' + i, name: 'Study ' + i, annotation: i % 3 ? 'Skyline' : 'Mountain trail',
    rating: i % 6, tags: ['Scene' + (i % 512), i % 5 ? 'Landscape' : 'Architecture'],
    folders: ['F' + (i % folders.length)], size: 1024 + i, width: 640, height: 480,
    ext: ['jpg', 'png', 'gif', 'mp4'][i % 4], importedAt: 1_700_000_000_000 + i
  }));
  return {folders, items};
}

async function sample(tree) {
  const load = name => import(pathToFileURL(join(tree, viewer, name)));
  const {createOfflineApi} = await load('public/offline-api.mjs');
  const {parseGif, makeGifCompositor} = await load('public/gif.mjs');
  const {syncCatalog, SyncPlans} = await load('sync.mjs');
  const rows = dataset();
  const catalog = {folders: rows.folders, items: new Map(rows.items.map(x => [x.id, x]))};
  const media = readFileSync(join(root, viewer, 'test/fixtures/motion.gif'));
  const samples = Object.fromEntries(Object.keys(labels).map(key => [key, []]));
  const expectedFilter = rows.items.filter((_, i) => i % 6 === 3 && i % 5 !== 0);
  const expectedSync = rows.items.filter((_, i) => i % 128 >= 8);
  const supported = ext => ['jpg', 'png', 'gif', 'mp4'].includes(ext);
  let frameHash;
  for (let i = -warmups; i < iterations; i++) {
    function time(name, operation) {
      const start = performance.now();
      const result = operation();
      if (i >= 0) samples[name].push(round(performance.now() - start));
      return result;
    }
    const api = time('catalog', () => createOfflineApi(rows));
    assert.equal(api('/api/catalog').total, rowCount);
    assert.equal(api('/api/catalog').tags.length, 514);
    const page = time('firstPage', () => api('/api/items?sort=import-desc&limit=60'));
    assert.equal(page.items.length, 60);
    assert.equal(page.items[0].id, 'I' + (rowCount - 1));
    const filtered = time('filter', () => api('/api/item-ids?include=landscape&q=mountain&minRating=3&sort=import-asc'));
    assert.deepEqual(filtered.ids, expectedFilter.map(x => x.id));
    const pixels = time('preview', () => {
      const gif = parseGif(media);
      assert.equal(gif.frames.length, 12);
      return makeGifCompositor(gif).render(11);
    });
    const hash = digest(pixels);
    frameHash ??= hash;
    assert.equal(frameHash, hash);
    const {summary, plan} = time('sync', () => ({
      summary: syncCatalog(catalog, supported),
      plan: new SyncPlans().create('synthetic', catalog, {all: true, folders: [], excludeFolders: ['F0']}, supported)
    }));
    assert.equal(summary.total, rowCount);
    assert.deepEqual(plan.rows.map(x => x.id), expectedSync.map(x => x.id));
    assert.equal(plan.estimatedBytes, expectedSync.reduce((n, item) => n + item.size, 0));
    // maxRSS is a high-water mark, so record one observation per isolated process.
  }
  samples.memory.push(round(process.resourceUsage().maxRSS / 1024));
  return {samples, frameHash};
}

function statistics(samples) {
  assert(samples.length && samples.every(x => Number.isFinite(x) && x > 0));
  const order = samples.toSorted((a, b) => a - b);
  return {median: order[Math.floor(order.length / 2)], p95: order[Math.ceil(order.length * 0.95) - 1], samples};
}

function compare(sha, baselineSha, reference) {
  const results = {candidate: [], baseline: []};
  for (let i = 0; i < rounds; i++) {
    // Alternate execution order to reduce drift as the hosted runner warms up.
    for (const kind of i % 2 ? ['candidate', 'baseline'] : ['baseline', 'candidate']) {
      const output = execFileSync(process.execPath, [fileURLToPath(import.meta.url), '--sample',
        kind === 'baseline' ? reference : root], {encoding: 'utf8', timeout: 120_000});
      results[kind].push(JSON.parse(output));
    }
  }
  const all = [...results.candidate, ...results.baseline];
  assert(all.every(r => r.frameHash === all[0].frameHash), 'Preview pixels differ from reference');
  const metrics = {}, warnings = [];
  for (const [name, label] of Object.entries(labels)) {
    const unit = name === 'memory' ? 'MiB' : 'ms';
    const stats = kind => statistics(results[kind].flatMap(run => run.samples[name]));
    const candidate = stats('candidate'), baseline = stats('baseline');
    assert.equal(candidate.samples.length, rounds * (name === 'memory' ? 1 : iterations));
    assert.equal(baseline.samples.length, candidate.samples.length);
    const deltaPercent = round(100 * (candidate.median / baseline.median - 1));
    metrics[name] = {label, unit, candidate, baseline, deltaPercent};
    if (deltaPercent > 20 && candidate.median - baseline.median > (unit === 'ms' ? 1 : 5)) {
      warnings.push(name + ' median increased by ' + deltaPercent.toFixed(1) + '%');
    }
  }
  return {
    schema: 1, status: 'passed', sha, baselineSha, metrics, warnings,
    environment: {node: process.version, platform: platform(), arch: arch(), cpu: cpus()[0]?.model},
    workload: {rowCount, rounds, iterations, warmups, frameHash: all[0].frameHash}
  };
}

function report(result, out) {
  const lines = [
    '### Performance Lab', '',
    'Host measurements on ' + rowCount + ' synthetic records. Android latency and physical playback remain unverified.',
    '', 'Candidate `' + result.sha + '` · reference `' + result.baselineSha + '`', '',
    '| Workload | Unit | Samples | Reference median | Candidate median | Candidate p95 | Change |',
    '| --- | --- | ---: | ---: | ---: | ---: | ---: |'
  ];
  for (const {label, unit, candidate, baseline, deltaPercent} of Object.values(result.metrics)) {
    lines.push('| ' + [label, unit, candidate.samples.length, baseline.median.toFixed(2),
      candidate.median.toFixed(2), candidate.p95.toFixed(2), deltaPercent.toFixed(1) + '%'].join(' | ') + ' |');
  }
  lines.push('', 'Warnings are advisory for median increases above 20% and above 1 ms or 5 MiB. ' +
    'Memory is peak RSS per isolated Node process. Sync measures planning only.', '');
  for (const warning of result.warnings) {
    lines.push('- Review ' + warning);
    if (process.env.GITHUB_ACTIONS) console.log('::warning::' + warning);
  }
  const markdown = lines.join('\n') + '\n';
  mkdirSync(out, {recursive: true});
  writeFileSync(join(out, 'performance.json'), JSON.stringify(result, null, 2) + '\n');
  writeFileSync(join(out, 'performance.md'), markdown);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, markdown);
  console.log(markdown);
}

const {values} = parseArgs({options: {
  baseline: {type: 'string', default: baseline},
  out: {type: 'string', default: 'test-lab-results/performance'},
  sample: {type: 'string'}
}});
if (values.sample) {
  console.log(JSON.stringify(await sample(resolve(values.sample))));
} else {
  const git = (...args) => execFileSync('git', ['-C', root, ...args], {encoding: 'utf8'}).trim();
  const sha = git('rev-parse', 'HEAD');
  assert.match(values.baseline, /^[a-f0-9]{40}$/, 'Use the full commit SHA for a reviewed reference');
  const baselineSha = git('rev-parse', '--verify', values.baseline + '^{commit}');
  const reference = mkdtempSync(join(tmpdir(), 'wingshelf-reference-'));
  try {
    const archive = join(reference, 'viewer.tar');
    git('archive', '--output=' + archive, baselineSha, '--', viewer);
    execFileSync('tar', ['-xf', archive, '-C', reference]);
    report(compare(sha, baselineSha, reference), values.out);
  } finally {
    rmSync(reference, {recursive: true, force: true});
  }
}
