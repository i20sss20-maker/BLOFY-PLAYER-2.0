import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const source=readFileSync(new URL('../media-worker.ts',import.meta.url),'utf8');
const begin=source.indexOf('async function hlsRequest(req,url){'),end=source.indexOf('\n/* Web VOD seek experiment',begin);
assert.ok(begin>=0&&end>begin);
function harness(served){
 const session={kind:'live',key:'viewer',dir:'/synthetic',finished:true,servedLiveManifest:served,hadPlayableLiveManifest:served,released:true};
 const map=new Map([['viewer',session]]),timers=[],stops=[];
 const ctx={SECRET:'f'.repeat(64),secureEquals:()=>true,hlsSessions:map,hlsKey:()=> 'viewer',
  liveShareAllowed:()=>false,cancelPendingSharedLiveViewer:()=>false,liveSourceIdentity:()=> 'source',liveSourceRetryMs:()=>0,
  touchHls(){},expiredLiveSegment:()=>false,awaitHlsFile:async()=>true,awaitPlayableLiveManifest:async()=> 'ready',
  existsSync:()=>true,staleLiveManifest:()=>false,join:(...p)=>p.join('/'),
  noteLiveSourceHealthy(){throw Error('ended source is not healthy')},
  startHls:async()=>{throw Error('must not reopen a source during drain')},
  readFileSync:()=>Buffer.from('#EXTM3U\nseg-000001.ts\n'),Response,console,
  streamMediaFile:async()=>new Response('synthetic segment',{status:200}),
  hlsError:(status,error,retry)=>({status,error,retry}),json:(status,value)=>({status,value}),
  stopHls(s,reason){s.stopped=true;map.delete(s.key);stops.push(reason)},
  setTimeout(fn,ms){const t={fn,ms,unref(){}};timers.push(t);return t}};
 const run=vm.runInNewContext(source.slice(begin,end)+';hlsRequest',ctx);
 const headers={get(n){return n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'f'.repeat(64)}};
 const get=filename=>run({method:'GET',headers},new URL('http://worker/hls/live/31/ts/0/'+filename));
 return {get,timers,stops,map};
}
test('already advertised segments remain readable briefly after live EOF; manifest is not falsely healthy',async()=>{
 const h=harness(true);
 const a=await h.get('index.m3u8');assert.equal(a.status,503);assert.equal(a.retry,5);
 assert.equal(h.timers.length,1);assert.equal(h.timers[0].ms,5000);
 assert.equal((await h.get('seg-000001.ts')).status,200);
 assert.equal((await h.get('index.m3u8')).status,503);
 assert.equal(h.timers.length,1,'polling cannot extend the drain');
 h.timers[0].fn();assert.deepEqual(h.stops,['live_source_finished']);
 assert.equal((await h.get('seg-000001.ts')).status,404);
});
test('never retain a session that failed before advertising media',async()=>{
 const h=harness(false);
 assert.equal((await h.get('index.m3u8')).status,503);
 assert.equal(h.timers.length,0);assert.deepEqual(h.stops,['live_source_finished']);
});
test('explicit STOP cancels drain and served manifests are tracked only after reading',()=>{
 assert.match(source,/if\(session\.finishedDrainTimer\)\{clearTimeout\(session\.finishedDrainTimer\)/);
 assert.match(source,/if\(!data\.length\)return hlsError\(503,'hls_file_empty'\);\s*if\(kind==='live'\)owner\.servedLiveManifest=true/);
});

test('retired live SID registry is bounded and expires without exposing credentials',()=>{
 const a=source.indexOf('const retiredLiveSids='),b=source.indexOf(' // Guarded pilot fan-out',a);
 const {retireLiveSid,liveSidRetired,retiredLiveSids}=new Function(source.slice(a,b)+';return {retireLiveSid,liveSidRetired,retiredLiveSids}')();
 retireLiveSid('old-hmac',100);
 assert.equal(liveSidRetired('old-hmac',179999),true);
 assert.equal(liveSidRetired('old-hmac',180100),false);
 for(let i=0;i<4100;i++)retireLiveSid('hmac-'+i,100);
 assert.equal(retiredLiveSids.size,4096);
 assert.equal(liveSidRetired('hmac-0',101),false);
 assert.equal(liveSidRetired('hmac-4099',101),true);
});
test('late manifest GET cannot reopen an explicitly stopped live SID',async()=>{
 const retired=new Set(),sessions=new Map(),opens=[];
 const ctx={SECRET:'f'.repeat(64),secureEquals:()=>true,hlsSessions:sessions,hlsKey:()=> 'viewer',
  retireLiveSid:key=>retired.add(key),liveSidRetired:key=>retired.has(key),
  cancelPendingSharedLiveViewer:()=>false,liveShareAllowed:()=>false,
  liveSourceIdentity:()=> 'source',liveSourceRetryMs:()=>0,
  startHls:async()=>{opens.push(1);return {error:'unexpected_start',status:500}},
  json:(status,value)=>({status,value}),hlsError:(status,error,retry)=>({status,error,retry})};
 const run=vm.runInNewContext(source.slice(begin,end)+';hlsRequest',ctx);
 const headers={get:n=>n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'f'.repeat(64)};
 const call=(method,file)=>run({method,headers},new URL('http://worker/hls/live/31/ts/0/sid-'+ 'a'.repeat(32)+'/'+file));
 assert.equal((await call('POST','stop')).status,200);
 assert.equal((await call('GET','index.m3u8')).status,503);
 assert.equal((await call('GET','seg-000001.ts')).status,404);
 assert.equal(opens.length,0);
});

test('live admission failure preserves 429/503 and bounded Retry-After while VOD remains unchanged',async()=>{
 const {classifyWebMediaAdmission:classify}=await import('../web-media-admission.mjs');
 assert.deepEqual(classify('live',503,'12'),{error:'live_source_unavailable',status:503,retryAfterSeconds:12});
 assert.equal(classify('live',429,'999').retryAfterSeconds,5);
 assert.equal(classify('live',401,'12').status,401);
 assert.equal(classify('movie',503,'12').status,502);
 assert.match(source,/start\.retryAfterSeconds\?\?\(start\.status===429\?5:0\)/);
});


test('full VOD exit ignores warnings only with successful exit and expected media',()=>{
 const a=source.indexOf('function fullVodExitReason('),b=source.indexOf('function fullVodChunk(',a);
 const reason=new Function(source.slice(a,b)+';return fullVodExitReason')();
 assert.equal(reason(0,'Non-monotonous DTS warning',null,true,true),null);
 assert.equal(reason(0,'',null,false,false),'vod_source_position_unavailable');
 assert.equal(reason(0,'',null,true,false),'vod_chunk_incomplete');
 assert.equal(reason(1,'Connection reset',null,true,false),'vod_source_connection_lost');
 assert.equal(reason(1,'HTTP 416',null,false,false),'vod_source_seek_unsupported');
 assert.equal(reason(1,'','vod_chunk_deadline_exceeded',true,true),'vod_chunk_deadline_exceeded');
 assert.equal(reason(1,'other',null,true,true),'vod_chunk_processing_failed');
});

test('retiring a live source explicitly cancels a pending locked probe exactly once',async()=>{
 const a=source.indexOf('async function selectSourcePreservingInput('),b=source.indexOf('function concatTsProbe(',a);
 const select=new Function(source.slice(a,b)+';return selectSourcePreservingInput')();
 const controller=new AbortController();let calls=0,finishRead;
 const body={getReader:()=>({read:()=>new Promise(resolve=>{finishRead=resolve}),cancel:async()=>{calls++;finishRead?.({done:true})}})};
 const pending=select(body,true,controller.signal);
 controller.abort();
 const result=await pending;
 await result.input.cancel();
 assert.equal(calls,1);
 assert.equal(result.copyVideo,false);
});
test('live abandoned sessions expire sooner without changing VOD idle policy',()=>{
 assert.match(source,/session\.fullVod\?25\*60\*1000:session\.kind==='live'\?60000:110000/);
 assert.match(source,/selectSourcePreservingInput\(sourceBody,!forceCompat&&kind==='live'&&ext==='ts',controller\.signal\)/);
});

test('source channel quota refusal is not an origin outage',async()=>{
 const {classifyWebMediaAdmission:classify}=await import('../web-media-admission.mjs');
 assert.deepEqual(classify('live',503,'2','fanout_source_channel_limit'),{status:503,error:'live_source_channel_limit',retryAfterSeconds:2});
 assert.equal(classify('live',503,'2','untrusted').error,'live_source_unavailable');
 assert.equal(classify('movie',503,'2','fanout_source_channel_limit').status,502);
 assert.match(source,/denial\.error==='live_source_channel_limit'\?'source_channel_limit':'upstream_'\+status/);
});

 test('rolling live history is bounded and defaults to the established window',()=>{
 const a=source.indexOf('function liveWindowSegments('),b=source.indexOf('const LIVE_WINDOW_SEGMENTS=',a);
 const limit=new Function(source.slice(a,b)+';return liveWindowSegments')();
 for(const value of [undefined,null,'',0,7,121,60.5,'invalid'])assert.equal(limit(value),8);
 assert.equal(limit('60'),60);assert.equal(limit(120),120);
 assert.match(source,/-hls_list_size',String\(LIVE_WINDOW_SEGMENTS\),'-hls_delete_threshold','24'/);
 });


test('web worker allows a configured third job but never an unbounded limit',()=>{
 const begin=source.indexOf('function mediaJobLimit('),end=source.indexOf('const AUTO_MEDIA_JOBS=',begin);
 assert.ok(begin>=0&&end>begin);
 const limit=vm.runInNewContext(source.slice(begin,end)+';mediaJobLimit');
 assert.equal(limit(undefined),2);assert.equal(limit('2'),2);assert.equal(limit('3'),3);
 for(const invalid of ['0','1','4','150','NaN','2.5'])assert.equal(limit(invalid),2);
});


test('auto capacity grows only with measured headroom and retreats without killing active jobs',()=>{
 const begin=source.indexOf('function resourceJobLimit('),end=source.indexOf('function containerResources(',begin);
 assert.ok(begin>=0&&end>begin);
 const limit=vm.runInNewContext(source.slice(begin,end)+';resourceJobLimit');
 const gb=24*1024**3;
 assert.equal(limit(3,3,.2,.3,24,gb),4);
 assert.equal(limit(4,1,.2,.3,24,gb),4);
 assert.equal(limit(4,4,.6,.3,24,gb),4);
 assert.equal(limit(6,6,.85,.3,24,gb),5);
 assert.equal(limit(6,6,.2,.85,24,gb),5);
 assert.equal(limit(5,5,.2,.2,NaN,gb),3);
 assert.equal(limit(3,3,.2,.3,6,gb),3);
 assert.equal(limit(12,12,.1,.1,24,gb),12);
});


test('a delayed manifest after STOP cannot serve a retired viewer or stop another alias',async()=>{
 const producer={kind:'live',key:'producer',dir:'/synthetic',stopped:false,hadPlayableLiveManifest:true};
 const session={kind:'live',key:'viewer',dir:'/synthetic',sharedProducer:producer,stopped:false};
 const map=new Map([['viewer',session],['producer',producer]]);
 const retired=new Set();let ready,reads=0,stops=0;
 const ctx={SECRET:'f'.repeat(64),secureEquals:()=>true,hlsSessions:map,hlsKey:()=> 'viewer',
  retireLiveSid:key=>retired.add(key),liveSidRetired:key=>retired.has(key),
  touchHls(){},expiredLiveSegment:()=>false,
  awaitHlsFile:()=>new Promise(resolve=>{ready=resolve}),
  awaitPlayableLiveManifest:async()=>{throw Error('retired viewer must not probe producer')},
  stopHls(s){stops++;s.stopped=true;map.delete(s.key)},
  readFileSync(){reads++;return Buffer.from('#EXTM3U')},
  hlsError:(status,error,retry)=>({status,error,retry}),json:(status,value)=>({status,value})};
 const run=vm.runInNewContext(source.slice(begin,end)+';hlsRequest',ctx);
 const headers={get:n=>n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'f'.repeat(64)};
 const call=(method,file)=>run({method,headers},new URL('http://worker/hls/live/31/ts/0/sid-'+ 'a'.repeat(32)+'/'+file));
 const pending=call('GET','index.m3u8');
 assert.equal(typeof ready,'function');
 assert.equal((await call('POST','stop')).status,200);
 ready(true);
 const response=await pending;
 assert.equal(response.status,503);
 assert.equal(response.error,'hls_session_closed');
 assert.equal(stops,1);
 assert.equal(reads,0);
 assert.equal(producer.stopped,false);
 assert.equal(map.get('producer'),producer);
});


test('cancelled native HLS request returns promptly without stopping shared producer',async()=>{
 const producer={kind:'live',key:'producer',dir:'/synthetic',stopped:false,hadPlayableLiveManifest:true};
 const viewer={kind:'live',key:'viewer',dir:'/synthetic',sharedProducer:producer,stopped:false};
 const sessions=new Map([['viewer',viewer],['producer',producer]]);
 const signal={aborted:false};let reads=0,stops=0,opens=0;
 const ctx={SECRET:'f'.repeat(64),secureEquals:()=>true,hlsSessions:sessions,hlsKey:()=> 'viewer',
  liveSidRetired:()=>false,touchHls(){},expiredLiveSegment:()=>false,
  awaitHlsFile:async(owner,name,ms,abort)=>{assert.equal(owner,producer);assert.equal(abort,signal);abort.aborted=true;return false},
  awaitPlayableLiveManifest:async()=>{throw Error('cancelled request cannot probe')},
  stopHls(){stops++},startHls(){opens++},readFileSync(){reads++},
  hlsError:(status,error,retry)=>({status,error,retry}),json:(status,value)=>({status,value})};
 const run=vm.runInNewContext(source.slice(begin,end)+';hlsRequest',ctx);
 const headers={get:n=>n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'f'.repeat(64)};
 const url={pathname:'/hls/live/31/ts/0/sid-'+ 'a'.repeat(32)+'/index.m3u8'};
 const result=await run({method:'GET',headers,signal},url);
 assert.equal(result.status,410);assert.equal(result.error,'hls_request_cancelled');
 assert.equal(reads,0);assert.equal(stops,0);assert.equal(opens,0);
 assert.equal(sessions.get('producer'),producer);assert.equal(producer.stopped,false);
 const prior=await run({method:'GET',headers,signal},url);
 assert.equal(prior.status,410);assert.equal(opens,0);
});
test('file wait honors cancellation before reading and after one poll',async()=>{
 const a=source.indexOf('async function awaitHlsFile('),b=source.indexOf('function hlsError(',a);
 assert.ok(a>=0&&b>a);
 let reads=0,polls=0,exists=false;const signal={aborted:true};
 const wait=vm.runInNewContext(source.slice(a,b)+';awaitHlsFile',{
  existsSync(){reads++;return exists},join:(...parts)=>parts.join('/'),
  nap:async()=>{polls++;signal.aborted=true}
 });
 const session={dir:'/synthetic',stopped:false,finished:false};
 assert.equal(await wait(session,'seg-000001.ts',1000,signal),false);
 assert.equal(reads,0);
 signal.aborted=false;
 assert.equal(await wait(session,'seg-000001.ts',1000,signal),false);
 assert.equal(polls,1);assert.equal(reads,1);
 signal.aborted=false;exists=true;
 assert.equal(await wait(session,'seg-000001.ts',1000,signal),true);
});


/* Synthetic subtitle feasibility: never use an upstream/customer stream.
 * A missing optional subtitle map is NOT safe as an independent VTT output;
 * discovery and timeline validation are required before enabling production. */
test('single FFmpeg input can emit HLS and embedded Arabic WebVTT; absent tracks fail closed',async()=>{
 const {mkdtempSync,writeFileSync,readFileSync,rmSync,existsSync}=await import('node:fs');
 const {tmpdir}=await import('node:os');
 const {join}=await import('node:path');
 const {spawnSync}=await import('node:child_process');
 const dir=mkdtempSync(join(tmpdir(),'blofy-subtitle-'));
 function ff(args){return spawnSync('ffmpeg',['-hide_banner','-loglevel','error','-y',...args],{cwd:dir,encoding:'utf8',timeout:30000})}
 function ok(args){const r=ff(args);assert.equal(r.status,0,r.stderr||String(r.error||''))}
 try{
  writeFileSync(join(dir,'ar.srt'),'1\n00:00:00,500 --> 00:00:02,500\nترجمة عربية تجريبية\n\n2\n00:00:03,000 --> 00:00:05,000\nاختبار التزامن\n');
  ok(['-f','lavfi','-i','testsrc2=size=320x180:rate=25','-f','lavfi','-i','sine=frequency=440:sample_rate=48000','-i','ar.srt','-map','0:v','-map','1:a','-map','2:s','-metadata:s:s:0','language=ara','-c:v','libx264','-preset','ultrafast','-c:a','aac','-c:s','srt','-t','6','sample.mkv']);
  const video=['-map','0:v:0','-map','0:a:0','-c:v','libx264','-preset','ultrafast','-g','25','-c:a','aac','-f','hls','-hls_time','1','-hls_list_size','0'];
  ok(['-i','sample.mkv',...video,'index.m3u8','-map','0:s:0','-c:s','webvtt','-f','webvtt','ar.vtt']);
  const vtt=readFileSync(join(dir,'ar.vtt'),'utf8'),manifest=readFileSync(join(dir,'index.m3u8'),'utf8');
  assert.match(vtt,/^WEBVTT/);assert.match(vtt,/ترجمة عربية تجريبية/);
  assert.match(vtt,/اختبار التزامن/);assert.match(manifest,/#EXTINF:/);
  assert.ok(existsSync(join(dir,'index0.ts')));
  ok(['-i','sample.mkv','-map','0:v','-map','0:a','-c','copy','no-subs.mkv']);
  const missing=ff(['-i','no-subs.mkv',...video,'no-subs.m3u8','-map','0:s:0?','-c:s','webvtt','-f','webvtt','absent.vtt']);
  assert.notEqual(missing.status,0,'optional map is not a safe absent-track fallback for a separate output');
  ok(['-i','no-subs.mkv',...video,'safe.m3u8']);
  assert.match(readFileSync(join(dir,'safe.m3u8'),'utf8'),/#EXTINF:/);
 }finally{rmSync(dir,{recursive:true,force:true})}
});


test('VOD input metadata distinguishes audio, text and image subtitles without retaining private input',()=>{
 const a=source.indexOf('function vodTrackDiscovery('),b=source.indexOf('async function startVod(',a);
 const discover=vm.runInNewContext(source.slice(a,b)+';vodTrackDiscovery')();
 discover.push("Input #0, matroska, from 'private-url':\n Stream #0:0: Video: h264\n Stream #0:1(ara): Audio: aac\n Stream #0:2(eng): Audio: aac\n Stream #0:3(ara): Sub");
 discover.push("title: subrip\n Stream #0:4(eng): Subtitle: hdmv_pgs_subtitle\nStream mapping:\n Stream #0:5: Subtitle: webvtt\n");
 const result=discover.result();
 assert.equal(result.complete,true);
 assert.equal(result.tracks.length,4);
 assert.equal(result.tracks[0].language,'ara');
 assert.equal(result.tracks[1].ordinal,1);
 assert.equal(result.tracks[2].text,true);
 assert.equal(result.tracks[3].text,false);
 assert.equal(JSON.stringify(result).includes('private-url'),false);
});
test('VOD track metadata is read-only, authenticated and never allocates a new full-VOD job',async()=>{
 const a=source.indexOf('async function fullVodRequest('),b=source.indexOf('function fullVodSeekSelfTest(',a);
 const map=new Map();
 const run=vm.runInNewContext(source.slice(a,b)+';fullVodRequest',{
  SECRET:'secret',secureEquals:(a,b)=>a===b,hlsSessions:map,vodKey:()=> 'test',
  vodTrackSummary:()=>({complete:true,tracks:[{language:'ara'}]}),
  json:(status,value)=>({status,value}),
  mkdirSync(){throw Error('metadata cannot create directories')},
  fullVodChunk(){throw Error('metadata cannot allocate conversion')}
 });
 const url=new URL('http://worker/vodfull/movie/31/mkv/0/120/meta');
 const headers={get:n=>n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'secret'};
 assert.equal((await run({method:'GET',headers},url)).status,404);
 map.set('test',{stopped:false});
 const result=await run({method:'GET',headers},url);
 assert.equal(result.status,200);assert.equal(result.value.tracks[0].language,'ara');
 assert.equal((await run({method:'GET',headers:{get:()=>''}},url)).status,403);
 assert.equal((await run({method:'POST',headers},url)).status,405);
 assert.equal(map.size,1);
});


test('one input tee preserves HLS if subtitle sidecar fails, and copyts preserves absolute cue positions',async()=>{
 const {mkdtempSync,writeFileSync,readFileSync,rmSync,mkdirSync}=await import('node:fs');
 const {tmpdir}=await import('node:os');
 const {join}=await import('node:path');
 const {spawnSync}=await import('node:child_process');
 const dir=mkdtempSync(join(tmpdir(),'blofy-tee-'));
 function ff(args){const r=spawnSync('ffmpeg',['-hide_banner','-loglevel','error','-y',...args],{cwd:dir,encoding:'utf8',timeout:30000});assert.equal(r.status,0,r.stderr||String(r.error||''))}
 function tee(input,folder,sidecar,seek){
  mkdirSync(join(dir,folder));
  ff([...(seek?['-ss','5']:[]),'-i',input,...(seek?['-t','6']:[]),'-map','0:v:0','-map','0:a:0?','-map','0:s?','-c:v','libx264','-preset','ultrafast','-g','25','-c:a','aac','-c:s','copy',...(seek?['-output_ts_offset','5']:[]),'-f','tee','[f=hls:hls_time=1:hls_list_size=0:hls_segment_filename='+folder+'/seg-%06d.ts:select=v,a]'+folder+'/index.m3u8|[f=matroska:onfail=ignore:select=a,s]'+sidecar]);
  assert.match(readFileSync(join(dir,folder,'index.m3u8'),'utf8'),/#EXT-X-ENDLIST/);
 }
 try{
  writeFileSync(join(dir,'ar.srt'),'1\n00:00:01,000 --> 00:00:03,000\nترجمة عربية\n\n2\n00:00:06,000 --> 00:00:09,000\nالجملة الثانية\n');
  writeFileSync(join(dir,'en.srt'),'1\n00:00:01,000 --> 00:00:03,000\nEnglish first\n\n2\n00:00:06,000 --> 00:00:09,000\nEnglish second\n');
  ff(['-f','lavfi','-i','testsrc2=s=320x180:r=25:d=12','-f','lavfi','-i','sine=frequency=440:duration=12','-i','ar.srt','-i','en.srt','-map','0:v','-map','1:a','-map','2:s','-map','3:s','-c:v','libx264','-preset','ultrafast','-c:a','aac','-c:s','srt','-metadata:s:s:0','language=ara','-metadata:s:s:1','language=eng','sample.mkv']);
  tee('sample.mkv','normal','normal/tracks.mks',false);
  ff(['-copyts','-i','normal/tracks.mks','-map','0:s:0','-c:s','webvtt','normal/ar.vtt']);
  ff(['-copyts','-i','normal/tracks.mks','-map','0:s:1','-c:s','webvtt','normal/en.vtt']);
  assert.match(readFileSync(join(dir,'normal/ar.vtt'),'utf8'),/ترجمة عربية/);
  assert.match(readFileSync(join(dir,'normal/en.vtt'),'utf8'),/English second/);
  ff(['-i','sample.mkv','-map','0:v','-map','0:a','-c','copy','no-subs.mkv']);
  tee('no-subs.mkv','nosubs','nosubs/tracks.mks',false);
  tee('sample.mkv','failure','missing-dir/tracks.mks',false);
  tee('sample.mkv','seek','seek/tracks.mks',true);
  ff(['-copyts','-i','seek/tracks.mks','-map','0:s:0','-c:s','webvtt','seek/ar.vtt']);
  const cues=readFileSync(join(dir,'seek/ar.vtt'),'utf8');
  assert.match(cues,/00:06\.\d{3} --> 00:09\.\d{3}\nالجملة الثانية/);
 }finally{rmSync(dir,{recursive:true,force:true})}
});


test('subtitle sidecar command is opt-in, bounded to MKV and uses a single input',()=>{
 const a=source.indexOf('function fullVodSubtitleArgs('),b=source.indexOf('function fullVodChunk(',a);
 const run=vm.runInNewContext(source.slice(a,b)+';fullVodSubtitleArgs',{join:(...parts)=>parts.join('/')});
 const args=['-i','local','-map','0:v:0','-map','0:a:0?','-c:a','aac','-output_ts_offset','24','-f','hls','test'];
 assert.equal(run(args,'/tmp/test',6,'mkv',false),args);
 assert.equal(run(args,'/tmp/test',6,'mp4',true),args);
 assert.equal(run(args,'/tmp/bad|path',6,'mkv',true),args);
 assert.equal(run(args,'/tmp/test',-1,'mkv',true),args);
 const out=run(args,'/tmp/test',6,'mkv',true);
 assert.equal(out.filter(x=>x==='-i').length,1);
 assert.ok(out.includes('0:s?'));assert.ok(out.includes('copy'));
 assert.match(out.at(-1),/start_number=6/);assert.match(out.at(-1),/onfail=ignore/);
 assert.match(out.at(-1),/tracks-6\.mks$/);
 assert.equal(args.length,13);
});


test('absolute WebVTT cues are clipped to their chunk and unsafe markup is removed',()=>{
 const a=source.indexOf('function vodCueSeconds('),b=source.indexOf('let subtitleReadBusy',a);
 const run=vm.runInNewContext(source.slice(a,b)+';clipVodCues');
 const vtt='WEBVTT\n\n00:01.023 --> 00:03.023\nold\n\n00:23.023 --> 00:27.023\ncross\n\n00:28.023 --> 00:30.023\n<b>inside</b>\n\n00:47.023 --> 00:49.023\nend';
 const cues=run(vtt,24,48);
 assert.equal(cues.length,3);assert.equal(cues[0].start,24);assert.equal(cues[0].end,27.023);
 assert.equal(cues[1].text,'inside');assert.equal(cues[2].end,48);
 assert.equal(run(vtt,50,54).length,0);
 assert.equal(run('x'.repeat(262145),24,48).length,0);
});
test('subtitle chunk access is authenticated, bounded, and never allocates a source',async()=>{
 const a=source.indexOf('async function fullVodRequest('),b=source.indexOf('function fullVodSeekSelfTest(',a);
 const map=new Map(),calls=[];
 const run=vm.runInNewContext(source.slice(a,b)+';fullVodRequest',{
  SECRET:'secret',secureEquals:(a,b)=>a===b,hlsSessions:map,vodKey:()=> 'test',
  FULL_CHUNK_SEGMENTS:6,FULL_SEGMENT_SECONDS:4,
  json:(status,value)=>({status,value}),
  readFullVodCues:(session,first,ordinal)=>{calls.push({first,ordinal});return {status:session?200:404}},
  mkdirSync(){throw Error('subtitle read cannot allocate a source')}
 });
 const headers={get:n=>n==='authorization'?'Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43):'secret'};
 const url=file=>new URL('http://worker/vodfull/movie/31/mkv/0/120/'+file);
 const req={method:'GET',headers};
 assert.equal((await run(req,url('subs-6-0.json'))).status,404);
 assert.equal(map.size,0);
 for(const invalid of ['subs-7-0.json','subs-30-0.json','subs-6-32.json'])assert.equal((await run(req,url(invalid))).status,400);
 assert.equal((await run({...req,method:'POST'},url('subs-6-0.json'))).status,405);
 assert.equal((await run({...req,headers:{get:()=>''}},url('subs-6-0.json'))).status,403);
 map.set('test',{stopped:false});
 assert.equal((await run(req,url('subs-6-1.json'))).status,200);
 assert.equal(calls.length,2);assert.equal(calls[1].ordinal,1);assert.equal(map.size,1)
});


test('real worker HTTP: synthetic seek, embedded Arabic and English cues, isolated session and STOP',{timeout:90000},async()=>{
 const {mkdtempSync,writeFileSync,readFileSync,rmSync,copyFileSync,mkdirSync}=await import('node:fs');
 const {tmpdir}=await import('node:os');
 const {join}=await import('node:path');
 const {spawnSync}=await import('node:child_process');
 const dir=mkdtempSync(join(tmpdir(),'blofy-worker-http-'));
 const secret='f'.repeat(64),bearer='Bearer v1.00000000-0000-0000-0000-000000000000.'+'A'.repeat(43);
 const headers={'X-Compat-Secret':secret,'Authorization':bearer,'X-Blofy-Smart-Subtitles':'1'};
 let origin,worker,originReads=0;
 const wait=ms=>new Promise(resolve=>setTimeout(resolve,ms));
 function ff(args){const r=spawnSync('ffmpeg',['-hide_banner','-loglevel','error','-y',...args],{cwd:dir,encoding:'utf8',timeout:30000});assert.equal(r.status,0,r.stderr||String(r.error||''))}
 try{
  writeFileSync(join(dir,'ar.srt'),'1\n00:00:01,000 --> 00:00:03,000\nقديم\n\n2\n00:00:25,000 --> 00:00:28,000\nترجمة عربية بعد القفز\n');
  writeFileSync(join(dir,'en.srt'),'1\n00:00:25,000 --> 00:00:28,000\nEnglish after seek\n');
  ff(['-f','lavfi','-i','testsrc2=s=160x90:r=25','-f','lavfi','-i','sine=frequency=440:sample_rate=48000','-i','ar.srt','-i','en.srt','-map','0:v','-map','1:a','-map','2:s','-map','3:s','-c:v','libx264','-preset','ultrafast','-g','100','-c:a','aac','-c:s','srt','-metadata:s:s:0','language=ara','-metadata:s:s:1','language=eng','-t','122','sample.mkv']);
  const bytes=readFileSync(join(dir,'sample.mkv'));
  origin=Bun.serve({hostname:'127.0.0.1',port:0,fetch(req){
   if(new URL(req.url).pathname!=='/movie/31.mkv'||req.headers.get('authorization')!==bearer)return new Response(null,{status:403});
   originReads++;
   const range=req.headers.get('range'),h={'Content-Type':'video/x-matroska','Accept-Ranges':'bytes'};
   if(range){
    const m=/^bytes=(\d+)-(\d*)$/.exec(range);if(!m)return new Response(null,{status:416});
    const start=Number(m[1]),end=m[2]?Math.min(Number(m[2]),bytes.length-1):bytes.length-1;
    if(start>end||start>=bytes.length)return new Response(null,{status:416});
    return new Response(req.method==='HEAD'?null:bytes.subarray(start,end+1),{status:206,headers:{...h,'Content-Range':'bytes '+start+'-'+end+'/'+bytes.length,'Content-Length':String(end-start+1)}})
   }
   return new Response(req.method==='HEAD'?null:bytes,{headers:{...h,'Content-Length':String(bytes.length)}})
  }});
  // Replace the fixed upstream only in a throwaway test copy; production stays unchanged.
  const anchor="const BASE='https://blofyplayer.com/api/v1/stream/media/';";
  assert.equal(source.split(anchor).length,2);
  writeFileSync(join(dir,'worker.ts'),source.replace(anchor,"const BASE='http://127.0.0.1:"+origin.port+"/';"));
  for(const name of ['live-source-continuity.mjs','stream-media-file.mjs','web-media-admission.mjs'])copyFileSync(new URL('../'+name,import.meta.url),join(dir,name));
  const probe=Bun.serve({hostname:'127.0.0.1',port:0,fetch(){return new Response('reserved')}});
  const port=probe.port;probe.stop(true);
  mkdirSync(join(dir,'runtime'));
  worker=Bun.spawn([process.execPath,'run',join(dir,'worker.ts')],{cwd:dir,env:{PATH:process.env.PATH||'/usr/bin:/bin',TMPDIR:join(dir,'runtime'),PORT:String(port),VIDAA_COMPAT_KEY:secret,BLOFY_QA_VOD_SUBTITLE_TEE:'1',VIDAA_VOD_VIDEO_PROFILE:'480'},stdout:'ignore',stderr:'ignore'});
  const base='http://127.0.0.1:'+port+'/vodfull/movie/31/mkv/0/122/',sid='a'.repeat(32),other='b'.repeat(32);
  function get(file,session=sid,auth=headers){return fetch(base+file+(file.includes('?')?'&':'?')+'sid='+session,{headers:auth,signal:AbortSignal.timeout(35000)})}
  let ready=false;
  for(let i=0;i<50;i++){try{const r=await get('meta');if(r.status===404){ready=true;break}}catch{}await wait(100)}
  assert.ok(ready,'worker did not start');
  assert.equal((await get('subs-6-0.json')).status,404);assert.equal(originReads,0);
  const manifest=await get('index.m3u8?at=24');assert.equal(manifest.status,200);assert.match(await manifest.text(),/seg-000006\.ts/);
  const seg=await get('seg-000006.ts');assert.equal(seg.status,200);assert.ok((await seg.arrayBuffer()).byteLength>188);
  let ar=null;
  for(let i=0;i<60;i++){const r=await get('subs-6-0.json');if(r.status===200){ar=await r.json();break}assert.ok([404,429].includes(r.status),'unexpected cue status '+r.status);await wait(250)}
  assert.ok(ar,'Arabic cues did not arrive');
  const count=originReads;
  const meta=await (await get('meta')).json();
  assert.ok(meta.tracks.some(t=>t.kind==='subtitle'&&t.language==='ara'));
  assert.ok(meta.tracks.some(t=>t.kind==='subtitle'&&t.language==='eng'));
  assert.ok(ar.cues.some(c=>c.text.includes('ترجمة عربية بعد القفز')&&c.start>=24&&c.start<26&&c.end>27&&c.end<29));
  assert.ok(ar.cues.every(c=>!c.text.includes('قديم')));
  const en=await get('subs-6-1.json');assert.equal(en.status,200);assert.ok((await en.json()).cues.some(c=>c.text.includes('English after seek')));
  assert.equal((await get('subs-6-0.json',other)).status,404);
  assert.equal((await get('subs-6-0.json',sid,{'X-Compat-Secret':secret})).status,401);
  assert.equal(originReads,count,'local subtitle reads reopened upstream');
  const stop=await fetch(base+'stop?sid='+sid,{method:'POST',headers});assert.equal(stop.status,200);
  assert.equal((await get('subs-6-0.json')).status,404);
 }finally{
  if(worker){try{worker.kill(9)}catch{};try{await worker.exited}catch{}}
  origin?.stop(true);rmSync(dir,{recursive:true,force:true});
 }
});

test('subtitle transcoding requires both opt-in configuration and the private Smart TV marker',()=>{
 const a=source.indexOf('function smartVodSubtitleSessionEnabled('),b=source.indexOf('function fullVodSubtitleArgs(',a);
 const run=vm.runInNewContext(source.slice(a,b)+';smartVodSubtitleSessionEnabled');
 assert.equal(run('1','1','mkv'),true);
 for(const args of [['0','1','mkv'],['1',null,'mkv'],['1','1','mp4'],[undefined,'1','mkv'],['1','true','mkv']])assert.equal(run(...args),false);
});


test('web gateway exposes original subtitle cues only with QA enabled and an authenticated isolated MKV session',async()=>{
 const gateway=readFileSync(new URL('../server.ts',import.meta.url),'utf8');
 const start=gateway.indexOf("if(p.startsWith('/api/vodfull/')"),end=gateway.indexOf("if(p.startsWith('/api/vod/')",start);
 assert.ok(start>=0&&end>start);
 const calls=[],env={VIDAA_COMPAT_KEY:'f'.repeat(64)};
 const run=vm.runInNewContext('(async function(p,u,method,h,req){'+gateway.slice(start,end)+'})',{
  Bun:{env},Number,URLSearchParams,Response,
  noCache:h=>h,json:(status,value)=>({status,value}),verifiedWorkerRetryHeaders:()=>({}),
  fetch:async(url,options)=>{calls.push({url,options});return new Response('{"ok":true}',{status:200})}
 });
 const sid='a'.repeat(32),auth={Authorization:'Bearer synthetic'},signal=new AbortController().signal;
 const request=(file,query='sid='+sid,headers=auth,ext='mkv',method='GET')=>{
  const u=new URL('https://qa.invalid/api/vodfull/movie/31/'+ext+'/0/120/'+file+'?'+query);
  return run(u.pathname,u,method,headers,{signal,headers:new Headers({'X-Blofy-Smart-Subtitles':'1'})})
 };
 assert.equal((await request('meta')).status,404);
 assert.equal((await request('subs-6-0.json')).status,404);
 assert.equal(calls.length,0);
 assert.equal((await request('index.m3u8')).status,200);
 assert.equal(calls[0].options.headers['X-Blofy-Smart-Subtitles'],undefined);
 env.BLOFY_QA_VOD_SUBTITLE_TEE='1';
 assert.equal((await request('meta','',auth)).status,404);
 assert.equal((await request('meta','sid='+sid,null)).status,401);
 assert.equal((await request('meta','sid='+sid,auth,'mp4')).status,404);
 assert.equal((await request('meta','sid='+sid,auth,'mkv','POST')).status,405);
 const result=await request('subs-6-1.json');
 assert.equal(result.status,200);assert.match(result.headers.get('content-type'),/application\/json/);
 assert.equal(calls.length,2);assert.equal(calls[1].options.headers['X-Blofy-Smart-Subtitles'],'1');
 assert.equal(calls[1].options.headers.Authorization,auth.Authorization);
 assert.equal(calls[1].options.signal,signal);assert.ok(calls[1].url.endsWith('/subs-6-1.json?sid='+sid));
});
