// Offline read-only diagnostic. No URLs, accounts, routing, or production writes.
import {statSync} from 'node:fs';
import {resolve} from 'node:path';
import {spawnSync} from 'node:child_process';
import {pathToFileURL} from 'node:url';
export function analyzeVideoPackets(packets,streams){
 const wrap=2**33/90000;
 const number=x=>x!=null&&x!=="N/A"&&Number.isFinite(Number(x))?Number(x):null;
 return streams.filter(s=>s.codec_type==="video").map(s=>{
  const p=packets.filter(x=>Number(x.stream_index)===Number(s.index));
  const hashes=p.map(x=>typeof x.data_hash==="string"&&/^SHA256:[a-f0-9]{64}$/i.test(x.data_hash)?x.data_hash.toLowerCase():null);
  const dts=p.map(x=>number(x.dts_time)),pts=p.map(x=>number(x.pts_time));
  let previous=null,backward=0;const jumps=[];
  for(let i=0;i<dts.length;i++){const t=dts[i];if(t===null)continue;if(previous!==null){let delta=t-previous;if(Math.abs(delta+wrap)<60)delta+=wrap;if(delta<-.5){backward++;if(jumps.length<20)jumps.push({packet:i,backSeconds:Math.round(-delta*1000)/1000})}}previous=t}
  const seen=new Map(),examples=[];let repeats=0,coveredUntil=-1;const window=8;
  for(let i=0;i+window<=hashes.length;i++){const h=hashes.slice(i,i+window);if(h.some(x=>!x)||new Set(h).size<6)continue;const key=h.join("|");const prior=seen.get(key);if(prior!==undefined&&i-prior>=window&&i>=coveredUntil){repeats++;let n=window;while(i+n<hashes.length&&prior+n<i&&hashes[i+n]&&hashes[i+n]===hashes[prior+n])n++;coveredUntil=i+n;if(examples.length<20)examples.push({firstPacket:prior,repeatedAt:i,matchingPackets:n,dtsDeltaSeconds:dts[i]!==null&&dts[prior]!==null?Math.round((dts[i]-dts[prior])*1000)/1000:null})}if(prior===undefined)seen.set(key,i)}
  return {stream:Number(s.index),videoPackets:p.length,hashedPackets:hashes.filter(Boolean).length,ptsAvailable:pts.filter(x=>x!==null).length,dtsMissing:dts.filter(x=>x===null).length,dtsBackwardEvents:backward,dtsExamples:jumps,repeatedPayloadRuns:repeats,repeatExamples:examples};
 });
}
function selfTest(){
 const mk=(i,t)=>({stream_index:0,dts_time:String(t),pts_time:String(t),data_hash:"SHA256:"+i.toString(16).padStart(64,"0")});
 const streams=[{index:0,codec_type:"video"}];const clean=Array.from({length:24},(_,i)=>mk(i,i/10));
 const tests=[["clean",clean,0,0],["repeated payload with monotonic DTS",[...clean,...clean.slice(0,12).map((p,i)=>({...p,dts_time:String(2.4+i/10)}))],0,1],["DTS rollback",[...clean,mk(99,0)],1,0],["PTS reordering",clean.map((p,i)=>({...p,pts_time:String((i^1)/10)})),0,0],["33-bit wrap",[mk(1,2**33/90000-.1),mk(2,.1)],0,0],["missing timestamps",clean.map(p=>({...p,dts_time:"N/A"})),0,0]];
 return tests.map(([name,input,b,r])=>{const out=analyzeVideoPackets(input,streams)[0];if(out.dtsBackwardEvents!==b||out.repeatedPayloadRuns!==r)throw Error(name+" failed");return {name,passed:true}});
}
export function inspectCapture(file){
 const path=resolve(file);const stat=statSync(path);if(!stat.isFile()||stat.size===0||stat.size>128*1024*1024)throw Error('capture must be a nonempty local TS file <=128 MiB');
 const r=spawnSync('ffprobe',['-v','error','-protocol_whitelist','file','-f','mpegts','-show_streams','-show_packets','-show_data_hash','sha256','-show_entries','stream=index,codec_type:packet=stream_index,pts_time,dts_time,data_hash','-of','json',path],{encoding:'utf8',timeout:120000,maxBuffer:64*1024*1024});
 if(r.error||r.status!==0)throw Error('ffprobe failed or capture exceeded diagnostic limits');
 const data=JSON.parse(r.stdout);const videos=analyzeVideoPackets(data.packets||[],data.streams||[]);return {bytes:stat.size,videos,usable:videos.some(s=>s.hashedPackets>=8)};
}
if(process.argv[1]&&import.meta.url===pathToFileURL(resolve(process.argv[1])).href){try{const files=process.argv.slice(2);if(files.length===1&&files[0]==='--self-test'){console.log(JSON.stringify(selfTest(),null,2))}else{if(!files.length||files.length>8)throw Error('supply 1 to 8 local TS captures');console.log(JSON.stringify(files.map((file,i)=>({capture:i+1,...inspectCapture(file)})),null,2))}}catch(e){console.error(e.message);process.exitCode=1}}
