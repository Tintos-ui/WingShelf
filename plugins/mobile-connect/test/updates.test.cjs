'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),os=require('node:os'),crypto=require('node:crypto');
const U=require('../js/updates.cjs'),Install=require('../js/update-install.cjs');
const {EventEmitter}=require('events'),{Readable}=require('stream'),vm=require('vm');
const {privateKey,publicKey}=crypto.generateKeyPairSync('rsa',{modulusLength:2048});
const b64=b=>Buffer.from(b).toString('base64');
const needed=['manifest.json','index.html','logo.png','style.css','js/plugin.js','js/updates.cjs','js/update-install.cjs','viewer/managed-worker.mjs','viewer/server.mjs','viewer/public/index.html'];
function fixture(extra={},version='0.7.5',channel=undefined){
 const files=Object.fromEntries(needed.map(n=>[n,b64(n==='manifest.json'?JSON.stringify({id:U.ID,version}):n)]));Object.assign(files,extra);
 const desktop=Buffer.from(JSON.stringify(files)),apk=Buffer.from('test apk');
 const m={schema:1,pluginId:U.ID,packageId:U.PACKAGE,version,channel,versionCode:705,notes:'Test',desktopSha256:U.sha(desktop),desktopBytes:desktop.length,apkSha256:U.sha(apk),apkBytes:apk.length};
 const raw=Buffer.from(JSON.stringify(m)),e={manifest:b64(raw),signature:b64(crypto.sign('sha256',raw,privateKey)),desktop:b64(desktop),apk:b64(apk)};
 return {e,raw:Buffer.from(JSON.stringify(e))};
}
test('signed update: valid transport, APK and desktop bytes; wrong signing key rejected',()=>{
 const f=fixture(),p=U.verifyPackage(f.raw,publicKey);assert.equal(p.m.version,'0.7.5');assert.equal(p.apk.toString(),'test apk');assert.equal(p.files.size,needed.length);
 assert.throws(()=>U.verifyPackage(f.raw),/signatur/);
 for(const key of ['manifest','signature','desktop','apk']){const broken={...f.e,[key]:b64('tampered')};assert.throws(()=>U.verifyPackage(Buffer.from(JSON.stringify(broken)),publicKey))}
});
test('signed archive cannot escape plugin or replace runtime settings',()=>{
 for(const bad of ['../oops','viewer/public/../../oops','/absolute','viewer/public/CON.txt','viewer/public/settings.json','js/UPDATEs.cjs','viewer/public/.secret','viewer/public/x.exe','viewer/public/a:b.js','viewer/public/test.','viewer/public/escape\\x.js']){
  assert.throws(()=>U.verifyPackage(fixture({[bad]:b64('x')}).raw,publicKey),/path/i,bad);
 }
});
test('no downgrade; numeric comparisons and malformed versions',()=>{assert.equal(U.compare('0.7.10','0.7.9'),1);assert.equal(U.compare('0.7.4','0.7.4'),0);assert.equal(U.compare('0.6.1','0.7.4'),-1);assert.throws(()=>U.compare('v0.7.4','0.7.3'));});
test('swap: backup survives successful update, failure restores original',()=>{
 const dir=fs.mkdtempSync(path.join(os.tmpdir(),'emc-swap-'));
 try{const target=path.join(dir,'plugin'),backups=path.join(dir,'backups');fs.mkdirSync(target);fs.writeFileSync(path.join(target,'old'),'old');
  const p=U.verifyPackage(fixture().raw,publicKey);
  let calls=0;assert.throws(()=>Install.swap(target,p,backups,(a,b)=>{if(++calls===2)throw Error('simulated lock');fs.renameSync(a,b)}),/simulated lock/);
  assert.equal(fs.readFileSync(path.join(target,'old'),'utf8'),'old');
  const backup=Install.swap(target,p,backups);assert.equal(fs.readFileSync(path.join(backup,'old'),'utf8'),'old');assert.equal(JSON.parse(fs.readFileSync(path.join(target,'manifest.json'))).version,'0.7.5');
 }finally{fs.rmSync(dir,{recursive:true,force:true})}
});
test('GitHub asset redirect never forwards private token; untrusted redirect rejected',async()=>{
 const calls=[];const token='secret-test-token';
 const fetcher=async(url,opt)=>{calls.push({url:String(url),headers:opt.headers});return calls.length===1?new Response(null,{status:302,headers:{location:'https://release-assets.githubusercontent.com/sample'}}):new Response('package')};
 assert.equal((await U.github('https://api.github.com/repos/a/b/releases/assets/1',token,{binary:true,fetcher})).toString(),'package');
 assert.equal(calls[0].headers.Authorization,'Bearer '+token);assert.equal(calls[1].headers.Authorization,undefined);
 await assert.rejects(U.github('https://api.github.com/repos/a/b/releases/assets/1',token,{binary:true,fetcher:async()=>new Response(null,{status:302,headers:{location:'https://example.com/steal'}})}),/redirect/);
});
test('release channels: stable excludes previews, beta includes stable, highest numeric version and no downgrade',()=>{
 const make=(v,prerelease=false,draft=false,valid=true)=>({tag_name:'v'+v,prerelease,draft,assets:valid?[{name:'WingShelf-v'+v+'.emcupdate',state:'uploaded',id:10,size:100}]:[]});
 const r=[make('0.8.0',true),make('0.7.9'),make('0.7.10'),make('1.0.0',false,true),make('0.9.0',false,false,false),make('00.9.0')];
 assert.equal(U.selectRelease(r,'0.7.5','stable').version,'0.7.10');
 assert.equal(U.selectRelease(r,'0.7.5','beta').version,'0.8.0');
 assert.equal(U.selectRelease(r,'0.8.0','stable').available,false);
 assert.equal(U.selectRelease([make('0.7.5')],'0.7.5','stable').available,true);
 assert.equal(U.selectRelease([make('0.8.0',true)],'0.7.5','stable').available,false);
 assert.throws(()=>U.selectRelease(r,'0.7.5','invalid'));
});
test('public GitHub requests do not send credentials, channel preference and check throttle persist',async()=>{
 const calls=[];await U.latest('','0.7.5','stable',{fetcher:async(url,opt)=>{calls.push(opt.headers);return new Response('[]')}});
 assert.equal(calls[0].Authorization,undefined);
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'ws-channel-'));
 try{const p=U.preferences(root);assert.equal(p.channel,'stable');assert(U.shouldCheck(p,36000000));p.channel='beta';p.checked.beta=36000000;U.savePreferences(p,root);const saved=U.preferences(root);assert.equal(saved.channel,'beta');assert(!U.shouldCheck(saved,36000001));assert(U.shouldCheck(saved,36000000+21600000));}finally{fs.rmSync(root,{recursive:true,force:true})}
});
test('real HTTPS transport works in an Eagle renderer with a foreign URL global and no AbortSignal.timeout',async()=>{
 const filename=require.resolve('../js/updates.cjs'),source=fs.readFileSync(filename,'utf8'),calls=[];
 const fakeHttps={get(url,options,listener){
  // The actual Node overload misinterprets the second object as a listener
  // when a renderer URL object is not recognised. Assert the real adapter's contract.
  assert.equal(typeof url,'string');assert.equal(typeof listener,'function');assert.equal(options.signal,undefined);
  calls.push({url,headers:options.headers});
  const req=new EventEmitter();req.setTimeout=()=>req;req.destroy=e=>{if(e)req.emit('error',e);req.emit('close')};
  const redirect=calls.length===1,body=Readable.from([Buffer.from(redirect?'':'package')]);
  body.statusCode=redirect?302:200;body.headers=redirect?{location:'https://release-assets.githubusercontent.com/test'}:{};
  body.once('close',()=>req.emit('close'));queueMicrotask(()=>listener(body));return req;
 }};
 const mod={exports:{}},foreignURL=class{constructor(){throw Error('DOM URL must not be used')}};
 const wrapped=name=>name==='https'||name==='node:https'?fakeHttps:require(name);
 vm.runInNewContext(source,{module:mod,exports:mod.exports,require:wrapped,URL:foreignURL,AbortSignal:{},Buffer,process,setTimeout,clearTimeout},{filename});
 const result=await mod.exports.github('https://api.github.com/repos/Tintos-ui/WingShelf/releases/assets/1','private-token',{binary:true});
 assert.equal(result.toString(),'package');assert.equal(calls[0].headers.Authorization,'Bearer private-token');assert.equal(calls[1].headers.Authorization,undefined);
 assert.equal(calls[1].url,'https://release-assets.githubusercontent.com/test');
});

test('manual update waits for complete Eagle exit, cancellation never permits a swap, no process termination or relaunch',()=>{
 let active=true,prompts=0;
 Install.waitForManualExit(()=>active,()=>{prompts++;active=false;return true});
 assert.equal(prompts,1);
 Install.waitForManualExit(()=>false,()=>{throw Error('unnecessary prompt')});
 assert.throws(()=>Install.waitForManualExit(()=>true,()=>false),/cancelled/);
 assert.throws(()=>Install.waitForManualExit(()=>true,()=>true),/still running/);
 let script='';assert(Install.promptExit((command,args)=>{assert(command.endsWith('powershell.exe'));script=args.at(-1)}));
 assert.match(script,/Exit Eagle completely/);assert.match(script,/start Eagle manually/);
 assert.doesNotMatch(script,/Stop-Process|Start-Process|taskkill/i);
 Install.notifyInstalled('0.8.7',(command,args,options)=>{assert.match(args.at(-1),/Start Eagle again/);assert.equal(options.env.WINGSHELF_VERSION,'0.8.7')});
});
test('loaded plugin confirms a manually installed update and keeps backup',()=>{
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'ws-confirm-test-'));
 try{
  fs.writeFileSync(path.join(root,'last-install.json'),JSON.stringify({state:'installed',version:'0.8.7',backup:'old'}));
  assert(!Install.confirmStartup('0.8.6',root));assert(Install.confirmStartup('0.8.7',root));
  const history=JSON.parse(fs.readFileSync(path.join(root,'last-install.json')));
  assert.equal(history.state,'confirmed');assert.equal(history.backup,'old');
 }finally{fs.rmSync(root,{recursive:true,force:true})}
});

test('Connect distinguishes a current redistribution, a newer Beta and an older signed package',()=>{
 // Fixed historical inputs, independent of the current manifest and UI mocks.
 const installed='0.10.48';
 function release(version,id,prerelease){
   const channel=prerelease?'beta':'stable';
   const sample=fixture({},version,channel);
   const pkg=U.verifyPackage(sample.raw,publicKey);
   assert.equal(pkg.m.version,version);
   assert.equal(pkg.m.channel,channel);
   const changed={...sample.e,manifest:b64(JSON.stringify({...pkg.m,channel:prerelease?'stable':'beta'}))};
   assert.throws(()=>U.verifyPackage(Buffer.from(JSON.stringify(changed)),publicKey),/signatur/);
   assert.throws(()=>U.verifyPackage(sample.raw),/signatur/);
   return {tag_name:'v'+version,prerelease,draft:false,
     assets:[{name:'WingShelf-v'+version+'.emcupdate',id,state:'uploaded',size:sample.raw.length}]};
 }
 const older=release('0.10.47',1,false),current=release('0.10.48',2,false),future=release('0.11.0',3,true);
 for(const channel of ['stable','beta']){
   assert.deepEqual(U.selectRelease([older],installed,channel),{available:false});
   const same=U.selectRelease([current,older],installed,channel);
   assert.equal(same.asset,2);
   assert.equal(U.compare(same.version,installed),0);
 }
 const list=[future,current,older];
 assert.equal(U.selectRelease(list,installed,'stable').asset,2);
 const newer=U.selectRelease(list,installed,'beta');
 assert.equal(newer.asset,3);
 assert.equal(U.compare(newer.version,installed),1);
 for(const invalid of [{...future,draft:true},{...future,assets:current.assets},
                       {...future,assets:future.assets.concat(future.assets)}]){
   assert.deepEqual(U.selectRelease([invalid],installed,'beta'),{available:false});
 }
});
