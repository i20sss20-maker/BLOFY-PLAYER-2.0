import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import {readPage,normalizeSearch,pageQuery,catalogQuery,createCatalogAdapter} from "../catalog-adapter.mjs";
import {sessionCodec} from "../activation-adapter.mjs";
import {createServer} from "../server.mjs";
const bytes=text=>new TextEncoder().encode(text);
function reader(parts){return new ReadableStream({start(c){for(const part of parts)c.enqueue(bytes(part));c.close();}}).getReader();}
test("streaming catalog search matches Arabic variants and words anywhere in name",async()=>{
 const page=pageQuery(new URL("https://fixture.test/api/page?kind=movie&query="+encodeURIComponent("الأكشن")+"&limit=1"));
 const result=await readPage(reader(['[{"name":"فيلم ا','لأكشن","stream_id":1},{"name":"فيلم آخر"},{"name":"الأكشن 2","stream_id":2}]']),page);
 assert.equal(result.items[0].stream_id,1);assert.equal(result.hasMore,true);assert.equal(result.nextOffset,1);
 assert.equal(normalizeSearch("إِختِبار"),"اختبار");
 assert.throws(()=>pageQuery(new URL("https://fixture.test/api/page?kind=live&limit=0")));
 assert.throws(()=>catalogQuery(new URL("https://fixture.test/api/catalog?action=admin")));
});
test("truncated catalogs do not produce authoritative empty or complete pages",async()=>{
 await assert.rejects(readPage(reader(['[{"name":"one"}']),{offset:0,limit:5,match:()=>true}),/catalog_truncated/);
 await assert.rejects(readPage(reader(['[{"name":"one"}]']),{offset:0,limit:5,match:()=>true,maxBytes:4}),/catalog_byte_limit/);
 const result=await readPage(reader(['[{"name":"one"},{"name":"two"}]']),{offset:1,limit:5,match:()=>true});assert.equal(result.items[0].name,"two");assert.equal(result.hasMore,false);
});
const listen=s=>new Promise(resolve=>s.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+s.address().port)));
const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections?.();});
test("native direct catalog and VOD work with private authenticated gateway only",async()=>{
 const key="a".repeat(64),token="v1.12345678-1234-4123-8123-123456789abc."+"c".repeat(43),cookie="bv_session="+sessionCodec(key).seal(token);
 let requests=0;
 const upstream=http.createServer((req,res)=>{
  requests++;assert.equal(req.headers.authorization,"Bearer "+token);assert.equal(req.headers.cookie,undefined);
  if(req.url.startsWith("/player_api.php")){res.setHeader("Content-Type","application/json");res.end(JSON.stringify([{name:"Fixture movie",stream_id:123,container_extension:"mp4"}]));}
  else if(req.url==="/api/v1/stream/media/movie/123.mp4"){
   assert.equal(req.headers.range,"bytes=2-4");res.writeHead(206,{"Content-Type":"video/mp4","Content-Range":"bytes 2-4/10","Content-Length":3,"Set-Cookie":"upstream_private=not-forwarded"});res.end("abc");
  }else if(req.url==="/api/v1/stream/media/series/456.mp4"){res.writeHead(200,{"Content-Type":"video/mp4"});res.end("0123456789");}
  else{res.statusCode=404;res.end();}
 });
 const origin=await listen(upstream),server=createServer({activationOrigin:origin,sessionKey:key}),base=await listen(server);
 try{
  assert.equal((await fetch(base+"/api/page?kind=movie")).status,401);assert.equal(requests,0);
  const page=await fetch(base+"/api/page?kind=movie&query=movie",{headers:{cookie}});assert.equal(page.status,200);assert.equal((await page.json()).items[0].stream_id,123);
  const media=await fetch(base+"/api/media/movie/123.mp4",{headers:{cookie,Range:"bytes=2-4"}});
  assert.equal(media.status,206);assert.equal(media.headers.get("set-cookie"),null);assert.equal(media.headers.get("content-range"),"bytes 2-4/10");assert.equal(await media.text(),"abc");
  assert.equal((await fetch(base+"/api/media/series/456.mp4",{headers:{cookie,Range:"bytes=2-4"}})).status,416);
  assert.equal((await fetch(base+"/api/catalog?action=admin",{headers:{cookie}})).status,400);
 }finally{await close(server);await close(upstream);}
});

test("opt-in native paging sends bounded search parameters and rejects disabled or malformed gateway replies",async()=>{
 let seen,body={ok:true,kind:"movie",items:[{stream_id:123,name:"Film"}],hasMore:false,nextOffset:6};
 const handle=createCatalogAdapter({origin:"http://127.0.0.1:9000",tokenFromCookie:()=>"fixture-token",nativePages:true,fetcher:async(url,options)=>{seen={url,options};return Response.json(body);}});
 const args={url:new URL("https://fixture.test/api/page?kind=movie&category_id=7&offset=5&limit=10&query=Film"),headers:{cookie:"fixture"},signal:new AbortController().signal};
 const result=await handle(args);assert.equal(result.status,200);assert.equal(result.body.items[0].stream_id,123);
 assert.equal(seen.url.searchParams.get("action"),"get_blofy_web_page");assert.equal(seen.url.searchParams.get("query"),"film");assert.equal(seen.url.searchParams.get("category_id"),"7");assert.equal(seen.options.headers.Authorization,"Bearer fixture-token");
 body=[];assert.equal((await handle(args)).status,502);
 body={user_info:{auth:0}};assert.equal((await handle(args)).status,401);
 body={ok:true,kind:"movie",items:[],hasMore:true,nextOffset:5};assert.equal((await handle(args)).status,502);
});
