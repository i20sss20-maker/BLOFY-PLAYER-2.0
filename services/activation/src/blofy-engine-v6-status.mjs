// On-demand status only. No source probe, timer, mutation or failover command.
const ORIGINS=Object.freeze({hostbrr:'https://media2.blofyplayer.com',linode:'https://media.blofyplayer.com'});
const num=v=>Number.isSafeInteger(v)&&v>=0?v:null;
const keys=(obj,list)=>Object.fromEntries(list.map(k=>[k,num(obj?.[k])]));
async function readBounded(response){
 if(!response.body)throw Error('status_missing_body');
 const r=response.body.getReader();let bytes=0;const parts=[];
 try{for(;;){const p=await r.read();if(p.done)break;
  bytes+=p.value.length;if(bytes>32768)throw Error('status_too_large');parts.push(Buffer.from(p.value))}
  return JSON.parse(Buffer.concat(parts).toString('utf8'));
 }finally{void r.cancel().catch(()=>{});try{r.releaseLock()}catch{}}
}
export async function readV6EngineStatus({token=process.env.BLOFY_STREAM_RELAY_SHARED_TOKEN,
 fetchImpl=fetch,clock=Date.now}={}){
 async function read(id){
  if(typeof token!=='string'||token.length<32)return {reachable:false,reason:'unconfigured'};
  try{
   const r=await fetchImpl(ORIGINS[id]+'/internal/v6-status',{method:'GET',redirect:'error',
    cache:'no-store',signal:AbortSignal.timeout(3000),
    headers:{authorization:'Bearer '+token,accept:'application/json'}});
   if(r.status!==200){void r.body?.cancel().catch(()=>{});return {reachable:false,reason:'status_unavailable'}}
   const data=await readBounded(r);
   if(data?.ok!==true||typeof data.enabled!=='boolean'||data.enabled&&data.runtime?.localEngine!==id)
    return {reachable:false,reason:'invalid_status'};
   const edge=data.runtime?.edge,source=data.sourceCapacity,perf=edge?.performance;
   return {reachable:true,enabled:data.enabled,edge:keys(edge,['activeFeeds','viewers','retiringFeeds','bufferedBytes','originFailures','unconfirmedOriginCleanup']),
    performance:keys(perf,['firstMediaSamples','firstMediaAverageMs','firstMediaMaxMs','firstMediaTimeouts','idleTimeouts','mediaBytes','viewerBytesQueued','peakViewers','peakFeeds']),
    source:keys(source,['activeFeeds','viewers','pendingSourceHandoffs','pendingSourceReleaseSlots','reservedLicensedFeedSlots','occupiedFeedSlots','maxFeeds','sourceLimitRejections']),
    transport:!data.enabled?null:data.runtime?.srt?.mode==='restricted_network_pilot'?'srt_pilot':data.runtime?.srt?.mode==='local_pilot'?'local_pilot':'https_default',
    providerSlotVerified:false,playbackVerified:false};
  }catch{return {reachable:false,reason:'status_unavailable'}}
 }
 const [hostbrr,linode]=await Promise.all([read('hostbrr'),read('linode')]);
 return {ok:true,readOnly:true,observedAt:clock(),engines:{hostbrr,linode},providerSlotVerified:false,playbackVerified:false};
}
