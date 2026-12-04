import test from 'node:test';
import assert from 'node:assert/strict';
import {createCatalogFlights} from '../catalog-flights.mjs';
test('same account/page coalesces and different accounts do not',async()=>{
 const f=createCatalogFlights();let calls=0,done;
 const loader=()=>{calls++;return new Promise(r=>done=r)};
 const a=f.run('account-a/page',loader),b=f.run('account-a/page',loader);
 const c=f.run('account-b/page',()=>({status:200,other:true}));
 await Promise.resolve();assert.equal(calls,1);done({status:200,items:[1]});
 assert.deepEqual(await a,await b);assert.equal((await c).other,true);assert.equal(f.snapshot().joined,1);
});
test('one cancelled waiter cannot abort another; last cancellation releases slot',async()=>{
 const f=createCatalogFlights({maxFlights:1});const a=new AbortController(),b=new AbortController();let source,done;
 const loader=s=>{source=s;return new Promise(r=>done=r)};
 const first=f.run('a',loader,a.signal),second=f.run('a',loader,b.signal);
 await Promise.resolve();a.abort();assert.equal((await first).status,499);assert.equal(source.aborted,false);
 assert.equal((await f.run('b',loader)).status,429);b.abort();assert.equal((await second).status,499);assert.equal(source.aborted,true);done({status:200});
 assert.equal((await f.run('b',()=>({status:200}))).status,200);
});
test('bounded waiters and deadline release resources even if loader hangs',async()=>{
 const f=createCatalogFlights({maxWaiters:1,timeoutMs:10});let source;
 const a=f.run('a',s=>{source=s;return new Promise(()=>{})});
 assert.equal((await f.run('a',()=>{})).status,429);assert.equal((await a).status,504);assert.equal(source.aborted,true);assert.equal(f.snapshot().active,0);
});

test('full scans have bounded admission and do not monopolize browsing',async()=>{
 const f=createCatalogFlights({maxFlights:4,maxFullScans:2});
 const a=new AbortController(),b=new AbortController();
 const wait=()=>new Promise(()=>{});
 const x=f.run('a',wait,a.signal,{fullScan:true}),y=f.run('b',wait,b.signal,{fullScan:true});
 assert.equal((await f.run('c',wait,null,{fullScan:true})).status,429);
 assert.equal((await f.run('browse',()=>({status:200}))).status,200);
 assert.equal(f.snapshot().fullScans,2);
 a.abort();b.abort();assert.equal((await x).status,499);assert.equal((await y).status,499);
 assert.equal(f.snapshot().fullScans,0);
});
test('full scan deadline is separate from ordinary browse deadline',async()=>{
 const f=createCatalogFlights({timeoutMs:10,fullScanTimeoutMs:200});
 let finish;
 const full=f.run('full',()=>new Promise(r=>finish=r),null,{fullScan:true});
 const short=f.run('short',()=>new Promise(()=>{}));
 assert.equal((await short).status,504);assert.equal(f.snapshot().fullScans,1);
 finish({status:200});assert.equal((await full).status,200);assert.equal(f.snapshot().active,0);
});
