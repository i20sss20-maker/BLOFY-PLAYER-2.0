import {loadApprovedM3u,approvedXtreamPlaylistUrl,selectedExternalOrigin} from './approved-m3u-loader.mjs';
const $=id=>document.getElementById(id);
const form=$('playlist-form'),video=$('playlist-video'),status=$('playlist-status'),group=$('playlist-group'),query=$('playlist-query'),items=$('playlist-items'),more=$('playlist-more');
let catalog=[],shown=0,engine=null,request=null,startTimer=null,epoch=0,playEpoch=0,policy=[],activeOrigins=[],userOrigin=false,mode='m3u';
function notice(text){status.textContent=text}
function stop(){playEpoch++;if(startTimer!==null){clearTimeout(startTimer);startTimer=null}video.onerror=video.onplaying=null;if(engine){try{engine.destroy()}catch{}engine=null}video.pause();video.removeAttribute('src');video.load();video.hidden=true}
function clear(){epoch++;if(request)request.abort();request=null;stop();catalog=[];activeOrigins=[];shown=0;items.replaceChildren();group.replaceChildren();query.value='';$('playlist-url').value='';$('external-password').value='';$('external-username').value='';$('external-host').value='';$('playlist-controls').hidden=true;more.hidden=true;$('playlist-load').disabled=!policy.length&&!userOrigin}
function options(){group.replaceChildren();group.add(new Option('الكل',''));const names=Array.from(new Set(catalog.map(x=>x.group).filter(Boolean))).sort((a,b)=>a.localeCompare(b,'ar'));for(const name of names)group.add(new Option(name,name))}
function render(reset){
 if(reset){shown=0;items.replaceChildren()}
 const q=query.value.trim().toLowerCase(),g=group.value;
 const filtered=catalog.filter(x=>(!g||x.group===g)&&(!q||x.name.toLowerCase().includes(q)));
 for(const item of filtered.slice(shown,shown+100)){const b=document.createElement('button');b.type='button';b.className='btn secondary playlist-item';b.textContent=item.name;b.onclick=()=>play(item);items.appendChild(b)}
 shown=Math.min(shown+100,filtered.length);more.hidden=shown>=filtered.length;
}
function preferNativeHls(video,ua,touchPoints,mse){
 if(!video.canPlayType||!video.canPlayType('application/vnd.apple.mpegurl'))return false;
 const agent=String(ua||'');
 return /iPhone|iPad|iPod|VIDAA|Hisense|Toshiba|SRAF\//i.test(agent)||(/Macintosh/i.test(agent)&&Number(touchPoints)>1)||(/Safari/i.test(agent)&&!/Chrome|Chromium|CriOS|Edg|OPR|FxiOS/i.test(agent))||!mse;
}
function externalPlaybackBudget(ua,memoryGb,workerAvailable){
 const agent=String(ua||'');
 const constrained=(Number(memoryGb)>0&&Number(memoryGb)<=2)||/VIDAA|Hisense|Toshiba|SRAF\/|SmartTV|Tizen|WebOS|Web0S|Android 9(?:[;.) ]|$)/i.test(agent);
 return {worker:!!workerAvailable&&!constrained&&!/iPad|iPhone|iPod/i.test(agent),forward:constrained?28:35,back:constrained?12:20,bytes:constrained?16*1024*1024:32*1024*1024}
}
function play(item){
 if(!catalog.includes(item))return;
 stop();video.hidden=false;notice('جار التشغيل…');
 video.playsInline=true;video.setAttribute('playsinline','');video.setAttribute('webkit-playsinline','');
 const generation=epoch,playGeneration=playEpoch;
 function current(){return generation===epoch&&playGeneration===playEpoch}
 function failed(){if(!current())return;stop();notice('تعذر تشغيل هذا المصدر في المتصفح. تحقق من دعم HTTPS وCORS والترميز.')}
 function ready(){if(!current())return;if(startTimer!==null){clearTimeout(startTimer);startTimer=null}notice(item.name)}
 function gesture(error){if(!current())return;if(error&&error.name!=='NotAllowedError'){failed();return}if(startTimer!==null){clearTimeout(startTimer);startTimer=null}notice('اضغط تشغيل لبدء المشاهدة.')}
 video.onerror=failed;
 video.onplaying=ready;
 startTimer=setTimeout(failed,25000);
 const url=new URL(item.url);
 const live=!/\/(movie|series)\//i.test(url.pathname)&&! /\.(mp4|mkv|avi|mov|webm|m4v)$/i.test(url.pathname);
 if(live){try{video.defaultPlaybackRate=1;video.playbackRate=1}catch(e){}}
 const nav=window.navigator||{};const budget=externalPlaybackBudget(nav.userAgent,nav.deviceMemory,window.Worker&&window.Blob&&window.MediaSource);
 if(!activeOrigins.includes(url.origin)){failed();return}
 // HLS.js requests are additionally restricted by CSP to approved origins.
 // No custom provider cookies, headers, credentials or server proxy.
 if(/\.m3u8$/i.test(url.pathname)&&!preferNativeHls(video,window.navigator&&window.navigator.userAgent,window.navigator&&window.navigator.maxTouchPoints,!!window.MediaSource)&&window.Hls&&window.Hls.isSupported()){
  const allowed=new Set(activeOrigins);
  engine=new window.Hls({enableWorker:budget.worker,lowLatencyMode:false,maxBufferLength:budget.forward,maxMaxBufferLength:budget.forward,maxBufferSize:budget.bytes,backBufferLength:budget.back,maxLiveSyncPlaybackRate:1,xhrSetup(xhr,target){try{if(!allowed.has(new URL(target).origin))throw Error('origin_denied');xhr.withCredentials=false}catch{ xhr.abort();throw Error('origin_denied') }}});
  let mediaRecovery=false;
  engine.on(window.Hls.Events.ERROR,(_,event)=>{
   if(!current()||!event.fatal)return;
   if(!mediaRecovery&&event.type===window.Hls.ErrorTypes.MEDIA_ERROR&&video.error&&typeof engine.recoverMediaError==='function'){
    mediaRecovery=true;notice('جار استعادة المشغل…');
    if(startTimer!==null)clearTimeout(startTimer);
    startTimer=setTimeout(failed,12000);
    try{engine.recoverMediaError();return}catch(e){}
   }
   failed()
  });
  engine.on(window.Hls.Events.MANIFEST_PARSED,()=>{if(current())video.play().catch(gesture)});
  engine.loadSource(item.url);engine.attachMedia(video);
 }else if(/\.ts$/i.test(url.pathname)&&window.mpegts&&window.mpegts.isSupported()){
  // Reuse the bundled TS player; never forward external streams through BLOFY.
  try{
   engine=window.mpegts.createPlayer({type:'mpegts',isLive:live,url:item.url,cors:true,withCredentials:false},{enableWorker:budget.worker,enableStashBuffer:true});
   engine.on(window.mpegts.Events.ERROR,failed);
   engine.attachMediaElement(video);engine.load();video.play().catch(gesture);
  }catch(e){failed()}
 }else{video.src=item.url;video.play().catch(gesture)}
}
function selectMode(next){
 if(next===mode)return;
 clear();mode=next;
 const xtream=mode==='xtream';
 $('external-m3u-fields').hidden=xtream;$('external-xtream-fields').hidden=!xtream;
 $('playlist-url').disabled=xtream;
 for(const id of ['external-host','external-username','external-password']){$(id).disabled=!xtream;$(id).required=xtream}
 for(const name of ['m3u','xtream']){const button=$('external-mode-'+name);button.setAttribute('aria-pressed',String(mode===name));button.classList.toggle('secondary',mode!==name)}
 $('playlist-load').disabled=!policy.length&&!userOrigin;
 notice(policy.length||userOrigin?'أدخل بيانات مزودك الخارجي.':'المصادر الخارجية غير مفعلة حاليًا.');
}
$('external-mode-m3u').onclick=()=>selectMode('m3u');
$('external-mode-xtream').onclick=()=>selectMode('xtream');
form.addEventListener('submit',async e=>{
 e.preventDefault();if(!policy.length&&!userOrigin)return;
 let raw,origins=policy;
 try{
  const input=(mode==='xtream'?$('external-host').value:$('playlist-url').value).trim();
  if(userOrigin){const origin=selectedExternalOrigin(input);origins=Array.from(new Set([origin,...policy])).slice(0,32)}
  raw=mode==='xtream'?approvedXtreamPlaylistUrl({host:input,username:$('external-username').value,password:$('external-password').value},origins):input;
 }catch{$('external-password').value='';notice('تحقق من الهوست المعتمد وبيانات الاشتراك.');return}
 if(!raw)return;
 clear();activeOrigins=origins.slice();const generation=epoch;request=new AbortController();$('playlist-load').disabled=true;notice('جار تحميل القائمة…');
 try{const result=await loadApprovedM3u(raw,{approvedOrigins:activeOrigins,fetchImpl:window.fetch.bind(window),signal:request.signal});if(generation!==epoch)return;catalog=result.items;options();$('playlist-controls').hidden=false;render(true);notice('تم تحميل '+catalog.length+' عنصر'+(result.rejected?'؛ تم استبعاد '+result.rejected+' مدخل غير صالح':'')+'. اختر عنصرًا للتشغيل.')}
 catch{if(generation===epoch)notice('تعذر تحميل القائمة. تحقق من HTTPS وCORS وبيانات المزود.')}
 finally{if(generation===epoch){request=null;$('playlist-load').disabled=false}}
});
group.onchange=()=>render(true);query.oninput=()=>render(true);more.onclick=()=>render(false);$('playlist-clear').onclick=()=>{clear();notice('تمت إزالة القائمة من الذاكرة.')};
window.addEventListener('pagehide',clear);
$('playlist-load').disabled=true;
try{const response=await fetch('/playlist-preview-policy',{cache:'no-store',credentials:'same-origin'});const data=await response.json();if(response.ok&&Array.isArray(data.origins)){policy=data.origins;userOrigin=data.userOrigin===true;$('playlist-load').disabled=!policy.length&&!userOrigin}}
catch{}
if(!policy.length&&!userOrigin)notice('المصادر الخارجية غير مفعلة حاليًا.');
else if(new URLSearchParams(window.location.search).get('mode')==='xtream')selectMode('xtream');
