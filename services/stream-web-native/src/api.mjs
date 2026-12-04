// New UI talks only to the authenticated, same-origin BLOFY API contract.
// Never store access tokens, provider passwords or playback URLs in browser storage.
export class ApiError extends Error {
  constructor(status) { super("HTTP "+status); this.status=status; }
}
export async function request(path,{method="GET",body,signal}={}) {
  if(!/^\/api\/[a-z0-9/_?&=.%+*~-]+$/i.test(path)) throw new Error("Invalid API path");
  const response=await fetch(path,{method,credentials:"same-origin",cache:"no-store",
    redirect:"error",headers:{Accept:"application/json",...(body!==undefined?{"Content-Type":"application/json"}:{})},
    ...(body!==undefined?{body:JSON.stringify(body)}:{}),signal:signal?AbortSignal.any([signal,AbortSignal.timeout(50000)]):AbortSignal.timeout(50000)});
  if(!response.ok) throw new ApiError(response.status);
  return response.json();
}
export function deviceKey() {
  // Preserve the established device identity on the same origin across UI rebuilds.
  const key="blofy_stream_web_device_v1";
  let value=localStorage.getItem(key);
  if(!/^[a-f0-9]{64}$/.test(value||"")){
    value=Array.from(crypto.getRandomValues(new Uint8Array(32)),b=>b.toString(16).padStart(2,"0")).join("");
    localStorage.setItem(key,value);
  }
  return value;
}
const kinds=new Set(["live","movie","series"]);
const numeric=value=>/^[1-9][0-9]{0,14}$/.test(String(value));
export function catalogPath(kind,{offset=0,limit=30,category="",query=""}={}) {
  if(!kinds.has(kind)||!Number.isSafeInteger(offset)||offset<0||offset>10000||!Number.isFinite(limit))throw Error("Invalid page");
  const p=new URLSearchParams({kind,offset:String(offset),limit:String(Math.min(48,Math.max(1,Math.trunc(limit))))});
  if(category){if(!numeric(category))throw Error("Invalid category");p.set("category_id",category);}
  if(query.trim())p.set("query",query.trim().slice(0,75));
  return "/api/page?"+p;
}
export function artworkCandidates(row){
 const result=[];
 for(const value of [row?.stream_icon,row?.cover,row?.cover_big,row?.movie_image,row?.icon_url,row?.logo,row?.poster,row?.tvg_logo,...(Array.isArray(row?.backdrop_path)?row.backdrop_path.slice(0,4):[]),...(Array.isArray(row?.backdropPath)?row.backdropPath.slice(0,4):[])]){
  if(typeof value!=="string"||!value.trim()||value.length>2048)continue;
  let url;try{url=new URL(value.trim().startsWith("//")?"https:"+value.trim():value.trim());}catch{continue;}
  if(!["http:","https:"].includes(url.protocol)||url.username||url.password)continue;
  // Try TLS for legacy URLs, never load insecure mixed content or open a general proxy.
  url.protocol="https:";const safe=url.href;if(!result.includes(safe))result.push(safe);
 }
 return result.slice(0,5);
}
export function normalizeItem(kind,row) {
  if(!row||typeof row!=="object")return null;
  const id=String(kind==="series"?row.series_id:row.stream_id);
  if(!kinds.has(kind)||!numeric(id))return null;
  const artwork=artworkCandidates(row);
  return {kind,id,title:String(row.name||row.title||""),poster:artwork[0]||"",artwork,rating:String(row.rating||""),categoryId:String(row.category_id||""),genre:String(row.genre||"").slice(0,160),extension:String(row.container_extension||"")};
}
export function mediaPath(kind,id,ext) {
  if(!kinds.has(kind)||!numeric(id)||!/^(ts|m3u8|mp4|mkv|avi|mov|webm)$/i.test(ext))throw Error("Invalid media");
  return "/api/media/"+kind+"/"+id+"."+ext.toLowerCase();
}
const catalogCache=new Map();let cacheEpoch=0;
export function resetCatalogCache(){cacheEpoch++;catalogCache.clear();}
async function catalogRequest(path,signal){
 if(signal?.aborted)throw signal.reason;
 const now=Date.now(),entry=catalogCache.get(path);
 if(entry&&entry.until>now)return entry.value;
 if(entry)catalogCache.delete(path);
 const epoch=cacheEpoch,value=await request(path,{signal});
 if(epoch===cacheEpoch&&!signal?.aborted){
  // Small, short-lived, in-memory only; cleared on every login/session change.
  catalogCache.set(path,{until:Date.now()+20000,value});
  while(catalogCache.size>24)catalogCache.delete(catalogCache.keys().next().value);
 }
 return value;
}
export const api={
  session:()=>request("/api/session"),
  redeem:code=>request("/api/redeem",{method:"POST",body:{code,deviceKey:deviceKey()}}),
  modes:()=>request("/api/login-modes"),
  pair:code=>request("/api/connect/redeem",{method:"POST",body:{code,deviceKey:deviceKey()}}),
  direct:entry=>request("/api/direct-login",{method:"POST",body:{...entry,deviceKey:deviceKey()}}),
  logout:()=>request("/api/logout",{method:"POST",body:{}}),
  categories:(kind,signal)=>catalogRequest("/api/catalog?action=get_"+(kind==="movie"?"vod":kind)+"_categories",signal),
  page:(kind,options,signal)=>catalogRequest(catalogPath(kind,options),signal),
  details:(kind,id,signal)=>{if(!numeric(id)||!["movie","series"].includes(kind))throw Error("Invalid details");return request("/api/catalog?action="+(kind==="movie"?"get_vod_info&vod_id=":"get_series_info&series_id=")+id,{signal});}
};
