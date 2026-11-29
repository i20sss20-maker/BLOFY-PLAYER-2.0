import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const app=readFileSync(new URL('../app.js',import.meta.url),'utf8');
const a=app.indexOf('function liveLatencyCatchup('),b=app.indexOf('\nfunction liveTransientRetryMs(',a);
const fn=runInNewContext(app.slice(a,b)+';liveLatencyCatchup');
const range=(a,b)=>({length:1,start:()=>a,end:()=>b});
function fixture(at=100,end=430){
 return {currentTime:at,readyState:4,paused:false,ended:false,seeking:false,seekable:range(90,end),buffered:range(90,130)};
}
function catchup(r,e,v){assert.equal(fn(r,e,v,10000,false,false),false);return fn(r,e,v,16000,false,false)}
test('HLS catches up even more than three minutes behind, without requiring target already buffered',()=>{
 const v=fixture(),r={};assert.equal(catchup(r,{liveSyncPosition:420},v),true);assert.equal(v.currentTime,420);
});
test('native HLS uses current seekable window',()=>{
 const v=fixture(),r={};assert.equal(catchup(r,null,v),true);assert.equal(v.currentTime,424);
});
test('direct TS uses buffered media, not unreceived playlist range',()=>{
 const v=fixture(),r={mode:'mpegts'};assert.equal(catchup(r,{},v),true);assert.equal(v.currentTime,127);
});
test('never seek backwards, even when playlist rolls back',()=>{
 const v=fixture(200),r={};assert.equal(catchup(r,{liveSyncPosition:120},v),false);assert.equal(v.currentTime,200);
});
test('no catchup on paused, hidden, explicit seek, or reconnecting session',()=>{
 for(const [patch,paused,hidden] of [[{},true,false],[{},false,true],[{localBufferSeekUntil:30000},false,false],[{reconnecting:true},false,false]]){
  const v=fixture();assert.equal(fn({...patch,liveLagSince:1},{liveSyncPosition:420},v,16000,paused,hidden),false);assert.equal(v.currentTime,100);
 }
});
test('no jump to expired or unknown sync position',()=>{
 for(const edge of [NaN,0,80,440]){
  const v=fixture(),r={};assert.equal(catchup(r,{liveSyncPosition:edge},v),false);assert.equal(v.currentTime,100);
 }
});
test('cooldown prevents repeated decoder seeks',()=>{
 const v=fixture(),r={liveLagSince:1,lastLiveCatchupAt:15000};assert.equal(fn(r,{liveSyncPosition:420},v,16000,false,false),false);
});
test('both HLS and direct TS watchdogs call the same helper',()=>{
 assert.equal((app.match(/liveLatencyCatchup\(record,record\.engine,video,now/g)||[]).length,2);
});

test('suspended watchdog must observe fresh lag before moving playback',()=>{
 const v=fixture(),r={},e={liveSyncPosition:420};
 assert.equal(fn(r,e,v,10000,false,false),false);
 assert.equal(fn(r,e,v,40000,false,false),false);
 assert.equal(v.currentTime,100);
 assert.equal(fn(r,e,v,46000,false,false),true);
 assert.equal(v.currentTime,420);
});
test('detached HLS engine getter cannot crash watchdog or move playhead',()=>{
 const v=fixture(),r={};
 assert.equal(fn(r,{get liveSyncPosition(){throw Error('detached')}},v,10000,false,false),false);
 assert.equal(v.currentTime,100);
});
test('TS catchup does not read an HLS-only engine property',()=>{
 const v=fixture(),r={mode:'mpegts'},e={get liveSyncPosition(){throw Error('not HLS')}};
 assert.equal(catchup(r,e,v),true);
 assert.equal(v.currentTime,127);
});

test('released HLS playlist reset recovery honors playback ownership and preview retry cap',()=>{
 const start=app.indexOf('engine.on(window.Hls.Events.LEVEL_LOADED');
 const end=app.indexOf('engine.on(window.Hls.Events.MANIFEST_PARSED',start);
 assert.ok(start>=0&&end>start,'run release transform before testing');
 const handler=app.slice(start,end);
 assert.match(handler,/deferHlsRetry\('originTimer',liveSessionRetryDelay\(attempt,0\)/);
 assert.match(handler,/if\(preview&&attempt>=2\)/);
 assert.doesNotMatch(handler,/setTimeout\(/);
 const a=app.indexOf('function liveRecoveryAllowed('),b=app.indexOf('\nfunction ',a+10);
 const c=app.indexOf('function hlsDelayedRetryDecision('),d=app.indexOf('\nfunction ',c+10);
 const decide=runInNewContext(app.slice(a,b)+app.slice(c,d)+';hlsDelayedRetryDecision');
 assert.equal(decide(true,true,false,false,false,false),'resume');
 for(let i=2;i<6;i++){
  const flags=[true,true,false,false,false,false];flags[i]=true;
  assert.equal(decide(...flags),'defer');
 }
 assert.equal(decide(false,true,false,false,false,false),'discard');
 assert.equal(decide(true,false,false,false,false,false),'discard');
});
