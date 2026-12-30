// The Android host sends a private MessagePort to the paired or offline origin.
// Older hosts and browser-only sessions keep the standard HTML media element.
export function videoProblem(reason){
  return ({
    source:'Video unavailable. Check the original or reconnect to Eagle.',
    incomplete:'The video appears incomplete. Check the original before downloading it again.',
    unsupported:'This device has no compatible decoder for the video track.',
    'no-video':'No playable video track was found.',
    format:'The player could not read this container. Check the original file.',
    decoder:'The decoder stopped while reading the video.'
  })[reason]||'Playback stopped unexpectedly.';
}

export function videoClock(ms){
  const n=Math.max(0,Math.floor(ms/1000))||0,seconds=String(n%60).padStart(2,'0');
  return n>=3600?Math.floor(n/3600)+':'+String(Math.floor(n/60)%60).padStart(2,'0')+':'+seconds:
    Math.floor(n/60)+':'+seconds;
}

// Warm at most 192 KiB of the next *offline* original in the OS file cache.
// The producer is OfflineResources. Never fetch an Eagle item in the background
// or start a second player. A fast swipe cancels both the idle timer and read.
export function warmLocalVideo(win,row){
  if(!win?.location?.hostname?.endsWith('.eagle.invalid')||row.localRestoredOnly||
     !/^[a-zA-Z0-9_-]{1,100}$/.test(row.id)||win.navigator?.connection?.saveData)return;
  const abort=new AbortController();
  const idle=win.setTimeout(async()=>{
    if(abort.signal.aborted||win.document.hidden)return;
    try{
      const response=await win.fetch('/api/media/'+row.id,{
        headers:{Range:'bytes=0-196607'},signal:abort.signal,priority:'low',redirect:'error'
      });
      const length=Number(response.headers.get('content-length'));
      if(response.status===206&&length>0&&length<=196608)await response.arrayBuffer();
      else await response.body?.cancel();
    }catch{/* Warm-up is optional. Playback always reopens the current original. */}
  },380);
  return ()=>{win.clearTimeout(idle);abort.abort()};
}

export function nativeVideoBridge(win){
  let musicSession=false,music=false,port=null,current=null,sequence=0,foreground=true;
  win?.addEventListener?.('message',event=>{
    if(port||event.data!=='wingshelf-video-v1'||event.ports?.length!==1)return;
    port=event.ports[0];
    port.onmessage=({data})=>{
      let value;
      try{value=JSON.parse(data)}catch{return}
      if(typeof value?.music==='boolean'){
        musicSession=true;
        music=value.music;
        const browserClip=music&&win.document?.querySelector('#feed-stream video');
        if(browserClip)browserClip.muted=true;
        return;
      }
      if(current&&value?.session===current.session)current.receive(value);
    };
  });

  function mount(panel,row,preferences,fallback,resume,onEnd){
    if(!port||row.localRestoredOnly||!/^[a-zA-Z0-9_-]{1,100}$/.test(row.id))return null;
    current?.dispose();
    const document=panel.ownerDocument,feed=panel.closest('#feed-dialog');
    const make=(tag,cls,label)=>{
      const element=document.createElement(tag);
      element.className=cls;
      if(tag==='button')element.type='button';
      if(label)element.setAttribute('aria-label',label);
      return element;
    };
    const surface=make('div','native-video',row.name||'Video');
    surface.dataset.nativeVideo='media3';
    surface.setAttribute('role','group');
    const controls=make('div','native-video-controls');
    const play=make('button','native-video-play','Play');
    const mute=make('button','native-video-mute','Mute');
    const seek=make('input','native-video-seek','Seek');
    seek.type='range';seek.min='0';seek.step='1';seek.max='0';seek.value='0';seek.disabled=true;
    const time=make('span','native-video-time');
    time.textContent='0:00';
    const message=make('div','native-video-message');
    message.setAttribute('role','status');
    message.textContent='Loading video…';
    const retry=make('button','native-video-retry');
    retry.textContent='Retry';
    controls.append(play,seek,time,mute);
    surface.append(controls,message);
    panel.replaceChildren(surface);

    let desired=resume?.play??!!preferences.videoAutoplay,muted=resume?.muted??!!preferences.videoMuted;
    let position=resume?.position??0,seeking=false,pausedByHost=!foreground,failed=false,disposed=false,raf=0,timeout=0;
    let audioUnavailable=false;
    let fallbackStop=null;
    const owner=feed||document.getElementById('viewer');
    let looping=!!preferences.videoLoop;
    function setLoop(loop){if(!!loop!==looping){looping=!!loop;post('loop',{loop:looping})}}
    let zoom={scale:1,x:0,y:0};
    function setZoom(value){
      if(feed||failed||disposed)return;
      zoom=value;
      reposition();
    }
    const state={setZoom,setLoop,session:0,receive,dispose,pause,activate,panel,snapshot:()=>({position,play:desired,muted})};
    current=state;
    function post(command,data={}){
      if(disposed||current!==state)return;
      port.postMessage(JSON.stringify({command,session:state.session,...data}));
    }
    function geometry(){
      const r=surface.getBoundingClientRect(),width=Math.max(1,win.innerWidth),height=Math.max(1,win.innerHeight);
      const cover=feed?feed.dataset.fit==='cover':owner.classList.contains('fit-cover');
      const box={x:r.left/width,y:r.top/height,w:r.width/width,h:r.height/height,cover};
      if(!feed)Object.assign(box,{scale:zoom.scale,panX:zoom.x/Math.max(1,r.width),panY:zoom.y/Math.max(1,r.height)});
      return box;
    }
    function reposition(){
      if(raf||disposed||failed||pausedByHost)return;
      raf=win.requestAnimationFrame(()=>{
        raf=0;
        if(disposed||failed||pausedByHost)return;
        if(!surface.isConnected){dispose();return}
        const box=geometry();
        if((box.y+box.h<=0||box.y>=1)&&desired)pause();
        post('layout',box);
      });
    }
    const resize=new win.ResizeObserver(reposition);
    resize.observe(surface);
    const observer=new win.MutationObserver(reposition);
    observer.observe(owner,{attributes:true,attributeFilter:feed?['data-fit']:['class']});
    const track=panel.closest('.slide-track');
    if(track)observer.observe(track,{attributes:true,attributeFilter:['style','class']});
    document.addEventListener('scroll',reposition,true);
    win.addEventListener('resize',reposition);
    const setIcon=(button,text,label)=>{
      if(button.textContent!==text)button.textContent=text;
      if(button.getAttribute('aria-label')!==label)button.setAttribute('aria-label',label);
    };
    function icons(){
      setIcon(play,desired?'Ⅱ':'▶',desired?'Pause':'Play');
      if(mute.dataset.muted!==String(muted)||mute.disabled!==audioUnavailable){
        mute.disabled=audioUnavailable;
        mute.dataset.muted=String(muted);
        mute.setAttribute('aria-label',audioUnavailable?'Audio track unavailable':muted?'Unmute':'Mute');
        mute.title=audioUnavailable?'Audio track unavailable':muted?'Sound off':'Sound on';
        const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
        svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('width','22');svg.setAttribute('height','22');
        svg.setAttribute('aria-hidden','true');
        const path=document.createElementNS(svg.namespaceURI,'path');
        path.setAttribute('d','M3 9h4l5-4v14l-5-4H3z '+(muted||audioUnavailable?'M16 9l6 6m0-6l-6 6':'M16 8q4 4 0 8M19 5q7 7 0 14'));
        path.setAttribute('stroke','currentColor');path.setAttribute('stroke-width','1.75');
        path.setAttribute('fill','none');path.setAttribute('stroke-linejoin','round');
        svg.append(path);mute.replaceChildren(svg);
      }
    }
    function open(){
      failed=false;seeking=false;audioUnavailable=false;
      state.session=++sequence;
      surface.dataset.frame='false';
      controls.hidden=false;
      message.textContent='Loading video…';
      message.hidden=false;
      document.body.classList.add('native-playing');
      icons();
      post('open',{id:row.id,position,play:desired,muted,loop:looping,rate:preferences.videoRate,...geometry()});
      reposition();
      win.clearTimeout(timeout);
      timeout=win.setTimeout(()=>showError('player'),18000);
    }
    function showError(reason){
      if(disposed||pausedByHost||failed)return;
      failed=true;
      win.clearTimeout(timeout);
      post('stop');
      document.body.classList.remove('native-playing');
      surface.dataset.playing='false';
      // Try the existing HTML decoder once if Media3 could not read the file.
      // Connection, permission and transfer failures must remain explicit.
      if(fallback&&['format','decoder','unsupported','player','no-video'].includes(reason)){
        fallbackStop=fallback({position,play:desired,muted,reason});
        return;
      }
      controls.hidden=true;
      message.hidden=false;
      message.textContent=videoProblem(reason);
      message.append(retry);
    }
    function receive(value){
      if(disposed||failed||pausedByHost)return;
      if(value.error){showError(value.error);return}
      if(value.ended&&onEnd?.())return;
      desired=value.play;
      muted=value.muted;
      audioUnavailable=!!value.audioUnavailable;
      icons();
      for(const field of ['frame','frames','playing','position','width','height','muted','loop'])
        surface.dataset[field]=String(value[field]);
      if(value.frame){
        win.clearTimeout(timeout);
        message.hidden=true;
      }
      if(!seeking){
        position=value.position;
        seek.max=String(value.duration);
        seek.value=String(position);
        seek.disabled=!value.seekable||!value.duration;
        time.textContent=videoClock(position)+' / '+videoClock(value.duration);
      }
    }
    function pause(){
      desired=false;
      if(failed)panel.querySelector('video')?.pause();
      else {icons();post('pause')}
    }
    function activate(active){
      if(active===!pausedByHost||disposed)return;
      pausedByHost=!active;
      if(failed){pause();return}
      if(active){open();return}
      win.clearTimeout(timeout);
      post('stop');
      surface.dataset.playing='false';
    }
    function dispose(){
      if(disposed)return;
      post('stop');
      disposed=true;
      surface.dataset.playing='false';
      win.clearTimeout(timeout);
      if(raf)win.cancelAnimationFrame(raf);
      resize.disconnect();observer.disconnect();
      document.removeEventListener('scroll',reposition,true);
      win.removeEventListener('resize',reposition);
      fallbackStop?.();
      if(current===state){current=null;document.body.classList.remove('native-playing')}
    }
    play.onclick=()=>{desired=!desired;icons();post(desired?'play':'pause')};
    mute.onclick=()=>{muted=!muted;icons();post('mute',{muted})};
    seek.oninput=()=>{seeking=true;time.textContent=videoClock(Number(seek.value))+' / '+videoClock(Number(seek.max))};
    seek.onchange=()=>{seeking=false;position=Number(seek.value);post('seek',{position})};
    seek.onpointercancel=seek.onblur=()=>{seeking=false};
    retry.onclick=open;
    if(foreground)open();
    return state;
  }
  return {
    mount,
    get connected(){return !!port},
    get music(){return music},
    stopMusic(){if(!musicSession)return;musicSession=music=false;port?.postMessage(JSON.stringify({command:'music-stop',session:1}))},
    warm(row){return port?warmLocalVideo(win,row):null},
    zoom(panel,value){if(current?.panel===panel)current.setZoom(value)},
    clear(panel){if(current?.panel===panel)current.dispose()},
    pause(){current?.pause()},
    setActive(active){foreground=!!active;current?.activate(foreground)}
  };
}
