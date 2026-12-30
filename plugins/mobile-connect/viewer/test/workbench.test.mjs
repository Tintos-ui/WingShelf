import {test} from 'node:test';
import assert from 'node:assert/strict';
import {sequence,suggestions,related} from '../public/workbench.mjs';
test('numbered titles use fixed selection order and reject invalid prefixes',()=>{
 assert.deepEqual(sequence(' Trip ',2),['Trip 001','Trip 002']);
 for(const p of ['','../bad','A:'])assert.throws(()=>sequence(p,1));
});
test('tag suggestions need repeated words without generic camera names',()=>{
 assert.deepEqual(suggestions([{name:'IMG_Alps 2020'},{name:'alps beach'}]),['alps']);
});
test('shared tags outrank folders and formats alone never imply related items',()=>{
 const x={id:'x',tags:['Sky'],folders:['F'],ext:'jpg'};
 const hits=related(x,[x,{id:'b',folders:['F']},{id:'a',tags:['sky']},{id:'c',ext:'jpg'}]);
 assert.deepEqual(hits.map(h=>h.id),['a','b']);
 assert.match(hits[0].reason,/sky/i);
});
