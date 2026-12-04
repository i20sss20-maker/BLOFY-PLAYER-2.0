import test from 'node:test';
import assert from 'node:assert/strict';
import {projectIndexRow,publishCatalogRevision,searchCatalogIndex} from './index.mjs';
const scope='a'.repeat(64);
function mock(current=null){
 const log=[];return {log,connect:async()=>({query:async(sql,args)=>{
  log.push([sql,args]);return {rows:sql.startsWith('SELECT revision')&&current?[{revision:current}]:[]};
 },release:()=>log.push(['release'])})};
}
async function* rows(){yield {kind:'movie',item:{stream_id:123,name:'Example'}}}
function input(extra={}){return {scope,revision:'r2',previous:null,expectedCounts:{live:0,movie:1,series:0},rows:rows(),...extra}}
test('projection preserves series identity without playback credentials',()=>{
 const p=projectIndexRow('series',{series_id:22,id:90,name:'فِلم',password:'secret',stream_url:'secret',cast:['Example']});
 assert.equal(p.item_id,'22');assert.equal(p.title_norm,'فلم');assert.ok(!JSON.stringify(p).includes('secret'));
});
test('complete revision publishes only after verified counts and transaction commit',async()=>{
 const db=mock();assert.equal((await publishCatalogRevision(db,input())).counts.movie,1);
 const calls=db.log.map(x=>x[0]);assert.ok(calls.indexOf('COMMIT')>calls.findIndex(x=>x.startsWith('DELETE FROM')));assert.equal(calls.at(-1),'release');
});
for(const [name,current,extra] of [['revision conflict','r1',{}],['incomplete',null,{expectedCounts:{live:0,movie:2,series:0}}],['unexpected extra',null,{expectedCounts:{live:0,movie:0,series:0}}]])
 test(name+' rolls back without publishing',async()=>{
  const db=mock(current);await assert.rejects(publishCatalogRevision(db,input(extra)));
  assert.ok(db.log.some(x=>x[0]==='ROLLBACK'));assert.ok(!db.log.some(x=>x[0]==='COMMIT'));
 });
test('scoped normalized query and pagination',async()=>{
 const db={query:async(sql,args)=>{assert.equal(args[0],scope);assert.equal(args[2],'فلم');assert.equal(args[3],2);assert.equal(args[6],'r2');return {rows:[{item_id:'1'},{item_id:'2'}]}}};
 assert.deepEqual(await searchCatalogIndex(db,{scope,revision:'r2',kind:'movie',query:'فِلم',limit:1}),{items:[{item_id:'1'}],hasMore:true,nextOffset:1});
});
test('untrusted scope rejected before database call',async()=>{
 await assert.rejects(searchCatalogIndex({query:()=>{throw Error('unexpected database call')}},{scope:'bad',kind:'movie',query:'x'}),/invalid_search_input/);
});

test('missing revision must not be mistaken for an authoritative empty library',async()=>{
 const input={scope,revision:'old',kind:'movie',query:'Test'};
 await assert.rejects(searchCatalogIndex({query:async()=>({rows:[]})},input),/catalog_index_not_ready/);
 assert.deepEqual(await searchCatalogIndex({query:async()=>({rows:[{item_id:null,revision:'old'}]})},input),{items:[],hasMore:false,nextOffset:0});
 await assert.rejects(searchCatalogIndex({query:()=>{throw Error('must not call')}},{...input,revision:undefined}),/invalid_search_input/);
});
