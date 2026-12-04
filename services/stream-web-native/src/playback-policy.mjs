// Browser-side policy only. MPEG-TS timestamp correction remains an engine responsibility.
export function forwardLiveTarget({current,start,end,targetLatency=6,maxLatency=12}){
 if(![current,start,end,targetLatency,maxLatency].every(Number.isFinite)||start<0||end<=start||targetLatency<=0||maxLatency<=targetLatency)return null;
 if(end-current<=maxLatency)return null;
 const target=Math.max(start,end-targetLatency);
 return target>current+.5&&target<end?target:null;
}
export function liveRate({current,end,bufferedAhead,paused=false}){
 if(paused||![current,end,bufferedAhead].every(Number.isFinite)||bufferedAhead<2)return 1;
 return end-current>8&&end-current<=12?1.05:1;
}
export function retryAllowed({status=0,type="",live=false}={}){
 // A gone live segment is recoverable only by a fresh authenticated session.
 if(Number(status)===410)return live&&type==="network";
 if([400,401,403,404,405,410,416,422,429].includes(Number(status)))return false;
 return Number(status)>=500||Number(status)===408||Number(status)===0&&["network","media","stall"].includes(type);
}
export class RecoveryBudget{
 constructor({max=2,windowMs=60000}={}){this.max=max;this.windowMs=windowMs;this.attempts=[];}
 take(now=Date.now()){this.attempts=this.attempts.filter(t=>now-t<this.windowMs);if(this.attempts.length>=this.max)return false;this.attempts.push(now);return true;}
}
export function durationSeconds(value){
 if(typeof value==="string"&&/^\d{1,3}:\d{2}:\d{2}$/.test(value)){const [h,m,s]=value.split(":").map(Number);if(m>=60||s>=60)return null;value=h*3600+m*60+s;}
 const n=Number(value);return Number.isFinite(n)&&n>=120&&n<=21600?Math.round(n):null;
}
export function compatibleVodPath({kind,id,extension,duration,sid}){
 if(!["movie","series"].includes(kind)||! /^[1-9][0-9]{0,14}$/.test(String(id))||! /^(mkv|mp4|avi|mov|ts)$/i.test(extension)||! /^[a-f0-9]{32}$/.test(sid))throw Error("Invalid compatible VOD");
 const seconds=durationSeconds(duration);
 if(!seconds)return null;
 const path="/api/vodfull/"+kind+"/"+id+"/"+extension.toLowerCase()+"/0/"+seconds;
 return {manifest:path+"/index.m3u8?sid="+sid+"&at=0",stop:path+"/stop?sid="+sid};
}
