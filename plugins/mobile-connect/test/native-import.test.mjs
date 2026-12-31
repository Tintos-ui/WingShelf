import test from 'node:test';
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createHash,randomBytes} from 'node:crypto';
import {once} from 'node:events';
import {mkdir,readFile,copyFile,writeFile} from 'node:fs/promises';
import {createServer} from 'node:http';
import path from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import {fileURLToPath} from 'node:url';
import vm from 'node:vm';
import {createRequire} from 'node:module';
import {MobilePairing} from '../viewer/mobile-pairing.mjs';
import {createDom} from '../viewer/test/dom-fixture.mjs';
import {makeFixture} from '../viewer/test/mock.mjs';
import {Controller,checkNode} from '../js/controller.cjs';
import settings from '../js/settings.cjs';

const require=createRequire(import.meta.url);
const root=fileURLToPath(new URL('../',import.meta.url));
const html=await readFile(path.join(root,'index.html'),'utf8');
const plugin=await readFile(path.join(root,'js/plugin.js'),'utf8');
const bytes=await readFile(path.join(root,'viewer/test/fixtures/coast.jpg'));
const digest=value=>createHash('sha256').update(value).digest('hex');
const random=()=>randomBytes(32).toString('hex');

async function waitFor(ready){
  for(let i=0;i<320;i++){
    if(ready())return;
    await delay(25);
  }
  assert.fail('Timed out waiting for the test service.');
}

// The plugin UI, controller, pairing store, worker, native bridge and receipt
// checks are real. Only Eagle's API and the update services are simulated.
async function fixture(t,aiPort=0){
  const fx=await makeFixture({liveFolderRows:()=>[{id:'NATURE',name:'Nature'},{id:'LOCKCHILD',name:'Locked'}]});
  const previous=process.env.APPDATA;
  process.env.APPDATA=path.dirname(fx.libraryRoot);
  let service, allow=false;
  const events={}, faults={}, requests=[], calls=[];
  t.after(async()=>{
    service?.dispose();
    if(previous===undefined)delete process.env.APPDATA;
    else process.env.APPDATA=previous;
    await fx.close();
  });
  const held=createServer();
  held.listen(0,'127.0.0.1');await once(held,'listening');
  const port=held.address().port;
  await new Promise(resolve=>held.close(resolve));
  const app='http://127.0.0.1:'+port;
  const mobile=new MobilePairing({libraryRoot:fx.libraryRoot});
  const paired=mobile.pair(mobile.issue().value,'Test phone');
  settings.save({...settings.defaults,host:'127.0.0.1',port,editLibrary:fx.libraryRoot});
  const doc=createDom(html), $=id=>doc.getElementById(id);
  const api={
    library:{name:'Demo',path:fx.libraryRoot},
    folder:{getById:async id=>{
      await faults.beforeWrite?.();
      return id==='NATURE'?{id,isLocked:!!faults.locked}:null;
    }},
    item:{
      async addFromPath(file,options){
        calls.push({file,options});
        await faults.duringWrite?.();
        const id='TEST'+calls.length;
        const dir=path.join(fx.libraryRoot,'images',id+'.info');
        await mkdir(dir);
        const original=path.join(dir,options.name+'.jpg');
        await copyFile(file,original);
        fx.paths.set(id,original);
        fx.items.push({id,name:options.name,url:options.website,annotation:options.annotation,
          ext:'jpg',folders:options.folders,tags:options.tags,isDeleted:false});
        return id;
      },
      async getById(id){
        const row=fx.items.find(x=>x.id===id);
        if(!row||faults.noLookup)return null;
        return {...row,filePath:fx.paths.get(id),...faults.changed};
      }
    }
  };
  for(const name of ['onPluginCreate','onPluginShow','onLibraryChanged','onPluginBeforeExit'])api[name]=fn=>events[name]=fn;
  // Redirect Eagle HTTP traffic to the disposable fixture, without adding a
  // production hook or binding a port normally used by a desktop instance.
  const redirect=`import http from 'node:http';
  const request=http.request;
  http.request=(options,callback)=>{
    if(options.hostname==='127.0.0.1'&&options.port===11434){
      if(!${aiPort})throw Error('No provider in this fixture');
      return request({...options,port:${aiPort}},callback);
    }
    return request(options,callback);
  };
  const send=fetch;globalThis.fetch=(url,options)=>{
    const dest=new URL(url);
    if(dest.origin!=='http://127.0.0.1:41595')throw Error('Unexpected HTTP host.');
    return send(${JSON.stringify(fx.apiBase)}+dest.pathname+dest.search,options);
  };`;
  class Host extends Controller{
    constructor(worker,{editHandler}){
      super(worker,{
        find:()=>checkNode(process.execPath),
        spawnProcess:(exe,args,opts)=>spawn(exe,['--import','data:text/javascript,'+encodeURIComponent(redirect),...args],opts),
        editHandler:(msg,active)=>{
          if(msg.mediaImport){
            requests.push(msg.request);
            faults.beforeIPC?.(msg.request);
          }
          return editHandler(msg,active);
        }
      });
      service=this;
    }
  }
  const wrapped=name=>name.endsWith('controller.cjs')?{Controller:Host}:
    name.endsWith('updates.cjs')?{preferences:()=>{throw Error('No external updates in this test')}}:require(name);
  vm.runInNewContext(plugin,{document:doc,eagle:api,require:wrapped,window:{addEventListener(){}},
    navigator:{},console,alert(){},confirm:()=>allow,setTimeout,clearTimeout});
  await events.onPluginCreate({path:root});
  assert.equal(service.state.phase,'stopped');
  const start=async()=>{
    await $('start').click();
    await waitFor(()=>service.state.phase==='running');
  };
  const stop=async()=>{
    $('stop').click();await waitFor(()=>service.state.phase==='stopped');
  };
  function grant(enabled=true,confirm=true){
    allow=confirm;
    $('allow-imports').checked=enabled;
    $('allow-imports').onchange();
  }
  function payload(){
    return {id:random(),serverId:mobile.data.serverId,libraryId:mobile.scope,folderId:'NATURE',
      name:'Alpine study',ext:'jpg',bytes:bytes.length,sha256:digest(bytes),website:'https://example.org/study',
      annotation:'A native import',tags:['Test'],confirmed:true};
  }
  async function send(operation,data){
    const headers={authorization:'Bearer '+paired.token};
    const options={headers};
    let route='status';
    if(data){
      route='import/'+operation+(operation==='prepare'?'':'/'+data.id);
      if(operation!=='status'){
        options.method='POST';
        headers['content-type']=operation==='upload'?'application/octet-stream':'application/json';
        options.body=operation==='upload'?bytes:operation==='prepare'?JSON.stringify(data):Buffer.alloc(0);
      }
    }
    const response=await fetch(app+'/api/mobile/'+route,options);
    return {code:response.status,...await response.json()};
  }
  const prepare=async()=>{
    const data=payload();
    assert.equal((await send('prepare',data)).state,'ready');
    return data;
  };
  return {app,confirmAI:ok=>{allow=ok},fx, $, api, events, calls, requests, service, faults, start, stop, grant, send, prepare, payload, paired};
}

test('Import requires a separate per-library grant and a supported native host',async t=>{
  const {fx,$,api,start,stop,grant,send,calls,payload}=await fixture(t);
  assert.equal(settings.load().importLibrary,'');
  assert.equal(settings.normalize({importLibrary:fx.libraryRoot,editLibrary:path.resolve('Other.library')}).importLibrary,'');
  grant(true,false);
  assert(!$('allow-imports').checked);
  await start();
  assert($('allow-imports').disabled);
  assert.equal((await send()).importSupported,false);
  assert.equal((await send('prepare',payload())).code,501);
  await stop();
  grant();
  assert.equal(settings.load().importLibrary,fx.libraryRoot);
  const method=api.item.addFromPath;
  delete api.item.addFromPath;
  await start();
  assert.equal((await send()).importSupported,false);
  assert.equal((await send('prepare',payload())).code,501);
  await stop();
  api.item.addFromPath=method;
  $('allow-editing').checked=false;$('allow-editing').onchange();
  assert.equal(settings.load().importLibrary,'');
  assert($('allow-imports').disabled);
  assert.equal(calls.length,0);
});

test('Authenticated worker calls the documented host API once and recovers a lost receipt after restart',async t=>{
  const {fx,calls,requests,grant,start,stop,send,prepare,faults}=await fixture(t);
  grant();await start();
  assert.equal((await send()).importSupported,true);
  const data=await prepare();
  faults.noLookup=true;
  assert.equal((await send('upload',data)).state,'uncertain');
  assert.equal(calls.length,1);
  assert.deepEqual(calls[0].options,{name:data.name,website:data.website,annotation:data.annotation,
    tags:data.tags,folders:[data.folderId]});
  assert.equal(path.dirname(calls[0].file),path.join(path.dirname(settings.location()),'imports'));
  assert(!Object.hasOwn(requests[0],'file'));
  assert.match(requests[0].name,/^[a-f0-9]{48}\.jpg$/);
  await assert.rejects(readFile(calls[0].file),{code:'ENOENT'});
  assert.deepEqual(await readFile(fx.paths.get('TEST1')),bytes);
  await stop();
  faults.noLookup=false;
  await start();
  const result=await send('reconcile',data);
  assert.equal(result.state,'complete');
  assert.equal(result.sha256,digest(bytes));
  assert.equal(result.itemId,'TEST1');
  assert.equal((await send('upload',data)).itemId,'TEST1');
  assert.equal(calls.length,1);
});

test('Retire a missing upload before retry so delayed bytes cannot import later',async t=>{
  const {calls,grant,start,stop,send,prepare}=await fixture(t);
  grant();await start();
  const data=await prepare();
  assert.equal((await send('status',data)).state,'ready');
  assert.equal((await send('reconcile',data)).state,'failed');
  await stop();await start();
  assert.equal((await send('upload',data)).state,'failed');
  assert.equal((await send('prepare',data)).state,'failed');
  assert.equal(calls.length,0);
  assert.equal((await send('upload',await prepare())).state,'complete');
});

test('A protected destination, forged staging name or changed device cannot enter Eagle',async t=>{
  const {calls,grant,start,send,prepare,payload,faults,service,paired}=await fixture(t);
  grant();await start();
  assert.equal((await send('prepare',{...payload(),folderId:'LOCKCHILD'})).code,403);
  faults.locked=true;
  assert.equal((await send('upload',await prepare())).state,'uncertain');
  faults.locked=false;
  faults.beforeIPC=r=>{r.name='../devices.json'};
  assert.equal((await send('upload',await prepare())).state,'uncertain');
  faults.beforeIPC=r=>{r.deviceId=random()};
  assert.equal((await send('upload',await prepare())).state,'uncertain');
  faults.beforeIPC=null;
  faults.beforeWrite=async()=>{
    service.pairing('revoke',paired.deviceId);
    await waitFor(()=>service.state.info?.devices.length===0);
  };
  assert.equal((await send('upload',await prepare())).code,401);
  assert.equal(calls.length,0);
});

test('A mismatched native result or modified bytes never issue a receipt',async t=>{
  const {fx,calls,grant,start,send,prepare,faults}=await fixture(t);
  grant();await start();
  const data=await prepare();
  faults.changed={folders:['MOVING']};
  assert.equal((await send('upload',data)).state,'uncertain');
  faults.changed={name:'Renamed'};
  assert.equal((await send('reconcile',data)).state,'uncertain');
  faults.changed={filePath:fx.paths.get('COAST')};
  assert.equal((await send('reconcile',data)).state,'uncertain');
  faults.changed={};
  await writeFile(fx.paths.get('TEST1'),Buffer.alloc(bytes.length));
  assert.equal((await send('reconcile',data)).state,'uncertain');
  assert.equal((await send('upload',data)).state,'uncertain');
  assert.equal(calls.length,1);
});

test('A native switch before dispatch blocks the write, including a change during folder lookup',async t=>{
  const {api,service,grant,start,send,prepare,calls,faults}=await fixture(t);
  grant();await start();
  faults.beforeWrite=async()=>{api.library.path=path.resolve('Other.library')};
  const response=await send('upload',await prepare()).catch(()=>null);
  await waitFor(()=>service.state.phase==='stopped');
  assert.notEqual(response?.state,'complete');
  assert.equal(calls.length,0);
});

test('Concurrent work is refused and switching during addFromPath stops the service without replay',async t=>{
  const {api,events,service,grant,start,send,prepare,calls,faults}=await fixture(t);
  grant();await start();
  const a=await prepare(), b=await prepare();
  const release=Promise.withResolvers();
  faults.duringWrite=()=>release.promise;
  const upload=send('upload',a).catch(()=>null);
  try{
    await waitFor(()=>calls.length);
    assert.equal((await send('upload',b)).code,409);
    api.library.path=path.resolve('Other.library');
    events.onLibraryChanged(api.library.path);
  }finally{release.resolve()}
  await waitFor(()=>service.state.phase==='stopped');
  assert.notEqual((await upload)?.state,'complete');
  assert.equal(settings.load().importLibrary,'');
  assert.equal(calls.length,1);
});

test('Connect device dashboard gates loopback inference and forgets grants on restart',async t=>{
  const seen=[],model={name:'test:local',digest:'f'.repeat(64)};
  const mock=createServer((req,res)=>{
    seen.push(req.url);
    assert.equal(req.headers.authorization,undefined);
    assert.equal(req.headers.cookie,undefined);
    req.resume();
    const response={
      '/api/status':{cloud:{disabled:true}},
      '/api/tags':{models:[model]},
      '/api/show':{capabilities:['completion']},
      '/api/chat':{done:true,message:{content:'Synthetic response'}}
    }[req.url];
    res.end(JSON.stringify(response));
  });
  mock.listen(0,'127.0.0.1');await once(mock,'listening');
  t.after(()=>{mock.closeAllConnections();mock.close()});
  const {app,$,paired,start,stop,service,confirmAI,calls,requests}=await fixture(t,mock.address().port);
  const ask=()=>fetch(app+'/api/mobile/sync/local-ai',{method:'POST',
    headers:{authorization:'Bearer '+paired.token,'content-type':'application/json'},
    body:JSON.stringify({...model,op:'chat',text:'Synthetic'})});
  const button=text=>$('devices-list').querySelectorAll('button').find(b=>b.textContent===text);
  await start();
  $('go-devices').click();
  confirmAI(false);
  button('Allow local AI').click();
  assert.equal((await ask()).status,403);assert.deepEqual(seen,[]);
  confirmAI(true);
  button('Allow local AI').click();
  await waitFor(()=>button('Stop local AI'));
  assert.equal((await (await ask()).json()).text,'Synthetic response');
  assert.equal(seen.filter(p=>p==='/api/chat').length,1);
  button('Stop local AI').click();
  await waitFor(()=>button('Allow local AI'));
  assert.equal((await ask()).status,403);
  button('Allow local AI').click();await waitFor(()=>button('Stop local AI'));
  await stop();await start();
  assert.equal((await ask()).status,403);
  assert.equal(service.state.info.devices.length,1);
  assert.deepEqual(calls,[]);assert.deepEqual(requests,[]);
});
