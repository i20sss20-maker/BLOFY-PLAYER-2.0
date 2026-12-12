import {test} from 'bun:test';
import assert from 'node:assert/strict';
import {mkdtempSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {createCipheriv,randomBytes} from 'node:crypto';
import {stableAccountProfileKey} from './web-profile-key.mjs';
const origin='https://blofy-qa.invalid';
const token=n=>'v1.12345678-1234-4234-8234-'+String(n).padStart(12,'0')+'.'+'A'.repeat(43);
test('HTTP integration: migration, two accounts, switch, restore, isolation, expiry and logout',async()=>{
 const dir=mkdtempSync(join(tmpdir(),'blofy-http-qa-'));
 const originalFetch=globalThis.fetch,originalServe=Bun.serve;
 const oldEnv={...process.env};
 let handler,upstreamStatus=200,requests=0,unexpected=0,expiry=()=>Date.now()+3600000,sessionBarrier=null;
 const accounts=new Map([[token(1),true],[token(2),true],[token(3),true]]);
 try{
  Object.assign(process.env,{VIDAA_SESSION_KEY:'17'.repeat(32),BLOFY_WEB_SAVED_LOGIN_QA:'1',BLOFY_WEB_MULTI_ACCOUNT_QA:'1',BLOFY_WEB_VAULT_PATH:join(dir,'vault.sqlite'),BLOFY_WEB_VAULT_ORIGIN:origin,BLOFY_WEB_SYNTHETIC_ONLY:'0',RAILWAY_ENVIRONMENT_NAME:'',RAILWAY_PROJECT_ID:''});
  // Capture the real HTTP handler, but do not bind a port or allow any external traffic.
  Bun.serve=options=>{handler=options.fetch;return {port:0}};
  globalThis.fetch=async(input,init)=>{
   requests++;
   const u=new URL(String(input));
   if(u.origin==='https://blofyplayer.com'&&u.pathname==='/api/v1/stream/app/redeem'){
    const code=JSON.parse(init.body).code,n=Number(code);
    return Response.json({ok:true,accessToken:token(n),account:{expiresAt:Date.now()+3600000}});
   }
   if(u.origin==='https://blofyplayer.com'&&u.pathname==='/api/v1/stream/app/session'){
    const t=new Headers(init.headers).get('authorization')?.slice(7);
    if(sessionBarrier&&sessionBarrier.token===t){const barrier=sessionBarrier;sessionBarrier=null;barrier.enter();await barrier.release;}
    if(upstreamStatus!==200)return Response.json({ok:false},{status:upstreamStatus});
    return Response.json({ok:true,active:accounts.get(t)===true,expiresAt:expiry()});
   }
   unexpected++;throw Error('unexpected outbound request blocked');
  };
  await import('./server.ts');
  assert.equal(typeof handler,'function');
  const jar=new Map(),other=new Map();
  async function call(path,body,options={}){
   const cookies=options.jar||jar,headers=new Headers({cookie:[...cookies].map(([k,v])=>k+'='+v).join('; ')});
   if(body!==undefined){headers.set('content-type','application/json');headers.set('origin',options.origin||origin)}
   const response=await handler(new Request(origin+path,{method:body===undefined?'GET':'POST',headers,body:body===undefined?undefined:JSON.stringify(body)}));
   for(const line of response.headers.getSetCookie()){
    const [first]=line.split(';'),at=first.indexOf('='),name=first.slice(0,at),value=first.slice(at+1);
    if(/Max-Age=0(?:;|$)/i.test(line))cookies.delete(name);else cookies.set(name,value);
   }
   return {status:response.status,body:await response.json()};
  }
  const redeem=n=>({code:String(n).padStart(8,'0'),deviceKey:'a'.repeat(64)});
  const before=requests;
  assert.equal((await call('/api/redeem',redeem(1),{origin:'https://evil.invalid'})).status,403);
  assert.equal(requests,before);
  const first=await call('/api/redeem',redeem(1));assert.equal(first.status,200);
  const second=await call('/api/redeem',redeem(2));assert.equal(second.status,200);
  const a=first.body.profileKey,b=second.body.profileKey;assert.notEqual(a,b);
  let list=await call('/api/saved-logins');assert.equal(list.body.accounts.length,2);assert.equal(list.body.activeSlot,b);
  assert.equal(list.body.accounts.some(x=>'token'in x||'sealed'in x),false);
  assert.equal((await call('/api/saved-logins/rename',{slot:a,label:'حساب أول'})).status,200);
  assert.equal((await call('/api/saved-logins/switch',{slot:a})).body.profileKey,a);
  assert.equal((await call('/api/saved-logins/remove',{slot:a})).status,409);
  jar.delete('bv_session');
  assert.equal((await call('/api/saved-logins/restore',{})).body.profileKey,a);
  upstreamStatus=503;
  assert.equal((await call('/api/saved-logins/switch',{slot:b})).status,503);
  list=await call('/api/saved-logins');assert.equal(list.body.activeSlot,a);assert.equal(list.body.accounts.length,2);
  upstreamStatus=200;accounts.set(token(2),false);
  assert.equal((await call('/api/saved-logins/switch',{slot:b})).status,401);
  assert.equal((await call('/api/redeem',redeem(3),{jar:other})).status,200);
  assert.equal((await call('/api/saved-logins/switch',{slot:a},{jar:other})).status,404);
  assert.equal((await call('/api/saved-logins/remove',{slot:b})).status,200);
  assert.equal((await call('/api/logout',{})).status,200);assert.equal(jar.size,0);
  assert.equal((await call('/api/saved-logins',{},{jar:other})).status,404);
  assert.equal((await call('/api/saved-logins',undefined,{jar:other})).body.accounts.length,1);
  // Actual legacy cookies: use the previous AES-GCM wire format with synthetic keys.
  const legacy=new Map(),key=Buffer.from('17'.repeat(32),'hex');
  function legacySeal(t){
   const iv=randomBytes(12),cipher=createCipheriv('aes-256-gcm',key,iv);
   const data=Buffer.concat([cipher.update(t,'utf8'),cipher.final()]);
   return Buffer.concat([iv,cipher.getAuthTag(),data]).toString('base64url')
  }
  legacy.set('bv_session',legacySeal(token(1)));legacy.set('bv_active_mode','code');
  legacy.set('bv_saved_xtream',legacySeal(token(3)));
  assert.deepEqual((await call('/api/saved-logins',undefined,{jar:legacy})).body.modes,['code','xtream']);
  const migrated=await call('/api/saved-logins/switch',{mode:'xtream'},{jar:legacy});
  assert.equal(migrated.status,200);
  assert.equal(migrated.body.profileKey,stableAccountProfileKey(token(3),key));
  assert.equal(legacy.has('bv_saved_xtream'),false);assert.equal(legacy.has('bv_vault'),true);
  assert.equal((await call('/api/saved-logins',undefined,{jar:legacy})).body.accounts.length,2);
  expiry=()=>Date.now()-1000;
  assert.equal((await call('/api/saved-logins/switch',{slot:a},{jar:legacy})).status,401);
  expiry=()=>new Date(Date.now()+3600000).toISOString();
  assert.equal((await call('/api/saved-logins/switch',{slot:a},{jar:legacy})).status,200);
  const staleCookies=new Map(legacy);
  // Hold the entitlement response while another tab deletes the target.
  let enter,release;
  const entered=new Promise(r=>enter=r),released=new Promise(r=>release=r);
  sessionBarrier={token:token(3),enter,release:released};
  const delayedJar=new Map(legacy);
  const delayed=call('/api/saved-logins/switch',{slot:stableAccountProfileKey(token(3),key)},{jar:delayedJar});
  await entered;
  assert.equal((await call('/api/saved-logins/remove',{slot:stableAccountProfileKey(token(3),key)},{jar:legacy})).status,200);
  release();assert.equal((await delayed).status,409);
  assert.equal((await call('/api/saved-logins',undefined,{jar:legacy})).body.accounts.length,1);
  assert.equal((await call('/api/logout',{},{jar:legacy})).status,200);
  assert.equal((await call('/api/session',undefined,{jar:staleCookies})).status,401);
  assert.equal(unexpected,0);
 }finally{
  globalThis.fetch=originalFetch;Bun.serve=originalServe;
  for(const k of Object.keys(process.env))if(!(k in oldEnv))delete process.env[k];
  Object.assign(process.env,oldEnv);rmSync(dir,{recursive:true,force:true});
 }
});
