import test from 'node:test';
import assert from 'node:assert/strict';
import {createRelayHandoffCoordinator} from '../src/blofy-relay-handoff-coordinator.mjs';
const sourceId='11111111-1111-4111-8111-111111111111',now=1700000000000;
function fixture({owner='hostbrr',primaryHealthy=false,standbyHealthy=true,age=400000,openHolds=0,coverage=true,stopped=true,activeConnections=0,mode='legacy',enabled=true}={}){
 let state={ok:true,mode,owner,nextOwner:mode==='draining'?(owner==='hostbrr'?'linode':'hostbrr'):null,epoch:now-1000,openHolds};
 const calls=[];
 const opts={enabled,sourceId,clock:()=>now,
  readHealth:async()=>({hostbrr:{ok:primaryHealthy,observedAt:now,since:now-age},linode:{ok:standbyHealthy,observedAt:now,since:now-age}}),
  verifyCoverage:async({phase})=>{calls.push(phase);return coverage},
  stopPreviousOwner:async i=>{calls.push('stop:'+i.previousOwner);return stopped},
  observeProviderRelease:async i=>{calls.push('observe');return {...i,authoritative:true,scope:'all_paths',activeConnections,maxConnections:1,observedAt:now}},
  gate:{
    readRelayOwnerState:async()=>({...state}),
    beginRelayDrain:async({expectedOwner,nextOwner})=>{calls.push('begin');state={...state,mode:'draining',owner:expectedOwner,nextOwner,epoch:now};return {...state}},
    commitRelayOwner:async({expectedOwner,nextOwner,proof})=>{calls.push('commit');assert.equal(proof.previousOwner,expectedOwner);assert.equal(proof.drainStartedAt,state.epoch);state={...state,mode:'legacy',owner:nextOwner,nextOwner:null};return {ok:true}}
  }};
 return {calls,opts,run:createRelayHandoffCoordinator(opts),state:()=>state};
}
test('stable outage commits standby only after stop, zero holds and release',async()=>{
 const f=fixture();assert.deepEqual(await f.run(),{ok:true,action:'owner_committed',owner:'linode'});
 assert.deepEqual(f.calls,['preflight','begin','stop:hostbrr','drained','observe','drained','commit']);
 assert.equal(f.state().owner,'linode');
});
test('primary return is delayed and independently fenced',async()=>{
 const early=fixture({owner:'linode',primaryHealthy:true,age:60000});
 assert.equal((await early.run()).reason,'no_stable_transition');
 const f=fixture({owner:'linode',primaryHealthy:true});
 assert.equal((await f.run()).owner,'hostbrr');
 assert.ok(f.calls.includes('stop:linode'));
});
test('no unverified transition or premature commit',async()=>{
 for(const [o,reason] of [[{coverage:false},'coverage_unconfirmed'],[{age:1000},'no_stable_transition'],[{stopped:false},'stop_unconfirmed'],[{openHolds:1},'holds_open'],[{activeConnections:1},'provider_release_unconfirmed'],[{enabled:false},'disabled']]){
  const f=fixture(o);assert.equal((await f.run()).reason,reason);assert.ok(!f.calls.includes('commit'));
 }
});
test('restarted coordinator resumes persisted drain without selecting a new destination',async()=>{
 const f=fixture({mode:'draining'});assert.equal((await f.run()).owner,'linode');assert.ok(!f.calls.includes('begin'));
});

test('destination fails during drain: do not commit even with release proof',async()=>{
 const f=fixture();let reads=0;const original=f.opts.readHealth;
 f.opts.readHealth=async()=>{
   const health=await original();
   if(++reads>1)health.linode={...health.linode,ok:false};
   return health;
 };
 assert.equal((await createRelayHandoffCoordinator(f.opts)()).reason,'destination_unavailable');
 assert.ok(f.calls.includes('observe'));assert.ok(!f.calls.includes('commit'));
 assert.equal(f.state().mode,'draining');
});
test('expired release proof after slow health verification cannot commit',async()=>{
 const f=fixture();let at=now,reads=0;const original=f.opts.readHealth;
 f.opts.clock=()=>at;
 f.opts.readHealth=async()=>{
   const health=await original();
   if(++reads>1){at+=11000;health.linode.observedAt=at}
   return health;
 };
 assert.equal((await createRelayHandoffCoordinator(f.opts)()).reason,'provider_release_unconfirmed');
 assert.ok(!f.calls.includes('commit'));
});
test('destination health recovers and persisted drain can safely resume',async()=>{
 const f=fixture();let reads=0;const original=f.opts.readHealth;
 f.opts.readHealth=async()=>{
   const health=await original();
   if(++reads===2)health.linode={...health.linode,ok:false};
   return health;
 };
 const run=createRelayHandoffCoordinator(f.opts);
 assert.equal((await run()).reason,'destination_unavailable');
 assert.equal((await run()).owner,'linode');
 assert.equal(f.calls.filter(x=>x==='begin').length,1);
 assert.equal(f.calls.filter(x=>x==='commit').length,1);
});

test('tracked health requires 30 seconds of continuous observations before drain',async()=>{
 const f=fixture();let at=now;
 f.opts.trackHealthContinuity=true;f.opts.clock=()=>at;
 f.opts.readHealth=async()=>({hostbrr:{ok:false,observedAt:at},linode:{ok:true,observedAt:at}});
 f.opts.observeProviderRelease=async i=>({...i,authoritative:true,scope:'all_paths',activeConnections:0,maxConnections:1,observedAt:at});
 const run=createRelayHandoffCoordinator(f.opts);
 for(let i=0;i<6;i++){
  assert.equal((await run()).reason,'no_stable_transition');at+=5000;
 }
 assert.equal((await run()).owner,'linode');
 assert.equal(f.calls.filter(x=>x==='begin').length,1);
});

test('multichannel handoff requires the same explicitly approved quota and zero source sessions',async()=>{
 for(const [quota,observed,active,reason] of [[5,5,0,null],[5,1,0,'provider_release_unconfirmed'],[5,5,1,'provider_release_unconfirmed'],[0,5,0,'source_capacity_unconfirmed']]){
  const f=fixture();f.opts.expectedRelayMaxConnections=quota;
  f.opts.observeProviderRelease=async i=>({...i,authoritative:true,scope:'all_paths',activeConnections:active,maxConnections:observed,observedAt:now});
  const result=await createRelayHandoffCoordinator(f.opts)();
  assert.equal(result.ok,reason===null);
  if(reason)assert.equal(result.reason,reason);
  assert.equal(f.calls.includes('commit'),reason===null);
 }
});

test('lost coverage during last health observation prevents ownership commit',async()=>{
 const f=fixture();let healthyReads=0,covered=true;
 const original=f.opts.readHealth,verify=f.opts.verifyCoverage;
 f.opts.readHealth=async()=>{const value=await original();if(++healthyReads===2)covered=false;return value};
 f.opts.verifyCoverage=async i=>{await verify(i);return covered};
 assert.equal((await createRelayHandoffCoordinator(f.opts)()).reason,'coverage_unconfirmed');
 assert.ok(!f.calls.includes('commit'));
 assert.equal(f.state().mode,'draining');
});
test('slow final coverage makes previous release proof expire before commit',async()=>{
 const f=fixture();let at=now,checks=0;
 f.opts.clock=()=>at;
 const verify=f.opts.verifyCoverage;
 f.opts.verifyCoverage=async i=>{const value=await verify(i);if(++checks===3)at+=11000;return value};
 const original=f.opts.readHealth;
 f.opts.readHealth=async()=>{const health=await original();health.linode.observedAt=at;return health};
 assert.equal((await createRelayHandoffCoordinator(f.opts)()).reason,'destination_unavailable');
 assert.ok(!f.calls.includes('commit'));
});
