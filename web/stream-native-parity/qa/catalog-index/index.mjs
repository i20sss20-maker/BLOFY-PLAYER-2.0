// QA core: trusted server integration only, not a public route.
// Authorization and proof of a complete upstream revision MUST be supplied by the caller.
import {normalizeSearch} from '../../smart-catalog-search.mjs';
const kinds=['live','movie','series'];
const scopeOk=s=>typeof s==='string'&&/^[a-f0-9]{64}$/.test(s);
const revOk=s=>typeof s==='string'&&/^[A-Za-z0-9_.:-]{1,128}$/.test(s);
const idOk=s=>/^[1-9][0-9]{0,14}$/.test(s);
function safeText(v,max){return typeof v==='string'?v.slice(0,max).trim():''}
export function projectIndexRow(kind,row){
 if(!kinds.includes(kind)||!row||typeof row!=='object')throw Error('invalid_index_row');
 const id=String(kind==='series'?row.series_id??row.id??'':row.stream_id??row.id??'');
 const category=String(row.category_id??'');
 const title=safeText(row.name,500)||safeText(row.title,500);
 if(!idOk(id)||!/^([0-9]{1,18})?$/.test(category)||!title)throw Error('invalid_index_identity');
 const aliases=['name','title','original_name','original_title','name_ar','name_en','title_ar','title_en'].map(k=>safeText(row[k],500));
 const info=row.info&&typeof row.info==='object'?row.info:{};
 const meta=['cast','actors','director','directors','year','release_year','release_date','releasedate'].flatMap(k=>[row[k],info[k]]).map(v=>typeof v==='number'?String(v):Array.isArray(v)?v.slice(0,32).map(x=>safeText(typeof x==='object'&&x?x.name:x,100)).join(' '):safeText(v,1000));
 return {kind,item_id:id,category_id:category,title,title_norm:normalizeSearch(title),search_norm:normalizeSearch([...aliases,...meta].join(' ')).slice(0,8000)};
}
export async function publishCatalogRevision(pool,{scope,revision,previous,expectedCounts,rows}){
 if(!scopeOk(scope)||!revOk(revision)||previous!==null&&!revOk(previous)||revision===previous||
    !expectedCounts||!kinds.every(k=>Number.isSafeInteger(expectedCounts[k])&&expectedCounts[k]>=0)||
    kinds.reduce((n,k)=>n+expectedCounts[k],0)>500000||!rows?.[Symbol.asyncIterator])throw Error('invalid_revision_input');
 const client=await pool.connect();let begun=false;
 const counts={live:0,movie:0,series:0};let batch=[];
 async function flush(){
  if(!batch.length)return;
  await client.query(`INSERT INTO blofy_web_catalog_qa.items(scope,revision,kind,item_id,category_id,title,title_norm,search_norm)
   SELECT $1,$2,r.kind,r.item_id,r.category_id,r.title,r.title_norm,r.search_norm
   FROM jsonb_to_recordset($3::jsonb) AS r(kind text,item_id text,category_id text,title text,title_norm text,search_norm text)`,[scope,revision,JSON.stringify(batch)]);
  batch=[];
 }
 try{
  await client.query('BEGIN');begun=true;
  await client.query("SELECT pg_advisory_xact_lock(hashtextextended($1,0))",[scope]);
  const active=await client.query('SELECT revision FROM blofy_web_catalog_qa.active_revision WHERE scope=$1',[scope]);
  if((active.rows[0]?.revision??null)!==previous)throw Error('revision_conflict');
  for await(const entry of rows){
   const item=projectIndexRow(entry?.kind,entry?.item);
   if(++counts[item.kind]>expectedCounts[item.kind])throw Error('revision_count_mismatch');
   batch.push(item);if(batch.length>=500)await flush();
  }
  if(kinds.some(k=>counts[k]!==expectedCounts[k]))throw Error('revision_incomplete');
  await flush();
  await client.query(`INSERT INTO blofy_web_catalog_qa.active_revision(scope,revision) VALUES($1,$2)
   ON CONFLICT(scope) DO UPDATE SET revision=EXCLUDED.revision,published_at=now()`,[scope,revision]);
  await client.query('DELETE FROM blofy_web_catalog_qa.items WHERE scope=$1 AND revision<>$2',[scope,revision]);
  await client.query('COMMIT');begun=false;
  return {revision,counts};
 }catch(e){if(begun)try{await client.query('ROLLBACK')}catch{}throw e}
 finally{client.release()}
}
export async function searchCatalogIndex(db,{scope,revision,kind,query,offset=0,limit=48,category=''}){
 if(!scopeOk(scope)||!revOk(revision)||!kinds.includes(kind)||!Number.isSafeInteger(offset)||offset<0||offset>10000||
    !Number.isSafeInteger(limit)||limit<1||limit>48||!/^([0-9]{1,18})?$/.test(category))throw Error('invalid_search_input');
 const q=normalizeSearch(String(query??'').slice(0,75));
 if(!q)return {items:[],hasMore:false,nextOffset:offset};
 // Revision match is part of the same SQL statement as the search, so the
 // result cannot cross a revision swap. Distinguish unavailable from empty.
 const result=await db.query(`SELECT p.item_id,p.kind,p.category_id,p.title,a.revision
 FROM blofy_web_catalog_qa.active_revision a LEFT JOIN LATERAL (
  SELECT i.item_id,i.kind,i.category_id,i.title,
  CASE WHEN i.title_norm=$3 THEN 4 WHEN i.title_norm LIKE $3||' %' THEN 3
  WHEN i.title_norm LIKE '%'||$3||'%' THEN 2 WHEN i.search_norm LIKE '%'||$3||'%' THEN 1 ELSE 0 END AS rank,
  similarity(i.title_norm,$3) AS sim
  FROM blofy_web_catalog_qa.items i
  WHERE i.scope=a.scope AND i.revision=a.revision AND i.kind=$2 AND ($5='' OR i.category_id=$5)
  AND (i.search_norm LIKE '%'||$3||'%' OR i.document @@ plainto_tsquery('simple',$3) OR (length($3)>=5 AND i.title_norm % $3))
  ORDER BY rank DESC,sim DESC,i.item_id ASC LIMIT $4 OFFSET $6
 ) p ON true WHERE a.scope=$1 AND a.revision=$7
 ORDER BY p.rank DESC,p.sim DESC,p.item_id ASC`,[scope,kind,q,limit+1,category,offset,revision]);
 if(!result.rows.length)throw Error('catalog_index_not_ready');
 const matched=result.rows.filter(row=>row.item_id!==null);
 const items=matched.slice(0,limit);
 return {items,hasMore:matched.length>limit,nextOffset:offset+items.length};
}
