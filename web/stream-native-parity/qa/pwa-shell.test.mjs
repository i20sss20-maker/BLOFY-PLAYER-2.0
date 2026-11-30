import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const code=readFileSync(new URL('../sw.js',import.meta.url),'utf8');
const html=readFileSync(new URL('../index.html',import.meta.url),'utf8');
function harness(failPath=''){
 const handlers={},stored=new Map(),requested=[];
 let claimed=0,skipped=0,offline=false;
 const cache={put:async(k,r)=>stored.set(k,r),match:async k=>stored.get(k)};
 const self={location:{origin:'https://web.example'},addEventListener:(name,fn)=>handlers[name]=fn,skipWaiting:async()=>{skipped++},clients:{claim:async()=>{claimed++}}};
 const caches={open:async()=>cache,keys:async()=>[],delete:async()=>true};
 const fetch=async request=>{const key=typeof request==='string'?request:new URL(request.url).pathname+new URL(request.url).search;requested.push(key);if(offline)throw Error('offline');return new Response('asset '+key,{status:key===failPath?503:200})};
 vm.runInNewContext(code,{self,caches,fetch,Response,URL});
 const install=()=>{let promise;handlers.install({waitUntil:p=>promise=p});return promise};
 const read=async path=>{let response;handlers.fetch({request:{method:'GET',url:'https://web.example'+path},respondWith:p=>response=p});return response?await response:null};
 return {stored,requested,install,read,offline:()=>offline=true,skipped:()=>skipped};
}
test('install stages every exact HTML asset and does not activate incomplete shell',async()=>{
 const paths=[...html.matchAll(/(?:src|href)="([^"]+\?v=[^"]+)"/g)].map(m=>m[1]);
 assert.ok(paths.length>=4);
 const h=harness();await h.install();assert.equal(h.skipped(),1);
 for(const path of paths)assert.ok(h.stored.has(path),path);
 const failed=harness('/apple-touch-icon.png');await assert.rejects(failed.install());assert.equal(failed.skipped(),0);
});
test('offline shell does not substitute another version or cache private routes',async()=>{
 const h=harness();await h.install();const key=[...h.stored.keys()].find(k=>k.startsWith('/app.js?v='));
 assert.ok(key);
 await h.read('/app.js?v=future');
 assert.equal(h.stored.has('/app.js?v=future'),false);
 h.offline();
 assert.equal((await h.read(key)).status,200);
 assert.equal((await h.read('/app.js?v=future')).status,503);
 assert.equal(await h.read('/api/session'),null);
 assert.equal(await h.read('/api/media/live/7.ts'),null);
});
