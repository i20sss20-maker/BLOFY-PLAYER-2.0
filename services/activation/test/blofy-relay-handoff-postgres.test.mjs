// This suite deliberately uses a disposable PostgreSQL instance, never a
// production database. No upstream requests, tokens or real subscribers.
import test from 'node:test';
import assert from 'node:assert/strict';
import pg from 'pg';
import {randomUUID} from 'node:crypto';
import {createEngineIngressGate,ensureEngineIngressGate} from '../src/blofy-engine-ingress-gate.mjs';
import {createRelayHandoffCoordinator} from '../src/blofy-relay-handoff-coordinator.mjs';
import {selectOwnedRelayEnvironment} from '../src/xtream-stream-relay-bridge.mjs';

const url=process.env.BLOFY_TEST_DISPOSABLE_PG_URL;
test('real PostgreSQL serializes two competing handoffs and fences old owner and routing',
 {skip:!url,timeout:30000},async()=>{
 const u=new URL(url);
 assert.ok(['127.0.0.1','localhost'].includes(u.hostname));
 assert.equal(u.pathname,'/blofy_handoff_test');
 const pool=new pg.Pool({connectionString:url,max:6});
 const sourceId=randomUUID(),holdId=randomUUID(),schema='handoff_'+sourceId.replaceAll('-','');
 const admin=await pool.connect();
 let isolated;
 try{
  await admin.query('CREATE SCHEMA '+schema);
  isolated=new pg.Pool({connectionString:url,max:6,options:'-c search_path='+schema});
  await ensureEngineIngressGate(isolated);
  // Minimal ledger fixture: the actual gate only reads this state.
  await isolated.query('CREATE TABLE blofy_linode_feed_ledger(source_id uuid PRIMARY KEY,state text NOT NULL)');
  const gate=createEngineIngressGate(isolated,{sourceId,enabled:true});
  assert.equal((await gate.initialize()).ok,true);
  await isolated.query("UPDATE blofy_engine_ingress_gate SET relay_owner='hostbrr' WHERE source_id=$1",[sourceId]);
  const env={BLOFY_RELAY_OWNER_ROUTING:'1',BLOFY_RELAY_ENGINE_OWNERSHIP:'1',BLOFY_STREAM_RELAY_EXTERNAL_CUTOVER:'1'};
  const route=()=>selectOwnedRelayEnvironment({sourceId,env,readApprovedSource:async()=>sourceId,
    readOwner:async id=>(await isolated.query('SELECT mode,relay_owner FROM blofy_engine_ingress_gate WHERE source_id=$1',[id])).rows[0]});
  assert.equal((await route()).BLOFY_STREAM_RELAY_MEDIA_ORIGIN,'https://media2.blofyplayer.com');
  assert.equal((await gate.enterOwnedRelay(holdId,'hostbrr')).ok,true);
  const options={enabled:true,gate,sourceId,
    readHealth:async()=>{const n=Date.now();return {hostbrr:{ok:false,observedAt:n,since:n-60000},linode:{ok:true,observedAt:n,since:n-60000}}},
    verifyCoverage:async()=>true,stopPreviousOwner:async()=>true,
    observeProviderRelease:async i=>({...i,authoritative:true,scope:'all_paths',activeConnections:0,maxConnections:1,observedAt:Date.now()})};
  const a=createRelayHandoffCoordinator(options),b=createRelayHandoffCoordinator(options);
  const first=await Promise.all([a(),b()]);
  assert.ok(first.every(x=>!x.ok));
  assert.equal((await gate.readRelayOwnerState()).mode,'draining');
  await assert.rejects(route(),/relay_owner_unavailable/);
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'linode')).ok,false);
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'hostbrr')).ok,false);
  assert.equal((await gate.closeOwnedRelay(holdId,'linode')).ok,false);
  assert.equal((await gate.closeOwnedRelay(holdId,'hostbrr')).ok,true);
  const next=await Promise.all([a(),b()]);
  assert.equal(next.filter(x=>x.ok&&x.owner==='linode').length,1);
  assert.equal((await route()).BLOFY_STREAM_RELAY_MEDIA_ORIGIN,'https://media.blofyplayer.com');
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'hostbrr')).ok,false);
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'linode')).ok,true);
 }finally{
  if(isolated)await isolated.end();
  await admin.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');
  admin.release();await pool.end();
 }
});

test('real PostgreSQL serializes optional source admission across separate gateway pools',
 {skip:!url,timeout:30000},async()=>{
 const u=new URL(url);
 assert.ok(['127.0.0.1','localhost'].includes(u.hostname));
 assert.equal(u.pathname,'/blofy_handoff_test');
 const root=new pg.Pool({connectionString:url,max:2});
 const sourceId=randomUUID(),schema='priority_'+sourceId.replaceAll('-','');
 const admin=await root.connect();
 let poolA,poolB;
 try{
  await admin.query('CREATE SCHEMA '+schema);
  const options={connectionString:url,max:3,options:'-c search_path='+schema};
  poolA=new pg.Pool(options);poolB=new pg.Pool(options);
  await ensureEngineIngressGate(poolA);
  await poolA.query('CREATE TABLE blofy_linode_feed_ledger(source_id uuid PRIMARY KEY,state text NOT NULL)');
  const a=createEngineIngressGate(poolA,{sourceId,enabled:true});
  const b=createEngineIngressGate(poolB,{sourceId,enabled:true});
  assert.equal((await a.initialize()).ok,true);
  const foreground=randomUUID();
  assert.equal((await a.enterLegacy(foreground)).ok,true);
  const blocked=await Promise.all(Array.from({length:6},()=>b.enterLegacy(randomUUID(),{background:true})));
  assert.ok(blocked.every(x=>!x.ok&&x.reason==='background_source_busy'));
  assert.equal((await b.closeLegacy(foreground)).ok,true);
  const ids=[randomUUID(),randomUUID()];
  const race=await Promise.all([a.enterLegacy(ids[0],{background:true}),b.enterLegacy(ids[1],{background:true})]);
  assert.equal(race.filter(x=>x.ok).length,1);
  assert.equal(race.filter(x=>x.reason==='background_source_busy').length,1);
  const winner=ids[race.findIndex(x=>x.ok)];
  // An already admitted optional request is not forcibly cancelled. A
  // foreground request still enters; use the explicit optional-media pause
  // when diagnosing live streams to prevent new optional work altogether.
  const viewer=randomUUID();
  assert.equal((await b.enterLegacy(viewer)).ok,true);
  assert.equal((await a.closeLegacy(winner)).ok,true);
  assert.equal((await a.enterLegacy(randomUUID(),{background:true})).reason,'background_source_busy');
  assert.equal((await b.closeLegacy(viewer)).ok,true);
  await poolA.query("INSERT INTO blofy_linode_feed_ledger(source_id,state) VALUES($1,'unknown')",[sourceId]);
  assert.equal((await b.enterLegacy(randomUUID(),{background:true})).reason,'background_source_busy');
  const state=await a.readRelayOwnerState();
  assert.equal(state.openHolds,0);
 }finally{
  await Promise.all([poolA?.end(),poolB?.end()]);
  await admin.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');
  admin.release();await root.end();
 }
});

test('real PostgreSQL multi-channel handoff requires all holds closed and exact fresh approved quota',
 {skip:!url,timeout:30000},async()=>{
 const u=new URL(url);assert.ok(['127.0.0.1','localhost'].includes(u.hostname));
 assert.equal(u.pathname,'/blofy_handoff_test');
 const root=new pg.Pool({connectionString:url,max:2});
 const sourceId=randomUUID(),schema='multi_'+sourceId.replaceAll('-','');
 const admin=await root.connect();
 let p1,p2;
 try{
  await admin.query('CREATE SCHEMA '+schema);
  const cfg={connectionString:url,max:4,options:'-c search_path='+schema};
  p1=new pg.Pool(cfg);p2=new pg.Pool(cfg);
  await ensureEngineIngressGate(p1);
  await p1.query('CREATE TABLE blofy_linode_feed_ledger(source_id uuid PRIMARY KEY,state text NOT NULL)');
  const quota=5,opts={sourceId,enabled:true,expectedRelayMaxConnections:quota};
  const a=createEngineIngressGate(p1,opts),b=createEngineIngressGate(p2,opts);
  assert.equal((await a.initialize()).ok,true);
  // Test fixture only: not a production bootstrap path.
  await p1.query("UPDATE blofy_engine_ingress_gate SET relay_owner='hostbrr' WHERE source_id=$1",[sourceId]);
  const ids=Array.from({length:3},()=>randomUUID());
  assert.ok((await Promise.all(ids.map(id=>a.enterOwnedRelay(id,'hostbrr')))).every(x=>x.ok));
  let observed=quota,active=0;
  const settings={enabled:true,sourceId,expectedRelayMaxConnections:quota,
   readHealth:async()=>{const n=Date.now();return {hostbrr:{ok:false,observedAt:n,since:n-60000},linode:{ok:true,observedAt:n,since:n-60000}}},
   verifyCoverage:async()=>true,stopPreviousOwner:async()=>true,
   observeProviderRelease:async i=>({...i,authoritative:true,scope:'all_paths',activeConnections:active,maxConnections:observed,observedAt:Date.now()})};
  const runA=createRelayHandoffCoordinator({...settings,gate:a}),runB=createRelayHandoffCoordinator({...settings,gate:b});
  assert.equal((await runA()).reason,'holds_open');
  assert.equal((await b.enterOwnedRelay(randomUUID(),'linode')).ok,false);
  assert.ok((await Promise.all(ids.slice(0,2).map(id=>a.closeOwnedRelay(id,'hostbrr')))).every(x=>x.ok));
  assert.equal((await runB()).reason,'holds_open');
  assert.equal((await a.closeOwnedRelay(ids[2],'hostbrr')).ok,true);
  observed=1;assert.equal((await runA()).reason,'provider_release_unconfirmed');
  observed=quota;active=1;assert.equal((await runB()).reason,'provider_release_unconfirmed');
  active=0;
  const results=await Promise.all([runA(),runB()]);
  assert.equal(results.filter(x=>x.ok&&x.owner==='linode').length,1);
  assert.equal((await a.readRelayOwnerState()).owner,'linode');
  assert.equal((await a.enterOwnedRelay(randomUUID(),'hostbrr')).ok,false);
  const fresh=Array.from({length:3},()=>randomUUID());
  assert.ok((await Promise.all(fresh.map(id=>b.enterOwnedRelay(id,'linode')))).every(x=>x.ok));
  assert.equal((await b.readRelayOwnerState()).openHolds,3);
 }finally{
  await Promise.all([p1?.end(),p2?.end()]);
  await admin.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');
  admin.release();await root.end();
 }
});

import {ensureV6OriginEpoch} from '../src/blofy-engine-v6-origin-epoch.mjs';
test('real PostgreSQL V6 generation changes on drain and return to same origin, not ordinary reads', {skip:!url,timeout:30000},async()=>{
 const u=new URL(url);assert.ok(['127.0.0.1','localhost'].includes(u.hostname));
 assert.equal(u.pathname,'/blofy_handoff_test');
 const root=new pg.Pool({connectionString:url,max:2});
 const sourceId=randomUUID(),schema='v6_'+sourceId.replaceAll('-','');
 const admin=await root.connect();let isolated;
 try{
  await admin.query('CREATE SCHEMA '+schema);
  isolated=new pg.Pool({connectionString:url,max:3,options:'-c search_path='+schema});
  await ensureEngineIngressGate(isolated);
  const gate=createEngineIngressGate(isolated,{sourceId,enabled:true});
  await gate.initialize();
  await isolated.query("UPDATE blofy_engine_ingress_gate SET relay_owner='hostbrr' WHERE source_id=$1",[sourceId]);
  assert.equal((await gate.readV6OriginOwner()).ok,false,'unmigrated schema denies V6');
  await ensureV6OriginEpoch(isolated);
  const first=await gate.readV6OriginOwner();
  assert.equal(first.engineId,'hostbrr');assert.ok(first.epoch>0);
  await ensureV6OriginEpoch(isolated);
  assert.equal((await gate.readV6OriginOwner()).epoch,first.epoch);
  await isolated.query("UPDATE blofy_engine_ingress_gate SET mode='draining',relay_next_owner='linode' WHERE source_id=$1",[sourceId]);
  assert.equal((await gate.readV6OriginOwner()).ok,false);
  await isolated.query("UPDATE blofy_engine_ingress_gate SET mode='legacy',relay_next_owner=NULL WHERE source_id=$1",[sourceId]);
  const second=await gate.readV6OriginOwner();
  assert.equal(second.engineId,'hostbrr');assert.ok(second.epoch>first.epoch);
  await isolated.query("UPDATE blofy_engine_ingress_gate SET relay_owner='linode' WHERE source_id=$1",[sourceId]);
  const third=await gate.readV6OriginOwner();
  assert.equal(third.engineId,'linode');assert.ok(third.epoch>second.epoch);
 }finally{await isolated?.end();await admin.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');admin.release();await root.end()}
});

import {createRelayProviderReleaseObserver} from '../src/blofy-relay-provider-release-observer.mjs';
test('V6 real PostgreSQL round-trip handoff uses independent release observer and monotonic private epochs',
 {skip:!url,timeout:30000},async()=>{
 const u=new URL(url);assert.ok(['127.0.0.1','localhost'].includes(u.hostname));
 assert.equal(u.pathname,'/blofy_handoff_test');
 const root=new pg.Pool({connectionString:url,max:2}),admin=await root.connect();
 const sourceId=randomUUID(),schema='roundtrip_'+sourceId.replaceAll('-',''),quota=5;
 let pool;
 try{
  await admin.query('CREATE SCHEMA '+schema);
  pool=new pg.Pool({connectionString:url,max:4,options:'-c search_path='+schema});
  await ensureEngineIngressGate(pool);
  await pool.query('CREATE TABLE blofy_linode_feed_ledger(source_id uuid PRIMARY KEY,state text NOT NULL)');
  const gate=createEngineIngressGate(pool,{sourceId,enabled:true,expectedRelayMaxConnections:quota});
  assert.equal((await gate.initialize()).ok,true);
  await pool.query("UPDATE blofy_engine_ingress_gate SET relay_owner='hostbrr' WHERE source_id=$1",[sourceId]);
  await ensureV6OriginEpoch(pool);
  const first=await gate.readV6OriginOwner();assert.equal(first.engineId,'hostbrr');
  let active=3,reportedQuota=quota,covered=true,stopOK=true,healthyHost=false,reads=0;
  const stops=[];
  const verifyCoverage=async()=>covered;
  const observe=createRelayProviderReleaseObserver({sourceId,expectedRelayMaxConnections:quota,
   readApprovedSource:async()=>({sourceId,reportedMaxConnections:quota}),
   readOwnerState:()=>gate.readRelayOwnerState(),verifyCoverage,
   readProviderAccount:async id=>{assert.equal(id,sourceId);reads++;return {activeConnections:active,maxConnections:reportedQuota}}});
  const tick=createRelayHandoffCoordinator({enabled:true,gate,sourceId,expectedRelayMaxConnections:quota,
   verifyCoverage,observeProviderRelease:observe,
   stopPreviousOwner:async i=>{stops.push(i.previousOwner);return stopOK},
   readHealth:async()=>{const now=Date.now();return {
    hostbrr:{ok:healthyHost,observedAt:now,since:now-360000},
    linode:{ok:true,observedAt:now,since:now-360000}}}});
  const holds=Array.from({length:3},()=>randomUUID());
  for(const id of holds)assert.equal((await gate.enterOwnedRelay(id,'hostbrr')).ok,true);
  stopOK=false;assert.equal((await tick()).reason,'stop_unconfirmed');
  assert.equal((await gate.readV6OriginOwner()).ok,false);
  stopOK=true;assert.equal((await tick()).reason,'holds_open');assert.equal(reads,0);
  for(const id of holds)assert.equal((await gate.closeOwnedRelay(id,'hostbrr')).ok,true);
  assert.equal((await tick()).reason,'provider_release_unconfirmed');assert.equal(reads,1);
  active=0;reportedQuota=quota-1;assert.equal((await tick()).reason,'provider_release_unconfirmed');
  reportedQuota=quota;covered=false;assert.equal((await tick()).reason,'coverage_unconfirmed');
  covered=true;
  assert.deepEqual(await tick(),{ok:true,action:'owner_committed',owner:'linode'});
  const second=await gate.readV6OriginOwner();assert.equal(second.engineId,'linode');assert.ok(second.epoch>first.epoch);
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'hostbrr')).ok,false);
  const hold=randomUUID();assert.equal((await gate.enterOwnedRelay(hold,'linode')).ok,true);
  healthyHost=true;active=1;
  assert.equal((await tick()).reason,'holds_open');assert.equal((await gate.readV6OriginOwner()).ok,false);
  assert.equal((await gate.closeOwnedRelay(hold,'linode')).ok,true);
  assert.equal((await tick()).reason,'provider_release_unconfirmed');
  active=0;
  assert.deepEqual(await tick(),{ok:true,action:'owner_committed',owner:'hostbrr'});
  const third=await gate.readV6OriginOwner();assert.equal(third.engineId,'hostbrr');assert.ok(third.epoch>second.epoch);
  assert.equal((await gate.enterOwnedRelay(randomUUID(),'linode')).ok,false);
  assert.equal((await gate.readRelayOwnerState()).openHolds,0);
  assert.ok(stops.includes('hostbrr')&&stops.includes('linode'));
 }finally{await pool?.end();await admin.query('DROP SCHEMA IF EXISTS '+schema+' CASCADE');admin.release();await root.end()}
});
