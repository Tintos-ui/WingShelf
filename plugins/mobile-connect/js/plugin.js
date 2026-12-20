/* Eagle native plugin entry. No remote scripts and no privileged remote page. */
(() => {
  'use strict';
  const $=id=>document.getElementById(id);
  const fields=['mode','password','show-password','network','port','auto-start','allow-editing','node-path','save'];
  const labels={stopped:'Off',starting:'Starting',running:'Active',stopping:'Stopping',error:'Error'};
  let path,store,controller,settings,pluginPath,info=null,initialized=false,busy=false,dead=false,libraryEpoch=0,adapterKey='';
  let updateBusy=false,updatePending=false,release=null,updatePackage=null,U=null,currentVersion='0.8.1',updatePrefs=null;
  let observedLibrary='',serviceLibrary='',autoAttempted=false,autoTimer=null,autoCandidate='',autoCandidateSince=0,libraryCheckTimer=null;
  const canonical=value=>typeof value==='string'&&path?.isAbsolute(value)&&/\.library$/i.test(path.resolve(value))?path.resolve(value):'';
  const getLibrary=()=>{try{return {name:String(eagle.library.name||'Eagle library'),path:String(eagle.library.path||'')}}catch{return {name:'No library',path:''}}};
  const text=(id,value)=>{$(id).textContent=value};
  const notify=(message)=>text('settings-status',message);
  function paintLibrary(){text('library-name',getLibrary().name)}
  function modeHint(){
    const test=$('mode').value==='test';
    $('password-box').hidden=test;
    text('mode-hint',test?'Warning: any device that can reach the service on an allowed local subnet can read visible media without signing in. Use only on a trusted private network.':'Recommended. Browsers require an app-specific password; paired Android devices use their own credentials. Local HTTP is not encrypted. Use only on a trusted private network.');
    text('password-hint',settings?.passwordHash?'A password is saved. Leave blank to keep it.':'Set an app-specific password (at least 12 characters). Do not use your Eagle account password.');
  }
  function fill(){
    $('mode').value=settings.mode;$('network').value=settings.host;$('port').value=String(settings.port);
    $('auto-start').checked=settings.autoStart;$('allow-editing').checked=store.sameLibrary(settings.editLibrary,canonical(getLibrary().path));$('node-path').value=settings.nodePath;$('password').value='';$('password').type='password';text('show-password','Show');$('show-password').setAttribute('aria-label','Show password');modeHint();
  }
  function syncControls(){
    const phase=controller?.state.phase||'stopped',locked=phase==='running'||phase==='starting'||phase==='stopping';
    for(const id of fields)$(id).disabled=locked||busy||!initialized;
    // Autostart is independent of the current service configuration and can
    // be changed while the service is running.
    $('auto-start').disabled=busy||!initialized||phase==='starting'||phase==='stopping';
    $('start').disabled=locked||busy||!initialized||updatePending;
    $('stop').disabled=!(phase==='running'||phase==='starting');
    $('refresh').disabled=phase!=='running';
  }
  function drawQR(matrix,id='qr'){
    const c=$(id),size=matrix.length,unit=Math.max(1,Math.floor(230/(size+8))),pixels=(size+8)*unit;
    c.width=c.height=pixels;const ctx=c.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,pixels,pixels);ctx.fillStyle='#101318';
    matrix.forEach((row,y)=>row.forEach((v,x)=>{if(v)ctx.fillRect((x+4)*unit,(y+4)*unit,unit,unit)}));
  }
  function setAdapter(){
    const option=info?.options.find(x=>x.address===$('adapter').value);
    $('url').value=option?.url||'';$('copy').disabled=!option;
    if(option){adapterKey=option.address;drawQR(option.matrix)}
    paintPairCode();
  }
  function paintConnections(){
    const options=info?.options||[],has=options.length>0;
    for(const id of ['adapter','adapter-label','qr-wrap','url','copy'])$(id).hidden=!has;
    // The address label and row share the same parent; hide the empty row.
    $('url').parentElement.hidden=!has;document.querySelector('label[for="url"]').hidden=!has;
    $('network-empty').hidden=has;
    const select=$('adapter'),keys=options.map(x=>x.address).join(',');
    if(select.dataset.keys!==keys){
      select.replaceChildren(...options.map(x=>{const o=document.createElement('option');o.value=x.address;o.textContent=x.name+' · '+x.address;return o}));
      select.dataset.keys=keys;
    }
    if(has){select.value=options.some(x=>x.address===adapterKey)?adapterKey:options[0].address;setAdapter()}
    else{$('qr').width=1;$('url').value=''}
    text('connect-hint',info?.testMode?'Scan with your phone camera on the same Wi-Fi network. No password required.':'Scan on the same Wi-Fi network and enter your app password.');
    text('access-mode',info?.testMode?'Test mode':'Password');
  }
  function paintPairCode(){
    const pair=info?.pairing,option=pair?.options.find(x=>x.address===$('adapter').value),active=Boolean(option&&pair.expires>Date.now());
    $('pair-create').disabled=!info?.options.length;
    $('pair-panel').hidden=!active;$('pair-idle').hidden=active;
    if(active){drawQR(option.matrix,'pair-qr');$('pair-uri').value=option.uri;text('pair-hint','Scan in the Android app · expires at '+new Date(pair.expires).toLocaleTimeString('en-US',{hour:'2-digit',minute:'2-digit'}));}
    else{$('pair-qr').width=1;$('pair-uri').value=''}
  }
  function paintDevices(){
    paintPairCode();
    const rows=info?.devices||[];
    $('devices-empty').hidden=!!rows.length;
    $('devices-list').replaceChildren(...rows.map(row=>{
      const item=document.createElement('div');item.className='client';
      const left=document.createElement('div'),name=document.createElement('strong'),meta=document.createElement('p'),button=document.createElement('button');
      name.textContent=row.name;meta.textContent='Last seen: '+new Date(row.lastSeen).toLocaleString('en-US');left.append(name,meta);
      button.textContent='Unpair';button.onclick=()=>{if(confirm('Unpair device “'+row.name+'”?'))controller?.pairing('revoke',row.id)};
      item.append(left,button);return item;
    }));
  }
  function paintClients(){
    const list=$('clients-list'),rows=info?.clients||[];
    $('clients-empty').hidden=!!rows.length;
    list.replaceChildren(...rows.map(row=>{
      const item=document.createElement('div');item.className='client';
      const left=document.createElement('div'),name=document.createElement('strong'),meta=document.createElement('p'),right=document.createElement('span');
      name.textContent=row.device+' · '+row.browser;meta.textContent=row.ip+' · '+new Date(row.lastSeen).toLocaleTimeString('en-US',{hour:'2-digit',minute:'2-digit',second:'2-digit'});
      left.append(name,meta);right.textContent=row.requests+' requests';item.append(left,right);return item;
    }));
  }
  function paint(state){
    if(dead)return;const phase=state.phase;
    if(phase==='running'&&verifyServiceLibrary())return;
    text('status-label',labels[phase]||phase);$('status-pill').dataset.phase=phase;text('service-message',state.message);
    text('node-status',state.nodeVersion||'Not checked yet');info=phase==='running'?state.info:null;
    text('edit-access',info?.metadataEditing?'Paired devices can edit':'Read-only');
    text('api-status',info?(info.eagleOnline?'Reachable':'Unreachable'):'—');
    if(info)$('allow-editing').checked=Boolean(info.metadataEditing);
    $('connect-active').hidden=!info;$('connect-inactive').hidden=!!info;
    if(info)paintConnections();else {text('access-mode','Off');$('qr').width=1;$('url').value='';$('adapter').replaceChildren();$('adapter').dataset.keys=''}
    paintClients();paintDevices();syncControls();
  }
  async function collect(){
    const library=getLibrary(),port=Number($('port').value),mode=$('mode').value,nodePath=$('node-path').value.trim();
    if(!['password','test'].includes(mode))throw Error('Choose a valid sign-in mode.');
    if(!Number.isInteger(port)||port<1024||port>65535)throw Error('Enter a port between 1024 and 65535.');
    if(nodePath&&(!path.isAbsolute(nodePath)||!/^node\.exe$/i.test(path.basename(nodePath))))throw Error('Enter the full path to node.exe.');
    const automatic=$('auto-start').checked;
    if(automatic&&!canonical(library.path))throw Error('Open the library that should use autostart first.');
    const editLibrary=$('allow-editing').checked?canonical(library.path):'';
    if($('allow-editing').checked&&!editLibrary)throw Error('Open the library to authorize editing.');
    if(editLibrary&&!store.sameLibrary(settings.editLibrary,editLibrary)&&!confirm('Allow paired Android devices to change metadata in this library? Enable only for trusted devices and networks.'))throw Error('Editing was not enabled.');
    let next=store.normalize({...settings,editLibrary,mode,host:$('network').value,port,nodePath,autoStart:automatic,autoLibrary:automatic?canonical(library.path):''});
    if(mode==='password'){next=await store.withPassword(next,$('password').value);if(!next.passwordHash)throw Error('Set a password of at least 12 characters.')}
    if(mode==='test'&&settings.mode!=='test'&&!confirm('Enable password-free test mode? Any device that can reach WingShelf on an allowed local subnet can read visible media without signing in. Use only on a trusted private network.'))throw Error('Password-free mode was not enabled.');
    return {next,library};
  }
  async function saveAndMaybeStart(start){
    if(!initialized||busy||!['stopped','error'].includes(controller.state.phase))return;
    busy=true;syncControls();notify('');const epoch=libraryEpoch;
    try{
      const {next,library}=await collect();
      if(dead||epoch!==libraryEpoch)throw Error('Library changed. Check settings again.');
      settings=store.save(next);cancelAuto();autoAttempted=true;fill();notify('Saved on this PC.');
      if(start){const lib=canonical(library.path);if(!lib)throw Error('Open an Eagle library first.');serviceLibrary=observedLibrary=lib;await controller.start(settings,lib)}
    }catch(e){if(!dead)notify(e.message)}
    finally{busy=false;syncControls()}
  }
  function cancelAuto(){
    if(autoTimer!==null){clearTimeout(autoTimer);autoTimer=null}
    autoCandidate='';autoCandidateSince=0;
  }
  function queueAuto(delay=750){
    if(dead||!initialized||autoAttempted||!settings.autoStart)return;
    if(autoTimer!==null)clearTimeout(autoTimer);
    autoTimer=setTimeout(()=>{autoTimer=null;void probeAuto()},delay);
  }
  async function probeAuto(){
    if(dead||!initialized||autoAttempted||!settings.autoStart)return;
    if(busy||controller.state.phase==='stopping'){queueAuto();return}
    if(!['stopped','error'].includes(controller.state.phase))return;
    paintLibrary();
    const lib=canonical(getLibrary().path);
    // Eagle creates service plugins before the active library may be ready.
    // In particular, an empty path is not a request to disable autostart.
    if(!lib||!store.sameLibrary(settings.autoLibrary,lib)){
      autoCandidate='';autoCandidateSince=0;
      const message=lib?'Autostart is waiting for the previously authorized library.':'Autostart is waiting for Eagle to load the library …';
      if($('service-message').textContent!==message)text('service-message',message);
      queueAuto(1000);return;
    }
    if(!store.mayAutostart(settings,lib)){cancelAuto();autoAttempted=true;notify('Autostart is unavailable: check password settings.');return}
    // Require a stable path across two observations. An initial or duplicate
    // onLibraryChanged event is normal and must not cancel the saved setting.
    if(!store.sameLibrary(autoCandidate,lib)){autoCandidate=lib;autoCandidateSince=Date.now();observedLibrary=lib;queueAuto(900);return}
    const elapsed=Date.now()-autoCandidateSince;
    if(elapsed<900){queueAuto(900-elapsed);return}
    autoAttempted=true;cancelAuto();serviceLibrary=observedLibrary=lib;
    notify('Autostart: authorized library detected.');
    await controller.start(settings,lib);
  }
  function changeAutostart(){
    if(!initialized||busy)return;
    const enabled=$('auto-start').checked,lib=canonical(getLibrary().path);
    try{
      if(enabled&&!lib)throw Error('Open the library that should use autostart first.');
      if(enabled&&($('allow-editing').checked!==store.sameLibrary(settings.editLibrary,lib)||$('mode').value!==settings.mode||$('network').value!==settings.host||Number($('port').value)!==settings.port||$('node-path').value.trim()!==settings.nodePath||($('mode').value==='password'&&$('password').value)))throw Error('Save changed connection settings first, then enable autostart.');
      if(enabled&&settings.mode==='password'&&!settings.passwordHash)throw Error('Save a password first.');
      if(enabled&&serviceLibrary&&!store.sameLibrary(serviceLibrary,lib))throw Error('Wait until the library has fully loaded.');
      settings=store.save({...settings,autoStart:enabled,autoLibrary:enabled?lib:''});
      // This switch only configures the next Eagle start; manual Start remains
      // independent. Save instantly, including when the server is running.
      cancelAuto();autoAttempted=true;
      notify(enabled?'Autostart saved – active the next time Eagle starts.':'Autostart disabled.');
      if(!enabled&&controller.state.phase==='stopped')text('service-message',controller.state.message);
    }catch(e){$('auto-start').checked=settings.autoStart;$('allow-editing').checked=store.sameLibrary(settings.editLibrary,canonical(getLibrary().path));notify(e.message)}
  }
  function verifyServiceLibrary(){
    if(!serviceLibrary||dead||!initialized)return false;
    const actual=canonical(getLibrary().path);
    if(store.sameLibrary(serviceLibrary,actual))return false;
    libraryChanged(actual);return true;
  }
  function libraryChanged(libraryPath){
    paintLibrary();
    if(!initialized||dead)return;
    // The event argument can lead the property update, so use the reported
    // valid path for detecting actual changes. Never start from it alone.
    const lib=canonical(libraryPath)||canonical(getLibrary().path);
    const previous=serviceLibrary||observedLibrary;
    if(lib&&previous&&store.sameLibrary(previous,lib)){
      // Repeated initial-library event: keep the current service and opt-in.
      if(!autoAttempted)queueAuto(0);
      // Some builds may deliver the event before updating library.path.
      // Recheck the property and also verify it on each worker-status update.
      if(serviceLibrary){if(libraryCheckTimer!==null)clearTimeout(libraryCheckTimer);libraryCheckTimer=setTimeout(()=>{libraryCheckTimer=null;verifyServiceLibrary()},750)}
      return;
    }
    if(!lib){
      // A transient empty path during initialization/shutdown is not a new
      // library. Keep the saved opt-in. If a service is active, pause it.
      autoCandidate='';autoCandidateSince=0;
      if(serviceLibrary){
        ++libraryEpoch;serviceLibrary='';
        controller.stop('Library is being reloaded. Service temporarily stopped.');
        if(settings.autoStart)autoAttempted=false;
      }
      if(!autoAttempted)queueAuto();return;
    }
    if(!previous||!store.sameLibrary(previous,lib)){
      ++libraryEpoch;observedLibrary=lib;
      const genuineSwitch=!!previous&&(!!serviceLibrary||(autoAttempted&&store.sameLibrary(previous,settings.autoLibrary)));
      if(genuineSwitch){
        cancelAuto();autoAttempted=true;serviceLibrary='';
        controller.stop('Library changed. Service stopped – restart it for the new library.');
        settings={...settings,autoStart:false,autoLibrary:'',editLibrary:''};
        try{settings=store.save(settings)}catch(e){notify(e.message)}
        $('auto-start').checked=false;$('allow-editing').checked=false;return;
      }
      autoCandidate='';autoCandidateSince=0;
      if(!autoAttempted)queueAuto(0);
    }
  }
  function stopManually(){
    autoAttempted=true;cancelAuto();if(libraryCheckTimer!==null){clearTimeout(libraryCheckTimer);libraryCheckTimer=null}serviceLibrary='';controller?.stop();
  }
  function channelAllows(p){return !!p&&(p.channel!=='beta'||updatePrefs?.channel==='beta')}
  function updateStatus(message,state='idle'){
    text('update-status',message);$('update-feedback').dataset.state=state;
  }
  function updateLastCheck(){
    const channel=updatePrefs?.channel==='beta'?'Beta':'Stable',last=updatePrefs?.checked[updatePrefs.channel];
    text('update-last-check','Last check attempt · '+channel+': '+(last?new Date(last).toLocaleString('en-US'):'Never'));
  }
  function updateError(e){
    const message=String(e?.message||'Unknown error');
    if(/listener.*function/i.test(message))return 'The network request could not start in Eagle. Install the latest WingShelf Connect plugin manually.';
    if(/ENOTFOUND|EAI_AGAIN|ENETUNREACH|ECONNREFUSED|ECONNRESET|ETIMEDOUT|timed out/i.test(message))return 'Could not reach GitHub. Check your internet connection and try again. ('+message+')';
    if(/HTTP (401|403|429)\b/.test(message))return 'GitHub refused the request or rate limit was reached. Remove any outdated optional token or try again later. ('+message+')';
    if(/read access denied/i.test(message))return 'GitHub did not return an accessible release. Open the repository to check availability. ('+message+')';
    return message;
  }
  function updatePaint(){
    const locked=updateBusy||updatePending||!U||!updatePrefs;
    for(const id of ['update-channel','update-check','update-token-save','update-token-clear','update-file'])$(id).disabled=locked;
    const staged=!!U&&channelAllows(updatePackage)&&U.compare(updatePackage.version,currentVersion)>0;
    const remote=!!U&&!!release?.available&&U.compare(release.version,currentVersion)>0;
    const install=staged&&(!remote||U.compare(updatePackage.version,release.version)>=0);
    const candidate=install?updatePackage:remote?release:null;
    text('update-channel-label',updatePrefs?.channel==='beta'?'Beta':'Stable');
    text('update-available',candidate?'v'+candidate.version:release?'Up to date':'—');
    text('update-notes-title',"What's new in v"+(candidate?.version||currentVersion));
    text('update-notes',candidate?.notes|| (candidate?'Release notes available after downloading the signed package.':'• Gallery video previews.\n• Direct field editing and synchronized tag suggestions.\n• New Android Home dashboard.\n• Install and restart Eagle.'));
    $('update-download').hidden=!remote||install;$('update-download').disabled=locked||!remote||install;
    $('update-install').hidden=!install;$('update-install').disabled=locked||!install;
    $('update-download-current').hidden=!release?.available||remote;$('update-download-current').disabled=locked||!release?.available||remote;
    $('update-check').classList.toggle('primary',!remote&&!install);
    updateLastCheck();
  }
  function readUpdate(){
    try{updatePackage=U.staged().m;if(U.compare(updatePackage.version,currentVersion)>0)updateStatus('Signature verified · ready to install.','success')}
    catch{updatePackage=null}
    try{const j=JSON.parse(U.boundedFile(path.join(U.ROOT(),'last-install.json'),32768));text('update-history',j.message+' ('+new Date(j.time).toLocaleString('en-US')+')')}catch{}
    updatePaint();
  }
  async function updateAction(action){
    if(!U||updateBusy||updatePending)return;
    updateBusy=true;updatePaint();
    try{await action()}catch(e){updateStatus(updateError(e),'error')}
    finally{updateBusy=false;updatePaint();syncControls()}
  }
  async function checkUpdates(automatic=false){
    if(!U||!updatePrefs||automatic&&!U.shouldCheck(updatePrefs))return;
    return updateAction(async()=>{
      release=null;updateStatus('Checking GitHub releases …','checking');
      updatePrefs.checked[updatePrefs.channel]=Date.now();updatePrefs=U.savePreferences(updatePrefs);
      updateLastCheck();
      const token=await U.readToken();
      release=await U.latest(token,currentVersion,updatePrefs.channel);
      const newer=release.available&&U.compare(release.version,currentVersion)>0;
      updateStatus(newer?'Release v'+release.version+' available · '+release.channel:release.available?'You are up to date. Current version package available for paired devices.':'No newer compatible release available.',newer?'available':'success');
    });
  }
  $('update-channel').onchange=()=>{
    if(!U||updateBusy||updatePending)return;
    try{updatePrefs=U.savePreferences({...updatePrefs,channel:$('update-channel').value});release=null;updatePaint();void checkUpdates()}
    catch(e){updateStatus(updateError(e),'error')}
  };
  $('update-check').onclick=()=>checkUpdates();
  $('update-repository').onclick=async()=>{try{await eagle.shell.openExternal('https://github.com/Tintos-ui/WingShelf/releases')}catch{updateStatus('Open https://github.com/Tintos-ui/WingShelf/releases in your browser.','error')}};
  $('update-token-save').onclick=()=>updateAction(async()=>{const token=$('update-token').value.trim();$('update-token').value='';if(!token)throw Error('Enter a token.');await U.saveToken(token);updateStatus('GitHub credentials saved securely.','success')});
  $('update-token-clear').onclick=()=>updateAction(async()=>{await U.saveToken('');$('update-token').value='';release=null;updateStatus('GitHub credentials removed.','success')});
  $('update-download-current').onclick=$('update-download').onclick=()=>updateAction(async()=>{updateStatus('Downloading and verifying package …','checking');const token=await U.readToken();await U.download(release,token,currentVersion);readUpdate();if(updatePackage&&U.compare(updatePackage.version,currentVersion)===0)updateStatus('Current package verified and available to paired Android devices.','success')});
  $('update-file').onchange=()=>updateAction(async()=>{const file=$('update-file').files?.[0];if(!file)return;try{if(file.size>U.MAX)throw Error('Update package is too large.');const raw=require('buffer').Buffer.from(await file.arrayBuffer());if(!channelAllows(U.verifyPackage(raw).m))throw Error('Select the Beta channel before importing a Beta package.');U.stage(raw,currentVersion);readUpdate()}finally{$('update-file').value=''}});
  $('update-install').onclick=()=>updateAction(async()=>{
    if(!channelAllows(updatePackage)||U.compare(updatePackage.version,currentVersion)<=0)return;
    if(!confirm('Install update and restart Eagle? The connection service will stop, Eagle will be asked to close normally, and the verified update will be installed. If Eagle stays in the tray, exit it completely. Your library and settings remain unchanged.'))return;
    const {findNode}=require(path.join(pluginPath,'js','controller.cjs'));
    const node=await findNode(settings.nodePath);stopManually();
    const deadline=Date.now()+10000;
    while(controller.state.phase==='stopping'&&Date.now()<deadline)await new Promise(r=>setTimeout(r,100));
    if(controller.state.phase!=='stopped')throw Error('Could not stop connection service.');
    await require(path.join(pluginPath,'js','update-install.cjs')).queue(pluginPath,node.exe);
    updatePending=true;updateStatus('Update prepared. Eagle will close and restart automatically if possible. If it stays in the tray, exit Eagle completely to continue.','success');syncControls();
  });
  function dispose(){if(dead)return;dead=true;cancelAuto();if(libraryCheckTimer!==null)clearTimeout(libraryCheckTimer);controller?.dispose()}
  async function initialize(plugin){
    if(initialized||dead)return;
    try{
      path=require('path');pluginPath=plugin.path;
      if(typeof pluginPath!=='string'||!path.isAbsolute(pluginPath))throw Error('Eagle did not provide a valid plugin path.');
      store=require(path.join(pluginPath,'js','settings.cjs'));
      const {Controller}=require(path.join(pluginPath,'js','controller.cjs'));
      settings=store.load();
      const {applyEdit}=require(path.join(pluginPath,'js','metadata.cjs'));
      controller=new Controller(path.join(pluginPath,'viewer','managed-worker.mjs'),{editHandler:(m,active)=>{
        const libraryRoot=serviceLibrary;
        const sameScope=()=>active()&&!dead&&store.sameLibrary(canonical(getLibrary().path),libraryRoot);
        if(m.scopeOnly===true){if(!sameScope())throw Object.assign(Error('The authorized library has changed.'),{status:409});return true;}
        const isAuthorized=()=>sameScope()&&store.sameLibrary(settings.editLibrary,libraryRoot);
        return applyEdit({api:eagle,request:m.request,allowedFolders:m.allowedFolders,libraryRoot,isAuthorized});
      }});
      controller.on('change',paint);initialized=true;paintLibrary();fill();paint(controller.state);
      observedLibrary=canonical(getLibrary().path);
      if(settings.autoStart)await probeAuto();
      try{U=require(path.join(pluginPath,'js','updates.cjs'));currentVersion=require(path.join(pluginPath,'manifest.json')).version;text('update-version','v'+currentVersion);updatePrefs=U.preferences();$('update-channel').value=updatePrefs.channel;updateStatus('Ready to check for updates.');readUpdate();void checkUpdates(true)}catch(e){U=null;updatePrefs=null;updateStatus('Updater could not initialize: '+updateError(e),'error');updatePaint()}
    }catch(e){text('status-label','Error');$('status-pill').dataset.phase='error';text('service-message',e.message);syncControls()}
  }
  $('start').onclick=()=>saveAndMaybeStart(true);$('stop').onclick=stopManually;
  $('auto-start').onchange=changeAutostart;
  $('settings-form').onsubmit=e=>{e.preventDefault();saveAndMaybeStart(false)};
  $('mode').onchange=modeHint;$('adapter').onchange=setAdapter;
  $('show-password').onclick=()=>{const p=$('password'),visible=p.type==='password';p.type=visible?'text':'password';text('show-password',visible?'Hide':'Show');$('show-password').setAttribute('aria-label',visible?'Hide password':'Show password')};
  $('copy').onclick=async()=>{if(!$('url').value)return;try{await navigator.clipboard.writeText($('url').value)}catch{$('url').select();try{if(!document.execCommand('copy'))throw Error()}catch{notify('Copy the selected address manually.');return}}text('connect-hint','Address copied.')};
  $('open-pc').onclick=async()=>{if(info?.pcUrl)try{await eagle.shell.openExternal(info.pcUrl)}catch(e){notify('Open '+info.pcUrl+' manually in your browser.')}};
  $('refresh').onclick=()=>controller?.refresh();
  $('pair-create').onclick=()=>controller?.pairing('pair');
  eagle.onPluginCreate(initialize);
  eagle.onPluginShow(()=>{void checkUpdates(true);paintLibrary();controller?.refresh();if(!autoAttempted)queueAuto(0)});
  eagle.onLibraryChanged(libraryChanged);
  eagle.onPluginBeforeExit(dispose);
  window.addEventListener('unload',dispose);
  syncControls();
})();
