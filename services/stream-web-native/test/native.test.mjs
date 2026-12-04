import test from "node:test";
import assert from "node:assert/strict";
import {homeLayout,livePanelDimensions,livePanelActions,initialChannelIndex} from "../src/native-layout.mjs";
import {catalogPath,normalizeItem,mediaPath,artworkCandidates,api,resetCatalogCache} from "../src/api.mjs";
test("Android viewport rules",()=>{assert.deepEqual(homeLayout({width:390,height:844}),{compact:true,gutter:16,railWidth:136,railRowHeight:48,posterWidth:132,heroHeight:430,actionHeight:48});assert.equal(homeLayout({width:960,height:540,remote:true}).heroHeight,224);assert.equal(livePanelDimensions({tv:true}).width,.31);assert.throws(()=>homeLayout({width:0,height:540}));});
test("channel panel order and focus",()=>{assert.deepEqual(livePanelActions(),["BLOFY_AUDIO","MORE"]);assert.equal(initialChannelIndex([{id:"1"},{id:"2"}],"missing","2"),1);assert.equal(initialChannelIndex([],"1","2"),-1);});
test("catalog path uses bounded pagination and encoded search",()=>{const p=new URL(catalogPath("series",{category:"5",query:"أفلام & drama",limit:999}),"https://example.test");assert.equal(p.searchParams.get("query"),"أفلام & drama");assert.equal(p.searchParams.get("limit"),"48");assert.throws(()=>catalogPath("unknown"));assert.throws(()=>catalogPath("live",{category:"1/2"}));});
test("series use series IDs; playback uses only numeric IDs",()=>{assert.equal(normalizeItem("series",{series_id:7,name:"Series"}).id,"7");assert.equal(normalizeItem("movie",{stream_id:"x"}),null);assert.equal(mediaPath("series","42","MKV"),"/api/media/series/42.mkv");assert.throws(()=>mediaPath("movie","../42","mp4"));});

test("artwork preserves valid fallbacks and upgrades legacy HTTP without accepting credentials",()=>{
 assert.deepEqual(artworkCandidates({stream_icon:"",cover:"http://images.example.test/p.jpg",cover_big:"//images.example.test/large.jpg",logo:"http://user:pass@images.example.test/x",poster:"javascript:alert(1)"}),["https://images.example.test/p.jpg","https://images.example.test/large.jpg"]);
 assert.equal(normalizeItem("live",{stream_id:12,logo:"https://images.example.test/logo.png"}).poster,"https://images.example.test/logo.png");
 assert.deepEqual(artworkCandidates({stream_icon:""}),[]);
});
test("catalog repeats reuse short-lived data but session change invalidates all cached pages",async()=>{
 const original=globalThis.fetch;let calls=0;resetCatalogCache();
 globalThis.fetch=async()=>new Response(JSON.stringify({items:[{stream_id:++calls}]}),{headers:{"content-type":"application/json"}});
 try{
  const first=await api.page("movie",{});const second=await api.page("movie",{});
  assert.equal(calls,1);assert.deepEqual(first,second);
  resetCatalogCache();assert.equal((await api.page("movie",{})).items[0].stream_id,2);
  const ctrl=new AbortController();ctrl.abort();await assert.rejects(api.page("movie",{},ctrl.signal));
 }finally{globalThis.fetch=original;resetCatalogCache();}
});
