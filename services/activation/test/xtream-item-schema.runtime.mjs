import test from 'node:test';
import assert from 'node:assert/strict';
import pg from 'pg';
import {ensureXtreamItemPublisherColumns} from '../src/xtream-item-schema.mjs';

test('existing schema bypasses reader lock; real missing field times out safely and retries after release', {timeout:15000}, async()=>{
 const url=new URL(process.env.BLOFY_XTREAM_SCHEMA_TEST_DATABASE_URL||'');
 assert.equal(url.hostname,'127.0.0.1');
 assert.equal(url.pathname,'/blofy_activation');
 const pool=new pg.Pool({connectionString:url.toString(),ssl:false,max:3});
 const schema='xtream_ddl_qa_'+process.pid;
 const reader=await pool.connect(),writer=await pool.connect();
 try{
  await writer.query('CREATE SCHEMA '+schema);
  for(const c of [reader,writer])await c.query('SET search_path TO '+schema+', pg_catalog');
  await writer.query('CREATE TABLE blofy_xtream_items (id integer PRIMARY KEY, name text NOT NULL)');
  await writer.query("INSERT INTO blofy_xtream_items VALUES (1,'retained')");
  await writer.query('BEGIN');
  await writer.query('SELECT pg_advisory_xact_lock(718420679)');
  assert.equal(await ensureXtreamItemPublisherColumns(writer),true);
  await writer.query('COMMIT');
  await reader.query('BEGIN');
  await reader.query('SELECT * FROM blofy_xtream_items WHERE id=1');
  await writer.query('BEGIN');
  await writer.query('SELECT pg_advisory_xact_lock(718420679)');
  await writer.query("SET LOCAL statement_timeout='1500ms'");
  assert.equal(await ensureXtreamItemPublisherColumns(writer),false);
  const locks=await writer.query("SELECT mode FROM pg_locks WHERE pid=pg_backend_pid() AND relation=to_regclass('blofy_xtream_items')");
  assert.ok(!locks.rows.some(r=>r.mode==='AccessExclusiveLock'));
  await writer.query('COMMIT');
  await reader.query('COMMIT');
  await writer.query('ALTER TABLE blofy_xtream_items DROP COLUMN custom_name');
  await reader.query('BEGIN');
  await reader.query('SELECT * FROM blofy_xtream_items WHERE id=1');
  await writer.query('BEGIN');
  await writer.query('SELECT pg_advisory_xact_lock(718420679)');
  await assert.rejects(ensureXtreamItemPublisherColumns(writer),e=>e.code==='55P03');
  await writer.query('ROLLBACK');
  assert.equal((await reader.query('SELECT name FROM blofy_xtream_items WHERE id=1')).rows[0].name,'retained');
  await reader.query('COMMIT');
  await writer.query('BEGIN');
  await writer.query('SELECT pg_advisory_xact_lock(718420679)');
  assert.equal(await ensureXtreamItemPublisherColumns(writer),true);
  await writer.query('COMMIT');
  const {rows}=await writer.query('SELECT id,name,custom_name,featured FROM blofy_xtream_items');
  assert.deepEqual(rows,[{id:1,name:'retained',custom_name:null,featured:false}]);
 }finally{
  await reader.query('ROLLBACK').catch(()=>{});
  await writer.query('ROLLBACK').catch(()=>{});
  await writer.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');
  reader.release();writer.release();await pool.end();
 }
});
