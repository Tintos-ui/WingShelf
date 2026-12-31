// Local GIF87a/GIF89a reader. No native ImageDecoder, worker, remote service,
// or secure-context requirement. Compressed frames are retained, not an array
// of full-size RGBA bitmaps. Bounds protect mobile memory and decode time.
export const gifLimits=Object.freeze({bytes:48*1024*1024,pixels:4_194_304,frames:2400,work:480_000_000});
const bad=()=>{throw Error('GIF is corrupt or uses an unsupported format.')};
const limit=()=>{throw Error('GIF exceeds the memory limit for frame controls.')};
export function parseGif(input,limits=gifLimits){
  const b=input instanceof Uint8Array?input:new Uint8Array(input);let p=0;
  if(b.length>limits.bytes)limit();
  const take=n=>{if(p+n>b.length)bad();const v=b.subarray(p,p+n);p+=n;return v};
  const u8=()=>take(1)[0],u16=()=>{const v=take(2);return v[0]|v[1]<<8};
  const chars=a=>String.fromCharCode(...a);
  if(!['GIF87a','GIF89a'].includes(chars(take(6))))bad();
  const width=u16(),height=u16();if(!width||!height)bad();if(width*height>limits.pixels)limit();
  const packed=u8(),bg=u8();u8();
  const palette=p=>take(3*(2<<(p&7)));
  const global=packed&128?palette(packed):null;
  // Retain subblocks as views of the original compressed source.
  let blockCount=0;
  const blocks=()=>{const out=[];let n;while((n=u8())){if(++blockCount>350_000)limit();out.push(take(n))}return out};
  let gce={delay:100,transparent:null,disposal:0},work=0,loops=null;
  const frames=[];
  while(p<b.length){
    const tag=u8();if(tag===0x3b)break;
    if(tag===0x21){
      const ext=u8();
      if(ext===0xf9){
        if(u8()!==4)bad();
        const flags=u8(),delay=u16(),transparent=u8();if(u8()!==0)bad();
        gce={delay:delay<=1?100:delay*10,transparent:flags&1?transparent:null,disposal:(flags>>2)&7};
      }else if(ext===0xff){
        const n=u8(),app=chars(take(n)),data=blocks();
        if((app==='NETSCAPE2.0'||app==='ANIMEXTS1.0')&&data[0]?.length>=3&&data[0][0]===1)loops=data[0][1]|data[0][2]<<8;
      }else{
        blocks();
        if(ext===0x01)gce={delay:100,transparent:null,disposal:0};
      }
    }else if(tag===0x2c){
      const x=u16(),y=u16(),w=u16(),h=u16(),flags=u8();
      if(!w||!h||x+w>width||y+h>height)bad();
      work+=w*h;if(work>limits.work||frames.length>=limits.frames)limit();
      const colors=flags&128?palette(flags):global;if(!colors)bad();
      const minCodeSize=u8();if(minCodeSize<2||minCodeSize>8)bad();
      const data=blocks();if(!data.length)bad();
      frames.push({x,y,w,h,interlaced:!!(flags&64),colors,minCodeSize,data,...gce});
      gce={delay:100,transparent:null,disposal:0};
    }else bad();
  }
  if(!frames.length)bad();
  const background=global&&bg*3+2<global.length?[global[bg*3],global[bg*3+1],global[bg*3+2],255]:[0,0,0,0];
  return {width,height,frames,background,backgroundIndex:bg,loops};
}
// GIF LZW: clear/end codes, 12-bit dictionary, least-significant-bit first.
export function decodeIndices(frame,scratch={}){
  const {minCodeSize,data,w,h,interlaced}=frame,expected=w*h;
  const clear=1<<minCodeSize,end=clear+1;
  const prefix=scratch.prefix??=new Uint16Array(4096),suffix=scratch.suffix??=new Uint8Array(4096);
  const stack=scratch.stack??=new Uint8Array(4097);
  if(!scratch.out||scratch.out.length<expected)scratch.out=new Uint8Array(expected);
  const out=scratch.out.subarray(0,expected);
  for(let i=0;i<clear;i++)suffix[i]=i;
  let block=0,byte=0,bits=0,acc=0,size=minCodeSize+1,next=end+1,old=-1,first=0,pos=0;
  function readCode(){
    while(bits<size){
      while(block<data.length&&byte===data[block].length){block++;byte=0}
      if(block===data.length)return -1;
      acc|=data[block][byte++]<<bits;bits+=8;
    }
    const n=acc&((1<<size)-1);acc>>>=size;bits-=size;return n;
  }
  for(;;){
    let code=readCode();if(code===-1||code===end)break;
    if(code===clear){size=minCodeSize+1;next=end+1;old=-1;continue}
    const input=code;let top=0;
    if(code===next&&old!==-1){stack[top++]=first;code=old}
    else if(code>=next)bad();
    while(code>=clear){
      if(code<=end||code>=next||top>=4096)bad();
      stack[top++]=suffix[code];code=prefix[code];
    }
    first=suffix[code];stack[top++]=first;
    while(top){if(pos>=expected)bad();out[pos++]=stack[--top]}
    if(old!==-1&&next<4096){
      prefix[next]=old;suffix[next]=first;next++;
      if(next===(1<<size)&&size<12)size++;
    }
    old=input;
  }
  if(pos!==expected)bad();
  if(!interlaced)return out;
  if(!scratch.ordered||scratch.ordered.length<expected)scratch.ordered=new Uint8Array(expected);
  const ordered=scratch.ordered.subarray(0,expected);let row=0;
  for(const [start,step] of [[0,8],[4,8],[2,4],[1,2]])for(let y=start;y<h;y+=step)ordered.set(out.subarray(row*w,++row*w),y*w);
  return ordered;
}
// Compose frames with transparency, local palettes and disposal 2/3.
// Retain the logical screen plus a disposal patch and a small bounded seek cache.
export function makeGifCompositor(gif){
  const {width,height,frames,background}=gif;
  const rgba=new Uint8ClampedArray(width*height*4),scratch={};
  let current=-1,restore=null,checkpointBytes=0;
  const checkpoints=new Map(),checkpointLimit=20*1024*1024;
  const fill=(f,color)=>{
    for(let y=f.y;y<f.y+f.h;y++)for(let x=f.x;x<f.x+f.w;x++){
      const i=(y*width+x)*4;rgba[i]=color[0];rgba[i+1]=color[1];rgba[i+2]=color[2];rgba[i+3]=color[3];
    }
  };
  const backdrop=f=>f.transparent!==null?[0,0,0,0]:background;
  function patch(f){
    const n=f.w*f.h*4;
    if(!scratch.patch||scratch.patch.length<n)scratch.patch=new Uint8ClampedArray(n);
    const copy=scratch.patch.subarray(0,n);
    for(let y=0;y<f.h;y++){const start=((f.y+y)*width+f.x)*4;copy.set(rgba.subarray(start,start+f.w*4),y*f.w*4)}
    return copy;
  }
  function restorePatch(f,copy){
    for(let y=0;y<f.h;y++){const start=((f.y+y)*width+f.x)*4;rgba.set(copy.subarray(y*f.w*4,(y+1)*f.w*4),start)}
  }
  function remember(){
    if(current===0||current%16!==0||checkpoints.has(current))return;
    const size=rgba.byteLength+(restore?.byteLength||0);
    if(size>checkpointLimit)return;
    while(checkpointBytes+size>checkpointLimit||checkpoints.size>=12){
      const key=checkpoints.keys().next().value,old=checkpoints.get(key);
      checkpointBytes-=old.size;checkpoints.delete(key);
    }
    checkpoints.set(current,{pixels:rgba.slice(),restore:restore?.slice()??null,size});checkpointBytes+=size;
  }
  function reset(){
    current=-1;restore=null;fill({x:0,y:0,w:width,h:height},backdrop(frames[0]));
  }
  function next(){
    if(current>=0){
      const prev=frames[current];
      if(prev.disposal===2)fill(prev,backdrop(prev));
      else if(prev.disposal===3&&restore)restorePatch(prev,restore);
    }
    const f=frames[++current];restore=f.disposal===3?patch(f):null;
    const indices=decodeIndices(f,scratch);
    for(let y=0;y<f.h;y++)for(let x=0;x<f.w;x++){
      const ci=indices[y*f.w+x];if(ci===f.transparent)continue;
      const i=((f.y+y)*width+f.x+x)*4,c=ci*3;if(c+2>=f.colors.length)bad();
      rgba[i]=f.colors[c];rgba[i+1]=f.colors[c+1];rgba[i+2]=f.colors[c+2];rgba[i+3]=255;
    }
    remember();
  }
  reset();
  return {render(index){
    if(!Number.isInteger(index)||index<0||index>=frames.length)bad();
    if(index<current){
      let nearest=-1;for(const k of checkpoints.keys())if(k<=index&&k>nearest)nearest=k;
      if(nearest>=0){const cp=checkpoints.get(nearest);rgba.set(cp.pixels);restore=cp.restore;current=nearest}
      else reset();
    }
    while(current<index)next();
    return rgba;
  }};
}
// Separate, injectable frame clock. Pausing never redraws a frame.
export function makeGifClock({delays,draw,onCycle=()=>{},onChange=()=>{},onError=()=>{},now=()=>performance.now(),schedule=(fn,ms)=>setTimeout(fn,ms),cancel=id=>clearTimeout(id),rate=1,loop=true,autoplay=true}){
  let index=0,playing=false,disposed=false,timer=null,remaining=delays[0],deadline=0;
  const notify=()=>onChange({index,total:delays.length,playing,rate,loop});
  function clear(){if(timer!==null)cancel(timer);timer=null}
  // Absolute deadlines avoid adding decode and UI work to every frame.
  const cycle=delays.reduce((sum,n)=>sum+n,0);
  function arm(reset=true){
    clear();if(!playing||disposed)return;
    const time=now();
    if(reset)deadline=time+remaining/rate;
    timer=schedule(tick,Math.max(1,deadline-time));
  }
  function tick(){
    timer=null;if(!playing||disposed)return;
    const time=now(),before=index;
    if(time<deadline){arm(false);return}
    // Avoid a burst of callbacks after sleep. The compositor applies intermediate
    // disposal patches before drawing the one frame that is due.
    if(loop&&cycle>0)deadline+=Math.floor((time-deadline)*rate/cycle)*cycle/rate;
    for(let n=0;n<delays.length&&time>=deadline;n++){
      if(index===delays.length-1){onCycle();if(disposed)return}
      if(index===delays.length-1&&!loop){playing=false;remaining=0;break}
      index=(index+1)%delays.length;
      deadline+=delays[index]/rate;
    }
    try{if(playing||index!==before)draw(index)}catch(e){playing=false;notify();onError(e);return}
    if(playing)remaining=Math.max(0,(deadline-now())*rate);
    notify();arm(false);
  }
  function pause(){if(!playing)return;remaining=Math.max(0,(deadline-now())*rate);playing=false;clear();notify()}
  function play(){
    if(disposed||playing||delays.length<2)return;
    if(remaining<=0){if(index===delays.length-1&&!loop){index=0;draw(index)}remaining=delays[index]}
    playing=true;notify();arm();
  }
  draw(index);if(autoplay)play();else notify();
  return {play,pause,toggle:()=>playing?pause():play(),step(dir){
    if(disposed)return;pause();index=loop?(index+dir+delays.length)%delays.length:Math.max(0,Math.min(delays.length-1,index+dir));draw(index);remaining=delays[index];notify();
  },setRate(value){
    if(!Number.isFinite(value)||value<.25||value>2)return;
    if(playing)remaining=Math.max(0,(deadline-now())*rate);
    rate=value;notify();if(playing)arm();
  },setLoop(value){loop=!!value;notify()},dispose(){disposed=true;playing=false;clear()},get playing(){return playing}};
}
export async function fetchGif(url,{signal,fetcher=fetch,max=gifLimits.bytes}={}){
  const response=await fetcher(url,{signal});
  if(!response.ok)throw Error('Could not load GIF.');
  if(Number(response.headers.get('content-length'))>max)limit();
  if(!response.body){const data=await response.arrayBuffer();if(data.byteLength>max)limit();return data}
  const reader=response.body.getReader(),chunks=[];let size=0;
  try{
    while(true){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>max){await reader.cancel();limit()}chunks.push(value)}
  }finally{reader.releaseLock()}
  const data=new Uint8Array(size);let offset=0;for(const c of chunks){data.set(c,offset);offset+=c.length}return data;
}


// Use stills for off-screen gallery tiles, keeping only the most visible animations.
export function animationPreviews({document,blocked,limit=4,Observer=globalThis.IntersectionObserver,Mutation=globalThis.MutationObserver}){
  const entries=new Map();
  function refresh(){
    if(!entries.size)return;
    const visible=[];
    for(const [image,item] of entries){
      if(!image.isConnected){observer?.unobserve(image);entries.delete(image);continue}
      if(item.ratio>0)visible.push([image,item]);
    }
    const playing=new Set(document.hidden||blocked()?[]:
      visible.sort((a,b)=>b[1].ratio-a[1].ratio).slice(0,limit).map(pair=>pair[0]));
    for(const [image,item] of entries){
      const url=playing.has(image)?item.animation:item.still;
      if(item.current!==url){
        item.current=url;
        if(url)image.src=url;
        else image.removeAttribute('src');
      }
    }
  }
  const observer=Observer?new Observer(changes=>{
    for(const update of changes){
      const item=entries.get(update.target);
      if(item)item.ratio=update.isIntersecting?update.intersectionRatio:0;
    }
    refresh();
  },{threshold:[0,.01,.25,.5,.75,1]}):null;
  if(observer){
    document.addEventListener('visibilitychange',refresh);
    if(Mutation)new Mutation(refresh).observe(document.body,{subtree:true,childList:true,attributes:true,attributeFilter:['open']});
  }
  return {watch(image,animation,still){
    if(!observer){image.src=animation;return}
    entries.set(image,{animation,still,current:still,ratio:0});
    image.src=still;observer.observe(image);
  },missingStill(image){
    const item=entries.get(image);
    // Eagle may have an animated original without a static thumbnail.
    // Keep it eligible for a visible playback slot without retrying a failed poster.
    if(!item||!item.still||item.current!==item.still)return false;
    item.still='';
    refresh();
    return true;
  },refresh};
}

// Inspect the container before allocating a canvas. The platform decoder handles
// VP8/VP8L, blending and disposal. Static WebP keeps its ordinary image path.
export function webpTimeline(input,limits=gifLimits){
  const b=input instanceof Uint8Array?input:new Uint8Array(input);
  const fail=()=>{throw Error('Invalid or oversized WebP animation.')};
  const tag=p=>String.fromCharCode(...b.subarray(p,p+4));
  const u24=p=>b[p]+256*b[p+1]+65536*b[p+2];
  const u32=p=>u24(p)+16777216*b[p+3];
  if(b.length<20||b.length>limits.bytes||tag(0)!=='RIFF'||tag(8)!=='WEBP'||u32(4)!==b.length-8)fail();
  if(tag(12)!=='VP8X')return null;
  if(u32(16)!==10||b.length<30)fail();
  if(!(b[20]&2))return null;
  const width=u24(24)+1,height=u24(27)+1,pixels=width*height,delays=[];
  if(width>16384||height>16384||pixels>limits.pixels)fail();
  let animation=false,chunks=0;
  for(let p=30;p<b.length;){
    if(p+8>b.length||++chunks>limits.frames*2+32)fail();
    const kind=tag(p),len=u32(p+4),q=p+8;
    p=q+len+(len%2);
    if(p>b.length||kind==='VP8X')fail();
    if(kind==='ANIM'){
      if(animation||len!==6)fail();
      animation=true;
    }
    if(kind!=='ANMF')continue;
    if(!animation||len<24||u24(q)*2+u24(q+6)+1>width||u24(q+3)*2+u24(q+9)+1>height)fail();
    const delay=u24(q+12);
    delays.push(delay<11?100:delay);
    if(delays.length>limits.frames||delays.length*pixels>limits.work)fail();
  }
  if(!delays.length)fail();
  return delays.length===1?null:{width,height,delays};
}

// One outstanding decode, one replaceable target. Closing the decoder discards
// queued work when a slide disappears. Never keep decoded frames in JS.
export async function webpFrames(bytes,info,signal,onError,Decoder=globalThis.ImageDecoder){
  if(!Decoder)throw Error('WebP frame controls need ImageDecoder.');
  signal.throwIfAborted();
  const decoder=new Decoder({type:'image/webp',data:bytes,preferAnimation:true});
  let closed=false,pending=false,wanted=null;
  function close(){
    if(closed)return;
    closed=true;wanted=null;signal.removeEventListener('abort',close);decoder.close();
  }
  signal.addEventListener('abort',close,{once:true});
  try{
    await decoder.tracks.ready;
    signal.throwIfAborted();
    const track=decoder.tracks.selectedTrack;
    if(!track?.animated||track.frameCount!==info.delays.length)throw Error('Unsupported WebP frame sequence.');
  }catch(e){close();throw e}
  async function paint(ctx,playing){
    pending=true;
    try{
      while(!closed&&wanted!==null){
        const frameIndex=wanted;wanted=null;
        const {image}=await decoder.decode({frameIndex});
        try{
          if(closed)break;
          if(wanted!==null&&!playing())continue;
          if(image.displayWidth!==info.width||image.displayHeight!==info.height)throw Error('WebP canvas mismatch.');
          ctx.clearRect(0,0,info.width,info.height);
          ctx.drawImage(image,0,0);
        }finally{image.close()}
      }
    }catch(e){if(!closed){close();onError(e)}}finally{pending=false}
  }
  return (ctx,index,playing=()=>false)=>{if(!closed){wanted=index;if(!pending)void paint(ctx,playing)}};
}
