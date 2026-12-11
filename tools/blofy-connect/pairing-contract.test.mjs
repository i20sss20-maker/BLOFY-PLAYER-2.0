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
check(call("/phone/revoke",{token:P},"phone","b").body.revoked,true);
check(call("/tv/status",{token:T},"tv","a").status,401);
const at=call("/tv/create",{mode:"activate"},"tv","a").body;
const ap=call("/phone/claim",{code:at.pairingCode},"phone","b").body;
check(call("/tv/approve",{token:at.ownerToken,allow:true},"tv","a").body.approved,true);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"ABCDEF"}},"phone","b").status,400);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"12345678"}},"phone","b").body.accepted,true);
check(call("/phone/send",{token:ap.phoneToken,message:{type:"activation_code",value:"12345678"}},"phone","b").status,409);
check(call("/tv/take",{token:at.ownerToken},"tv","a").body.command.value,"12345678");
check(call("/tv/take",{token:at.ownerToken},"tv","a").body.command,null);
clock+=120001;check(call("/tv/status",{token:at.ownerToken},"tv","a").status,401);
const denied=call("/tv/create",{mode:"remote"},"tv","a").body;
const deniedPhone=call("/phone/claim",{qrToken:denied.qrToken},"phone","b").body;
check(call("/tv/approve",{token:denied.ownerToken,allow:false},"tv","a").body.approved,false);
check(call("/phone/status",{token:deniedPhone.phoneToken},"phone","b").status,401);
console.log("BLOFY_CONNECT_CONTRACT_CHECKS="+checks);
console.log("PRODUCTION_NETWORK_USED=NO");
