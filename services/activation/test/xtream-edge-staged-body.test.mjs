// Exact snapshot of the staged Edge response wrapper; no production traffic.
import {test} from 'node:test';
import assert from 'node:assert/strict';
// Stream one already-authorized response; never reconnect or replay bytes.
// Report only bounded numeric data and fixed reasons, not raw fetch errors.
function safeEdgeErrorKind(error){
 const code=error?.code||error?.cause?.code;
 if(['ECONNRESET','ETIMEDOUT','EPIPE','UND_ERR_SOCKET','UND_ERR_BODY_TIMEOUT','ERR_STREAM_PREMATURE_CLOSE'].includes(code))return code;
 if(error?.name==='AbortError')return 'abort_error';
 if(error?.name==='TimeoutError')return 'timeout_error';
 return 'other';
}
function observeEdgeBody(body,{signal,onFinish=()=>{},now=Date.now}={}){
 if(!body)return null;
 const reader=body.getReader();
 const started=now();
 let received=0,finished=false,reading=false,chunks=0,lastChunkAt=started;
 let output,abortListener;
 function done(reason,errorKind){
  if(finished)return false;
  finished=true;
  if(abortListener)signal?.removeEventListener('abort',abortListener);
  const ended=now();
  try{onFinish({reason,bytes:received,elapsedMs:Math.max(0,ended-started),chunks,lastChunkGapMs:Math.max(0,ended-lastChunkAt),...(errorKind?{errorKind}:{})})}catch{}
  return true;
 }
 function release(){try{reader.releaseLock()}catch{}}
 async function cancelReader(){try{await reader.cancel()}catch{}finally{release()}}
 return new ReadableStream({
  start(controller){
   output=controller;
   abortListener=()=>{
    if(!done('client_cancelled'))return;
    try{output.error(new Error('edge_client_cancelled'))}catch{}
    void cancelReader();
   };
   if(signal?.aborted)abortListener();
   else signal?.addEventListener('abort',abortListener,{once:true});
  },
  async pull(controller){
   if(finished||reading)return;
   reading=true;
   try{
    const part=await reader.read();
    if(finished)return;
    if(part.done){done(signal?.aborted?'client_cancelled':'eof');release();controller.close();return}
    received+=part.value.byteLength;chunks++;lastChunkAt=now();
    controller.enqueue(part.value);
   }catch(error){
    if(finished)return;
    const cancelled=signal?.aborted===true;
    done(cancelled?'client_cancelled':'upstream_body_error',cancelled?undefined:safeEdgeErrorKind(error));
    release();
    controller.error(new Error(cancelled?'edge_client_cancelled':'edge_upstream_body_error'));
   }finally{reading=false}
  },
  async cancel(){
   if(done('client_cancelled'))await cancelReader();
  }
 },{highWaterMark:0});
}


const bytes=(...values)=>new Uint8Array(values);
test('Edge forwards unchanged bytes and releases reader after EOF',async()=>{
 const events=[];const source=new ReadableStream({start(c){c.enqueue(bytes(71,1));c.enqueue(bytes(2,3));c.close()}});
 const out=observeEdgeBody(source,{onFinish:e=>events.push(e)});
 assert.deepEqual(new Uint8Array(await new Response(out).arrayBuffer()),bytes(71,1,2,3));
 assert.equal(source.locked,false);assert.equal(events.length,1);assert.equal(events[0].reason,'eof');assert.equal(events[0].bytes,4);
});
test('Edge abort while awaiting bytes cancels exactly once and unlocks',async()=>{
 let cancels=0;const events=[];const ac=new AbortController();const source=new ReadableStream({cancel(){cancels++}});
 const reader=observeEdgeBody(source,{signal:ac.signal,onFinish:e=>events.push(e)}).getReader();
 const read=reader.read();ac.abort();await assert.rejects(read,/edge_client_cancelled/);
 await new Promise(r=>setTimeout(r,0));assert.equal(cancels,1);assert.equal(source.locked,false);assert.equal(events.length,1);assert.equal(events[0].reason,'client_cancelled');
});
test('Edge cancellation of one viewer leaves another viewer unchanged',async()=>{
 let cancels=0;const a=new ReadableStream({cancel(){cancels++}});const b=new ReadableStream({start(c){c.enqueue(bytes(71,2));c.close()}});
 const events=[];const first=observeEdgeBody(a,{onFinish:e=>events.push(e)});const second=observeEdgeBody(b,{onFinish:e=>events.push(e)});
 await first.cancel();assert.equal(cancels,1);assert.equal(a.locked,false);assert.deepEqual(new Uint8Array(await new Response(second).arrayBuffer()),bytes(71,2));assert.deepEqual(events.map(e=>e.reason),['client_cancelled','eof']);
});
test('Edge upstream failure stays an error and removes private error text',async()=>{
 const events=[];const source=new ReadableStream({start(c){c.error(Object.assign(Error('fixture private URL'),{code:'ECONNRESET'}))}});
 const reader=observeEdgeBody(source,{onFinish:e=>events.push(e)}).getReader();await assert.rejects(reader.read(),/^Error: edge_upstream_body_error$/);
 assert.equal(source.locked,false);assert.equal(events.length,1);assert.equal(events[0].errorKind,'ECONNRESET');assert.equal(events[0].reason,'upstream_body_error');assert.ok(!JSON.stringify(events).includes('fixture private URL'));
});
test('Edge already-aborted request opens no reader pulls and releases the lock',async()=>{
 const ac=new AbortController();ac.abort();let cancelled=0;const events=[];const source=new ReadableStream({cancel(){cancelled++}});
 const output=observeEdgeBody(source,{signal:ac.signal,onFinish:e=>events.push(e)});await assert.rejects(new Response(output).arrayBuffer(),/edge_client_cancelled/);await new Promise(r=>setTimeout(r,0));assert.equal(source.locked,false);assert.equal(cancelled,1);assert.equal(events.length,1);
});
