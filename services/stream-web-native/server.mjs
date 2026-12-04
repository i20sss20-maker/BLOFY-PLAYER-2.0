// Standalone clean frontend server. The operator supplies the existing private
// authenticated API service; this server does not fetch external provider URLs.
import http from "node:http";
import https from "node:https";
import {createReadStream} from "node:fs";
import {stat} from "node:fs/promises";
import {fileURLToPath} from "node:url";
import {pipeline} from "node:stream";
import path from "node:path";
import {createAccountHandler,clearVaultCookie,cookieValue} from "./account-vault.mjs";
import {createOfflineIssuer} from "./offline-issuer.mjs";
import {createActivationAdapter} from "./activation-adapter.mjs";
import {createCatalogAdapter} from "./catalog-adapter.mjs";
import {workerRoute,safeManifest,verifiedDownloadHeaders,MAX_DOWNLOAD_BYTES,strongDownloadTag,downloadResumeRequest,verifiedResumeHeaders} from "./media-adapter.mjs";
import {Transform} from "node:stream";
import {createAuxiliaryAdapter} from "./auxiliary-adapter.mjs";
const root=path.dirname(fileURLToPath(import.meta.url));
const types={".js":"text/javascript; charset=utf-8",".webmanifest":"application/manifest+json",".html":"text/html; charset=utf-8",".css":"text/css; charset=utf-8",".mjs":"text/javascript; charset=utf-8",".svg":"image/svg+xml",".ttf":"font/ttf",".txt":"text/plain; charset=utf-8"};
const security={"X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","X-Frame-Options":"DENY","Content-Security-Policy":"default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' https:; font-src 'self'; media-src 'self' blob:; connect-src 'self'; worker-src 'self' blob:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'"};
export function permittedApi(method,p){
 if(method==="GET"&&["/api/session","/api/login-modes","/api/page","/api/catalog","/api/commentary","/vendor/hls.min.js"].includes(p))return true;
 if(method==="POST"&&["/api/redeem","/api/direct-login","/api/connect/redeem","/api/logout","/api/ai/translate","/api/ai/interpret"].includes(p))return true;
 if(["GET","HEAD"].includes(method)&&/^\/api\/media\/(live|movie|series)\/[1-9][0-9]{0,14}\.(ts|m3u8|mp4|mkv|avi|mov|webm)$/i.test(p))return true;
 if(method==="GET"&&/^\/api\/commentary\/anis-[a-z0-9-]{1,54}$/.test(p))return true;
 if(["GET","HEAD"].includes(method)&&/^\/api\/download\/(movie|series)\/[1-9][0-9]{0,14}\.(mp4|mkv|avi|mov|ts)$/.test(p))return true;
 const vod=/^\/api\/vodfull\/(movie|series)\/[1-9][0-9]{0,14}\/(mkv|mp4|avi|mov|ts)\/[0-3]\/([0-9]{3,5})\/(index\.m3u8|seg-[0-9]{6}\.ts|stop)$/.exec(p);
 if(vod&&Number(vod[3])>=120&&Number(vod[3])<=21600)return vod[4]==="stop"?method==="POST":method==="GET";
 const hls=/^\/api\/hls\/live\/[1-9][0-9]{0,14}\/ts\/0\/sid-[0-9a-f]{32}\/(index\.m3u8|seg-[0-9]{6}\.ts|stop)$/.exec(p);
 return !!hls&&(hls[1]==="stop"?method==="POST":method==="GET");
}
function apiOrigin(value){
 if(!value)return null;
 const u=new URL(value);
 if(!["http:","https:"].includes(u.protocol)||u.username||u.password||u.pathname!=="/"||u.search||u.hash)throw Error("Invalid private API origin");
 const host=u.hostname;
 const octets=host.split(".").map(Number);
 const privateIP=octets.length===4&&octets.every(n=>Number.isInteger(n)&&n>=0&&n<=255)&&(octets[0]===127||octets[0]===10||(octets[0]===172&&octets[1]>=16&&octets[1]<=31)||(octets[0]===192&&octets[1]===168));
 if(!privateIP&&host!=="localhost"&&!/^blofy-[a-z0-9-]+$/.test(host))throw Error("API origin must be a private address or BLOFY Docker service");
 return u;
}
function json(res,status,error){res.writeHead(status,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});res.end(JSON.stringify({ok:false,error}));}
const lastDiagnostic=new Map();
function diagnostic(area,reason,status=0){
 const key=area+":"+reason+":"+status,now=Date.now();if(now-(lastDiagnostic.get(key)||0)<30000)return;
 if(lastDiagnostic.size>=128)lastDiagnostic.delete(lastDiagnostic.keys().next().value);
 lastDiagnostic.set(key,now);console.warn("BLOFY_NATIVE_DIAGNOSTIC",JSON.stringify({area,reason,status}));
}
function proxy(req,res,u,origin,accountsEnabled=false,directMedia=null){
 if(!origin)return json(res,503,"native_api_not_configured");
 if(req.method==="POST"&&(req.headers["sec-fetch-site"]&&req.headers["sec-fetch-site"]!=="same-origin"))return json(res,403,"cross_origin_request");
 const target=new URL(directMedia?directMedia.path:u.pathname+u.search,origin);
 const headers={};
 for(const k of ["accept","content-type","content-length","cookie","range","if-range","origin","referer","sec-fetch-site","sec-fetch-mode","sec-fetch-dest"])if(req.headers[k]!==undefined)headers[k]=req.headers[k];
 if(directMedia){delete headers.cookie;delete headers.origin;delete headers.referer;headers.authorization="Bearer "+directMedia.token;if(directMedia.secret)headers["x-compat-secret"]=directMedia.secret;if(directMedia.download||directMedia.worker||directMedia.audio){delete headers.range;delete headers["if-range"];if(directMedia.download&&directMedia.fullRange)headers.range="bytes=0-";if(directMedia.resume){headers.range="bytes="+directMedia.resume.start+"-";headers["if-range"]=directMedia.resume.tag;}}}
 headers["accept-encoding"]="identity";
 const client=origin.protocol==="https:"?https:http;
 const upstream=client.request(target,{method:req.method,headers},r=>{
   if(r.statusCode>=300&&r.statusCode<400){r.resume();return json(res,502,"unexpected_upstream_redirect");}
   // A successful seek must start at the requested byte, never at file zero.
   const offset=/^bytes=([0-9]+)-[0-9]*$/.exec(String(req.headers.range||""));
   if(u.pathname.startsWith("/api/media/")&&offset&&Number(offset[1])>0&&r.statusCode>=200&&r.statusCode<300){
    const returned=/^bytes ([0-9]+)-[0-9]+\/(?:[0-9]+|\*)$/.exec(String(r.headers["content-range"]||""));
    if(r.statusCode!==206||!returned||Number(returned[1])!==Number(offset[1])){r.destroy();return json(res,416,"media_byte_seek_not_supported");}
   }
   if(directMedia?.worker){
    const route=directMedia.worker;
    if(route.part==="stop"&&r.statusCode===204){r.resume();res.writeHead(200,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});return res.end(JSON.stringify({ok:true}));}
    if(r.statusCode!==200){diagnostic("worker",route.part==="index.m3u8"?"manifest_http":route.part==="stop"?"stop_http":"segment_http",r.statusCode);r.destroy();return json(res,[401,403,404,410,429,503].includes(r.statusCode)?r.statusCode:502,"worker_unavailable");}
    if(route.part==="index.m3u8"||route.part==="stop"){
     void (async()=>{try{
      let size=0;const chunks=[];for await(const chunk of r){size+=chunk.length;if(size>1024*1024)throw Error("worker_body_limit");chunks.push(chunk);}
      const raw=Buffer.concat(chunks).toString("utf8");
      const body=route.part==="stop"?JSON.stringify({ok:raw.trim()===""||JSON.parse(raw).ok===true}):safeManifest(raw,route);
      res.writeHead(200,{...security,"Cache-Control":"no-store","Content-Type":route.part==="stop"?"application/json":"application/vnd.apple.mpegurl","Accept-Ranges":"none"});res.end(body);
     }catch(error){const allowed=["invalid_manifest","unsupported_manifest","invalid_segment","worker_body_limit"];diagnostic("worker",allowed.includes(error.message)?error.message:"worker_response_invalid",502);if(!res.headersSent)json(res,502,"worker_response_invalid");else res.destroy();}})();return;
    }
    const mime=String(r.headers["content-type"]||"").split(";")[0].trim().toLowerCase();
    if(!["video/mp2t","application/octet-stream"].includes(mime)){diagnostic("worker","segment_mime",502);r.destroy();return json(res,502,"worker_segment_invalid");}
    res.writeHead(200,{...security,"Cache-Control":"no-store","Content-Type":"video/mp2t","Accept-Ranges":"none"});return pipeline(r,res,()=>{});
   }
   if(directMedia?.audio){
    const raw=String(r.headers["content-type"]||"").split(";")[0].trim().toLowerCase();
    const mime=({"audio/mp3":"audio/mpeg","audio/x-mpeg":"audio/mpeg","audio/x-mp3":"audio/mpeg","audio/x-aac":"audio/aac","audio/aacp":"audio/aac"})[raw]||raw;
    if(r.statusCode!==200||!["audio/mpeg","audio/aac","audio/mp4"].includes(mime)){r.destroy();return json(res,[401,403,429].includes(r.statusCode)?r.statusCode:503,"commentary_unavailable");}
    res.writeHead(200,{...security,"Cache-Control":"no-store","Content-Type":mime,"Accept-Ranges":"none"});return pipeline(r,res,()=>{});
   }
   if(directMedia?.download){
    const resume=directMedia.resume;
    const length=resume?verifiedResumeHeaders(r.statusCode,r.headers,resume):verifiedDownloadHeaders(r.statusCode,r.headers,{allowFullRange:directMedia.fullRange===true});
    if(resume&&!length){r.destroy();diagnostic("download","resume_contract",r.statusCode);return json(res,[401,403,429].includes(r.statusCode)?r.statusCode:409,"download_resume_unavailable");}
    if(!length){
      const mime=String(r.headers["content-type"]||"").split(";")[0].trim().toLowerCase();
      const retry=!directMedia.fullRange&&r.statusCode===200&&!r.headers["content-length"]&&!r.headers["content-range"]&&(mime.startsWith("video/")||mime==="application/octet-stream")&&(!r.headers["content-encoding"]||r.headers["content-encoding"]==="identity");
      r.destroy();
      if(retry&&!res.destroyed)return proxy(req,res,u,origin,false,{...directMedia,fullRange:true});
      const rawLength=String(r.headers["content-length"]||"");
      const reason=r.statusCode>=400?"source_http":!(mime.startsWith("video/")||mime==="application/octet-stream")?"mime_invalid":r.headers["content-encoding"]&&r.headers["content-encoding"]!=="identity"?"encoded_body":Number(rawLength)>MAX_DOWNLOAD_BYTES?"file_over_32gib":r.headers["content-range"]?"incomplete_range":!rawLength?"missing_length":"size_contract";
      diagnostic("download",reason,r.statusCode);return json(res,[401,403,404,429].includes(r.statusCode)?r.statusCode:reason==="file_over_32gib"?413:502,["file_over_32gib","missing_length","incomplete_range","mime_invalid","encoded_body"].includes(reason)?"download_"+reason:"download_source_unavailable");
    }
    let received=0;const verify=new Transform({transform(chunk,encoding,done){received+=chunk.length;done(received>length?Error("download_overrun"):null,chunk);},flush(done){if(received!==length)diagnostic("download","truncated",502);done(received===length?null:Error("download_truncated"));}});
    const tag=strongDownloadTag(r.headers.etag);
    res.writeHead(resume?206:200,{...security,"Cache-Control":"no-store","Content-Type":"application/octet-stream","Content-Length":length,"Content-Disposition":'attachment; filename="'+directMedia.download+'"',"Accept-Ranges":tag?"bytes":"none",...(tag?{ETag:tag}:{}),...(resume?{"Content-Range":"bytes "+resume.start+"-"+(resume.total-1)+"/"+resume.total}:{})});return pipeline(r,verify,res,()=>{});
   }
   const out={...security,"Cache-Control":"no-store"};
   for(const k of ["content-type","content-length","content-range","accept-ranges","content-encoding","content-disposition","retry-after","set-cookie","x-blofy-video-mode","x-blofy-source-resolution","x-blofy-live-status"])if(r.headers[k]!==undefined)out[k]=r.headers[k];
   if(directMedia)delete out["set-cookie"];
   if(accountsEnabled&&u.pathname==="/api/logout"&&r.statusCode>=200&&r.statusCode<300)out["set-cookie"]=[...(Array.isArray(out["set-cookie"])?out["set-cookie"]:out["set-cookie"]?[out["set-cookie"]]:[]),clearVaultCookie()];
   res.writeHead(r.statusCode||502,out);pipeline(r,res,()=>{});
 });
 upstream.setTimeout(120000,()=>upstream.destroy(Error("upstream timeout")));
 upstream.on("error",()=>{if(!res.destroyed&&!res.writableEnded)diagnostic(directMedia?.worker?"worker":directMedia?.download?"download":"proxy","upstream_connection",502);if(!res.headersSent)json(res,502,"native_api_unavailable");else res.destroy();});
 req.on("aborted",()=>upstream.destroy());res.on("close",()=>{if(!res.writableEnded)upstream.destroy();});
 if(req.method==="GET"||req.method==="HEAD")upstream.end();else pipeline(req,upstream,()=>{});
}
async function accountBody(req,maxBytes=4096){
 let bytes=0;const chunks=[];for await(const chunk of req){bytes+=chunk.length;if(bytes>maxBytes)throw Error("body_too_large");chunks.push(chunk);}
 const value=JSON.parse(Buffer.concat(chunks).toString("utf8")||"{}");if(!value||typeof value!=="object"||Array.isArray(value))throw Error("invalid_body");return value;
}
export function createServer({upstream=process.env.BLOFY_NATIVE_API_ORIGIN||"",accountKey=process.env.BLOFY_NATIVE_ACCOUNT_KEY||"",publicOrigin=process.env.BLOFY_NATIVE_PUBLIC_ORIGIN||"",offlineKey=process.env.BLOFY_NATIVE_OFFLINE_PRIVATE_KEY||"",activationOrigin=process.env.BLOFY_NATIVE_ACTIVATION_ORIGIN||"",sessionKey=process.env.VIDAA_SESSION_KEY||"",providerOrigins=process.env.BLOFY_NATIVE_PROVIDER_ORIGINS||"",mediaOrigin=process.env.BLOFY_NATIVE_MEDIA_ORIGIN||"",mediaSecret=process.env.VIDAA_COMPAT_KEY||"",downloadsEnabled=process.env.BLOFY_WEB_VOD_DOWNLOAD_ENABLED==="1",aiOrigin=process.env.BLOFY_NATIVE_AI_ORIGIN||"",connectEnabled=process.env.BLOFY_NATIVE_CONNECT_ENABLED==="1",nativePages=process.env.BLOFY_NATIVE_CATALOG_PAGE_ENABLED==="1"}={}){
 const origin=apiOrigin(upstream),activationBase=apiOrigin(activationOrigin),activation=createActivationAdapter({origin:activationBase,key:sessionKey,origins:providerOrigins,connectEnabled});
 const mediaBase=apiOrigin(mediaOrigin);if(mediaBase&&!/^[a-f0-9]{64}$/i.test(mediaSecret))throw Error("Media worker key required");
 const activeDownloads=new Set();
 const auxiliary=activation?createAuxiliaryAdapter({activationOrigin:activationBase,aiOrigin:apiOrigin(aiOrigin),tokenFromCookie:activation.tokenFromCookie,onDiagnostic:(area,reason,status)=>diagnostic(area,reason,status)}):null;
 const catalog=activation?createCatalogAdapter({origin:activationBase,tokenFromCookie:activation.tokenFromCookie,nativePages}):null;
 const validate=async session=>{
  if(activation){try{return await activation.validateCookie(session);}catch{return null;}}
  if(!origin||! /^[A-Za-z0-9_-]{30,680}$/.test(session||""))return null;
  try{const r=await fetch(new URL("/api/session",origin),{headers:{cookie:"bv_session="+session,accept:"application/json"},cache:"no-store",redirect:"error",signal:AbortSignal.timeout(8000)});if(!r.ok)return null;return await r.json();}catch{return null;}
 };
 const accounts=(origin||activation)?createAccountHandler({key:accountKey,publicOrigin,validate}):null;
 const offline=(origin||activation)?createOfflineIssuer(offlineKey):null;
 return http.createServer(async(req,res)=>{
  let u;try{u=new URL(req.url,"http://localhost");}catch{return json(res,400,"invalid_url");}
  if(activation&&["/api/session","/api/login-modes","/api/redeem","/api/direct-login","/api/connect/redeem","/api/logout"].includes(u.pathname)){
   if(u.search||!permittedApi(req.method,u.pathname))return json(res,405,"method_not_allowed");
   if(req.method==="POST"&&((req.headers["sec-fetch-site"]&&req.headers["sec-fetch-site"]!=="same-origin")||!/^application\/json(?:\s*;|$)/i.test(req.headers["content-type"]||"")||(publicOrigin&&req.headers.origin!==publicOrigin)))return json(res,403,"invalid_origin");
   try{const result=await activation.handle({path:u.pathname,method:req.method,headers:req.headers,body:req.method==="POST"?await accountBody(req):{}});const cookies=result.cookie?[result.cookie]:[];if(u.pathname==="/api/logout"&&result.status===200&&accounts)cookies.push(clearVaultCookie());res.writeHead(result.status,{...security,"Content-Type":"application/json","Cache-Control":"no-store",...(cookies.length?{"Set-Cookie":cookies}:{})});return res.end(JSON.stringify(result.body));}catch{return json(res,400,"invalid_request");}
  }
  if(catalog&&["/api/page","/api/catalog"].includes(u.pathname)){
   if(req.method!=="GET")return json(res,405,"method_not_allowed");
   const controller=new AbortController();res.on("close",()=>{if(!res.writableEnded)controller.abort();});
   const started=Date.now();const result=await catalog({url:u,headers:req.headers,signal:controller.signal});if(res.destroyed)return;if(result.status>=500||Date.now()-started>5000)diagnostic("catalog",result.status>=500?"upstream_failure":"slow_response",result.status);
   res.writeHead(result.status,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});return res.end(JSON.stringify(result.body));
  }
  if(activation&&/^\/api\/media\/(movie|series)\/[1-9][0-9]{0,14}\.(mp4|mkv|avi|mov|ts|webm)$/i.test(u.pathname)){
   if(u.search||!["GET","HEAD"].includes(req.method))return json(res,405,"method_not_allowed");
   const token=activation.tokenFromCookie(req.headers.cookie);if(!token)return json(res,401,"activation_required");
   return proxy(req,res,u,activationBase,false,{token,path:u.pathname.replace("/api/media/","/api/v1/stream/media/")});
  }
  if(activation&&mediaBase&&(u.pathname.startsWith("/api/hls/")||u.pathname.startsWith("/api/vodfull/"))){
   let route;try{route=workerRoute(u,req.method);}catch{return json(res,400,"invalid_worker_route");}if(!route)return json(res,404,"not_found");
   const token=activation.tokenFromCookie(req.headers.cookie);if(!token)return json(res,401,"activation_required");
   if(req.method==="POST"&&((req.headers["sec-fetch-site"]&&req.headers["sec-fetch-site"]!=="same-origin")||(publicOrigin&&req.headers.origin!==publicOrigin)))return json(res,403,"invalid_origin");
   return proxy(req,res,u,mediaBase,false,{token,secret:mediaSecret,path:route.path,worker:route});
  }
  if(activation&&u.pathname.startsWith("/api/download/")){
   if(!downloadsEnabled)return json(res,503,"downloads_not_enabled");
   const m=/^\/api\/download\/(movie|series)\/([1-9][0-9]{0,14})\.(mp4|mkv|avi|mov|ts)$/.exec(u.pathname);
   if(!m||u.search||!["GET","HEAD"].includes(req.method))return json(res,400,"invalid_download");
   const token=activation.tokenFromCookie(req.headers.cookie);if(!token)return json(res,401,"activation_required");
   const checked=await validate(cookieValue(req.headers.cookie,"bv_session"));if(!checked?.active)return json(res,401,"activation_required");if(res.destroyed)return;
   if(req.method==="HEAD"){res.writeHead(200,{...security,"Cache-Control":"no-store","Accept-Ranges":"none"});return res.end();}
   let resume;try{resume=downloadResumeRequest(req.headers);}catch{return json(res,400,"invalid_download_resume");}
   const key=checked.profileKey;if(!key||activeDownloads.has(key)||activeDownloads.size>=8)return json(res,429,"download_capacity_busy");
   activeDownloads.add(key);const release=()=>activeDownloads.delete(key);res.once("close",release);
   return proxy(req,res,u,activationBase,false,{token,path:"/api/v1/stream/media/"+m[1]+"/"+m[2]+"."+m[3],download:m[1]+"-"+m[2]+"."+m[3],resume});
  }
  if(auxiliary&&["/api/commentary","/api/ai/interpret","/api/ai/translate"].includes(u.pathname)){
   if(!permittedApi(req.method,u.pathname))return json(res,405,"method_not_allowed");
   if(req.method==="POST"&&((req.headers["sec-fetch-site"]&&req.headers["sec-fetch-site"]!=="same-origin")||!/^application\/json(?:\s*;|$)/i.test(req.headers["content-type"]||"")||(publicOrigin&&req.headers.origin!==publicOrigin)))return json(res,403,"invalid_origin");
   const controller=new AbortController();res.on("close",()=>{if(!res.writableEnded)controller.abort();});
   try{const result=await auxiliary({url:u,headers:req.headers,body:req.method==="POST"?await accountBody(req,18000):{},signal:controller.signal});if(res.destroyed)return;res.writeHead(result.status,{...security,"Cache-Control":"no-store","Content-Type":"application/json"});return res.end(JSON.stringify(result.body));}catch{return json(res,400,"invalid_request");}
  }
  if(activation&&u.pathname.startsWith("/api/commentary/")){
   const id=/^\/api\/commentary\/(anis-[a-z0-9-]{1,54})$/.exec(u.pathname);
   if(!id||u.search||req.method!=="GET")return json(res,400,"invalid_commentary");
   const token=activation.tokenFromCookie(req.headers.cookie);if(!token)return json(res,401,"activation_required");
   return proxy(req,res,u,activationBase,false,{token,path:"/api/v1/stream/media/audio/"+id[1],audio:true});
  }
  if(u.pathname==="/offline-key.json"&&req.method==="GET"&&!u.search){
   res.writeHead(200,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});
   return res.end(JSON.stringify({enabled:!!offline,key:offline?.publicKey||null}));
  }
  if(u.pathname==="/api/native-offline/permit"){
   if(req.method!=="GET"||u.search)return json(res,405,"method_not_allowed");
   if(!offline)return json(res,503,"offline_permits_disabled");
   const checked=await validate(cookieValue(req.headers.cookie,"bv_session")),permit=offline.issue(checked);
   if(!permit)return json(res,401,"activation_required");
   res.writeHead(200,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});
   return res.end(JSON.stringify(permit));
  }
  if(u.pathname==="/api/native-accounts"||u.pathname.startsWith("/api/native-accounts/")){
   if(!accounts)return json(res,503,"account_vault_disabled");
   if(u.search||!["/api/native-accounts","/api/native-accounts/save","/api/native-accounts/switch","/api/native-accounts/remove","/api/native-accounts/clear"].includes(u.pathname))return json(res,404,"not_found");
   if(req.method==="POST"&&(req.headers.origin!==publicOrigin||!/^application\/json(?:\s*;|$)/i.test(req.headers["content-type"]||"")||(req.headers["sec-fetch-site"]&&req.headers["sec-fetch-site"]!=="same-origin")))return json(res,403,"invalid_origin");
   try{const result=await accounts({method:req.method,path:u.pathname,headers:req.headers,body:req.method==="POST"?await accountBody(req):{}});res.writeHead(result.status,{...security,"Content-Type":"application/json","Cache-Control":"no-store",...(result.cookies.length?{"Set-Cookie":result.cookies}:{})});return res.end(JSON.stringify(result.body));}catch{return json(res,400,"account_request_failed");}
  }
  if(u.pathname==="/vendor/hls.min.js"){
   if(req.method!=="GET"&&req.method!=="HEAD")return json(res,405,"method_not_allowed");
   const file=path.join(root,"node_modules/hls.js/dist/hls.min.js");
   try{const info=await stat(file);if(!info.isFile())throw Error("missing_player");res.writeHead(200,{...security,"Content-Type":"text/javascript; charset=utf-8","Cache-Control":"no-cache","Content-Length":info.size});if(req.method==="HEAD")return res.end();return pipeline(createReadStream(file),res,()=>{});}catch{return json(res,503,"native_hls_not_installed");}
  }
  if(u.pathname.startsWith("/api/")){
   if(!permittedApi(req.method,u.pathname))return json(res,404,"not_found");
   return proxy(req,res,u,origin,!!accounts);
  }
  if(req.method!=="GET"&&req.method!=="HEAD")return json(res,405,"method_not_allowed");
  if(u.pathname==="/readyz"){
   const configured={activation:!!activation,media:!!mediaBase,legacyFallback:!!origin,accounts:!!accounts,offline:!!offline};
   const ready=configured.activation&&configured.media&&!configured.legacyFallback;
   res.writeHead(ready?200:503,{...security,"Content-Type":"application/json","Cache-Control":"no-store"});
   return res.end(JSON.stringify({ok:ready,scope:"configuration_only",...configured}));
  }
  if(u.pathname==="/healthz"){res.writeHead(200,{"Content-Type":"application/json","Cache-Control":"no-store"});return res.end(JSON.stringify({ok:true,apiConfigured:!!origin}));}
  const p=u.pathname==="/"?"/index.html":u.pathname;
  if(!/^\/(?:index\.html|sw\.js|manifest\.webmanifest|src\/[a-z0-9-]+\.(?:css|mjs)|assets\/[a-z-]+\.svg|assets\/fonts\/[a-zA-Z0-9.-]+\.(?:ttf|txt))$/.test(p))return json(res,404,"not_found");
  const file=path.join(root,p);try{const info=await stat(file);if(!info.isFile())return json(res,404,"not_found");res.writeHead(200,{...security,"Content-Type":types[path.extname(file)]||"application/octet-stream","Content-Length":info.size,"Cache-Control":"no-cache"});if(req.method==="HEAD")return res.end();pipeline(createReadStream(file),res,()=>{});}catch{if(!res.headersSent)json(res,404,"not_found");else res.destroy();}
 });
}
if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){
 createServer().listen(Number(process.env.PORT||8080),process.env.HOST||"127.0.0.1",()=>console.info("BLOFY STREAM native web started"));
}
