import test from 'node:test';
import assert from 'node:assert/strict';
import {gestureAxis,dragOffset,swipeDirection,preloadOriginal} from '../public/navigation.mjs';
import {privateIPv4,localConnections,qrMatrix,connectionOptions} from '../connection.mjs';

test('swipe axis, thresholds, flicks, edges and elastic drag',()=>{
  assert.equal(gestureAxis(4,3),null);
  assert.equal(gestureAxis(-40,10),'horizontal');
  assert.equal(gestureAxis(10,65),'vertical');
  assert.equal(gestureAxis(32,32),null);
  const base={width:390,dy:5,elapsed:300,canPrev:true,canNext:true};
  assert.equal(swipeDirection({...base,dx:-120}),1);
  assert.equal(swipeDirection({...base,dx:120}),-1);
  assert.equal(swipeDirection({...base,dx:35}),0);
  assert.equal(swipeDirection({...base,dx:-35,elapsed:40}),1);
  assert.equal(swipeDirection({...base,dx:-120,dy:180}),0);
  assert.equal(swipeDirection({...base,dx:-120,canNext:false}),0);
  assert.equal(swipeDirection({...base,dx:120,canPrev:false}),0);
  assert.equal(dragOffset(-100,390,true,true),-100);
  assert.equal(dragOffset(-100,390,true,false),-25);
  assert.equal(dragOffset(800,390,true,true),390);
  assert(dragOffset(390,390,false,true)<70);
});
test('preload budget excludes animated GIF/WebP, video, unknown size and oversized media',()=>{
  const base={ext:'jpg',width:1800,height:1200,size:200000};
  assert(preloadOriginal(base));
  for(const ext of ['gif','webp','mp4','mkv','psd'])assert(!preloadOriginal({...base,ext}));
  assert(!preloadOriginal({...base,size:0}));
  assert(!preloadOriginal({...base,size:9*1024*1024}));
  assert(!preloadOriginal({...base,width:6000,height:4000}));
});
const mockInterfaces={
  NordLynx:[{family:'IPv4',address:'10.5.0.2',internal:false}],
  WLAN:[{family:'IPv4',address:'192.168.150.21',internal:false}],
  Loopback:[{family:'IPv4',address:'127.0.0.1',internal:true}],
  Public:[{family:'IPv4',address:'8.8.8.8',internal:false}],
  IPv6:[{family:'IPv6',address:'::1',internal:true}]
};
test('connection options choose WLAN, honor bind address, exclude public and loopback addresses',()=>{
  const base={host:'0.0.0.0',port:41732,localAddress:'127.0.0.1',interfaces:mockInterfaces};
  const rows=localConnections(base);
  assert.deepEqual(rows.map(x=>x.name),['WLAN','NordLynx']);
  assert.equal(rows[0].url,'http://192.168.150.21:41732');
  assert.equal(localConnections({...base,host:'127.0.0.1'}).length,0);
  assert.deepEqual(localConnections({...base,host:'10.5.0.2'}).map(x=>x.name),['NordLynx']);
  assert.equal(localConnections({...base,localAddress:'::ffff:10.5.0.2'})[0].name,'NordLynx');
  assert(privateIPv4('100.100.1.1'));
  assert(!privateIPv4('100.128.1.1'));
  assert(!privateIPv4('bad address'));
});
test('QR matrix valid size, exact deterministic data and finder patterns',()=>{
  const url='http://192.168.150.21:41732',m=qrMatrix(url);
  assert.equal(m.length,29);
  assert(m.every(r=>r.length===m.length&&r.every(x=>typeof x==='boolean')));
  assert.deepEqual(m,qrMatrix(url));
  assert.notDeepEqual(m,qrMatrix('http://192.168.150.22:41732'));
  for(const [x,y] of [[0,0],[m.length-7,0],[0,m.length-7]]){
    for(let i=0;i<7;i++)for(let j=0;j<7;j++){
      const expected=i===0||i===6||j===0||j===6||i>=2&&i<=4&&j>=2&&j<=4;
      assert.equal(m[y+i][x+j],expected);
    }
  }
  const options=connectionOptions({host:'0.0.0.0',port:41732,interfaces:mockInterfaces});
  assert.deepEqual(options[0].matrix,m);
  assert(!JSON.stringify(options).includes('password'));
});
