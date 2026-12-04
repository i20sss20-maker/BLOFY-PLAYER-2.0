import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
const source=await readFile(new URL('./app.js',import.meta.url),'utf8');
const snippet=source.slice(source.indexOf('function searchNow(q,token)'),source.indexOf('function aiScreen()'));
function fixture(){
 const S={route:'search',searchToken:1,searchKind:'all',searchRequests:[],loaded:{'movie:all':{items:[{id:88}]}}};
 const calls=[],output={innerHTML:''},status={textContent:''};
 const context=vm.createContext({S,keyOf:(k,c)=>k+':'+c,posterCard:item=>'<b>'+item.id+'</b>',
 document:{getElementById:id=>id==='search-result'?output:status},
 pageRequest:(kind,cat,offset,limit,cb,q)=>{const request={kind,cb,q,aborted:false,abort(){this.aborted=true}};calls.push(request);return request}});
 vm.runInContext(snippet,context);
 return {S,calls,output,status,search:q=>context.searchNow(q,S.searchToken)};
}
test('new search replaces retained results and ignores old callbacks',()=>{
 const f=fixture();f.search('old');f.calls[1].cb(200,{items:[{id:1}]});
 assert.equal(f.S.loaded['movie:search'].items[0].id,1);
 f.S.searchToken++;f.search('new');
 assert.equal(f.S.loaded['movie:search'],undefined);
 assert.ok(f.calls.slice(0,3).every(x=>x.aborted));
 f.calls[0].cb(200,{items:[{id:999}]});
 assert.equal(f.S.loaded['live:search'],undefined);
 f.calls[4].cb(200,{items:Array.from({length:40},(_,id)=>({id}))});
 assert.equal(f.S.loaded['movie:search'].items.length,40);
 assert.equal(f.S.loaded['movie:all'].items[0].id,88);
});
test('failed search does not claim that catalog contains no matching items',()=>{
 const f=fixture();f.search('query');
 f.calls[0].cb(503,null);f.calls[1].cb(200,{items:[]});f.calls[2].cb(200,{items:[]});
 assert.match(f.output.innerHTML,/تعذر البحث/);
 assert.doesNotMatch(f.output.innerHTML,/لم يتم العثور/);
});
test('successful empty search completes with no results rather than loading forever',()=>{
 const f=fixture();f.search('query');
 for(const c of f.calls)c.cb(200,{items:[]});
 assert.match(f.output.innerHTML,/لم يتم العثور/);
 assert.equal(f.status.textContent,'لا توجد نتائج');
});

test('exact title ranks above incidental partial matches',()=>{const f=fixture();f.search('The Matrix');f.calls[1].cb(200,{items:[{id:1,name:'The Matrix Reloaded'},{id:2,name:'The Matrix'},{id:3,name:'Making the Matrix'}]});assert.equal(f.S.loaded['movie:search'].items[0].id,2)});
test('stale debounced search cannot abort current requests',()=>{const f=fixture();f.search('current');f.S.searchToken++;f.search('new');assert.equal(f.calls.length,4);});

test('AI verifies only exact titles with bounded parallel work, deduplicates and distinguishes source errors',()=>{
 const S={aiToken:1,accountEpoch:1,loaded:{}},calls=[],timers=new Map();let tick=0,result;
 const ctx=vm.createContext({S,keyOf:(k,c)=>k+':'+c,itemId:x=>String(x.id),title:x=>x.name,
  setTimeout:fn=>{timers.set(++tick,fn);return tick},clearTimeout:id=>timers.delete(id),
  pageRequest:(kind,cat,offset,limit,cb,q)=>{const req={kind,q,cb,abort(){}};calls.push(req);return req}});
 vm.runInContext(snippet,ctx);
 ctx.verifyAiTitles(['Fixture','Fixture','Unknown'],1,(matches,failed)=>result={matches,failed});
 assert.equal(calls.length,2);
 calls[0].cb(200,{items:[{id:123,name:'Fixture 2024'}]});
 calls[1].cb(200,{items:[]});
 assert.equal(calls.length,4);
 calls[2].cb(503,null);
 calls[3].cb(200,{items:[{id:456,name:'Unknown extra'}]});
 assert.equal(result.matches.length,1);
 assert.equal(result.matches[0].id,'123');
 assert.equal(result.failed,true);
 assert.equal(timers.size,0);
});

test('search retains distinct live channel identities even when display names are identical',()=>{
 const f=fixture();f.search('News');
 f.calls[0].cb(200,{items:[
  {id:9,stream_id:101,name:'News'},
  {id:9,stream_id:102,name:'News'},
  {id:10,stream_id:101,name:'News'}
 ]});
 assert.deepEqual(Array.from(f.S.loaded['live:search'].items,x=>x.stream_id),[101,102]);
});
test('series deduplication uses series identity, not an unrelated stream field',()=>{
 const f=fixture();f.search('Series');
 f.calls[0].cb(200,{items:[]});
 f.calls[2].cb(200,{items:[
  {id:1,stream_id:9,series_id:201,name:'Series'},
  {id:1,stream_id:9,series_id:202,name:'Series'},
  {id:2,stream_id:10,series_id:201,name:'Series'}
 ]});
 assert.deepEqual(Array.from(f.S.loaded['series:search'].items,x=>x.series_id),[201,202]);
});

test('search retry reloads only the failed section and preserves successful results',()=>{
 const f=fixture(),retries=[];
 f.output.querySelectorAll=selector=>{
  if(selector!=='[data-search-retry]')return [];
  retries.splice(0,retries.length,...Array.from(f.output.innerHTML.matchAll(/data-search-retry="([^"]+)"/g),m=>({getAttribute:()=>m[1]})));
  return retries;
 };
 f.search('Matrix');f.calls[0].cb(503,null);f.calls[1].cb(200,{items:[{id:1,name:'Matrix'}]});f.calls[2].cb(200,{items:[]});
 assert.match(f.output.innerHTML,/<b>1<\/b>/);
 assert.equal(retries.length,1);retries[0].onclick();
 assert.equal(f.calls.length,4);assert.equal(f.calls[3].kind,'live');
 f.calls[3].cb(200,{items:[{id:2,name:'Matrix'}]});
 assert.match(f.output.innerHTML,/<b>1<\/b>/);assert.match(f.output.innerHTML,/<b>2<\/b>/);
 assert.doesNotMatch(f.output.innerHTML,/data-search-retry/);
});
test('catalog generation invalidates a late search response',()=>{
 const f=fixture();f.search('Matrix');f.S.catalogGeneration=1;
 f.calls[1].cb(200,{items:[{id:99}]});
 assert.equal(f.S.loaded['movie:search'],undefined);
});
test('punctuation-only search does not browse the entire catalog',()=>{
 const f=fixture();f.search('!!');
 assert.equal(f.calls.length,0);assert.equal(f.status.textContent,'لا توجد نتائج');
});

test('recent successful search pages can be reused only within the same account and revision',()=>{
 const f=fixture();f.S.userVerified=true;f.S.profileKey='a'.repeat(24);f.S.accountEpoch=1;f.S.searchKind='movie';
 f.search('Matrix');f.calls[0].cb(200,{items:[{id:1,name:'Matrix'}],hasMore:false,nextOffset:1});
 f.S.searchToken++;f.search('matrix');assert.equal(f.calls.length,1);assert.match(f.output.innerHTML,/<b>1<\/b>/);
 f.S.catalogGeneration=1;f.S.searchToken++;f.search('Matrix');
 assert.equal(f.calls.length,2);assert.doesNotMatch(f.output.innerHTML,/<b>1<\/b>/);
 f.calls[1].cb(200,{items:[{id:2,name:'Matrix'}]});
 f.S.accountEpoch++;f.S.profileKey='b'.repeat(24);f.S.searchToken++;f.search('Matrix');
 assert.equal(f.calls.length,3);assert.doesNotMatch(f.output.innerHTML,/<b>2<\/b>/);
});
test('empty or failed searches never become cached authoritative results',()=>{
 const f=fixture();f.S.userVerified=true;f.S.profileKey='a'.repeat(24);f.S.accountEpoch=1;f.S.searchKind='movie';
 f.search('Matrix');f.calls[0].cb(200,{items:[]});
 f.S.searchToken++;f.search('Matrix');assert.equal(f.calls.length,2);
 f.calls[1].cb(503,null);f.S.searchToken++;f.search('Matrix');assert.equal(f.calls.length,3);
});

test('all sections share two search slots and duplicate completions cannot open extra slots',()=>{
 const f=fixture();f.search('Matrix');assert.equal(f.calls.length,2);
 f.calls[0].cb(200,{items:[{id:1,name:'Matrix'}]});
 assert.equal(f.calls.length,3);assert.equal(f.calls[2].kind,'series');
 f.calls[0].cb(200,{items:[{id:2,name:'Matrix'}]});
 assert.equal(f.calls.length,3);assert.equal(f.S.loaded['live:search'].items.length,1);
 f.calls[1].cb(200,{items:[]});f.calls[2].cb(200,{items:[]});
 assert.equal(f.status.textContent,'تم العثور على 1 نتيجة');
});
test('stale queued section never starts after a new query',()=>{
 const f=fixture();f.search('old');f.S.searchToken++;f.search('new');
 assert.equal(f.calls.length,4);
 f.calls[0].cb(200,{items:[]});assert.equal(f.calls.length,4);
 f.calls[2].cb(200,{items:[]});assert.equal(f.calls.length,5);assert.equal(f.calls[4].q,'new');
});
