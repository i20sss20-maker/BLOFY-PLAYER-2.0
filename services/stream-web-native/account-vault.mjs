// Optional account vault. Retains only already issued, sealed web-session cookies,
// never a code, Xtream username/password or M3U URL. Every switch revalidates upstream.
import {randomBytes,createCipheriv,createDecipheriv} from "node:crypto";
const NAME="__Secure-blofy_native_accounts",PATH="/api/native-accounts",MAX_AGE=2592000;
const profilePattern=/^[a-f0-9]{24}$/i,sessionPattern=/^[A-Za-z0-9_-]{30,680}$/;
export function cookieValue(header,name){
 const values=String(header||"").split(";").map(x=>x.trim()).filter(x=>x.startsWith(name+"="));
 return values.length===1?values[0].slice(name.length+1):"";
}
export function normalizeAccounts(rows,now=Date.now()){
 if(!Array.isArray(rows))return [];
 const out=[],seen=new Set();
 for(const row of rows.slice(0,6)){
  if(!profilePattern.test(row?.id||"")||!sessionPattern.test(row?.session||"")||!Number.isFinite(row.expiresAt)||row.expiresAt<=now||seen.has(row.id))continue;
  seen.add(row.id);out.push({id:row.id,label:String(row.label||"اشتراك").trim().slice(0,40)||"اشتراك",session:row.session,expiresAt:row.expiresAt});
 }
 return out;
}
export function accountCodec(key){
 if(typeof key!=="string"||! /^[a-f0-9]{64}$/i.test(key))throw Error("Invalid account vault key");
 const secret=Buffer.from(key,"hex");
 return {
  encode(rows,now=Date.now()){
   const iv=randomBytes(12),cipher=createCipheriv("aes-256-gcm",secret,iv);
   cipher.setAAD(Buffer.from("BLOFY_NATIVE_ACCOUNT_V1"));
   const data=Buffer.concat([cipher.update(JSON.stringify(normalizeAccounts(rows,now)),"utf8"),cipher.final()]);
   const value=Buffer.concat([iv,cipher.getAuthTag(),data]).toString("base64url");
   if(value.length>3500)throw Error("account_vault_full");return value;
  },
  decode(value,now=Date.now()){
   try{if(!value||value.length>3500)return [];const b=Buffer.from(value,"base64url");if(b.length<29)return [];
    const c=createDecipheriv("aes-256-gcm",secret,b.subarray(0,12));c.setAAD(Buffer.from("BLOFY_NATIVE_ACCOUNT_V1"));c.setAuthTag(b.subarray(12,28));
    return normalizeAccounts(JSON.parse(Buffer.concat([c.update(b.subarray(28)),c.final()]).toString("utf8")),now);
   }catch{return [];}
  }
 };
}
const vaultCookie=(value,age=MAX_AGE)=>NAME+"="+value+"; Path="+PATH+"; HttpOnly; Secure; SameSite=Strict; Max-Age="+age;
export const clearVaultCookie=()=>vaultCookie("",0);
export const publicAccounts=rows=>rows.map(({id,label,expiresAt})=>({id,label,expiresAt}));
const sessionCookie=(value,expiresAt,now)=>"bv_session="+value+"; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age="+Math.min(MAX_AGE,Math.max(0,Math.floor((expiresAt-now)/1000)));
export function accountRequestAllowed(method,headers,publicOrigin){
 return method==="GET"||method==="POST"&&headers.origin===publicOrigin&&(!headers["sec-fetch-site"]||headers["sec-fetch-site"]==="same-origin")&&/^application\/json(?:\s*;|$)/i.test(headers["content-type"]||"");
}
export function createAccountHandler({key,publicOrigin,validate,now=Date.now}={}){
 if(!key||!publicOrigin||typeof validate!=="function")return null;
 const u=new URL(publicOrigin);if(u.protocol!=="https:"||u.origin!==publicOrigin)throw Error("Account vault requires exact HTTPS public origin");
 const codec=accountCodec(key);
 const response=(status,body,cookies=[])=>({status,body,cookies});
 return async function handle({method,path,headers={},body={}}){
  if(!accountRequestAllowed(method,headers,publicOrigin))return response(403,{ok:false,error:"invalid_origin"});
  const time=now(),rows=codec.decode(cookieValue(headers.cookie,NAME),time);
  if(method==="GET"&&path===PATH)return response(200,{ok:true,accounts:publicAccounts(rows)});
  if(method!=="POST")return response(404,{ok:false,error:"not_found"});
  if(path===PATH+"/clear")return response(200,{ok:true,accounts:[]},[clearVaultCookie()]);
  if(path===PATH+"/save"){
   const current=cookieValue(headers.cookie,"bv_session");
   if(!sessionPattern.test(current))return response(401,{ok:false,error:"activation_required"});
   const checked=await validate(current);
   if(!checked?.active||!profilePattern.test(checked.profileKey||"")||!Number.isFinite(Number(checked.expiresAt))||Number(checked.expiresAt)<=time)return response(401,{ok:false,error:"invalid_session"});
   const next=[{id:checked.profileKey,label:typeof body.label==="string"?body.label:"اشتراك",session:current,expiresAt:Number(checked.expiresAt)},...rows.filter(x=>x.id!==checked.profileKey)];
   if(next.length>6)return response(409,{ok:false,error:"account_vault_full"});
   try{return response(200,{ok:true,accounts:publicAccounts(normalizeAccounts(next,time))},[vaultCookie(codec.encode(next,time))]);}catch{return response(409,{ok:false,error:"account_vault_full"});}
  }
  if(!profilePattern.test(body?.id||""))return response(400,{ok:false,error:"invalid_account"});
  const selected=rows.find(x=>x.id===body.id);
  if(!selected)return response(404,{ok:false,error:"account_not_found"});
  if(path===PATH+"/remove"){
   const next=rows.filter(x=>x.id!==selected.id);
   return response(200,{ok:true,accounts:publicAccounts(next)},[vaultCookie(codec.encode(next,time))]);
  }
  if(path===PATH+"/switch"){
   const checked=await validate(selected.session);
   if(!checked?.active||checked.profileKey!==selected.id||!Number.isFinite(Number(checked.expiresAt))||Number(checked.expiresAt)<=time)return response(401,{ok:false,error:"saved_session_expired"});
   return response(200,{ok:true},[sessionCookie(selected.session,Math.min(selected.expiresAt,Number(checked.expiresAt)),time)]);
  }
  return response(404,{ok:false,error:"not_found"});
 };
}
