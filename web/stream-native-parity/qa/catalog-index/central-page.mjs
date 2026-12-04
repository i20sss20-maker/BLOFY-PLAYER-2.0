// QA candidate for the existing central gateway, not a second database.
// Account/source and distributor visibility must be supplied by the trusted gateway.
const kinds=new Set(['live','movie','series']);
const uuid=/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i;
export function normalizeCentralQuery(v){
 return String(v??'').slice(0,75).toLowerCase().normalize('NFKD')
 .replace(/[\u0300-\u036f\u064b-\u065f\u0670\u0640]/g,'')
 .replace(/[إأآٱ]/g,'ا').replace(/ى/g,'ي').replace(/ؤ/g,'و').replace(/ئ/g,'ي').replace(/ة/g,'ه')
 .replace(/[٠-٩]/g,c=>String(c.charCodeAt(0)-1632)).replace(/[۰-۹]/g,c=>String(c.charCodeAt(0)-1776))
 .replace(/[^\p{L}\p{N}]+/gu,' ').trim().replace(/\s+/g,' ');
}
export function centralPageRequest(params){
 const kind=params.get('kind'),category=params.get('category_id')||'',raw=params.get('query')||'';
 function number(key,min,max,def){const v=params.get(key);if(v===null||v==='')return def;if(!/^[0-9]{1,5}$/.test(v)||Number(v)<min||Number(v)>max)throw Error('invalid_catalog_page');return Number(v)}
 if(!kinds.has(kind)||!/^[0-9]{0,15}$/.test(category)||raw.length>75)throw Error('invalid_catalog_page');
 return {kind,category,query:normalizeCentralQuery(raw),offset:number('offset',0,10000,0),limit:number('limit',1,48,36)};
}
export function buildCentralCatalogQuery({kind,sourceId,filter,hiddenIds,query,offset,limit}){
 if(!kinds.has(kind)||(sourceId!==null&&!uuid.test(String(sourceId)))||
 !Number.isSafeInteger(offset)||offset<0||offset>10000||!Number.isSafeInteger(limit)||limit<1||limit>48||
 typeof query!=='string'||query!==normalizeCentralQuery(query))throw Error('invalid_catalog_page');
 if(filter&&(!uuid.test(String(filter.server_id))||!String(filter.source_category_id??'')||
 sourceId&&String(filter.server_id).toLowerCase()!==String(sourceId).toLowerCase()))throw Error('invalid_catalog_filter');
 if(hiddenIds!==null&&!(hiddenIds instanceof Set))throw Error('catalog_visibility_unknown');
 const hidden=hiddenIds?[...hiddenIds].map(String):[];
 if(hidden.length>500000)throw Error('catalog_visibility_too_large');
 const title="COALESCE(NULLIF(i.custom_name,''),i.name)";
 const norm=x=>"btrim(regexp_replace(translate(lower(regexp_replace(coalesce("+x+",''),'[ً-ٰٟـ]','','g')),'إأآٱىؤئة٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹','اااايويه01234567890123456789'),'[^[:alnum:]ء-ي]+',' ','g'))";
 const fields=[title,"i.name",...['title','original_name','original_title','name_ar','name_en','title_ar','title_en','cast','actors','director','year','release_year','release_date','releasedate'].map(k=>"i.metadata->>'"+k+"'")];
 const searchable=norm("concat_ws(' ',"+fields.join(',')+")"),name=norm(title);
 const rank=query?"CASE WHEN "+name+"=$5 THEN 4 WHEN "+name+" LIKE $5||' %' THEN 3 WHEN "+name+" LIKE '%'||$5||'%' THEN 2 ELSE 1 END":"0";
 return {text:"SELECT m.gateway_id,i.server_id,i.source_id,i.category_id,"+title+" AS name, "+
 "COALESCE(NULLIF(i.custom_icon_url,''),i.icon_url) AS icon_url,i.featured,i.channel_number,i.container_extension,i.metadata, "+
 "cm.gateway_id AS category_gateway_id,c.name AS category_name,s.priority,"+rank+" AS web_rank "+
 "FROM blofy_xtream_gateway_item_map m JOIN blofy_xtream_items i ON i.server_id=m.server_id AND i.media_type=m.media_type AND i.source_id=m.source_id "+
 "JOIN blofy_xtream_servers s ON s.id=i.server_id "+
 "LEFT JOIN blofy_xtream_categories c ON c.server_id=i.server_id AND c.media_type=i.media_type AND c.source_category_id=i.category_id "+
 "LEFT JOIN blofy_xtream_gateway_category_map cm ON cm.server_id=i.server_id AND cm.media_type=i.media_type AND cm.source_category_id=i.category_id "+
 "WHERE m.media_type=$1 AND i.enabled=TRUE AND s.enabled=TRUE AND s.publish_catalog=TRUE AND s.deletion_requested_at IS NULL "+
 "AND (c.enabled IS NULL OR c.enabled=TRUE) AND ($2::uuid IS NULL OR i.server_id=$2::uuid) "+
 "AND ($3::uuid IS NULL OR (i.server_id=$3::uuid AND i.category_id::text=$4::text)) "+
 "AND NOT (i.source_id::text=ANY($6::text[])) "+
 (query?"AND NOT EXISTS (SELECT 1 FROM unnest(string_to_array($5::text,' ')) AS word(value) WHERE "+searchable+" NOT LIKE '%'||word.value||'%') ":"AND $5::text='' ")+
 "ORDER BY web_rank DESC,s.priority,m.gateway_id LIMIT $7 OFFSET $8",
 values:[kind,sourceId,filter?.server_id??null,filter?String(filter.source_category_id):null,query,hidden,limit+1,offset]};
}
export async function readCentralCatalogPage(pool,input,{format}){
 if(typeof format!=='function')throw Error('catalog_formatter_required');
 const query=buildCentralCatalogQuery(input),c=await pool.connect();let begun=false;
 try{
  await c.query('BEGIN READ ONLY');begun=true;
  await c.query("SET LOCAL statement_timeout='12000ms'");
  await c.query('SET LOCAL max_parallel_workers_per_gather=0');
  const result=await c.query(query);
  const items=result.rows.slice(0,input.limit).map(row=>format(input.kind,row));
  await c.query('COMMIT');begun=false;
  return {contract:'blofy-web-catalog-page-v1',kind:input.kind,items,hasMore:result.rows.length>input.limit,nextOffset:input.offset+items.length};
 }catch(e){if(begun)try{await c.query('ROLLBACK')}catch{}throw e}finally{c.release()}
}
