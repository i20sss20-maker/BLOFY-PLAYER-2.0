import {createEngineIngressGate} from './blofy-engine-ingress-gate.mjs';
import {readApprovedEngineSource} from './blofy-engine-schema-preflight.mjs';
import {createRelayHandoffCoordinator} from './blofy-relay-handoff-coordinator.mjs';
import {createRelayProviderReleaseObserver} from './blofy-relay-provider-release-observer.mjs';
import {checkProductionRelayPair} from './xtream-stream-relay-bridge.mjs';

// Internal composition only. No timers, HTTP route, provider call, or DB
// mutation at import. Never accept coverage/stop assertions from customers.
const hold=reason=>({ok:false,action:'hold',reason});
const uuid=/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/;
export function createProductionRelayHandoff({
 pool,env=process.env,readProviderAccount,verifyCoverage,stopPreviousOwner,
 readApproved=()=>readApprovedEngineSource(pool,env),
 createGate=opts=>createEngineIngressGate(pool,opts),
 readPair=()=>checkProductionRelayPair({env}),clock=Date.now
}={}){
 let runner=null,busy=false;
 const requiredFlags=['BLOFY_ENGINE_LEGACY_INGRESS_GATE','BLOFY_ENGINE_RELAY_HOLDS',
  'BLOFY_RELAY_ENGINE_OWNERSHIP','BLOFY_RELAY_OWNER_ROUTING','BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER'];
 const flagsReady=()=>env.BLOFY_RELAY_AUTO_HANDOFF==='1'&&requiredFlags.every(k=>env[k]==='1');
 let generation=0;
 return async function tick(){
  if(env.BLOFY_RELAY_AUTO_HANDOFF!=='1'){generation++;runner=null;return hold('disabled')}
  if(!flagsReady()){generation++;runner=null;return hold('production_flags_incomplete')}
  if(busy)return hold('tick_busy');
  if([readProviderAccount,verifyCoverage,stopPreviousOwner].some(x=>typeof x!=='function'))
   {runner=null;return hold('trusted_adapters_missing')}
  const raw=String(env.BLOFY_RELAY_APPROVED_PROVIDER_QUOTA??'');
  const quota=/^[1-9][0-9]*$/.test(raw)?Number(raw):NaN;
  if(!Number.isSafeInteger(quota)||quota<1){runner=null;return hold('source_capacity_unconfirmed')}
  busy=true;
  const startedGeneration=generation;
  const stillEnabled=()=>generation===startedGeneration&&flagsReady()&&String(env.BLOFY_RELAY_APPROVED_PROVIDER_QUOTA??'')===raw;
  try{
   const approved=await readApproved();
   if(!stillEnabled()){runner=null;return hold('runtime_guard_disabled')}
   if(!uuid.test(approved?.sourceId??'')||approved.reportedMaxConnections!==quota)
    {runner=null;return hold('source_capacity_unconfirmed')}
   const sourceId=approved.sourceId;
   if(runner&&(runner.sourceId!==sourceId||runner.quota!==quota))
    return hold('configured_source_changed');
   if(!runner){
    const gate=createGate({sourceId,enabled:true,expectedRelayMaxConnections:quota});
    const coverage=async identity=>{
     if(!stillEnabled())return false;
     const source=await readApproved();
     return stillEnabled()&&source?.sourceId===sourceId&&source.reportedMaxConnections===quota&&
      await verifyCoverage(identity)===true&&stillEnabled();
    };
    const observeProviderRelease=createRelayProviderReleaseObserver({
     sourceId,expectedRelayMaxConnections:quota,readApprovedSource:readApproved,
     readOwnerState:()=>gate.readRelayOwnerState(),readProviderAccount,
     verifyCoverage:coverage,clock
    });
    const readHealth=async()=>{
     const at=clock(),pair=await readPair(),end=clock();
     if(end<at||end-at>7000)return {};
     return Object.fromEntries(['hostbrr','linode'].flatMap(id=>
      typeof pair?.[id]?.ok==='boolean'?[[id,{ok:pair[id].ok,observedAt:at}]]:[]));
    };
    runner={sourceId,quota,tick:createRelayHandoffCoordinator({
     enabled:true,gate,sourceId,readHealth,verifyCoverage:coverage,
     stopPreviousOwner,observeProviderRelease,clock,
     expectedRelayMaxConnections:quota,trackHealthContinuity:true,canContinue:stillEnabled
    })};
   }
   const result=await runner.tick();
   if(!stillEnabled()||result.reason==='runtime_guard_disabled')runner=null;
   return result;
  }catch{runner=null;return hold('production_handoff_unavailable')}
  finally{busy=false}
 };
}
