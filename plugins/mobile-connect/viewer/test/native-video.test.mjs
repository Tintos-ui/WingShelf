import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createMediaFeed} from '../public/media-feed.mjs';
import {nativeVideoBridge,videoClock,videoProblem,warmLocalVideo} from '../public/native-video.mjs';
import {createDom} from './dom-fixture.mjs';

function fixture(html='<html><body><div id="viewer"><div id="media"></div></div></body></html>'){
  const doc=createDom(html),create=doc.createElement;
  doc.createElement=tag=>Object.assign(create(tag),{ownerDocument:doc});
  const panel=doc.getElementById('media');
  panel.ownerDocument=doc;
  const messages=[],timers=new Set(),frames=new Set();
  class Observer {observe(){} disconnect(){}}
  const win={
    innerWidth:390,innerHeight:840,
    ResizeObserver:Observer,MutationObserver:Observer,requestAnimationFrame(fn){frames.add(fn);return fn},cancelAnimationFrame:fn=>frames.delete(fn),
    setTimeout:fn=>{timers.add(fn);return fn},clearTimeout:fn=>timers.delete(fn),
    addEventListener:(name,fn)=>doc.addEventListener(name,fn), removeEventListener:(name,fn)=>doc.removeEventListener(name,fn)
  };
  const bridge=nativeVideoBridge(win);
  const channel={postMessage:s=>messages.push(JSON.parse(s))};
  const attach=()=>doc.dispatch('message',{data:'wingshelf-video-v1',ports:[channel]});
  const receive=details=>channel.onmessage({data:JSON.stringify({session:messages.at(-1).session,
    play:false,frame:true,frames:1,position:80,duration:2000,seekable:true,...details})});
  const mount=(id='CLIP',fallback)=>bridge.mount(panel,{id,name:'clip'},{
    videoAutoplay:false,videoRate:1.75,videoLoop:true,videoMuted:true
  },fallback);
  return {doc,panel,messages,bridge,mount,attach,receive,timers,frames};
}

test('direct playback uses only scoped IDs and preserves controls across interruptions',()=>{
  const {doc,panel,messages,bridge,mount,attach,receive,timers}=fixture();
  assert.equal(mount(),null);
  attach();
  assert.equal(mount('../CLIP'),null);
  assert.equal(bridge.mount(panel,{id:'CLIP',localRestoredOnly:true},{}),null);
  assert.equal(messages.length,0);
  const active=mount(),first=messages[0];
  assert.equal(first.id,'CLIP');
  assert.equal(first.play,false);
  assert.equal(first.rate,1.75);
  assert.equal(first.loop,true);
  assert.equal(first.muted,true);
  assert.equal(first.w,160/390);
  assert.equal(doc.body.classList.contains('native-playing'),true);
  receive({position:0,muted:true});
  assert.equal(timers.size,0);
  panel.querySelector('.native-video-play').click();
  assert.equal(messages.at(-1).command,'play');
  receive({play:true,playing:true,frames:3,muted:true});
  assert.equal(panel.querySelector('.native-video').dataset.frames,'3');
  panel.querySelector('.native-video-mute').click();
  assert.equal(messages.at(-1).muted,false);
  const seek=panel.querySelector('.native-video-seek');
  seek.value='950';seek.oninput();seek.onchange();
  assert.equal(messages.at(-1).position,950);
  bridge.setActive(false);
  assert.equal(messages.at(-1).command,'stop');
  bridge.setActive(true);
  assert.equal(messages.at(-1).position,950);
  assert.equal(messages.at(-1).play,true);
  assert.notEqual(messages.at(-1).session,first.session);
  receive({session:first.session,error:'source'});
  assert.equal(timers.size,1);
  bridge.pause();
  assert.equal(messages.at(-1).command,'pause');
  active.dispose();
  assert.equal(timers.size,0);
  assert.equal(messages.at(-1).command,'stop');
  assert(!doc.body.classList.contains('native-playing'));
});

test('a late detail mount waits for foreground and unsupported audio never covers the picture',()=>{
  const {panel,messages,bridge,mount,attach,receive,timers}=fixture();
  attach();
  bridge.setActive(false);
  const active=mount();
  assert.equal(messages.length,0);
  assert.equal(timers.size,0);
  bridge.setActive(true);
  assert.equal(messages.at(-1).command,'open');
  const mute=panel.querySelector('.native-video-mute'),status=panel.querySelector('.native-video-message');
  receive({frame:false,muted:true,audioUnavailable:true});
  assert(!status.hidden);
  receive({muted:true,audioUnavailable:true});
  assert(status.hidden&&mute.disabled);
  assert.equal(mute.getAttribute('aria-label'),'Audio track unavailable');
  receive({muted:true,audioUnavailable:false});
  assert(status.hidden&&!mute.disabled);
  assert.equal(mute.getAttribute('aria-label'),'Unmute');
  active.dispose();
});

test('feed releases its decoder in background, restores only the same clip and forgets it on exit',async()=>{
  const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
  const {doc,messages,bridge,attach,receive,timers}=fixture(html);
  attach();
  const feed=createMediaFeed({
    document:doc,nativeVideo:bridge,storage:{getItem:()=>null},
    getPreferences:()=>({videoAutoplay:true,videoMuted:true,videoLoop:false,videoRate:1}),
    fetchRows:async ids=>ids.map(id=>({id,ext:'mp4'}))
  });
  const host=active=>{const pending=feed.setActive(active);bridge.setActive(active);return pending};
  await feed.open(['ONE','TWO']);
  const first=messages.at(-1);
  assert.equal(first.id,'ONE');
  receive({position:1210,play:false,muted:false});
  doc.hidden=true;doc.dispatch('visibilitychange');
  await host(false);
  assert.equal(messages.at(-1).command,'stop');
  assert.equal(timers.size,0);
  assert(!doc.querySelector('.native-video'));
  doc.hidden=false;doc.dispatch('visibilitychange');
  await host(true);
  const resumed=messages.at(-1);
  assert.notEqual(resumed.session,first.session);
  assert.equal(resumed.position,1210);
  assert.equal(resumed.play,false);
  assert.equal(resumed.muted,false);
  receive({session:first.session,error:'decoder'});
  assert(!doc.getElementById('feed-stream').querySelector('video'));
  // An HTML fallback also saves its own position, sound and playback intent.
  receive({error:'decoder'});
  const clip=doc.getElementById('feed-stream').querySelector('video');
  clip.currentTime=1.5;clip.muted=true;await clip.play();
  await host(false);
  assert(clip.paused);
  await host(true);
  assert.equal(messages.at(-1).position,1500);
  assert.equal(messages.at(-1).play,true);
  assert.equal(messages.at(-1).muted,true);
  await doc.getElementById('feed-next').click();
  assert.equal(messages.at(-1).id,'TWO');
  assert.equal(messages.at(-1).position,0);
  receive({position:945,muted:false});
  await host(false);feed.close();await host(true);
  await feed.open(['TWO']);
  assert.equal(messages.at(-1).position,0);
  assert.equal(messages.at(-1).play,true);
  feed.close();
});

test('retry and fallback keep failed transfers separate from decoder errors and reject late events',()=>{
  const {panel,messages,mount,attach,receive,timers,frames}=fixture();
  attach();
  let attempts=0,stops=0;
  const active=mount('CLIP',()=>{++attempts;return ()=>++stops});
  const {session}=messages[0];
  receive({error:'incomplete'});
  assert.equal(attempts,0);
  assert.match(panel.querySelector('.native-video-message').textContent,/incomplete/);
  panel.querySelector('.native-video-retry').click();
  assert.notEqual(messages.at(-1).session,session);
  receive({session,error:'decoder'});
  assert.equal(attempts,0);
  receive({error:'decoder'});
  receive({error:'decoder'});
  assert.equal(attempts,1);
  for(const frame of frames)frame();
  assert.equal(stops,0,'a pending layout cannot tear down the fallback');
  active.dispose();active.dispose();
  assert.equal(stops,1);
  assert.equal(timers.size,0);
  assert.match(videoProblem('source'),/unavailable/);
  assert.notEqual(videoProblem('unsupported'),videoProblem('format'));
  assert.equal(videoClock(3699000),'1:01:39');
});

test('the next offline clip warms one bounded range and cancels on swipe',async()=>{
  let task=null,request=null,reads=0;
  const win={
    location:{hostname:'10.0.2.2'},document:{hidden:false},
    setTimeout:fn=>{task=fn;return 7},clearTimeout:token=>{assert.equal(token,7);task=null},
    async fetch(url,options){
      request={url,...options};
      return {status:206,headers:{get:()=> '51820'},arrayBuffer:()=>++reads};
    }
  };
  const row={id:'CLIP'};
  assert(!warmLocalVideo(win,row));
  win.location.hostname='offline-synthetic.eagle.invalid';
  assert(!warmLocalVideo(win,{id:'../bad'}));
  const stop=warmLocalVideo(win,row);
  assert(!request);
  stop();assert(!task);
  const cancel=warmLocalVideo(win,row);
  await task();
  assert.equal(request.url,'/api/media/CLIP');
  assert.equal(request.headers.Range,'bytes=0-196607');
  assert.equal(reads,1);
  cancel();assert(request.signal.aborted);
});

test('feed lets music span swipes, silences the next clip and releases music on close',async()=>{
  const html=await readFile(new URL('../public/index.html',import.meta.url),'utf8');
  const {doc,messages,bridge,attach,receive}=fixture(html);
  attach();
  const feed=createMediaFeed({document:doc,nativeVideo:bridge,getPreferences:()=>({videoMuted:false,videoLoop:true}),
    fetchRows:async ids=>ids.map(id=>({id,ext:'mp4'}))});
  await feed.open(['ONE','TWO','THREE']);
  receive({music:true});
  await doc.getElementById('feed-next').click();
  assert.equal(messages.at(-1).muted,true);
  assert(!messages.some(m=>m.command==='music-stop'));
  const end=doc.getElementById('feed-until-end');
  end.checked=true;end.onchange();
  doc.getElementById('feed-auto').click();
  assert.equal(messages.at(-1).command,'loop');
  receive({ended:true,muted:true});
  assert.equal(doc.getElementById('feed-dialog').dataset.active,'THREE');
  receive({music:false}); // A paused playlist still owns a native player.
  feed.close();
  assert(messages.some(m=>m.command==='music-stop'));
});

test('detail zoom coalesces pan into layout without scaling controls or persisting to another item',()=>{
  const {bridge,attach,mount,panel,messages,frames}=fixture();
  attach();mount();
  panel.querySelector(".native-video").isConnected=true;
  const flush=()=>{for(const fn of frames){frames.delete(fn);fn()}};
  flush();
  const before=messages.length;
  bridge.zoom(panel,{scale:1.5,x:5,y:0});
  bridge.zoom(panel,{scale:2,x:40,y:-45});
  flush();
  assert.equal(messages.length,before+1);
  const box=messages.at(-1);
  assert.equal(box.command,'layout');
  assert.equal(box.scale,2);
  assert.equal(box.panX,.25);assert.equal(box.panY,-.25);
  assert.equal(box.w,160/390);assert.equal(box.h,180/840);
  panel.querySelector('.native-video-play').click();
  assert.equal(messages.at(-1).command,'play');
  mount('NEXT');
  assert.equal(messages.at(-1).scale,1);
  assert.equal(messages.at(-1).panX,0);
});
