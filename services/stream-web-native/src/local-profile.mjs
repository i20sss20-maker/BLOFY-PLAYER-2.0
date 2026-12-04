// Local playback preferences and history are profile-scoped. No credentials,
// tokens, media URLs or entitlement decisions are persisted here.
const idPattern=/^[1-9][0-9]{0,14}$/;
export function profileNamespace(profile){
 if(typeof profile!=="string"||! /^[A-Za-z0-9_-]{8,128}$/.test(profile))return null;
 return "blofy_native_v1:"+profile+":";
}
export const defaults=Object.freeze({autoResume:true,autoPreview:false,showRecent:true,showContinue:true});
export function cleanPreferences(value){
 const result={...defaults};for(const key of Object.keys(defaults))if(typeof value?.[key]==="boolean")result[key]=value[key];return result;
}
export function cleanHistory(value){
 if(!Array.isArray(value))return [];
 const seen=new Set(),out=[];
 for(const row of value.slice(0,200)){
  if(!["movie","series","live"].includes(row?.kind)||!idPattern.test(String(row.id))||!Number.isFinite(row.updatedAt)||row.updatedAt<0)continue;
  const key=row.kind+":"+row.id;if(seen.has(key))continue;seen.add(key);
  const duration=Number.isFinite(row.duration)&&row.duration>0?row.duration:0;
  const position=Number.isFinite(row.position)?Math.max(0,Math.min(row.position,duration||0)):0;
  out.push({kind:row.kind,id:String(row.id),...(row.kind==="series"&&idPattern.test(String(row.seriesId||""))?{seriesId:String(row.seriesId)}:{}),title:String(row.title||"").slice(0,200),extension:/^(mp4|mkv|avi|mov|ts|m3u8|webm)$/i.test(row.extension||"")?row.extension.toLowerCase():"",duration,position,updatedAt:row.updatedAt});
 }
 return out;
}
export function recordProgress(history,item,{position=0,duration=0,now=Date.now(),finished=false}={}){
 const rows=cleanHistory(history),key=item.kind+":"+item.id,rest=rows.filter(r=>r.kind+":"+r.id!==key);
 if(item.kind!=="live"&&(finished||(duration>0&&position>=duration-10)))return rest;
 if(item.kind!=="live"&&(!Number.isFinite(duration)||duration<=0||!Number.isFinite(position)||position<5))return rows;
 return cleanHistory([{...item,position,duration,updatedAt:now},...rest]).slice(0,100);
}
export function cleanFavorites(value){
 if(!Array.isArray(value))return [];
 const seen=new Set(),out=[];
 for(const row of value.slice(0,500)){
  if(row?.kind!=="live"||!idPattern.test(String(row.id))||seen.has(String(row.id)))continue;
  seen.add(String(row.id));out.push({kind:"live",id:String(row.id),title:String(row.title||"").slice(0,200)});
 }
 return out;
}
export function toggleFavorite(rows,item){
 const list=cleanFavorites(rows);
 if(item?.kind!=="live"||!idPattern.test(String(item.id)))return list;
 return list.some(x=>x.id===String(item.id))?list.filter(x=>x.id!==String(item.id)):cleanFavorites([item,...list]);
}
export function createLocalProfile(profile,storage){
 const ns=profileNamespace(profile);
 function read(key,fallback){if(!ns)return fallback;try{return JSON.parse(storage.getItem(ns+key))??fallback;}catch{return fallback;}}
 function write(key,value){if(!ns)return false;try{storage.setItem(ns+key,JSON.stringify(value));return true;}catch{return false;}}
 return {preferences:()=>cleanPreferences(read("preferences",{})),savePreferences:v=>write("preferences",cleanPreferences(v)),history:()=>cleanHistory(read("history",[])),saveHistory:v=>write("history",cleanHistory(v)),clearHistory:()=>write("history",[]),favorites:()=>cleanFavorites(read("favorites",[])),saveFavorites:v=>write("favorites",cleanFavorites(v))};
}
