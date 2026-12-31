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

test('rename plans protect existing names and keep literal replacement and numbering deterministic',async()=>{
 const {renamePlan}=await import('../public/workbench.mjs');
 const rows=[{id:'a',name:'A.A'},{id:'b',name:'Beach'}];
 const plan=(options,taken=new Set())=>renamePlan(rows,options,taken);
 assert.deepEqual(plan({mode:'replace',find:'.',replacement:'$&'}),[{id:'a',before:'A.A',after:'A$&A'}]);
 assert.deepEqual(plan({mode:'affix',prefix:'[',suffix:']'}).map(x=>x.after),['[A.A]','[Beach]']);
 assert.deepEqual(plan({mode:'number',prefix:'Trip',start:'99',digits:'2'}).map(x=>x.after),['Trip 99','Trip 100']);
 assert.throws(()=>plan({mode:'replace',find:'A.A',replacement:'BEACH'}),/already/);
 assert.throws(()=>plan({mode:'replace',find:'A.A',replacement:'Cafe\u0301'},new Set(['café'])),/already/);
 for(const options of [{mode:'number',prefix:'A',start:'999999',digits:'2'},{mode:'number',prefix:'A',start:'1.5',digits:'2'},
   {mode:'replace',find:'missing',replacement:''},{mode:'replace',find:'A.A',replacement:'con'},
   {mode:'affix',prefix:'/'},{mode:'affix',prefix:'A'.repeat(240)},{mode:'unknown'}])assert.throws(()=>plan(options));
});
