import test from "node:test";
import assert from "node:assert/strict";
import {homeLayout,livePanelDimensions,livePanelActions,initialChannelIndex} from "../src/native-layout.mjs";
import {catalogPath,normalizeItem,mediaPath} from "../src/api.mjs";
test("Android viewport rules",()=>{assert.deepEqual(homeLayout({width:390,height:844}),{compact:true,gutter:16,railWidth:136,railRowHeight:48,posterWidth:132,heroHeight:430,actionHeight:48});assert.equal(homeLayout({width:960,height:540,remote:true}).heroHeight,224);assert.equal(livePanelDimensions({tv:true}).width,.31);assert.throws(()=>homeLayout({width:0,height:540}));});
test("channel panel order and focus",()=>{assert.deepEqual(livePanelActions(),["BLOFY_AUDIO","MORE"]);assert.equal(initialChannelIndex([{id:"1"},{id:"2"}],"missing","2"),1);assert.equal(initialChannelIndex([],"1","2"),-1);});
test("catalog path uses bounded pagination and encoded search",()=>{const p=new URL(catalogPath("series",{category:"5",query:"أفلام & drama",limit:999}),"https://example.test");assert.equal(p.searchParams.get("query"),"أفلام & drama");assert.equal(p.searchParams.get("limit"),"48");assert.throws(()=>catalogPath("unknown"));assert.throws(()=>catalogPath("live",{category:"1/2"}));});
test("series use series IDs; playback uses only numeric IDs",()=>{assert.equal(normalizeItem("series",{series_id:7,name:"Series"}).id,"7");assert.equal(normalizeItem("movie",{stream_id:"x"}),null);assert.equal(mediaPath("series","42","MKV"),"/api/media/series/42.mkv");assert.throws(()=>mediaPath("movie","../42","mp4"));});
