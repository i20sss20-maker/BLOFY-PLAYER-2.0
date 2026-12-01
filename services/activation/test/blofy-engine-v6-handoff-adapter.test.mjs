import test from 'node:test';
import assert from 'node:assert/strict';
import {createV6PriorOwnerDrainObserver,createV6ProductionHandoff} from '../src/blofy-engine-v6-handoff-adapter.mjs';
const identity={sourceId:'12345678-1234-4234-8234-123456789abc',previousOwner:'hostbrr',nextOwner:'linode',drainStartedAt:12345};
const state={ok:true,mode:'draining',owner:'hostbrr',nextOwner:'linode',epoch:12345};
const health={ok:true,role:'media_plane',draining:true,runtimeLease:{enabled:true,configured:true,permitted:false},
 activeDirectMediaClients:0,activeDirectRequests:0,pendingIngressHolds:0,unconfirmedIngressReleases:0,activeTickets:0,
 fanout:{activeFeeds:0,viewers:0,pendingSourceHandoffs:0}};
test('V6 prior owner observer checks exact drain before and after pinned read-only health',async()=>{
 let reads=0,requests=0;
 const fn=createV6PriorOwnerDrainObserver({token:'t'.repeat(40),readState:async id=>{assert.equal(id,identity.sourceId);reads++;return state},
  fetchImpl:async(url,opts)=>{requests++;assert.equal(url,'https://media2.blofyplayer.com/internal/relay-health');assert.equal(opts.method,'GET');assert.equal(opts.redirect,'error');return new Response(JSON.stringify(health))}});
 assert.equal(await fn(identity),true);assert.equal(reads,2);assert.equal(requests,1);
});
test('V6 prior owner observer refuses ambiguous closure, old epoch and unreachable owner',async()=>{
 for(const patch of [{draining:false},{pendingIngressHolds:1},{unconfirmedIngressReleases:1},{runtimeLease:{enabled:true,configured:true,permitted:true}},{fanout:{activeFeeds:0,viewers:0}}]){
  const fn=createV6PriorOwnerDrainObserver({token:'t'.repeat(40),readState:async()=>state,
   fetchImpl:async()=>new Response(JSON.stringify({...health,...patch}))});
  assert.equal(await fn(identity),false);
 }
 let reads=0;
 const changed=createV6PriorOwnerDrainObserver({token:'t'.repeat(40),readState:async()=>++reads===1?state:{...state,epoch:12346},
  fetchImpl:async()=>new Response(JSON.stringify(health))});
 assert.equal(await changed(identity),false);
 const offline=createV6PriorOwnerDrainObserver({token:'t'.repeat(40),readState:async()=>state,fetchImpl:async()=>{throw Error('offline')}});
 assert.equal(await offline(identity),false);
});
test('V6 production composition defaults off and cannot run without trusted coverage',async()=>{
 assert.equal((await createV6ProductionHandoff({env:{}})()).reason,'disabled');
 const env=Object.fromEntries(['BLOFY_RELAY_AUTO_HANDOFF','BLOFY_ENGINE_LEGACY_INGRESS_GATE','BLOFY_ENGINE_RELAY_HOLDS','BLOFY_RELAY_ENGINE_OWNERSHIP','BLOFY_RELAY_OWNER_ROUTING','BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER'].map(k=>[k,'1']));
 assert.equal((await createV6ProductionHandoff({env,readProviderAccount:async()=>{throw Error('must not read')}})()).reason,'trusted_adapters_missing');
});
