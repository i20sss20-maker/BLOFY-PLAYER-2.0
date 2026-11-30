import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';

const app=readFileSync(new URL('../app.js',import.meta.url),'utf8');
const first=app.indexOf('function livePlaybackProgress(');
const end=app.indexOf('\nfunction liveExpiredSegmentRecovery(',first);
assert.ok(first>=0&&end>first);
const monitor=vm.runInNewContext(app.slice(first,end)+';livePlaybackProgress',{Date,Number,Math});

test('audio-only clock cannot mask frozen or missing live video even at readyState 4',()=>{
 const record={started:1000,lastProgressAt:1000,lastMediaTime:10,lastVideoFrames:null};
 const video={readyState:4,currentTime:12,videoWidth:0,videoHeight:0,
  getVideoPlaybackQuality:()=>({totalVideoFrames:0})};
 let status=monitor(record,video,4000);
 assert.equal(status.advanced,false,'audio-only currentTime must not count as picture');
 assert.equal(status.idleMs,3000);
 video.currentTime=30;
 status=monitor(record,video,18000);
 assert.equal(status.advanced,false,'audio still moving after 18 seconds is not valid video');
 assert.equal(status.idleMs,17000,'HLS watchdog can recover black screen in 16s');
 video.readyState=4;video.currentTime=35;
 status=monitor(record,video,28000);
 assert.equal(status.advanced,false);
 assert.ok(status.idleMs>=16000);
});

test('healthy picture dimensions and advancing media clock remain playable on old TVs without frame counters',()=>{
 const record={started:1000,lastProgressAt:1000,lastMediaTime:10,lastVideoFrames:null};
 const video={currentTime:11,videoWidth:1280,videoHeight:720,
  getVideoPlaybackQuality:()=>({totalVideoFrames:0})};
 const check=monitor(record,video,2000);
 assert.equal(check.advanced,true,'real picture dimensions permit legacy TV time fallback');
 assert.equal(record.lastProgressAt,2000);
 video.currentTime=12;
 video.videoHeight=0;
 assert.equal(monitor(record,video,3000).advanced,false,'disappearing video size freezes progress even if audio continues');
 video.videoHeight=720;
 video.currentTime=13;
 assert.equal(monitor(record,video,4000).advanced,true,'returning picture can recover naturally');
});

test('a presented frame callback is actual visual evidence even when TV firmware exposes no dimensions',()=>{
 const record={started:1000,lastProgressAt:1000,lastMediaTime:10,
  framePresentationObserved:true,lastPresentedFrameAt:2500,lastSampledPresentationAt:0};
 const video={currentTime:11,videoWidth:0,videoHeight:0,
  getVideoPlaybackQuality:()=>({totalVideoFrames:0})};
 assert.equal(monitor(record,video,2600).advanced,true);
 video.currentTime=19;
 assert.equal(monitor(record,video,12000).advanced,false,
  'audio must not hide stalled frame callbacks');
 record.lastPresentedFrameAt=12001;
 assert.equal(monitor(record,video,12100).advanced,true);
});

test('live player reports audio-without-picture separately and recovers within a bounded watchdog window',()=>{
 const begin=app.indexOf('function playHls('),end=app.indexOf('function playFullVod(',begin);
 const hls=app.slice(begin,end);
 assert.match(hls,/progress.idleMs>=16000/);
 assert.match(hls,/!video.videoWidth\|\|!video.videoHeight/);
 assert.match(hls,/وصل الصوت أو توقيت البث لكن الصورة لم تظهر/);
 assert.match(hls,/['"]picture_freeze['"]:['"]picture_missing['"]/,
  'watchdog distinguishes an invisible picture from frozen picture frames');
 assert.match(app,/picture_missing:'الصورة غير ظاهرة'/,
  'private playback timeline explains the missing-picture incident');
 assert.match(app,/picture_freeze:'تجمد الصورة'/,
  'visible frozen-frame diagnosis remains available');
 assert.match(hls,/recoverConnection\(\)/);
 assert.match(hls,/if\(video.paused\|\|video.ended\|\|video.seeking\|\|document.hidden\|\|intentionalPause\)/,
  'never restart a user-paused or hidden TV player');
});



test('live playback has no latency-driven catch-up or manual TimeShift',()=>{
 assert.doesNotMatch(app,/function liveLatencyCatchup\(|function setLiveTimeshiftMode\(/);
 assert.match(app,/if\(progress\.idleMs>=16000\)/);
});


test('remote category navigation skips hidden rows and stays inside the rail at both edges',()=>{
 const start=app.indexOf('function directional('),end=app.indexOf("\ndocument.addEventListener('pointerdown'",start);
 assert.ok(start>=0&&end>start);
 const doc={activeElement:null,querySelectorAll(){throw new Error('unexpected geometric navigation')}};
 const rail={querySelectorAll:()=>rows};
 const row=(hidden=false)=>({tagName:'BUTTON',tabIndex:0,parentElement:rail,matches:()=>true,
  getClientRects:()=>hidden?[]:[{}],closest:()=>null,focus(){doc.activeElement=this},
  scrollIntoView(){this.scrolled=true}});
 const first=row(),hidden=row(true),last=row(),rows=[first,hidden,last];
 const directional=vm.runInNewContext(app.slice(start,end)+';directional',{
  document:doc,S:{route:'live'},setDeviceInput(){},getComputedStyle:()=>({visibility:'visible'}),lastRemoteKeyAt:0
 });
 function press(keyCode){let consumed=false;directional({keyCode,target:doc.activeElement,preventDefault(){consumed=true}});assert.ok(consumed)}
 doc.activeElement=first;
 press(38);assert.equal(doc.activeElement,first);
 press(40);assert.equal(doc.activeElement,last);assert.equal(last.scrolled,true);
 press(40);assert.equal(doc.activeElement,last);
 press(38);assert.equal(doc.activeElement,first);
});

test('an obsolete preview audio rejection cannot undo a newer intent or playback',()=>{
 const start=app.indexOf('function applyPreviewAudio('),end=app.indexOf('\nfunction beginPreview(',start);
 assert.ok(start>=0&&end>start);
 const rejects=[];
 const video={paused:true,removeAttribute(){},setAttribute(){},play(){return {catch(fn){rejects.push(fn)}}}};
 const state={route:'live',accountEpoch:1,play:{},previewAudioEnabled:false};
 const toggle=vm.runInNewContext(app.slice(start,end)+';togglePreviewAudio',{
  S:state,document:{getElementById:id=>id==='live-video'?video:null}
 });
 toggle();toggle();toggle();
 assert.equal(rejects.length,2);
 rejects[0]();assert.equal(state.previewAudioEnabled,true);assert.equal(video.muted,false);
 rejects[1]();assert.equal(state.previewAudioEnabled,false);assert.equal(video.muted,true);
 toggle();state.play={};rejects[2]();
 assert.equal(state.previewAudioEnabled,true);
 toggle();toggle();state.accountEpoch++;rejects[3]();
 assert.equal(state.previewAudioEnabled,true);
});


test('preview starts only for the current focused channel after a short settling interval',()=>{
 const start=app.indexOf("   channelList.addEventListener('focusin'"),end=app.indexOf('\n }else{',start);
 assert.ok(start>=0&&end>start);
 // Extract the two focus listeners, not the surrounding catalog rendering.
 const finish=app.indexOf('\n  }',start);
 const handlers={},timers=[],selected=[];
 const state={route:'live',accountEpoch:1,selected:'old'};
 const list={isConnected:true,contains:()=>true,addEventListener:(type,fn)=>handlers[type]=fn};
 const document={activeElement:null};
 const channel=(id)=>({getAttribute:()=>id,closest(){return this}});
 const a=channel('a'),b=channel('b');
 vm.runInNewContext(app.slice(start,finish),{S:state,document,channelList:list,
  setTimeout(fn,ms){timers.push({fn,ms});return timers.length},
  clearTimeout(){},selectChannel(id,activate){selected.push([id,activate])}
 });
 document.activeElement=a;handlers.focusin({target:a});
 assert.equal(timers[0].ms,250);
 document.activeElement=b;timers[0].fn();assert.equal(selected.length,0);
 handlers.focusin({target:b});timers[1].fn();assert.deepEqual(selected,[['b',true]]);
 handlers.focusin({target:b});state.accountEpoch++;timers[2].fn();assert.equal(selected.length,1);
});


test('late commentary results cannot reopen a closed menu or overwrite another choice',()=>{
 const start=app.indexOf(' function openCommentaryChoices('),end=app.indexOf('\n var commentaryButton=',start);
 assert.ok(start>=0&&end>start);
 const requests=[],shown=[],state={id:'one'},S={route:'player',playerView:state,accountEpoch:1};
 const context={S,state,isLive:true,document:{hidden:false,getElementById:()=>null},commentary:null,commentaryEpoch:0,choiceIntent:0,
  commentaryNotice(){},enc:encodeURIComponent,api(method,url,body,cb){requests.push(cb)},stopCommentary(){},showPlayerChoices(...args){shown.push(args)}};
 const open=vm.runInNewContext(app.slice(start,end)+';openCommentaryChoices',context);
 open({});context.choiceIntent++;requests[0](200,{tracks:[]});assert.equal(shown.length,0);
 open({});open({});requests[1](200,{tracks:[]});assert.equal(shown.length,0);
 requests[2](200,{tracks:[]});assert.equal(shown.length,1);
 open({});S.accountEpoch++;requests[3](200,{tracks:[]});assert.equal(shown.length,1);
 open({});state.id='two';requests[4](200,{tracks:[]});assert.equal(shown.length,1);
});

test('commentary pauses with picture and resumes only the same channel',()=>{
 const start=app.indexOf(' function suspendCommentary('),end=app.indexOf('\n function startCommentary(',start);
 assert.ok(start>=0&&end>start);
 const handlers={},resumed=[],state={id:'one'},video={paused:true,seeking:false,readyState:4,addEventListener(type,fn){handlers[type]=fn}};
 const context={state,video,S:{route:'player',playerView:state},document:{hidden:false,addEventListener(){},removeEventListener(){}},
  commentary:{track:{id:'anis-test'}},commentaryResume:null,commentaryVideoWait:null,commentaryNoticeTimer:null,
  stopCommentary(){context.commentary=null;context.commentaryResume=null},startCommentary(track){resumed.push(track.id)},clearTimeout(){}};
 vm.runInNewContext(app.slice(start,end),context);
 handlers.pause();assert.equal(context.commentaryResume.channel,'one');
 handlers.playing();assert.equal(resumed.length,0);
 video.paused=false;handlers.playing();assert.deepEqual(resumed,['anis-test']);
 context.commentary={track:{id:'anis-old'}};handlers.pause();state.id='two';handlers.playing();assert.equal(resumed.length,1);
});

test('late local subtitle load respects a newer off or track choice',()=>{
 const start=app.indexOf(' var subtitleButton='),end=app.indexOf('\n function openSubtitleChoices(',start);
 assert.ok(start>=0&&end>start);
 const state={},S={playerView:state,route:'player'},video={textTracks:[],appendChild(el){video.textTracks.push(el.track)}};
 let input,track,reader;
 const document={getElementById:()=>null,createElement(tag){
  if(tag==='input')return input={click(){},remove(){},files:[{name:'ar.vtt',size:12}]};
  return track={track:{mode:'disabled',kind:'subtitles'},remove(){}};
 }};
 const URL={createObjectURL:()=> 'blob:fixture',revokeObjectURL(){}};
 const context={S,state,video,isLive:false,document,window:{FileReader:true,URL},URL,Blob:function(){},root:{appendChild(){}},playerStatus(){},localSubtitleVtt:()=> 'WEBVTT',
  FileReader:function(){reader=this;this.readAsText=()=>{}},};
 const actions=vm.runInNewContext(app.slice(start,end)+';({picker:localSubtitlePicker,off:function(){subtitleGeneration++;disableSubtitles()}})',context);
 actions.picker();input.onchange();reader.onload();assert.equal(track.track.mode,'showing');
 actions.off();track.onload();
 assert.equal(track.track.mode,'disabled');
});


test('subtitle rescan discovers late source tracks without starting playback',()=>{
 const start=app.indexOf(' function openSubtitleChoices('),end=app.indexOf('\n if(subtitleButton)subtitleButton.onclick=',start);
 assert.ok(start>=0&&end>start);
 const state={},playback={engine:{subtitleTracks:[],subtitleTrack:-1}},S={route:'player',playerView:state,play:playback};
 const shown=[],video={textTracks:[]};
 const open=vm.runInNewContext(app.slice(start,end)+';openSubtitleChoices',{
  S,state,video,window:{},localSubtitle:null,isLive:false,subtitleGeneration:0,
  subtitleTrackLabel:(label,language)=>label||language,disableSubtitles(){},localSubtitlePicker(){},
  showPlayerChoices(heading,options,origin){shown.push({heading,options,origin})}
 });
 const button={};open(button);
 const refresh=shown[0].options.find(o=>o.keepOpen);
 assert.ok(refresh);
 playback.engine.subtitleTracks.push({name:'Arabic',lang:'ar'});
 refresh.select();assert.equal(shown.length,2);
 const option=shown[1].options.find(o=>o.name==='Arabic');assert.ok(option);
 option.select();assert.equal(playback.engine.subtitleTrack,0);
 playback.engine.subtitleTrack=-1;S.play={engine:playback.engine};
 option.select();assert.equal(playback.engine.subtitleTrack,-1);
});


test('explicit channel choice cancels an outstanding remote preview timer',()=>{
 const start=app.indexOf('function selectChannel('),end=app.indexOf('\nfunction decodeEpgField(',start);
 assert.ok(start>=0&&end>start);
 const cleared=[],started=[],state={selected:'old',previewFocusTimer:42};
 const item={id:'chosen'};
 const select=vm.runInNewContext(app.slice(start,end)+';selectChannel',{
  S:state,findItem:()=>item,document:{querySelectorAll:()=>[],getElementById:()=>null},
  clearTimeout:id=>cleared.push(id),loadShortEpg(){},phoneLiveLayout:()=>false,installedWebApp:()=>false,beginPreview:i=>started.push(i)
 });
 select('chosen',true,true);
 assert.deepEqual(cleared,[42]);assert.equal(state.previewFocusTimer,null);
 assert.equal(state.selected,'chosen');assert.equal(started[0],item);
});


test('source subtitle menu excludes local or invented translation options',()=>{
 const start=app.indexOf(' function openSubtitleChoices('),end=app.indexOf('\n if(subtitleButton)subtitleButton.onclick=',start);
 assert.ok(start>=0&&end>start);
 const state={},playback={engine:{subtitleTracks:[],subtitleTrack:-1}},S={route:'player',playerView:state,play:playback};
 const local={kind:'subtitles',label:'local',mode:'showing'},original={kind:'subtitles',label:'Original',language:'ar',mode:'disabled'};
 const video={textTracks:[local,original]},shown=[];
 const open=vm.runInNewContext(app.slice(start,end)+';openSubtitleChoices',{
  S,state,video,window:{FileReader:true,URL:{createObjectURL(){}}},localSubtitle:{element:{track:local}},isLive:false,subtitleGeneration:0,
  subtitleTrackLabel:label=>label,disableSubtitles(){},showPlayerChoices(heading,options){shown.push({heading,options})}
 });
 open({});
 assert.ok(shown[0].options.some(o=>o.name==='Original'));
 assert.ok(!shown[0].options.some(o=>o.name==='local'||/SRT|VTT/.test(o.name)));
});


test('Apple touch browsers including standalone iPad prefer native supported HLS',()=>{
 const appleStart=app.indexOf('function appleTouchBrowser('),appleEnd=app.indexOf('\n}',appleStart)+2;
 const start=app.indexOf('function shouldUseNativeHls('),end=app.indexOf('\nfunction loadHls(',start);
 assert.ok(appleStart>=0&&appleEnd>appleStart&&start>=0&&end>start);
 const S={},navigator={userAgent:'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15) AppleWebKit/605.1.15',maxTouchPoints:5};
 const nativeStart=app.indexOf('function installedNativeHlsPreferred('),nativeEnd=app.indexOf('\nfunction ',nativeStart+10);
 const mobileStart=app.indexOf('function appleMobileNativeHls('),mobileEnd=app.indexOf('\nfunction ',mobileStart+10);
 const run=vm.runInNewContext(app.slice(appleStart,appleEnd)+'\n'+app.slice(nativeStart,nativeEnd)+'\n'+app.slice(mobileStart,mobileEnd)+'\n'+app.slice(start,end)+';shouldUseNativeHls',{
  S,navigator,installedWebApp:()=>false,window:{MediaSource:{isTypeSupported(){return true}}}
 });
 const video={canPlayType(){return 'maybe'}};
 assert.equal(run(video),true);
 navigator.userAgent='Mozilla/5.0 (iPhone) CriOS/131 Mobile';assert.equal(run(video),true);
 navigator.userAgent='Mozilla/5.0 Chrome/130 Safari/537';navigator.maxTouchPoints=0;assert.equal(run(video),false);
 assert.equal(run({canPlayType(){return ''}}),false);
 navigator.userAgent='Mozilla/5.0 (iPad)';navigator.maxTouchPoints=5;
 S.preferMseHls=true;assert.equal(run(video),true); // Apple mobile native capability wins over desktop MSE preference.
});


test('external player cancels stale startup timeout when switching and clears loading on playing',()=>{
 const source=readFileSync(new URL('../playlist-preview.js',import.meta.url),'utf8');
 const stopStart=source.indexOf('function stop(){'),stopEnd=source.indexOf('\nfunction clear(',stopStart);
 const playStart=source.indexOf('function preferNativeHls('),playEnd=source.indexOf('\nfunction selectMode(',playStart);
 assert.ok(stopStart>=0&&stopEnd>stopStart&&playStart>=0&&playEnd>playStart);
 const first={url:'https://example.com/first.mp4',name:'first'},second={url:'https://example.com/second.mp4',name:'second'};
 const timers=[],cleared=[],messages=[],video={pause(){},removeAttribute(){},setAttribute(){},load(){},play(){return Promise.resolve()},canPlayType(){return ''}};
 const run=vm.runInNewContext(source.slice(stopStart,stopEnd)+'\n'+source.slice(playStart,playEnd)+';play',{
  epoch:0,playEpoch:0,startTimer:null,engine:null,video,catalog:[first,second],activeOrigins:['https://example.com'],URL,
  setTimeout(fn){timers.push(fn);return timers.length},clearTimeout(id){cleared.push(id)},notice:t=>messages.push(t),window:{}
 });
 run(first);run(second);
 assert.ok(cleared.includes(1));timers[0]();
 assert.equal(video.src,second.url);video.onplaying();assert.ok(cleared.includes(2));
 assert.equal(messages.at(-1),'second');
});


test('external HLS selection preserves native Apple support but avoids false Chrome capability',()=>{
 const source=readFileSync(new URL('../playlist-preview.js',import.meta.url),'utf8');
 const start=source.indexOf('function preferNativeHls('),end=source.indexOf('\nfunction play(',start);
 assert.ok(start>=0&&end>start);
 const choose=vm.runInNewContext(source.slice(start,end)+';preferNativeHls');
 const supported={canPlayType:()=> 'maybe'};
 assert.equal(choose(supported,'Macintosh AppleWebKit',5,true),true);
 assert.equal(choose(supported,'iPhone CriOS',1,true),true);
 assert.equal(choose(supported,'Chrome Safari',0,true),false);
 assert.equal(choose(supported,'VIDAA',0,false),true);
 assert.equal(choose({canPlayType:()=>''},'iPhone',1,true),false);
});


test('VOD upgrade cannot open a second source after stop failure or timeout',()=>{
 const start=app.indexOf('function retireVodBeforeUpgrade('),end=app.indexOf('function playFullVod(',start);
 const retire=vm.runInNewContext(app.slice(start,end)+';retireVodBeforeUpgrade');
 const state={},calls=[],starts=[],errors=[];
 const ops={detach(){},current:()=>true,stop(url,cb){calls.push({url,cb})},start(){starts.push(1)},error(){errors.push(1)}};
 assert.equal(retire(state,'/api/vod/stop',ops),true);
 retire(state,null,ops);assert.equal(calls.length,1);
 calls[0].cb(0);assert.equal(starts.length,0);assert.equal(errors.length,1);assert.ok(state.vodUpgradeStop);
 retire(state,null,ops);calls[1].cb(503);assert.equal(starts.length,0);
 retire(state,null,ops);calls[2].cb(404);assert.equal(starts.length,1);assert.equal(state.vodUpgradeStop,null);
 assert.match(app,/timer=setTimeout\(function\(\)\{finish\(0\)\},6500\)/);
});


test('VOD upgrade ignores a stop response from a replaced account',()=>{
 const start=app.indexOf('function retireVodBeforeUpgrade('),end=app.indexOf('function playFullVod(',start);
 const retire=vm.runInNewContext(app.slice(start,end)+';retireVodBeforeUpgrade');
 const state={},calls=[];let epoch=1,starts=0;const captured=epoch;
 retire(state,'/stop',{detach(){},current:()=>epoch===captured,stop(url,cb){calls.push(cb)},start(){starts++},error(){}});
 epoch++;calls[0](200);assert.equal(starts,0);
 assert.match(app,/current:function\(\)\{return S\.accountEpoch===accountEpoch&&S\.route==='player'/);
});


test('preview stop retains its session key after timeout and runs only latest intent',()=>{
 const start=app.indexOf('function markPreviewRetiring('),end=app.indexOf('function beginPreview(',start);
 const S={accountEpoch:1},calls=[],results=[];
 const controls=vm.runInNewContext(app.slice(start,end)+';({mark:markPreviewRetiring,retry:retryRetiredPreview})',{S,document:{getElementById(){return null}},api(method,path,body,cb){calls.push({path,cb})}});
 controls.mark('live/7/ts/0/sid-abc');controls.retry(()=>results.push('first'));controls.retry(()=>results.push('latest'));
 assert.equal(calls.length,1);calls[0].cb(0);assert.ok(S.retiredPreview);assert.equal(results.length,0);
 controls.retry(()=>results.push('retry'));assert.equal(calls[1].path,calls[0].path);
 calls[1].cb(404);assert.equal(S.retiredPreview,null);assert.deepEqual(results,['retry']);
 assert.match(app,/xhr\.timeout=mediaStop\?6500:40000/);
});


test('preview stop from a previous account cannot start playback in a new account',()=>{
 const start=app.indexOf('function markPreviewRetiring('),end=app.indexOf('function beginPreview(',start);
 const S={accountEpoch:1},calls=[],results=[];
 const controls=vm.runInNewContext(app.slice(start,end)+';({mark:markPreviewRetiring,retry:retryRetiredPreview})',{S,document:{getElementById(){return null}},api(m,p,b,cb){calls.push(cb)}});
 controls.mark('old');controls.retry(()=>results.push('old'));S.accountEpoch++;
 controls.mark('new');controls.retry(()=>results.push('new'));calls[0](200);
 assert.equal(S.retiredPreview.key,'new');assert.equal(results.length,0);
 calls[1](200);assert.deepEqual(results,['new']);
});


test('external buffer budget follows low-memory television policy without forcing worker',()=>{
 const source=readFileSync(new URL('../playlist-preview.js',import.meta.url),'utf8');
 const start=source.indexOf('function externalPlaybackBudget('),end=source.indexOf('\nfunction play(',start);
 assert.ok(start>=0&&end>start);
 const budget=vm.runInNewContext(source.slice(start,end)+';externalPlaybackBudget');
 assert.equal(budget('VIDAA',undefined,true).forward,28);
 assert.equal(budget('VIDAA',undefined,true).worker,false);
 assert.equal(budget('Chrome',2,true).bytes,16*1024*1024);
 assert.equal(budget('Chrome',8,true).worker,true);
 assert.equal(budget('Chrome',8,false).worker,false);
});
test('preview automatic recovery waits for acknowledged teardown and ignores obsolete selection',()=>{
 const start=app.indexOf('function playHls('),end=app.indexOf(' var player=S.playerView;',start);
 const S={accountEpoch:1,route:'live',userVerified:true,selected:'7',retiredPreview:{}};
 const calls=[],starts=[],video={isConnected:true},box={};
 const run=vm.runInNewContext(app.slice(start,end)+' starts.push(id); };playHls',{
  S,starts,document:{hidden:false},navigator:{onLine:true},retryRetiredPreview(cb){calls.push(cb);return true}
 });
 run(video,'live','7','ts',0,box,true,1);assert.equal(starts.length,0);assert.equal(calls.length,1);
 S.selected='8';S.retiredPreview=null;calls[0]();assert.equal(starts.length,0);
 S.retiredPreview={};run(video,'live','8','ts',0,box,true,1);S.retiredPreview=null;calls[1]();assert.deepEqual(starts,['8']);
});


test('track menu rejects choices after playback or account changes',()=>{
 const start=app.indexOf(' function showPlayerChoices('),end=app.indexOf('\n var commentary=',start);
 const boundary=app.indexOf('\n  if(chosen)chosen.focus()\n }',start);
 assert.ok(start>=0&&boundary>start);
 const code=app.slice(start,boundary+'\n  if(chosen)chosen.focus()\n }'.length);
 const state={id:'7'},S={route:'player',playerView:state,accountEpoch:1,play:{}};
 let applied=0,closed=0;
 const button={getAttribute:()=> '0',focus(){}};
 const close={};
 const choicePanel={querySelector:s=>s==='#player-choice-close'?close:button,querySelectorAll:()=>[button]};
 const show=vm.runInNewContext(code+';showPlayerChoices',{
  S,state,choiceIntent:0,choiceOrigin:null,choicePanel,esc:String,playerStatus(){},
  root:{classList:{remove(){}}},closePlayerChoices(){closed++}
 });
 const options=[{name:'Arabic',select(){applied++}}];
 show('Audio',options,button);S.play={};button.onclick();
 assert.equal(applied,0);assert.equal(closed,1);
 show('Audio',options,button);S.accountEpoch++;button.onclick();
 assert.equal(applied,0);assert.equal(closed,2);
 show('Audio',options,button);button.onclick();assert.equal(applied,1);
});

test('external HLS decoder recovery is bounded and stays in the same media session',()=>{
 const source=readFileSync(new URL('../playlist-preview.js',import.meta.url),'utf8');
 const stopStart=source.indexOf('function stop(){'),stopEnd=source.indexOf('\nfunction clear(',stopStart);
 const playStart=source.indexOf('function preferNativeHls('),playEnd=source.indexOf('\nfunction selectMode(',playStart);
 const item={url:'https://example.com/live.m3u8',name:'Live'};
 let created=0,recovered=0,destroyed=0;
 const handlers={},timers=[],messages=[],video={error:{code:3},pause(){},removeAttribute(){},setAttribute(){},load(){},play(){return Promise.resolve()},canPlayType(){return ''}};
 class Hls{
  constructor(){created++}
  static isSupported(){return true}
  static Events={ERROR:'error',MANIFEST_PARSED:'manifest'}
  static ErrorTypes={MEDIA_ERROR:'media'}
  on(type,cb){handlers[type]=cb}
  loadSource(){} attachMedia(){} recoverMediaError(){recovered++} destroy(){destroyed++}
 }
 const run=vm.runInNewContext(source.slice(stopStart,stopEnd)+'\n'+source.slice(playStart,playEnd)+';play',{
  epoch:0,playEpoch:0,startTimer:null,engine:null,video,catalog:[item],activeOrigins:['https://example.com'],URL,
  setTimeout(fn){timers.push(fn);return timers.length},clearTimeout(){},notice:t=>messages.push(t),window:{Hls}
 });
 run(item);
 assert.equal(video.playbackRate,1);assert.equal(created,1);
 handlers.error(null,{type:'media',fatal:true});
 assert.equal(recovered,1);assert.equal(created,1);
 handlers.error(null,{type:'media',fatal:true});
 assert.equal(recovered,1);assert.equal(destroyed,1);
 assert.equal(video.hidden,true);
});
