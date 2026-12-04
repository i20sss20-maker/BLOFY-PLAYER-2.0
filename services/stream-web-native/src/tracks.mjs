// Only consume sanitized, authenticated API metadata. Never use upstream audio URLs.
export function commentaryTracks(data){
 const seen=new Set(),out=[];
 for(const row of (Array.isArray(data?.tracks)?data.tracks:[]).slice(0,64)){
  if(!/^anis-[a-z0-9-]{1,54}$/.test(row?.id||"")||seen.has(row.id)||typeof row.label!=="string"||!row.label.trim())continue;
  seen.add(row.id);out.push({id:row.id,label:row.label.trim().slice(0,80)});
 }
 return out;
}
export function trackOptions(video,hls,kind){
 const audio=kind==="audio";
 const native=audio?video.audioTracks:video.textTracks;
 const engine=audio?hls?.audioTracks:hls?.subtitleTracks;
 if(Array.isArray(engine)&&engine.length)return {source:"hls",items:engine.map((t,i)=>({index:i,label:String(t.name||t.lang||(audio?"مسار صوتي ":"ترجمة ")+(i+1)),selected:(audio?hls.audioTrack:hls.subtitleTrack)===i}))};
 const rows=Array.from(native||[]).map((t,index)=>({t,index})).filter(({t})=>audio||["subtitles","captions"].includes(t.kind));
 return {source:"native",items:rows.map(({t,index})=>({index,label:String(t.label||t.language||(audio?"مسار صوتي ":"ترجمة ")+(index+1)),selected:audio?!!t.enabled:t.mode==="showing"}))};
}
export function selectTrack(video,hls,kind,source,index){
 const options=trackOptions(video,hls,kind);
 if(options.source!==source||!Number.isInteger(index)||(!options.items.some(t=>t.index===index)&&!(kind==="subtitle"&&index===-1)))return false;
 if(source==="hls"){if(kind==="audio")hls.audioTrack=index;else {hls.subtitleTrack=index;hls.subtitleDisplay=index!==-1;}return true;}
 const tracks=kind==="audio"?video.audioTracks:video.textTracks;
 for(const t of options.items){if(kind==="audio")tracks[t.index].enabled=t.index===index;else tracks[t.index].mode=t.index===index?"showing":"disabled";}
 return true;
}
export function createCommentary({video,createAudio,onStatus=()=>{},isCurrent=()=>true}){
 let active=null;
 function stop(){
  const a=active;if(!a)return;active=null;clearTimeout(a.timer);a.audio.onplaying=a.audio.onerror=a.audio.onended=a.audio.onwaiting=a.audio.onstalled=null;
  a.audio.pause();a.audio.removeAttribute("src");a.audio.load();a.audio.remove();video.muted=a.originalMuted;
 }
 function start(track){
  stop();if(!commentaryTracks({tracks:[track]}).length||!isCurrent()||video.paused||video.seeking)return false;
  const audio=createAudio(),record={audio,originalMuted:video.muted,timer:null};active=record;
  const fail=()=>{if(active!==record)return;stop();onStatus("تعذر تشغيل المعلق؛ عاد الصوت الأصلي.");};
  audio.onplaying=()=>{if(active!==record)return;if(!isCurrent()||video.paused||video.seeking){stop();return;}clearTimeout(record.timer);record.timer=null;video.muted=true;onStatus("المعلق: "+track.label);};
  audio.onerror=audio.onended=fail;
  audio.onwaiting=audio.onstalled=()=>{if(active!==record||audio.readyState>=3)return;video.muted=record.originalMuted;if(!record.timer)record.timer=setTimeout(fail,8000);};
  record.timer=setTimeout(fail,24000);
  audio.src="/api/commentary/"+track.id;
  try{Promise.resolve(audio.play()).catch(fail);}catch{fail();}
  return true;
 }
 return {start,stop,get active(){return !!active;}};
}
