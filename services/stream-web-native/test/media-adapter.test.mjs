import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import {workerRoute,safeManifest,verifiedDownloadHeaders,downloadResumeRequest,verifiedResumeHeaders} from "../media-adapter.mjs";
import {sessionCodec} from "../activation-adapter.mjs";
import {createServer} from "../server.mjs";
const sid="a".repeat(32),live="/api/hls/live/123/ts/0/sid-"+sid+"/",vod="/api/vodfull/movie/123/mp4/0/5400/",url=p=>new URL(p,"https://fixture.test");
test("worker paths are bounded and stop is POST only",()=>{
 assert.equal(workerRoute(url(live+"index.m3u8"),"GET").path,live.slice(4)+"index.m3u8");
 assert.throws(()=>workerRoute(url(live+"stop"),"GET"));assert.throws(()=>workerRoute(url(live+"index.m3u8?host=evil"),"GET"));
 assert.equal(workerRoute(url(vod+"index.m3u8?sid="+sid+"&at=20"),"GET").path,vod.slice(4)+"index.m3u8?sid="+sid+"&at=20");
 assert.throws(()=>workerRoute(url(vod+"index.m3u8?sid="+sid+"&at=5400"),"GET"));
 assert.throws(()=>workerRoute(url(vod+"seg-000001.ts"),"GET"));
});
test("manifest only includes relative segments belonging to the exact session",()=>{
 const r=workerRoute(url(live+"index.m3u8"),"GET"),v=workerRoute(url(vod+"index.m3u8?sid="+sid),"GET");
 const plain="#EXTM3U\n#EXTINF:2,\nseg-000001.ts\n";
 assert.equal(safeManifest(plain,r),plain);assert.match(safeManifest(plain,v),new RegExp("seg-000001.ts\\?sid="+sid));
 for(const bad of ["https://external.example/seg-000001.ts","../seg-000001.ts","#EXT-X-KEY:METHOD=AES-128,URI=\"key\"","seg-000001.ts?sid="+"b".repeat(32)])assert.throws(()=>safeManifest("#EXTM3U\n"+bad,v));
});
test("download validates exact length and rejects partial, compressed and HTML responses",()=>{
 const h={"content-length":"3","content-type":"video/mp4"};
 assert.equal(verifiedDownloadHeaders(200,h),3);
 assert.equal(verifiedDownloadHeaders(200,{...h,"content-length":String(16*1024**3)}),16*1024**3);
 assert.equal(verifiedDownloadHeaders(200,{...h,"content-length":String(32*1024**3+1)}),null);
 assert.equal(verifiedDownloadHeaders(206,h),null);
 assert.equal(verifiedDownloadHeaders(206,{...h,"content-range":"bytes 0-2/3"},{allowFullRange:true}),3);
 assert.equal(verifiedDownloadHeaders(206,{...h,"content-range":"bytes 1-3/4"},{allowFullRange:true}),null);
 assert.equal(verifiedDownloadHeaders(206,{...h,"content-range":"bytes 0-2/4"},{allowFullRange:true}),null);assert.equal(verifiedDownloadHeaders(200,{...h,"content-type":"text/html"}),null);
 assert.equal(verifiedDownloadHeaders(200,{...h,"content-encoding":"gzip"}),null);
});
const listen=s=>new Promise(resolve=>s.listen(0,"127.0.0.1",()=>resolve("http://127.0.0.1:"+s.address().port)));
const close=s=>new Promise(resolve=>{s.close(resolve);s.closeAllConnections?.();});
test("independent private media and download routing do not require legacy web API",async()=>{
 const key="a".repeat(64),secret="d".repeat(64),token="v1.12345678-1234-4123-8123-123456789abc."+"c".repeat(43),cookie="bv_session="+sessionCodec(key).seal(token);
 const upstream=http.createServer((req,res)=>{
  assert.equal(req.headers.authorization,"Bearer "+token);assert.equal(req.headers.cookie,undefined);
  if(req.url==="/api/v1/stream/app/session"){res.setHeader("Content-Type","application/json");res.end(JSON.stringify({active:true,expiresAt:Date.now()+60000}));}
  else if(req.url==="/api/v1/stream/media/movie/123.mp4"){assert.equal(req.headers.range,undefined);res.writeHead(200,{"Content-Type":"video/mp4","Content-Length":3});res.end("abc");}
  else if(req.url==="/api/v1/stream/media/series/456.mp4"){
   if(req.headers.range==="bytes=0-"){res.writeHead(206,{"Content-Type":"video/mp4","Content-Range":"bytes 0-2/3","Content-Length":3});res.end("xyz");}
   else {res.writeHead(200,{"Content-Type":"video/mp4"});res.write("x");res.end("yz");}
  }else if(req.url==="/api/v1/stream/media/movie/790.mp4"){
   if(req.headers.range==="bytes=2-"&&req.headers["if-range"]==='"same"'){res.writeHead(206,{"Content-Type":"video/mp4","Content-Range":"bytes 2-4/5","Content-Length":3,ETag:'"same"'});res.end("cde");}
   else{res.writeHead(200,{"Content-Type":"video/mp4","Content-Length":5,ETag:'"same"'});res.end("abcde");}
  }else if(req.url==="/api/v1/stream/media/movie/789.mp4"){res.writeHead(200,{"Content-Type":"video/mp4"});res.write("x");res.end("yz");}
  else{res.statusCode=404;res.end();}
 });
 const worker=http.createServer((req,res)=>{
  assert.equal(req.headers.authorization,"Bearer "+token);assert.equal(req.headers["x-compat-secret"],secret);assert.equal(req.headers.cookie,undefined);
  if(req.url.endsWith("index.m3u8")){res.end("#EXTM3U\n#EXTINF:2,\nseg-000001.ts\n");}
  else if(req.url.endsWith("seg-000001.ts")){res.setHeader("Content-Type","video/mp2t");res.end("fixture");}
  else if(req.url.endsWith("stop")&&req.method==="POST"){if(req.url.includes("/124/")){res.writeHead(204);res.end();}else res.end('{"ok":true}');}else{res.statusCode=404;res.end();}
 });
 const origin=await listen(upstream),mediaOrigin=await listen(worker),server=createServer({activationOrigin:origin,sessionKey:key,mediaOrigin,mediaSecret:secret,downloadsEnabled:true}),base=await listen(server);
 try{
  assert.equal((await fetch(base+live+"index.m3u8")).status,401);
  const m=await fetch(base+live+"index.m3u8",{headers:{cookie}});assert.equal(m.status,200);assert.match(await m.text(),/seg-000001.ts/);
  const seg=await fetch(base+live+"seg-000001.ts",{headers:{cookie}});assert.equal(seg.status,200);assert.equal(await seg.text(),"fixture");
  assert.equal((await fetch(base+live+"stop",{method:"POST",headers:{cookie}})).status,200);
  const stopped=await fetch(base+live.replace("/123/","/124/")+"stop",{method:"POST",headers:{cookie}});assert.equal(stopped.status,200);assert.deepEqual(await stopped.json(),{ok:true});
  const dl=await fetch(base+"/api/download/movie/123.mp4",{headers:{cookie,Range:"bytes=1-2"}});assert.equal(dl.status,200);assert.match(dl.headers.get("content-disposition"),/attachment/);assert.equal(await dl.text(),"abc");
  const ranged=await fetch(base+"/api/download/series/456.mp4",{headers:{cookie}});assert.equal(ranged.status,200);assert.equal(ranged.headers.get("content-length"),"3");assert.equal(await ranged.text(),"xyz");
  const unknown=await fetch(base+"/api/download/movie/789.mp4",{headers:{cookie}});assert.equal(unknown.status,502);assert.equal((await unknown.json()).error,"download_missing_length");
  const first=await fetch(base+"/api/download/movie/790.mp4",{headers:{cookie}});assert.equal(first.headers.get("etag"),'"same"');assert.equal(await first.text(),"abcde");
  const resumed=await fetch(base+"/api/download/movie/790.mp4",{headers:{cookie,Range:"bytes=2-","If-Range":'"same"',"X-Blofy-Download-Size":"5"}});assert.equal(resumed.status,206);assert.equal(resumed.headers.get("content-range"),"bytes 2-4/5");assert.equal(await resumed.text(),"cde");
  const changed=await fetch(base+"/api/download/movie/790.mp4",{headers:{cookie,Range:"bytes=2-","If-Range":'"changed"',"X-Blofy-Download-Size":"5"}});assert.equal(changed.status,409);
  const unauthorized=await fetch(base+"/api/download/movie/790.mp4",{headers:{Range:"bytes=2-","If-Range":'"same"',"X-Blofy-Download-Size":"5"}});assert.equal(unauthorized.status,401);
 }finally{await close(server);await close(upstream);await close(worker);}
});

test("download continuation requires strong matching validator, exact remaining length and original total",()=>{
 const resume=downloadResumeRequest({range:"bytes=2-","if-range":'"same"',"x-blofy-download-size":"5"});
 assert.deepEqual(resume,{start:2,total:5,tag:'"same"'});
 assert.equal(downloadResumeRequest({range:"bytes=2-"}),null);
 assert.throws(()=>downloadResumeRequest({range:"bytes=2-","if-range":'W/"same"',"x-blofy-download-size":"5"}));
 const h={"content-type":"video/mp4","content-length":"3","content-range":"bytes 2-4/5",etag:'"same"'};
 assert.equal(verifiedResumeHeaders(206,h,resume),3);
 for(const invalid of [{...h,etag:'"other"'},{...h,"content-range":"bytes 0-2/5"},{...h,"content-range":"bytes 2-4/6"},{...h,"content-length":"2"},{...h,"content-encoding":"gzip"}])assert.equal(verifiedResumeHeaders(206,invalid,resume),null);
 assert.equal(verifiedResumeHeaders(200,h,resume),null);
});
