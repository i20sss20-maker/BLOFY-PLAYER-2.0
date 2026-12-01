import test from 'node:test';
import assert from 'node:assert/strict';
import {readV6EngineStatus} from '../src/blofy-engine-v6-status.mjs';
test('V6 central status reads pinned peers, redacts arbitrary fields and distinguishes unavailable',async()=>{
 const calls=[];
 const result=await readV6EngineStatus({token:'x'.repeat(40),clock:()=>12345,fetchImpl:async(url,options)=>{
  calls.push({url,options});
  if(url.includes('media.blofyplayer.com'))return new Response('',{status:503});
  return new Response(JSON.stringify({ok:true,enabled:true,runtime:{localEngine:'hostbrr',
   edge:{activeFeeds:2,viewers:50,performance:{firstMediaAverageMs:120},secret:'hidden'},
   srt:{mode:'restricted_network_pilot'}},sourceCapacity:{activeFeeds:2,providerUrl:'private'}}));
 }});
 assert.equal(calls.length,2);assert.ok(calls.every(c=>c.options.redirect==='error'));
 assert.equal(result.engines.hostbrr.edge.viewers,50);assert.equal(result.engines.hostbrr.performance.firstMediaAverageMs,120);
 assert.equal(result.engines.linode.reachable,false);assert.equal(result.providerSlotVerified,false);
 assert.ok(!JSON.stringify(result).includes('hidden'));assert.ok(!JSON.stringify(result).includes('private'));
});
test('V6 central status refuses misidentified engine and does not contact hosts without token',async()=>{
 const bad=await readV6EngineStatus({token:'x'.repeat(40),fetchImpl:async()=>new Response(JSON.stringify({ok:true,enabled:true,runtime:{localEngine:'unknown'}}))});
 assert.equal(bad.engines.hostbrr.reason,'invalid_status');
 const missing=await readV6EngineStatus({token:'',fetchImpl:async()=>{throw Error('must not fetch')}});
 assert.equal(missing.engines.linode.reason,'unconfigured');
});

test('V6 status preserves separate source slot counts rather than source scope count',async()=>{
 const r=await readV6EngineStatus({token:'x'.repeat(40),fetchImpl:async()=>new Response(JSON.stringify({ok:true,enabled:false,sourceCapacity:{activeFeeds:2,pendingSourceHandoffs:1,pendingSourceReleaseSlots:3,occupiedFeedSlots:5,reservedLicensedFeedSlots:5,maxFeeds:8}}))});
 assert.equal(r.engines.hostbrr.source.pendingSourceReleaseSlots,3);assert.equal(r.engines.hostbrr.source.occupiedFeedSlots,5);assert.equal(r.engines.hostbrr.transport,null);
});
