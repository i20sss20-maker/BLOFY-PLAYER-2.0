import test from "node:test";
import assert from "node:assert/strict";
import {accountCodec,createAccountHandler,cookieValue} from "../account-vault.mjs";
import {createFocusPreview} from "../src/focus-preview.mjs";
const key="a".repeat(64),origin="https://stream.example.test",path="/api/native-accounts",id="b".repeat(24),id2="d".repeat(24),session="c".repeat(130),session2="e".repeat(130),now=1700000000000,expiry=now+600000;
const headers={origin,"content-type":"application/json","sec-fetch-site":"same-origin"};
const getCookie=(r)=>r.cookies[0].split(";")[0];
test("vault encrypts session values, rejects modified data, expires entries",()=>{
 const codec=accountCodec(key),rows=[{id,label:"Fixture",session,expiresAt:expiry}],value=codec.encode(rows,now);
 assert.equal(value.includes(session),false);assert.deepEqual(codec.decode(value,now),rows);
 const raw=Buffer.from(value,"base64url");raw[30]^=1;assert.deepEqual(codec.decode(raw.toString("base64url"),now),[]);
 assert.deepEqual(codec.decode(value,expiry),[]);assert.deepEqual(accountCodec("f".repeat(64)).decode(value,now),[]);
 assert.equal(cookieValue("bv_session=a; bv_session=b","bv_session"),"");
});
test("account vault requires verified session and emits only metadata in JSON",async()=>{
 const handle=createAccountHandler({key,publicOrigin:origin,now:()=>now,validate:async s=>s===session?{active:true,profileKey:id,expiresAt:expiry}:null});
 const result=await handle({method:"POST",path:path+"/save",headers:{...headers,cookie:"bv_session="+session},body:{label:"اشتراك 1",password:"ignored"}});
 assert.equal(result.status,200);assert.deepEqual(result.body.accounts,[{id,label:"اشتراك 1",expiresAt:expiry}]);
 assert.match(result.cookies[0],/HttpOnly; Secure; SameSite=Strict/);assert.equal(JSON.stringify(result.body).includes(session),false);
 assert.equal((await handle({method:"POST",path:path+"/save",headers,body:{label:"Unknown"}})).status,401);
 const listed=await handle({method:"GET",path,headers:{cookie:getCookie(result)}});assert.equal(listed.body.accounts[0].id,id);
 const switched=await handle({method:"POST",path:path+"/switch",headers:{...headers,cookie:getCookie(result)},body:{id}});
 assert.equal(switched.status,200);assert.match(switched.cookies[0],/^bv_session=/);assert.deepEqual(switched.body,{ok:true});
 assert.equal((await handle({method:"POST",path:path+"/switch",headers:{...headers,origin:"https://evil.example",cookie:getCookie(result)},body:{id}})).status,403);
});
test("multiple accounts switch only to verified matching profile, remove and clear locally",async()=>{
 let disabled=false;
 const handle=createAccountHandler({key,publicOrigin:origin,now:()=>now,validate:async s=>s===session?{active:!disabled,profileKey:id,expiresAt:expiry}:s===session2?{active:true,profileKey:id2,expiresAt:expiry}:null});
 const save=async(s,cookie)=>handle({method:"POST",path:path+"/save",headers:{...headers,cookie:"bv_session="+s+(cookie?"; "+cookie:"")},body:{label:"Saved"}});
 const first=await save(session),second=await save(session2,getCookie(first)),cookie=getCookie(second);
 assert.equal(second.body.accounts.length,2);
 disabled=true;assert.equal((await handle({method:"POST",path:path+"/switch",headers:{...headers,cookie},body:{id}})).status,401);
 assert.equal((await handle({method:"POST",path:path+"/switch",headers:{...headers,cookie},body:{id:id2}})).status,200);
 const remove=await handle({method:"POST",path:path+"/remove",headers:{...headers,cookie},body:{id}});assert.deepEqual(remove.body.accounts.map(a=>a.id),[id2]);
 const clear=await handle({method:"POST",path:path+"/clear",headers:{...headers,cookie},body:{}});assert.match(clear.cookies[0],/Max-Age=0/);
});
test("focus preview cancels previous focus, respects opt-in and rechecks eligibility",()=>{
 let enabled=true,allowed=true,next=0;const pending=new Map(),played=[];
 const preview=createFocusPreview({enabled:()=>enabled,canPlay:()=>allowed,play:i=>played.push(i),schedule:f=>{pending.set(++next,f);return next;},cancel:i=>pending.delete(i)});
 const run=()=>{for(const [id,f] of [...pending]){pending.delete(id);f();}};
 preview.focus("1");preview.focus("2");run();assert.deepEqual(played,["2"]);
 preview.focus("3");preview.clear();run();assert.deepEqual(played,["2"]);
 preview.focus("4");allowed=false;run();assert.deepEqual(played,["2"]);
 allowed=true;enabled=false;preview.focus("5");run();assert.deepEqual(played,["2"]);
});
