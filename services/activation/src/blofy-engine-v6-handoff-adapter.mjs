import {createEngineIngressGate} from './blofy-engine-ingress-gate.mjs';
import {createProductionRelayHandoff} from './blofy-relay-production-handoff.mjs';
import {readApprovedEngineSource} from './blofy-engine-schema-preflight.mjs';
const ORIGINS=Object.freeze({hostbrr:'https://media2.blofyplayer.com',linode:'https://media.blofyplayer.com'});
const owner=id=>Object.hasOwn(ORIGINS,id);
const zero=(o,fields)=>fields.every(k=>o?.[k]===0);
const exactDrain=(s,i)=>s?.ok===true&&s.mode==='draining'&&s.owner===i.previousOwner&&
 s.nextOwner===i.nextOwner&&s.epoch===i.drainStartedAt&&s.openHolds===0;
async function boundedJson(r){
 if(!r.body)throw Error('missing_body');
 const reader=r.body.getReader();let size=0;const chunks=[];
 try{for(;;){const part=await reader.read();if(part.done)break;
  size+=part.value.byteLength;if(size>32768)throw Error('oversize');chunks.push(Buffer.from(part.value))}
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
 }finally{void reader.cancel().catch(()=>{});try{reader.releaseLock()}catch{}}
}
// Observe, never issue an unauthenticated stop command. A central draining
// state denies ingress and the existing runtime lease revokes the prior owner.
// Local proof is strictly separate from provider-wide release and coverage.
export function createV6PriorOwnerDrainObserver({readState,token,fetchImpl=fetch}={}){
 return async identity=>{
  if(!owner(identity?.previousOwner)||!owner(identity?.nextOwner)||
   identity.previousOwner===identity.nextOwner||!Number.isSafeInteger(identity.drainStartedAt)||
   typeof token!=='string'||token.length<32||typeof readState!=='function')return false;
  try{
   if(!exactDrain(await readState(identity.sourceId),identity))return false;
   const response=await fetchImpl(ORIGINS[identity.previousOwner]+'/internal/relay-health',{
    method:'GET',redirect:'error',cache:'no-store',signal:AbortSignal.timeout(3000),
    headers:{authorization:'Bearer '+token,accept:'application/json'}});
   if(response.status!==200){void response.body?.cancel().catch(()=>{});return false}
   const d=await boundedJson(response);
   const lease=d?.runtimeLease;
   // Expiry may terminate the old process before the observer sees draining.
   // A fresh restarted process has never received an owner lease. Accept it
   // only with matching identity, zero durable holds and no pending renewal.
   const stopped=d?.draining===true&&(lease?.stopped===true||lease?.revoked===true);
   const restarted=d?.draining===false&&lease?.successfulRenewals===0&&
    lease?.lastGrantAgeMs===null&&lease?.renewalInFlight===false;
   if(d?.ok!==true||d.role!=='media_plane'||d.v6EngineId!==identity.previousOwner||
    lease?.enabled!==true||lease?.configured!==true||lease?.permitted!==false||
    !(stopped||restarted)||
    !zero(d,['activeDirectMediaClients','activeDirectRequests','pendingIngressHolds','unconfirmedIngressReleases','activeTickets'])||
    !zero(d.fanout,['activeFeeds','viewers','pendingSourceHandoffs','pendingSourceReleaseSlots']))return false;
   return exactDrain(await readState(identity.sourceId),identity);
  }catch{return false}
 };
}
// Callable composition only, no background scheduler and no default enable.
// A real all-path coverage adapter is mandatory, not an environment assertion.
// readProviderAccount must be the existing authenticated connection-count read.
export function createV6ProductionHandoff({pool,env=process.env,readProviderAccount,verifyCoverage,fetchImpl=fetch}={}){
 const readApproved=()=>readApprovedEngineSource(pool,env);
 const stopPreviousOwner=createV6PriorOwnerDrainObserver({
  token:env.BLOFY_STREAM_RELAY_SHARED_TOKEN,fetchImpl,
  readState:async sourceId=>{
   const approved=await readApproved();
   if(approved?.sourceId!==sourceId)return null;
   return createEngineIngressGate(pool,{sourceId,enabled:true}).readRelayOwnerState();
  }});
 return createProductionRelayHandoff({pool,env,readApproved,readProviderAccount,verifyCoverage,stopPreviousOwner});
}
