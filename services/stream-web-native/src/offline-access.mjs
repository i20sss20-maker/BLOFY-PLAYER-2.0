// A signed, bounded offline entitlement is separate from the authenticated web cookie.
// Local browser storage is not DRM and cannot enforce remote revocation while offline.
export const OFFLINE_LIMIT=24*60*60*1000;
const STORAGE_KEY="blofy_native_offline_permit_v1";
function decode(value){
 if(typeof value!=="string"||! /^[A-Za-z0-9_-]+$/.test(value)||value.length>2048)throw Error("invalid_encoding");
 return Uint8Array.from(atob(value.replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
}
export async function verifyOfflinePermit(permit,key,now=Date.now(),subtle=globalThis.crypto?.subtle){
 try{
  if(!subtle||key?.kty!=="EC"||key.crv!=="P-256"||key.d!==undefined)return null;
  const signature=decode(permit?.signature);if(signature.length!==64)return null;
  const payload=decode(permit?.payload);
  const imported=await subtle.importKey("jwk",key,{name:"ECDSA",namedCurve:"P-256"},false,["verify"]);
  if(!await subtle.verify({name:"ECDSA",hash:"SHA-256"},imported,signature,new TextEncoder().encode(permit.payload)))return null;
  const data=JSON.parse(new TextDecoder().decode(payload));
  if(data.v!==1||data.purpose!=="blofy-native-offline"||! /^[a-f0-9]{24}$/i.test(data.profileKey||"")||!Number.isSafeInteger(data.issuedAt)||!Number.isSafeInteger(data.expiresAt)||data.issuedAt>now||data.expiresAt<=now||data.expiresAt-data.issuedAt>OFFLINE_LIMIT)return null;
  return {active:true,profileKey:data.profileKey,expiresAt:data.expiresAt,offlineOnly:true};
 }catch{return null;}
}
export function clearOfflinePermit(storage=globalThis.localStorage){try{storage.removeItem(STORAGE_KEY);}catch{}}
export function storeOfflinePermit(permit,storage=globalThis.localStorage){try{storage.setItem(STORAGE_KEY,JSON.stringify({payload:permit.payload,signature:permit.signature}));return true;}catch{return false;}}
export function readOfflinePermit(storage=globalThis.localStorage){try{return JSON.parse(storage.getItem(STORAGE_KEY)||"null");}catch{return null;}}
