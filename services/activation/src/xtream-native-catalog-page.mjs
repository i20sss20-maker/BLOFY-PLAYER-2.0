import {gatewayOrderedItemsPageQuery,gatewayOrderCursor} from './xtream-gateway-query.mjs';

export function parseNativeCatalogPage(params){
 const kind=params.get('kind');
 if(!['live','movie','series'].includes(kind))throw Error('invalid_kind');
 const integer=(name,fallback,max)=>{const raw=params.get(name);if(raw===null)return fallback;if(!/^\\d{1,8}$/.test(raw)||Number(raw)>max)throw Error('invalid_page');return Number(raw);};
 const offset=integer('offset',0,10000),limit=integer('limit',30,48);
 const category=params.get('category_id')||'';
 if(limit<1||category&&!/^[1-9][0-9]{0,14}$/.test(category))throw Error('invalid_page');
 const search=String(params.get('query')||'').slice(0,75).normalize('NFKC').toLowerCase().replace(/[ً-ٰٟـ]/g,'').replace(/[أإآٱ]/g,'ا').replace(/ى/g,'ي').replace(/\\s+/g,' ').trim().slice(0,75);
 return {kind,offset,limit,category,search};
}

export async function nativeCatalogPage({request,sourceId,filter,hidden,query,format,aborted=()=>false,clock=Date.now}){
 const {kind,offset,limit,search}=request;
 const items=[];let cursor=null,skipped=0;const started=clock();
 for(;;){
  if(aborted()||clock()-started>30000)throw Error('native_catalog_timeout');
  const page=gatewayOrderedItemsPageQuery(kind,cursor,{sourceId,filter,search,pageSize:256});
  const rows=await query(page);
  if(aborted()||clock()-started>30000)throw Error('native_catalog_timeout');
  for(const row of rows){
   if(hidden?.has(String(row.source_id)))continue;
   if(skipped<offset){skipped++;continue;}
   if(items.length===limit)return {ok:true,kind,items,hasMore:true,nextOffset:offset+items.length};
   items.push(format(kind,row));
  }
  if(rows.length<256)return {ok:true,kind,items,hasMore:false,nextOffset:offset+items.length};
  cursor=gatewayOrderCursor(rows[rows.length-1]);
 }
}
