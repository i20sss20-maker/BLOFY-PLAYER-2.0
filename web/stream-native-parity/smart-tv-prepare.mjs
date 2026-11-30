import {readFileSync,writeFileSync} from 'node:fs';
const transform=(html,css,app,profile)=>{
function one(s,a,b){if(s.split(a).length!==2)throw Error("Unexpected source "+a);return s.replace(a,b)}
html=one(html,'<html lang="ar" dir="rtl">','<html lang="ar" dir="rtl" data-blofy-device="tv" data-blofy-input="remote" data-blofy-edition="smart-tv">');
html=one(html,'BLOFY STREAM — Web','BLOFY STREAM — Smart TV');
html=one(html,'<p>جار التحقق من الاشتراك…</p>','<p id="smart-boot-status">جار التحقق من الاشتراك…</p><button type="button" class="btn" id="smart-boot-retry" hidden>إعادة المحاولة</button>');
html=html.replace(/2026\.11\.28\.56\.0\.3/g,'2026.11.30.smart.1');
css+='\n/* Smart TV entry: independent of CSS Grid, CSS variables and viewport units. */\nhtml[data-blofy-edition="smart-tv"],html[data-blofy-edition="smart-tv"] body{height:100%;margin:0;background:#080e15;color:#f5f7fa}\nhtml[data-blofy-edition="smart-tv"] #app{height:100%}\nhtml[data-blofy-edition="smart-tv"] .login-screen{display:table;table-layout:fixed;width:100%;height:100%;min-height:100%;padding:0;background:#080e15}\nhtml[data-blofy-edition="smart-tv"] .login-screen:before{content:"";display:table-cell;width:0;vertical-align:middle}\nhtml[data-blofy-edition="smart-tv"] .login-screen{display:-webkit-flex;display:flex;-webkit-align-items:center;align-items:center;-webkit-justify-content:center;justify-content:center}\nhtml[data-blofy-edition="smart-tv"] .login-panel{margin:auto;width:540px;max-width:90%;box-sizing:border-box;background:#142330;color:#fff;padding:28px;text-align:center;border:1px solid #31767a}\nhtml[data-blofy-edition="smart-tv"] .login-panel p{color:#e1f0f2;font-size:18px}\nhtml[data-blofy-edition="smart-tv"] .login-brand{color:#54ded0}\nhtml[data-blofy-edition="smart-tv"] .login-brand small{color:#e1f0f2}\nhtml[data-blofy-edition="smart-tv"] [hidden]{display:none!important}\n';
app=one(app,"var family=deviceExperience(navigator.userAgent,navigator.maxTouchPoints,coarse);","var family='tv';");
app=one(app,"xhr.withCredentials=true;xhr.timeout=mediaStop?6500:40000;","xhr.withCredentials=true;xhr.timeout=mediaStop?6500:(S.route==='boot'&&endpoint==='/api/session')?12000:40000;");
app=one(app,"if(attempt<3){setTimeout(function(){if(S.route==='boot'&&!S.userVerified)bootSession(attempt+1)},[1000,2500,5000][attempt]);return}","if(attempt<1){setTimeout(function(){if(S.route==='boot'&&!S.userVerified)bootSession(attempt+1)},1000);return}");
app=one(app,"افتح tv.blofyplayer.com في متصفح التلفزيون","افتح smart.blofyplayer.com في متصفح التلفزيون");
app=one(app,"if('serviceWorker' in navigator&&window.isSecureContext){","if(document.documentElement.getAttribute('data-blofy-edition')!=='smart-tv'&&'serviceWorker' in navigator&&window.isSecureContext){");
profile+='\n/* Independent ES5 boot watchdog: never modifies an authenticated session. */\n(function(){if(typeof document==="undefined"||document.documentElement.getAttribute("data-blofy-edition")!=="smart-tv")return;var retry=document.getElementById("smart-boot-retry");if(retry)retry.onclick=function(){window.location.reload()};window.setTimeout(function(){var status=document.getElementById("smart-boot-status"),button=document.getElementById("smart-boot-retry");if(!status||!button)return;status.textContent="تعذر بدء الواجهة أو الاتصال. اشتراكك لم يتغير." ;button.hidden=false;button.removeAttribute("hidden");try{button.focus()}catch(e){}},30000)})();\n';

// TVs cannot use the OPFS offline library reliably. Keep the main UI parseable
// without async/await, even on browsers without native generator support.
function replaceSection(start,end,replacement){
 const a=app.indexOf(start),b=app.indexOf(end,a+start.length);
 if(a<0||b<0||app.indexOf(start,a+start.length)!==-1)throw Error('Unexpected offline section '+start);
 app=app.slice(0,a)+replacement+'\n'+app.slice(b);
}
replaceSection('function offlineSupported(){','function offlineRows(','function offlineSupported(){return false}');
replaceSection('async function offlineFolder(','function offlineMessage(','function offlineFolder(){throw Error("unsupported")}');
replaceSection('function drawOfflineDownloads(','function offlineOnlyScreen(','function drawOfflineDownloads(){closeOfflineVideo();var root=document.getElementById("offline-library");if(root)root.textContent="التنزيل دون إنترنت غير متاح على نسخة التلفزيون."}');
replaceSection('async function saveOfflineDownload(','function downloadsScreen(','function saveOfflineDownload(){offlineMessage("التنزيل دون إنترنت غير متاح على نسخة التلفزيون.")}');
replaceSection('function downloadsScreen(){','function requestWebDownload(','function downloadsScreen(){shell("التنزيلات",\'<div class="empty-state">التنزيل دون إنترنت متاح على نسخة الجوال المدعومة، وليس التلفزيون.</div>\');restoreView("downloads")}');
if(/\basync\s+function\b/.test(app))throw Error('Unsupported async syntax remains in Smart TV shell');
const smartV2=function(app,css,html){
function change(a,b){if(app.split(a).length!==2)throw Error("Unexpected TV V2 source: "+a.slice(0,120));app=app.replace(a,b)}
change("function setDeviceInput(mode){","function setDeviceInput(mode){\n mode='remote';");
change("['downloads','↓','التنزيلات'],","");
change("if(selected)selectChannel(itemId(selected,'live'),true,true);","if(selected)selectChannel(itemId(selected,'live'),false,false);");
change("selectChannel(S.selected,true,true)\n","selectChannel(S.selected,false,false)\n");
change("if(S.route==='live'&&channelList.isConnected&&channelList.contains(document.activeElement))selectChannel(id,true)","if(S.route==='live'&&channelList.isConnected&&channelList.contains(document.activeElement)&&!(S.play&&S.play.preview))selectChannel(id,false,false)");
change("function selectChannel(id,activate,explicit){","function selectChannel(id,activate,explicit){\n activate=false;");
change("if(phoneLiveLayout())return;\n if(installedWebApp()&&!explicit){","if(!activate){if(desc)desc.textContent='OK لتشغيل القناة • المعاينة اختيارية';return}\n if(installedWebApp()&&!explicit){");
change("if(ch){\n  if(phoneLiveLayout()){","if(ch){\n  if(true){");
app=app.replace(/جار تشغيل معاينة القناة…/g,"اختر قناة واضغط OK للتشغيل");
change("المعاينة تبدأ تلقائيًا عند تحديد القناة.","اضغط OK لتشغيل القناة أو اختر المعاينة.");
change(" root.addEventListener('keydown',revealControls);"," // Smart TV handles keys in directional(), before changing the HUD.");
change("   root.classList.add('controls-hidden')\n  },document.documentElement.getAttribute('data-blofy-input')==='touch'?3200:3800)","   hideSmartHud()\n  },3000)");
change(" state.revealControls=revealControls;"," function hideSmartHud(){\n  if(state.hudTimer){clearTimeout(state.hudTimer);state.hudTimer=null}\n  if(hud.contains(document.activeElement)){try{video.focus()}catch(e){}}\n  if(state.hudTimer){clearTimeout(state.hudTimer);state.hudTimer=null}\n  root.classList.add('controls-hidden')\n }\n state.hideSmartHud=hideSmartHud;\n state.revealControls=revealControls;\n var smartLastTime=-1,smartLastId=null;\n video.addEventListener('timeupdate',function(){\n  if(S.playerView!==state||S.route!=='player'||video.paused||video.seeking||video.readyState<2)return;\n  var at=Number(video.currentTime)||0;\n  if(smartLastId!==state.id){smartLastId=state.id;smartLastTime=-1}\n  if(smartLastTime>=0&&at>smartLastTime+0.05&&video.videoWidth>0){\n   var notice=document.getElementById('player-status');\n   if(notice&&notice.blofyNoticeMode==='transport'&&notice.className!=='player-error'&&/^جار (تشغيل|تجهيز|تحميل|استعادة)/.test(notice.textContent||''))renderPlaybackNotice(notice,'','transport');\n  }\n  smartLastTime=at\n });");
change("  if(e&&e.target===video&&document.documentElement.getAttribute('data-blofy-input')==='touch')return;","  if(!e||e.type==='pointermove')return;");
change(" S.playerView=state;\n if(isLive)"," S.playerView=state;\n var extra=document.getElementById('player-more-panel');\n if(extra){['player-channel-prev','player-channel-next','player-previous-episode','player-next-episode','player-quality','player-skip-back','player-skip-forward'].forEach(function(id){var btn=document.getElementById(id);if(btn){var label=btn.getAttribute('aria-label')||btn.title||id;btn.textContent=label;btn.className='btn secondary';extra.appendChild(btn)}})}\n revealControls();\n if(isLive)");
const anchor=" if(code===27||code===461||code===10009||code===8){";
change(anchor,` if(S.route==='player'&&!editable&&S.playerView){
  var smartRoot=document.getElementById('player-root'),smartState=S.playerView;
  var smartPanels=['player-more-panel','player-info-panel','player-health-panel','player-diagnostic-panel','player-jump-panel','player-choice-panel','player-channel-panel'];
  var smartOpen=smartPanels.some(function(id){var el=document.getElementById(id);return el&&!el.hidden});
  var smartRetry=document.getElementById('player-retry'),smartBlocked=smartRetry&&smartRetry.style.display!=='none';
  if(smartRoot&&!smartOpen&&!smartBlocked){
   var smartHidden=smartRoot.classList.contains('controls-hidden');
   if((code===27||code===461||code===10009||code===8)&&!smartHidden&&smartState.hideSmartHud&&!smartState.video.paused){e.preventDefault();smartState.hideSmartHud();return}
   if(smartHidden&&code===13){e.preventDefault();smartState.revealControls();var toggle=document.getElementById('player-toggle');if(toggle)toggle.focus();return}
   if(smartHidden&&smartState.kind==='live'&&(code===38||code===40)&&smartState.openChannels){e.preventDefault();smartState.revealControls();smartState.openChannels();return}
   if(smartHidden&&smartState.kind!=='live'&&(code===37||code===39)&&smartState.seekBy){e.preventDefault();smartState.revealControls();smartState.seekBy(code===37?-10:10);return}
  }
  if(code>=37&&code<=40||code===13)smartState.revealControls()
 }
`+anchor);
change("if(document.documentElement.getAttribute('data-blofy-input')==='touch'&&video.paused)return;","if(video.paused)return;");
css+=`
/* Smart TV V2: no :focus-within, CSS Grid, dynamic viewport or animations required. */
html[data-blofy-edition="smart-tv"] .player-overlay{position:fixed;top:0;right:0;bottom:0;left:0;width:100%;height:100%;display:block;background:#000}
html[data-blofy-edition="smart-tv"] .player-overlay>video{position:absolute;top:0;left:0;width:100%;height:100%;background:#000}
html[data-blofy-edition="smart-tv"] .player-overlay .player-hud{position:absolute;left:0;right:0;bottom:0;display:block;width:100%;padding:12px 24px 17px;background:rgba(8,18,25,.94);transition:none;animation:none}
html[data-blofy-edition="smart-tv"] .player-overlay.controls-hidden .player-hud{display:none!important;visibility:hidden!important;pointer-events:none!important}
html[data-blofy-edition="smart-tv"] .native-player-dock{display:flex;justify-content:center;gap:0;margin:4px auto;padding:4px}
html[data-blofy-edition="smart-tv"] .native-player-control{width:58px;height:54px;min-height:54px;margin:3px 8px;padding:12px}
html[data-blofy-edition="smart-tv"] .native-player-topline button{font-size:16px;min-height:42px;margin:3px}
html[data-blofy-edition="smart-tv"] .native-player-eyebrow,html[data-blofy-edition="smart-tv"] .native-player-hint,html[data-blofy-edition="smart-tv"] .mobile-player-actions{display:none!important}
html[data-blofy-edition="smart-tv"] .player-loading,html[data-blofy-edition="smart-tv"] .player-error{top:50%;left:50%;transform:translate(-50%,-50%);font-size:18px;background:#101b26;color:#fff}
html[data-blofy-edition="smart-tv"] .rail-link{font-size:19px;min-height:52px}
html[data-blofy-edition="smart-tv"] .channel-item,html[data-blofy-edition="smart-tv"] .cat-item{font-size:19px;min-height:52px;line-height:1.35}
html[data-blofy-edition="smart-tv"] .channel-name strong{font-size:19px}
html[data-blofy-edition="smart-tv"] .pane-head strong,html[data-blofy-edition="smart-tv"] .poster-caption strong{font-size:19px}
html[data-blofy-edition="smart-tv"] .poster-caption span{font-size:14px}
html[data-blofy-edition="smart-tv"] button:focus,html[data-blofy-edition="smart-tv"] a:focus,html[data-blofy-edition="smart-tv"] input:focus,html[data-blofy-edition="smart-tv"] .remote-focus{outline:3px solid #54ded0!important;outline-offset:-3px!important;transform:none!important}
html[data-blofy-edition="smart-tv"] .screen-appear,html[data-blofy-edition="smart-tv"] .skeleton,html[data-blofy-edition="smart-tv"] .poster,html[data-blofy-edition="smart-tv"] .hero-art{animation:none!important;transition:none!important;filter:none}
html[data-blofy-edition="smart-tv"][data-blofy-input="remote"] .player-overlay,html[data-blofy-edition="smart-tv"][data-blofy-input="remote"] .player-overlay video{cursor:none}
`;
html=html.replace(/2026\.11\.30\.smart\.1/g,'2026.11.30.smart.2');
return {app,css,html};
};
const v2=smartV2(app,css,html);app=v2.app;css=v2.css;html=v2.html;
const smartV3=function(app,css,html){
 const start=app.indexOf("function playFullVod("),end=app.indexOf("function playVodSegments(",start);
 if(start<0||end<0)throw Error("Full VOD missing");let part=app.slice(start,end);
 function one(a,b){if(part.split(a).length!==2)throw Error("VOD anchor "+a);part=part.replace(a,b)}
 one("  playerStatus(msg,true)\n }","  rec.pendingRecovery=true;\n  video.onerror=null;video.onwaiting=null;video.onstalled=null;\n  if(rec.engine)try{rec.engine.stopLoad()}catch(e){}\n  try{video.pause();video.removeAttribute('src');video.load()}catch(e){}\n  playerStatus(msg,true);\n  var retry=document.getElementById('player-retry');if(retry)try{retry.focus()}catch(e){}\n }");
 one("  diagnose(kind,'media_error','video',video.error&&video.error.code);\n  recoverFilm()","  var code=video.error&&video.error.code;diagnose(kind,'media_error','video',code);\n  if(code===4&&!rec.ready){\n   if(rec.smartNative&& !state.smartVodMse && window.MediaSource&&window.MediaSource.isTypeSupported){\n    if(rec.pendingRecovery)return;rec.pendingRecovery=true;state.smartVodMse=true;\n    setTimeout(function(){if(alive())playFullVod(video,kind,id,ext,track,seconds,state,ready)},0);return\n   }\n   fail('تعذر بدء الفيديو على هذا المتصفح. اضغط إعادة المحاولة أو اختر فيلمًا آخر.');return\n  }\n  recoverFilm()");
 one("  video.src=playlist;\n  try{var p=video.play();if(p&&p.catch)p.catch(function(){if(alive())playerStatus('اضغط تشغيل للمتابعة')})}\n  catch(e){fail('تعذر بدء الفيلم')}","  rec.smartNative=true;\n  playerStatus('جار التحقق من إذن تشغيل الفيلم…');\n  api('GET',playlist,null,function(st){\n   if(!alive()||rec.pendingRecovery)return;\n   if(st===401||st===403){fail('تعذر تفويض تشغيل الفيلم. ارجع إلى المكتبة ثم أعد فتحه.');return}\n   if(st!==200){fail('تعذر تجهيز الفيلم (رمز '+st+'). اضغط إعادة المحاولة.');return}\n   video.setAttribute('crossorigin','use-credentials');\n   video.src=window.location.protocol+'//'+window.location.host+playlist;\n   playerStatus('جار تشغيل الفيلم…');\n   try{var p=video.play();if(p&&p.catch)p.catch(function(){if(alive()&&!rec.pendingRecovery)playerStatus('اضغط تشغيل للمتابعة')})}catch(e){fail('تعذر بدء الفيلم')}\n  })");
 one(" if(shouldUseNativeHls(video)){attachNative();return}"," if(!state.smartVodMse&&shouldUseNativeHls(video)){attachNative();return}");
 one("   if(video.canPlayType&&video.canPlayType('application/vnd.apple.mpegurl')){attachNative();return}","   if(!state.smartVodMse&&video.canPlayType&&video.canPlayType('application/vnd.apple.mpegurl')){attachNative();return}");
 app=app.slice(0,start)+part+app.slice(end);
 // Error notice has its own explicit old-browser positioning, separate from retry.
 css+='\nhtml[data-blofy-edition="smart-tv"] .player-overlay .player-error{position:absolute;z-index:205;top:38%;left:50%;right:auto;bottom:auto;width:70%;max-width:650px;text-align:center;transform:translate(-50%,-50%);font-size:20px;padding:18px;background:#351b24;color:#fff}\\nhtml[data-blofy-edition="smart-tv"] .player-overlay .player-retry{top:58%;left:50%;right:auto;min-height:48px;padding:12px 26px;font-size:18px;transform:translate(-50%,-50%)}\n';
 html=html.replace(/2026\.11\.30\.smart\.2/g,'2026.11.30.smart.3');return {app,css,html};
};
const v3=smartV3(app,css,html);app=v3.app;css=v3.css;html=v3.html;
const smartV4=function(app,css,html){
 function one(s,a,b){if(s.split(a).length!==2)throw Error('V4 anchor '+a.slice(0,100));return s.replace(a,b)}
 const start=app.indexOf("function playVodSegments("),end=app.indexOf("function playerIcon(",start);let p=app.slice(start,end);
 p=one(p," function fail(text){if(alive()){if(rec.timer)clearTimeout(rec.timer);playerStatus(text,true)}}",` function fail(text){
  if(!alive())return;
  rec.failed=true;
  if(rec.timer)clearTimeout(rec.timer);
  if(rec.startupTimer)clearTimeout(rec.startupTimer);
  if(rec.retryTimer)clearTimeout(rec.retryTimer);
  video.onerror=null;video.onwaiting=null;video.onstalled=null;
  if(rec.engine)try{rec.engine.stopLoad()}catch(e){}
  try{video.pause();video.removeAttribute('src');video.load()}catch(e){}
  playerStatus(text,true);
  var button=document.getElementById('player-retry');if(button)try{button.focus()}catch(e){}
 }`);
 p=one(p,"  if(!alive())return;\n  var current=Math.max(at,at+Math.max(0,video.currentTime||0)-1);","  if(!alive()||rec.failed||rec.pendingRecovery)return;\n  rec.pendingRecovery=true;\n  var current=Math.max(at,at+Math.max(0,video.currentTime||0)-1);");
 p=one(p," video.onerror=function(){if(!alive())return;diagnose(kind,'media_error','video',video.error&&video.error.code);interrupted('media_error')};",` rec.startupTimer=setTimeout(function(){if(alive()&&!rec.ready&&!rec.failed)fail('تعذر بدء الفيديو خلال مهلة التشغيل. اضغط إعادة المحاولة.')},82000);
 video.onerror=function(){
  if(!alive()||rec.failed||rec.pendingRecovery)return;
  var code=video.error&&video.error.code;diagnose(kind,'media_error','video',code);
  if(code===4&&!rec.ready){
   if(rec.smartNative&&!state.smartVodMse&&window.MediaSource&&window.MediaSource.isTypeSupported){
    rec.pendingRecovery=true;state.smartVodMse=true;
    setTimeout(function(){if(alive())playVodSegments(video,kind,id,ext,track,at,state,ready)},0);return
   }
   fail('تعذر فتح الفيديو على هذا المتصفح. اضغط إعادة المحاولة أو اختر عنوانًا آخر.');return
  }
  interrupted('media_error')
 };`);
 p=one(p,"  rec.ready=true;if(rec.timer)clearTimeout(rec.timer);ready()","  if(rec.failed)return;rec.ready=true;if(rec.timer)clearTimeout(rec.timer);if(rec.startupTimer){clearTimeout(rec.startupTimer);rec.startupTimer=null}ready()");
 p=one(p," if(shouldUseNativeHls(video)){\n  video.src=manifest;try{var promise=video.play();if(promise&&promise.catch)promise.catch(function(){fail('اضغط ▶ داخل المشغّل للبدء')})}catch(e){}return\n }",` function attachNative(){
  rec.smartNative=true;
  playerStatus('جار التحقق من إذن تشغيل الفيديو…');
  api('GET',manifest,null,function(st){
   if(!alive()||rec.failed||rec.pendingRecovery)return;
   if(st===401||st===403){fail('تعذر تفويض تشغيل الفيديو. ارجع للمكتبة ثم أعد فتحه.');return}
   if(st!==200){fail('تعذر تجهيز الفيديو (رمز '+st+'). اضغط إعادة المحاولة.');return}
   video.setAttribute('crossorigin','use-credentials');
   video.src=window.location.protocol+'//'+window.location.host+manifest;
   playerStatus('جار تشغيل الفيديو…');
   try{var promise=video.play();if(promise&&promise.catch)promise.catch(function(){if(alive()&&!rec.failed&&!rec.pendingRecovery)playerStatus('اضغط تشغيل للمتابعة')})}catch(e){fail('تعذر بدء الفيديو')}
  })
 }
 if(!state.smartVodMse&&shouldUseNativeHls(video)){attachNative();return}`);
 p=one(p,"   if(video.canPlayType&&video.canPlayType('application/vnd.apple.mpegurl')){\n    video.src=manifest;try{video.play()}catch(e){};return\n   }","   if(!state.smartVodMse&&video.canPlayType&&video.canPlayType('application/vnd.apple.mpegurl')){attachNative();return}");
 p=one(p,"    diagnose(kind,'hls_error','video',0);\n    if(recovered<2",`    diagnose(kind,'hls_error','video',0);
    var status=Number(detail.response&&detail.response.code||detail.networkDetails&&detail.networkDetails.status||0);
    if(status===401||status===403){fail('تعذر تفويض تشغيل الفيديو. ارجع للمكتبة ثم أعد فتحه.');return}
    if(recovered<2`);
 p=one(p,"if(state.duration>=120&&state.duration<=21600&&state.mode==='vodhls'){","if(!rec.failed&&!rec.pendingRecovery&&state.duration>=120&&state.duration<=21600&&state.mode==='vodhls'){");
 app=app.slice(0,start)+p+app.slice(end);
 app=one(app,"}).catch(function(){if(alive())deferAdmission(0)}).finally(function(){clearTimeout(timeout)});","}).then(function(){clearTimeout(timeout)},function(){clearTimeout(timeout);if(alive())deferAdmission(0)});");
 app=one(app,"  if(alive()&&!rec.ready&&!video.paused)recoverFilm()","  if(alive()&&!rec.ready&&!rec.pendingRecovery){if(video.paused)fail('لم يبدأ الفيديو خلال مهلة التشغيل. اضغط إعادة المحاولة.');else recoverFilm()}");
 app=one(app,"if(state.externalMode){returnFromExternal();return}\n  diagnose(kind,'vod_retry',state.mode,0);","if(state.externalMode){returnFromExternal();return}\n  state.fullRecoveryCount=0;state.fullRecoveryStart=0;state.recoveries=0;state.recoveryWindow=0;\n  diagnose(kind,'vod_retry',state.mode,0);");
 app=one(app,"   var report=document.getElementById('player-diagnostic-panel');","   var health=document.getElementById('player-health-panel');\n   if(health&&!health.hidden){health.hidden=true;if(S.playerView&&S.playerView.revealControls)S.playerView.revealControls();e.preventDefault();return}\n   var report=document.getElementById('player-diagnostic-panel');");
 app=one(app,"   if(panel&&!panel.hidden){panel.hidden=true;var more=document.getElementById('player-options-toggle');if(more)more.setAttribute('aria-expanded','false');e.preventDefault();return}","   if(panel&&!panel.hidden){panel.hidden=true;var more=document.getElementById('player-options-toggle');if(more){more.setAttribute('aria-expanded','false');more.focus()}if(S.playerView&&S.playerView.revealControls)S.playerView.revealControls();e.preventDefault();return}");
 css+='\nhtml[data-blofy-edition="smart-tv"] .player-more-panel .btn{font-size:17px;min-height:46px;margin:4px;padding:8px 16px}\nhtml[data-blofy-edition="smart-tv"] .native-player-choice-item,html[data-blofy-edition="smart-tv"] .native-channel-item{font-size:18px;min-height:46px}\n';
 html=html.replace(/2026\.11\.30\.smart\.3/g,'2026.11.30.smart.4');
 return {app,css,html};
};
const v4=smartV4(app,css,html);app=v4.app;css=v4.css;html=v4.html;
const smartV5=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error("V5 anchor "+a.slice(0,120));app=app.replace(a,b)}
 const helper=`// TV artwork admission: works even when native loading=lazy is ignored.
var smartArtTimer=null,smartArtActive=[];
function smartArtworkVisible(node){
 if(!node||!node.isConnected)return false;
 var r=node.getBoundingClientRect(),left=Math.max(0,r.left),top=Math.max(0,r.top),
  right=Math.min(window.innerWidth||document.documentElement.clientWidth,r.right),
  bottom=Math.min(window.innerHeight||document.documentElement.clientHeight,r.bottom);
 if(right<=left||bottom<=top)return false;
 for(var p=node.parentNode;p&&p.nodeType===1&&p!==document.body;p=p.parentNode){
  var style=window.getComputedStyle(p),clip=p.getBoundingClientRect();
  if(/auto|scroll|hidden|clip/.test(style.overflowX)){left=Math.max(left,clip.left);right=Math.min(right,clip.right)}
  if(/auto|scroll|hidden|clip/.test(style.overflowY)){top=Math.max(top,clip.top);bottom=Math.min(bottom,clip.bottom)}
  if(right<=left||bottom<=top)return false
 }
 return true
}
function scheduleSmartArt(){
 if(smartArtTimer!==null)return;
 smartArtTimer=setTimeout(function(){smartArtTimer=null;pumpSmartArt()},70)
}
function pumpSmartArt(){
 if(S.route==='player'||document.hidden)return;
 for(var i=smartArtActive.length-1;i>=0;i--)if(!smartArtActive[i].node.isConnected)smartArtActive[i].finish(true);
 if(smartArtActive.length>=4)return;
 var nodes=document.querySelectorAll('img[data-smart-src]');
 for(var j=0;j<nodes.length&&smartArtActive.length<4;j++){
  var node=nodes[j];if(!smartArtworkVisible(node))continue;
  (function(img){
   var src=img.getAttribute('data-smart-src');if(!src)return;
   var settled=false,timer=null,entry={node:img,finish:finish};
   function finish(cancel){
    if(settled)return;settled=true;
    if(timer!==null)clearTimeout(timer);
    img.removeEventListener('load',onLoad);img.removeEventListener('error',onError);
    var index=smartArtActive.indexOf(entry);if(index>=0)smartArtActive.splice(index,1);
    if(cancel){img.removeAttribute('src');img.classList.add('smart-art-unavailable')}
    scheduleSmartArt()
   }
   function onLoad(){finish(false)}
   function onError(){finish(false)}
   smartArtActive.push(entry);
   img.addEventListener('load',onLoad);img.addEventListener('error',onError);
   timer=setTimeout(function(){finish(true)},12000);
   img.removeAttribute('data-smart-src');img.src=src;
  })(node)
 }
}
document.addEventListener('scroll',scheduleSmartArt,true);
document.addEventListener('focusin',scheduleSmartArt,true);
document.addEventListener('visibilitychange',scheduleSmartArt,false);
window.addEventListener('resize',scheduleSmartArt,false);
if(window.MutationObserver&&app){new window.MutationObserver(scheduleSmartArt).observe(app,{childList:true,subtree:true,attributes:true,attributeFilter:['data-smart-src']})}
function smartScrollFocused(node){
 if(!node||!node.getBoundingClientRect)return;
 for(var p=node.parentNode;p&&p.nodeType===1&&p!==document.body;p=p.parentNode){
  var r=node.getBoundingClientRect(),b=p.getBoundingClientRect(),s=window.getComputedStyle(p);
  if(/auto|scroll/.test(s.overflowY)&&p.scrollHeight>p.clientHeight){
   if(r.top<b.top+5)p.scrollTop+=r.top-b.top-5;
   else if(r.bottom>b.bottom-5)p.scrollTop+=r.bottom-b.bottom+5
  }
  if(/auto|scroll/.test(s.overflowX)&&p.scrollWidth>p.clientWidth){
   if(r.left<b.left+5)p.scrollLeft+=r.left-b.left-5;
   else if(r.right>b.right-5)p.scrollLeft+=r.right-b.right+5
  }
 }
 scheduleSmartArt()
}
`;
 one("function safeImg(pic,cls){",helper+"function safeImg(pic,cls){");
 one(" alt=\"\" src=\"'+esc(pic)+'\"'+"," alt=\"\" '+(!cls||cls==='channel-image'?'data-smart-src':'src')+'=\"'+esc(pic)+'\"'+");
 one("image.alt='';image.src=cover;holder.insertBefore(image,holder.firstChild);","image.alt='';image.setAttribute('data-smart-src',cover);holder.insertBefore(image,holder.firstChild);scheduleSmartArt();");
 one("items.slice(0,22).map(function(x){return posterCard(x,kind)}","items.slice(0,14).map(function(x){return posterCard(x,kind)}");
 one("enrichPosters('movie',film.slice(0,12));enrichPosters('series',show.slice(0,12))","enrichPosters('movie',film.slice(0,6));enrichPosters('series',show.slice(0,6));scheduleSmartArt()");
 one("'<button class=\"story\" id=\"home-shortcut-downloads\" data-go=\"downloads\"><strong>↓ التنزيلات</strong></button>'+","");
 one("}else if(root)root.scrollTop=0\n },0)","}else if(root)root.scrollTop=0\n  if(target&&S.keyboardMode)smartScrollFocused(target);scheduleSmartArt()\n },0)");
 one("try{best.node.scrollIntoView({block:'nearest',inline:'nearest',behavior:'auto'})}catch(err){best.node.scrollIntoView(false)}","smartScrollFocused(best.node)");
 one("panelButtons[targetIndex].scrollIntoView({block:'nearest'});","smartScrollFocused(panelButtons[targetIndex]);");
 one("if(selectedButton){selectedButton.focus();selectedButton.scrollIntoView({block:'nearest'})}","if(selectedButton){selectedButton.focus();smartScrollFocused(selectedButton)}");
 css+='\nhtml[data-blofy-edition="smart-tv"] img[data-smart-src],html[data-blofy-edition="smart-tv"] img.smart-art-unavailable{visibility:hidden}\nhtml[data-blofy-edition="smart-tv"] .settings-grid{display:block}html[data-blofy-edition="smart-tv"] .settings-grid .setting-panel{display:block;margin-bottom:14px}\nhtml[data-blofy-edition="smart-tv"] .shelf-title h2{font-size:24px}html[data-blofy-edition="smart-tv"] .poster-caption strong{font-size:17px}\n';
 html=html.replace(/2026\.11\.30\.smart\.4/g,'2026.11.30.smart.5');
 return {app,css,html};
};
const v5=smartV5(app,css,html);app=v5.app;css=v5.css;html=v5.html;
const smartV6=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V6 anchor '+a.slice(0,110));app=app.replace(a,b)}
 one("function loading(label){return '<div class=\"empty-state\"><div class=\"skeleton\" style=\"width:48px;height:48px;border-radius:50%;margin:0 auto 12px\"></div>جار تحميل '+esc(label)+' من المكتبة…</div>'}","function loading(label){return '<div class=\"empty-state smart-wait\" role=\"status\">جار تحميل '+esc(label)+' من المكتبة…</div>'}");
 one("if(notice&&notice.blofyNoticeMode==='transport'&&notice.className!=='player-error'&&/^جار (تشغيل|تجهيز|تحميل|استعادة)/.test(notice.textContent||''))renderPlaybackNotice(notice,'','transport');","if(notice&&notice.blofyNoticeMode==='transport'&&!notice.classList.contains('player-error')&&/^جار (تشغيل|تجهيز|تحميل|استعادة|فتح|قراءة|التحميل|التحقق)/.test(notice.textContent||''))renderPlaybackNotice(notice,'','transport');");
 one("var subtitleButton=document.getElementById('player-subtitles'),localSubtitle=null,subtitleGeneration=0;","var subtitleButton=document.getElementById('player-subtitles'),localSubtitle=null,subtitleGeneration=0;\n var smartCaptionTrack=null,smartCaptionNode=document.createElement('div');\n smartCaptionNode.className='smart-caption-layer';smartCaptionNode.hidden=true;smartCaptionNode.setAttribute('aria-hidden','true');root.appendChild(smartCaptionNode);\n function clearSmartCaption(){if(smartCaptionTrack){try{smartCaptionTrack.mode='disabled'}catch(e){}}smartCaptionTrack=null;smartCaptionNode.textContent='';smartCaptionNode.hidden=true}\n function drawSmartCaption(){if(!smartCaptionTrack||S.playerView!==state)return;try{var cues=smartCaptionTrack.activeCues,lines=[];for(var i=0;cues&&i<cues.length&&i<8;i++){var raw=String(cues[i].text||'').replace(/<[^>]*>/g,'');if(raw)lines.push(raw)}var line=lines.join('\\n');if(smartCaptionNode.textContent!==line)smartCaptionNode.textContent=line;smartCaptionNode.hidden=!line}catch(e){smartCaptionNode.hidden=true}}\n video.addEventListener('timeupdate',drawSmartCaption);video.addEventListener('seeking',function(){smartCaptionNode.hidden=true});\n function showSmartCaption(track){clearSmartCaption();try{track.mode='hidden';smartCaptionTrack=track;drawSmartCaption()}catch(e){try{track.mode='showing'}catch(ignore){}}}");
 one("state.disposeSubtitles=clearLocalSubtitle;","state.disposeSubtitles=function(){clearSmartCaption();clearLocalSubtitle();video.removeEventListener('timeupdate',drawSmartCaption)};");
 one("function disableSubtitles(){\n  var activeEngine","function disableSubtitles(){\n  clearSmartCaption();\n  var activeEngine");
 one("list.every(function(track){return track.mode!=='showing'})","list.every(function(track){return track.mode!=='showing'&&track!==smartCaptionTrack})");
 one("selected:track.mode==='showing',\n    select:function(){disableSubtitles();track.mode='showing'}","selected:track.mode==='showing'||track===smartCaptionTrack,\n    select:function(){disableSubtitles();showSmartCaption(track)}");
 one("if(!isLive&&window.FileReader&&window.URL&&URL.createObjectURL)options.push({name:'اختيار ملف ترجمة SRT / VTT',selected:false,select:localSubtitlePicker});","if(!isLive&&window.FileReader&&window.URL&&URL.createObjectURL)options.push({name:'اختيار ملف ترجمة SRT / VTT',selected:false,select:localSubtitlePicker});\n  if(!subs.length&&!list.length)options.push({name:'فحص مسارات الترجمة مجددًا',selected:false,select:function(){subtitleButton.click()}});");
 one("?'الترجمة':'لا توجد مسارات ترجمة في التشغيل الحالي',options,this)","?'الترجمة':'السيرفر لم يرسل مسارات ترجمة لهذا التشغيل',options,this)");
 css+='\nhtml[data-blofy-edition="smart-tv"] .smart-wait{animation:none!important;min-height:72px;font-size:19px;padding:24px;color:#cce5eb;background:#142330}\nhtml[data-blofy-edition="smart-tv"] .smart-caption-layer{position:absolute;z-index:198;left:8%;right:8%;bottom:25%;text-align:center;white-space:pre-line;font-family:Tahoma,Arial,sans-serif;font-size:27px;line-height:1.5;color:#fff;text-shadow:0 2px 3px #000,1px 1px 2px #000,-1px -1px 2px #000;pointer-events:none;direction:auto}\nhtml[data-blofy-edition="smart-tv"] .controls-hidden .smart-caption-layer{bottom:9%}\nhtml[data-blofy-edition="smart-tv"] video::cue{color:#fff;background:rgba(0,0,0,.75);font-size:120%}\n';
 html=html.replace(/2026\.11\.30\.smart\.5/g,'2026.11.30.smart.6');return {app,css,html};
};
const v6=smartV6(app,css,html);app=v6.app;css=v6.css;html=v6.html;
const smartV7=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V7 anchor '+a.slice(0,110));app=app.replace(a,b)}
 const helper=`// Vertical navigation stays in the active pane, with physical scroll fallback.
function smartNavPane(node){
 if(!node||!node.closest)return null;
 return node.closest('.pane-scroll,.poster-panel,.episode-list,.rail,.preview,.workspace')
}
function smartVerticalStep(node,code){
 var direction=code===40||code===34?1:-1;
 var p=node&&node.nodeType===1?node:document.getElementById('workspace');
 for(;p&&p.nodeType===1&&p!==document.body;p=p.parentNode){
  var style=window.getComputedStyle(p);
  if(!/auto|scroll/.test(style.overflowY))continue;
  var max=Math.max(0,p.scrollHeight-p.clientHeight),old=p.scrollTop;
  var next=Math.max(0,Math.min(max,old+direction*Math.max(100,Math.round(p.clientHeight*.65))));
  if(Math.abs(next-old)>1){p.scrollTop=next;scheduleSmartArt();return true}
 }
 return false
}
function smartNavScore(from,n,code,activePane){
 var dx=n.x-from.x,dy=n.y-from.y,vertical=code===38||code===40;
 if(code===37&&dx>=-3||code===39&&dx<=3||code===38&&dy>=-3||code===40&&dy<=3)return Infinity;
 if(vertical&&activePane&&smartNavPane(n.node)!==activePane)return Infinity;
 return (vertical?Math.abs(dy):Math.abs(dx))+(vertical?Math.abs(dx):Math.abs(dy))*2.7
}
function smartRequestNextPage(active){
 if(!active||['live','movie','series'].indexOf(S.route)<0)return false;
 var pane=smartNavPane(active),kind=S.route;
 if(!pane||!(pane.id==='channel-list'||pane.classList.contains('poster-panel')))return false;
 var listing=S.loaded[keyOf(kind,S.cat[kind]||'all')];
 if(!listing||!listing.hasMore)return false;
 if(listing.loadingMore)return true;
 var remaining=pane.scrollHeight-pane.scrollTop-pane.clientHeight;
 if(remaining>8)return false;
 loadMore(kind);return true
}
`;
 one("function directional(e){",helper+"function directional(e){");
 one(" if(code!==37&&code!==38&&code!==39&&code!==40)return;\n if(editable){"," if(S.route!=='player'&&!editable&&(code===33||code===34)){if(smartVerticalStep(document.activeElement,code)){e.preventDefault();return}}\n if(code!==37&&code!==38&&code!==39&&code!==40)return;\n if(editable){");
 one("if(preferred){preferred.focus();e.preventDefault()}return","if(preferred){preferred.focus();smartScrollFocused(preferred);e.preventDefault()}else if(S.route!=='player'&&(code===38||code===40)&&smartVerticalStep(document.getElementById('workspace'),code))e.preventDefault();return");
 one(" var best=null,score=1e9;\n for(var k=0;k<arr.length;k++){"," var best=null,score=1e9;\n var pane=S.route!=='player'&&(code===38||code===40)?smartNavPane(active):null;\n for(var k=0;k<arr.length;k++){");
 one("  var metric=primary+secondary*2.7;","  var metric=smartNavScore(from,n,code,pane);");
 one("  smartScrollFocused(best.node)\n  e.preventDefault()\n }\n}","  smartScrollFocused(best.node)\n  e.preventDefault()\n }else if(S.route!=='player'&&(code===38||code===40)){\n  if(smartVerticalStep(active,code)||(code===40&&smartRequestNextPage(active)))e.preventDefault();\n }\n}");
 css+='\n/* Fixed-height flex scrollers for pre-Grid SRAF browsers. */\nhtml[data-blofy-edition="smart-tv"] .app{height:100%;height:100vh;min-height:0;overflow:hidden}\nhtml[data-blofy-edition="smart-tv"] .app>.workspace{height:100%;min-height:0;box-sizing:border-box;overflow-y:auto;overflow-x:hidden;padding-bottom:48px}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog{height:calc(100vh - 120px);min-height:0;max-height:calc(100vh - 120px);overflow:hidden}\nhtml[data-blofy-edition="smart-tv"] .catalog .cat-rail,html[data-blofy-edition="smart-tv"] .catalog .channels{height:100%;min-height:0;box-sizing:border-box}\nhtml[data-blofy-edition="smart-tv"] .catalog .pane-scroll{flex:1 1 0;min-height:0;overflow-y:auto;overflow-x:hidden}\nhtml[data-blofy-edition="smart-tv"] .catalog .pane-head,html[data-blofy-edition="smart-tv"] .catalog .pane-bottom{flex:none}\nhtml[data-blofy-edition="smart-tv"] .catalog .poster-panel{height:100%;min-height:0;overflow-y:auto;overflow-x:hidden;box-sizing:border-box}\nhtml[data-blofy-edition="smart-tv"] .catalog .preview{min-height:0;overflow-y:auto}\nhtml[data-blofy-edition="smart-tv"] .h-scroll{flex-wrap:nowrap;overflow-x:auto;overflow-y:hidden}\n';
 html=html.replace(/2026\.11\.30\.smart\.6/g,'2026.11.30.smart.7');return {app,css,html};
};
const v7=smartV7(app,css,html);app=v7.app;css=v7.css;html=v7.html;
const smartV8=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V8 anchor '+a.slice(0,130));app=app.replace(a,b)}
 one("var target=new URL('/',window.location.origin);\n  target.searchParams.set('shell','2026.11.28.56.0.3');\n  target.searchParams.set('refresh',String(Date.now()));\n  try{window.location.replace(target.href)}catch(e){window.location.reload()}","var target='/'+smartRefreshQuery(Date.now());\n  try{window.location.replace(target)}catch(e){window.location.reload()}");
 one("function settingsScreen(){","function smartRefreshQuery(now){return '?shell=2026.11.30.smart.8&refresh='+encodeURIComponent(String(now))}\nfunction settingsScreen(){");
 one("BLOFY STREAM · 2026.11.28.56.0.3","BLOFY STREAM Smart TV · V8");
 one("'<p class=\"customer-version\">","'<section class=\"customer-setting-group\"><h3>الريموت والتوافق</h3><button class=\"customer-setting-row\" id=\"smart-remote-test\">اختبار أزرار الريموت <span>‹</span></button><div id=\"smart-remote-panel\" hidden><p>اضغط الأسهم وOK، أو حرّك المؤشر. يعرض الاختبار ما يستقبله الموقع من المتصفح فقط.</p><div id=\"smart-remote-result\" role=\"status\">بانتظار أول زر…</div><button class=\"btn secondary\" id=\"smart-remote-close\">إنهاء الاختبار</button></div></section>'+\n '<p class=\"customer-version\">");
 one("var switchButton=document.getElementById('switch-saved-login');","var testButton=document.getElementById('smart-remote-test'),testPanel=document.getElementById('smart-remote-panel'),testClose=document.getElementById('smart-remote-close');\n if(testButton&&testPanel&&testClose){testButton.onclick=function(){testPanel.hidden=false;document.getElementById('smart-remote-result').textContent='بانتظار أول زر…';testClose.focus();smartScrollFocused(testClose)};testClose.onclick=function(){testPanel.hidden=true;testButton.focus()}}\n var switchButton=document.getElementById('switch-saved-login');");
 one("function directional(e){\n var code=",`function smartRemoteResult(code,key){var names={13:'OK',37:'يسار',38:'أعلى',39:'يمين',40:'أسفل',461:'رجوع',10009:'رجوع',27:'رجوع',415:'تشغيل',19:'إيقاف مؤقت',179:'تشغيل / إيقاف مؤقت',412:'ترجيع',417:'تقديم',427:'القناة التالية',428:'القناة السابقة'};return (names[code]||String(key||'زر آخر').slice(0,40))+' · '+String(code||0)}
var smartMouseNoticeAt=0;
document.addEventListener('mousemove',function(){var panel=document.getElementById('smart-remote-panel'),result=document.getElementById('smart-remote-result'),now=Date.now();if(panel&&!panel.hidden&&result&&now-smartMouseNoticeAt>500){smartMouseNoticeAt=now;result.textContent='وصلت حركة مؤشر الماوس إلى الموقع'}},false);
function directional(e){
 var code=`);
 one(" var editable=e.target&&((e.target.tagName==='INPUT'"," var testPanel=document.getElementById('smart-remote-panel');\n if(S.route==='settings'&&testPanel&&!testPanel.hidden){var result=document.getElementById('smart-remote-result');if(result)result.textContent=smartRemoteResult(code,e.key);if(code===27||code===461||code===10009||code===8){testPanel.hidden=true;var trigger=document.getElementById('smart-remote-test');if(trigger)trigger.focus();e.preventDefault();return}if(code===13||code>=37&&code<=40){e.preventDefault();return}}\n var editable=e.target&&((e.target.tagName==='INPUT'");
 // Never start a preview video as part of catalog construction.
 one('id="live-video" playsinline webkit-playsinline autoplay muted preload="auto"','id="live-video" playsinline webkit-playsinline muted preload="none"');
 one(" },450)\n}\nfunction applyPreviewAudio"," },900)\n}\nfunction applyPreviewAudio");
 // If page requests disable the focused more button, move to the newly added item once.
 one("if(btn){btn.disabled=true;btn.textContent='جار تحميل المزيد…'}","var smartMoreFocused=!!(btn&&document.activeElement===btn),smartPageEpoch=S.accountEpoch;\n if(btn){btn.disabled=true;btn.textContent='جار تحميل المزيد…'}");
 one("  if(btn){btn.disabled=!listing.hasMore;btn.textContent=listing.hasMore?'عرض المزيد':'تم عرض المحتوى'}\n })","  if(btn){btn.disabled=!listing.hasMore;btn.textContent=listing.hasMore?'عرض المزيد':'تم عرض المحتوى'}\n  if(smartMoreFocused&&smartPageEpoch===S.accountEpoch&&next.length&&(document.activeElement===document.body||document.activeElement===btn)){\n   var firstKey=itemId(next[0],kind),freshNodes=list.querySelectorAll(kind==='live'?'[data-channel]':'[data-details]');\n   for(var i=0;i<freshNodes.length;i++)if(freshNodes[i].getAttribute(kind==='live'?'data-channel':'data-details')===(kind==='live'?firstKey:kind+':'+firstKey)){freshNodes[i].focus();smartScrollFocused(freshNodes[i]);break}\n  }\n  scheduleSmartArt()\n })");
 // Explicit cleanup avoids keeping a stale loading request alive while video errors are displayed.
 one("if(!alive()||!detail||!detail.fatal)return;\n    var status=Number(detail.response&&detail.response.code||detail.networkDetails&&detail.networkDetails.status||0);\n    diagnose(kind,'hls_error','video',0);","if(!alive()||rec.pendingRecovery||!detail||!detail.fatal)return;\n    var status=Number(detail.response&&detail.response.code||detail.networkDetails&&detail.networkDetails.status||0);\n    diagnose(kind,'hls_error','video',0);");
 css+='\nhtml[data-blofy-edition="smart-tv"] #smart-remote-panel{background:#192b37;color:#fff;padding:16px;border:1px solid #45616c;font-size:18px;line-height:1.6}\nhtml[data-blofy-edition="smart-tv"] #smart-remote-result{background:#101b26;color:#54ded0;padding:15px;margin:12px 0;font-size:23px;min-height:45px}\nhtml[data-blofy-edition="smart-tv"] .workspace::-webkit-scrollbar,html[data-blofy-edition="smart-tv"] .pane-scroll::-webkit-scrollbar,html[data-blofy-edition="smart-tv"] .poster-panel::-webkit-scrollbar{display:block;width:8px;height:8px}\nhtml[data-blofy-edition="smart-tv"] .workspace::-webkit-scrollbar-thumb,html[data-blofy-edition="smart-tv"] .pane-scroll::-webkit-scrollbar-thumb,html[data-blofy-edition="smart-tv"] .poster-panel::-webkit-scrollbar-thumb{background:#45616c;border-radius:4px}\n';
 html=html.replace(/2026\.11\.30\.smart\.7/g,'2026.11.30.smart.8');return {app,css,html};
};
const v8=smartV8(app,css,html);app=v8.app;css=v8.css;html=v8.html;
const smartV9=function(app,css,html){
 function one(s,a,b){if(s.split(a).length!==2)throw Error('V9 anchor '+a.slice(0,115));return s.replace(a,b)}
 const start=app.indexOf("function playHls("),end=app.indexOf("function playFullVod(",start);let p=app.slice(start,end);
 const helper="function smartLiveAdmission(status,reason,attempt){\n if(status===200)return 'play';\n if(status===400||status===401||status===403)return 'denied';\n if(status===503&&reason==='live_source_channel_limit')return 'quota';\n if(status===404||status===410||status===503&&liveSessionTerminalReason(reason))return 'retired';\n return attempt>=3?'fail':'retry'\n}\n";
 let lo=p.indexOf("  if(record.recoveryAttempt>=4){\n   // Allow a struggling source"),hi=p.indexOf("\n  playerStatus('جار استعادة القناة",lo);if(lo<0||hi<0)throw Error('cooldown section');
 p=p.slice(0,lo)+"  if(record.recoveryAttempt>=4){\n   playerStatus('تعذر استعادة البث. اضغط إعادة المحاولة لتشغيل القناة.',true);\n   var retryButton=document.getElementById('player-retry');if(retryButton)try{retryButton.focus()}catch(e){}\n   return\n  }"+p.slice(hi);
 p=one(p,"  video.src=manifest;try{var p=video.play();if(p&&p.catch)p.catch(handleLivePlayRejection)}catch(e){}return\n }\n loadHls",`  if(String(navigator.userAgent||'').indexOf('SRAF/')>=0){
   var smartAttempt=0;
   function smartOpenManifest(){
    record.originTimer=null;
    if(!alive()||!video.isConnected)return;
    if(document.hidden||navigator.onLine===false||!preview&&S.playerView&&S.playerView.userPaused){
     record.originTimer=setTimeout(smartOpenManifest,3000);return
    }
    api('GET',manifest,null,function(st,body){
     if(!alive()||record.reconnecting||!video.isConnected)return;
     if(document.hidden||navigator.onLine===false||!preview&&S.playerView&&S.playerView.userPaused){record.originTimer=setTimeout(smartOpenManifest,3000);return}
     var decision=smartLiveAdmission(st,body&&body.error,smartAttempt);
     if(decision==='play'){
      record.startupTimer=setTimeout(startupCheck,35000);
      video.setAttribute('crossorigin','use-credentials');
      video.src=window.location.protocol+'//'+window.location.host+manifest;
      try{var play=video.play();if(play&&play.catch)play.catch(handleLivePlayRejection)}catch(e){recoverConnection()}
      return
     }
     if(decision==='quota'){showSourceQuota();return}
     if(decision==='retired'&&record.recoveryAttempt<2){record.originTimer=setTimeout(function(){if(alive())recoverConnection()},5000);return}
     if(decision==='denied'||decision==='fail'||decision==='retired'){
      var msg=decision==='denied'?'تعذر تفويض القناة. تحقق من الاشتراك وأعد المحاولة.':'القناة غير متاحة الآن. أعد المحاولة.';
      if(preview)status(msg);else playerStatus(msg,true);return
     }
     record.originTimer=setTimeout(smartOpenManifest,liveSessionRetryDelay(smartAttempt++,0))
    })
   }
   if(record.startupTimer){clearTimeout(record.startupTimer);record.startupTimer=null}
   smartOpenManifest();return
  }
  video.src=manifest;try{var p=video.play();if(p&&p.catch)p.catch(handleLivePlayRejection)}catch(e){}return
 }
 loadHls`);
 app=app.slice(0,start)+helper+p+app.slice(end);
 app=one(app,"2026.11.30.smart.8&refresh=","2026.11.30.smart.9&refresh=");
 app=one(app,"BLOFY STREAM Smart TV · V8","BLOFY STREAM Smart TV · V9");
 html=html.replace(/2026\.11\.30\.smart\.8/g,'2026.11.30.smart.9');
 return {app,css,html};
};
const v9=smartV9(app,css,html);app=v9.app;css=v9.css;html=v9.html;
const smartV10=function(app,css,html){
 function one(s,a,b){if(s.split(a).length!==2)throw Error('V10 anchor '+a.slice(0,115));return s.replace(a,b)}
 const helper=`function cancelSmartPreflight(record){
 if(!record||!record.smartPreflight)return;
 var ticket=record.smartPreflight;record.smartPreflight=null;ticket.cancelled=true;
 if(ticket.xhr)try{ticket.xhr.abort()}catch(e){}
}
function smartPreflight(record,endpoint,done){
 cancelSmartPreflight(record);
 var ticket={cancelled:false,xhr:null};record.smartPreflight=ticket;
 ticket.xhr=api('GET',endpoint,null,function(status,body){
  if(ticket.cancelled||record.smartPreflight!==ticket)return;
  record.smartPreflight=null;done(status,body)
 });
}
`;
 app=one(app,"function stopPlayback(sendStop){",helper+"function stopPlayback(sendStop){");
 app=one(app,"if(!S.play)return;var old=S.play;S.play=null;","if(!S.play)return;var old=S.play;S.play=null;\n cancelSmartPreflight(old);");
 app=one(app,"    api('GET',manifest,null,function(st,body){","    smartPreflight(record,manifest,function(st,body){");
 app=one(app,"  api('GET',playlist,null,function(st){","  smartPreflight(rec,playlist,function(st){");
 app=one(app,"  api('GET',manifest,null,function(st){","  smartPreflight(rec,manifest,function(st){");
 app=one(app,"  rec.pendingRecovery=true;\n  video.onerror=null;video.onwaiting=null;video.onstalled=null;","  rec.pendingRecovery=true;cancelSmartPreflight(rec);\n  video.onerror=null;video.onwaiting=null;video.onstalled=null;");
 app=one(app,"  rec.failed=true;\n  if(rec.timer)clearTimeout(rec.timer);","  rec.failed=true;cancelSmartPreflight(rec);\n  if(rec.timer)clearTimeout(rec.timer);");
 app=one(app,"2026.11.30.smart.9&refresh=","2026.11.30.smart.10&refresh=");
 app=one(app,"BLOFY STREAM Smart TV · V9","BLOFY STREAM Smart TV · V10");
 html=html.replace(/2026\.11\.30\.smart\.9/g,'2026.11.30.smart.10');
 return {app,css,html}
};
const v10=smartV10(app,css,html);app=v10.app;css=v10.css;html=v10.html;
const smartV11=function(app,css,html){
 function one(s,a,b){if(s.split(a).length!==2)throw Error('V11 anchor '+a.slice(0,120));return s.replace(a,b)}
 const helper=`function smartTrackName(label,language,index,kind){
 var lang=String(language||'').trim().toLowerCase(),name=String(label||'').trim();
 var names={ar:'العربية',ara:'العربية',en:'الإنجليزية',eng:'الإنجليزية',fr:'الفرنسية',fra:'الفرنسية',fre:'الفرنسية',es:'الإسبانية',spa:'الإسبانية',tr:'التركية',tur:'التركية',fa:'الفارسية',fas:'الفارسية',per:'الفارسية',hi:'الهندية',hin:'الهندية',ur:'الأردية',urd:'الأردية',de:'الألمانية',deu:'الألمانية',ger:'الألمانية'};
 var readable=names[lang]||names[lang.split('-')[0]]||lang;
 if(name&&name.toLowerCase()!==lang)return name+(readable?' • '+readable:'');
 return readable||((kind==='audio'?'المسار الصوتي ':'الترجمة ')+(index+1))
}
function smartCueText(cue){
 try{if(cue&&typeof cue.getCueAsHTML==='function'){var node=cue.getCueAsHTML();if(node&&typeof node.textContent==='string')return node.textContent}}catch(e){}
 return String(cue&&cue.text||'').replace(/<[^>]*>/g,'').replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&nbsp;/g,' ').replace(/&amp;/g,'&')
}
`;
 app=one(app,"function subtitleTrackLabel(",helper+"function subtitleTrackLabel(");
 app=one(app,"if(tracks&&tracks.length>1){","if(tracks&&tracks.length>0){");
 app=one(app,"track.label||track.language||('المسار الصوتي '+(index+1))","smartTrackName(track.label,track.language,index,'audio')");
 app=one(app,"engine&&engine.audioTracks&&engine.audioTracks.length>1","engine&&engine.audioTracks&&engine.audioTracks.length>0");
 app=one(app,"track.name||track.lang||('المسار الصوتي '+(index+1))","smartTrackName(track.name,track.lang,index,'audio')");
 app=one(app,"if(!isLive){showPlayerChoices('المسارات الصوتية',options,this);return}","if(!isLive){if(!options.length)options.push({name:'الصوت الحالي للفيلم',selected:true,select:function(){}});showPlayerChoices('المسارات الصوتية',options,this);return}");
 app=one(app,"var raw=String(cues[i].text||'').replace(/<[^>]*>/g,'');","var raw=smartCueText(cues[i]);");
 app=one(app,"video.addEventListener('timeupdate',drawSmartCaption);video.addEventListener('seeking',function(){smartCaptionNode.hidden=true});","function smartCaptionSeek(){smartCaptionNode.hidden=true;smartCaptionNode.textContent=''}\n video.addEventListener('timeupdate',drawSmartCaption);video.addEventListener('seeking',smartCaptionSeek);video.addEventListener('seeked',drawSmartCaption);");
 app=one(app,"video.removeEventListener('timeupdate',drawSmartCaption)};","video.removeEventListener('timeupdate',drawSmartCaption);video.removeEventListener('seeking',smartCaptionSeek);video.removeEventListener('seeked',drawSmartCaption)};");
 app=one(app,"try{localSubtitle.element.track.mode='disabled';localSubtitle.element.remove();URL.revokeObjectURL(localSubtitle.url)}catch(e){}","try{localSubtitle.element.track.mode='disabled';if(localSubtitle.element.parentNode)localSubtitle.element.parentNode.removeChild(localSubtitle.element)}catch(e){}\n  try{URL.revokeObjectURL(localSubtitle.url)}catch(e){}");
 app=one(app,"track.onload=function(){if(localSubtitle===chosen&&S.playerView===state)try{track.track.mode='showing'}catch(e){}};","track.onload=function(){if(localSubtitle===chosen&&S.playerView===state)showSmartCaption(track.track)};");
 app=one(app,"video.appendChild(track);try{track.track.mode='showing'}catch(e){}","video.appendChild(track);showSmartCaption(track.track)");
 app=one(app,"subtitleTrackLabel(track.name,track.lang,index)","smartTrackName(track.name,track.lang,index,'subtitle')");
 app=one(app,"subtitleTrackLabel(track.label,track.language,index)","smartTrackName(track.label,track.language,index,'subtitle')");
 app=one(app,"2026.11.30.smart.10&refresh=","2026.11.30.smart.11&refresh=");
 app=one(app,"BLOFY STREAM Smart TV · V10","BLOFY STREAM Smart TV · V11");
 css+='\nhtml[data-blofy-edition="smart-tv"] .smart-caption-layer{direction:rtl;unicode-bidi:plaintext;overflow-wrap:break-word;max-height:35%;overflow:hidden}\n';
 html=html.replace(/2026\.11\.30\.smart\.10/g,'2026.11.30.smart.11');
 return {app,css,html};
};
const v11=smartV11(app,css,html);app=v11.app;css=v11.css;html=v11.html;
const smartV12=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V12 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartLiteMode(){
 try{var value=localStorage.getItem('blofy_smart_lite_v1');if(value==='1'||value==='0')return value==='1'}catch(e){}
 return String(navigator.userAgent||'').indexOf('SRAF/')>=0
}
function smartApplyLite(){document.documentElement.setAttribute('data-smart-lite',smartLiteMode()?'1':'0')}
smartApplyLite();
`;
 one("function safeImg(pic,cls){",helper+"function safeImg(pic,cls){\n if(smartLiteMode())return '';");
 one("function pumpSmartArt(){\n if(S.route==='player'||document.hidden)return;","function pumpSmartArt(){\n for(var i=smartArtActive.length-1;i>=0;i--)if(S.route==='player'||smartLiteMode()||!smartArtActive[i].node.isConnected)smartArtActive[i].finish(true);\n if(S.route==='player'||document.hidden||smartLiteMode())return;");
 one("function scheduleSmartArt(){\n if(smartArtTimer!==null)return;","function scheduleSmartArt(){\n if(smartArtTimer!==null)return;\n if(smartLiteMode()&&!smartArtActive.length)return;");
 one("function enrichPosters(kind,source,force){","function enrichPosters(kind,source,force){\n if(smartLiteMode())return;");
 one("target.innerHTML=hero+watch+shelfMovies+shelfSeries+shortcuts;","target.innerHTML=smartLiteMode()?shortcuts+watch+shelfMovies+shelfSeries:hero+watch+shelfMovies+shelfSeries+shortcuts;");
 one("['movie','series'].forEach(function(kind){if(!S.cats[kind])categories(kind,function(){if(S.route==='home')refreshPosterCategories(kind)})})","if(!smartLiteMode())['movie','series'].forEach(function(kind){if(!S.cats[kind])categories(kind,function(){if(S.route==='home')refreshPosterCategories(kind)})})");
 one("pageRequest(kind,cat,0,36,function(st,r){","pageRequest(kind,cat,0,smartLiteMode()?20:36,function(st,r){");
 one("pageRequest(kind,cat,listing.nextOffset||listing.items.length,36,function(st,result){","pageRequest(kind,cat,listing.nextOffset||listing.items.length,smartLiteMode()?20:36,function(st,result){");
 one('id="preview-empty"><span>◉</span>','id="preview-empty">المعاينة اختيارية');
 one('id="live-video" playsinline webkit-playsinline muted preload="none"','id="live-video" hidden playsinline webkit-playsinline muted preload="none"');
 one("if(empty)empty.style.display='none';\n // Never start the next live FFmpeg session","if(empty)empty.style.display='none';\n video.hidden=false;\n // Never start the next live FFmpeg session");
 one("'<section class=\"customer-setting-group\"><h3>الريموت والتوافق</h3>","'<section class=\"customer-setting-group\"><h3>الأداء</h3><button class=\"customer-setting-row\" id=\"smart-lite-toggle\">الوضع الخفيف <span id=\"smart-lite-label\">'+(smartLiteMode()?'مفعّل':'متوقف')+'</span></button><p class=\"customer-setting-feedback\">يقلل الصور والطلبات على التلفزيونات القديمة، دون تغيير جودة الفيديو.</p></section>'+\n '<section class=\"customer-setting-group\"><h3>الريموت والتوافق</h3>");
 one("var testButton=document.getElementById('smart-remote-test')","var liteToggle=document.getElementById('smart-lite-toggle');if(liteToggle)liteToggle.onclick=function(){try{localStorage.setItem('blofy_smart_lite_v1',smartLiteMode()?'0':'1')}catch(e){return}smartApplyLite();document.getElementById('smart-lite-label').textContent=smartLiteMode()?'مفعّل':'متوقف';scheduleSmartArt()};\n var testButton=document.getElementById('smart-remote-test')");
 one("2026.11.30.smart.11&refresh=","2026.11.30.smart.12&refresh=");
 one("BLOFY STREAM Smart TV · V11","BLOFY STREAM Smart TV · V12");
 css+='\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] *{font-family:Tahoma,Arial,sans-serif!important;box-shadow:none!important;text-shadow:none!important;animation:none!important;transition:none!important}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .smart-caption-layer{text-shadow:0 2px 3px #000!important}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .poster-art{background:#192b37!important}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .h-scroll .poster-art{height:90px}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .poster-grid .poster-art,html[data-blofy-edition="smart-tv"][data-smart-lite="1"] .search-result-grid .poster-art{height:100px;padding-top:0}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .poster-art .no-poster{top:12px;max-height:75px;display:block}\nhtml[data-blofy-edition="smart-tv"] #live-video[hidden]{display:none!important}\nhtml[data-blofy-edition="smart-tv"] .preview-empty span{display:none!important}\n';
 html=html.replace(/2026\.11\.30\.smart\.11/g,'2026.11.30.smart.12');return {app,css,html}
};
const v12=smartV12(app,css,html);app=v12.app;css=v12.css;html=v12.html;
const smartV13=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V13 anchor '+a.slice(0,120));app=app.replace(a,b)}
 one("function smartLiteMode(){\n try{var value=localStorage.getItem('blofy_smart_lite_v1');if(value==='1'||value==='0')return value==='1'}catch(e){}\n return String(navigator.userAgent||'').indexOf('SRAF/')>=0\n}","var smartLiteCached=null;\nfunction smartLiteMode(){\n if(smartLiteCached!==null)return smartLiteCached;\n try{var value=localStorage.getItem('blofy_smart_lite_v1');if(value==='1'||value==='0')return smartLiteCached=value==='1'}catch(e){}\n return smartLiteCached=String(navigator.userAgent||'').indexOf('SRAF/')>=0\n}\nfunction smartSetLite(value){smartLiteCached=!!value;try{localStorage.setItem('blofy_smart_lite_v1',value?'1':'0')}catch(e){}smartApplyLite()}");
 one("try{localStorage.setItem('blofy_smart_lite_v1',smartLiteMode()?'0':'1')}catch(e){return}smartApplyLite();","smartSetLite(!smartLiteMode());");
 one("var hadScreen=!!target.querySelector('.home-hero');","var hadScreen=!!target.querySelector('.home-hero,.story-row');");
 one("target.innerHTML=smartLiteMode()?shortcuts+watch+shelfMovies+shelfSeries:hero+watch+shelfMovies+shelfSeries+shortcuts;","target.innerHTML=smartLiteMode()?shortcuts+watch:hero+watch+shelfMovies+shelfSeries+shortcuts;");
 one(" draw();\n if(!movies)getListing('movie','all',function(st,d){movies=d||{items:[]};draw()});"," draw();\n if(smartLiteMode())return;\n if(!movies)getListing('movie','all',function(st,d){movies=d||{items:[]};draw()});");
 one("var nodes=document.querySelectorAll('button:not([disabled]),input:not([disabled]),a[href],select:not([disabled]),[tabindex]:not([tabindex=\"-1\"])'),arr=[];","var active=document.activeElement,navPane=S.route!=='player'&&(code===38||code===40)?smartNavPane(active):null;\n var navRoot=navPane&&navPane!==active?navPane:document;\n var nodes=navRoot.querySelectorAll('button:not([disabled]),input:not([disabled]),a[href],select:not([disabled]),[tabindex]:not([tabindex=\"-1\"])'),arr=[];");
 one(" var active=document.activeElement,from=null;\n for(var j=0;j<arr.length;j++)"," var from=null;\n for(var j=0;j<arr.length;j++)");
 one(" var pane=S.route!=='player'&&(code===38||code===40)?smartNavPane(active):null;"," var pane=navPane;");
 one("if(!rec.failed&&!rec.pendingRecovery&&state.duration>=120&&state.duration<=21600&&state.mode==='vodhls'){","if(!smartLiteMode()&&!rec.failed&&!rec.pendingRecovery&&state.duration>=120&&state.duration<=21600&&state.mode==='vodhls'){");
 one("if(state.duration>=120&&state.duration<=21600&&state.mode==='vodhls')startVod(realPos());","if(!smartLiteMode()&&state.duration>=120&&state.duration<=21600&&state.mode==='vodhls')startVod(realPos());");
 one("يقلل الصور والطلبات على التلفزيونات القديمة، دون تغيير جودة الفيديو.","يعرض الرئيسية المختصرة ويؤجل تحميل المكتبة إلى فتح القسم، دون تغيير جودة الفيديو.");
 one("اختبار أزرار الريموت <span>‹</span></button><div id=\"smart-remote-panel\"","اختبار أزرار الريموت <span>‹</span></button><a class=\"customer-setting-row\" href=\"/smart-browser-check\">اختبار دائرة المتصفح <span>‹</span></a><div id=\"smart-remote-panel\"");
 one("2026.11.30.smart.12&refresh=","2026.11.30.smart.13&refresh=");
 one("BLOFY STREAM Smart TV · V12","BLOFY STREAM Smart TV · V13");
 css+='\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .story-row{display:flex;flex-wrap:wrap;gap:0}\nhtml[data-blofy-edition="smart-tv"][data-smart-lite="1"] .story{flex:1 1 30%;margin:5px;min-height:84px}\nhtml[data-blofy-edition="smart-tv"] a.customer-setting-row{display:block;text-decoration:none;color:inherit;box-sizing:border-box}\n';
 html=html.replace(/2026\.11\.30\.smart\.12/g,'2026.11.30.smart.13');return {app,css,html}
};
const v13=smartV13(app,css,html);app=v13.app;css=v13.css;html=v13.html;
const smartV14=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V14 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartListTarget(items,active,step){
 var index=Array.prototype.indexOf.call(items,active);
 if(!items.length)return null;
 if(index<0)return items[step<0?items.length-1:0];
 var next=index+step;return next>=0&&next<items.length?items[next]:null
}
function smartListFocus(target){
 if(!target)return false;
 try{target.focus()}catch(e){return false}
 smartScrollFocused(target);return true
}
function smartCatalogRemote(code,active){
 if(['live','movie','series'].indexOf(S.route)<0||!active||!active.closest)return false;
 var cat=active.closest('.cat-rail'),channels=active.closest('.channels'),poster=active.closest('.poster-panel'),preview=active.closest('.preview');
 var cats=document.querySelector('.cat-rail .pane-scroll'),list=document.getElementById('channel-list');
 var content=list||document.querySelector('.poster-panel');
 function selected(root,selector){return root&&(root.querySelector(selector+'.selected')||root.querySelector(selector))}
 if(code===38||code===40){
  var root=cat?cats:channels?list:null,selector=cat?'[data-cat]':'[data-channel]';
  if(!root)return false;
  var items=root.querySelectorAll(selector),target=smartListTarget(items,active,code===40?1:-1);
  if(target)return smartListFocus(target);
  if(code===40&&channels&&smartRequestNextPage(active))return true;
  if(code===38&&items.length&&active===items[0]){var toolbar=document.querySelector('.catalog-home');if(toolbar)return smartListFocus(toolbar)}
  return true
 }
 if(code===37&&cat)return smartListFocus(selected(content,list?'[data-channel]':'[data-details]'));
 if(code===39&&(channels||poster))return smartListFocus(selected(cats,'[data-cat]'));
 if(code===37&&channels){var play=document.querySelector('[data-preview-play]');return smartListFocus(play)}
 if(code===39&&preview)return smartListFocus(selected(list,'[data-channel]'));
 if(code===40&&active.closest('.toolbar'))return smartListFocus(selected(cats,'[data-cat]'));
 return false
}
`;
 one("function directional(e){",helper+"function directional(e){");
 one(" var active=document.activeElement,navPane=S.route!=='player'"," if(!editable&&smartCatalogRemote(code,document.activeElement)){e.preventDefault();return}\n var active=document.activeElement,navPane=S.route!=='player'");
 // Explicit page buttons for pointer-only browsers, independent of scrollbar support.
 one("'<div class=\"pane-scroll\"><button class=\"cat-item ","'<div class=\"pane-scroll smart-cat-scroll\"><button class=\"cat-item ");
 one(" '</div></aside>'\n}\nfunction currentListing()"," '</div><div class=\"smart-cat-page\"><button type=\"button\" class=\"btn secondary\" data-smart-cat-page=\"-1\">▲</button><button type=\"button\" class=\"btn secondary\" data-smart-cat-page=\"1\">▼</button></div></aside>'\n}\nfunction currentListing()");
 one("function clickHandler(event){\n var node=event.target;","function clickHandler(event){\n var pageButton=event.target&&event.target.closest&&event.target.closest('[data-smart-cat-page]');\n if(pageButton){var scroll=document.querySelector('.smart-cat-scroll');if(scroll){var delta=Number(pageButton.getAttribute('data-smart-cat-page'));scroll.scrollTop=Math.max(0,Math.min(scroll.scrollHeight-scroll.clientHeight,scroll.scrollTop+delta*Math.max(80,scroll.clientHeight-50)));scheduleSmartArt()}return}\n var node=event.target;");
 // A focused channel selects its metadata immediately; actual opening is debounced and serialized.
 one("function selectChannel(id,activate,explicit){\n activate=false;","function selectChannel(id,activate,explicit){");
 one("},350)\n }\n}\nfunction decodeEpgField","},1000)\n }\n}\nfunction decodeEpgField");
 one("if(desc)desc.textContent='OK لتشغيل القناة • المعاينة اختيارية';","if(desc)desc.textContent='OK لملء الشاشة • المعاينة عند الوقوف على القناة';");
 one("    if(id===S.selected)return;\n    S.previewFocusTimer=setTimeout(function(){\n     S.previewFocusTimer=null;\n     if(S.route==='live'&&channelList.isConnected&&channelList.contains(document.activeElement)&&!(S.play&&S.play.preview))selectChannel(id,false,false)\n    },380)","    if(S.autoPreviewTimer){clearTimeout(S.autoPreviewTimer);S.autoPreviewTimer=null}\n    selectChannel(id,false,false);\n    S.previewFocusTimer=setTimeout(function(){\n     S.previewFocusTimer=null;\n     if(S.route==='live'&&channelList.isConnected&&channelList.contains(document.activeElement)&&String(S.selected)===id){var item=findItem('live',id);if(item)beginPreview(item)}\n    },1000)");
 one("  var selected=findItem('live',S.selected)||source[0];","  var selected=source.filter(function(x){return itemId(x,'live')===String(S.selected)})[0]||source[0];");
 one("   S.selected=itemId(next,'live');\n   selectChannel(S.selected,false,false)","   var nextId=itemId(next,'live'),wasPreview=!!(S.play&&S.play.preview);\n   selectChannel(nextId,false,false);\n   if(wasPreview)beginPreview(next)");
 one("if(empty)empty.style.display='none';\n video.hidden=false;","if(empty)empty.style.display='none';\n video.hidden=false;video.removeAttribute('hidden');video.style.display='block';video.preload='auto';");
 one("if(box)box.textContent='';\n applyPreviewAudio(video,!!S.previewAudioEnabled);","if(box)renderPlaybackNotice(box,'جار تشغيل المعاينة…','transport');\n applyPreviewAudio(video,!!S.previewAudioEnabled);");
 one("الدقة المعروضة: جار قراءة معلومات الفيديو…</p>","الدقة تظهر بعد تشغيل القناة</p>");
 one("2026.11.30.smart.13&refresh=","2026.11.30.smart.14&refresh=");
 one("BLOFY STREAM Smart TV · V13","BLOFY STREAM Smart TV · V14");
 css+='\n/* Explicit scroll geometry for Chrome 47: avoid flex shrink of scroll rows. */\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog{display:flex!important;flex-direction:row!important;flex-wrap:nowrap!important;align-items:stretch!important;height:calc(100vh - 115px)!important;max-height:none!important;min-height:230px!important}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .cat-rail,html[data-blofy-edition="smart-tv"] .catalog-app .catalog .channels{display:block!important;position:relative!important;overflow:hidden!important;height:100%!important;min-height:0!important}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .cat-rail .pane-head,html[data-blofy-edition="smart-tv"] .catalog-app .catalog .channels .pane-head{position:absolute;top:0;left:0;right:0;height:58px;box-sizing:border-box;padding:8px 10px}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .cat-rail .pane-scroll,html[data-blofy-edition="smart-tv"] .catalog-app .catalog .channels .pane-scroll{position:absolute!important;top:58px!important;bottom:52px!important;left:0!important;right:0!important;display:block!important;overflow-y:auto!important;overflow-x:hidden!important;max-height:none!important;height:auto!important;padding:0!important}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .cat-item,html[data-blofy-edition="smart-tv"] .catalog-app .catalog .channel-item{box-sizing:border-box;min-height:54px;flex:none!important;width:100%;white-space:normal;text-align:right}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .cat-item{display:block!important;font-size:17px;padding:10px}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .pane-bottom,html[data-blofy-edition="smart-tv"] .smart-cat-page{position:absolute;left:0;right:0;bottom:0;height:52px;box-sizing:border-box;padding:5px 8px;background:#142330}\nhtml[data-blofy-edition="smart-tv"] .smart-cat-page button{width:47%;height:40px;margin:0 1%;padding:3px;font-size:18px}\nhtml[data-blofy-edition="smart-tv"] .catalog-app .catalog .preview-video-wrap{display:block!important;position:relative!important;flex:none!important;height:200px;min-height:160px;background:#000}\nhtml[data-blofy-edition="smart-tv"] #live-video:not([hidden]){display:block!important;position:absolute!important;top:0;left:0;width:100%;height:100%}\nhtml[data-blofy-edition="smart-tv"] .remote-focus,html[data-blofy-edition="smart-tv"] button:focus{outline:3px solid #54ded0!important;outline-offset:-3px;background-color:#214550!important}\n';
 html=html.replace(/2026\.11\.30\.smart\.13/g,'2026.11.30.smart.14');return {app,css,html};
};
const v14=smartV14(app,css,html);app=v14.app;css=v14.css;html=v14.html;
const smartV141=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V14.1 anchor '+a.slice(0,120));app=app.replace(a,b)}
 one("if(code===38||code===40){\n  var root=cat?cats:channels?list:null","if(code===40&&active.closest('.toolbar'))return smartListFocus(selected(cats,'[data-cat]'));\n if(code===38||code===40){\n  var root=cat?cats:channels?list:null");
 one(" if(code===40&&active.closest('.toolbar'))return smartListFocus(selected(cats,'[data-cat]'));\n return false\n}\nfunction directional"," return false\n}\nfunction directional");
 one("target=root.querySelector('.cat-item.selected,.detail-actions .btn,.hero-actions .btn,.poster,.channel-item,.story,.episode-row,.btn:not([disabled])')","target=root.querySelector('.cat-item.selected')||root.querySelector('.detail-actions .btn,.hero-actions .btn,.poster,.channel-item,.story,.episode-row,.btn:not([disabled])')");
 one("if(code===40&&channels&&smartRequestNextPage(active))return true;","if(code===40&&channels){if(smartRequestNextPage(active))return true;var more=channels.querySelector('[data-more]:not([disabled])');if(more&&active!==more)return smartListFocus(more)}");
 // Do not force navigation back to the first channel when the more button is pressed.
 one("var items=root.querySelectorAll(selector),target=smartListTarget(items,active,code===40?1:-1);","var items=root.querySelectorAll(selector);if(channels&&active.hasAttribute('data-more'))return code===38?smartListFocus(items[items.length-1]):true;\n  var target=smartListTarget(items,active,code===40?1:-1);");
 one("2026.11.30.smart.14&refresh=","2026.11.30.smart.14.1&refresh=");
 one("BLOFY STREAM Smart TV · V14","BLOFY STREAM Smart TV · V14.1");
 html=html.replace(/2026\.11\.30\.smart\.14/g,'2026.11.30.smart.14.1');return {app,css,html};
};
const v141=smartV141(app,css,html);app=v141.app;css=v141.css;html=v141.html;
const smartV15=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V15 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`var smartPreviewCandidate=null;
function smartCancelPreviewFocus(){
 if(S.previewFocusTimer){clearTimeout(S.previewFocusTimer);S.previewFocusTimer=null}
 smartPreviewCandidate=null
}
function smartPreviewFocus(list,row){
 if(!row||!list||S.route!=='live'||document.hidden||S.previewToFullPending||S.queuedLiveOpen)return;
 var id=row.getAttribute('data-channel');
 if(!id||!list.contains(row)||smartPreviewCandidate===row)return;
 smartCancelPreviewFocus();
 if(S.autoPreviewTimer){clearTimeout(S.autoPreviewTimer);S.autoPreviewTimer=null}
 smartPreviewCandidate=row;
 selectChannel(id,false,false);
 var epoch=S.accountEpoch;
 S.previewFocusTimer=setTimeout(function(){
  S.previewFocusTimer=null;
  if(smartPreviewCandidate!==row)return;
  smartPreviewCandidate=null;
  if(S.route!=='live'||S.accountEpoch!==epoch||document.hidden||!list.isConnected||!list.contains(row)||String(S.selected)!==id||S.previewToFullPending||S.queuedLiveOpen)return;
  var item=findItem('live',id);if(item)beginPreview(item)
 },1000)
}
function smartPreviewOverlay(){
 var empty=document.getElementById('preview-empty'),video=document.getElementById('live-video');
 if(!empty||!video)return;
 if(S.play&&S.play.preview&&String(S.livePreview)!==String(S.selected)){
  empty.style.display='block';empty.textContent='جار اختيار القناة…';
  video.style.visibility='hidden'
 }
}
`;
 one("function buildCatalog(kind,listing){",helper+"function buildCatalog(kind,listing){\n smartCancelPreviewFocus();");
 const old="   channelList.addEventListener('focusin',function(e){\n    var row=e.target&&e.target.closest&&e.target.closest('[data-channel]');\n    if(!row||S.route!=='live')return;\n    var id=row.getAttribute('data-channel');\n    if(S.previewFocusTimer)clearTimeout(S.previewFocusTimer);\n    if(S.autoPreviewTimer){clearTimeout(S.autoPreviewTimer);S.autoPreviewTimer=null}\n    selectChannel(id,false,false);\n    S.previewFocusTimer=setTimeout(function(){\n     S.previewFocusTimer=null;\n     if(S.route==='live'&&channelList.isConnected&&channelList.contains(document.activeElement)&&String(S.selected)===id){var item=findItem('live',id);if(item)beginPreview(item)}\n    },1000)\n   });\n   channelList.addEventListener('focusout',function(){\n    if(S.previewFocusTimer){clearTimeout(S.previewFocusTimer);S.previewFocusTimer=null}\n   })";
 const replacement=`   function rowOf(target){return target&&target.closest&&target.closest('[data-channel]')}
   channelList.addEventListener('focusin',function(e){smartPreviewFocus(channelList,rowOf(e.target))});
   channelList.addEventListener('focusout',function(e){if(smartPreviewCandidate===rowOf(e.target))smartCancelPreviewFocus()});
   channelList.addEventListener('mouseover',function(e){
    if(Date.now()-lastRemoteKeyAt<600)return;
    var row=rowOf(e.target);if(row&&row!==rowOf(e.relatedTarget))smartPreviewFocus(channelList,row)
   });
   channelList.addEventListener('mouseout',function(e){
    var row=rowOf(e.target);if(row&&row===smartPreviewCandidate&&row!==rowOf(e.relatedTarget)&&document.activeElement!==row)smartCancelPreviewFocus()
   })`;
 one(old,replacement);
 one(" S.selected=id;\n var rows=document.querySelectorAll('[data-channel]');for(var i=0;i<rows.length;i++)rows[i].className='channel-item'+(rows[i].getAttribute('data-channel')===id?' selected':'');"," S.selected=id;\n var list=document.getElementById('channel-list');\n if(list){var rows=list.querySelectorAll('[data-channel]');for(var i=0;i<rows.length;i++){var chosen=rows[i].getAttribute('data-channel')===String(id);if(rows[i].classList.contains('selected')!==chosen)rows[i].classList.toggle('selected',chosen)}}\n smartPreviewOverlay();");
 one("if(S.livePreview===id&&S.play&&S.play.preview&&S.play.video===video){","if(S.livePreview===id&&S.play&&S.play.preview&&S.play.video===video){\n  video.style.visibility='visible';if(empty)empty.style.display='none';");
 one("video.hidden=false;video.removeAttribute('hidden');video.style.display='block';video.preload='auto';","video.hidden=false;video.removeAttribute('hidden');video.style.display='block';video.style.visibility='visible';video.preload='auto';");
 one("if(phoneLiveLayout())return;\n if(S.autoPreviewTimer)","if(phoneLiveLayout()||document.hidden||S.queuedLiveOpen)return;\n smartCancelPreviewFocus();\n if(S.autoPreviewTimer)");
 one("if(installedWebApp()&&pendingMediaStops>0){\n  var waitBox","if(pendingMediaStops>0){\n  var waitBox");
 one("function openPlayer(kind,id,extension,name,from,replacePlayerHistory){\n if(S.autoPreviewTimer)","function openPlayer(kind,id,extension,name,from,replacePlayerHistory){\n smartCancelPreviewFocus();\n if(S.autoPreviewTimer)");
 one("function navigate(route,opts,replace){","function navigate(route,opts,replace){\n if(route!==S.route){smartCancelPreviewFocus();S.queuedLiveOpen=null;}");
 one("function renderCategoryItems(kind,listing){","function renderCategoryItems(kind,listing){\n smartCancelPreviewFocus();");
 one("function changeCatalogCategory(kind,category){","function changeCatalogCategory(kind,category){\n smartCancelPreviewFocus();");
 one("if(S.play&&S.play.preview)stopPlayback(true);\n   var empty=document.getElementById('preview-empty');","if(S.play&&S.play.preview)stopPlayback(true);\n   var previewVideo=document.getElementById('live-video');if(previewVideo){previewVideo.hidden=true;previewVideo.style.visibility='hidden'}\n   var empty=document.getElementById('preview-empty');");
 one("if(code===37&&cat)return smartListFocus(selected(content,list?'[data-channel]':'[data-details]'));","if(code===39&&cat)return smartListFocus(document.querySelector('.rail-link.active')||document.querySelector('.rail-link'));\n if(code===37&&active.closest('.rail'))return smartListFocus(selected(cats,'[data-cat]'));\n if(code===37&&cat)return smartListFocus(selected(content,list?'[data-channel]':'[data-details]'));");
 one("var items=root.querySelectorAll(selector);if(channels&&active.hasAttribute('data-more'))","var items=root.querySelectorAll(selector);if(cat&&active.hasAttribute('data-smart-cat-page'))return code===38?smartListFocus(items[items.length-1]):true;\n  if(channels&&active.hasAttribute('data-more'))");
 one("if(code===40&&channels){if(smartRequestNextPage(active))","if(code===40&&cat){var down=cat.querySelector('[data-smart-cat-page=\"1\"]');if(down&&active!==down)return smartListFocus(down)}\n  if(code===40&&channels){if(smartRequestNextPage(active))");
 one("2026.11.30.smart.14.1&refresh=","2026.11.30.smart.15&refresh=");
 one("BLOFY STREAM Smart TV · V14.1","BLOFY STREAM Smart TV · V15");
 css+='\nhtml[data-blofy-edition="smart-tv"] #preview-empty{position:absolute;top:0;left:0;right:0;bottom:0;z-index:2;background:#101b26;color:#d9edef;padding:20px;box-sizing:border-box;text-align:center}\nhtml[data-blofy-edition="smart-tv"] .smart-cat-page button:focus{border-color:#54ded0!important}\n';
 html=html.replace(/2026\.11\.30\.smart\.14\.1/g,'2026.11.30.smart.15');return {app,css,html}
};
const v15=smartV15(app,css,html);app=v15.app;css=v15.css;html=v15.html;
const smartV16=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V16 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartLiveIntentCurrent(intent,state){
 return !!(intent&&state&&state.queuedLiveOpen===intent&&state.route===intent.route&&state.accountEpoch===intent.epoch&&String(state.selected)===intent.id&&state.userVerified)
}
function smartClearObsoleteIntent(state,id){
 if(state.queuedLiveOpen&&String(id)!==state.queuedLiveOpen.id)state.queuedLiveOpen=null
}
`;
 one("function openPlayer(kind,id,extension,name,from,replacePlayerHistory){",helper+"function openPlayer(kind,id,extension,name,from,replacePlayerHistory){");
 one("if(S.queuedLiveOpen!==intent||S.route!==intent.route||S.accountEpoch!==intent.epoch||String(S.selected)!==intent.id||!S.userVerified)return;","if(!smartLiveIntentCurrent(intent,S)){if(S.queuedLiveOpen===intent)S.queuedLiveOpen=null;return}");
 one("if(isLive&&((installedWebApp()&&pendingMediaStops>0)||S.previewStopPending||S.previewRecoveryStop||S.previewToFullPending)){","if(isLive&&(pendingMediaStops>0||S.previewStopPending||S.previewRecoveryStop||S.previewToFullPending)){");
 one("if((installedWebApp()&&pendingMediaStops>0)||S.previewStopPending||S.previewRecoveryStop||S.previewToFullPending){","if(pendingMediaStops>0||S.previewStopPending||S.previewRecoveryStop||S.previewToFullPending){");
 one("if(!row||!list||S.route!=='live'||document.hidden||S.previewToFullPending||S.queuedLiveOpen)return;\n var id=row.getAttribute('data-channel');\n if(!id||!list.contains(row)||smartPreviewCandidate===row)return;","if(!row||!list||S.route!=='live'||document.hidden)return;\n var id=row.getAttribute('data-channel');\n if(!id||!list.contains(row)||smartPreviewCandidate===row)return;\n smartClearObsoleteIntent(S,id);\n if(S.queuedLiveOpen)return;");
 one("function selectChannel(id,activate,explicit){\n var item=findItem('live',id);if(!item)return;","function selectChannel(id,activate,explicit){\n var item=findItem('live',id);if(!item)return;\n smartClearObsoleteIntent(S,id);");
 one("video.style.visibility='hidden'\n }\n}\nfunction buildCatalog","video.style.visibility='hidden';video.muted=true\n }else if(S.play&&S.play.preview&&String(S.livePreview)===String(S.selected)){\n  empty.style.display='none';video.style.visibility='visible';applyPreviewAudio(video,!!S.previewAudioEnabled)\n }\n}\nfunction buildCatalog");
 one("if(S.livePreview===id&&S.play&&S.play.preview&&S.play.video===video){","if(S.livePreview===id&&S.play&&S.play.preview&&S.play.video===video&&!S.play.smartPreviewFailed){");
 one("video.style.visibility='visible';if(empty)empty.style.display='none';\n  if(video.paused","video.style.visibility='visible';if(empty)empty.style.display='none';applyPreviewAudio(video,!!S.previewAudioEnabled);\n  if(video.paused");
 one("if(record.recoveryAttempt>=2){\n    status('المعاينة توقفت بعد محاولات الاستعادة؛ افتح القناة أو اخترها مجددًا.');","if(record.recoveryAttempt>=2){\n    record.smartPreviewFailed=true;\n    if(record.progressWatchdog)clearInterval(record.progressWatchdog);\n    if(record.startupTimer)clearTimeout(record.startupTimer);\n    if(record.stallTimer)clearTimeout(record.stallTimer);\n    renderPlaybackNotice(statusElement,'تعذرت المعاينة. اضغط المعاينة لإعادة المحاولة.','transport');");
 one("if(preview)status(msg);else playerStatus(msg,true);return","if(preview){record.smartPreviewFailed=true;renderPlaybackNotice(statusElement,msg,'transport')}else playerStatus(msg,true);return");
 one("function togglePreviewAudio(){\n var video=document.getElementById('live-video');if(S.route!=='live'||!video)return;\n S.previewAudioEnabled=!S.previewAudioEnabled;applyPreviewAudio(video,S.previewAudioEnabled);","function togglePreviewAudio(){\n var video=document.getElementById('live-video');if(S.route!=='live'||!video)return;\n S.previewAudioEnabled=!S.previewAudioEnabled;\n if(!S.play||!S.play.preview||String(S.livePreview)!==String(S.selected)||S.play.smartPreviewFailed){var chosen=findItem('live',S.selected);if(chosen)beginPreview(chosen);return}\n applyPreviewAudio(video,S.previewAudioEnabled);");
 one("function changeCatalogCategory(kind,category){\n smartCancelPreviewFocus();","function changeCatalogCategory(kind,category){\n smartCancelPreviewFocus();S.queuedLiveOpen=null;\n if(S.autoPreviewTimer){clearTimeout(S.autoPreviewTimer);S.autoPreviewTimer=null}");
 one("2026.11.30.smart.15&refresh=","2026.11.30.smart.16&refresh=");
 one("BLOFY STREAM Smart TV · V15","BLOFY STREAM Smart TV · V16");
 html=html.replace(/2026\.11\.30\.smart\.15/g,'2026.11.30.smart.16');return {app,css,html}
};
const v16=smartV16(app,css,html);app=v16.app;css=v16.css;html=v16.html;
const smartV17=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V17 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartPageListTarget(items,active,step,visible){
 if(!items.length)return null;
 var index=Array.prototype.indexOf.call(items,active);
 var jump=Math.max(1,Math.floor(Number(visible)||1)-1);
 if(index<0)return items[step>0?0:items.length-1];
 return items[Math.max(0,Math.min(items.length-1,index+step*jump))]
}
function smartListSibling(active,attribute,step){
 if(!active||!active.hasAttribute(attribute))return null;
 var node=active;
 while((node=step>0?node.nextElementSibling:node.previousElementSibling)){
  if(node.hasAttribute(attribute)&&!node.disabled&&!node.hidden)return node
 }
 return null
}
function smartPageCategories(step,active){
 var list=document.querySelector('.smart-cat-scroll');if(!list)return false;
 var items=list.querySelectorAll('[data-cat]');if(!items.length)return false;
 if(!active||!list.contains(active)){
  var edge=list.getBoundingClientRect().top;
  for(var i=0;i<items.length;i++){if(items[i].getBoundingClientRect().bottom>edge+4){active=items[i];break}}
 }
 var height=active&&active.offsetHeight||54;
 var target=smartPageListTarget(items,active,step,Math.floor(list.clientHeight/Math.max(1,height)));
 return smartListFocus(target)
}
`;
 one("function smartCatalogRemote(code,active){",helper+"function smartCatalogRemote(code,active){");
 one("var target=smartListTarget(items,active,code===40?1:-1);","var target=smartListSibling(active,cat?'data-cat':'data-channel',code===40?1:-1)||smartListTarget(items,active,code===40?1:-1);");
 one("if(cat&&active.hasAttribute('data-smart-cat-page'))return code===38?smartListFocus(items[items.length-1]):true;","if(cat&&active.hasAttribute('data-smart-cat-page'))return code===38?smartPageCategories(-1,null):smartPageCategories(1,null);");
 one("if(code===40&&active.closest('.toolbar'))return smartListFocus(selected(cats,'[data-cat]'));","if(code===40&&active.closest('.toolbar'))return smartListFocus(selected(cats,'[data-cat]'));\n if((code===33||code===34)&&cat)return smartPageCategories(code===33?-1:1,active);");
 one("if(S.route!=='player'&&!editable&&(code===33||code===34)){if(smartVerticalStep(document.activeElement,code))","if(S.route!=='player'&&!editable&&(code===33||code===34)){if(smartCatalogRemote(code,document.activeElement)||smartVerticalStep(document.activeElement,code))");
 one("if(pageButton){var scroll=document.querySelector('.smart-cat-scroll');if(scroll){var delta=Number(pageButton.getAttribute('data-smart-cat-page'));scroll.scrollTop=Math.max(0,Math.min(scroll.scrollHeight-scroll.clientHeight,scroll.scrollTop+delta*Math.max(80,scroll.clientHeight-50)));scheduleSmartArt()}return}","if(pageButton){smartPageCategories(Number(pageButton.getAttribute('data-smart-cat-page')),null);return}");
 one("data-smart-cat-page=\"-1\">▲","data-smart-cat-page=\"-1\" aria-label=\"الفئات السابقة\">▲");
 one("data-smart-cat-page=\"1\">▼","data-smart-cat-page=\"1\" aria-label=\"الفئات التالية\">▼");
 one("if(list){var rows=list.querySelectorAll('[data-channel]');for(var i=0;i<rows.length;i++){var chosen=rows[i].getAttribute('data-channel')===String(id);if(rows[i].classList.contains('selected')!==chosen)rows[i].classList.toggle('selected',chosen)}}","if(list){var old=list.querySelector('.channel-item.selected'),focused=document.activeElement;\n  var chosen=focused&&list.contains(focused)&&focused.getAttribute('data-channel')===String(id)?focused:null;\n  if(!chosen){var rows=list.querySelectorAll('[data-channel]');for(var i=0;i<rows.length;i++)if(rows[i].getAttribute('data-channel')===String(id)){chosen=rows[i];break}}\n  if(old&&old!==chosen)old.classList.remove('selected');if(chosen)chosen.classList.add('selected')}");
 one("if(S.route!==kind||panel.scrollHeight-panel.scrollTop-panel.clientHeight>480)return;","if(S.route!==kind||!panel.isConnected||panel.scrollHeight-panel.scrollTop-panel.clientHeight>(smartLiteMode()?160:480))return;");
 one("2026.11.30.smart.16&refresh=","2026.11.30.smart.17&refresh=");
 one("BLOFY STREAM Smart TV · V16","BLOFY STREAM Smart TV · V17");
 html=html.replace(/2026\.11\.30\.smart\.16/g,'2026.11.30.smart.17');return {app,css,html}
};
const v17=smartV17(app,css,html);app=v17.app;css=v17.css;html=v17.html;
const smartV18=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V18 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const old=` var previous=S.play;
 if(retireVodBeforeUpgrade(state,previous&&previous.stopUrl&&previous.stopUrl.indexOf('/api/vod/')===0?previous.stopUrl:null,{
  detach:function(){stopPlayback(false);state.ready=false},
  current:function(){return S.route==='player'&&S.playerView===state&&video.isConnected&&S.userVerified},
  stop:function(url,done){playerStatus('');api('POST',url,{},done)},
  error:function(){playerStatus('تعذر إغلاق اتصال الفيلم السابق. أعد المحاولة.',true)},
  start:function(){playFullVod(video,kind,id,ext,track,duration,state,ready)}
 }))return
`;
 one(old,"");
 const helper=`function smartVodTransition(state,video,nextStop,resume){
 var prev=S.play,previous=prev&&prev.stopUrl;
 var stop=previous&&previous!==nextStop&&/^\\/api\\/vod(?:full)?\\//.test(previous)?previous:null;
 return retireVodBeforeUpgrade(state,stop,{
  detach:function(){stopPlayback(false);state.ready=false},
  current:function(){return S.route==='player'&&S.playerView===state&&video.isConnected&&S.userVerified},
  stop:function(url,done){playerStatus('جار إنهاء اتصال الفيديو السابق…');api('POST',url,{},done)},
  error:function(){playerStatus('تعذر إغلاق اتصال الفيديو السابق. اضغط إعادة المحاولة.',true);var btn=document.getElementById('player-retry');if(btn)try{btn.focus()}catch(e){}},
  start:resume
 })
}
`;
 // Full and EVENT sessions both wait for the previous worker session to retire.
 one("function playFullVod(video,kind,id,ext,track,duration,state,ready){",helper+"function playFullVod(video,kind,id,ext,track,duration,state,ready){");
 one(" var stopUrl=path+'/stop?'+sid;\n // A retry", " var stopUrl=path+'/stop?'+sid;\n if(smartVodTransition(state,video,stopUrl,function(){playFullVod(video,kind,id,ext,track,duration,state,ready)}))return;\n // A retry");
 one("var newStop='/api/vod/'+key+'/stop',sameSession=!!(S.play&&S.play.stopUrl===newStop);\n state.ready=false;","var newStop='/api/vod/'+key+'/stop',sameSession=!!(S.play&&S.play.stopUrl===newStop);\n if(smartVodTransition(state,video,newStop,function(){playVodSegments(video,kind,id,ext,track,start,state,ready)}))return;\n state.ready=false;");
 // A duration lookup belongs to the playback record, never to a subsequent seek.
 one("if(!(state.duration>0)&&!state.durationPending){\n  state.durationPending=true;\n  api('GET','/api/vod/'+key+'/meta',null,function(st,r){\n   state.durationPending=false;","if(!(state.duration>0)&&!rec.durationPending){\n  rec.durationPending=true;\n  rec.smartMetadata=api('GET','/api/vod/'+key+'/meta',null,function(st,r){\n   rec.durationPending=false;rec.smartMetadata=null;");
 one(" cancelSmartPreflight(old);\n if(old.preview)"," cancelSmartPreflight(old);\n if(old.smartMetadata)try{old.smartMetadata.abort()}catch(e){}\n if(old.preview)");
 one("var timeout=setTimeout(launch,4200);","var timeout=setTimeout(launch,smartLiteMode()?1200:4200);");
 one("2026.11.30.smart.17&refresh=","2026.11.30.smart.18&refresh=");
 one("BLOFY STREAM Smart TV · V17","BLOFY STREAM Smart TV · V18");
 html=html.replace(/2026\.11\.30\.smart\.17/g,'2026.11.30.smart.18');return {app,css,html}
};
const v18=smartV18(app,css,html);app=v18.app;css=v18.css;html=v18.html;
const smartV19=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V19 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartVodAdmission(status,attempt){
 if(status===200)return 'play';
 if(status===401||status===403)return 'denied';
 if(attempt<1&&(status===0||status===429||status===502||status===503||status===504))return 'retry';
 return 'fail'
}
function smartVodPreflight(record,endpoint,active,done){
 var attempt=0;
 function request(){
  record.smartAdmissionTimer=null;
  if(!active())return;
  smartPreflight(record,endpoint,function(status,body){
   if(!active())return;
   if(smartVodAdmission(status,attempt)==='retry'){
    attempt++;playerStatus('جار إعادة محاولة تجهيز الفيديو…');
    record.smartAdmissionTimer=setTimeout(request,2500);return
   }
   done(status,body)
  })
 }
 request()
}
function smartVodAuthMessage(body){
 return body&&body.error==='activation_required'?'تعذر التحقق من جلسة الاشتراك. ارجع للمكتبة وتحقق من تسجيل الدخول.':'تعذر تفويض الفيديو من السيرفر. أعد المحاولة أو اختر عنوانًا آخر.'
}
`;
 one("function stopPlayback(sendStop){",helper+"function stopPlayback(sendStop){");
 one("function cancelSmartPreflight(record){\n if(!record||!record.smartPreflight)return;","function cancelSmartPreflight(record){\n if(!record)return;\n if(record.smartAdmissionTimer!=null){clearTimeout(record.smartAdmissionTimer);record.smartAdmissionTimer=null}\n if(!record.smartPreflight)return;");
 one("smartPreflight(rec,playlist,function(st){\n   if(!alive()||rec.pendingRecovery)return;\n   if(st===401||st===403){fail('تعذر تفويض تشغيل الفيلم. ارجع إلى المكتبة ثم أعد فتحه.');return}","smartVodPreflight(rec,playlist,function(){return alive()&&!rec.pendingRecovery},function(st,body){\n   if(!alive()||rec.pendingRecovery)return;\n   if(st===401||st===403){fail(smartVodAuthMessage(body));return}");
 one("smartPreflight(rec,manifest,function(st){\n   if(!alive()||rec.failed||rec.pendingRecovery)return;\n   if(st===401||st===403){fail('تعذر تفويض تشغيل الفيديو. ارجع للمكتبة ثم أعد فتحه.');return}","smartVodPreflight(rec,manifest,function(){return alive()&&!rec.failed&&!rec.pendingRecovery},function(st,body){\n   if(!alive()||rec.failed||rec.pendingRecovery)return;\n   if(st===401||st===403){fail(smartVodAuthMessage(body));return}");
 // A fatal error callback from a retired EVENT engine must not overwrite a new state.
 const start=app.indexOf("function playVodSegments("),end=app.indexOf("function playerIcon(",start);
 let part=app.slice(start,end);const anchor="if(!alive()||!detail||!detail.fatal)return;";
 if(part.split(anchor).length!==2)throw Error("EVENT error anchor");
 app=app.slice(0,start)+part.replace(anchor,"if(!alive()||rec.failed||rec.pendingRecovery||!detail||!detail.fatal)return;")+app.slice(end);
 one("2026.11.30.smart.18&refresh=","2026.11.30.smart.19&refresh=");
 one("BLOFY STREAM Smart TV · V18","BLOFY STREAM Smart TV · V19");
 html=html.replace(/2026\.11\.30\.smart\.18/g,'2026.11.30.smart.19');return {app,css,html}
};
const v19=smartV19(app,css,html);app=v19.app;css=v19.css;html=v19.html;
const smartV20=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error('V20 anchor '+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartVodRetryPosition(state){
 if(state.seekIncomplete&&state.lastSeekTarget!==undefined&&state.lastSeekTarget!==null)return Math.max(0,Number(state.lastSeekTarget)||0);
 if(typeof state.smartFailedPosition==='number')return Math.max(0,state.smartFailedPosition);
 return checkpointPosition(state)
}
function smartRememberVodFailure(state,record){
 if(record.smartFailed)return false;
 record.smartFailed=true;
 var at=smartVodRetryPosition(state);
 if(!state.ready&&!record.ready&&state.mode==='fullvod')at=Math.max(at,Number(state.resume)||0);
 state.smartFailedPosition=at;
 if(state.ready&&at>=5)saveResume(state.kind,state.id,at,state.duration,true);
 return true
}
function smartReleaseFailedVod(state,record){
 // Use the same serialized STOP path as a seek. A retry may replace the
 // no-op continuation, but cannot start while STOP is unconfirmed.
 if(S.play!==record)return;
 var url=record.stopUrl;
 retireVodBeforeUpgrade(state,url,{
  detach:function(){stopPlayback(false);state.ready=false},
  current:function(){return S.route==='player'&&S.playerView===state&&S.userVerified},
  stop:function(path,done){api('POST',path,{},done)},
  error:function(){},
  start:function(){}
 })
}
`;
 one("function smartVodTransition(state,video,nextStop,resume){",helper+"function smartVodTransition(state,video,nextStop,resume){");
 one("function fail(msg){\n  if(!alive())return;\n  if(rec.timer)","function fail(msg){\n  if(!alive()||!smartRememberVodFailure(state,rec))return;\n  if(rec.timer)");
 one("function fail(text){\n  if(!alive())return;\n  rec.failed=true;","function fail(text){\n  if(!alive()||!smartRememberVodFailure(state,rec))return;\n  rec.failed=true;");
 // Detach media only after remembering its actual position.
 one("  playerStatus(msg,true);\n  var retry=document.getElementById('player-retry');","  smartReleaseFailedVod(state,rec);\n  playerStatus(msg,true);\n  var retry=document.getElementById('player-retry');");
 one("  playerStatus(text,true);\n  var button=document.getElementById('player-retry');","  smartReleaseFailedVod(state,rec);\n  playerStatus(text,true);\n  var button=document.getElementById('player-retry');");
 // EVENT metadata starts the worker on its own in current production;
 // request only once actual playing confirms the session already exists.
 one(" // Source duration lookup is independent of transcoding and safe before first segment.\n if(!(state.duration>0)&&!rec.durationPending){"," // Read metadata only after playback begins, not in parallel with admission.\n function requestDuration(){\n if(!(state.duration>0)&&!rec.durationPending&&!rec.durationRequested){\n  rec.durationRequested=true;");
 one("   }else if(state.onDuration)state.onDuration()\n  })\n }\n function fail(text){","   }else if(state.onDuration)state.onDuration()\n  })\n }\n }\n function fail(text){");
 one("if(rec.failed)return;rec.ready=true;if(rec.timer)clearTimeout(rec.timer);if(rec.startupTimer){clearTimeout(rec.startupTimer);rec.startupTimer=null}ready()","if(rec.failed||rec.pendingRecovery)return;rec.ready=true;if(rec.timer)clearTimeout(rec.timer);if(rec.startupTimer){clearTimeout(rec.startupTimer);rec.startupTimer=null}ready();if(alive())requestDuration()");
 one("  else startVod(Math.round(state.seekIncomplete&&state.lastSeekTarget!==undefined&&state.lastSeekTarget!==null?\n   state.lastSeekTarget:checkpointPosition(state)))","  else startVod(Math.round(smartVodRetryPosition(state)))");
 one("function startVod(at,metadataGeneration){","function startVod(at,metadataGeneration){\n  state.smartFailedPosition=null;");
 one("if(S.play!==record)return;\n var url=record.stopUrl;","if(S.play!==record)return;\n var url=record.stopUrl;");
 one("2026.11.30.smart.19&refresh=","2026.11.30.smart.20&refresh=");
 one("BLOFY STREAM Smart TV · V19","BLOFY STREAM Smart TV · V20");
 html=html.replace(/2026\.11\.30\.smart\.19/g,'2026.11.30.smart.20');return {app,css,html}
};
const v20=smartV20(app,css,html);app=v20.app;css=v20.css;html=v20.html;
const smartV201=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error("V20.1 anchor "+a.slice(0,100));app=app.replace(a,b)}
 one("function startVod(at,metadataGeneration){\n  state.smartFailedPosition=null;","function startVod(at,metadataGeneration){\n  state.smartFailedPosition=Math.max(0,Number(at)||0);");
 const i=app.indexOf("function playFullVod("),j=app.indexOf("function playVodSegments(",i);let p=app.slice(i,j);
 const anchor="video.onplaying=function(){\n  if(!alive())return;";if(p.split(anchor).length!==2)throw Error("full playing");
 p=p.replace(anchor,"video.onplaying=function(){\n  if(!alive()||rec.pendingRecovery)return;\n  state.smartFailedPosition=null;");
 app=app.slice(0,i)+p+app.slice(j);
 one("if(rec.failed||rec.pendingRecovery)return;rec.ready=true;if(rec.timer)","if(rec.failed||rec.pendingRecovery)return;state.smartFailedPosition=null;rec.ready=true;if(rec.timer)");
 one("2026.11.30.smart.20&refresh=","2026.11.30.smart.20.1&refresh=");
 one("BLOFY STREAM Smart TV · V20","BLOFY STREAM Smart TV · V20.1");
 html=html.replace(/2026\.11\.30\.smart\.20/g,'2026.11.30.smart.20.1');return {app,css,html}
};
const v201=smartV201(app,css,html);app=v201.app;css=v201.css;html=v201.html;
const smartV21=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error("V21 anchor "+a.slice(0,120));app=app.replace(a,b)}
 const helper=`function smartServerCaptionPath(record,file){
 if(!record||typeof record.stopUrl!=='string'||!/^\\/api\\/vodfull\\/(movie|series)\\/\\d+\\/mkv\\/[0-3]\\/\\d{3,5}\\/stop\\?sid=[a-f0-9]{24,32}$/.test(record.stopUrl))return '';
 if(!/^(meta|subs-\\d{1,6}-\\d{1,2}\\.json)$/.test(file))return '';
 return record.stopUrl.replace('/stop?', '/'+file+'?')
}
function smartServerCaptionText(cues,at){
 if(!Array.isArray(cues)||!isFinite(at))return '';
 var lines=[];
 for(var i=0;i<cues.length&&i<100&&lines.length<8;i++){
  var c=cues[i];if(!c||typeof c.start!=='number'||typeof c.end!=='number'||typeof c.text!=='string')continue;
  if(at>=c.start&&at<c.end&&c.end>c.start&&lines.indexOf(c.text)<0)lines.push(c.text.slice(0,1500))
 }
 return lines.join('\\n')
}
`;
 one("function subtitleTrackLabel(label,language,index){",helper+"function subtitleTrackLabel(label,language,index){");
 one(" var smartCaptionTrack=null,smartCaptionNode=document.createElement('div');"," var smartCaptionTrack=null,smartCaptionNode=document.createElement('div');\n var serverCaptionEnabled=document.documentElement.getAttribute('data-smart-server-captions')==='1',serverCaption=null,serverMeta=null,serverMetaRequest=null;");
 one(" function clearSmartCaption(){",` function clearServerCaption(){
  var old=serverCaption;serverCaption=null;
  if(old&&old.xhr)try{old.xhr.abort()}catch(e){}
 }
 function paintCaption(line){if(smartCaptionNode.textContent!==line)smartCaptionNode.textContent=line;smartCaptionNode.hidden=!line}
 function drawServerCaption(){
  var c=serverCaption;if(!c)return;
  if(S.playerView!==state||S.play!==c.record){clearServerCaption();paintCaption('');return}
  if(video.seeking||document.hidden){paintCaption('');return}
  var at=Number(video.currentTime)||0,first=Math.floor(at/24)*6,now=Date.now();
  if(c.first!==first){var old=c.xhr;c.first=first;c.cues=null;c.xhr=null;c.ticket=null;c.next=0;if(old)try{old.abort()}catch(e){}}
  paintCaption(smartServerCaptionText(c.cues,at));
  if(c.cues||c.ticket||now<c.next)return;
  var path=smartServerCaptionPath(c.record,'subs-'+first+'-'+c.ordinal+'.json');if(!path)return;
  var ticket={};c.ticket=ticket;c.next=now+4000;
  c.xhr=api('GET',path,null,function(st,r){
   if(serverCaption!==c||S.play!==c.record||c.ticket!==ticket||c.first!==first)return;
   c.ticket=null;c.xhr=null;
   if(st===200&&r&&r.first===first&&r.ordinal===c.ordinal&&Array.isArray(r.cues)){c.cues=r.cues.slice(0,100);drawServerCaption()}
   else if(st===401||st===403){clearServerCaption();paintCaption('')}
  })
 }
 function clearSmartCaption(){`);
 one("function drawSmartCaption(){if(!smartCaptionTrack||S.playerView!==state)return;","function drawSmartCaption(){if(serverCaption){drawServerCaption();return}if(!smartCaptionTrack||S.playerView!==state)return;");
 one("function showSmartCaption(track){clearSmartCaption();try{track.mode='hidden';smartCaptionTrack=track;drawSmartCaption()}","function showSmartCaption(track){clearSmartCaption();try{if(!('activeCues' in track)){track.mode='showing';return}track.mode='hidden';smartCaptionTrack=track;drawSmartCaption()}");
 one("state.disposeSubtitles=function(){clearSmartCaption();clearLocalSubtitle();","state.disposeSubtitles=function(){clearServerCaption();if(serverMetaRequest)try{serverMetaRequest.abort()}catch(e){}serverMetaRequest=null;clearSmartCaption();clearLocalSubtitle();");
 one("function disableSubtitles(){\n  clearSmartCaption();","function disableSubtitles(){\n  clearServerCaption();clearSmartCaption();");
 one("if(subtitleButton)subtitleButton.onclick=function(){\n  var engine=",`if(subtitleButton)subtitleButton.onclick=function(){
  var origin=this,record=S.play,path=serverCaptionEnabled?smartServerCaptionPath(record,'meta'):'';
  if(path&&(!serverMeta||serverMeta.record!==record)){
   if(serverMetaRequest)return;
   serverMeta={record:record,tracks:[]};
   serverMetaRequest=api('GET',path,null,function(st,r){
    serverMetaRequest=null;
    if(S.playerView!==state||S.play!==record||S.route!=='player')return;
    if(st===200&&r&&Array.isArray(r.tracks))serverMeta.tracks=r.tracks.filter(function(t){return t&&t.kind==='subtitle'&&t.text===true&&Number.isInteger(t.ordinal)&&t.ordinal>=0&&t.ordinal<32}).slice(0,32);
    renderSubtitleChoices(origin)
   });return
  }
  renderSubtitleChoices(origin)
 };
 function renderSubtitleChoices(origin){
  var engine=`);
 one("selected:(!subs.length||engine.subtitleTrack===-1)&&list.every","selected:!serverCaption&&(!subs.length||engine.subtitleTrack===-1)&&list.every");
 one("  if(!isLive&&window.FileReader&&window.URL&&URL.createObjectURL)options.push({name:'اختيار ملف ترجمة SRT / VTT'","  var serverTracks=serverMeta&&serverMeta.record===S.play?serverMeta.tracks:[];\n  serverTracks.forEach(function(track){options.push({name:smartTrackName('',track.language,track.ordinal,'subtitle')+' • السيرفر',selected:!!serverCaption&&serverCaption.ordinal===track.ordinal,select:function(){disableSubtitles();serverCaption={record:S.play,ordinal:track.ordinal,first:null,cues:null,next:0,xhr:null,ticket:null};drawServerCaption()}})});\n  if(!isLive&&window.FileReader&&window.URL&&URL.createObjectURL)options.push({name:'اختيار ملف ترجمة SRT / VTT'");
 one("if(!subs.length&&!list.length)options.push({name:'فحص مسارات الترجمة مجددًا',selected:false,select:function(){subtitleButton.click()}});","if(!subs.length&&!list.length&&!serverTracks.length)options.push({name:'فحص مسارات الترجمة مجددًا',selected:false,select:function(){serverMeta=null;subtitleButton.click()}});");
 one("showPlayerChoices(subs.length||list.some(function(t){return !localSubtitle||t!==localSubtitle.element.track})?'الترجمة':'السيرفر لم يرسل مسارات ترجمة لهذا التشغيل',options,this)\n };","showPlayerChoices(serverTracks.length||subs.length||list.some(function(t){return !localSubtitle||t!==localSubtitle.element.track})?'الترجمة':'لا تتوفر مسارات ترجمة لهذا التشغيل',options,origin)\n }");
 one("2026.11.30.smart.20.1&refresh=","2026.11.30.smart.21&refresh=");
 one("BLOFY STREAM Smart TV · V20.1","BLOFY STREAM Smart TV · V21");
 html=html.replace(/2026\.11\.30\.smart\.20\.1/g,'2026.11.30.smart.21');return {app,css,html}
};
const v21=smartV21(app,css,html);app=v21.app;css=v21.css;html=v21.html;
const smartV22=function(app,css,html){
 function one(a,b){if(app.split(a).length!==2)throw Error("V22 anchor "+a.slice(0,100));app=app.replace(a,b)}
 one("if(tracks&&tracks.length>0){","if(tracks&&tracks.length>0&&!(engine&&engine.audioTracks&&engine.audioTracks.length>tracks.length)){");
 one("serverMeta=null,serverMetaRequest=null;","serverMeta=null,serverMetaRequest=null,serverMetaTicket=null;");
 one(" function paintCaption(line){"," function cancelServerMeta(){var old=serverMetaRequest;serverMetaRequest=null;serverMetaTicket=null;if(old)try{old.abort()}catch(e){}}\n state.clearServerCaptionTransport=function(){clearServerCaption();cancelServerMeta();serverMeta=null;clearSmartCaption()};\n function paintCaption(line){");
 one("if(c.first!==first){var old=c.xhr;c.first=first;c.cues=null;c.xhr=null;c.ticket=null;c.next=0;if(old)try{old.abort()}catch(e){}}","if(c.first!==first){var old=c.xhr;c.first=first;c.cues=null;c.xhr=null;c.ticket=null;c.next=0;c.attempts=0;if(old)try{old.abort()}catch(e){}}");
 one("if(c.cues||c.ticket||now<c.next)return;","if(c.cues||c.ticket||now<c.next||(c.attempts||0)>=18)return;");
 one("var ticket={};c.ticket=ticket;c.next=now+4000;","var ticket={};c.ticket=ticket;c.next=now+5000;c.attempts=(c.attempts||0)+1;");
 one("else if(st===401||st===403){clearServerCaption();paintCaption('')}","else if(st===401||st===403){clearServerCaption();paintCaption('')}\n   else if(st===400||st===416)c.attempts=18;");
 one("state.disposeSubtitles=function(){clearServerCaption();if(serverMetaRequest)try{serverMetaRequest.abort()}catch(e){}serverMetaRequest=null;clearSmartCaption();","state.disposeSubtitles=function(){state.clearServerCaptionTransport();");
 one("if(path&&(!serverMeta||serverMeta.record!==record)){\n   if(serverMetaRequest)return;\n   serverMeta={record:record,tracks:[]};\n   serverMetaRequest=api('GET',path,null,function(st,r){\n    serverMetaRequest=null;\n    if(S.playerView!==state||S.play!==record||S.route!=='player')return;","if(path&&(!serverMeta||serverMeta.record!==record||(!serverMeta.complete&&Date.now()-serverMeta.checkedAt>=5000))){\n   cancelServerMeta();\n   var ticket={record:record};serverMetaTicket=ticket;\n   serverMeta={record:record,tracks:[],complete:false,checkedAt:Date.now()};\n   renderSubtitleChoices(origin);\n   serverMetaRequest=api('GET',path,null,function(st,r){\n    if(serverMetaTicket!==ticket)return;\n    serverMetaTicket=null;serverMetaRequest=null;\n    if(S.playerView!==state||S.play!==record||S.route!=='player')return;\n    serverMeta.complete=st===200&&!!(r&&r.complete);");
 one("    renderSubtitleChoices(origin)\n   });return","    if(!choicePanel.hidden&&choiceOrigin===origin)renderSubtitleChoices(origin)\n   });return");
 one("select:function(){disableSubtitles();serverCaption={record:S.play,ordinal:track.ordinal,first:null,cues:null,next:0,xhr:null,ticket:null};drawServerCaption()}})","select:function(){if(!serverMeta||serverMeta.record!==S.play||serverMeta.tracks.indexOf(track)<0)return;disableSubtitles();serverCaption={record:S.play,ordinal:track.ordinal,first:null,cues:null,next:0,xhr:null,ticket:null,attempts:0};drawServerCaption()}})");
 one("select:function(){serverMeta=null;subtitleButton.click()}});","select:function(){cancelServerMeta();serverMeta=null;setTimeout(function(){if(S.playerView===state&&S.route==='player')subtitleButton.click()},0)}});");
 one("if(!S.play)return;var old=S.play;S.play=null;\n cancelSmartPreflight(old);","if(!S.play)return;var old=S.play;S.play=null;\n if(S.playerView&&S.playerView.video===old.video&&S.playerView.clearServerCaptionTransport)S.playerView.clearServerCaptionTransport();\n cancelSmartPreflight(old);");
 one("2026.11.30.smart.21&refresh=","2026.11.30.smart.22&refresh=");
 one("BLOFY STREAM Smart TV · V21","BLOFY STREAM Smart TV · V22");
 html=html.replace(/2026\.11\.30\.smart\.21/g,'2026.11.30.smart.22');return {app,css,html}
};
const v22=smartV22(app,css,html);app=v22.app;css=v22.css;html=v22.html;
return {html,css,app,profile};
};
const files=['index.html','styles.css','app.js','profile-transfer.js'];
const result=transform(...files.map(f=>readFileSync(f,'utf8')));
[ result.html,result.css,result.app,result.profile ].forEach((s,i)=>writeFileSync(files[i],s));
