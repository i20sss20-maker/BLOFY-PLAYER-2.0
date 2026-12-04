// OPFS streaming downloads: keep only complete authenticated files, never buffer
// entire movies in JS memory. Local profile isolation is not DRM.
import {profileNamespace} from "./local-profile.mjs";
const MAX_FILE=32*1024**3;
const formats={mp4:"video/mp4",mkv:"video/x-matroska",avi:"video/x-msvideo",mov:"video/quicktime",ts:"video/mp2t"};
export function downloadEntry(item){
 const kind=item?.kind,id=String(item?.id||""),extension=String(item?.extension||"").toLowerCase();
 if(!["movie","series"].includes(kind)||! /^[1-9][0-9]{0,14}$/.test(id)||!Object.hasOwn(formats,extension))throw Error("invalid_download");
 return {kind,id,extension,title:String(item.title||"").slice(0,200),key:kind+"-"+id+"."+extension};
}
export function checkedDownloadLength(response,max=MAX_FILE){
 const raw=response.headers.get("content-length"),encoding=response.headers.get("content-encoding"),type=(response.headers.get("content-type")||"").split(";")[0].toLowerCase();
 const n=Number(raw);
 if(response.status!==200||response.headers.has("content-range")||!raw||! /^[1-9][0-9]{0,14}$/.test(raw)||!Number.isSafeInteger(n)||n>max||(encoding&&encoding.toLowerCase()!=="identity")||!(type==="application/octet-stream"||type.startsWith("video/")))throw Error("download_unverified");
 return n;
}
function strongTag(value){return typeof value==="string"&&/^"[A-Za-z0-9._:-]{1,128}"$/.test(value)?value:null;}
export function checkedResume(response,{received,expected,tag}){
 if(response.status!==206||strongTag(response.headers.get("etag"))!==tag||response.headers.get("content-range")!=="bytes "+received+"-"+(expected-1)+"/"+expected||response.headers.get("content-length")!==String(expected-received)||!response.body||response.headers.get("content-encoding")&&!/^identity$/i.test(response.headers.get("content-encoding"))||response.headers.get("content-type")!=="application/octet-stream")throw Error("download_size_mismatch");
}
export function localPlaybackAllowed(session,now=Date.now()){
 return !!profileNamespace(session?.profileKey)&&session.active===true&&Number.isFinite(Number(session.expiresAt))&&Number(session.expiresAt)>now;
}
export function createDownloads({profile,storage=globalThis.localStorage,manager=globalThis.navigator?.storage,locks=globalThis.navigator?.locks,fetcher=globalThis.fetch}){
 const ns=profileNamespace(profile);let active=false;
 if(!ns)throw Error("invalid_profile");
 const indexKey=ns+"downloads";
 function list(){try{const rows=JSON.parse(storage.getItem(indexKey)||"[]");return Array.isArray(rows)?rows.slice(0,500).flatMap(row=>{try{const clean=downloadEntry(row);return Number.isSafeInteger(row.bytes)&&row.bytes>0&&row.bytes<=MAX_FILE?[{...clean,bytes:row.bytes}]:[];}catch{return [];}}):[];}catch{return [];}}
 function save(rows){storage.setItem(indexKey,JSON.stringify(rows));}
 async function directory(){if(!manager?.getDirectory)throw Error("offline_storage_unsupported");const base=await manager.getDirectory();return base.getDirectoryHandle("blofy-downloads-"+profile,{create:true});}
 async function download(item,options={}){if(!locks?.request)throw Error("offline_storage_unsupported");return locks.request(ns+"download",{ifAvailable:true},lock=>{if(!lock)throw Error("download_busy");return transfer(item,options);});}
 async function transfer(item,{signal,onProgress=()=>{}}={}){
  if(active)throw Error("download_busy");active=true;
  let dir,writer,reader,temporary,committed=false,entry,response;
  try{
   entry=downloadEntry(item);if(list().some(x=>x.key===entry.key))throw Error("already_downloaded");if(list().length>=500)throw Error("download_limit");
   dir=await directory();temporary=entry.key;response=await fetcher("/api/download/"+entry.kind+"/"+entry.id+"."+entry.extension,{credentials:"same-origin",cache:"no-store",redirect:"error",signal});
   if(!response.ok){let code="";if(response.headers.get("content-type")?.startsWith("application/json")){try{const reader=response.body?.getReader();if(reader){let text="",bytes=0;const decoder=new TextDecoder();try{for(;;){const p=await reader.read();if(p.done)break;bytes+=p.value.byteLength;if(bytes>4096)break;text+=decoder.decode(p.value,{stream:true});}if(bytes<=4096)code=JSON.parse(text+decoder.decode()).error;}finally{await reader.cancel().catch(()=>{});reader.releaseLock();}}}catch{}}if(["download_file_over_32gib","download_missing_length","download_incomplete_range","download_mime_invalid","download_encoded_body"].includes(code))throw Error(code);throw Error("download_http_"+response.status);}
   const expected=checkedDownloadLength(response),tag=strongTag(response.headers.get("etag"));if(!response.body)throw Error("download_unverified");
   const estimate=await manager.estimate?.();if(estimate?.quota!=null&&estimate?.usage!=null&&estimate.quota-estimate.usage<expected)throw Error("storage_full");
   if(signal?.aborted)throw Error("download_cancelled");
   const handle=await dir.getFileHandle(temporary,{create:true});writer=await handle.createWritable();reader=response.body.getReader();let received=0;
   let retried=false;
   while(true){
    if(signal?.aborted)throw Error("download_cancelled");
    let part;try{part=await reader.read();}catch(error){if(signal?.aborted||received===expected)throw error;part={done:true};}
    if(part.done){
     if(received===expected)break;
     if(retried||!tag||received===0||received>=expected)throw Error("download_size_mismatch");
     retried=true;try{await reader.cancel();}catch{}reader.releaseLock();reader=null;
     await new Promise(resolve=>setTimeout(resolve,600));
     if(signal?.aborted)throw Error("download_cancelled");
     response=await fetcher("/api/download/"+entry.kind+"/"+entry.id+"."+entry.extension,{credentials:"same-origin",cache:"no-store",redirect:"error",signal,headers:{Range:"bytes="+received+"-","If-Range":tag,"X-Blofy-Download-Size":String(expected)}});
     checkedResume(response,{received,expected,tag});reader=response.body.getReader();continue;
    }
    if(received+part.value.byteLength>expected)throw Error("download_size_mismatch");
    await writer.write(part.value);received+=part.value.byteLength;onProgress(received,expected);
   }
   if(signal?.aborted||received!==expected)throw Error("download_size_mismatch");
   await writer.close();writer=null;const file=await handle.getFile();if(file.size!==expected)throw Error("download_size_mismatch");
   save([{...entry,bytes:expected},...list()]);committed=true;return {...entry,bytes:expected};
  }finally{
   try{if(reader)await reader.cancel();else await response?.body?.cancel();}catch{}try{await writer?.abort();}catch{}
   if(!committed&&dir&&temporary)try{await dir.removeEntry(temporary);}catch{}
   active=false;
  }
 }
 async function open(item,session){
  if(session?.profileKey!==profile||!localPlaybackAllowed(session))throw Error("subscription_required");
  const entry=downloadEntry(item),row=list().find(x=>x.key===entry.key);if(!row)throw Error("download_missing");
  const dir=await directory(),handle=await dir.getFileHandle(entry.key),file=await handle.getFile();if(file.size!==row.bytes)throw Error("download_size_mismatch");
  return new File([file],file.name,{type:formats[entry.extension]});
 }
 async function remove(item){if(!locks?.request)throw Error("offline_storage_unsupported");return locks.request(ns+"download",{ifAvailable:true},lock=>{if(!lock)throw Error("download_busy");return deleteEntry(item);});}
 async function deleteEntry(item){if(active)throw Error("download_busy");const entry=downloadEntry(item),dir=await directory();try{await dir.removeEntry(entry.key);}catch(e){if(e.name!=="NotFoundError")throw e;}save(list().filter(x=>x.key!==entry.key));}
 return {list,download,open,remove,get supported(){return typeof manager?.getDirectory==="function"&&typeof locks?.request==="function";}};
}
