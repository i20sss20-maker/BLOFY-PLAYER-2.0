import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const app=readFileSync(new URL('../app.js',import.meta.url),'utf8');
test('live transport watchdogs do not move the playhead to catch up',()=>{
 assert.doesNotMatch(app,/liveLatencyCatchup\(|setLiveTimeshiftMode\(/);
 const start=app.indexOf('function playDirectMpegts(');
 const end=app.indexOf('function playFullVod(',start);
 assert.ok(start>=0&&end>start);
 const live=app.slice(start,end);
 assert.doesNotMatch(live,/video\.currentTime\s*=(?!=)/);
 assert.match(live,/liveBufferLatencyChasing:false/);
 assert.match(live,/liveMaxLatencyDurationCount:Infinity/);
});
test('expired HLS segments wait for real stalls and never seek',()=>{
 const a=app.indexOf('function liveExpiredSegmentRecovery('),b=app.indexOf('\nfunction ',a+10);
 const recover=runInNewContext(app.slice(a,b)+';liveExpiredSegmentRecovery');
 const video={currentTime:100,paused:false,seeking:false};
 const engine={liveSyncPosition:420,stopLoad(){throw Error('unexpected')},startLoad(){throw Error('unexpected')}};
 assert.equal(recover({ready:true,lastProgressAt:9000},engine,video,10000),'waiting');
 assert.equal(recover({ready:true,lastProgressAt:1000},engine,video,10000),'restart');
 assert.equal(video.currentTime,100);
 video.paused=true;
 assert.equal(recover({},engine,video,10000),'waiting');
 assert.equal(video.currentTime,100);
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
