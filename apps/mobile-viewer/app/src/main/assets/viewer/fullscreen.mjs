// Apply CSS focus only once the real fullscreen transition commits. If the
// platform rejects fullscreen, retain the CSS immersive fallback.
export function makeFullscreen({document,stage,setFocus,isOpen,nativeFocus=()=>false}){
  let wanted=false,entered=false,pending=false,revision=0,applied=null,nativeActive=false;
  function apply(value){if(applied!==value){applied=value;setFocus(value)}}
  function leave(){
    wanted=false;revision++;
    if(nativeActive){nativeActive=false;nativeFocus(false);apply(false);return}
    if(document.fullscreenElement===stage){
      try{Promise.resolve(document.exitFullscreen()).then(()=>{if(!wanted&&document.fullscreenElement!==stage){entered=false;apply(false)}}).catch(()=>{if(!wanted)apply(false)})}
      catch{apply(false)}
    }else{entered=false;apply(false)}
  }
  async function enter(){
    if(!isOpen())return false;
    wanted=true;
    if(nativeActive)return true;
    if(nativeFocus(true)){nativeActive=true;apply(true);return true}
    if(document.fullscreenElement===stage){entered=true;apply(true);return true}
    if(pending)return false;
    if(typeof stage.requestFullscreen!=='function'||document.fullscreenEnabled===false){apply(true);return false}
    const r=++revision;pending=true;
    try{
      // Must be invoked synchronously during the user's touch/click.
      await stage.requestFullscreen({navigationUI:'hide'});
      if(!wanted||!isOpen()||r!==revision){
        if(!wanted||!isOpen()){
          if(document.fullscreenElement===stage){try{await document.exitFullscreen()}catch{}}
          apply(false);
        }
        return false;
      }
      entered=document.fullscreenElement===stage;apply(true);
      return entered;
    }catch{if(wanted&&isOpen()&&r===revision)apply(true);return false}
    finally{pending=false}
  }
  function change(){
    if(document.fullscreenElement===stage){
      if(wanted&&isOpen()){entered=true;apply(true)}
      else{entered=false;try{Promise.resolve(document.exitFullscreen()).catch(()=>{})}catch{}}
    }else if(entered){
      entered=false;wanted=false;revision++;apply(false);
    }
  }
  return {enter,leave,change,get wanted(){return wanted}};
}
