import test from 'node:test';
import assert from 'node:assert/strict';
import {gatewayOrderedItemsPageQuery} from '../src/xtream-gateway-query.mjs';
const connectionString=process.env.BLOFY_NATIVE_CATALOG_TEST_DB;
test('SQL native title search runs on PostgreSQL and respects catalog source scope',{skip:!connectionString},async()=>{
 const {default:pg}=await import('pg');const db=new pg.Client({connectionString});
 const a='12345678-1234-4123-8123-123456789abc',b='22345678-1234-4123-8123-123456789abc';
 await db.connect();
 try{
  await db.query(`
   CREATE TEMP TABLE blofy_xtream_gateway_item_map(gateway_id bigint,server_id uuid,media_type text,source_id text);
   CREATE TEMP TABLE blofy_xtream_items(server_id uuid,media_type text,source_id text,category_id text,name text,custom_name text,icon_url text,custom_icon_url text,featured boolean,channel_number integer,container_extension text,metadata jsonb,source_sort_order integer,enabled boolean);
   CREATE TEMP TABLE blofy_xtream_servers(id uuid,priority integer,enabled boolean,publish_catalog boolean);
   CREATE TEMP TABLE blofy_xtream_categories(server_id uuid,media_type text,source_category_id text,name text,sort_order integer,enabled boolean);
   CREATE TEMP TABLE blofy_xtream_gateway_category_map(server_id uuid,media_type text,source_category_id text,gateway_id bigint);
  `);
  await db.query('INSERT INTO blofy_xtream_servers VALUES ($1,1,true,true),($2,2,true,true)',[a,b]);
  for(const [id,server,name,enabled] of [[1,a,'فيلم ### الأَكشن',true],[2,b,'فيلم الأكشن',true],[3,a,'فيلم الأكشن',false],[4,a,'Comedy 100%_',true]]){
   await db.query("INSERT INTO blofy_xtream_gateway_item_map VALUES ($1,$2,'movie',$3)",[id,server,String(id)]);
   await db.query("INSERT INTO blofy_xtream_items(server_id,media_type,source_id,name,source_sort_order,enabled) VALUES($1,'movie',$2,$3,$4,$5)",[server,String(id),name,id,enabled]);
  }
  const rows=(await db.query(gatewayOrderedItemsPageQuery('movie',null,{sourceId:a,search:'فيلم الاكشن',pageSize:10}))).rows;
  assert.deepEqual(rows.map(r=>Number(r.gateway_id)),[1]);
  const literal=(await db.query(gatewayOrderedItemsPageQuery('movie',null,{sourceId:a,search:'%_',pageSize:10}))).rows;
  assert.deepEqual(literal.map(r=>Number(r.gateway_id)),[4]);
 }finally{await db.end();}
});
