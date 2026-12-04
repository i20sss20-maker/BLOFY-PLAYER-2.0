// Independent first-party activation adapter. No external provider fetches.
// An explicitly configured HTTPS provider origin is only a credential-entry
// label; all actual requests go to the fixed private BLOFY activation service.
import {createCipheriv,createDecipheriv,createHmac,randomBytes} from "node:crypto";
import {cookieValue} from "./account-vault.mjs";
import {boundedJson} from "./auxiliary-adapter.mjs";
const TOKEN=/^v1\.([0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})\.[A-Za-z0-9_-]{43}$/i;
const DEVICE=/^[a-f0-9]{64}$/;
const credentials=value=>typeof value==="string"&&value.length>0&&value.length<=256&&!/[\x00-\x1f\x7f]/.test(value);
export function approvedOrigins(value=""){
 const set=new Set();
 for(const part of value.split(",").map(x=>x.trim()).filter(Boolean)){
  const u=new URL(part);
  if(u.protocol!=="https:"||u.username||u.password||u.pathname!=="/"||u.search||u.hash||u.hostname==="x.blofyplayer.com")throw Error("Invalid or retired provider origin");
  set.add(u.origin);
 }
 return set;
}
export function normalizeEntry(input,origins){
 if(!input||!DEVICE.test(input.deviceKey||""))throw Error("invalid_device");
 const raw=input.mode==="xtream"?input.host:input.mode==="m3u"?input.url:null;
 if(typeof raw!=="string"||raw.length>2048||raw!==raw.trim()||/[\x00-\x1f\x7f]/.test(raw))throw Error("invalid_provider");
 const u=new URL(raw);
 if(u.protocol!=="https:"||u.username||u.password||u.hash||!origins.has(u.origin))throw Error("provider_not_approved");
 let username,password;
 if(input.mode==="xtream"){if(u.pathname!=="/"||u.search)throw Error("invalid_host");({username,password}=input);}
 else{
  if(u.pathname!=="/get.php")throw Error("unsupported_playlist");
  const seen=new Set();for(const [name] of u.searchParams){if(!["username","password","type","output"].includes(name)||seen.has(name))throw Error("invalid_playlist");seen.add(name);}
  const type=u.searchParams.get("type"),output=u.searchParams.get("output");
  if(type&&!["m3u","m3u_plus"].includes(type)||output&&!["ts","m3u8"].includes(output))throw Error("invalid_playlist");
  username=u.searchParams.get("username");password=u.searchParams.get("password");
 }
 if(!credentials(username)||!credentials(password))throw Error("invalid_credentials");
 return {username,password,deviceKey:input.deviceKey};
}
export function sessionCodec(hex){
 if(!/^[a-f0-9]{64}$/i.test(hex||""))throw Error("Invalid activation session key");
 const key=Buffer.from(hex,"hex");
 return {
  seal(token){if(!TOKEN.test(token))throw Error("invalid_token");const iv=randomBytes(12),c=createCipheriv("aes-256-gcm",key,iv);return sealImpl(token,iv,c);},
  unseal(value){try{if(!/^[A-Za-z0-9_-]{30,680}$/.test(value||""))return null;const b=Buffer.from(value,"base64url");if(b.length<29||b.length>500)return null;const c=createDecipheriv("aes-256-gcm",key,b.subarray(0,12));c.setAuthTag(b.subarray(12,28));const token=Buffer.concat([c.update(b.subarray(28)),c.final()]).toString("utf8");return TOKEN.test(token)?token:null;}catch{return null;}},
  profile(token){const m=TOKEN.exec(token||"");return m?createHmac("sha256",key).update("BLOFY-WEB-PROFILE-ACCOUNT-V2\0"+m[1].toLowerCase()).digest("hex").slice(0,24):null;}
 };
}
function sealImpl(token,iv,c){const encrypted=Buffer.concat([c.update(token,"utf8"),c.final()]);return Buffer.concat([iv,c.getAuthTag(),encrypted]).toString("base64url");}
const sessionCookie=(value,age)=>"bv_session="+value+"; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age="+age;
const output=(status,body,cookie)=>({status,body,cookie});
export function createActivationAdapter({origin,key,origins="",connectEnabled=false,fetcher=fetch}={}){
 if(!origin)return null;
 const codec=sessionCodec(key),approved=approvedOrigins(origins);
 async function call(path,{method="GET",token,body}={}){
  return fetcher(new URL(path,origin),{method,headers:{Accept:"application/json",...(token?{Authorization:"Bearer "+token}:{}),...(body?{"Content-Type":"application/json"}:{})},...(body?{body:JSON.stringify(body)}:{}),redirect:"error",cache:"no-store",signal:AbortSignal.timeout(15000)});
 }
 async function validateCookie(value){
  const token=codec.unseal(value);if(!token)return null;
  try{const r=await call("/api/v1/stream/app/session",{token});if([401,403].includes(r.status))return null;if(!r.ok)throw Error("session_unavailable");const s=await r.json(),expiresAt=Number(s.expiresAt);if(s.active!==true||!Number.isSafeInteger(expiresAt)||expiresAt<=Date.now())return null;return {ok:true,active:true,profileKey:codec.profile(token),expiresAt,daysRemaining:s.daysRemaining??null};}catch{throw Error("session_unavailable");}
 }
 async function handle({path,method,headers,body}){
  if(path==="/api/login-modes"&&method==="GET")return output(200,{direct:approved.size>0,external:false,connect:connectEnabled===true&&approved.size>0,providerOrigins:[...approved]});
  if(path==="/api/logout"&&method==="POST")return output(200,{ok:true},sessionCookie("",0));
  if(path==="/api/session"&&method==="GET"){
   try{const s=await validateCookie(cookieValue(headers.cookie,"bv_session"));return s?output(200,s):output(401,{ok:false,active:false});}catch{return output(503,{ok:false,error:"session_unavailable"});}
  }
  if(method!=="POST"||!["/api/redeem","/api/direct-login","/api/connect/redeem"].includes(path))return null;
  let endpoint,input;
  if(path==="/api/redeem"){
   if(!/^(?:[0-9]{8,12}|[A-F0-9]{24})$/.test(body?.code||"")||!DEVICE.test(body?.deviceKey||""))return output(400,{ok:false,error:"invalid_code"});
   endpoint="/api/v1/stream/app/redeem";input={code:body.code,deviceKey:body.deviceKey};
  }else if(path==="/api/connect/redeem"){
   if(!connectEnabled||!approved.size)return output(503,{ok:false,error:"connect_disabled"});
   if(typeof body?.code!=="string"||!/^BC-[A-Za-z0-9_-]{24}$/.test(body.code)||!DEVICE.test(body?.deviceKey||""))return output(400,{ok:false,error:"invalid_connect_code"});
   try{
    const r=await call("/api/v1/stream/connect/redeem",{method:"POST",body:{code:body.code}});
    if(!r.ok){await r.body?.cancel();return output([400,401,403,404,409,429].includes(r.status)?r.status:503,{ok:false,error:"connect_rejected"});}
    const data=await boundedJson(r,8192);
    if(data?.ok!==true||data.type!=="external_xtream"||data.providerVerified!==false)return output(502,{ok:false,error:"invalid_connect_response"});
    try{input=normalizeEntry({mode:"xtream",host:data.credentials?.host,username:data.credentials?.username,password:data.credentials?.password,deviceKey:body.deviceKey},approved);}catch{return output(400,{ok:false,error:"connect_provider_not_supported"});}
    endpoint="/api/v1/stream/app/web-bound-login";
   }catch{return output(503,{ok:false,error:"connect_unavailable"});}
  }else{
   if(!approved.size)return output(503,{ok:false,error:"direct_login_disabled"});
   try{input=normalizeEntry(body,approved);}catch{return output(400,{ok:false,error:"invalid_provider_entry"});}
   endpoint="/api/v1/stream/app/web-bound-login";
  }
  try{
   const r=await call(endpoint,{method:"POST",body:input});
   if(!r.ok)return output([400,401,403,409,429].includes(r.status)?r.status:503,{ok:false,error:"activation_failed"});
   const data=await r.json();if(data.ok!==true||!TOKEN.test(data.accessToken||""))return output(502,{ok:false,error:"invalid_activation_response"});
   const sealed=codec.seal(data.accessToken),s=await validateCookie(sealed);if(!s)return output(401,{ok:false,error:"invalid_session"});
   return output(200,s,sessionCookie(sealed,Math.min(2592000,Math.floor((s.expiresAt-Date.now())/1000))));
  }catch{return output(503,{ok:false,error:"activation_unavailable"});}
 }
 return {handle,validateCookie,tokenFromCookie:header=>codec.unseal(cookieValue(header,"bv_session"))};
}
