// Real MPEG-TS integration fixtures, generated locally. No external streams.
import assert from 'node:assert/strict';
import {mkdtempSync,readFileSync,writeFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {spawnSync} from 'node:child_process';
import {inspectCapture} from './live-continuity-evidence.mjs';
const dir=mkdtempSync(join(tmpdir(),'blofy-ts-evidence-'));
function ffmpeg(args){
 const r=spawnSync('ffmpeg',['-v','error','-y',...args],{encoding:'utf8',timeout:60000});
 if(r.error||r.status!==0)throw Error('synthetic ffmpeg fixture failed');
}
try{
 const clean=join(dir,'clean.ts'),shifted=join(dir,'shifted.ts'),replay=join(dir,'replay.ts'),retimed=join(dir,'retimed.ts');
 ffmpeg(['-f','lavfi','-i','testsrc2=size=320x180:rate=25','-t','8','-c:v','libx264','-preset','ultrafast','-g','25','-bf','0','-f','mpegts',clean]);
 ffmpeg(['-i',clean,'-c','copy','-output_ts_offset','8','-f','mpegts',shifted]);
 const original=readFileSync(clean);
 writeFileSync(replay,Buffer.concat([original,original]));
 writeFileSync(retimed,Buffer.concat([original,readFileSync(shifted)]));
 const cases=[
  ['clean',clean,0,0],
  ['timestamp rollback and replay',replay,1,1],
  ['retimed replay',retimed,0,1]
 ];
 for(const [name,path,backward,repeats] of cases){
  const result=inspectCapture(path);assert.equal(result.usable,true);
  const v=result.videos[0];assert.equal(v.dtsMissing,0);assert.equal(v.dtsBackwardEvents,backward);assert.equal(v.repeatedPayloadRuns,repeats);
  assert.equal(v.videoPackets,name==='clean'?200:400);
  if(repeats)assert.equal(v.repeatExamples[0].matchingPackets,200);
  console.log(JSON.stringify({name,passed:true,dtsBackwardEvents:v.dtsBackwardEvents,repeatedPayloadRuns:v.repeatedPayloadRuns,matchingPackets:v.repeatExamples[0]?.matchingPackets||0}));
 }
}finally{rmSync(dir,{recursive:true,force:true})}
