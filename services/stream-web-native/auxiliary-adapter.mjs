// Private AI and commentary adapters. All destinations are operator-configured
// private services; no credentials, provider URLs or raw upstream replies exposed.
export async function boundedJson(response,max=32768){
 const reader=response.body?.getReader();if(!reader)throw Error("missing_body");
 let size=0,text="";const decoder=new TextDecoder("utf-8",{fatal:true});
 try{for(;;){const part=await reader.read();if(part.done)break;size+=part.value.byteLength;if(size>max)throw Error("response_too_large");text+=decoder.decode(part.value,{stream:true});}return JSON.parse(text+decoder.decode());}finally{try{await reader.cancel();}catch{}}
}
const clean=(x,max)=>typeof x==="string"?x.trim().slice(0,max):"";
export function commentaryCatalog(data,channel){
 const rows=Array.isArray(data?.channels)?data.channels.slice(0,256).find(x=>String(x?.channelId)===channel)?.tracks:data?.tracks;
 const seen=new Set(),tracks=[];
 for(const row of Array.isArray(rows)?rows.slice(0,64):[]){
  if(!/^anis-[a-z0-9-]{1,54}$/.test(row?.id||"")||seen.has(row.id)||row.format!=="progressive")continue;
  const label=clean(row.label,80);if(!label)continue;
  seen.add(row.id);tracks.push({id:row.id,label,delaySeconds:Math.max(0,Math.min(30,Math.trunc(Number(row.delaySeconds)||0)))});
 }
 return {tracks};
}
export function contextualQuery(text,previous=[]){
 const current=clean(text,160);if(current.length<3)throw Error("invalid_query");
 const history=Array.isArray(previous)?previous.slice(-2).map(t=>clean(t,80)).filter(Boolean):[];
 if(!history.length||current.length>100)return current;
 // Existing interpreter accepts 160 characters. Preserve the latest request
 // verbatim, adding only as much recent user context as fits.
 const prefix="السياق: ",suffix="؛ الطلب: "+current;
 const budget=160-prefix.length-suffix.length;
 if(budget<12)return current;
 return prefix+history.join("؛ ").slice(-budget)+suffix;
}
export function cleanInterpretation(data){
 if(data?.ok!==true)throw Error("invalid_ai_response");
 return {ok:true,reply:clean(data.reply,550),title:clean(data.title,105),intent:clean(data.intent,30),genre:clean(data.genre,35),person:clean(data.person,90),suggestedTitles:[...new Set((Array.isArray(data.suggestedTitles)?data.suggestedTitles:[]).slice(0,12).map(x=>clean(x,105)).filter(x=>x.length>=3))]};
}
export function createAuxiliaryAdapter({activationOrigin,aiOrigin,tokenFromCookie,fetcher=fetch,onDiagnostic=()=>{}}){
 let active=0;
 return async function handle({url,headers,body,signal}){
  const token=tokenFromCookie(headers.cookie);if(!token)return {status:401,body:{ok:false,error:"activation_required"}};
  const commentary=url.pathname==="/api/commentary",translation=url.pathname==="/api/ai/translate";
  const area=commentary?"commentary":translation?"translation":"interpretation";
  const report=(reason,status)=>{try{onDiagnostic(area,reason,status);}catch{}};
  const origin=commentary?activationOrigin:aiOrigin;if(!origin){report("not_configured",503);return {status:503,body:{ok:false,error:"service_not_configured"}};}
  let endpoint,payload,channel;
  try{
   if(commentary){channel=url.searchParams.get("channel");if(!/^[1-9][0-9]{0,14}$/.test(channel||""))throw Error("invalid_channel");endpoint="/api/v1/stream/audio/catalog";}
   else if(translation){const overview=clean(body?.overview,3500),title=clean(body?.title,250);if(!overview)throw Error("invalid_overview");endpoint="/v1/translate";payload={title,overview,locale:"ar"};}
   else{if(typeof body?.text!=="string"||body.text.length>160)throw Error("invalid_query");endpoint="/v1/search/interpret";payload={text:contextualQuery(body.text,body.previous),locale:body.locale==="en"?"en":"ar"};}
  }catch{return {status:400,body:{ok:false,error:"invalid_request"}};}
  if(active>=8)return {status:429,body:{ok:false,error:"service_busy"}};
  active++;
  try{
   const r=await fetcher(new URL(endpoint,origin),{method:commentary?"GET":"POST",headers:{Authorization:"Bearer "+token,Accept:"application/json",...(payload?{"Content-Type":"application/json"}:{})},...(payload?{body:JSON.stringify(payload)}:{}),redirect:"error",cache:"no-store",signal:AbortSignal.any([signal,AbortSignal.timeout(24000)])});
   if(!r.ok){report("upstream_http",r.status);await r.body?.cancel();return {status:[401,403,429].includes(r.status)?r.status:503,body:{ok:false,error:"service_unavailable"}};}
   const data=await boundedJson(r,commentary?262144:32768);
   if(commentary)return {status:200,body:commentaryCatalog(data,channel)};
   if(translation){const translatedOverview=clean(data.translatedOverview,5500);if(data.ok!==true||!/[\u0600-\u06ff]/.test(translatedOverview))throw Error("invalid_translation");return {status:200,body:{ok:true,translatedTitle:clean(data.translatedTitle,250),translatedOverview}};}
   return {status:200,body:cleanInterpretation(data)};
  }catch(error){if(!signal.aborted){const reason=error?.name==="TimeoutError"?"timeout":["invalid_translation","invalid_ai_response","response_too_large","missing_body"].includes(error?.message)?error.message:error instanceof SyntaxError?"invalid_json":"connection_or_response";report(reason,503);}return {status:503,body:{ok:false,error:"service_unavailable"}};}finally{active--;}
 };
}
