import {createBroker as createDraftBroker} from "./pairing-broker.mjs";
import assert from "node:assert/strict";
import { PairingBroker } from "./pairing-broker.mjs";
import { makeRouter } from "./pairing-router.mjs";

let clock=1000,counter=0,nextPin=100000;
const broker=new PairingBroker({now:()=>clock,token:()=>String(++counter).padStart(64,"0"),pin:()=>String(nextPin++)});
const secret="test-only-".repeat(8);
const route=makeRouter(broker,secret,(a,b)=>a===b);
const call=(path,body,role,actor,auth=secret,method="POST")=>route({method,path,body,headers:{
  "x-blofy-gateway-secret":auth,"x-blofy-verified-role":role,"x-blofy-verified-actor":actor.repeat(64)
}});
let checks=0;
function check(actual,expected){assert.deepEqual(actual,expected);checks++}
check(call("/tv/create",{mode:"remote"},"tv","a","wrong").status,403);
check(call("/tv/create",{mode:"remote"},"phone","b").status,403);
check(call("/tv/create",{mode:"remote"},"tv","a",secret,"GET").status,405);
const tv=call("/tv/create",{mode:"remote"},"tv","a").body,T=tv.ownerToken;
check(tv.ok,true);check(tv.pairingCode.length,6);
const ph=call("/phone/claim",{qrToken:tv.qrToken},"phone","b").body,P=ph.phoneToken;
check(ph.ok,true);
check(call("/phone/claim",{code:tv.pairingCode},"phone","c").status,409);
check(call("/tv/status",{token:T},"tv","c").status,403);
check(call("/phone/status",{token:P},"phone","c").status,403);
check(call("/tv/status",{token:T},"tv","a").body.pending,true);
check(call("/phone/send",{token:P,message:{type:"search",value:"مدينة"}},"phone","b").status,409);
check(call("/tv/approve",{token:T,allow:true},"tv","a").body.approved,true);
const old=call("/phone/send",{token:P,message:{type:"search",value:"مدينة"}},"phone","b").body.seq;
const seq=call("/phone/send",{token:P,message:{type:"search",value:"Москва"}},"phone","b").body.seq;
check(call("/tv/take",{token:T},"tv","a").body.command.seq,seq);
const handle="f".repeat(64),item={handle,title:"Москва",kind:"movie",year:2024};
check(call("/tv/results",{token:T,seq:old,items:[]},"tv","a").status,400);
check(call("/tv/results",{token:T,seq,items:[{...item,url:"forbidden"}]},"tv","a").status,400);
const art={...item,poster:"https://image.tmdb.org/t/p/w185/fixture.jpg",imdb:8.3,tmdb:7.6,overview:"Verified synopsis"};
for(const overview of ["https://example.com/private","x".repeat(361),"line\nbreak"]){check(call("/tv/results",{token:T,seq,items:[{...item,overview}]},"tv","a").status,400);}
for(const imdb of [-1,0,11,"8.3"]){check(call("/tv/results",{token:T,seq,items:[{...item,imdb}]},"tv","a").status,400);}
for(const poster of ["https://example.com/a.jpg","https://image.tmdb.org/t/p/w185/fixture.jpg?secret=1","http://image.tmdb.org/t/p/w185/fixture.jpg"]){
  check(call("/tv/results",{token:T,seq,items:[{...item,poster}]},"tv","a").status,400);
}
// Initial fast result followed by metadata enrichment of the same selection handle.
check(call("/tv/results",{token:T,seq,items:[item]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[item]);
check(call("/tv/results",{token:T,seq,items:[art]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[art]);
const series={...art,kind:"series",seasons:[{number:1,count:8},{number:2,count:10}]};
check(call("/tv/results",{token:T,seq,items:[series]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[series]);
for(const seasons of [[{number:1,count:0}],[{number:1,count:8},{number:1,count:9}],[{number:1,count:8,url:"private"}]]){
  check(call("/tv/results",{token:T,seq,items:[{...series,seasons}]},"tv","a").status,400);
}
check(call("/tv/results",{token:T,seq,items:[{...item,seasons:series.seasons}]},"tv","a").status,400);

check(call("/tv/results",{token:T,seq,items:[item]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[item]);
check(call("/phone/send",{token:P,message:{type:"select",value:"e".repeat(64)}},"phone","b").status,400);
check(call("/phone/send",{token:P,message:{type:"select",value:handle}},"phone","b").body.accepted,true);
check(call("/tv/take",{token:T},"tv","a").body.command.value,handle);
check(call("/tv/take",{token:T},"tv","a").body.command,null);
clock+=120001;
check(call("/phone/results",{token:P},"phone","b").body.ready,false);
check(call("/phone/send",{token:P,message:{type:"select",value:handle}},"phone","b").status,400);
const fresh=call("/phone/send",{token:P,message:{type:"search",value:"series"}},"phone","b").body.seq;
check(call("/tv/take",{token:T},"tv","a").body.command.seq,fresh);
check(call("/tv/results",{token:T,seq,items:[art]},"tv","a").status,400);
const rootSeries={...series,seasons:[{number:1,count:25}]};
check(call("/tv/results",{token:T,seq:fresh,items:[rootSeries]},"tv","a").body.published,true);
check(call("/phone/send",{token:P,message:{type:"episodes",value:handle+":2:0"}},"phone","b").status,400);
check(call("/phone/send",{token:P,message:{type:"episodes",value:handle+":1:3"}},"phone","b").status,400);
check(call("/phone/send",{token:P,message:{type:"inspect",value:"a".repeat(64)}},"phone","b").status,400);
const inspect=call("/phone/send",{token:P,message:{type:"inspect",value:handle}},"phone","b").body.seq;
check(call("/tv/take",{token:T},"tv","a").body.command.type,"inspect");
check(call("/tv/results",{token:T,seq:inspect,items:[item]},"tv","a").status,400);
check(call("/tv/results",{token:T,seq:inspect,items:[{...rootSeries,handle:"a".repeat(64)}]},"tv","a").status,400);
check(call("/tv/results",{token:T,seq:inspect,items:[rootSeries]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[rootSeries]);
check(call("/phone/send",{token:P,message:{type:"inspect",value:handle}},"phone","b").status,400);
const page=call("/phone/send",{token:P,message:{type:"episodes",value:handle+":1:0"}},"phone","b").body.seq;
check(call("/tv/take",{token:T},"tv","a").body.command.type,"episodes");
const episode={handle:"d".repeat(64),title:"Episode 1",kind:"episode",season:1,episode:1};
check(call("/tv/results",{token:T,seq:page,items:[{...episode,season:2}]},"tv","a").status,400);
check(call("/tv/results",{token:T,seq:page,items:[{...episode,url:"private"}]},"tv","a").status,400);
check(call("/tv/results",{token:T,seq:page,items:[episode]},"tv","a").body.published,true);
check(call("/phone/results",{token:P},"phone","b").body.items,[episode]);
check(call("/phone/send",{token:P,message:{type:"select",value:episode.handle}},"phone","b").body.accepted,true);
check(call("/tv/take",{token:T},"tv","a").body.command.value,episode.handle);
const page2=call("/phone/send",{token:P,message:{type:"episodes",value:handle+":1:1"}},"phone","b").body.seq;
check(call("/tv/take",{token:T},"tv","a").body.command.seq,page2);
check(call("/phone/send",{token:P,message:{type:"select",value:episode.handle}},"phone","b").status,400);
clock+=120001;
check(call("/phone/send",{token:P,message:{type:"episodes",value:handle+":1:0"}},"phone","b").status,400);
check(call("/phone/revoke",{token:P},"phone","b").body.revoked,true);
check(call("/tv/status",{token:T},"tv","a").status,401);
const at=call("/tv/create",{mode:"activate"},"tv","a").body;
const ap=call("/phone/claim",{code:at.pairingCode},"phone","b").body;
check(call("/tv/approve",{token:at.ownerToken,allow:true},"tv","a").body.approved,true);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"ABCDEF"}},"phone","b").status,400);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"12345678"}},"phone","b").body.accepted,true);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"12345678"}},"phone","b").status,409);
// A blocked TV may miss the old 30-second command TTL, but not the approved session.
clock+=45000;
check(call("/tv/take",{token:at.ownerToken},"tv","a").body.command.value,"12345678");
check(call("/tv/take",{token:at.ownerToken},"tv","a").body.command,null);
clock+=120001;check(call("/tv/status",{token:at.ownerToken},"tv","a").status,401);
const denied=call("/tv/create",{mode:"remote"},"tv","a").body;
const deniedPhone=call("/phone/claim",{qrToken:denied.qrToken},"phone","b").body;
check(call("/tv/approve",{token:denied.ownerToken,allow:false},"tv","a").body.approved,false);
check(call("/phone/status",{token:deniedPhone.phoneToken},"phone","b").status,401);
console.log("BLOFY_CONNECT_CONTRACT_CHECKS="+checks);
console.log("PRODUCTION_NETWORK_USED=NO");


// Backward-compatible activation mode, explicit approval and one-shot draft.
{
 const b=createDraftBroker();
 const s=b.create("activate_v2","tv-draft");
 const p=b.claim({code:s.pairingCode},"phone-draft");
 const payload={type:"external_draft",value:JSON.stringify({kind:"xtream",host:"https://example.invalid",user:"test",pass:"test"})};
 let denied=false;try{b.send(p.phoneToken,payload)}catch{denied=true}
 if(!denied)throw Error("draft accepted before approval");
 b.approve(s.ownerToken,true);
 denied=false;try{b.send(p.phoneToken,{type:"external_draft",value:JSON.stringify({kind:"m3u",url:"file:///private"})})}catch{denied=true}
 if(!denied)throw Error("invalid draft accepted");
 b.send(p.phoneToken,payload);
 if(b.take(s.ownerToken)?.type!=="external_draft"||b.take(s.ownerToken)!==null)throw Error("draft delivery");
 denied=false;try{b.send(p.phoneToken,payload)}catch{denied=true}
 if(!denied)throw Error("draft replay accepted");
 b.revoke(s.ownerToken);
}


// Execute the actual browser script against a small DOM fixture. No network,
// no customer tokens and no browser-specific layout claims.
{
 const {readFileSync}=await import("node:fs");
 const {createContext,runInContext}=await import("node:vm");
 class Element {
  constructor(tag="div"){this.tagName=tag;this.children=[];this.dataset={};this.events={};this.hidden=false;this.isConnected=true;this.value="";this.textContent=""}
  get childNodes(){return this.children}
  append(...nodes){for(const node of nodes){node.parent=this;this.children.push(node)}}
  replaceChildren(){for(const node of this.children)node.parent=null;this.children=[]}
  insertBefore(node,before){node.parent=this;this.children.splice(this.children.indexOf(before),0,node)}
  remove(){if(this.parent){this.parent.children=this.parent.children.filter(x=>x!==this);this.parent=null}}
  contains(node){return this===node||this.children.some(x=>x.contains(node))}
  querySelector(sel){return this.querySelectorAll(sel)[0]||null}
  querySelectorAll(sel){const match=node=>sel.startsWith(".")?node.className===sel.slice(1):node.tagName===sel;return this.children.flatMap(node=>[...(match(node)?[node]:[]),...node.querySelectorAll(sel)])}
  setAttribute(k,v){this[k]=String(v)}
  getAttribute(k){return this[k]??null}
  removeAttribute(k){delete this[k]}
  addEventListener(name,fn){this.events[name]=fn}
 }
 const elements=new Map();
 const get=id=>{if(!elements.has(id))elements.set(id,new Element());return elements.get(id)};
 const timers=[];
 const context=createContext({
  document:{getElementById:get,createElement:tag=>new Element(tag),documentElement:{},querySelectorAll:()=>[],addEventListener:()=>{},hidden:false},
  navigator:{language:"en"},window:{setInterval:()=>{}},location:{hash:"",pathname:"/"},history:{replaceState:()=>{}},
  URLSearchParams,Date,setTimeout:fn=>{timers.push(fn);return timers.length},clearTimeout:()=>{},
 });
 runInContext(readFileSync(new URL("./web/connect.js",import.meta.url),"utf8"),context);
 const card=new Element("button"),icon=new Element("span"),copy=new Element("span");
 icon.className="result-icon";copy.className="result-copy";card.append(icon,copy);
 context.fixture=card;
 runInContext('resultState="ready"; resultUntil=Date.now()+60000; paintArtwork(fixture,{poster:"https://image.tmdb.org/t/p/w185/fixture.jpg"})',context);
 const image=card.querySelector(".result-poster");
 assert.ok(image);
 assert.equal(image.loading,"eager"); // Hidden lazy images may never intersect the viewport.
 assert.equal(image.hidden,true);
 image.events.error();
 assert.equal(timers.length,1);
 timers[0]();
 assert.equal(image.src,"https://image.tmdb.org/t/p/w185/fixture.jpg");
 image.events.load();
 assert.equal(image.hidden,false);
 assert.equal(icon.hidden,true);
 // An obsolete image callback must not reveal old artwork after a new query.
 image.hidden=true;icon.hidden=false;
 runInContext("queryRevision++",context);
 image.events.load();
 assert.equal(image.hidden,true);
 assert.equal(icon.hidden,false);
 console.log("BLOFY_CONNECT_WEB_ARTWORK_REGRESSION=PASS");
}
