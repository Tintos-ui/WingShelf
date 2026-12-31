import {parseGif,makeGifCompositor,webpTimeline} from '/viewer/gif.mjs'
import {plan} from './core.mjs'
const spec={bytes:64000,pixels:320*240,frames:240,work:240*320*240}
export const ids=['A.png','B.jpg','pulse.gif','loop.webp','avc.mp4','vp9.webm']
function check(ok){if(!ok)throw Error('Decoder unavailable or frame exceeds the sample budget.')}
function canvas(w,h){
  const c=document.createElement('canvas');c.width=w;c.height=h
  return c.getContext('2d',{willReadFrequently:true})
}
function grab(image,w,h,side,ms){
  check(w*h>0&&w*h<=spec.pixels)
  const scale=Math.min(1,side/Math.max(w,h))
  const ctx=canvas(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)))
  ctx.drawImage(image,0,0,ctx.canvas.width,ctx.canvas.height)
  return {canvas:ctx.canvas,ms}
}
function event(video,name,signal){
  return new Promise((resolve,reject)=>{
    const end=()=>{
      video.removeEventListener(name,done);video.removeEventListener('error',fail)
      signal.removeEventListener('abort',fail)
    }
    function done(){end();resolve()}
    function fail(){end();reject(Error('Playback or seek unavailable.'))}
    signal.throwIfAborted()
    signal.addEventListener('abort',fail,{once:true})
    video.addEventListener(name,done)
    video.addEventListener('error',fail)
  })
}
export async function sample(id,p,signal){
  check(ids.includes(id))
  const response=await fetch('/'+(id==='A.png'||id==='B.jpg'||id==='loop.webp'?'tagger/':'diagnostics/')+id,{signal})
  check(response.ok)
  const bytes=await response.arrayBuffer()
  check(bytes.byteLength<=spec.bytes)
  signal.throwIfAborted()
  const part=id.split('.')[1],out=[]
  if(part==='gif'){
    const info=parseGif(bytes,spec),draw=makeGifCompositor(info)
    const ctx=canvas(info.width,info.height)
    for(const {index,ms} of plan(info.frames.map(f=>f.delay),p.frames)){
      signal.throwIfAborted()
      ctx.putImageData(new ImageData(draw.render(index),info.width,info.height),0,0)
      out.push(grab(ctx.canvas,info.width,info.height,p.side,ms))
    }
  }else if(part==='webp'){
    const info=webpTimeline(bytes,spec)
    check(info&&globalThis.ImageDecoder)
    const decoder=new ImageDecoder({data:bytes,type:'image/webp',preferAnimation:true})
    const abort=()=>decoder.close()
    signal.addEventListener('abort',abort,{once:true})
    try{
      await decoder.tracks.ready
      check(decoder.tracks.selectedTrack?.frameCount===info.delays.length)
      for(const {index,ms} of plan(info.delays,p.frames)){
        signal.throwIfAborted()
        const {image}=await decoder.decode({frameIndex:index})
        try{out.push(grab(image,image.displayWidth,image.displayHeight,p.side,ms))}finally{image.close()}
      }
    }finally{signal.removeEventListener('abort',abort);if(!signal.aborted)decoder.close()}
  }else if(part==='mp4'||part==='webm'){
    const v=document.createElement('video'),url=URL.createObjectURL(new Blob([bytes],{type:'video/'+part}))
    v.muted=true;v.playsInline=true;v.preload='auto'
    try{
      const loading=event(v,'loadeddata',signal);v.src=url;await loading
      for(const {ms} of plan(Math.round(v.duration*1000),p.frames)){
        const seeking=event(v,'seeked',signal);v.currentTime=ms/1000;await seeking
        out.push(grab(v,v.videoWidth,v.videoHeight,p.side,ms))
      }
    }finally{v.removeAttribute('src');v.load();URL.revokeObjectURL(url)}
  }else{
    const bitmap=await createImageBitmap(new Blob([bytes]))
    try{out.push(grab(bitmap,bitmap.width,bitmap.height,p.side,0))}finally{bitmap.close()}
  }
  signal.throwIfAborted()
  return out
}
