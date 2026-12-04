// Run only against the disposable PostgreSQL service in the dedicated QA job.
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import pg from 'pg';
const {Pool}=pg;
import {publishCatalogSnapshot,searchCatalogIndex} from './postgres-catalog-index.mjs';
const url=process.env.BLOFY_QA_POSTGRES_URL;
if(process.env.BLOFY_QA_DISPOSABLE_DB!=='1'||!url)throw Error('disposable_qa_database_required');
const target=new URL(url);
if(!['127.0.0.1','localhost'].includes(target.hostname)||target.pathname!=='/blofy_web_qa')throw Error('invalid_qa_database');
const pool=new Pool({connectionString:url,max:2,statement_timeout:30000});
const a='a'.repeat(64),b='b'.repeat(64);
const rows=Array.from({length:10000},(_,i)=>({stream_id:i+1,name:'Synthetic Feature '+(i+1),category_id:1}));
rows[9999]={stream_id:10000,name:'الرِّحلة',name_en:'The Journey',category_id:2,cast:['Example Actor'],year:2020};
const publish=(scope,revision,previousRevision,rows)=>publishCatalogSnapshot(pool,{scope,kind:'movie',revision,previousRevision,expectedCount:rows.length,rows,complete:true});
const search=(scope,revision,query,category='')=>searchCatalogIndex(pool,{scope,revision,kind:'movie',query,category,limit:8});
try{
 await pool.query(await readFile(new URL('./postgres-search-index.sql',import.meta.url),'utf8'));
 const start=Date.now();await publish(a,'r1',null,rows);
 console.log('synthetic index rows=10000 elapsed_ms='+String(Date.now()-start));
 await publish(b,'r1',null,[{stream_id:10000,name:'Different Account Private Film',category_id:2}]);
 assert.equal((await search(a,'r1','رحلة')).items[0].item_id,'10000');
 assert.equal((await search(a,'r1','The Journey')).items[0].item_id,'10000');
 assert.equal((await search(a,'r1','Example Actor 2020')).items[0].item_id,'10000');
 assert.equal((await search(a,'r1','The Journey','1')).items.length,0);
 assert.equal((await search(b,'r1','The Journey')).items.length,0);
 assert.equal((await search(a,'r1','Different Account Private Film')).items.length,0);
 assert.equal((await search(a,'r1','Synthetic Feature')).hasMore,true);
 await assert.rejects(publish(a,'stale','old',rows.slice(0,1)),/catalog_revision_conflict/);
 assert.equal((await search(a,'r1','The Journey')).items[0].item_id,'10000');
 await publish(a,'r2','r1',[{stream_id:42,name:'Replacement Film',category_id:2}]);
 await assert.rejects(search(a,'r1','The Journey'),/catalog_index_not_ready/);
 assert.equal((await search(a,'r2','The Journey')).items.length,0);
 assert.equal((await search(a,'r2','Replacement Film')).items[0].item_id,'42');
 assert.equal((await search(b,'r1','Different Account Private Film')).items[0].item_id,'10000');
 await publish(a,'r3','r2',[]);
 assert.equal((await search(a,'r3','Replacement Film')).items.length,0);
 console.log('PASS: database schema, normalization, lookup, category, isolation, pagination, conflict rollback, deletion, and verified empty revision');
}finally{await pool.end()}
