import {api,normalizeItem,mediaPath,request,ApiError,resetCatalogCache,artworkCandidates} from "./api.mjs";
import {homeLayout,livePanelDimensions,initialChannelIndex} from "./native-layout.mjs";
import {forwardLiveTarget,liveRate,retryAllowed,RecoveryBudget,compatibleVodPath,durationSeconds} from "./playback-policy.mjs";
import {commentaryTracks,trackOptions,selectTrack,createCommentary} from "./tracks.mjs";
import {createLocalProfile,recordProgress,toggleFavorite} from "./local-profile.mjs";
import {createDownloads,localPlaybackAllowed,downloadEntry} from "./downloads.mjs";
import {createFocusPreview} from "./focus-preview.mjs";
import {verifyOfflinePermit,readOfflinePermit,storeOfflinePermit,clearOfflinePermit} from "./offline-access.mjs";
import {createChatContext} from "./chat-context.mjs";
const chatContext=createChatContext();
import {nativeHomeRows,resumeDetailsKey,castEntries} from "./home-rows.mjs";
import {getLocale,saveLocale,translate} from "./i18n.mjs";
const locale=getLocale();const tr=value=>translate(value,locale);
document.documentElement.lang=locale;document.documentElement.dir=locale==="en"?"ltr":"rtl";
const app=document.querySelector("#app");
function languageControl(){return button(locale==="ar"?"اللغة • العربية / English":"Language • English / العربية",()=>{if(activeDownload){alert(tr("أوقف التنزيل أولًا"));return;}if(saveLocale(locale==="ar"?"en":"ar"))location.reload();});}
let installPrompt=null;
let localProfile=null,downloads=null,activeDownload=null;
let accountBusy=false;const accountChannel=typeof BroadcastChannel==="function"?new BroadcastChannel("blofy-native-account-v1"):null;
const sections=[["home",tr("الرئيسية"),"⌂"],["live",tr("البث المباشر"),"▣"],["movie",tr("الأفلام"),"▰"],["series",tr("المسلسلات"),"▤"],["collections",tr("المجموعات"),"▦"],["downloads",tr("التنزيلات"),"↓"],["search",tr("البحث"),"⌕"],["ai",tr("المساعد الذكي"),"✧"],["settings",tr("الإعدادات"),"⚙"]];
const labels=Object.fromEntries(sections.map(([k,v])=>[k,v]));
const kinds=["live","movie","series"];
let section="home",main=null,screenController=null,player=null,session=null,liveItems=[];
const catalogMemory=new Map();let catalogProfile=null;
let playEpoch=0,pendingStop=null,stopChain=Promise.resolve(true);
function node(tag,cls,text){const e=document.createElement(tag);if(cls)e.className=cls;if(text!=null)e.textContent=text;return e;}
function logo(){const image=node("img","brand-logo");image.src="./assets/logo.svg";image.alt="BLOFY STREAM";return image;}
function icon(key){const e=node("span","native-icon");e.style.setProperty("--icon",`url("${new URL("../assets/"+key+".svg",import.meta.url).href}")`);e.setAttribute("aria-hidden","true");return e;}
function button(label,fn,cls="action"){const b=node("button",cls,label);b.type="button";b.addEventListener("click",fn);return b;}
function field(label,opts={}){const i=node("input","field");i.placeholder=label;i.setAttribute("aria-label",label);Object.assign(i,opts);return i;}
function note(text="",error=false){return node("p","status"+(error?" error":""),text);}
function message(e){return e instanceof ApiError?tr("تعذر إكمال الطلب • HTTP ")+e.status:tr("تعذر الاتصال بالخدمة");}
function safeArtwork(value){if(typeof value!=="string"||!value.trim())return "";try{const u=new URL(value);if(u.protocol==="https:"&&!u.username&&!u.password)return u.href;}catch{}return "";}
function artwork(item,cls="poster-art"){
 const urls=[...new Set([item.poster,...(item.artwork||[])].map(safeArtwork).filter(Boolean))];
 const fallback=()=>{const el=node("div",cls+" artwork-placeholder");if(cls==="channel-logo")el.append(icon("live"));else if(cls==="poster-art")el.append(icon(item.kind==="series"?"series":item.kind==="live"?"live":"movie"));return el;};
 if(!urls.length)return fallback();
 const image=node("img",cls);image.alt="";image.loading=cls==="hero-art"||cls==="channel-logo"?"eager":"lazy";image.decoding="async";image.referrerPolicy="no-referrer";
 if(cls==="hero-art")image.fetchPriority="high";
 let index=0;image.addEventListener("error",()=>{if(++index<urls.length)image.src=urls[index];else image.replaceWith(fallback());});image.src=urls[index];return image;
}
function updateLayout(){const spec=homeLayout({width:innerWidth,height:innerHeight,remote:matchMedia("(pointer: coarse)").matches===false&&innerWidth>=1000});for(const [k,v] of Object.entries({"gutter":spec.gutter,"rail-width":spec.railWidth,"rail-height":spec.railRowHeight,"poster-width":spec.posterWidth,"hero-height":spec.heroHeight,"action-height":spec.actionHeight}))document.documentElement.style.setProperty("--"+k,v+"px");}
addEventListener("resize",updateLayout);updateLayout();
function login(reason="",returnToAccount=false){
 resetCatalogCache();
 chatContext.select(null);chatContext.clear();clearOfflinePermit();activeDownload?.controller.abort();closePlayer();localProfile=null;downloads=null;screenController?.abort();session=null;liveItems=[];
 const wrap=node("section","login"),form=node("form","login-panel");
 const tabs=node("div","login-methods");tabs.setAttribute("role","group");tabs.setAttribute("aria-label",tr("طريقة تسجيل الدخول"));
 const content=node("div","login-fields"),status=note();status.setAttribute("role","status");
 const submit=node("button","action primary login-submit",tr("ابدأ المشاهدة"));submit.type="submit";
 const saved=button(tr("الاشتراكات المحفوظة"),()=>savedAccounts(form,{loginMode:true})),pair=button(tr("ربط CONNECT"),()=>pairConnect(form));
 const language=languageControl(),footer=node("div","login-options");footer.append(saved,pair);
 let mode="code",busy=false,revision=0,fields={},directAllowed=false;
 const choices=[["code",tr("الكود")],["xtream","Xtream"],["m3u","M3U"]];
 const tabButtons=choices.map(([key,label])=>{const b=button(label,()=>selectMode(key),"action login-method");b.dataset.mode=key;tabs.append(b);return b;});
 const back=returnToAccount?button(tr("العودة للاشتراك الحالي"),()=>enter().catch(()=>login())):null;
 function updateBusy(value){busy=value;for(const b of [...tabButtons,saved,pair,language,...(back?[back]:[])])b.disabled=value;for(const input of Object.values(fields))input.disabled=value;submit.disabled=value||(mode!=="code"&&!directAllowed);}
 function addField(key,label,opts={}){const group=node("label","login-field"),caption=node("span","login-field-label",label),input=field(label,{autocomplete:"off",dir:"ltr",spellcheck:false,autocapitalize:"none",...opts});input.classList.add("login-input");group.append(caption,input);content.append(group);fields[key]=input;return input;}
 async function selectMode(key,focus=true){
  if(busy)return;const rev=++revision;mode=key;directAllowed=false;
  for(const b of tabButtons)b.setAttribute("aria-pressed",String(b.dataset.mode===key));
  content.replaceChildren();fields={};submit.textContent=tr("ابدأ المشاهدة");
  if(key==="code"){
   const code=addField("code",tr("أدخل كود الاشتراك"),{inputMode:"text",maxLength:24});code.classList.add("code");code.placeholder=tr("أدخل كود الاشتراك");
   status.textContent=reason||tr("أدخل كود اشتراكك للبدء");reason="";
  }else if(key==="xtream"){
   addField("host",tr("عنوان السيرفر (Host)"),{type:"url",placeholder:"https://example.com",maxLength:2048});
   addField("username",tr("اسم المستخدم"),{maxLength:256,placeholder:tr("أدخل اسم المستخدم")});
   addField("password",tr("كلمة المرور"),{type:"password",maxLength:256,placeholder:tr("أدخل كلمة المرور")});
   status.textContent=tr("جارٍ التحقق من طرق الدخول…");
  }else{
   addField("url",tr("رابط القائمة"),{type:"url",placeholder:tr("ألصق رابط M3U هنا"),maxLength:2048});
   status.textContent=tr("جارٍ التحقق من طرق الدخول…");
  }
  updateBusy(false);if(focus)Object.values(fields)[0]?.focus();
  if(key!=="code"){
   try{const modes=await api.modes();if(rev!==revision||!content.isConnected)return;
    directAllowed=modes.direct===true;
    status.textContent=directAllowed?tr("أدخل بيانات الاشتراك من مزود بلوفي المعتمد"):tr("ربط الحسابات الخارجية غير متاح في هذه البيئة");
   }catch(e){if(rev!==revision||!content.isConnected)return;status.textContent=message(e);}
   updateBusy(false);
  }
 }
 form.append(logo(),node("div","brand","BLOFY STREAM"),node("p","",tr("تجربة مشاهدة سينمائية")),tabs,content,submit,status,node("p","",tr("اتصال آمن • BLOFY STREAM")),language,footer);
 if(back)form.append(back);
 form.addEventListener("submit",async e=>{
  e.preventDefault();if(busy||!content.isConnected||submit.disabled)return;
  if(mode==="code"){const code=fields.code.value.trim().toUpperCase();if(!/^(?:[0-9]{8,12}|[A-F0-9]{24})$/.test(code)){status.textContent=tr("تحقق من صيغة الكود");return;}}
  else if(!directAllowed||Object.values(fields).some(input=>!input.value.trim()||!input.checkValidity())){status.textContent=tr("تحقق من بيانات الاشتراك");return;}
  const currentMode=mode,payload=currentMode==="code"?fields.code.value.trim().toUpperCase():currentMode==="xtream"?{mode:currentMode,host:fields.host.value.trim(),username:fields.username.value,password:fields.password.value}:{mode:currentMode,url:fields.url.value.trim()};
  updateBusy(true);status.textContent=tr("جارٍ التحقق…");
  try{if(currentMode==="code")await api.redeem(payload);else await api.direct(payload);for(const input of Object.values(fields))input.value="";accountChannel?.postMessage("changed");await enter();}
  catch(e){status.textContent=message(e);}finally{updateBusy(false);}
 });
 wrap.append(form);app.replaceChildren(wrap);void selectMode("code");
}
async function pairConnect(form){
 form.replaceChildren(node("div","brand","BLOFY STREAM CONNECT"));
 const status=note(tr("جارٍ التحقق من خدمة الربط…")),back=button(tr("رجوع"),()=>login());
 form.append(status,back);
 try{
  const modes=await api.modes();if(!form.isConnected)return;
  if(modes.connect!==true){status.textContent=tr("خدمة CONNECT غير مفعّلة في هذه البيئة.");return;}
  status.textContent=tr("يدعم الربط اشتراكات المزود المعتمد فقط. قد يُستهلك كود الربط لمرة واحدة حتى إذا لم يكن المزود مدعومًا.");
  const code=field("BC-...",{maxLength:27,autocomplete:"off",dir:"ltr"});
  const submit=button(tr("ربط كود CONNECT"),async()=>{
   const value=code.value.trim();if(!/^BC-[A-Za-z0-9_-]{24}$/.test(value)){status.textContent=tr("أدخل كود CONNECT صحيحًا");return;}
   submit.disabled=true;back.disabled=true;code.disabled=true;status.textContent=tr("جارٍ ربط الاشتراك…");
   try{await api.pair(value);code.value="";accountChannel?.postMessage("changed");await enter();}
   catch(e){status.textContent=e.status===404?tr("انتهت صلاحية كود الربط أو استُخدم."):e.status===400?tr("الكود أو المزود غير مدعوم. قد تحتاج كودًا جديدًا."):message(e);}
   finally{submit.disabled=false;back.disabled=false;code.disabled=false;}
  },"action primary");
  code.addEventListener("keydown",e=>{if(e.key==="Enter"){e.preventDefault();if(!submit.disabled)submit.click();}});
  form.append(code,submit);code.focus();
 }catch(e){if(form.isConnected)status.textContent=message(e);}
}
function useSession(s){resetCatalogCache();chatContext.select(s.profileKey);if(catalogProfile!==s.profileKey){catalogMemory.clear();catalogProfile=s.profileKey;}
 if(pendingStop&&pendingStop.profile!==s.profileKey)pendingStop=null;
 session=s;localProfile=createLocalProfile(s.profileKey,localStorage);try{downloads=createDownloads({profile:s.profileKey});}catch{downloads=null;}
 buildShell();navigate(s.offlineOnly?"downloads":"home");
}
async function offlinePublicKey(){
 const r=await fetch("/offline-key.json",{credentials:"omit",cache:"no-store",redirect:"error",signal:AbortSignal.timeout(5000)});
 if(!r.ok)return null;const value=await r.json();return value.enabled===true?value.key:null;
}
async function refreshOfflinePermit(s){
 try{
  const key=await offlinePublicKey();if(!key||session!==s||s.offlineOnly)return false;
  const permit=await request("/api/native-offline/permit",{signal:AbortSignal.timeout(10000)});
  const checked=await verifyOfflinePermit(permit,key);
  if(session!==s||!checked||checked.profileKey!==s.profileKey)return false;
  return storeOfflinePermit(permit);
 }catch{return false;}
}
async function enter(){
 const s=await request("/api/session",{signal:AbortSignal.timeout(10000)});if(!s.active)throw new ApiError(401);
 clearOfflinePermit();useSession(s);void refreshOfflinePermit(s);
}
async function boot(){
 try{await enter();return;}catch(e){
  if(e instanceof ApiError||!(navigator.onLine===false||e instanceof TypeError||e.name==="TimeoutError"||e.name==="AbortError")){login();return;}
 }
 try{const checked=await verifyOfflinePermit(readOfflinePermit(),await offlinePublicKey());if(checked){useSession(checked);return;}}catch{}
 login(tr("لا يوجد اتصال أو تصريح مشاهدة محلية صالح. اتصل بالإنترنت للتحقق من اشتراكك."));
}
function installControl(){
 const b=button(tr("تثبيت BLOFY STREAM"),async()=>{
  if(!installPrompt){alert(tr("من قائمة المتصفح اختر تثبيت التطبيق أو إضافة إلى الشاشة الرئيسية، إذا كان الجهاز يدعم ذلك."));return;}
  const prompt=installPrompt;installPrompt=null;try{await prompt.prompt();await prompt.userChoice;}catch{}
 });
 return b;
}
window.addEventListener("beforeinstallprompt",e=>{e.preventDefault();installPrompt=e;});
window.addEventListener("appinstalled",()=>{installPrompt=null;});
function buildNav(cls){const rail=node("nav",cls);rail.setAttribute("aria-label",tr("أقسام بلوفي"));if(cls==="rail"){rail.append(logo());const account=button(tr("تبديل الاشتراك"),()=>navigate("settings"),"action quick-account");rail.append(account);}const visible=cls==="bottom-nav"?sections.filter(([key])=>["home","live","downloads","collections"].includes(key)):sections;for(const [key,label] of visible){const b=button("",()=>navigate(key),"nav");b.dataset.section=key;b.append(icon(key),node("span","",label));rail.append(b);}return rail;}
function buildShell(){if(session?.offlineOnly){main=node("section","main offline-shell");app.replaceChildren(main);return;}const shell=node("div","shell"),top=node("header","compact-header"),tabs=node("nav","compact-tabs");top.append(logo(),node("span","brand","BLOFY STREAM"),button(tr("تبديل الاشتراك"),()=>navigate("settings"),"action quick-account"));for(const key of ["search","ai","settings"]){const b=button("",()=>navigate(key),"compact-icon");b.setAttribute("aria-label",labels[key]);b.append(icon(key));top.append(b);}for(const key of ["live","movie","series"]){const b=button(labels[key],()=>navigate(key));b.dataset.section=key;tabs.append(b);}main=node("section","main");shell.append(buildNav("rail"),top,tabs,main,buildNav("bottom-nav"));app.replaceChildren(shell);}
function navigate(key){if(!session||!labels[key])return;if(session.offlineOnly)key="downloads";closePlayer();section=key;const shell=main.closest(".shell");if(shell)shell.dataset.screen=key;main.scrollTop=0;screenController?.abort();const ctrl=new AbortController();screenController=ctrl;for(const el of document.querySelectorAll("[data-section]")){if(el.dataset.section===key)el.setAttribute("aria-current","page");else el.removeAttribute("aria-current");}
const h=node("header","header"),welcome=node("div");welcome.append(node("div","kicker","BLOFY STREAM"),node("h1","",key==="home"?tr("ماذا تشاهد اليوم؟"):labels[key]));h.append(welcome);if(key!=="home"&&!session.offlineOnly){const back=button(tr("رجوع للرئيسية"),()=>navigate("home"),"action screen-back");back.prepend(icon("home"));h.append(back);}main.replaceChildren(h);const view=node("div","screen-content");view.dataset.view=key;main.append(view);
const work=key==="home"?home(view,ctrl.signal):kinds.includes(key)?listing(view,key,ctrl.signal):key==="search"?search(view,ctrl.signal):key==="settings"?settings(view):key==="collections"?collections(view,ctrl.signal):key==="ai"?aiChat(view,ctrl.signal):key==="downloads"?downloadScreen(view):unavailable(view,key);
Promise.resolve(work).catch(e=>{if(ctrl.signal.aborted)return;if(e.status===401){login(tr("انتهت جلسة الاشتراك"));return;}view.append(note(message(e),true),button(tr("إعادة المحاولة"),()=>navigate(key)));});}
async function aiChat(view,signal){
 const history=node("div","ai-history"),form=node("form","toolbar ai-composer"),input=field(tr("اسأل عن فيلم أو مسلسل أو ممثل"),{maxLength:160}),send=node("button","action primary",tr("إرسال"));send.type="submit";
 history.setAttribute("aria-live","polite");history.append(node("p","ai-bubble",tr("وش ودك تشاهد اليوم؟ ابحث معي في مكتبة اشتراكك.")));
 const reset=button(tr("محادثة جديدة"),()=>{chatContext.clear();history.replaceChildren(node("p","ai-bubble",tr("وش ودك تشاهد اليوم؟")));input.focus();});
 form.append(input,send);view.append(reset,history,form);
 const append=(text,user=false)=>{const bubble=node("p","ai-bubble"+(user?" user":""),text);history.append(bubble);return bubble;};
 form.onsubmit=async e=>{
  e.preventDefault();const text=input.value.trim();if(text.length<3||send.disabled)return;
  append(text,true);input.value="";send.disabled=true;reset.disabled=true;const progress=append(tr("جارٍ البحث…"));
  try{
   const result=await request("/api/ai/interpret",{method:"POST",body:{text,locale,previous:chatContext.previous()},signal});
   if(signal.aborted)return;
   if(result?.ok!==true)throw Error("AI unavailable");chatContext.add(text);
   const suggested=[result.title,...(Array.isArray(result.suggestedTitles)?result.suggestedTitles:[])].filter(t=>typeof t==="string"&&t.trim().length>=3).map(t=>t.trim().slice(0,75));
   const terms=[...new Set(suggested)].slice(0,3);const matches=node("div","ai-results");
   let failures=0,count=0;const found=new Set();
   // Model text is a suggestion, never proof that an item exists.
   for(const term of terms){
    const pages=await Promise.allSettled(["movie","series"].map(kind=>api.page(kind,{query:term,limit:12},signal)));
    if(signal.aborted)return;
    pages.forEach((p,i)=>{if(p.status!=="fulfilled"){failures++;return;}const kind=["movie","series"][i];const items=(p.value.items||[]).map(row=>normalizeItem(kind,row)).filter(Boolean).filter(row=>{const key=kind+":"+row.id;if(found.has(key))return false;found.add(key);return true;});count+=items.length;shelf(matches,labels[kind]+" · "+term,items);});
   }
   progress.textContent=typeof result.reply==="string"&&result.reply.trim()?result.reply.trim().slice(0,550):tr("تم تحليل طلبك.");
   if(terms.length){append(count?tr("هذه نتائج البحث الفعلية في اشتراكك، وليست اقتراحات مؤكدة من النموذج."):failures?tr("تعذر التحقق من بعض نتائج المكتبة."):tr("لم أجد هذه العناوين في المكتبة."));if(count)history.append(matches);}
   else append(tr("اذكر عنوانًا محددًا إذا أردت التحقق من توفره."));
  }catch(e){if(!signal.aborted)progress.textContent=message(e);}
  finally{if(!signal.aborted){send.disabled=false;reset.disabled=false;input.focus();}}
 };
}
function downloadButton(item){
 const b=button(tr("تنزيل"),()=>{if(!downloads?.supported){b.textContent=tr("التخزين المحلي غير مدعوم");return;}try{downloadEntry(item);}catch{b.textContent=tr("صيغة غير مدعومة للتنزيل");return;}void startDownload(item,b);});
 try{downloadEntry(item);if(!downloads?.supported)b.disabled=true;}catch{b.disabled=true;}
 return b;
}
async function startDownload(item,trigger){
 if(activeDownload){trigger.textContent=tr("يوجد تنزيل جارٍ");return;}
 if(!localPlaybackAllowed(session)){trigger.textContent=tr("تحقق من صلاحية الاشتراك");return;}
 const store=downloads,controller=new AbortController(),job={item,controller,progress:0,status:tr("جارٍ التحضير"),store};activeDownload=job;
 trigger.disabled=true;
 const update=()=>{trigger.textContent=job.status;document.dispatchEvent(new Event("blofy-download-change"));};
 try{
  ++playEpoch;if(!await disposePlayer())throw Error("previous_session_busy");
  if(controller.signal.aborted||downloads!==store)throw Error("download_cancelled");
  const verified=await api.session();if(!verified.active||verified.profileKey!==session?.profileKey||downloads!==store)throw Error("subscription_required");
  await store.download(item,{signal:controller.signal,onProgress:(n,total)=>{const progress=Math.floor(n/total*100);if(progress!==job.progress){job.progress=progress;job.status=tr("جارٍ التنزيل ")+progress+"%";update();}}});
  job.status=tr("تم التنزيل");if(session&&!session.offlineOnly)void refreshOfflinePermit(session);
 }catch(e){job.status=controller.signal.aborted?tr("أُلغي التنزيل"):tr("تعذر إكمال التنزيل: ")+(e.message==="already_downloaded"?tr("الملف محفوظ مسبقًا"):e.message==="storage_full"||e.name==="QuotaExceededError"?tr("المساحة غير كافية"):e.message==="download_file_over_32gib"?tr("حجم الملف يتجاوز 32 جيجابايت"):e.message==="download_incomplete_range"?tr("المصدر يرسل جزءًا فقط من الملف"):e.message==="download_mime_invalid"||e.message==="download_encoded_body"?tr("استجابة المصدر ليست ملف فيديو صالحًا للتنزيل"):["download_unverified","download_missing_length"].includes(e.message)?tr("المصدر لا يرسل حجمًا موثوقًا للملف"):e.message==="download_size_mismatch"?tr("انقطع الملف قبل اكتماله"):/^download_http_\d{3}$/.test(e.message)?tr("تعذر التحميل من المصدر • HTTP ")+e.message.slice(-3):tr("تحقق من المصدر والمساحة"));}
 finally{if(activeDownload===job)activeDownload=null;trigger.disabled=false;update();}
}
function downloadScreen(view){
 const status=note(),list=node("div");if(session?.offlineOnly){const banner=node("section","surface preferences");banner.append(node("h2","",tr("وضع المشاهدة دون اتصال")),node("p","",tr("التصريح المحلي صالح حتى ")+new Date(session.expiresAt).toLocaleString(locale==="ar"?"ar-SA":"en-US")),button(tr("العودة للاتصال"),async()=>{try{await enter();}catch{alert(tr("لم يتم الاتصال بالخدمة بعد."));}}),button(tr("إنهاء المشاهدة المحلية"),()=>login()));view.append(banner);}view.append(status,list);
 const signal=screenController.signal;
 function render(){
  list.replaceChildren();const store=downloads;
  if(!store?.supported){status.textContent=tr("هذا المتصفح لا يدعم التخزين المحلي المطلوب.");return;}
  const job=activeDownload;
  status.textContent=job?.store===store?job.status:tr("التنزيلات محفوظة على هذا الجهاز، ويشترط اشتراك صالح للمشاهدة.");
  if(job?.store===store){list.append(node("p","",job.item.title),button(tr("إلغاء التنزيل"),()=>job.controller.abort()));}
  const entries=store.list();
  if(!entries.length&&!job)list.append(note(tr("لا توجد تنزيلات مكتملة")));
  for(const item of entries){
   const row=node("section","surface download-row"),copy=node("div");
   copy.append(node("strong","",item.title||item.id),node("small","",Math.round(item.bytes/1048576)+" MB"));
   row.append(copy,button(tr("مشاهدة"),()=>play(item,{offline:true}),"action primary"),button(tr("حذف"),async()=>{if(!confirm(tr("حذف هذا التنزيل من الجهاز؟")))return;try{await store.remove(item);render();}catch{status.textContent=tr("تعذر حذف الملف");}}));list.append(row);
  }
 }
 document.addEventListener("blofy-download-change",render,{signal});render();
}
function unavailable(view,key){view.append(node("p","empty",key==="downloads"?tr("التنزيلات دون اتصال تحتاج تكامل التخزين الآمن ولم تُفعّل في هذه النسخة."):tr("المساعد الذكي لم يُربط بعد.")));}
function poster(item){const b=button("",()=>openItem(item),"poster");b.append(artwork(item),node("strong","",item.title||tr("بدون اسم")));if(Number(item.rating)>0)b.append(node("small","kicker","★ "+Number(item.rating).toFixed(1)));return b;}
function shelf(view,title,items){if(!items.length)return;const s=node("section","shelf"),row=node("div","shelf-row");s.append(node("h2","",title),row);row.append(...items.map(poster));view.append(s);}
async function home(view,signal){
 const hero=node("section","hero"),copy=node("div","hero-copy");hero.append(copy);
 copy.append(node("div","kicker","BLOFY STREAM"),node("h2","",tr("كل المحتوى في مكان واحد")),node("p","",tr("الأفلام والمسلسلات والقنوات المباشرة")));
 const actions=node("div","actions");actions.append(button(tr("شاهد الآن"),()=>navigate("live"),"action primary"),button(tr("استكشف الأفلام"),()=>navigate("movie")));copy.append(actions);view.append(hero);
 const prefs=localProfile?.preferences(),history=localProfile?.history()||[];
 const resumeSlot=node("div","continue-slot");view.append(resumeSlot);
 const resume=history.filter(x=>x.kind!=="live").slice(0,12).map(x=>({...x,resumeEntry:true}));
 const renderResume=()=>{resumeSlot.replaceChildren();if(prefs?.showContinue)shelf(resumeSlot,tr("متابعة المشاهدة"),resume);};renderResume();
 const movieSlot=node("div"),seriesSlot=node("div"),extraSlot=node("div");view.append(movieSlot,seriesSlot,extraSlot);
 let featured=null;
 const fetchKind=async(kind,slot)=>{const loading=note(tr("جارٍ التحميل…"));slot.append(loading);try{const result=await api.page(kind,{limit:30},signal);if(signal.aborted)return [];const items=(result.items||[]).map(x=>normalizeItem(kind,x)).filter(Boolean).slice(0,22);slot.replaceChildren();shelf(slot,kind==="movie"?tr("أحدث الأفلام"):tr("أحدث المسلسلات"),items);if(!items.length)slot.append(note(tr("لا توجد نتائج")));if(items.length&&!featured){featured=items.find(x=>safeArtwork(x.poster))||items[0];hero.prepend(artwork(featured,"hero-art"));copy.querySelector("h2").textContent=featured.title;actions.firstChild.replaceWith(button(tr("شاهد الآن"),()=>openItem(featured),"action primary"));}return items;}catch(e){if(signal.aborted)return [];if(e.status===401){login(tr("انتهت جلسة الاشتراك"));return [];}slot.replaceChildren(note(message(e),true),button(tr("إعادة المحاولة"),()=>navigate("home")));return [];}};
 const [movies,series,categories]=await Promise.all([fetchKind("movie",movieSlot),fetchKind("series",seriesSlot),api.categories("movie",signal).catch(()=>[])]);if(signal.aborted)return;
 for(const row of resume){const found=row.kind==="movie"?movies.find(x=>x.id===row.id):series.find(x=>x.id===row.seriesId);if(found){row.poster=found.poster;row.artwork=found.artwork;}}renderResume();
 // Fetch at most four missing titles, sequentially, only for visible history.
 // Never store artwork URLs or change the playback episode identifier.
 if(prefs?.showContinue)void (async()=>{
  const pending=resume.filter(row=>!row.poster&&resumeDetailsKey(row)).slice(0,4);
  const cache=new Map();
  for(const row of pending){
   if(signal.aborted)return;
   const key=resumeDetailsKey(row),id=key.join(":");
   try{
    let details=cache.get(id);if(!details){details=await api.details(...key,signal);cache.set(id,details);}
    if(signal.aborted)return;
    const info=details.info||{};
    const candidates=artworkCandidates({...details.movie_data,...info,cover:info.cover||info.movie_image||info.cover_big});
    if(candidates.length){
     row.poster=candidates[0];row.artwork=candidates;
     const card=resumeSlot.querySelectorAll(".poster")[resume.indexOf(row)];
     const current=card?.firstElementChild;if(current)current.replaceWith(artwork(row));
    }
   }catch{if(signal.aborted)return;}
  }
 })();
 const rows=nativeHomeRows(movies,series,Array.isArray(categories)?categories:[],history);
 shelf(extraSlot,tr("لك خصيصًا"),rows.recommended);shelf(extraSlot,tr("أفلام الأكشن"),rows.action);shelf(extraSlot,tr("أفلام الكوميديا"),rows.comedy);shelf(extraSlot,tr("أفلام الدراما"),rows.drama);
 if(prefs?.showRecent)shelf(extraSlot,tr("آخر القنوات"),history.filter(x=>x.kind==="live").slice(0,12));
 shelf(extraSlot,tr("الأعلى تقييمًا من المحتوى المعروض"),rows.rated);shelf(extraSlot,tr("4K • UHD (حسب تسمية المصدر)"),rows.uhd);
}
async function listing(view,kind,signal){
 const live=kind==="live",toolbar=node("form","toolbar catalog-search"),input=field(tr("بحث في القسم"),{type:"search"}),go=node("button","action primary",tr("بحث"));go.type="submit";toolbar.append(input,go);
 const body=node("div","catalog-body"+(live?" live-browser":"")),rail=node("aside","category-rail surface"),categories=node("div","category-list"),pane=node("section","catalog-pane"),results=node("div",live?"channels":"grid"),status=note(),more=button(tr("عرض المزيد"),()=>load(false),"action load-more");
 rail.append(node("h3","",tr("التصنيفات")),categories);pane.append(results,status,more);body.append(rail,pane);view.append(toolbar,body);more.hidden=true;
 const remembered=catalogMemory.get(kind)||{};let category=remembered.category||"",offset=0,revision=0,loading=false,requestController=null,timer=null,previewHost=null,previewTitle=null;
 input.value=remembered.query||"";
 if(live){previewHost=node("section","surface browser-preview");previewTitle=node("h3","",tr("معاينة القناة"));previewHost.append(previewTitle,node("div","preview-stage"),note(tr("اختر قناة للمعاينة")));body.append(previewHost);}
 const preview=createFocusPreview({enabled:()=>live&&!matchMedia("(max-width:599px)").matches,canPlay:item=>!signal.aborted&&previewHost?.isConnected&&!activeDownload&&(!player||player.previewHost===previewHost.querySelector(".preview-stage"))&&player?.item.id!==item.id,play:item=>void showPreview(item),delay:650});
 function showPreview(item){if(!previewHost||signal.aborted||activeDownload)return;previewTitle.textContent=item.title;return play(item,{previewHost:previewHost.querySelector(".preview-stage"),rows:liveItems});}
 function stopPreview(){preview.clear();if(previewHost&&player?.previewHost===previewHost.querySelector(".preview-stage")){++playEpoch;void disposePlayer(false);}}
 signal.addEventListener("abort",()=>{clearTimeout(timer);preview.clear();requestController?.abort();stopPreview();},{once:true});
 function categoryButton(id,label){const btn=button(label,()=>{category=id;for(const el of categories.children)el.setAttribute("aria-pressed",String(el.dataset.category===id));void load(true);},"channel category-button");btn.dataset.category=id;btn.setAttribute("aria-pressed",String(category===id));categories.append(btn);}
 categoryButton("",tr("جميع التصنيفات"));
 async function load(reset){
  if(loading&&!reset)return;const rev=++revision;requestController?.abort();requestController=new AbortController();const activeSignal=AbortSignal.any([signal,requestController.signal]);loading=true;more.disabled=true;
  if(reset){catalogMemory.set(kind,{category,query:input.value});offset=0;results.replaceChildren();stopPreview();if(live)liveItems=[];}
  status.textContent=tr("جارٍ التحميل…");
  try{const p=await api.page(kind,{offset,limit:30,category,query:input.value},activeSignal);if(activeSignal.aborted||rev!==revision)return;
   const rows=(p.items||[]).map(x=>normalizeItem(kind,x)).filter(Boolean);if(live)liveItems=[...new Map([...liveItems,...rows].map(x=>[x.id,x])).values()];
   for(const item of rows){if(!live){results.append(poster(item));continue;}const btn=button("",()=>{preview.clear();openItem(item);},"channel");btn.setAttribute("aria-label",item.title);btn.append(artwork(item,"channel-logo"));btn.append(node("span","",item.title));btn.addEventListener("focus",()=>preview.focus(item));btn.addEventListener("pointerenter",()=>preview.focus(item));btn.addEventListener("blur",()=>preview.clear());btn.addEventListener("pointerleave",()=>preview.clear());results.append(btn);}
   status.textContent=results.children.length?"":tr("لا توجد نتائج");offset=Number(p.nextOffset)||offset+rows.length;more.hidden=!p.hasMore||!rows.length||offset>10000;
   if(live&&reset&&rows.length&&!matchMedia("(max-width:599px)").matches)preview.focus(rows[0]);
  }catch(e){if(!activeSignal.aborted&&rev===revision){if(e.status===401){login(tr("انتهت جلسة الاشتراك"));return;}status.textContent=message(e);}}finally{if(rev===revision){loading=false;more.disabled=false;}}
 }
 toolbar.onsubmit=e=>{e.preventDefault();clearTimeout(timer);void load(true);};input.addEventListener("input",()=>{clearTimeout(timer);requestController?.abort();timer=setTimeout(()=>void load(true),750);});
 void api.categories(kind,signal).then(data=>{if(signal.aborted)return;for(const c of Array.isArray(data)?data:[]){const id=String(c.category_id);if(/^[1-9][0-9]{0,14}$/.test(id))categoryButton(id,String(c.category_name||id));}if(category&&!Array.from(categories.children).some(b=>b.dataset.category===category)){category="";categories.firstElementChild?.setAttribute("aria-pressed","true");void load(true);}}).catch(()=>{if(!signal.aborted)rail.append(note(tr("تعذر تحميل التصنيفات"),true));});
 await load(true);
}
async function collections(view,signal){const p=await api.page("movie",{limit:48},signal);if(signal.aborted)return;const rows=(p.items||[]).map(x=>normalizeItem("movie",x)).filter(Boolean).sort((a,b)=>(Number(b.rating)||0)-(Number(a.rating)||0));shelf(view,tr("الأعلى تقييمًا ضمن الصفحة المحملة"),rows);}
async function search(view,signal){
 const bar=node("form","toolbar"),q=field(tr("ابحث عن قناة أو فيلم أو مسلسل"),{type:"search"}),submit=node("button","action primary",tr("بحث")),results=node("div");submit.type="submit";bar.append(q,submit);view.append(bar,results);let version=0,controller=null,timer=null;
 signal.addEventListener("abort",()=>{clearTimeout(timer);controller?.abort();},{once:true});
 async function find(){const text=q.value.trim(),v=++version;controller?.abort();results.replaceChildren();if(!text)return;controller=new AbortController();const active=AbortSignal.any([signal,controller.signal]);for(const kind of kinds){const group=node("section","search-group");group.append(node("h2","",labels[kind]),note(tr("جارٍ البحث…")));results.append(group);void api.page(kind,{query:text,limit:30},active).then(p=>{if(active.aborted||v!==version)return;const rows=(p.items||[]).map(x=>normalizeItem(kind,x)).filter(Boolean);group.replaceChildren();if(rows.length)shelf(group,labels[kind],rows);else group.append(node("h2","",labels[kind]),note(tr("لا توجد نتائج")));}).catch(()=>{if(!active.aborted&&v===version)group.replaceChildren(node("h2","",labels[kind]),note(tr("تعذر البحث في ")+labels[kind],true));});}}
 bar.onsubmit=e=>{e.preventDefault();clearTimeout(timer);void find();};q.addEventListener("input",()=>{clearTimeout(timer);controller?.abort();timer=setTimeout(()=>void find(),750);});
}
async function openItem(item){
 if(item.resumeEntry||item.kind==="live"){play(item);return;}
 screenController?.abort();const ctrl=new AbortController();screenController=ctrl;
 const shell=main.closest(".shell");if(shell)shell.dataset.screen="details";main.scrollTop=0;main.replaceChildren(button(tr("رجوع"),()=>navigate(section),"action detail-back"));
 const panel=node("section","surface detail native-detail"),copy=node("div","detail-copy");
 panel.append(artwork(item),copy);copy.append(node("h2","",item.title),note(tr("جارٍ تحميل التفاصيل…")));main.append(panel);
 try{
  const d=await api.details(item.kind,item.id,ctrl.signal);if(ctrl.signal.aborted)return;
  const info=d.info||{},overview=String(info.plot||info.description||""),title=node("h2","",item.title),description=node("p","detail-overview",overview);
  const duration=durationSeconds(info.duration_secs??info.duration??d.movie_data?.duration_secs);
  const meta=node("div","detail-badges");for(const value of [String(info.releaseDate||info.releasedate||info.year||"").slice(0,10),duration?Math.round(duration/60)+" "+tr("دقيقة"):"",Number(info.rating||item.rating)>0?"★ "+Number(info.rating||item.rating).toFixed(1):"",String(info.genre||item.genre||"").slice(0,120)].filter(Boolean))meta.append(node("span","detail-badge",value));
  const actions=node("div","actions detail-actions");copy.replaceChildren(title,meta,description,actions);
  if(item.kind==="movie"){
   const movie={...item,extension:d.movie_data?.container_extension||item.extension,duration};
   actions.append(button(tr("شاهد الآن"),()=>play(movie),"action primary"),downloadButton(movie));
  }else{
   const seasons=Object.entries(d.episodes||{}).filter(([,eps])=>Array.isArray(eps)&&eps.length),seasonRow=node("div","actions season-tabs"),episodeList=node("section","episode-list");
   const choose=(season,eps)=>{episodeList.replaceChildren(node("h3","",tr("الموسم ")+season));for(const el of seasonRow.children)el.setAttribute("aria-pressed",String(el.dataset.season===season));
    for(const ep of eps){if(!/^[1-9][0-9]{0,14}$/.test(String(ep.id)))continue;
     const episode={kind:"series",seriesId:item.id,id:String(ep.id),title:String(ep.title||item.title),extension:ep.container_extension||"mp4",duration:durationSeconds(ep.info?.duration_secs??ep.info?.duration)};
     const row=node("div","episode-row surface"),playEpisode=button(episode.title,()=>play(episode),"channel");row.append(playEpisode,downloadButton(episode));episodeList.append(row);}
   };
   for(const [season,eps] of seasons){const tab=button(tr("الموسم ")+season,()=>choose(season,eps));tab.dataset.season=season;seasonRow.append(tab);}
   if(seasons.length){const section=node("section","shelf season-section");section.append(node("h2","",tr("المواسم والحلقات")),seasonRow,episodeList);main.append(section);choose(...seasons[0]);actions.append(button(tr("المواسم والحلقات"),()=>{section.scrollIntoView({block:"start"});seasonRow.firstElementChild?.focus();},"action primary"));}else copy.append(note(tr("لا توجد حلقات")));
  }
  if(overview&&!/[\u0600-\u06ff]/.test(overview)){
   const translate=button(tr("ترجمة الوصف"),async()=>{translate.disabled=true;try{const data=await request("/api/ai/translate",{method:"POST",body:{title:item.title.slice(0,250),overview:overview.slice(0,3500)},signal:ctrl.signal});if(!ctrl.signal.aborted&&data.ok===true&&typeof data.translatedOverview==="string"){description.textContent=data.translatedOverview.slice(0,5500);if(data.translatedTitle)title.textContent=data.translatedTitle;translate.remove();}}catch(e){if(!ctrl.signal.aborted)translate.textContent=tr("تعذرت الترجمة • أعد المحاولة");}finally{translate.disabled=false;}});actions.append(translate);
  }
  const names=castEntries(info);
  if(names.length){const cast=node("section","cast-section");cast.append(node("h3","",tr("طاقم العمل")));const cards=node("div","cast-row");for(const entry of names){const card=node("span","cast-card");const photo=safeArtwork(entry.photo);if(photo){const image=artwork({poster:photo,kind:"movie"},"cast-photo");card.append(image);}card.append(node("span","",entry.name));cards.append(card);}cast.append(cards);copy.append(cast);}
 }catch(e){if(!ctrl.signal.aborted)copy.append(note(message(e),true));}
}
function flushStop(){
 stopChain=stopChain.catch(()=>false).then(async()=>{
  const record=pendingStop;if(!record)return true;const target=record.path;
  try{const response=await fetch(target,{method:"POST",body:"{}",headers:{"Content-Type":"application/json"},credentials:"same-origin",cache:"no-store",redirect:"error",signal:AbortSignal.timeout(5000)});
   if(!response.ok&&![404,410].includes(response.status))return false;
   if(response.ok){const result=await response.json().catch(()=>null);if(result?.ok===false)return false;}
   if(pendingStop===record)pendingStop=null;return true;
  }catch{return false;}
 });
 return stopChain;
}
function disposePlayer(restoreFocus=true,skipRemoteStop=false){
 const p=player;player=null;
 if(p){p.saveProgress?.();p.preview?.clear();p.controller.abort();p.commentary?.stop();clearTimeout(p.audioWait);clearInterval(p.watchdog);clearTimeout(p.retryTimer);p.video.pause();p.hls?.destroy();p.video.removeAttribute("src");p.video.load();if(p.objectUrl)URL.revokeObjectURL(p.objectUrl);p.root.remove();if(p.stop&&!skipRemoteStop)pendingStop={path:p.stop,profile:p.profile};if(restoreFocus)p.previous?.focus();}
 if(skipRemoteStop){pendingStop=null;return Promise.resolve(true);}
 return flushStop();
}
function closePlayer(){++playEpoch;void disposePlayer();}
function liveWindow(video){
 try{const r=video.seekable;if(!r.length)return null;const i=r.length-1;const start=r.start(i),end=r.end(i);return Number.isFinite(start)&&Number.isFinite(end)&&end>start?{start,end}:null;}catch{return null;}
}
function bufferAhead(video){
 try{const t=video.currentTime;for(let i=0;i<video.buffered.length;i++){if(video.buffered.start(i)<=t&&video.buffered.end(i)>=t)return video.buffered.end(i)-t;}}catch{}return 0;
}
function moveToLive(p,manual=false){
 const range=liveWindow(p.video);if(!range)return false;
 const current=p.video.currentTime,target=forwardLiveTarget({current,...range,targetLatency:6,maxLatency:manual?7:12});
 if(target===null)return false;
 try{p.video.currentTime=target;return true;}catch{return false;}
}
function attachLivePanel(p,initialRows){
 const panel=node("aside","surface live-panel"),heading=node("div","panel-heading"),input=field(tr("بحث عن قناة"),{type:"search"}),list=node("div","panel-channels"),status=note(),more=button(tr("عرض المزيد"),()=>load(false));
 panel.hidden=true;panel.setAttribute("aria-label",tr("قائمة القنوات"));
 heading.append(node("h3","",tr("القنوات")),button(tr("إغلاق"),()=>toggle(false)));
 const searchBar=node("form","toolbar");const submit=node("button","action",tr("بحث"));submit.type="submit";searchBar.append(input,submit);
 const controls=node("div","actions");controls.append(button(tr("المعلقين"),()=>showCommentary(p)),button(tr("المزيد"),()=>{extra.hidden=!extra.hidden;}));
 const categorySelect=node("select","field panel-category");categorySelect.setAttribute("aria-label",tr("التصنيفات"));const allCategory=node("option","",tr("جميع التصنيفات"));allCategory.value="";categorySelect.append(allCategory);
 const extra=node("div","actions");extra.hidden=true;
 extra.append(button(tr("المسارات الصوتية"),()=>showTracks(p,"audio")),button(tr("الترجمات"),()=>showTracks(p,"subtitle")),button(tr("دليل البرامج"),()=>showEpg(p)),button(tr("معلومات البث"),()=>{status.textContent=(p.video.videoWidth||0)+" × "+(p.video.videoHeight||0)+" • HLS";}),button(tr("إعادة الاتصال"),()=>play(p.item,{panel:true,rows,budget:new RecoveryBudget()})));
 const tabs=node("div","actions channel-tabs");
 let mode="all";const tabButtons=[];for(const [key,label] of [["all",tr("الكل")],["favorite",tr("المفضلة")],["recent",tr("الأخيرة")]]){const tab=button(label,()=>{mode=key;render();});tab.dataset.mode=key;tabButtons.push(tab);tabs.append(tab);}
 const favorite=button(tr("المفضلة"),()=>{const store=localProfile;if(store){store.saveFavorites(toggleFavorite(store.favorites(),p.item));render();}});extra.prepend(favorite);
 panel.append(heading,tabs,categorySelect,searchBar,list,more,controls,extra,status);p.root.append(panel);
 let rows=initialRows.some(row=>row.id===p.item.id)?[...initialRows]:[p.item,...initialRows],offset=initialRows.length,revision=0,loading=false,hasMore=true,queried=false,loadedInitial=false;
 let category=p.item.categoryId||"";
 if(category){const selected=node("option","",tr("التصنيفات"));selected.value=category;categorySelect.append(selected);categorySelect.value=category;}
 void api.categories("live",p.controller.signal).then(data=>{if(player!==p)return;for(const c of Array.isArray(data)?data:[]){const id=String(c.category_id);if(!/^[1-9][0-9]{0,14}$/.test(id))continue;const existing=Array.from(categorySelect.options).find(o=>o.value===id);if(existing)existing.textContent=String(c.category_name||id);else{const option=node("option","",String(c.category_name||id));option.value=id;categorySelect.append(option);}}}).catch(()=>{});
 categorySelect.onchange=()=>{category=categorySelect.value;mode="all";void load(true);};
 const preview=createFocusPreview({enabled:()=>!!localProfile?.preferences().autoPreview,canPlay:row=>player===p&&!panel.hidden&&!document.hidden&&!p.terminal&&p.ready&&row.id!==p.item.id&&!activeDownload&&!p.root.querySelector(".track-dialog"),play:row=>void play(row,{panel:true,rows})});p.preview=preview;
 const render=()=>{preview.clear();list.replaceChildren();const unique=[...new Map(rows.map(row=>[row.id,row])).values()];rows=unique;
  const favorites=localProfile?.favorites()||[];favorite.textContent=favorites.some(x=>x.id===p.item.id)?tr("إزالة من المفضلة"):tr("إضافة للمفضلة");
  for(const tab of tabButtons)tab.setAttribute("aria-pressed",String(tab.dataset.mode===mode));
  const visible=mode==="favorite"?favorites:mode==="recent"?(localProfile?.history()||[]).filter(x=>x.kind==="live"):unique;
  for(const row of visible){const b=button(row.title,()=>{preview.clear();play(row,{panel:true,rows:unique});},"channel");b.addEventListener("focus",()=>preview.focus(row));b.addEventListener("blur",()=>preview.clear());b.dataset.channelId=row.id;if(row.id===p.item.id)b.setAttribute("aria-current","true");list.append(b);}
  if(!visible.length)list.append(note(tr("لا توجد قنوات في هذه القائمة")));more.hidden=mode!=="all"||!hasMore;};
 async function load(reset){
  if(loading&&!reset)return;const rev=++revision;loading=true;more.disabled=true;if(reset){offset=0;queried=true;rows=[];}
  status.textContent=tr("جارٍ تحميل القنوات…");
  try{const page=await api.page("live",{offset,limit:30,category,query:input.value},p.controller.signal);if(player!==p||rev!==revision)return;
   rows.push(...(page.items||[]).map(r=>normalizeItem("live",r)).filter(Boolean));offset=Number(page.nextOffset)||offset+(page.items||[]).length;hasMore=!!page.hasMore&&(page.items||[]).length>0&&offset<=10000;loadedInitial=true;render();status.textContent=rows.length?"":tr("لا توجد قنوات");
  }catch(e){if(player===p&&rev===revision)status.textContent=message(e);}
  finally{if(rev===revision){loading=false;more.disabled=false;}}
 }
 function toggle(show=panel.hidden){preview.clear();panel.hidden=!show;if(show){render();const index=initialChannelIndex(rows,null,p.item.id);list.children[index]?.focus();if(!loadedInitial&&!queried&&!initialRows.length)void load(true);}else p.video.focus();}
 searchBar.onsubmit=e=>{e.preventDefault();mode="all";void load(true);};
 render();p.panel=panel;p.togglePanel=toggle;return toggle;
}
async function play(item,{panel=false,rows=liveItems,budget=new RecoveryBudget(),compatible=false,offline=false,previewHost=null}={}){
 if(session?.offlineOnly&&!offline){alert(tr("المحتوى المباشر يحتاج اتصالًا بالإنترنت."));return;}if(activeDownload){alert(tr("أوقف التنزيل الجاري قبل تشغيل محتوى آخر."));return;}
 const previous=player?.previous||document.activeElement,epoch=++playEpoch;
 const released=await disposePlayer(false);if(epoch!==playEpoch||!session)return;
 if(!offline){try{const verified=await api.session();if(epoch!==playEpoch)return;if(!verified.active||verified.profileKey!==session.profileKey){await enter();return;}}catch(e){if(epoch===playEpoch)alert(message(e));return;}}
 if(previewHost&&!previewHost.isConnected)return;
 const root=node("div","player"+(previewHost?" embedded-preview":"")),video=node("video"),status=note(tr("جارٍ بدء التشغيل…")),bar=node("div","player-bar");
 const isLive=item.kind==="live";
 const current={root,video,item,previous,hls:null,stop:null,controller:new AbortController(),profile:session.profileKey,budget,errorDetail:budget.lastDetail||"",watchdog:null,objectUrl:null,offline,previewHost,retryTimer:null,terminal:false,ready:false};player=current;
 video.controls=!isLive;video.autoplay=true;video.playsInline=true;video.tabIndex=0;video.setAttribute("aria-label",item.title);
 const retry=button(tr("إعادة الاتصال"),()=>play(item,{panel:current.panel&&!current.panel.hidden,rows,budget:new RecoveryBudget(),compatible,offline,previewHost}));
 bar.append(button(tr("رجوع"),closePlayer),node("strong","",item.title),retry);
 const playToggle=button(tr("تشغيل"),()=>{if(video.paused){void video.play().catch(()=>{status.textContent=tr("تعذر بدء التشغيل؛ أعد المحاولة");});}else video.pause();});
 playToggle.setAttribute("aria-label",tr("تشغيل أو إيقاف مؤقت"));
 video.addEventListener("playing",()=>{playToggle.textContent=tr("إيقاف مؤقت");});
 video.addEventListener("pause",()=>{playToggle.textContent=tr("تشغيل");});
 bar.append(playToggle);
 let vodPath=null;if(!isLive&&!offline){try{vodPath=compatibleVodPath({...item,sid:deviceSession()});}catch{}if(vodPath&&!compatible)bar.append(button(tr("HLS متوافق"),()=>play(item,{compatible:true})));}
 if(isLive){bar.append(button(tr("مباشر"),()=>{moveToLive(current,true);void video.play().catch(()=>{});}),button(tr("قائمة القنوات"),()=>current.togglePanel?.()),button(tr("المعلقين"),()=>showCommentary(current)));}
 if(!isLive)bar.append(button(tr("الصوت"),()=>showTracks(current,"audio")),button(tr("الترجمات"),()=>showTracks(current,"subtitle")));
 root.append(video,bar,status);(previewHost||document.body).append(root);
 if(previewHost){bar.replaceChildren(button(tr("ملء الشاشة"),()=>play(item,{rows}),"action primary"),playToggle,retry);}
 else {root.classList.add("hud-visible");let timer;const show=()=>{root.classList.add("hud-visible");clearTimeout(timer);timer=setTimeout(()=>{if(!root.querySelector(".track-dialog")&&!(current.panel&&!current.panel.hidden))root.classList.remove("hud-visible");},4500);};for(const event of ["pointermove","pointerdown","keydown","focusin"])root.addEventListener(event,show,{signal:current.controller.signal});current.controller.signal.addEventListener("abort",()=>clearTimeout(timer),{once:true});show();}
 current.status=status;
 current.commentary=createCommentary({video,createAudio:()=>{const a=node("audio");a.hidden=true;a.preload="none";root.append(a);return a;},isCurrent:()=>player===current&&!current.terminal&&!document.hidden,onStatus:t=>status.textContent=t});
 const stopAudio=()=>{clearTimeout(current.audioWait);current.audioWait=null;current.commentary.stop();};
 for(const event of ["pause","seeking","ended","error"])video.addEventListener(event,stopAudio);
 video.addEventListener("waiting",()=>{if(current.commentary.active&&!current.audioWait)current.audioWait=setTimeout(stopAudio,3000);});
 video.addEventListener("playing",()=>{clearTimeout(current.audioWait);current.audioWait=null;});
 document.addEventListener("visibilitychange",()=>{if(document.hidden)stopAudio();},{signal:current.controller.signal});
 if(isLive&&!previewHost){attachLivePanel(current,rows||[]);if(panel)current.togglePanel(true);else video.focus();}else if(!previewHost)bar.firstChild.focus();
 const alive=()=>player===current&&!current.controller.signal.aborted&&(!previewHost||previewHost.isConnected);
 const store=localProfile,prefs=store?.preferences();let lastSaved=0,resumeApplied=false;const saved=store?.history().find(x=>x.kind===item.kind&&x.id===String(item.id));
 current.saveProgress=(finished=false)=>{if(previewHost||!current.ready||!store||session?.profileKey!==current.profile)return;store.saveHistory(recordProgress(store.history(),item,{position:video.currentTime,duration:video.duration,finished}));};
 video.addEventListener("timeupdate",()=>{if(alive()&&Date.now()-lastSaved>10000){lastSaved=Date.now();current.saveProgress();}});
 video.addEventListener("ended",()=>current.saveProgress(true));
 video.addEventListener("loadedmetadata",()=>{if(isLive||resumeApplied||!prefs?.autoResume||!saved?.position)return;resumeApplied=true;if(Number.isFinite(video.duration)&&saved.position<video.duration-10)try{video.currentTime=saved.position;}catch{}});
 let recover;
 const fail=text=>{if(alive()){current.terminal=true;current.commentary?.stop();try{current.hls?.stopLoad();}catch{}clearInterval(current.watchdog);clearTimeout(current.retryTimer);status.textContent=text;}};
 if(!released&&!offline){fail(tr("تعذر تأكيد إغلاق جلسة الوسائط السابقة. أعد المحاولة دون فتح جلسة موازية."));return;}
 const startVideo=()=>{if(alive())void video.play().catch(()=>{if(alive()&&!current.ready&&!current.terminal){status.textContent=tr("اضغط تشغيل للمتابعة");if(!previewHost)playToggle.focus();}});};
 video.addEventListener("playing",()=>{if(!alive()||current.terminal)return;current.ready=true;status.textContent="";if(isLive)current.saveProgress();});
 video.addEventListener("error",()=>{if(!alive()||current.terminal)return;if(isLive&&recover){current.errorDetail="media_code_"+(video.error?.code||0);recover("media");return;}if(!offline&&!compatible&&vodPath&&[3,4].includes(video.error?.code)){void play(item,{compatible:true,budget:current.budget});return;}status.textContent=tr("تعذر تشغيل الوسائط • رمز ")+(video.error?.code||tr("غير معروف"))+(!isLive&&vodPath&&!compatible?tr(" — جرّب HLS متوافق"):"");});
 recover=(type,httpStatus=0)=>{
  if(!alive()||current.terminal||current.retryTimer)return;
  budget.lastDetail=current.errorDetail||type;
  if(!retryAllowed({status:httpStatus,type,live:isLive})||!current.budget.take()){fail(tr("تعذر استعادة التشغيل")+(httpStatus?" • HTTP "+httpStatus:"")+(current.errorDetail?" • "+current.errorDetail:"")+tr(" — استخدم إعادة الاتصال"));return;}
  current.commentary?.stop();status.textContent=tr("انقطع المصدر مؤقتًا؛ جارٍ استعادة التشغيل…");
  current.retryTimer=setTimeout(()=>{current.retryTimer=null;if(!alive())return;
   if(type==="media"&&current.hls&&video.error?.code!==4){try{current.hls.recoverMediaError();return;}catch{}}
   if(isLive)void play(item,{panel:!!current.panel&&!current.panel.hidden,rows,budget:current.budget,previewHost});
   else if(current.hls){try{current.hls.startLoad();}catch{fail(tr("تعذر استعادة الفيلم"));}}
   else fail(tr("تعذر استعادة الملف؛ استخدم إعادة الاتصال"));
  },1200);
 };
 const attachHls=async(url,live,stop)=>{
  if(video.canPlayType("application/vnd.apple.mpegurl")&&(!globalThis.Hls||!globalThis.Hls.isSupported())){current.stop=stop;video.src=url;startVideo();return;}
  await loadHls();if(!alive())return;
  if(!globalThis.Hls?.isSupported())throw Error("HLS unsupported");
  const hls=new globalThis.Hls(live?{liveSyncDurationCount:3,liveMaxLatencyDurationCount:8,maxBufferLength:20,maxMaxBufferLength:32,backBufferLength:0,maxLiveSyncPlaybackRate:1.03}:{maxBufferLength:24,maxMaxBufferLength:48,backBufferLength:12});
  current.hls=hls;
  hls.on(globalThis.Hls.Events.MANIFEST_PARSED,startVideo);
  hls.on(globalThis.Hls.Events.ERROR,(_,data)=>{if(!alive()||!data.fatal)return;const code=Number(data.response?.code||data.networkDetails?.status||0),type=data.type===globalThis.Hls.ErrorTypes.MEDIA_ERROR?"media":"network";current.errorDetail=String(data.details||type).replace(/[^a-zA-Z0-9_-]/g,"").slice(0,64);recover(type,code);});
  current.stop=stop;hls.attachMedia(video);hls.loadSource(url);
 };
 try{
  if(offline){
   if(!downloads||!localPlaybackAllowed(session))throw Error("subscription_required");const file=await downloads.open(item,session);if(!alive())return;current.objectUrl=URL.createObjectURL(file);video.src=current.objectUrl;startVideo();current.watchdog=setInterval(()=>{if(!localPlaybackAllowed(session))closePlayer();},5000);
  }else if(isLive){
   const key="live/"+item.id+"/ts/0/sid-"+deviceSession();
   await attachHls("/api/hls/"+key+"/index.m3u8",true,"/api/hls/"+key+"/stop");
   if(!alive())return;let last=video.currentTime,lastAdvance=performance.now();
   current.watchdog=setInterval(()=>{
    if(!alive()||document.hidden||(current.ready&&video.paused)||current.terminal){lastAdvance=performance.now();return;}
    const range=liveWindow(video),now=performance.now(),time=video.currentTime;
    if(time>last+.2){last=time;lastAdvance=now;}else if(time<last-1){last=time;lastAdvance=now;}
    if(range&&video.readyState>=2){moveToLive(current);try{video.playbackRate=liveRate({current:video.currentTime,end:range.end,bufferedAhead:bufferAhead(video),paused:video.paused});}catch{}}
    if(current.ready&&now-lastAdvance>14000){lastAdvance=now;recover("stall");}else if(!current.ready&&now-lastAdvance>30000){lastAdvance=now;current.errorDetail="startup_timeout";recover("stall");}
   },2000);
  }else if(compatible){
   if(!vodPath){fail(tr("مسار التوافق يحتاج مدة فيلم موثوقة وصيغة مدعومة."));return;}await attachHls(vodPath.manifest,false,vodPath.stop);
  }else{video.src=mediaPath(item.kind,item.id,item.extension||"mp4");startVideo();}
 }catch{if(alive())fail(tr("محرك التشغيل غير متاح أو صيغة الفيديو غير مدعومة"));}
}
function choicePanel(p,title){
 p.preview?.clear();p.root.querySelector(".track-dialog")?.remove();
 const dialog=node("section","surface track-dialog"),heading=node("div","panel-heading"),list=node("div","track-list");
 dialog.setAttribute("role","dialog");dialog.setAttribute("aria-label",title);
 const previous=document.activeElement;
 const close=()=>{dialog.remove();if(previous?.isConnected)previous.focus();};
 heading.append(node("h3","",title),button(tr("إغلاق"),close));dialog.append(heading,list);p.root.append(dialog);heading.lastChild.focus();return {dialog,list,close};
}
function showTracks(p,kind){
 const {list,close}=choicePanel(p,kind==="audio"?tr("المسارات الصوتية"):tr("الترجمات"));
 const options=trackOptions(p.video,p.hls,kind);
 if(kind==="subtitle")list.append(button(tr("إيقاف الترجمة"),()=>{selectTrack(p.video,p.hls,kind,options.source,-1);close();},"channel"));
 if(!options.items.length)list.append(note(tr("لا توجد مسارات متاحة في هذا المشغل")));
 for(const t of options.items)list.append(button((t.selected?"✓ ":"")+t.label,()=>{if(kind==="audio")p.commentary.stop();selectTrack(p.video,p.hls,kind,options.source,t.index);close();},"channel"));
}
async function showCommentary(p){
 const {list,dialog,close}=choicePanel(p,tr("المعلقين"));
 list.append(button(tr("الصوت الأصلي للقناة"),()=>{p.commentary.stop();close();},"channel"),note(tr("جارٍ جلب المعلقين…")));
 try{const data=await request("/api/commentary?channel="+encodeURIComponent(p.item.id),{signal:p.controller.signal});
 if(player!==p||!dialog.isConnected)return;
 list.lastChild.remove();const tracks=commentaryTracks(data);
 if(!tracks.length)list.append(note(tr("لا يتوفر معلق إضافي لهذه القناة")));
 for(const t of tracks)list.append(button(t.label,()=>{if(p.commentary.start(t))close();else p.status.textContent=tr("شغّل القناة أولًا لاختيار المعلق");},"channel"));
 }catch(e){if(player===p&&dialog.isConnected)list.lastChild.textContent=message(e);}
}
async function showEpg(p){
 const {dialog,list}=choicePanel(p,tr("دليل البرامج"));list.append(note(tr("جارٍ تحميل البرامج…")));
 try{const result=await request("/api/catalog?action=get_short_epg&stream_id="+p.item.id+"&limit=5",{signal:p.controller.signal});
 if(player!==p||!dialog.isConnected)return;list.replaceChildren();
 for(const entry of (Array.isArray(result?.epg_listings)?result.epg_listings:[]).slice(0,5)){
  const title=String(entry.title||"");let decoded=title;try{decoded=new TextDecoder("utf-8",{fatal:true}).decode(Uint8Array.from(atob(title),c=>c.charCodeAt(0)));}catch{}
  const row=node("section","channel");row.append(node("strong","",decoded),node("small","",String(entry.start||"")+" – "+String(entry.end||"")));list.append(row);
 }
 if(!list.children.length)list.append(note(tr("لا يتوفر دليل برامج لهذه القناة")));
 }catch(e){if(player===p&&dialog.isConnected)list.replaceChildren(note(message(e),true));}
}
function deviceSession(){return Array.from(crypto.getRandomValues(new Uint8Array(16)),b=>b.toString(16).padStart(2,"0")).join("");}
let hlsLoading;function loadHls(){if(globalThis.Hls)return Promise.resolve();return hlsLoading??=new Promise((resolve,reject)=>{const s=node("script");s.src="/vendor/hls.min.js";s.onload=resolve;s.onerror=()=>{hlsLoading=null;s.remove();reject(Error("HLS unavailable"));};document.head.append(s);});}
async function accountMutation(action,body={}){
 if(accountBusy)throw Error("account_busy");accountBusy=true;
 try{
  const run=()=>request("/api/native-accounts/"+action,{method:"POST",body});
  return navigator.locks?.request?await navigator.locks.request("blofy-native-account-v1",run):await run();
 }finally{accountBusy=false;}
}
async function savedAccounts(container,{loginMode=false}={}){
 const panel=node("section","surface preferences"),status=note(tr("جارٍ تحميل الاشتراكات…")),list=node("div");
 if(loginMode)container.replaceChildren(logo(),node("h2","",tr("الاشتراكات المحفوظة")),button(tr("رجوع"),()=>login()));
 panel.append(node("h2","",tr("إدارة الاشتراكات")),status,list);container.append(panel);
 async function render(){
  try{
   const result=await request("/api/native-accounts");if(!panel.isConnected)return;
   const rows=Array.isArray(result.accounts)?result.accounts:[];list.replaceChildren();
   status.textContent=rows.length?tr("اختر الاشتراك المطلوب"):tr("لا توجد اشتراكات محفوظة");
   for(const row of rows){
    const line=node("div","download-row"),copy=node("div"),selected=session?.profileKey===row.id;
    copy.append(node("strong","",row.label),node("small","",selected?tr("الاشتراك الحالي"):tr("اشتراك محفوظ")));line.append(copy);
    const change=button(selected?tr("نشط"):tr("تبديل"),async()=>{if(activeDownload){status.textContent=tr("أوقف التنزيل أولًا");return;}change.disabled=true;
     try{++playEpoch;if(!await disposePlayer())throw Error("playback_busy");screenController?.abort();await accountMutation("switch",{id:row.id});accountChannel?.postMessage("changed");await enter();}
     catch(e){status.textContent=e.status===401?tr("انتهت جلسة الاشتراك المحفوظ؛ أعد تسجيل الدخول."):message(e);change.disabled=false;}
    });change.disabled=selected;line.append(change,button(tr("إزالة"),async()=>{try{await accountMutation("remove",{id:row.id});await render();}catch(e){status.textContent=message(e);}}));list.append(line);
   }
   if(!loginMode&&session){
    const name=field(tr("اسم الاشتراك"),{maxLength:40});
    list.append(name,button(tr("حفظ الاشتراك الحالي"),async()=>{try{await accountMutation("save",{label:name.value.trim()||tr("اشتراك")});await render();}catch(e){status.textContent=message(e);}}));
    const saved=rows.some(row=>row.id===session.profileKey);
    const add=button(tr("إضافة اشتراك آخر"),async()=>{if(activeDownload){status.textContent=tr("أوقف التنزيل أولًا");return;}++playEpoch;if(!await disposePlayer()){status.textContent=tr("تعذر إغلاق المشغل");return;}if(!saved)try{await accountMutation("save",{label:name.value.trim()||tr("اشتراك")});}catch(e){status.textContent=message(e);return;}login("",true);});
    list.append(add);
   }
   if(rows.length)list.append(button(tr("حذف جميع الاشتراكات المحفوظة"),async()=>{if(!confirm(tr("إزالة جلسات الاشتراكات المحفوظة من هذا المتصفح فقط؟")))return;try{await accountMutation("clear");await render();}catch(e){status.textContent=message(e);}}));
  }catch(e){status.textContent=e.status===503?tr("حفظ عدة اشتراكات يحتاج تفعيل خزنة الحسابات الآمنة على السيرفر."):message(e);}
 }
 await render();
}
accountChannel?.addEventListener("message",async e=>{if(e.data!=="changed")return;resetCatalogCache();clearOfflinePermit();activeDownload?.controller.abort();++playEpoch;void disposePlayer(false,true);screenController?.abort();try{await enter();}catch{login();}});
function preferencesPanel(view){
 const store=localProfile;if(!store)return;const panel=node("section","surface preferences");panel.append(node("h2","",tr("إعدادات المشاهدة")));
 for(const [key,label] of [["autoResume",tr("استئناف المشاهدة تلقائيًا")],["autoPreview",tr("تشغيل القناة بالصوت عند الوقوف عليها في القائمة")],["showContinue",tr("إظهار متابعة المشاهدة")],["showRecent",tr("إظهار آخر القنوات")]]){
  const line=node("label","preference-row"),input=node("input");input.type="checkbox";input.checked=store.preferences()[key];input.onchange=()=>{if(!store.savePreferences({...store.preferences(),[key]:input.checked}))input.checked=!input.checked;};line.append(node("span","",label),input);panel.append(line);
 }
 panel.append(button(tr("مسح سجل المشاهدة"),()=>{if(confirm(tr("مسح سجل المشاهدة لهذا الاشتراك؟")))store.clearHistory();}));
 panel.append(button(tr("إدارة التنزيلات"),()=>navigate("downloads")),installControl(),languageControl());view.append(panel);
}
function settings(view){void savedAccounts(view);preferencesPanel(view);const s=node("section","surface detail");const body=node("div");body.append(node("h2","",tr("الاشتراك")),node("p","",session.daysRemaining==null?tr("اشتراك نشط"):tr("الأيام المتبقية: ")+session.daysRemaining),button(tr("تسجيل الخروج"),async()=>{try{activeDownload?.controller.abort();++playEpoch;await disposePlayer();clearOfflinePermit();await api.logout();pendingStop=null;accountChannel?.postMessage("changed");login();}catch(e){body.append(note(message(e),true));}}));s.append(body);view.append(s);}
document.addEventListener("keydown",e=>{if((e.key==="Escape"||e.key==="BrowserBack")&&!player&&session&&!session.offlineOnly&&main?.closest(".shell")?.dataset.screen!=="home"){e.preventDefault();navigate(main.closest(".shell")?.dataset.screen==="details"?section:"home");return;}if(e.key==="Escape"&&player){e.preventDefault();const choices=player.root.querySelector(".track-dialog");if(choices){choices.querySelector(".panel-heading button")?.click();return;}if(player.panel&&!player.panel.hidden)player.togglePanel(false);else closePlayer();return;}if(player?.item.kind==="live"&&["ContextMenu","Guide","MediaTrackNext"].includes(e.key)){e.preventDefault();player.togglePanel?.();return;}if(player?.item.kind==="live"&&document.activeElement===player.video&&["Enter","ArrowUp","ArrowDown"].includes(e.key)){e.preventDefault();player.togglePanel?.(true);return;}if(!["ArrowLeft","ArrowRight","ArrowUp","ArrowDown"].includes(e.key)||/^(INPUT|SELECT|TEXTAREA|VIDEO)$/.test(document.activeElement?.tagName||""))return;const scope=player?.root.querySelector(".track-dialog")||(!player?.previewHost&&player?.root)||app;const active=document.activeElement;const candidates=[...scope.querySelectorAll("button:not(:disabled),a[href],input,select")].filter(x=>x.getClientRects().length&&!x.hidden);if(!candidates.length)return;if(!candidates.includes(active)){candidates[0].focus();e.preventDefault();return;}const a=active.getBoundingClientRect(),ax=a.left+a.width/2,ay=a.top+a.height/2;const horizontal=e.key==="ArrowLeft"||e.key==="ArrowRight",sign=e.key==="ArrowLeft"||e.key==="ArrowUp"?-1:1;let best=null,score=Infinity;for(const c of candidates){if(c===active)continue;const b=c.getBoundingClientRect(),dx=b.left+b.width/2-ax,dy=b.top+b.height/2-ay,primary=(horizontal?dx:dy)*sign,secondary=Math.abs(horizontal?dy:dx);if(primary<=1)continue;const n=primary+secondary*3;if(n<score){score=n;best=c;}}if(best){e.preventDefault();best.focus();}});
if("serviceWorker" in navigator&&window.isSecureContext)navigator.serviceWorker.register("/sw.js",{scope:"/",updateViaCache:"none"}).catch(()=>{});
void boot();
