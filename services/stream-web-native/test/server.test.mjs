import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import {createServer,permittedApi} from "../server.mjs";
const listen=server=>new Promise(resolve=>server.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+server.address().port)));
const close=server=>new Promise(resolve=>{server.close(resolve);server.closeAllConnections?.();});
test("only approved API paths and methods are forwarded",()=>{
 assert.equal(permittedApi("GET","/api/page"),true);
 assert.equal(permittedApi("POST","/api/page"),false);
 assert.equal(permittedApi("GET","/api/admin"),false);
 assert.equal(permittedApi("GET","/api/commentary"),true);
 assert.equal(permittedApi("GET","/api/commentary/anis-arabic"),true);
 assert.equal(permittedApi("GET","/api/commentary/other"),false);
 assert.equal(permittedApi("POST","/api/ai/interpret"),true);
 assert.equal(permittedApi("GET","/api/ai/translate"),false);
 assert.equal(permittedApi("GET","/api/vodfull/movie/123/mkv/0/5400/index.m3u8"),true);
 assert.equal(permittedApi("GET","/api/vodfull/movie/123/mkv/0/5400/stop"),false);
 assert.equal(permittedApi("POST","/api/vodfull/movie/123/mkv/0/5400/stop"),true);
 assert.equal(permittedApi("GET","/api/vodfull/movie/123/mkv/0/99999/index.m3u8"),false);
 assert.throws(()=>createServer({upstream:"https://example.com"}));
});
test("isolated server preserves range, cookie and failure status using a synthetic backend",async()=>{
 let calls=0;
 const upstream=http.createServer((req,res)=>{
  calls++;
  if(req.url==="/api/media/movie/124.mp4"){res.writeHead(200,{"Content-Type":"video/mp4"});res.end("0123456789");}
  else if(req.url.startsWith("/api/media/")){
   assert.equal(req.headers.range,"bytes=2-4");
   assert.equal(req.headers.cookie,"fixture=qa");
   res.writeHead(206,{"Content-Type":"video/mp4","Content-Range":"bytes 2-4/10","Content-Length":3,"Accept-Ranges":"bytes"});res.end("abc");
  }else if(req.url==="/api/session"){
   res.writeHead(200,{"Content-Type":"application/json","Set-Cookie":"fixture=qa; HttpOnly; Secure; SameSite=Strict"});res.end('{"active":true}');
  }else if(req.url==="/api/login-modes"){res.writeHead(302,{Location:"https://example.com/"});res.end();}
  else{res.writeHead(503,{"Content-Type":"application/json"});res.end('{"ok":false}');}
 });
 const origin=await listen(upstream),server=createServer({upstream:origin}),base=await listen(server);
 try{
  const health=await fetch(base+"/healthz");assert.deepEqual(await health.json(),{ok:true,apiConfigured:true});
  const index=await fetch(base+"/");assert.equal(index.status,200);assert.match(await index.text(),/BLOFY STREAM/);
  const session=await fetch(base+"/api/session");assert.match(session.headers.get("set-cookie"),/HttpOnly/);
  const media=await fetch(base+"/api/media/movie/123.mp4",{headers:{Range:"bytes=2-4",Cookie:"fixture=qa"}});
  assert.equal(media.status,206);assert.equal(media.headers.get("content-range"),"bytes 2-4/10");assert.equal(await media.text(),"abc");
  const ignoredRange=await fetch(base+"/api/media/movie/124.mp4",{headers:{Range:"bytes=2-4"}});assert.equal(ignoredRange.status,416);assert.equal((await ignoredRange.json()).error,"media_byte_seek_not_supported");
  assert.equal((await fetch(base+"/api/login-modes")).status,502);
  assert.equal((await fetch(base+"/api/page?kind=live")).status,503);
  const before=calls;
  assert.equal((await fetch(base+"/api/admin")).status,404);
  assert.equal((await fetch(base+"/api/redeem",{method:"POST",headers:{"sec-fetch-site":"cross-site"},body:"{}"})).status,403);
  assert.equal(calls,before);
 }finally{await close(server);await close(upstream);}
});

test("readiness is configuration-only and refuses legacy dependency",async()=>{
 const opts={activationOrigin:"http://127.0.0.1:12345",sessionKey:"a".repeat(64),mediaOrigin:"http://127.0.0.1:12346",mediaSecret:"b".repeat(64)};
 for(const [config,expected] of [[{},503],[opts,200],[{...opts,upstream:"http://127.0.0.1:12347"},503]]){
  const server=createServer(config),base=await listen(server);
  try{const r=await fetch(base+"/readyz");assert.equal(r.status,expected);const data=await r.json();assert.equal(data.scope,"configuration_only");assert.equal(data.ok,expected===200);assert.equal(JSON.stringify(data).includes(opts.sessionKey),false);}
  finally{await close(server);}
 }
});

test("all service worker precache paths and imported public modules resolve",async()=>{
 const server=createServer(),base=await listen(server);
 try{
  const source=await (await fetch(base+"/sw.js")).text();
  const raw=/const STATIC=\[([\s\S]*?)\];/.exec(source);assert.ok(raw);
  const paths=[...raw[1].matchAll(/"([^"]+)"/g)].map(x=>x[1]);
  assert.ok(paths.includes("/src/i18n.mjs"));
  for(const p of paths){const r=await fetch(base+p);assert.equal(r.status,200,p);await r.arrayBuffer();}
  assert.equal((await fetch(base+"/activation-adapter.mjs")).status,404);
 }finally{await close(server);}
});
