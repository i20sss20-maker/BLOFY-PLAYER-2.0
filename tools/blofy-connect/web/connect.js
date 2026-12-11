"use strict";
// Candidate public page. Requires the same-origin gateway route contract;
// never send internal gateway headers or subscription credentials in URLs.
const root="/api/connect/v2";
const el=id=>document.getElementById(id);
const words={
 ar:{pairTitle:"رمز الربط من التلفزيون",claim:"ربط",sub:"كود اشتراكك الحالي",send:"إرسال للتلفزيون",subNote:"يتم التفعيل على التلفزيون فقط، ولا يتم إنشاء اشتراك جديد.",search:"البحث في مكتبة التلفزيون",pause:"إيقاف مؤقت",resume:"استئناف",stop:"إيقاف",up:"رفع الصوت",down:"خفض الصوت",leave:"إنهاء الربط من الجوال",pending:"وافق على طلب الربط من التلفزيون.",ready:"تم الربط بالتلفزيون.",error:"تعذر الاتصال. افتح الربط من التلفزيون مجددًا.",sent:"تم إرسال الكود. تحقق من نتيجة التفعيل على التلفزيون.",empty:"لا توجد نتائج.",searching:"جاري البحث…",invalid:"تحقق من صحة الرمز.",chosen:"تم إرسال الاختيار للتلفزيون."},
 en:{pairTitle:"TV pairing code",claim:"Connect",sub:"Your existing subscription code",send:"Send to TV",subNote:"Activation takes place on the TV. No new subscription is created.",search:"Search your TV library",pause:"Pause",resume:"Resume",stop:"Stop",up:"Volume up",down:"Volume down",leave:"Disconnect this phone",pending:"Approve pairing on your TV.",ready:"Connected to your TV.",error:"Connection unavailable. Reopen pairing on the TV.",sent:"Code sent. Check activation on your TV.",empty:"No results.",searching:"Searching…",invalid:"Check the code.",chosen:"Selection sent to TV."}
};
let lang=(navigator.language||"").startsWith("ar")?"ar":"en";
let token=null,mode=null,polling=false,epoch=0,queryTimer=null,lastSeq=0,shownSeq=0,submitted=false,failures=0;
const t=k=>words[lang][k];
let statusKey="";
const status=k=>{statusKey=k;el("status").textContent=t(k)||"";el("status").dataset.state=k};
function language(){
 document.documentElement.lang=lang;document.documentElement.dir=lang==="ar"?"rtl":"ltr";
 document.querySelectorAll("[data-i]").forEach(e=>e.textContent=t(e.dataset.i));
 el("language").textContent=lang==="ar"?"English":"العربية";
 if(statusKey)status(statusKey);
 el("query").placeholder=lang==="ar"?"اسم الفيلم أو المسلسل أو القناة":"Movie, series or channel";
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
  if(!r.ok)throw new Error(String(r.status));
  const data=await r.json();
  if(data.ok!==true)throw new Error("invalid_response");
  return data;
 }finally{clearTimeout(timer)}
}
function reset(){
 epoch++;token=null;mode=null;submitted=false;failures=0;lastSeq=0;shownSeq=0;
 clearTimeout(queryTimer);
 el("activate").hidden=true;el("remote").hidden=true;el("disconnect").hidden=true;
 el("pair").hidden=false;el("subscription").value="";el("query").value="";el("results").replaceChildren();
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
 }catch{if(my===epoch){reset();status("error")}}
}
el("claim").onclick=()=>{
 const code=digits(el("pin").value.trim());
 if(!/^[0-9]{6}$/.test(code)){status("invalid");return}
 if(!el("claim").disabled)claim({code});
};
el("pin").addEventListener("input",()=>{el("pin").value=digits(el("pin").value).replace(/[^0-9]/g,"").slice(0,6)});
el("pin").addEventListener("keydown",e=>{if(e.key==="Enter"){e.preventDefault();el("claim").click()}});
el("subscription").addEventListener("keydown",e=>{if(e.key==="Enter"){e.preventDefault();el("sendCode").click()}});
function display(rows){
 const box=el("results");box.replaceChildren();
 if(!rows.length){box.textContent=t("empty");return}
 for(const item of rows){
  if(!/^[a-f0-9]{64}$/.test(item.handle)||typeof item.title!=="string")continue;
  const b=document.createElement("button");b.type="button";
  const label=document.createElement("span");label.className="result-name";
  const name=document.createElement("strong");name.textContent=item.title;name.dir="auto";label.append(name);
  const meta=document.createElement("small");meta.className="result-meta";
  const kind={movie:["فيلم","Movie"],series:["مسلسل","Series"],live:["قناة مباشرة","Live TV"]}[item.kind];
  meta.textContent=(kind?kind[lang==="ar"?0:1]:"")+(item.year?" · "+item.year:"");
  label.append(meta);b.append(label);
  b.onclick=async()=>{try{await send("select",item.handle);status("chosen")}catch{status("error")}};
  box.append(b);
 }
}
async function send(type,value){
 if(!token)throw Error("no_session");
 return api("/phone/send",{token,message:{type,value}});
}
async function poll(){
 if(!token||polling)return;
 polling=true;const my=epoch,current=token;
 try{
  const d=await api("/phone/status",{token:current});if(my!==epoch)return;
  failures=0;
  if(!d.approved){status("pending");return}
  if(mode===null){mode=d.mode;if(!["remote","activate"].includes(mode))throw Error("invalid_mode");status("ready");el(mode).hidden=false}
  if(mode==="remote"&&lastSeq>shownSeq){
   const results=await api("/phone/results",{token:current});
   if(my===epoch&&results.ready&&results.seq===lastSeq){shownSeq=results.seq;display(Array.isArray(results.items)?results.items:[])}
  }
 }catch(e){
  if(my===epoch&&(e.message==="401"||e.message==="403"||++failures>=3)){reset();status("error")}
 }finally{polling=false}
}
el("query").oninput=()=>{
 clearTimeout(queryTimer);
 const q=el("query").value.trim(),my=epoch;
 el("results").replaceChildren();lastSeq=0;shownSeq=0;
 if(q.length<2)return;
 el("results").textContent=t("searching");
 queryTimer=setTimeout(async()=>{
  try{const d=await send("search",q);if(my===epoch&&q===el("query").value.trim())lastSeq=d.seq}
  catch{if(my===epoch)status("error")}
 },450);
};
el("controls").onclick=async e=>{
 const c=e.target.closest("button")?.dataset.command;
 if(!c)return;
 try{await send("control",c)}catch{status("error")}
};
el("sendCode").onclick=async()=>{
 if(submitted)return;
 const code=normalize(el("subscription").value);
 if(!code){status("invalid");return}
 submitted=true;el("sendCode").disabled=true;el("subscription").value="";
 try{await send("activation_code",code);status("sent")}
 catch{status("error")} // no replay; delivery may already have occurred
};
el("disconnect").onclick=async()=>{
 const current=token;reset();statusKey="";el("status").textContent="";delete el("status").dataset.state;
 if(current){try{await api("/phone/revoke",{token:current})}catch{}}
};
window.setInterval(poll,2500);
const hash=new URLSearchParams(location.hash.slice(1)),qr=hash.get("qr");
history.replaceState(null,"",location.pathname);
if(qr&&/^[a-f0-9]{64}$/.test(qr))claim({qrToken:qr});
