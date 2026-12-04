import test from "node:test";
import assert from "node:assert/strict";
import {generateKeyPairSync,webcrypto} from "node:crypto";
import {readFile} from "node:fs/promises";
import vm from "node:vm";
import http from "node:http";
import {createOfflineIssuer} from "../offline-issuer.mjs";
import {verifyOfflinePermit,OFFLINE_LIMIT,storeOfflinePermit,readOfflinePermit,clearOfflinePermit} from "../src/offline-access.mjs";
import {createServer} from "../server.mjs";
const makeKey=()=>Buffer.from(generateKeyPairSync("ec",{namedCurve:"prime256v1"}).privateKey.export({type:"pkcs8",format:"pem"})).toString("base64");
const key=makeKey(),issuer=createOfflineIssuer(key),profileKey="a".repeat(24),now=1800000000000;
const active={active:true,profileKey,expiresAt:now+2*OFFLINE_LIMIT};
test("offline permit is signed, time-limited and contains no access token",async()=>{
 const permit=issuer.issue(active,now);
 assert.deepEqual(await verifyOfflinePermit(permit,issuer.publicKey,now,webcrypto.subtle),{active:true,profileKey,expiresAt:now+OFFLINE_LIMIT,offlineOnly:true});
 const payload=JSON.parse(Buffer.from(permit.payload,"base64url").toString("utf8"));
 assert.equal(payload.token,undefined);assert.equal(payload.expiresAt,now+OFFLINE_LIMIT);
 assert.equal(issuer.publicKey.d,undefined);
 assert.equal(await verifyOfflinePermit(permit,issuer.publicKey,now+OFFLINE_LIMIT,webcrypto.subtle),null);
 assert.equal(await verifyOfflinePermit(permit,issuer.publicKey,now-1,webcrypto.subtle),null);
});
test("offline permit rejects tampering, other keys and inactive subscriptions",async()=>{
 const permit=issuer.issue(active,now);
 const data=JSON.parse(Buffer.from(permit.payload,"base64url").toString("utf8"));data.profileKey="b".repeat(24);
 const changed={...permit,payload:Buffer.from(JSON.stringify(data)).toString("base64url")};
 assert.equal(await verifyOfflinePermit(changed,issuer.publicKey,now,webcrypto.subtle),null);
 assert.equal(await verifyOfflinePermit(permit,createOfflineIssuer(makeKey()).publicKey,now,webcrypto.subtle),null);
 assert.equal(issuer.issue({...active,active:false},now),null);
 assert.equal(issuer.issue({...active,expiresAt:now},now),null);
 assert.equal(issuer.issue({...active,profileKey:"invalid"},now),null);
 const short=issuer.issue({...active,expiresAt:now+5000},now);
 assert.equal((await verifyOfflinePermit(short,issuer.publicKey,now,webcrypto.subtle)).expiresAt,now+5000);
});
test("offline storage saves only signed envelope and clears locally",()=>{
 const data=new Map(),storage={setItem:(k,v)=>data.set(k,v),getItem:k=>data.get(k),removeItem:k=>data.delete(k)};
 const permit=issuer.issue(active,now);
 assert.equal(storeOfflinePermit({...permit,password:"ignored"},storage),true);assert.deepEqual(readOfflinePermit(storage),permit);
 clearOfflinePermit(storage);assert.equal(readOfflinePermit(storage),null);
});
test("service worker caches only public shell and never intercepts authenticated API or media",async()=>{
 const source=await readFile(new URL("../sw.js",import.meta.url),"utf8"),handlers=new Map();
 const cache={addAll:async requests=>{assert.ok(requests.length>10);for(const r of requests){assert.equal(r.credentials,"omit");assert.ok(!r.url.includes("/api/"));}},match:async()=>null};
 class FixtureRequest{constructor(url,opts){this.url=url;Object.assign(this,opts);}}
 vm.runInNewContext(source,{self:{location:{origin:"https://stream.example.test"},addEventListener:(k,f)=>handlers.set(k,f)},URL,Request:FixtureRequest,caches:{open:async()=>cache},fetch:async()=>({ok:true})});
 let installation;handlers.get("install")({waitUntil:p=>installation=p});await installation;
 for(const [url,method,mode,expected] of [
  ["/","GET","navigate",true],["/src/app.mjs","GET","cors",true],["/offline-key.json","GET","cors",true],["/api/session","GET","cors",false],["/api/native-offline/permit","GET","cors",false],["/api/download/movie/1.mp4","GET","cors",false],["/src/app.mjs?token=anything","GET","cors",false],["/src/app.mjs","POST","cors",false],["https://external.example/src/app.mjs","GET","cors",false]]){
  let handled=false;handlers.get("fetch")({request:{method,mode,url:new URL(url,"https://stream.example.test").href},respondWith:p=>{handled=true;void p;}});assert.equal(handled,expected,url);
 }
});
const listen=s=>new Promise(resolve=>s.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+s.address().port)));
const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections?.();});
test("offline signing endpoint revalidates session and is never cached",async()=>{
 const upstream=http.createServer((req,res)=>{
  res.setHeader("Content-Type","application/json");
  if(req.url!=="/api/session"||req.headers.cookie!=="bv_session="+"a".repeat(130)){res.statusCode=401;res.end("{}");return;}
  res.end(JSON.stringify({...active,expiresAt:Date.now()+OFFLINE_LIMIT}));
 });
 const origin=await listen(upstream),server=createServer({upstream:origin,offlineKey:key}),base=await listen(server);
 try{
  const keyResponse=await fetch(base+"/offline-key.json");assert.equal(keyResponse.status,200);const pub=await keyResponse.json();assert.equal(pub.enabled,true);assert.equal(pub.key.d,undefined);
  assert.equal((await fetch(base+"/api/native-offline/permit")).status,401);
  const response=await fetch(base+"/api/native-offline/permit",{headers:{cookie:"bv_session="+"a".repeat(130)}});
  assert.equal(response.status,200);assert.equal(response.headers.get("cache-control"),"no-store");assert.equal((await verifyOfflinePermit(await response.json(),pub.key)).profileKey,profileKey);
  const manifest=await fetch(base+"/manifest.webmanifest");assert.equal(manifest.status,200);assert.equal((await manifest.json()).display,"standalone");
  assert.equal((await fetch(base+"/sw.js")).status,200);
 }finally{await close(server);await close(upstream);}
});
