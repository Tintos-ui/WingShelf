// Device-independent swipe decisions; kept separate for regression tests.
export function gestureAxis(dx,dy,threshold=8){
  if(Math.max(Math.abs(dx),Math.abs(dy))<threshold)return null;
  if(Math.abs(dx)>Math.abs(dy)*1.25)return 'horizontal';
  if(Math.abs(dy)>Math.abs(dx)*1.1)return 'vertical';
  return null;
}
export function dragOffset(dx,width,canPrev,canNext){
  const limit=Math.max(1,width);
  const x=Math.min(limit,Math.max(-limit,dx));
  const edge=x>0&&!canPrev||x<0&&!canNext;
  return edge?Math.sign(x)*Math.min(limit*.16,Math.abs(x)*.25):x;
}
export function swipeDirection({dx,dy,elapsed,width,canPrev,canNext}){
  if(gestureAxis(dx,dy)!=='horizontal')return 0;
  const distance=Math.abs(dx),threshold=Math.max(48,Math.min(130,width*.22));
  const flick=distance>=30&&distance/Math.max(1,elapsed)>=.6;
  if(distance<threshold&&!flick)return 0;
  return dx>0?(canPrev?-1:0):(canNext?1:0);
}
export const imageExts=new Set(['jpg','jpeg','png','gif','webp','avif','bmp','ico']);
export const videoExts=new Set(['mp4','webm','mov','m4v','ogv','mkv','avi','flv','3gp','3g2']);
export function preloadOriginal(item){
  return imageExts.has(item.ext)&&item.ext!=='gif'&&item.ext!=='webp'&&item.size>0&&item.size<=8*1024*1024&&item.width>0&&item.height>0&&item.width*item.height<=12_000_000;
}

// Native-only route for an explicitly restored, device-only row.
export const mediaAsset=(row,variant)=>row.localVideo&&variant==='poster'?
  '/__eagle_mobile/frame/'+row.id:(row.localRestoredOnly?"/__eagle_mobile/restored/":"/api/")+variant+"/"+row.id;
