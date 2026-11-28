import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';

const app=await readFile(new URL('./app.js',import.meta.url),'utf8');
function extract(name,next){
 const a=app.indexOf('function '+name+'('),b=app.indexOf('function '+next+'(',a+1);
 assert.ok(a>=0&&b>a,`missing implementation: ${name}`);
 return new Function(app.slice(a,b)+';return '+name)();
}
test('HLS recovery belongs only to the active online visible viewer',()=>{
 const gate=extract('liveRecoveryGate','liveExpiredSegmentRecovery');
 assert.equal(gate(true,true,false,false,false),'resume');
 assert.equal(gate(false,true,false,false,false),'discard');
 assert.equal(gate(true,false,false,false,false),'discard');
 assert.equal(gate(true,true,true,false,false),'defer');
 assert.equal(gate(true,true,false,true,false),'defer');
 assert.equal(gate(true,true,false,false,true),'defer');
});
test('expired segment never moves playback position or restarts healthy frames',()=>{
 const recover=extract('liveExpiredSegmentRecovery','liveTransientRetryMs');
 const video={currentTime:100,paused:false,seeking:false};
 const engine={startLoad(){assert.fail('unexpected load')},stopLoad(){assert.fail('unexpected stop')}};
 assert.equal(recover({lastProgressAt:9000},engine,video,10000),'waiting');
 assert.equal(recover({lastProgressAt:1000},engine,video,10000),'restart');
 assert.equal(recover({lastProgressAt:1000,lastExpiredSegmentAt:9000},engine,video,10000),'cooling');
 assert.equal(recover({reconnecting:true},engine,video,10000),'waiting');
 video.paused=true;assert.equal(recover({},engine,video,10000),'waiting');
 video.paused=false;video.seeking=true;assert.equal(recover({},engine,video,10000),'waiting');
 assert.equal(video.currentTime,100);
});
test('acknowledged channel handoff waits offline, opens latest channel once, discards obsolete viewer',()=>{
 const queue=extract('queueLiveHlsHandoff','playHls');
 const timers=new Map(),starts=[],state={};
 let serial=0,stop,visible=false,current=true,selected='A',detaches=0,errors=0;
 const ops={
  detach(){detaches++},current:()=>current,visible:()=>visible,
  matches:x=>x.id===selected,wait(){},error(){errors++},
  timer(fn){timers.set(++serial,fn);return serial},clear(id){timers.delete(id)},
  stop(key,cb){stop=cb},start:x=>starts.push(x.id)
 };
 const tick=()=>{const [id,fn]=[...timers][0];timers.delete(id);fn()};
 assert.equal(queue(state,{id:'A'},'old',ops),true);
 stop(200);assert.equal(starts.length,0);assert.equal(errors,0);assert.equal(timers.size,1);
 selected='B';queue(state,{id:'B'},null,ops);
 assert.equal(detaches,1);assert.equal(timers.size,1);
 visible=true;tick();assert.deepEqual(starts,['B']);assert.equal(state.liveHlsHandoff,null);
 queue(state,{id:'B'},'old2',ops);visible=false;stop(200);current=false;tick();
 assert.deepEqual(starts,['B']);assert.equal(timers.size,0);
});
