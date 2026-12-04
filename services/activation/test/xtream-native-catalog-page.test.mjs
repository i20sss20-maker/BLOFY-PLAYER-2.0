import test from 'node:test';
import assert from 'node:assert/strict';
import {parseNativeCatalogPage,nativeCatalogPage} from '../src/xtream-native-catalog-page.mjs';
import {gatewayOrderedItemsPageQuery} from '../src/xtream-gateway-query.mjs';
const source='12345678-1234-4123-8123-123456789abc';
const request=parseNativeCatalogPage(new URLSearchParams({kind:'movie',query:'الأَكشن',offset:'1',limit:'2'}));
test('native page parses and normalizes title with bounded values',()=>{
 assert.equal(request.search,'الاكشن');assert.equal(request.offset,1);
 for(const input of [{kind:'other'},{kind:'movie',limit:'0'},{kind:'movie',offset:'10001'},{kind:'live',category_id:'1/2'}])assert.throws(()=>parseNativeCatalogPage(new URLSearchParams(input)));
});
test('SQL title search is a bind value and scope remains intact',()=>{
 const payload="' OR 1=1 -- %_";
 const q=gatewayOrderedItemsPageQuery('movie',null,{sourceId:source,search:payload,pageSize:256});
 assert.ok(!q.text.includes(payload));assert.deepEqual(q.values,['movie',source,payload,256]);assert.match(q.text,/strpos\(/);assert.match(q.text,/i\.server_id=\$2/);assert.match(q.text,/s\.publish_catalog=TRUE/);
});
test('page offset excludes hidden distributor items and preserves gateway IDs',async()=>{
 const rows=[1,2,3,4,5,6].map(id=>({gateway_id:id,source_id:String(id)}));
 const result=await nativeCatalogPage({request,sourceId:source,hidden:new Set(['2','4']),query:async()=>rows,format:(_,row)=>({stream_id:row.gateway_id})});
 assert.deepEqual(result,{ok:true,kind:'movie',items:[{stream_id:3},{stream_id:5}],hasMore:true,nextOffset:3});
});
test('page follows ordered cursor and stops on disconnect or deadline',async()=>{
 const rows=Array.from({length:256},(_,i)=>({gateway_id:i+1,source_id:String(i+1),sort_source_priority:1,sort_server_id:source,sort_category_order:1,sort_item_order:i+1}));
 let calls=0;
 const result=await nativeCatalogPage({request:{...request,offset:255,limit:2},sourceId:source,query:async()=>++calls===1?rows:[{gateway_id:257,source_id:'257'}],format:(_,r)=>r.gateway_id});
 assert.deepEqual(result.items,[256,257]);assert.equal(result.hasMore,false);assert.equal(calls,2);
 await assert.rejects(nativeCatalogPage({request,sourceId:source,query:async()=>[],format:(_,r)=>r,aborted:()=>true}),/timeout/);
});
