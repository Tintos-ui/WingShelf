'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('fs/promises');
const os=require('os');
const path=require('path');
const {defaults,normalize,load,save,mayAutostart,withPassword}=require('../js/settings.cjs');
const {scryptSync}=require('crypto');
test('legacy settings migrate without changing library scope, manual start, normalize and persist atomically outside library',async()=>{
 const root=await fs.mkdtemp(path.join(os.tmpdir(),'connect-settings-'));const file=path.join(root,'settings.json');
 try{
  assert.deepEqual(load(file),defaults);assert.equal(defaults.mode,'password');assert(!defaults.autoStart);assert(!defaults.passwordHash);
  const bad=normalize({port:1,host:'public',mode:'none',autoStart:true});
  assert.equal(bad.port,41732);assert.equal(bad.host,'0.0.0.0');assert.equal(bad.mode,'password');assert.equal(bad.autoStart,false);assert.equal(normalize({}).mode,'password');
  const s=save({...defaults,mode:'password',port:41733,autoStart:true,autoLibrary:path.join(root,'A.library')},file);
  assert.deepEqual(load(file),s);assert(mayAutostart(s,s.autoLibrary));
  const legacy=save({...defaults,mode:'test',autoStart:true,autoLibrary:path.join(root,'A.library')},file);
  assert.deepEqual(load(file),legacy);assert.equal(legacy.mode,'test');assert(mayAutostart(legacy,legacy.autoLibrary));
  assert.deepEqual(await fs.readdir(root),['settings.json']);
  await fs.writeFile(file,'bad');assert.throws(()=>load(file),/Could not read settings/);
 }finally{await fs.rm(root,{recursive:true,force:true})}
});
test('password salted and never stored in plaintext; autostart only for exact accepted library',async()=>{
 const a=path.resolve('A.library'),b=path.resolve('B.library');
 const s=await withPassword({...defaults,mode:'password',autoStart:true,autoLibrary:a},'Some-test-password');
 assert.equal(s.passwordHash,scryptSync('Some-test-password',s.salt,64).toString('hex'));
 assert(!JSON.stringify(s).includes('Some-test-password'));
 assert(mayAutostart(s,a));assert(!mayAutostart(s,b));assert(!mayAutostart({...s,autoStart:false},a));
 assert.deepEqual(await withPassword(s,''),s);
 await assert.rejects(withPassword(s,'short'));
 assert.notEqual((await withPassword(s,'Some-test-password')).salt,s.salt);
});
