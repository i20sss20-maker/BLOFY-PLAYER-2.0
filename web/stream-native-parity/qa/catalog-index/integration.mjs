// Disposable PostgreSQL only. Never connects to the production catalog.
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import pg from 'pg';
import {publishCatalogRevision,searchCatalogIndex} from './index.mjs';
const raw=process.env.BLOFY_QA_POSTGRES_URL;
if(process.env.BLOFY_QA_DISPOSABLE_DB!=='1'||!raw)throw Error('disposable_qa_database_required');
const url=new URL(raw);
if(!['127.0.0.1','localhost'].includes(url.hostname)||url.pathname!=='/blofy_web_qa')throw Error('invalid_qa_database');
const pool=new pg.Pool({connectionString:raw,max:2,statement_timeout:30000});
const a='c'.repeat(64),b='d'.repeat(64);
const movieCount=185000;
async function* dataset(){
 yield {kind:'live',item:{stream_id:9,name:'Fixture News',category_id:1}};
 for(let i=1;i<=movieCount;i++)yield {kind:'movie',item:{stream_id:i,name:i===movieCount?'الرِّحلة':'Fixture Movie '+i,name_en:i===movieCount?'The Journey':'',category_id:i===movieCount?2:1}};
 yield {kind:'series',item:{series_id:99,name:'Fixture Series',category_id:1}};
}
async function* one(name='Replacement Film'){yield {kind:'movie',item:{stream_id:42,name,category_id:2}}}
async function* empty(){}
const pub=(scope,revision,previous,rows,expectedCounts)=>publishCatalogRevision(pool,{scope,revision,previous,rows,expectedCounts});
const search=(scope,revision,kind,query,category='')=>searchCatalogIndex(pool,{scope,revision,kind,query,category,limit:8});
try{
 await pool.query(await readFile(new URL('./schema.sql',import.meta.url),'utf8'));
 const start=Date.now();
 await pub(a,'v1',null,dataset(),{live:1,movie:movieCount,series:1});
 console.log('Atomic revision: '+(movieCount+2)+' synthetic rows; publish_ms='+String(Date.now()-start));
 await pub(b,'v1',null,one('Scope Private Film'),{live:0,movie:1,series:0});
 assert.equal((await search(a,'v1','movie','رحلة')).items[0].item_id,String(movieCount));
 assert.equal((await search(a,'v1','movie','The Journey')).items[0].item_id,String(movieCount));
 assert.equal((await search(a,'v1','movie','The Journey','1')).items.length,0);
 assert.equal((await search(a,'v1','live','News')).items[0].item_id,'9');
 assert.equal((await search(a,'v1','series','Series')).items[0].item_id,'99');
 assert.equal((await search(b,'v1','movie','The Journey')).items.length,0);
 assert.equal((await search(a,'v1','movie','Scope Private Film')).items.length,0);
 assert.equal((await search(a,'v1','movie','Fixture Movie')).hasMore,true);
 await assert.rejects(pub(a,'bad','v1',one(),{live:0,movie:2,series:0}),/revision_incomplete/);
 await assert.rejects(pub(a,'stale','older',one(),{live:0,movie:1,series:0}),/revision_conflict/);
 assert.equal((await search(a,'v1','movie','The Journey')).items[0].item_id,String(movieCount));
 await pub(a,'v2','v1',one(),{live:0,movie:1,series:0});
 await assert.rejects(search(a,'v1','movie','The Journey'),/catalog_index_not_ready/);
 assert.equal((await search(a,'v2','live','News')).items.length,0);
 assert.equal((await search(a,'v2','movie','Replacement Film')).items[0].item_id,'42');
 assert.equal((await search(b,'v1','movie','Scope Private Film')).items[0].item_id,'42');
 await pub(a,'v3','v2',empty(),{live:0,movie:0,series:0});
 assert.equal((await search(a,'v3','movie','Replacement Film')).items.length,0);
 console.log('PASS: atomic multi-kind publication, normalized search, pagination, isolation, rollback, deletion, and verified empty revision.');
}finally{await pool.end()}
