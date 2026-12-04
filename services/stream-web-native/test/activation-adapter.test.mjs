import test from "node:test";
import assert from "node:assert/strict";
import {createActivationAdapter,approvedOrigins,normalizeEntry,sessionCodec} from "../activation-adapter.mjs";
import {createServer} from "../server.mjs";
import http from "node:http";
const key="a".repeat(64),deviceKey="b".repeat(64),token="v1.12345678-1234-4123-8123-123456789abc."+"c".repeat(43),host="https://provider.example.test";
test("approved Xtream and M3U input cannot fetch arbitrary hosts or retired origin",()=>{
 const allowed=approvedOrigins(host);
 const expected={username:"user",password:"pass",deviceKey};
 assert.deepEqual(normalizeEntry({mode:"xtream",host,deviceKey,username:"user",password:"pass"},allowed),expected);
 assert.deepEqual(normalizeEntry({mode:"m3u",url:host+"/get.php?username=user&password=pass&type=m3u_plus&output=ts",deviceKey},allowed),expected);
 for(const url of ["http://127.0.0.1/get.php?username=user&password=pass",host+"/get.php?username=user&username=other&password=pass",host+"/playlist.m3u",host+"/get.php?username=user&password=pass&redirect=https://bad.example"])assert.throws(()=>normalizeEntry({mode:"m3u",url,deviceKey},allowed));
 assert.throws(()=>approvedOrigins("https://x.blofyplayer.com"));
});
test("native session codec preserves existing sealed-cookie and stable profile format",()=>{
 const codec=sessionCodec(key),sealed=codec.seal(token);
 assert.equal(codec.unseal(sealed),token);assert.equal(sessionCodec("f".repeat(64)).unseal(sealed),null);
 assert.match(codec.profile(token),/^[a-f0-9]{24}$/);
 assert.equal(codec.profile(token),codec.profile(token.slice(0,-43)+"d".repeat(43)));
});
test("native login uses fixed private gateway, validates entitlement and never returns token",async()=>{
 const calls=[];
 const adapter=createActivationAdapter({origin:"http://127.0.0.1:12345",key,origins:host,fetcher:async (url,opts)=>{
  calls.push({url:url.href,opts});return new Response(JSON.stringify(url.pathname.endsWith("/session")?{active:true,expiresAt:Date.now()+60000}:{ok:true,accessToken:token}),{headers:{"content-type":"application/json"}});
 }});
 const out=await adapter.handle({path:"/api/direct-login",method:"POST",headers:{},body:{mode:"xtream",host,username:"user",password:"pass",deviceKey}});
 assert.equal(out.status,200);assert.equal(out.body.active,true);assert.ok(!JSON.stringify(out.body).includes(token));
 assert.match(out.cookie,/HttpOnly; Secure; SameSite=Strict/);
 assert.equal(calls[0].url,"http://127.0.0.1:12345/api/v1/stream/app/web-bound-login");
 assert.deepEqual(JSON.parse(calls[0].opts.body),{username:"user",password:"pass",deviceKey});
 assert.equal(calls[1].opts.headers.Authorization,"Bearer "+token);assert.equal(calls[0].opts.redirect,"error");
 const cookie=out.cookie.split(";")[0];assert.equal((await adapter.handle({path:"/api/session",method:"GET",headers:{cookie}})).status,200);
});
const listen=s=>new Promise(resolve=>s.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+s.address().port)));
const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections?.();});
test("standalone native activation works without legacy web API and rejects cross-origin writes",async()=>{
 const upstream=http.createServer((req,res)=>{res.setHeader("Content-Type","application/json");if(req.url.endsWith("/redeem"))res.end(JSON.stringify({ok:true,accessToken:token}));else if(req.url.endsWith("/session")&&req.headers.authorization==="Bearer "+token)res.end(JSON.stringify({active:true,expiresAt:Date.now()+60000}));else{res.statusCode=401;res.end("{}");}});
 const origin=await listen(upstream),server=createServer({activationOrigin:origin,sessionKey:key,providerOrigins:host,publicOrigin:"https://stream.example.test"}),base=await listen(server);
 try{
  assert.equal((await fetch(base+"/api/login-modes")).status,200);
  const headers={"content-type":"application/json",origin:"https://stream.example.test"};
  const body=JSON.stringify({code:"12345678",deviceKey});
  assert.equal((await fetch(base+"/api/redeem",{method:"POST",headers:{...headers,origin:"https://evil.example"},body})).status,403);
  const r=await fetch(base+"/api/redeem",{method:"POST",headers,body});assert.equal(r.status,200);assert.equal((await r.json()).active,true);
  const cookie=r.headers.get("set-cookie").split(";")[0];assert.equal((await fetch(base+"/api/session",{headers:{cookie}})).status,200);
  const logout=await fetch(base+"/api/logout",{method:"POST",headers,body:"{}"});assert.equal(logout.status,200);assert.match(logout.headers.get("set-cookie"),/Max-Age=0/);
  assert.equal((await fetch(base+"/api/session")).status,401);
 }finally{await close(server);await close(upstream);}
});

test("CONNECT is opt-in, exchanges approved credentials privately and validates the resulting session",async()=>{
 const calls=[],code="BC-"+"a".repeat(24);
 const adapter=createActivationAdapter({origin:"http://127.0.0.1:12345",key,origins:host,connectEnabled:true,fetcher:async(url,opts)=>{
  calls.push({path:url.pathname,body:opts.body?JSON.parse(opts.body):null});
  const body=url.pathname.endsWith("/connect/redeem")?{ok:true,type:"external_xtream",providerVerified:false,credentials:{host,username:"user",password:"pass"}}:url.pathname.endsWith("/session")?{active:true,expiresAt:Date.now()+60000}:{ok:true,accessToken:token};
  return new Response(JSON.stringify(body));
 }});
 const input={path:"/api/connect/redeem",method:"POST",headers:{},body:{code,deviceKey}};
 assert.equal((await adapter.handle({...input,body:{code:"12345678",deviceKey}})).status,400);
 assert.equal(calls.length,0);
 const result=await adapter.handle(input);
 assert.equal(result.status,200);assert.equal(result.body.active,true);
 assert.deepEqual(calls.map(c=>c.path),["/api/v1/stream/connect/redeem","/api/v1/stream/app/web-bound-login","/api/v1/stream/app/session"]);
 assert.deepEqual(calls[1].body,{username:"user",password:"pass",deviceKey});
 assert.equal(result.body.credentials,undefined);assert.equal(result.body.accessToken,undefined);
 const disabled=createActivationAdapter({origin:"http://127.0.0.1:12345",key,origins:host,fetcher:async()=>{throw Error("must not request");}});
 assert.equal((await disabled.handle(input)).status,503);
});
test("CONNECT refuses non-approved provider without forwarding credentials to activation",async()=>{
 let calls=0;
 const adapter=createActivationAdapter({origin:"http://127.0.0.1:12345",key,origins:host,connectEnabled:true,fetcher:async()=>{calls++;return new Response(JSON.stringify({ok:true,type:"external_xtream",providerVerified:false,credentials:{host:"https://unapproved.example.test",username:"user",password:"pass"}}));}});
 const r=await adapter.handle({path:"/api/connect/redeem",method:"POST",headers:{},body:{code:"BC-"+"b".repeat(24),deviceKey}});
 assert.equal(r.status,400);assert.equal(r.cookie,undefined);assert.equal(calls,1);
});
