import test from 'node:test';
import assert from 'node:assert/strict';
import {comparisonReady,splitPercent,toneSample,sampleSize} from '../public/media-wall.mjs';

test('only two distinct loaded originals can be compared',()=>{
 const a={id:'a',ext:'jpg'},b={id:'b',ext:'png'};
 const img={complete:true,naturalWidth:200,naturalHeight:100,dataset:{original:'true'}};
 assert.ok(comparisonReady([a,b],[img,img]));
 for(const rows of [[a],[a,a],[a,b,a],...[ 'gif','mp4','svg' ].map(ext=>[a,{...b,ext}])])
   assert.equal(comparisonReady(rows,[img,img]),false);
 for(const bad of [{complete:false},{naturalWidth:0},{naturalHeight:0},{dataset:{original:'false'}}])
   assert.equal(comparisonReady([a,b],[img,{...img,...bad}]),false);
 assert.equal(comparisonReady([a,b],[null,img]),false);
});
test('divider clamps to either edge and recovers invalid input',()=>{
 assert.deepEqual(['0',-5,38,100,110,NaN,'bad'].map(splitPercent),[0,0,38,100,100,50,50]);
});

test('brightness uses alpha coverage and visible samples only',()=>{
 const {bins,mean}=toneSample(Uint8ClampedArray.from([0,0,0,255,255,255,255,255,0,255,0,0]));
 assert.equal(bins.length,32);assert.equal(bins[0],.5);assert.equal(bins[31],.5);assert.equal(mean,128);
 assert.equal(toneSample(Uint8ClampedArray.from([0,0,0,255,255,255,255,85])).mean,64);
 assert.equal(toneSample(new Uint8ClampedArray(4)),null);
 assert.throws(()=>toneSample(new Uint8ClampedArray(160*160*4+4)),RangeError);
 assert.throws(()=>toneSample(new Uint8ClampedArray(5)),RangeError);
});
test('sample size is bounded in both orientations, including extreme ratios',()=>{
 assert.deepEqual(sampleSize(8000,4000),[160,80]);
 assert.deepEqual(sampleSize(1,8000),[1,160]);
 assert.deepEqual(sampleSize(7,11),[7,11]);
});
