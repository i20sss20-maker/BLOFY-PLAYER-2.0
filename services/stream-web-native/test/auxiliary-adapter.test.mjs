import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import {contextualQuery,commentaryCatalog,cleanInterpretation,createAuxiliaryAdapter} from "../auxiliary-adapter.mjs";
import {createChatContext} from "../src/chat-context.mjs";
import {sessionCodec} from "../activation-adapter.mjs";
import {createServer} from "../server.mjs";
test("follow-up context preserves newest request within interpreter size limit",()=>{
 const current="أبي أفلام أحدث";
 assert.equal(contextualQuery(current),current);
 const result=contextualQuery(current,["أفلام كوميديا","أفلام سفر"]);
 assert.ok(result.includes("أفلام سفر"));assert.ok(result.endsWith(current));assert.ok(result.length<=160);
 assert.equal(contextualQuery("a".repeat(159),["previous"]),"a".repeat(159));
 assert.throws(()=>contextualQuery("x"));
});
test("chat context isolates accounts and clears previous messages",()=>{
 const c=createChatContext();c.select("a");c.add("first");c.add("second");c.add("third");assert.deepEqual(c.previous(),["second","third"]);
 c.select("b");assert.deepEqual(c.previous(),[]);c.add("new");c.clear();assert.deepEqual(c.previous(),[]);
});
test("commentary metadata never exposes provider URL and AI results are bounded",()=>{
 const data={channels:[{channelId:"123",tracks:[{id:"anis-a",label:"Arabic",format:"progressive",playbackUrl:"https://example.test/private",delaySeconds:100},{id:"anis-a",label:"duplicate",format:"progressive"},{id:"../invalid",label:"bad",format:"progressive"}]}]};
 assert.deepEqual(commentaryCatalog(data,"123"),{tracks:[{id:"anis-a",label:"Arabic",delaySeconds:30}]});
 assert.deepEqual(commentaryCatalog(data,"456"),{tracks:[]});
 assert.deepEqual(cleanInterpretation({ok:true,suggestedTitles:["Film","Film","x"],accessToken:"secret"}).suggestedTitles,["Film"]);
 assert.equal(cleanInterpretation({ok:true,accessToken:"secret"}).accessToken,undefined);
});
const listen=s=>new Promise(resolve=>s.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+s.address().port)));
const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections?.();});
test("private AI and commentary work independently without old web API",async()=>{
 const key="a".repeat(64),token="v1.12345678-1234-4123-8123-123456789abc."+"c".repeat(43),cookie="bv_session="+sessionCodec(key).seal(token);
 const originServer=http.createServer((req,res)=>{
  assert.equal(req.headers.authorization,"Bearer "+token);assert.equal(req.headers.cookie,undefined);
  if(req.url==="/api/v1/stream/audio/catalog"){res.setHeader("Content-Type","application/json");res.end(JSON.stringify({tracks:[{id:"anis-a",format:"progressive",label:"Arabic"}]}));}
  else if(req.url==="/api/v1/stream/media/audio/anis-a"){res.setHeader("Content-Type","audio/mp3");res.end("fixture");}
  else if(req.url==="/api/v1/stream/media/audio/anis-b"){res.setHeader("Content-Type","text/html");res.end("not audio");}
  else {res.statusCode=404;res.end();}
 });
 const aiServer=http.createServer(async(req,res)=>{
  assert.equal(req.headers.authorization,"Bearer "+token);assert.equal(req.headers.cookie,undefined);let raw="";for await(const c of req)raw+=c;
  const body=JSON.parse(raw);res.setHeader("Content-Type","application/json");
  if(req.url==="/v1/search/interpret"){assert.ok(body.text.includes("أفلام سفر"));res.end(JSON.stringify({ok:true,reply:"اقتراح",suggestedTitles:["Film"]}));}
  else if(req.url==="/v1/translate"){assert.equal(body.title,"Example film");res.end(JSON.stringify({ok:true,translatedTitle:"فيلم",translatedOverview:"وصف مترجم"}));}
  else{res.statusCode=404;res.end();}
 });
 const origin=await listen(originServer),aiOrigin=await listen(aiServer),server=createServer({activationOrigin:origin,sessionKey:key,aiOrigin}),base=await listen(server);
 try{
  assert.equal((await fetch(base+"/api/commentary?channel=123")).status,401);
  const r=await fetch(base+"/api/commentary?channel=123",{headers:{cookie}});assert.equal(r.status,200);assert.equal((await r.json()).tracks[0].id,"anis-a");
  const a=await fetch(base+"/api/commentary/anis-a",{headers:{cookie}});assert.equal(a.status,200);assert.equal(a.headers.get("content-type"),"audio/mpeg");assert.equal(await a.text(),"fixture");
  assert.equal((await fetch(base+"/api/commentary/anis-b",{headers:{cookie}})).status,503);
  const post=(path,body)=>fetch(base+path,{method:"POST",headers:{cookie,"content-type":"application/json"},body:JSON.stringify(body)});
  const chat=await post("/api/ai/interpret",{text:"أحدث",previous:["أفلام سفر"]});assert.equal(chat.status,200);assert.deepEqual((await chat.json()).suggestedTitles,["Film"]);
  const tr=await post("/api/ai/translate",{title:"Example film",overview:"English overview"});assert.equal(tr.status,200);assert.equal((await tr.json()).translatedOverview,"وصف مترجم");
 }finally{await close(server);await close(originServer);await close(aiServer);}
});

test("AI failure diagnosis keeps upstream status but never logs response text or credentials",async()=>{
 const events=[];let response=()=>new Response("private upstream detail",{status:404});
 const handle=createAuxiliaryAdapter({aiOrigin:"http://127.0.0.1:9000",tokenFromCookie:()=>"test-token",fetcher:async()=>response(),onDiagnostic:(...args)=>events.push(args)});
 const args={url:new URL("http://localhost/api/ai/translate"),headers:{cookie:"opaque"},body:{title:"Film",overview:"Overview"},signal:new AbortController().signal};
 assert.equal((await handle(args)).status,503);
 response=()=>Response.json({ok:true,translatedOverview:"not Arabic"});
 assert.equal((await handle(args)).status,503);
 assert.deepEqual(events,[["translation","upstream_http",404],["translation","invalid_translation",503]]);
});
