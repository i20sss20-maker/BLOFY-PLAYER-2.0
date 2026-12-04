import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';

const app = readFileSync(new URL('../app.js',import.meta.url),'utf8');
const start = app.indexOf('var pendingMediaStops=0;');
const end = app.indexOf('function setStatus(',start);
assert.ok(start >= 0 && end > start, 'media-stop accounting helper exists');
const helper = app.slice(start,end);

function setup() {
 const requests = [];
 class FakeXHR {
  constructor(){this.readyState=0;this.status=0;requests.push(this)}
  open(method,url){this.method=method;this.url=url}
  setRequestHeader(){}
  send(){}
  resolve(status){this.status=status;this.readyState=4;this.onreadystatechange()}
 }
 // Read the actual closure rather than a VM global snapshot (Bun and Node
 // differ in how global var updates are reflected on the sandbox object).
 const state={accountEpoch:1};
 const context=new Function('XMLHttpRequest','S',helper+';return {api,S,get pendingMediaStops(){return pendingMediaStops}}')(FakeXHR,state);
 return {context,requests};
}

test('media STOP remains tracked until server acknowledgement, even on failure',()=>{
 const {context,requests}=setup();
 context.api('POST','/api/hls/live/31/ts/0/stop',{},()=>{});
 assert.equal(context.pendingMediaStops,1);
 requests[0].resolve(502);
 assert.equal(context.pendingMediaStops,0);
});

test('late STOP response after account switch drains without invoking stale callback',()=>{
 const {context,requests}=setup();
 let calls=0;
 context.api('POST','/api/hls/live/31/ts/0/stop',{},()=>calls++);
 assert.equal(context.pendingMediaStops,1);
 context.S.accountEpoch++;
 requests[0].resolve(200);
 assert.equal(context.pendingMediaStops,0);
 assert.equal(calls,0);
});

test('non-media API calls do not block logout and failed STOP connection drains',()=>{
 const {context,requests}=setup();
 context.api('POST','/api/logout',{},()=>{});
 assert.equal(context.pendingMediaStops,0);
 context.api('POST','/api/vod/movie/31/mp4/0/120/stop',{},()=>{});
 assert.equal(context.pendingMediaStops,1);
 requests[1].onerror();
 assert.equal(context.pendingMediaStops,0);
});

test('logout closes active player before invalidating the cookie with bounded wait',()=>{
 const begin=app.indexOf("document.getElementById('logout').onclick=function()");
 const end=app.indexOf('\n}\nfunction fmt(',begin);
 assert.ok(begin>0 && end>begin);
 const logout=app.slice(begin,end);
 assert.ok(logout.indexOf('cleanupPlayer();')>=0);
 assert.ok(logout.indexOf("api('POST','/api/logout'")>logout.indexOf('cleanupPlayer();'));
 assert.match(logout,/pendingMediaStops>0&&Date\.now\(\)<deadline/);
 assert.match(logout,/Date\.now\(\)\+3500/);
});

test('aborted media STOP releases accounting exactly once, even if a late event arrives',()=>{
 const {context,requests}=setup();let calls=0;
 context.api('POST','/api/hls/live/31/ts/0/stop',{},()=>calls++);
 assert.equal(context.pendingMediaStops,1);
 requests[0].onabort();
 assert.equal(context.pendingMediaStops,0);
 requests[0].resolve(200);
 assert.equal(context.pendingMediaStops,0);
 assert.equal(calls,1);
});

test('page exit releases only its own live SID, never hidden/bfcache, VOD or legacy shared sessions',()=>{
 const start=app.indexOf('function releaseLiveOnPageExit('),end=app.indexOf("window.addEventListener('pagehide',function(event)",start);
 const helper=app.slice(start,end);
 const S={play:{kind:'live',hlsKey:'live/31/ts/0/sid-abcd123'}};
 let stopped=0;const requests=[];
 const release=new Function('S','navigator','stopPlayback','fetch','api',helper+';return releaseLiveOnPageExit')(S,
  {sendBeacon:url=>{requests.push(url);return true}},
  sendStop=>{assert.equal(sendStop,false);stopped++;S.play=null},undefined,()=>{throw Error('unexpected fallback')});
 assert.equal(release({persisted:true}),false);
 assert.equal(stopped,0);
 assert.equal(release({persisted:false}),true);
 assert.deepEqual(requests,['/api/hls/live/31/ts/0/sid-abcd123/stop']);
 assert.equal(release({persisted:false}),false);
 for(const record of [{kind:'movie',hlsKey:'movie/31/mp4/0/sid-abc'},{kind:'live',hlsKey:'live/31/ts/0'}]){
  S.play=record;assert.equal(release({persisted:false}),false);
 }
 assert.equal(stopped,1);
});

test('only full catalog requests get extended timeout; STOP stays at 6500ms',()=>{
 const {context,requests}=setup();
 context.api('GET','/api/page',null,()=>{},100000);
 context.api('GET','/api/session',null,()=>{});
 context.api('GET','/api/session',null,()=>{},999999);
 context.api('POST','/api/hls/live/31/ts/0/stop',{},()=>{},100000);
 assert.deepEqual(requests.map(x=>x.timeout),[100000,40000,40000,6500]);
 assert.equal(context.pendingMediaStops,1);
 requests[3].onabort();assert.equal(context.pendingMediaStops,0);
});
