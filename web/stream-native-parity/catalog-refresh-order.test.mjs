import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
const source=await readFile(new URL('./app.js',import.meta.url),'utf8');
const snippet=source.slice(source.indexOf('function getListing(kind,cat,cb,force)'),source.indexOf('function safeImg('));
function fixture(){
 const S={accountEpoch:1,listingInflight:{},loaded:{}},calls=[],results=[];
 const ctx=vm.createContext({S,keyOf:(k,c)=>k+':'+c,touchListing:x=>x,pruneInactiveListings:()=>{},
 pageRequest:(k,c,o,l,cb)=>calls.push(cb)});
 vm.runInContext(snippet,ctx);
 return {S,calls,results,request:(name,force)=>ctx.getListing('movie','all',(status,row)=>results.push({name,status,row}),force)};
}
test('late refresh cannot overwrite a newer catalog request',()=>{
 const f=fixture();f.request('first',false);f.request('refresh',true);f.request('join',false);
 f.calls[1](200,{items:[2]});f.calls[0](200,{items:[1]});
 assert.equal(f.S.loaded['movie:all'].items[0],2);
 assert.equal(f.results.length,3);
 assert.ok(f.results.every(r=>r.row.items[0]===2));
});
test('requests from previous accounts cannot clear or populate current catalog',()=>{
 const f=fixture();f.request('old',true);
 f.S.accountEpoch++;f.S.loaded={};f.S.listingInflight={};f.request('new',true);
 f.calls[0](200,{items:[1]});assert.equal(f.results.length,0);
 assert.ok(f.S.listingInflight['movie:all']);
 f.calls[1](200,{items:[2]});assert.equal(f.results.length,1);
 assert.equal(f.S.loaded['movie:all'].items[0],2);
});
test('failed refresh preserves last successful listing and clears in-flight state',()=>{
 const f=fixture();f.S.loaded['movie:all']={items:[1]};
 f.request('refresh',true);f.request('join',false);f.calls[0](503,null);
 assert.equal(f.S.loaded['movie:all'].items[0],1);
 assert.equal(f.S.listingInflight['movie:all'],undefined);
 assert.equal(f.results.length,2);
 assert.ok(f.results.every(r=>r.status===503&&r.row===null));
});
