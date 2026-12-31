import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {parseGif,makeGifCompositor,makeGifClock,fetchGif,gifLimits} from '../public/gif.mjs';
const file=n=>readFileSync(new URL('./fixtures/'+n,import.meta.url));
const hash=b=>createHash('sha256').update(b).digest('hex');
test('real GIF decode: frame disposal 1/2/3, transparency, local tables and backward stepping match independent Pillow frame hashes',()=>{
  const gif=parseGif(file('disposal.gif')),expected=JSON.parse(file('disposal-hashes.json'));
  assert.equal(gif.frames.length,5);assert.deepEqual(gif.frames.map(f=>f.delay),[70,180,90,120,200]);
  assert.deepEqual(gif.frames.map(f=>f.disposal),[1,2,3,1,2]);
  const c=makeGifCompositor(gif);
  for(const i of [0,1,2,3,4,3,0,4,2,2,1])assert.equal(hash(c.render(i)),expected[i],'frame '+i);
});
test('existing animated media decodes to distinct frames, with loop reset and exact repeated frame',()=>{
  const g=parseGif(file('motion.gif')),c=makeGifCompositor(g);
  assert.equal(g.frames.length,12);
  const hashes=g.frames.map((_,i)=>hash(c.render(i)));
  assert(new Set(hashes).size>5);
  assert.equal(hash(c.render(0)),hashes[0]);assert.equal(hash(c.render(7)),hashes[7]);
});
test('GIF limits and truncated input fail safely, bounded fetch cancels oversized stream',async()=>{
  const b=file('motion.gif');
  assert.throws(()=>parseGif(b,{...gifLimits,bytes:10}),/memory limit/);
  assert.throws(()=>parseGif(b,{...gifLimits,pixels:100}),/memory limit/);
  assert.throws(()=>parseGif(b,{...gifLimits,frames:2}),/memory limit/);
  assert.throws(()=>parseGif(b.subarray(0,20)),/corrupt/);
  let cancelled=false;
  const stream=new ReadableStream({pull(controller){controller.enqueue(new Uint8Array(20))},cancel(){cancelled=true}});
  await assert.rejects(fetchGif('/test',{max:10,fetcher:async()=>new Response(stream)}),/memory limit/);
  assert(cancelled);
  const actual=await fetchGif('/test',{fetcher:async()=>new Response(b)});
  assert.equal(hash(actual),hash(b));
});
function clockFixture(options={}){
  let time=0,seq=0;const jobs=new Map(),frames=[],states=[];
  const clock=makeGifClock({delays:[100,200,300],draw:i=>frames.push(i),onChange:s=>states.push(s),now:()=>time,
    schedule:(fn,ms)=>{const id=++seq;jobs.set(id,{fn,at:time+ms});return id},cancel:id=>jobs.delete(id),...options});
  const advance=ms=>{const target=time+ms;while(true){
    const job=[...jobs.entries()].sort((a,b)=>a[1].at-b[1].at)[0];if(!job||job[1].at>target)break;
    time=job[1].at;jobs.delete(job[0]);job[1].fn();
  }time=target};
  return {clock,advance,frames,states,jobs};
}
test('exact GIF pause preserves frame and remaining delay; resume does not redraw or jump to first frame',()=>{
  const f=clockFixture();f.advance(160);assert.deepEqual(f.frames,[0,1]);
  f.clock.pause();f.advance(10000);assert.deepEqual(f.frames,[0,1]);
  assert.equal(f.states.at(-1).index,1);assert.equal(f.states.at(-1).playing,false);
  f.clock.play();f.advance(139);assert.deepEqual(f.frames,[0,1]);
  f.advance(1);assert.deepEqual(f.frames,[0,1,2]);
  f.clock.dispose();f.advance(10000);assert.deepEqual(f.frames,[0,1,2]);
});
test('frame stepping, speed, loop, disabled autoplay, and disposal are independent',()=>{
  const f=clockFixture({autoplay:false,loop:false});
  assert.deepEqual(f.frames,[0]);f.advance(1000);assert.deepEqual(f.frames,[0]);
  f.clock.step(1);f.clock.step(-1);assert.deepEqual(f.frames,[0,1,0]);
  f.clock.setRate(2);f.clock.play();f.advance(49);assert.equal(f.frames.at(-1),0);
  f.advance(1);assert.equal(f.frames.at(-1),1);
  f.advance(100);assert.equal(f.frames.at(-1),2);
  f.advance(150);assert(!f.clock.playing);assert.equal(f.frames.at(-1),2);
  f.clock.setLoop(true);f.clock.play();f.advance(150);assert.equal(f.frames.at(-1),0);
  f.clock.dispose();assert.equal(f.jobs.size,0);
});
test('interlaced GIF with dictionary growth matches independent raster hash',()=>{
  const gif=parseGif(file('interlaced.gif'));
  assert(gif.frames[0].interlaced);
  assert.equal(hash(makeGifCompositor(gif).render(0)),file('interlaced-hash.txt').toString());
});

test('drawing time is paid from the current frame budget, even with irregular delays',()=>{
  let t=0,next;
  const seen=[];
  const clock=makeGifClock({delays:[30,70,20],draw:i=>{seen.push([i,t]);t+=8},now:()=>t,
    schedule:(fn,delay)=>{next={fn,at:t+delay};return 1},cancel:()=>{next=null}});
  for(let i=0;i<60;i++){t=next.at;next.fn()}
  assert.deepEqual(seen.at(-1),[0,2408]);
  t+=120*5000+36;next.fn();
  assert.equal(seen.at(-1)[0],1);
  assert(next.at>t);
  clock.dispose();
});
test('GIF previews limit concurrent animations and release hidden or detached tiles',async()=>{
  const {animationPreviews}=await import('../public/gif.mjs');
  let updates,blocked=false,removed=0;
  class Observer {constructor(callback){updates=callback} observe(){} unobserve(){removed++}}
  const api=animationPreviews({document:{addEventListener(){}},Observer,Mutation:null,limit:2,blocked:()=>blocked});
  const tiles=[1,.5,.9].map(ratio=>({target:{isConnected:true},isIntersecting:true,intersectionRatio:ratio}));
  for(const {target} of tiles)api.watch(target,'animate','still');
  updates(tiles);
  assert.deepEqual(tiles.map(x=>x.target.src),['animate','still','animate']);
  tiles[0].target.isConnected=false;api.refresh();assert.equal(removed,1);
  assert.equal(tiles[1].target.src,'animate');
  blocked=true;api.refresh();assert.equal(tiles[2].target.src,'still');
});
test('a missing poster keeps its animated original eligible for a visible slot',async()=>{
  const {animationPreviews}=await import('../public/gif.mjs');
  let updates,blocked=false;
  class Observer {constructor(callback){updates=callback} observe(){} unobserve(){}}
  const api=animationPreviews({document:{addEventListener(){}},Observer,Mutation:null,limit:1,blocked:()=>blocked});
  const target={isConnected:true,removeAttribute(name){delete this[name]}};
  api.watch(target,'original','poster');
  assert.equal(api.missingStill(target),true);
  assert.equal(target.src,undefined);
  updates([{target,isIntersecting:true,intersectionRatio:1}]);
  assert.equal(target.src,'original');
  assert.equal(api.missingStill(target),false);
  blocked=true;api.refresh();assert.equal(target.src,undefined);
  blocked=false;api.refresh();assert.equal(target.src,'original');
});

test('feed cycle notifications include the final frame hold and exclude paused time',()=>{
  let time=0,run,loops=0;
  const clock=makeGifClock({delays:[100,200],draw(){},now:()=>time,schedule:fn=>{run=fn;return fn},cancel(){},onCycle:()=>loops++});
  time=100;run();time=150;clock.pause();time=500;clock.play();
  time=649;run();assert.equal(loops,0);
  time=650;run();assert.equal(loops,1);
  clock.setLoop(false);time=950;run();assert.equal(loops,2);
  clock.dispose();
});

test('WebP timing, static distinction and bounded frame rectangles',async()=>{
  const {webpTimeline}=await import('../public/gif.mjs');
  const chunk=(name,data)=>{const h=Buffer.alloc(8);h.write(name);h.writeUInt32LE(data.length,4);return Buffer.concat([h,data,Buffer.alloc(data.length%2)])};
  const file=(...chunks)=>chunk('RIFF',Buffer.concat([Buffer.from('WEBP'),...chunks]));
  const header=Buffer.alloc(10);header[0]=2;header[4]=9;header[7]=9;
  const frame=(delay,x=0)=>{const f=Buffer.alloc(16);f[12]=delay;f[0]=x;return chunk('ANMF',Buffer.concat([f,chunk('VP8L',Buffer.alloc(5))]))};
  const animation=()=>[chunk('VP8X',header),chunk('ANIM',Buffer.alloc(6))];
  assert.equal(webpTimeline(file(chunk('VP8 ',Buffer.alloc(16)))),null);
  const good=file(...animation(),frame(70),frame(180));
  assert.deepEqual(webpTimeline(good),{width:10,height:10,delays:[70,180]});
  assert.throws(()=>webpTimeline(good.subarray(0,-1)));
  assert.throws(()=>webpTimeline(file(...animation(),frame(70,6),frame(180))));
  header.fill(255,4);assert.throws(()=>webpTimeline(file(...animation(),frame(1),frame(2))));
});

test('a manual WebP seek drops a stale frame and releases both decoded frames',async()=>{
  const {webpFrames}=await import('../public/gif.mjs');
  const draws=[],released=[],jobs=[];
  class Stub{
    tracks={ready:Promise.resolve(),selectedTrack:{animated:true,frameCount:3}};
    decode({frameIndex:i}){return new Promise(resolve=>jobs.push(()=>resolve({image:{
      displayWidth:4,displayHeight:4,i,close(){released.push(i)}
    }})))}
    close(){released.push('decoder')}
  }
  const ctrl=new AbortController(),canvas={clearRect(){},drawImage(frame){draws.push(frame.i)}};
  const draw=await webpFrames([], {width:4,height:4,delays:[100,200,300]},ctrl.signal,assert.fail,Stub);
  draw(canvas,0);draw(canvas,1);draw(canvas,2);
  jobs.shift()();await Promise.resolve();
  jobs.shift()();await Promise.resolve();
  ctrl.abort();
  assert.deepEqual(draws,[2]);
  assert.deepEqual(released,[0,2,'decoder']);
});
