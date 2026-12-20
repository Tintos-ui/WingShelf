export const settingsKey='eagle-mobile-viewer.preferences.v1';
export const sortOptions=[
 ['import-desc','Import date · newest first'],
 ['import-asc','Import date · oldest first'],
 ['name-asc','Name · A–Z'],
 ['name-desc','Name · Z–A'],
 ['rating-desc','Rating · highest first'],
 ['rating-asc','Rating · lowest first'],
 ['size-desc','File size · largest first'],
 ['size-asc','File size · smallest first'],
 ['resolution-desc','Resolution · highest first'],
 ['resolution-asc','Resolution · lowest first'],
 ['modified-desc','Modified date · newest first'],
 ['modified-asc','Modified date · oldest first'],
 ['type-asc','File type · A–Z'],
 ['custom','Custom']
];
export const defaults=Object.freeze({
 columns:'auto',spacing:'standard',focusControls:'4',wallControls:'2',fit:'contain',sort:'import-desc',
 showFormat:true,showSync:true,showTitle:true,showTags:true,
 galleryVideo:'visible',galleryVideoLimit:'4',galleryVideoLoop:true,galleryVideoMuted:true,
 gifGallery:true,gifDetail:true,gifEngine:'native',gifLoop:true,gifRate:1,videoAutoplay:false,videoLoop:false,videoMuted:false,videoRate:1
});
const oneOf=(x,values,fallback)=>values.includes(x)?x:fallback;
export function normalizePreferences(raw={}){
  if(!raw||typeof raw!=='object')raw={};
  return {
    columns:oneOf(raw.columns,['auto','1','2','3','4','5','6'],defaults.columns),
    spacing:oneOf(raw.spacing,['standard','compact','seamless'],defaults.spacing),
    focusControls:oneOf(raw.focusControls,['0','2','4','8','always'],defaults.focusControls),
    wallControls:oneOf(raw.wallControls,['0','2','4','8','always'],defaults.wallControls),
    fit:oneOf(raw.fit,['contain','cover'],defaults.fit),
    sort:oneOf(raw.sort,sortOptions.map(x=>x[0]),defaults.sort),
    showFormat:typeof raw.showFormat==='boolean'?raw.showFormat:defaults.showFormat,
    showSync:typeof raw.showSync==='boolean'?raw.showSync:defaults.showSync,
    showTitle:typeof raw.showTitle==='boolean'?raw.showTitle:defaults.showTitle,
    showTags:typeof raw.showTags==='boolean'?raw.showTags:defaults.showTags,
    galleryVideo:oneOf(raw.galleryVideo,['static','visible','offline'],defaults.galleryVideo),
    galleryVideoLimit:oneOf(raw.galleryVideoLimit,['1','2','4','8','16','unlimited'],defaults.galleryVideoLimit),
    galleryVideoLoop:typeof raw.galleryVideoLoop==='boolean'?raw.galleryVideoLoop:defaults.galleryVideoLoop,
    galleryVideoMuted:typeof raw.galleryVideoMuted==='boolean'?raw.galleryVideoMuted:defaults.galleryVideoMuted,
    gifGallery:typeof raw.gifGallery==='boolean'?raw.gifGallery:defaults.gifGallery,
    gifDetail:typeof raw.gifDetail==='boolean'?raw.gifDetail:defaults.gifDetail,
    gifEngine:oneOf(raw.gifEngine,['native','experimental'],defaults.gifEngine),
    gifLoop:typeof raw.gifLoop==='boolean'?raw.gifLoop:defaults.gifLoop,
    gifRate:oneOf(Number(raw.gifRate),[.25,.5,.75,1,1.25,1.5,1.75,2],defaults.gifRate),
    videoAutoplay:typeof raw.videoAutoplay==='boolean'?raw.videoAutoplay:defaults.videoAutoplay,
    videoLoop:typeof raw.videoLoop==='boolean'?raw.videoLoop:defaults.videoLoop,
    videoMuted:typeof raw.videoMuted==='boolean'?raw.videoMuted:defaults.videoMuted,
    videoRate:oneOf(Number(raw.videoRate),[.25,.5,.75,1,1.25,1.5,1.75,2],defaults.videoRate)
  };
}
export function readPreferences(storage){
  try{return normalizePreferences(JSON.parse(storage.getItem(settingsKey)||'{}'))}
  catch{return {...defaults}}
}
export function savePreferences(storage,prefs){
  try{storage.setItem(settingsKey,JSON.stringify(normalizePreferences(prefs)));return true}
  catch{return false}
}
export function gifGallerySource(item,prefs){
  return (item.ext==='gif'&&!prefs.gifGallery?'/api/poster/':'/api/thumb/')+item.id;
}
export function applyVideoPreferences(video,prefs){
  video.controls=true;video.playsInline=true;
  video.autoplay=prefs.videoAutoplay;
  video.loop=prefs.videoLoop;
  video.defaultMuted=prefs.videoMuted;video.muted=prefs.videoMuted;
  video.defaultPlaybackRate=prefs.videoRate;video.playbackRate=prefs.videoRate;
  video.preload='auto';
}
