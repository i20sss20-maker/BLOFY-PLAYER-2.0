// Fixed private worker route mapping. No browser-controlled hosts or credentials.
export function workerRoute(url,method){
 const p=url.pathname,params=url.searchParams;
 const live=/^\/api\/hls\/live\/[1-9][0-9]{0,14}\/ts\/0\/sid-[a-f0-9]{32}\/(index\.m3u8|seg-[0-9]{6}\.ts|stop)$/.exec(p);
 const vod=/^\/api\/vodfull\/(movie|series)\/[1-9][0-9]{0,14}\/(mkv|mp4|avi|mov|ts)\/[0-3]\/([0-9]{3,5})\/(index\.m3u8|seg-[0-9]{6}\.ts|stop)$/.exec(p);
 if(!live&&!vod)return null;
 const part=live?live[1]:vod[4];
 if(method!==(part==="stop"?"POST":"GET"))throw Error("invalid_method");
 const clean=new URLSearchParams();
 if(live&&url.search)throw Error("invalid_query");
 if(vod){
  const duration=Number(vod[3]);if(duration<120||duration>21600)throw Error("invalid_duration");
  const seen=new Set();for(const [key] of params){if(!["sid","at"].includes(key)||seen.has(key))throw Error("invalid_query");seen.add(key);}
  const sid=params.get("sid");if(!/^[a-f0-9]{32}$/.test(sid||""))throw Error("invalid_sid");clean.set("sid",sid);
  const at=params.get("at");
  if(at!==null){if(part!=="index.m3u8"||!/^\d{1,5}$/.test(at)||Number(at)>duration-2)throw Error("invalid_position");clean.set("at",at);}
 }
 return {path:p.slice(4)+(clean.size?"?"+clean:""),part,live:!!live,sid:clean.get("sid")};
}
// Only accept relative media segments from this exact worker session.
// This deliberately supports the existing single rendition MPEG-TS manifest,
// not arbitrary master playlists, encryption keys, external URLs or init maps.
export function safeManifest(text,route){
 if(typeof text!=="string"||text.length>1024*1024||!text.startsWith("#EXTM3U"))throw Error("invalid_manifest");
 const lines=text.split(/\r?\n/),out=[];
 for(const line of lines){
  const value=line.trim();
  if(!value){out.push("");continue;}
  if(value.startsWith("#")){
   if(/URI\s*=|^#EXT-X-(?:STREAM-INF|MEDIA:|KEY:|SESSION-KEY|MAP:|I-FRAME-STREAM-INF|PART:|PRELOAD-HINT|RENDITION-REPORT|DEFINE)/i.test(value))throw Error("unsupported_manifest");
   out.push(value);continue;
  }
  const m=/^(seg-[0-9]{6}\.ts)(?:\?sid=([a-f0-9]{32}))?$/.exec(value);
  if(!m||route.live&&m[2]||!route.live&&m[2]&&m[2]!==route.sid)throw Error("invalid_segment");
  out.push(m[1]+(route.live?"":"?sid="+route.sid));
 }
 return out.join("\n");
}
export const MAX_DOWNLOAD_BYTES=32*1024**3;
export function verifiedDownloadHeaders(status,headers,{allowFullRange=false}={}){
 const length=headers["content-length"],mime=String(headers["content-type"]||"").split(";")[0].trim().toLowerCase(),encoding=headers["content-encoding"];
 if(encoding&&encoding!=="identity"||!(mime.startsWith("video/")||mime==="application/octet-stream"))return null;
 const valid=value=>/^[1-9][0-9]{0,14}$/.test(value||"")&&Number(value)<=MAX_DOWNLOAD_BYTES;
 if(status===200&&!headers["content-range"]&&valid(length))return Number(length);
 if(status!==206||!allowFullRange)return null;
 const m=/^bytes 0-([0-9]{1,15})\/([1-9][0-9]{0,14})$/.exec(String(headers["content-range"]||""));
 if(!m||!valid(m[2])||Number(m[1])+1!==Number(m[2])||(length!==undefined&&(!valid(length)||Number(length)!==Number(m[2]))))return null;
 return Number(m[2]);
}

 // A resumed download is accepted only for the identical complete file.
 export function strongDownloadTag(value){
  return typeof value==="string"&&/^"[A-Za-z0-9._:-]{1,128}"$/.test(value)?value:null;
 }
 export function downloadResumeRequest(headers){
  const total=headers["x-blofy-download-size"];
  if(total===undefined)return null;
  const m=/^bytes=([1-9][0-9]{0,14})-$/.exec(String(headers.range||""));
  const tag=strongDownloadTag(headers["if-range"]);
  const size=Number(total),start=Number(m?.[1]);
  if(!m||!tag||!/^[1-9][0-9]{0,14}$/.test(String(total))||!Number.isSafeInteger(size)||size>MAX_DOWNLOAD_BYTES||start>=size)throw Error("invalid_resume");
  return {start,total:size,tag};
 }
 export function verifiedResumeHeaders(status,headers,resume){
  if(status!==206||strongDownloadTag(headers.etag)!==resume.tag)return null;
  const mime=String(headers["content-type"]||"").split(";")[0].trim().toLowerCase();
  if(!(mime.startsWith("video/")||mime==="application/octet-stream")||(headers["content-encoding"]&&headers["content-encoding"]!=="identity"))return null;
  const length=resume.total-resume.start;
  if(headers["content-range"]!=="bytes "+resume.start+"-"+(resume.total-1)+"/"+resume.total)return null;
  if(String(headers["content-length"])!==String(length))return null;
  return length;
 }
