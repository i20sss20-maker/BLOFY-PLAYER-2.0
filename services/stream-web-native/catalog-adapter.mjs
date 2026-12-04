// Bounded streaming page reader: no full-catalog buffering.
export async function readPage(reader,{offset,limit,match,maxBytes=100*1024*1024}){
 const decoder=new TextDecoder("utf-8",{fatal:true}),items=[];
 let state="start",item="",depth=0,quoted=false,escaped=false,seen=0,bytes=0;
 function consume(text){
  for(const ch of text){
   if(state==="object"){
    item+=ch;if(item.length>200000)throw Error("catalog_item_too_large");
    if(escaped){escaped=false;continue;}
    if(quoted&&ch==="\\"){escaped=true;continue;}
    if(ch==='"'){quoted=!quoted;continue;}
    if(!quoted){if(ch==="{")depth++;else if(ch==="}")depth--;}
    if(depth!==0)continue;
    const row=JSON.parse(item);if(match(row)){if(seen>=offset){if(items.length>=limit)return true;items.push(row);}seen++;}
    item="";state="delimiter";continue;
   }
   if(/\s/.test(ch))continue;
   if(state==="start"&&ch==="["){state="first";continue;}
   if((state==="first"||state==="value")&&ch==="{"){state="object";item="{";depth=1;quoted=false;escaped=false;continue;}
   if(state==="delimiter"&&ch===","){state="value";continue;}
   if((state==="first"||state==="delimiter")&&ch==="]"){state="closed";continue;}
   throw Error("invalid_catalog");
  }
  return false;
 }
 for(;;){
  const part=await reader.read();
  if(part.done){if(consume(decoder.decode()))return {items,hasMore:true,nextOffset:offset+items.length};if(state!=="closed")throw Error("catalog_truncated");return {items,hasMore:false,nextOffset:offset+items.length};}
  bytes+=part.value.byteLength;if(bytes>maxBytes)throw Error("catalog_byte_limit");
  if(consume(decoder.decode(part.value,{stream:true})))return {items,hasMore:true,nextOffset:offset+items.length};
 }
}
export function normalizeSearch(value){return String(value||"").normalize("NFKC").toLowerCase().replace(/[\u064b-\u065f\u0670\u0640]/g,"").replace(/[أإآٱ]/g,"ا").replace(/ى/g,"ي").replace(/\s+/g," ").trim();}
const actions=new Set(["get_live_categories","get_vod_categories","get_series_categories","get_vod_info","get_series_info","get_short_epg"]);
export function catalogQuery(url){
 const params=new URLSearchParams(),action=url.searchParams.get("action");
 if(!actions.has(action))throw Error("invalid_action");params.set("action",action);
 for(const k of ["category_id","series_id","vod_id","stream_id","limit"]){const value=url.searchParams.get(k);if(value!==null){if(!/^[0-9]{1,15}$/.test(value))throw Error("invalid_parameter");params.set(k,value);}}
 return params;
}
export function pageQuery(url){
 const kind=url.searchParams.get("kind"),action={live:"get_live_streams",movie:"get_vod_streams",series:"get_series"}[kind];
 if(!["live","movie","series"].includes(kind))throw Error("invalid_kind");
 const cat=url.searchParams.get("category_id")||"",query=normalizeSearch((url.searchParams.get("query")||"").slice(0,75));
 if(cat&&!/^[0-9]{1,15}$/.test(cat))throw Error("invalid_category");
 const integer=(name,fallback,max)=>{const raw=url.searchParams.get(name);if(raw===null)return fallback;if(!/^\d{1,8}$/.test(raw)||Number(raw)>max)throw Error("invalid_page");return Number(raw);};
 const offset=integer("offset",0,10000),limit=integer("limit",30,48);if(limit<1)throw Error("invalid_page");
 const params=new URLSearchParams({action});if(cat)params.set("category_id",cat);
 return {kind,params,offset,limit,cat,query,match:row=>(!cat||String(row.category_id||"")===cat)&&(!query||normalizeSearch(row.name||row.title).includes(query))};
}
export function createCatalogAdapter({origin,tokenFromCookie,fetcher=fetch,maxConcurrent=8,nativePages=false}){
 let active=0;
 return async function catalog({url,headers,signal}){
  const token=tokenFromCookie(headers.cookie);if(!token)return {status:401,body:{error:"activation_required"}};
  let query;try{query=url.pathname==="/api/page"?pageQuery(url):{params:catalogQuery(url)};}catch{return {status:400,body:{error:"invalid_catalog_query"}};}
  if(active>=maxConcurrent)return {status:429,body:{error:"catalog_busy"}};
  active++;let reader;
  try{
   const target=new URL("/player_api.php",origin);
   if(nativePages&&query.kind){const params=new URLSearchParams({action:"get_blofy_web_page",kind:query.kind,offset:String(query.offset),limit:String(query.limit)});if(query.cat)params.set("category_id",query.cat);if(query.query)params.set("query",query.query);target.search=params.toString();}
   else target.search=query.params.toString();
   const r=await fetcher(target,{headers:{Authorization:"Bearer "+token,Accept:"application/json","accept-encoding":"gzip"},redirect:"error",cache:"no-store",signal:AbortSignal.any([signal,AbortSignal.timeout(45000)])});
   if(!r.ok){await r.body?.cancel();return {status:[401,403,429].includes(r.status)?r.status:502,body:{error:"catalog_unavailable"}};}
   reader=r.body?.getReader();if(!reader)throw Error("missing_body");
   if(query.kind&&!nativePages)return {status:200,body:{...await readPage(reader,query),kind:query.kind}};
   const decoder=new TextDecoder("utf-8",{fatal:true});let size=0,text="";
   for(;;){const p=await reader.read();if(p.done)break;size+=p.value.byteLength;if(size>8*1024*1024)throw Error("catalog_details_too_large");text+=decoder.decode(p.value,{stream:true});}
   const data=JSON.parse(text+decoder.decode());
   if(query.kind){
    if(data?.user_info?.auth===0)return {status:401,body:{error:"activation_required"}};
    if(data?.ok!==true||data.kind!==query.kind||!Array.isArray(data.items)||data.items.length>query.limit||data.nextOffset!==query.offset+data.items.length||typeof data.hasMore!=="boolean"||(data.hasMore&&data.items.length!==query.limit))throw Error("invalid_native_page");
    return {status:200,body:{kind:data.kind,items:data.items,nextOffset:data.nextOffset,hasMore:data.hasMore}};
   }
   if(data?.user_info?.auth===0)return {status:401,body:{error:"activation_required"}};
   return {status:200,body:data};
  }catch{return {status:502,body:{error:"catalog_unavailable"}};}
  finally{try{await reader?.cancel();}catch{}active--;}
 };
}
