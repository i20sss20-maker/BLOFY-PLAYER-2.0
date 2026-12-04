import test from "node:test";
import assert from "node:assert/strict";
import {createLocalProfile,cleanHistory,recordProgress} from "../src/local-profile.mjs";
import {downloadEntry,checkedDownloadLength,localPlaybackAllowed,createDownloads} from "../src/downloads.mjs";
const storage=()=>{const map=new Map();return {getItem:k=>map.get(k)??null,setItem:(k,v)=>map.set(k,v)};};
const item={kind:"movie",id:"123",title:"Fixture",extension:"mp4"};
test("history and preferences isolate profiles without retaining arbitrary credentials",()=>{
 const db=storage(),a=createLocalProfile("profile-alpha",db),b=createLocalProfile("profile-beta",db);
 a.savePreferences({autoResume:false,token:"secret"});assert.equal(a.preferences().autoResume,false);assert.equal(b.preferences().autoResume,true);assert.equal(a.preferences().token,undefined);
 a.saveHistory(recordProgress([], {...item,password:"secret",url:"https://example.test"},{position:12,duration:100,now:1}));
 assert.equal(a.history()[0].position,12);assert.equal(a.history()[0].url,undefined);assert.equal(a.history()[0].password,undefined);assert.deepEqual(b.history(),[]);
 assert.deepEqual(recordProgress(a.history(),item,{position:100,duration:100,finished:true}),[]);
 assert.deepEqual(cleanHistory([{kind:"movie",id:"../x",updatedAt:1}]),[]);
});
test("episode history retains parent ID without persisting artwork or credentials",()=>{
 const row=cleanHistory([{kind:"series",id:"45",seriesId:"67",title:"Episode",updatedAt:1,poster:"https://example.test/private",token:"secret"}])[0];
 assert.equal(row.seriesId,"67");assert.equal(row.id,"45");assert.equal(row.poster,undefined);assert.equal(row.token,undefined);
 assert.equal(cleanHistory([{...row,seriesId:"../secret"}])[0].seriesId,undefined);
});
test("downloads accept only VOD file identifiers and exact-size responses",()=>{
 assert.equal(downloadEntry(item).key,"movie-123.mp4");assert.throws(()=>downloadEntry({...item,kind:"live"}));assert.throws(()=>downloadEntry({...item,id:"../x"}));
 const response=(status,headers)=>({status,headers:new Headers(headers)});
 assert.equal(checkedDownloadLength(response(200,{"content-length":"3","content-type":"video/mp4"})),3);
 assert.equal(checkedDownloadLength(response(200,{"content-length":String(16*1024**3),"content-type":"video/mp4"})),16*1024**3);
 assert.throws(()=>checkedDownloadLength(response(200,{"content-length":String(32*1024**3+1),"content-type":"video/mp4"})));
 for(const headers of [{"content-type":"video/mp4"},{"content-type":"text/html","content-length":"3"},{"content-type":"video/mp4","content-length":"3","content-range":"bytes 0-2/3"},{"content-type":"video/mp4","content-length":"3","content-encoding":"gzip"}])assert.throws(()=>checkedDownloadLength(response(200,headers)));
 assert.throws(()=>checkedDownloadLength(response(206,{"content-type":"video/mp4","content-length":"3"})));
 assert.throws(()=>checkedDownloadLength(response(200,{"content-type":"video/mp4","content-length":"300"}),100));
});
test("offline access requires currently validated unexpired profile metadata",()=>{
 assert.equal(localPlaybackAllowed({profileKey:"profile-alpha",active:true,expiresAt:200},100),true);
 assert.equal(localPlaybackAllowed({profileKey:"profile-alpha",active:true,expiresAt:100},100),false);
 assert.equal(localPlaybackAllowed({profileKey:"profile-alpha",active:false,expiresAt:200},100),false);
});
function fixture(bytes,expected,customFetcher){
 const files=new Map(),db=storage();
 const dir={async getFileHandle(k,{create=false}={}){if(!files.has(k)&&!create)throw Error("missing");if(!files.has(k))files.set(k,new Uint8Array());return {async createWritable(){let chunks=[];return {async write(c){chunks.push(...c);},async close(){files.set(k,Uint8Array.from(chunks));},async abort(){}};},async getFile(){return new File([files.get(k)],k);}};},async removeEntry(k){files.delete(k);}};
 const manager={getDirectory:async()=>({getDirectoryHandle:async()=>dir}),estimate:async()=>({quota:1000,usage:0})};
 const locks={request:async(_,options,cb)=>cb({})};
 const fetcher=async()=>new Response(Uint8Array.from(bytes),{headers:{"content-type":"video/mp4","content-length":String(expected)}});
 return {files,store:createDownloads({profile:"profile-alpha",storage:db,manager,locks,fetcher:customFetcher||fetcher})};
}
test("complete download streams to file, opens only for matching profile and deletes",async()=>{
 const {files,store}=fixture([1,2,3],3);const row=await store.download(item);
 assert.equal(row.bytes,3);assert.equal(store.list().length,1);assert.equal(files.size,1);
 await assert.rejects(store.open(item,{profileKey:"profile-beta",active:true,expiresAt:Date.now()+10000}));
 const file=await store.open(item,{profileKey:"profile-alpha",active:true,expiresAt:Date.now()+10000});
 assert.equal(file.size,3);assert.equal(file.type,"video/mp4");await store.remove(item);assert.equal(files.size,0);assert.equal(store.list().length,0);
});
test("truncated downloads never enter library and remove incomplete files",async()=>{
 const {files,store}=fixture([1,2],3);await assert.rejects(store.download(item),/download_size_mismatch/);
 assert.equal(store.list().length,0);assert.equal(files.size,0);
});

test("interrupted download resumes once without rewriting completed bytes",async()=>{
 let calls=0;
 const {store,files}=fixture([],5,async(path,options)=>{
  if(++calls===1)return new Response(Uint8Array.from([1,2]),{headers:{"content-type":"application/octet-stream","content-length":"5",etag:'"same"'}});
  assert.equal(options.headers.Range,"bytes=2-");assert.equal(options.headers["If-Range"],'"same"');assert.equal(options.headers["X-Blofy-Download-Size"],"5");
  return new Response(Uint8Array.from([3,4,5]),{status:206,headers:{"content-type":"application/octet-stream","content-length":"3","content-range":"bytes 2-4/5",etag:'"same"'}});
 });
 assert.equal((await store.download(item)).bytes,5);assert.equal(calls,2);
 assert.deepEqual([...files.values()][0],Uint8Array.from([1,2,3,4,5]));
});
test("resume refuses changed source and discards partial file",async()=>{
 let calls=0;
 const {store,files}=fixture([],5,async()=>++calls===1?new Response(Uint8Array.from([1,2]),{headers:{"content-type":"application/octet-stream","content-length":"5",etag:'"same"'}}):new Response(Uint8Array.from([3,4,5]),{status:206,headers:{"content-type":"application/octet-stream","content-length":"3","content-range":"bytes 2-4/5",etag:'"changed"'}}));
 await assert.rejects(store.download(item),/download_size_mismatch/);assert.equal(files.size,0);assert.equal(store.list().length,0);
});
