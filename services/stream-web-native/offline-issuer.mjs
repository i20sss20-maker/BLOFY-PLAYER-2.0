import {createPrivateKey,createPublicKey,sign} from "node:crypto";
const LIMIT=24*60*60*1000;
export function createOfflineIssuer(encodedKey){
 if(!encodedKey)return null;
 const key=createPrivateKey(Buffer.from(encodedKey,"base64").toString("utf8"));
 if(key.asymmetricKeyType!=="ec"||key.asymmetricKeyDetails?.namedCurve!=="prime256v1")throw Error("Offline signing requires a P-256 private key");
 const publicKey=createPublicKey(key).export({format:"jwk"});
 return {
  publicKey:{kty:publicKey.kty,crv:publicKey.crv,x:publicKey.x,y:publicKey.y},
  issue(session,now=Date.now()){
   const expiry=Number(session?.expiresAt);
   if(session?.active!==true||! /^[a-f0-9]{24}$/i.test(session.profileKey||"")||!Number.isSafeInteger(expiry)||expiry<=now)return null;
   const payload=Buffer.from(JSON.stringify({v:1,purpose:"blofy-native-offline",profileKey:session.profileKey,issuedAt:now,expiresAt:Math.min(expiry,now+LIMIT)})).toString("base64url");
   const signature=sign("sha256",Buffer.from(payload),{key,dsaEncoding:"ieee-p1363"}).toString("base64url");
   return {payload,signature};
  }
 };
}
