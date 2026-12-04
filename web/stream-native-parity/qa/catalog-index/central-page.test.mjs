import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {centralPageRequest,buildCentralCatalogQuery,readCentralCatalogPage} from './central-page.mjs';
const sourceId='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa';
const args={...centralPageRequest(new URLSearchParams({kind:'movie',query:'أفلام',limit:'1'})),sourceId,filter:null,hiddenIds:new Set(['42'])};
test('source and hidden identities are bound, not exposed or controlled by the query',()=>{
 const q=buildCentralCatalogQuery(args);
 assert.equal(args.query,'افلام');assert.equal(q.values[1],sourceId);assert.deepEqual(q.values[5],['42']);assert.equal(q.values[6],2);
 assert.doesNotMatch(q.text,/username_secret|password_secret/);
 assert.throws(()=>buildCentralCatalogQuery({...args,hiddenIds:undefined}),/catalog_visibility_unknown/);
 assert.throws(()=>buildCentralCatalogQuery({...args,filter:{server_id:'bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb',source_category_id:'1'}}),/invalid_catalog_filter/);
});
test('read only central page returns bounded existing gateway IDs',async()=>{
 const log=[];const pool={connect:async()=>({query:async q=>{log.push(q);return {rows:typeof q==='object'?[{gateway_id:1},{gateway_id:2}]:[]}},release:()=>log.push('release')})};
 const page=await readCentralCatalogPage(pool,args,{format:(k,r)=>({stream_id:r.gateway_id})});
 assert.deepEqual(page,{contract:'blofy-web-catalog-page-v1',kind:'movie',items:[{stream_id:1}],hasMore:true,nextOffset:1});
 assert.equal(log[0],'BEGIN READ ONLY');assert.equal(log.at(-2),'COMMIT');assert.equal(log.at(-1),'release');
});
test('query failure rolls back and releases connection',async()=>{
 const log=[];const pool={connect:async()=>({query:async q=>{log.push(q);if(typeof q==='object')throw Error('fixture');return {rows:[]}},release:()=>log.push('release')})};
 await assert.rejects(readCentralCatalogPage(pool,args,{format:()=>{}}),/fixture/);
 assert.equal(log.at(-2),'ROLLBACK');assert.equal(log.at(-1),'release');
});
const server=readFileSync(new URL('../../server.ts',import.meta.url),'utf8');
const start=server.indexOf('  if(query&&!fresh&&Bun.env.BLOFY_WEB_CENTRAL_PAGE_QA'),end=server.indexOf("  const target=new URL(ORIGIN+'/player_api.php');",start);
assert.ok(start>=0&&end>start);
const factory=new Function('Bun','URL','fetch','readBoundedJson','ORIGIN','return async function({query="test",fresh=false,cat="",k="movie",offset=0,limit=2,rawQuery="Test",signal={},h={Authorization:"Bearer fixture"}}={}){'+server.slice(start,end)+';return {status:299}}');
const payload={contract:'blofy-web-catalog-page-v1',kind:'movie',items:[{stream_id:123}],hasMore:false,nextOffset:1};
function request({page=payload,status=200,enabled=true,overrides={}}={}){
 return factory({env:{BLOFY_WEB_CENTRAL_PAGE_QA:enabled?'1':'0'}},URL,async(url,opts)=>{
  assert.equal(url.searchParams.get('action'),'get_blofy_web_catalog_page');assert.equal(opts.headers.Authorization,'Bearer fixture');
  return {ok:status===200,status,body:{cancel:async()=>{}}};
 },async()=>({ok:true,value:page}),'https://fixture.invalid')(overrides);
}
for(const [name,input,status] of [
 ['valid page',{},200],['bad offset',{page:{...payload,nextOffset:99}},503],['legacy empty response',{page:[]},503],
 ['expired account',{page:{user_info:{auth:0}}},401],['busy',{status:429},429],['unavailable',{status:502},503],
 ['invalid hasMore',{page:{...payload,hasMore:true}},503],['default off',{enabled:false},299],['full refresh keeps original route',{overrides:{fresh:true}},299]
])test('central web transport: '+name,async()=>assert.equal((await request(input)).status,status));
