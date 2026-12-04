import test from 'node:test';
import assert from 'node:assert/strict';
import {indexCatalogRow,publishCatalogSnapshot,searchCatalogIndex} from './postgres-catalog-index.mjs';
const scope='a'.repeat(64),row={stream_id:12,name:'الرِّحلة',category_id:4,cast:['Actor'],password:'secret',stream_url:'https://secret'};
const input={scope,kind:'movie',revision:'r2',previousRevision:'r1',expectedCount:1,rows:[row],complete:true};
function fixture(revision=null,n=1,failInsert=false){
 const calls=[];let released=false;
 const c={query:async(sql,args)=>{calls.push({sql,args});if(sql.startsWith('SELECT revision'))return {rows:revision?[{revision}]:[]};if(sql.startsWith('SELECT count'))return {rows:[{n}]};if(failInsert&&sql.startsWith('INSERT INTO blofy_web_index.catalog_item'))throw Error('insert');return {rows:[]}},release(){released=true}};
 return {pool:{connect:async()=>c},calls,released:()=>released};
}
test('safe catalog projection preserves source identity and never stores raw credentials or URLs',()=>{
 const f=indexCatalogRow('movie',row);assert.equal(f.item_id,'12');assert.doesNotMatch(JSON.stringify(f),/secret/);assert.match(f.search_text,/الرحله/);
});
test('verified replacement is transactional',async()=>{
 const f=fixture('r1');assert.equal((await publishCatalogSnapshot(f.pool,input)).count,1);assert.equal(f.calls.at(-1).sql,'COMMIT');assert.equal(f.released(),true);
});
for(const [name,ctx,inp] of [['revision conflict',fixture('r3'),input],['count mismatch',fixture('r1',0),input],['failed insert',fixture('r1',1,true),input],['incomplete input',fixture('r1'),{...input,complete:false}],['incorrect input count',fixture('r1'),{...input,expectedCount:2}],['duplicate identities',fixture('r1'),{...input,rows:[row,row],expectedCount:2}]])test('reject '+name,async()=>{
 await assert.rejects(publishCatalogSnapshot(ctx.pool,inp));if(ctx.calls.length){assert.equal(ctx.calls.at(-1).sql,'ROLLBACK');assert.equal(ctx.released(),true)}
});
const args={scope,kind:'movie',query:'رحلة',revision:'r2',limit:1};
test('search uses scoped revision and bounded pagination',async()=>{
 let params;const r=await searchCatalogIndex({query:async(_sql,p)=>{params=p;return {rows:[{revision:'r2',item_id:'12',title:'A'},{revision:'r2',item_id:'13',title:'B'}]}}},args);
 assert.equal(r.hasMore,true);assert.equal(r.items[0].item_id,'12');assert.equal(params[0],scope);assert.equal(params[2],'r2');
});
test('verified empty index result is distinct from unavailable index',async()=>{
 const r=await searchCatalogIndex({query:async()=>({rows:[{revision:'r2',item_id:null}]})},args);assert.deepEqual(r.items,[]);assert.equal(r.hasMore,false);
 await assert.rejects(searchCatalogIndex({query:async()=>({rows:[]})},args),/catalog_index_not_ready/);
});
