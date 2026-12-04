// QA-only database adapter. Never accept a scope or snapshot from an HTTP client.
// The production caller must derive scope from verified entitlement and obtain a
// complete authoritative source snapshot. No credentials, playback URLs or raw
// provider objects are stored. This module does not connect or migrate on import.
import {normalizeSearch} from '../smart-catalog-search.mjs';
const kinds=new Set(['live','movie','series']);
function validateScope(scope,kind){
 if(typeof scope!=='string'||!/^[a-f0-9]{64}$/.test(scope)||!kinds.has(kind))throw Error('invalid_catalog_scope');
}
function field(value,max=500){return typeof value==='string'?value.slice(0,max):typeof value==='number'&&Number.isFinite(value)?String(value):''}
function flatten(value){if(Array.isArray(value))return value.slice(0,32).map(x=>field(typeof x==='object'&&x?x.name:x)).join(' ');return field(value)}
export function indexCatalogRow(kind,row){
 if(!kinds.has(kind)||!row||typeof row!=='object')throw Error('invalid_catalog_row');
 const id=String((kind==='series'?row.series_id:row.stream_id)??row.id??'');
 const category=String(row.category_id??'');
 if(!/^[1-9][0-9]{0,14}$/.test(id)||!/^[0-9]{0,18}$/.test(category))throw Error('invalid_catalog_identity');
 const info=row.info&&typeof row.info==='object'?row.info:{};
 const title=field(row.name||row.title||row.original_name||row.original_title);
 if(!title.trim())throw Error('invalid_catalog_title');
 const keys=['name','title','original_name','original_title','name_ar','name_en','title_ar','title_en','cast','actors','director','directors','year','release_year','release_date','releasedate'];
 const search=normalizeSearch(keys.flatMap(k=>[flatten(row[k]),flatten(info[k])]).join(' ')).slice(0,4096);
 if(!search)throw Error('invalid_catalog_search_text');
 return {item_id:id,category_id:category,title,search_text:search};
}
// Optimistic revision fence prevents a slow older snapshot overwriting newer data.
// The caller must prove the snapshot is complete, including a genuine zero count.
// Scope/kind writers serialize on a transaction-scoped advisory lock.
export async function publishCatalogSnapshot(pool,input){
 const {scope,kind,revision,previousRevision,expectedCount,rows,complete}=input||{};
 validateScope(scope,kind);
 if(complete!==true||!Array.isArray(rows)||!Number.isSafeInteger(expectedCount)||expectedCount!==rows.length||expectedCount<0||expectedCount>500000||
 typeof revision!=='string'||!revision.length||revision.length>128||previousRevision!==null&&(typeof previousRevision!=='string'||!previousRevision.length||previousRevision.length>128))throw Error('incomplete_catalog_snapshot');
 const data=rows.map(row=>indexCatalogRow(kind,row));
 if(new Set(data.map(x=>x.item_id)).size!==data.length)throw Error('duplicate_catalog_identity');
 const c=await pool.connect();
 try{
  await c.query('BEGIN');
  await c.query('SELECT pg_advisory_xact_lock(hashtext($1),hashtext($2))',[scope,kind]);
  const current=await c.query('SELECT revision FROM blofy_web_index.catalog_revision WHERE scope_key=$1 AND kind=$2',[scope,kind]);
  const observed=current.rows[0]?.revision??null;
  if(observed!==previousRevision)throw Error('catalog_revision_conflict');
  if(observed===revision)throw Error('catalog_revision_not_changed');
  await c.query('INSERT INTO blofy_web_index.catalog_revision(scope_key,kind,revision,item_count) VALUES($1,$2,$3,$4) ON CONFLICT(scope_key,kind) DO UPDATE SET revision=EXCLUDED.revision,item_count=EXCLUDED.item_count,published_at=now()',[scope,kind,revision,data.length]);
  await c.query('DELETE FROM blofy_web_index.catalog_item WHERE scope_key=$1 AND kind=$2',[scope,kind]);
  for(let offset=0;offset<data.length;offset+=500){
   await c.query('INSERT INTO blofy_web_index.catalog_item(scope_key,kind,item_id,category_id,title,search_text) SELECT $1,$2,x.item_id,x.category_id,x.title,x.search_text FROM jsonb_to_recordset($3::jsonb) AS x(item_id text,category_id text,title text,search_text text)',[scope,kind,JSON.stringify(data.slice(offset,offset+500))]);
  }
  const counted=await c.query('SELECT count(*)::int AS n FROM blofy_web_index.catalog_item WHERE scope_key=$1 AND kind=$2',[scope,kind]);
  if(counted.rows[0]?.n!==expectedCount)throw Error('catalog_count_mismatch');
  await c.query('COMMIT');
  return {revision,count:expectedCount};
 }catch(error){try{await c.query('ROLLBACK')}catch{}throw error}finally{c.release()}
}
// Results are identifiers and display titles, not playback grants. Production
// must check authorization again before resolving a media item or full metadata.
export async function searchCatalogIndex(pool,{scope,kind,query,category='',offset=0,limit=48,revision}){
 validateScope(scope,kind);
 if(typeof revision!=='string'||!revision.length||revision.length>128||
 !/^[0-9]{0,18}$/.test(String(category))||!Number.isSafeInteger(offset)||offset<0||offset>1000||
 !Number.isSafeInteger(limit)||limit<1||limit>48)throw Error('invalid_catalog_search_request');
 const q=normalizeSearch(String(query??'').slice(0,75));
 if(!q)return {items:[],hasMore:false,nextOffset:offset};
 const like='%'+q.replace(/[\\%_]/g,'\\$&')+'%';
 const result=await pool.query(
 "SELECT r.revision, p.item_id,p.category_id,p.title FROM blofy_web_index.catalog_revision r LEFT JOIN LATERAL (SELECT i.item_id,i.category_id,i.title FROM blofy_web_index.catalog_item i WHERE i.scope_key=r.scope_key AND i.kind=r.kind AND ($4='' OR i.category_id=$4) AND (i.search_text LIKE $5 ESCAPE '\\' OR i.document @@ plainto_tsquery('simple',$6) OR (length($6)>=5 AND i.search_text % $6)) ORDER BY (lower(i.title)=$6) DESC,(i.search_text LIKE $5 ESCAPE '\\') DESC,similarity(i.search_text,$6) DESC,i.item_id ASC LIMIT $7 OFFSET $8) p ON true WHERE r.scope_key=$1 AND r.kind=$2 AND r.revision=$3",
 [scope,kind,revision,String(category),like,q,limit+1,offset]);
 if(!result.rows.length)throw Error('catalog_index_not_ready');
 const matched=result.rows.filter(row=>row.item_id!==null).map(({item_id,category_id,title})=>({item_id,category_id,title}));
 const items=matched.slice(0,limit);
 return {items,hasMore:matched.length>limit,nextOffset:offset+items.length};
}
