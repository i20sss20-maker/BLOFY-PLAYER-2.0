"use strict";
// Candidate public page. Requires the same-origin gateway route contract;
// never send internal gateway headers or subscription credentials in URLs.
const root="/api/connect/v2";
const el=id=>document.getElementById(id);
const words={
 ar:{pairTitle:"رمز الربط من التلفزيون",claim:"ربط",sub:"كود اشتراكك الحالي",send:"إرسال للتلفزيون",subNote:"يتم التفعيل على التلفزيون فقط، ولا يتم إنشاء اشتراك جديد.",search:"البحث في مكتبة التلفزيون",pause:"إيقاف مؤقت",resume:"استئناف",stop:"إيقاف",up:"رفع الصوت",down:"خفض الصوت",leave:"إنهاء الربط من الجوال",pending:"وافق على طلب الربط من التلفزيون.",ready:"تم الربط بالتلفزيون.",error:"تعذر الاتصال. افتح الربط من التلفزيون مجددًا.",sent:"تم إرسال الكود لخدمة الربط. بعد ظهوره على التلفزيون اضغط دخول.",empty:"لا توجد نتائج.",searching:"جاري البحث…",invalid:"تحقق من صحة الرمز.",chosen:"تم إرسال الاختيار للتلفزيون."},
 en:{pairTitle:"TV pairing code",claim:"Connect",sub:"Your existing subscription code",send:"Send to TV",subNote:"Activation takes place on the TV. No new subscription is created.",search:"Search your TV library",pause:"Pause",resume:"Resume",stop:"Stop",up:"Volume up",down:"Volume down",leave:"Disconnect this phone",pending:"Approve pairing on your TV.",ready:"Connected to your TV.",error:"Connection unavailable. Reopen pairing on the TV.",sent:"Code queued. When it appears on TV, press Sign in.",empty:"No results.",searching:"Searching…",invalid:"Check the code.",chosen:"Selection sent to TV."}
};
Object.assign(words.ar,{welcome:"تلفزيونك في جوالك",intro:"افتح الربط من التلفزيون، ثم أدخل الرمز أو امسح رمز QR.",activationTitle:"تفعيل اشتراكك",remoteTitle:"التحكم بالتشغيل",remoteNote:"أرسل أوامر التشغيل إلى التلفزيون.",libraryTitle:"مكتبة التلفزيون",all:"الكل",movie:"أفلام",series:"مسلسلات",live:"مباشر",privacy:"ربط خاص · بموافقة التلفزيون",commandSent:"تم إرسال الأمر للتلفزيون.",retry:"تعذر إرسال الطلب. حاول مجددًا.",filteredEmpty:"لا توجد نتائج من هذا النوع ضمن النتائج الحالية.",selecting:"جاري إرسال الاختيار…",prompt:"اكتب حرفين أو أكثر للبحث."});
Object.assign(words.en,{welcome:"Your TV in your hands",intro:"Open pairing on your TV, then enter the code or scan its QR code.",activationTitle:"Activate your subscription",remoteTitle:"Playback controls",remoteNote:"Send playback commands to your TV.",libraryTitle:"TV library",all:"All",movie:"Movies",series:"Series",live:"Live",privacy:"Private pairing · approved on your TV",commandSent:"Command sent to TV.",retry:"Request failed. Try again.",filteredEmpty:"No matches of this type in the current results.",selecting:"Sending selection…",prompt:"Enter at least two characters."});
Object.assign(words.ar,{expired:"انتهت جلسة الربط. افتح رمزًا جديدًا من التلفزيون.",reconnecting:"جاري إعادة الاتصال بالتلفزيون…",limited:"طلبات كثيرة. حاول بعد قليل.",codeUnavailable:"الرمز منتهي أو مستخدم. اطلب رمزًا جديدًا من التلفزيون.",resultExpired:"انتهت صلاحية نتيجة البحث. ابحث مجددًا.",searchTimeout:"لم تصل نتائج من التلفزيون. أعد البحث.",activationUnknown:"لم يتم تأكيد استلام الكود. تحقق من التلفزيون قبل إعادة التفعيل."});
Object.assign(words.en,{expired:"Pairing expired. Open a new code on your TV.",reconnecting:"Reconnecting to your TV…",limited:"Too many requests. Try again shortly.",codeUnavailable:"This code has expired or was used. Request a new code on your TV.",resultExpired:"Search results expired. Search again.",searchTimeout:"No results received from the TV. Try searching again.",activationUnknown:"Code delivery was not confirmed. Check your TV before activating again."});
Object.assign(words.ar,{seekBack:"رجوع 10 ثوانٍ",seekForward:"تقديم 10 ثوانٍ",mute:"كتم / إلغاء الكتم"});
Object.assign(words.en,{seekBack:"Back 10 seconds",seekForward:"Forward 10 seconds",mute:"Toggle mute"});
Object.assign(words.ar,{overview:"نبذة عن العمل"});Object.assign(words.en,{overview:"About this title"});
Object.assign(words.ar,{seasons:"المواسم المحمّلة على التلفزيون",season:"الموسم",episodes:"حلقة",openSeries:"افتح المسلسل على التلفزيون لاختيار الحلقة."});
Object.assign(words.en,{seasons:"Seasons loaded on TV",season:"Season",episodes:"episodes",openSeries:"Open the series on your TV to choose an episode."});
Object.assign(words.ar,{episode:"حلقة",episodeBack:"العودة لنتائج البحث",previousPage:"السابق",nextPage:"التالي",episodeUnavailable:"الحلقات غير متاحة حاليًا. افتح المسلسل على التلفزيون."});
Object.assign(words.en,{episode:"Episode",episodeBack:"Back to search results",previousPage:"Previous",nextPage:"Next",episodeUnavailable:"Episodes unavailable. Open the series on your TV."});
Object.assign(words.ar,{inspectSeries:"تحميل المواسم والحلقات",seriesUnavailable:"تعذر تحميل المواسم الآن. أوقف المشاهدة على التلفزيون ثم أعد البحث.",inspectBack:"العودة للبحث"});
Object.assign(words.en,{inspectSeries:"Load seasons and episodes",seriesUnavailable:"Seasons unavailable. Stop playback on the TV, then search again.",inspectBack:"Back to search"});
Object.assign(words.ar,{xtHost:"عنوان السيرفر",xtUser:"اسم المستخدم",xtPass:"كلمة المرور",m3uUrl:"رابط M3U",invalidDraft:"تحقق من بيانات الاشتراك والرابط.",draftSent:"أُرسلت البيانات. راجعها وأكد الدخول على التلفزيون."});
Object.assign(words.en,{xtHost:"Server address",xtUser:"Username",xtPass:"Password",m3uUrl:"M3U URL",invalidDraft:"Check the subscription details and URL.",draftSent:"Details sent. Review and confirm sign-in on TV."});
let subscriptionType="code";
function chooseSubscription(type){
 subscriptionType=type;
 for(const [key,id] of [["code","codeFields"],["xtream","xtreamFields"],["m3u","m3uFields"]])el(id).hidden=key!==type;
 el("subscriptionTypes").querySelectorAll("button").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.type===type)));
}
function clearDraft(){for(const id of ["subscription","xtHost","xtUser","xtPass","m3uUrl"])el(id).value=""}
el("subscriptionTypes").onclick=e=>{const type=e.target.closest("button")?.dataset.type;if(!submitted&&["code","xtream","m3u"].includes(type)){clearDraft();chooseSubscription(type)}};
let lang=(navigator.language||"").startsWith("ar")?"ar":"en";
let token=null,mode=null,polling=false,epoch=0,queryTimer=null,lastSeq=0,shownSeq=0,submitted=false,failures=0,lastPollAt=0;
const t=k=>words[lang][k];
let artworkRefreshes=0,artworkRefreshAt=0;
let statusKey=null,rows=[],kind="all",resultState="prompt",queryRevision=0,searchQueue=null,searchWorker=false,selectionBusy=false,controlBusy=false,pollAfter=0,searchDeadline=0,resultUntil=0,episodeView=null,inspectView=false,parentUntil=0;
const status=k=>{statusKey=k;el("status").textContent=t(k);el("statusBox").hidden=false;el("statusBox").dataset.state=["pending","reconnecting","limited","selecting"].includes(k)?"pending":(["error","retry","invalid","expired","codeUnavailable","resultExpired","activationUnknown"].includes(k)?"error":"ready")};
function language(){
 document.documentElement.lang=lang;document.documentElement.dir=lang==="ar"?"rtl":"ltr";
 document.querySelectorAll("[data-i]").forEach(e=>e.textContent=t(e.dataset.i));
 el("language").textContent=lang==="ar"?"English":"العربية";
 if(statusKey)status(statusKey);
 display(rows);
 el("filters").setAttribute("aria-label",lang==="ar"?"نوع المحتوى":"Media type");
}
el("language").onclick=()=>{lang=lang==="ar"?"en":"ar";language()};
language();
const digits=s=>s.replace(/[٠-٩۰-۹]/g,c=>String(c.charCodeAt(0)-(c<="٩"?0x660:0x6f0)));
function normalize(s){
 const v=digits(s.trim());
 if(/^BC-[A-Za-z0-9_-]{24}$/.test(v))return v;
 const n=v.toUpperCase().replace(/[\s-]+/g,"");
 return /^(?:[0-9]{8,12}|[A-F0-9]{24})$/.test(n)?n:null;
}
async function api(path,body){
 const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),6000);
 try{
  const r=await fetch(root+path,{method:"POST",headers:{"Content-Type":"application/json","X-BLOFY-Connect-Client":"1"},credentials:"same-origin",cache:"no-store",redirect:"error",signal:controller.signal,body:JSON.stringify(body)});
  const data=await r.json().catch(()=>null);
  if(!r.ok){const error=new Error("request_failed");error.status=r.status;error.code=typeof data?.error==="string"?data.error:"";throw error}
  if(data?.ok!==true)throw new Error("invalid_response");
  return data;
 }finally{clearTimeout(timer)}
}
function reset(){
 epoch++;token=null;mode=null;submitted=false;failures=0;lastSeq=0;shownSeq=0;
 pollAfter=0;lastPollAt=0;searchDeadline=0;resultUntil=0;parentUntil=0;episodeView=null;inspectView=false;artworkRefreshes=0;artworkRefreshAt=0;
 clearTimeout(queryTimer);queryRevision++;searchQueue=null;rows=[];kind="all";resultState="prompt";selectionBusy=false;controlBusy=false;statusKey=null;el("statusBox").hidden=true;
 el("controls").querySelectorAll("button").forEach(b=>b.disabled=false);
 el("filters").querySelectorAll("button").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.kind==="all")));
 el("activate").hidden=true;el("remote").hidden=true;el("disconnect").hidden=true;
 el("pair").hidden=false;clearDraft();chooseSubscription("code");el("subscriptionTypes").hidden=true;el("query").value="";el("results").replaceChildren();
 el("claim").disabled=false;el("sendCode").disabled=false;
}
async function claim(data){
 const my=++epoch;
 el("claim").disabled=true;
 try{
  const d=await api("/phone/claim",data);if(my!==epoch)return;
  if(!/^[a-f0-9]{64}$/.test(d.phoneToken))throw Error("invalid_response");
  token=d.phoneToken;el("pair").hidden=true;el("disconnect").hidden=false;el("pin").value="";
  status("pending");poll();
 }catch(e){if(my===epoch){reset();status(e.status===409?"codeUnavailable":e.status===429?"limited":"error")}}
}
el("claim").onclick=()=>{
 const code=digits(el("pin").value.trim());
 if(!/^[0-9]{6}$/.test(code)){status("invalid");return}
 claim({code});
};
const posterUrl=raw=>typeof raw==="string"&&/^https:\/\/image\.tmdb\.org\/t\/p\/(?:w92|w154|w185|w342|w500|w780|original)\/[A-Za-z0-9_-]{1,150}\.(?:jpg|jpeg|png|webp)$/.test(raw)?raw.replace(/\/t\/p\/(?:w500|w780|original)\//,"/t/p/w185/"):null;
const validScore=v=>typeof v==="number"&&Number.isFinite(v)&&v>0&&v<=10;
const incompleteArt=items=>items.some(x=>x&&["movie","series"].includes(x.kind)&&(!posterUrl(x.poster)||!validScore(x.imdb)||!validScore(x.tmdb)));
function paintArtwork(b,item){
 const icon=b.querySelector(".result-icon"),copy=b.querySelector(".result-copy");
 if(!icon||!copy)return;
 const url=posterUrl(item.poster),old=b.querySelector(".result-poster");
 if(url&&old?.getAttribute("src")!==url){
  old?.remove();
  const image=document.createElement("img");image.className="result-poster";image.alt="";image.loading="eager";image.decoding="async";image.referrerPolicy="no-referrer";
  image.width=72;image.height=104;image.hidden=true;icon.hidden=false;
  let retried=false;
  const revision=queryRevision,my=epoch;
  const current=()=>my===epoch&&revision===queryRevision&&image.isConnected&&b.contains(image)&&image.getAttribute("src")===url&&resultState==="ready"&&Date.now()<resultUntil;
  image.addEventListener("load",()=>{if(current()){image.hidden=false;icon.hidden=true}});
  image.addEventListener("error",()=>{
   if(!current())return;
   image.hidden=true;icon.hidden=false;
   if(retried)return;
   retried=true;
   // A single retry for transient CDN/network failures. Never append
   // tokens or cache-busting query parameters to the validated URL.
   setTimeout(()=>{if(current()){image.removeAttribute("src");image.src=url}},1500);
  });
  b.insertBefore(image,copy);image.src=url;
 }else if(!url){old?.remove();icon.hidden=false}
 const oldScores=copy.querySelector(".result-scores");
 const scores=document.createElement("small");scores.className="result-scores";
 for(const key of ["imdb","tmdb"]){if(validScore(item[key])){const badge=document.createElement("span");badge.className="score-"+key;badge.textContent=(key==="imdb"?"IMDb":"TMDB")+" "+item[key].toFixed(1);scores.append(badge)}}
 if(scores.childNodes.length){if(oldScores?.textContent!==scores.textContent){oldScores?.remove();copy.append(scores)}}else oldScores?.remove();
}
function refreshArtwork(items){
 if(!Array.isArray(items)||items.length!==rows.length)return;
 const byHandle=new Map(items.map(x=>[x?.handle,x]));
 if(byHandle.size!==rows.length||!rows.every(x=>byHandle.get(x.handle)?.kind===x.kind))return;
 // Merge only optional verified artwork fields. No replacement of
 // selection capabilities, episode pagination, expiry or user focus.
 rows=rows.map(row=>{
  const fresh=byHandle.get(row.handle),merged={...row};
  if(posterUrl(fresh.poster))merged.poster=fresh.poster;
  for(const key of ["imdb","tmdb"])if(validScore(fresh[key]))merged[key]=fresh[key];
  return merged;
 });
 const lookup=new Map(rows.map(x=>[x.handle,x]));
 el("results").querySelectorAll(".result-card[data-handle]").forEach(card=>{
  const item=lookup.get(card.dataset.handle),button=card.querySelector("button");
  if(item&&button)paintArtwork(button,item);
 });
}
function display(items){
 const box=el("results");box.replaceChildren();
 if(inspectView&&!episodeView){
  const nav=document.createElement("div");nav.className="chips";
  const back=document.createElement("button");back.textContent=t("inspectBack");back.onclick=()=>el("query").oninput();nav.append(back);box.append(nav);
 }
 if(episodeView){
  const nav=document.createElement("div");nav.className="chips";
  const back=document.createElement("button");back.textContent=t("episodeBack");back.onclick=()=>{episodeView=null;el("query").oninput()};nav.append(back);
  for(const delta of [-1,1]){
   const b=document.createElement("button");b.textContent=t(delta<0?"previousPage":"nextPage");
   b.disabled=resultState!=="ready"||selectionBusy||episodeView.page+delta<0||(episodeView.page+delta)*12>=episodeView.count;
   b.onclick=()=>{if(episodeView&&resultState!=="searching")requestEpisodes({...episodeView,page:episodeView.page+delta})};nav.append(b);
  }
  box.append(nav);
 }
 if(resultState!=="ready"){const msg=document.createElement("p");msg.textContent=t(resultState);box.append(msg);return}
 const valid=items.filter(item=>item&&/^[a-f0-9]{64}$/.test(item.handle)&&typeof item.title==="string"&&["movie","series","live","episode"].includes(item.kind));
 const visible=valid.filter(item=>episodeView?item.kind==="episode":kind==="all"||item.kind===kind);
 if(!visible.length){const msg=document.createElement("p");msg.textContent=t(episodeView?"episodeUnavailable":inspectView?"seriesUnavailable":valid.length?"filteredEmpty":"empty");box.append(msg);return}
 for(const item of visible){
  const b=document.createElement("button"),icon=document.createElement("span"),copy=document.createElement("span"),title=document.createElement("strong"),meta=document.createElement("small"),arrow=document.createElement("span");
  icon.className="result-icon";icon.textContent={movie:"▣",series:"▤",live:"◉",episode:"▶"}[item.kind];icon.setAttribute("aria-hidden","true");
  copy.className="result-copy";title.textContent=item.title;meta.textContent=item.kind==="episode"?t("season")+" "+item.season+" · "+t("episode")+" "+item.episode:t(item.kind)+(item.year?" · "+item.year:"");copy.append(title,meta);
  arrow.className="result-arrow";arrow.textContent=lang==="ar"?"‹":"›";arrow.setAttribute("aria-hidden","true");b.append(icon,copy,arrow);paintArtwork(b,item);
  b.disabled=selectionBusy;
  b.onclick=async()=>{
   if(selectionBusy||resultState!=="ready")return;
   if(Date.now()>=resultUntil){rows=[];resultState="resultExpired";display(rows);status("resultExpired");return;}
   const my=epoch,revision=queryRevision;selectionBusy=true;setResultBusy(true);status("selecting");
   try{await send("select",item.handle);if(my===epoch&&revision===queryRevision)status("chosen")}
   catch(e){if(my===epoch&&revision===queryRevision)commandFailure(e,"resultExpired")}
   finally{if(my===epoch){selectionBusy=false;setResultBusy(false)}}
  };
  const card=document.createElement("article");card.className="result-card";card.dataset.handle=item.handle;card.append(b);
  if(typeof item.overview==="string"&&item.overview.trim()&&item.overview.length<=360){
   const d=document.createElement("details"),summary=document.createElement("summary"),p=document.createElement("p");
   summary.textContent=t("overview");p.textContent=item.overview;d.append(summary,p);card.append(d);
  }
  if(item.kind==="series"&&Array.isArray(item.seasons)&&item.seasons.length){
   const d=document.createElement("details"),summary=document.createElement("summary"),list=document.createElement("div");
   summary.textContent=t("seasons");list.className="season-list";
   for(const season of item.seasons.slice(0,16)){
    if(!season||!Number.isInteger(season.number)||!Number.isInteger(season.count)||season.count<1)continue;
    const row=document.createElement("button");row.textContent=t("season")+" "+season.number+" · "+season.count+" "+t("episodes");row.onclick=()=>requestEpisodes({handle:item.handle,season:season.number,count:season.count,page:0});list.append(row);
   }
   d.append(summary,list);card.append(d);
  }
  if(item.kind==="series"&&!inspectView&&(!Array.isArray(item.seasons)||!item.seasons.length)){
   const load=document.createElement("button");load.className="wide secondary";load.textContent=t("inspectSeries");
   load.disabled=selectionBusy;load.onclick=()=>inspectSeries(item.handle);card.append(load);
  }
  box.append(card);
 }
}
el("filters").onclick=e=>{
 const value=e.target.closest("button")?.dataset.kind;
 if(!["all","movie","series","live"].includes(value))return;
 kind=value;el("filters").querySelectorAll("button").forEach(b=>b.setAttribute("aria-pressed",String(b.dataset.kind===kind)));if(episodeView||inspectView){el("query").oninput()}else display(rows);
};
function setResultBusy(busy){el("results").querySelectorAll(".result-card>button,.season-list button").forEach(b=>b.disabled=busy)}
function commandFailure(e,fallback="retry"){
 if(e.status===401||e.status===403){reset();status("expired")}
 else if(e.status===429)status("limited");
 else if(e.code==="invalid_command"&&fallback==="resultExpired"){rows=[];resultState="resultExpired";display(rows);status("resultExpired")}
 else status(fallback==="resultExpired"?"retry":fallback);
}
async function send(type,value){
 if(!token)throw Error("no_session");
 return api("/phone/send",{token,message:{type,value}});
}
async function poll(){
 const now=Date.now();
 if(!token)return;
 // Expire displayed capabilities even during backoff or an in-flight request.
 if(resultState==="ready"&&now>=resultUntil){rows=[];resultState="resultExpired";display(rows)}
 if(resultState==="searching"&&searchDeadline&&now>=searchDeadline){queryRevision++;lastSeq=0;searchDeadline=0;searchQueue=null;rows=[];resultState="searchTimeout";display(rows)}
 if(polling||now<pollAfter)return;
 const waiting=mode==="remote"&&lastSeq>shownSeq&&resultState==="searching";
 const refreshing=mode==="remote"&&!document.hidden&&!selectionBusy&&resultState==="ready"&&lastSeq===shownSeq&&artworkRefreshes>0&&now>=artworkRefreshAt&&incompleteArt(rows);
 if(document.hidden&&!waiting&&now-lastPollAt<10000)return;
 if(now-lastPollAt<(waiting?1000:2500))return;
 lastPollAt=now;
 polling=true;const my=epoch,current=token,seq=lastSeq,revision=queryRevision;
 try{
  // A pending query needs only the authenticated result endpoint, not a
  // second sequential status round trip. Existing broker limits stay intact.
  if(waiting&&now<searchDeadline){
   const results=await api("/phone/results",{token:current});
   if(my!==epoch||revision!==queryRevision||seq!==lastSeq)return;
   failures=0;pollAfter=0;
   if(results.ready&&results.seq===seq){shownSeq=seq;rows=Array.isArray(results.items)?results.items:[];artworkRefreshes=!inspectView&&!episodeView&&incompleteArt(rows)?3:0;artworkRefreshAt=Date.now()+6000;resultState="ready";resultUntil=Math.min(Date.now()+110000,parentUntil||Infinity);if(Date.now()>=resultUntil){rows=[];resultState="resultExpired"}display(rows);if(statusKey==="reconnecting"||statusKey==="limited")status("ready")}
   return;
  }
  if(refreshing){
   artworkRefreshes--;artworkRefreshAt=Date.now()+12000;
   const update=await api("/phone/results",{token:current});
   if(my===epoch&&revision===queryRevision&&seq===lastSeq&&!selectionBusy&&resultState==="ready"&&Date.now()<resultUntil&&update.ready&&update.seq===seq){refreshArtwork(update.items);failures=0;pollAfter=0;}
   return;
  }
  const d=await api("/phone/status",{token:current});if(my!==epoch)return;
  failures=0;
  if(statusKey==="reconnecting"||statusKey==="limited")status("ready");
  if(!d.approved){status("pending");return}
  if(mode===null){if(!["remote","activate","activate_v2"].includes(d.mode))throw Error("invalid_mode");mode=d.mode;status("ready");el(mode==="activate_v2"?"activate":mode).hidden=false;el("subscriptionTypes").hidden=mode!=="activate_v2"}


 }catch(e){
  if(my===epoch){
   if(e.status===401||e.status===403){reset();status("expired")}
   else{failures++;pollAfter=Date.now()+(e.status===429?30000:Math.min(30000,2000*2**Math.min(failures,4)));status(e.status===429?"limited":"reconnecting")}
  }
 }finally{polling=false}
}
// Serialize search requests so an earlier query cannot arrive after a newer one.
async function drainSearch(){
 if(searchWorker)return;
 searchWorker=true;
 try{
  while(searchQueue){
   const job=searchQueue;searchQueue=null;
   if(job.my!==epoch||job.rev!==queryRevision)continue;
   try{
    const d=await send(job.type||"search",job.q);
    if(job.my===epoch&&job.rev===queryRevision){
     if(!Number.isSafeInteger(d.seq)||d.seq<=0)throw Error("invalid_search_sequence");
     lastSeq=d.seq;searchDeadline=Date.now()+35000;lastPollAt=0;poll();
    }
   }catch(e){if(job.my===epoch&&job.rev===queryRevision){
    if(e.status===401||e.status===403){reset();status("expired")}
    else{lastSeq=0;searchDeadline=0;resultState=e.status===429?"limited":"retry";display(rows)}
   }}
  }
 }finally{searchWorker=false}
}
function inspectSeries(handle){
 if(!token||selectionBusy||resultState!=="ready"||Date.now()>=resultUntil||!rows.some(x=>x.handle===handle&&x.kind==="series"))return;
 clearTimeout(queryTimer);
 const my=epoch,rev=++queryRevision;
 parentUntil=resultUntil;inspectView=true;episodeView=null;rows=[];lastSeq=0;shownSeq=0;searchDeadline=0;resultUntil=0;resultState="searching";display(rows);
 searchQueue={type:"inspect",q:handle,my,rev};drainSearch();
}
function requestEpisodes(view){
 if(!token||selectionBusy||resultState!=="ready"||!view||!Number.isInteger(view.page)||view.page<0||view.page*12>=view.count||Date.now()>=resultUntil)return;
 clearTimeout(queryTimer);
 const my=epoch,rev=++queryRevision;
 parentUntil=parentUntil?Math.min(parentUntil,resultUntil):resultUntil;
 episodeView=view;rows=[];lastSeq=0;shownSeq=0;searchDeadline=0;resultUntil=0;resultState="searching";display(rows);
 searchQueue={type:"episodes",q:view.handle+":"+view.season+":"+view.page,my,rev};drainSearch();
}
el("query").oninput=()=>{
 episodeView=null;inspectView=false;parentUntil=0;
 clearTimeout(queryTimer);
 const q=el("query").value.trim().slice(0,80),my=epoch,rev=++queryRevision;
 searchQueue=null;rows=[];lastSeq=0;shownSeq=0;searchDeadline=0;resultUntil=0;resultState=q.length<2?"prompt":"searching";display(rows);
 if(q.length<2)return;
 queryTimer=setTimeout(()=>{if(my===epoch&&rev===queryRevision){searchQueue={q,my,rev};drainSearch()}},250);
};
el("controls").onclick=async e=>{
 const c=e.target.closest("button")?.dataset.command;
 if(!c||controlBusy)return;
 const my=epoch;controlBusy=true;el("controls").querySelectorAll("button").forEach(b=>b.disabled=true);
 try{await send("control",c);if(my===epoch)status("commandSent")}
 catch(e){if(my===epoch)commandFailure(e)}
 finally{if(my===epoch){controlBusy=false;el("controls").querySelectorAll("button").forEach(b=>b.disabled=false)}}
};
el("sendCode").onclick=async()=>{
 if(submitted)return;
 let type="activation_code",value=normalize(el("subscription").value);
 if(subscriptionType!=="code"&&mode==="activate_v2"){
  type="external_draft";
  const d=subscriptionType==="xtream"?{kind:"xtream",host:el("xtHost").value.trim(),user:el("xtUser").value,pass:el("xtPass").value}:{kind:"m3u",url:el("m3uUrl").value.trim()};
  const address=d.host||d.url;
  try{const u=new URL(address);if(!["http:","https:"].includes(u.protocol)||u.username||u.password||u.hash||(d.kind==="xtream"&&(!d.user||!d.pass||u.search)))throw Error("invalid");value=JSON.stringify(d);if(new TextEncoder().encode(value).length>1800)throw Error("size")}catch{status("invalidDraft");return}
 }
 if(!value){status("invalid");return}
 submitted=true;el("sendCode").disabled=true;clearDraft();
 const my=epoch;
 try{const reply=await send(type,value);if(reply.accepted!==true||!Number.isSafeInteger(reply.seq)||reply.seq<=0)throw Error("unconfirmed_delivery");if(my===epoch)status(type==="external_draft"?"draftSent":"sent")}
 catch(e){if(my===epoch)commandFailure(e,"activationUnknown")} // no replay; delivery may already have occurred
};
el("disconnect").onclick=async()=>{
 const current=token;reset();
 if(current){try{await api("/phone/revoke",{token:current})}catch{}}
};
el("pin").addEventListener("keydown",e=>{if(e.key==="Enter"&&!el("claim").disabled)el("claim").click()});
el("subscription").addEventListener("keydown",e=>{if(e.key==="Enter"&&!el("sendCode").disabled)el("sendCode").click()});
window.setInterval(poll,500);
document.addEventListener("visibilitychange",()=>{if(!document.hidden)poll()});
const hash=new URLSearchParams(location.hash.slice(1)),qr=hash.get("qr");
history.replaceState(null,"",location.pathname);
if(qr&&/^[a-f0-9]{64}$/.test(qr))claim({qrToken:qr});
