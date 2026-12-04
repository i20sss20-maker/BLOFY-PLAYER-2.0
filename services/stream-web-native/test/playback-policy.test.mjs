import test from "node:test";
import assert from "node:assert/strict";
import {forwardLiveTarget,liveRate,retryAllowed,RecoveryBudget,durationSeconds,compatibleVodPath} from "../src/playback-policy.mjs";
test("live edge is forward only and ignores invalid ranges",()=>{
 assert.equal(forwardLiveTarget({current:10,start:0,end:40}),34);
 assert.equal(forwardLiveTarget({current:39,start:0,end:40}),null);
 assert.equal(forwardLiveTarget({current:50,start:0,end:40}),null);
 assert.equal(forwardLiveTarget({current:10,start:35,end:40}),35);
 assert.equal(forwardLiveTarget({current:10,start:40,end:40}),null);
 assert.equal(forwardLiveTarget({current:NaN,start:0,end:40}),null);
});
test("bounded catch-up preserves playback rate near live edge and during stalls",()=>{
 assert.equal(liveRate({current:20,end:30,bufferedAhead:5}),1.05);
 assert.equal(liveRate({current:29,end:30,bufferedAhead:5}),1);
 assert.equal(liveRate({current:20,end:30,bufferedAhead:0}),1);
 assert.equal(liveRate({current:20,end:30,bufferedAhead:5,paused:true}),1);
});
test("no automatic retry of permission or invalid ranges",()=>{
 for(const status of [401,403,404,416,422,429])assert.equal(retryAllowed({status,type:"network"}),false);
 assert.equal(retryAllowed({status:503,type:"network"}),true);
 assert.equal(retryAllowed({type:"stall"}),true);
});
test("recovery is bounded and expires",()=>{
 const b=new RecoveryBudget();assert.equal(b.take(0),true);assert.equal(b.take(1000),true);assert.equal(b.take(5000),false);assert.equal(b.take(60000),true);
});
test("full VOD path needs duration and isolated session",()=>{
 const sid="a".repeat(32),input={kind:"movie",id:"123",extension:"MKV",duration:"01:30:00",sid};
 assert.equal(durationSeconds("01:30:00"),5400);assert.equal(durationSeconds("00:99:99"),null);
 assert.equal(compatibleVodPath(input).manifest,"/api/vodfull/movie/123/mkv/0/5400/index.m3u8?sid="+sid+"&at=0");
 assert.equal(compatibleVodPath({...input,duration:0}),null);assert.throws(()=>compatibleVodPath({...input,id:"../x"}));
});

test("expired live segments allow bounded restart but not VOD or denied access",()=>{assert.equal(retryAllowed({status:410,type:"network",live:true}),true);assert.equal(retryAllowed({status:410,type:"network"}),false);for(const status of [401,403,429])assert.equal(retryAllowed({status,type:"network",live:true}),false);});
