import test from "node:test";
import assert from "node:assert/strict";
import {commentaryTracks,trackOptions,selectTrack,createCommentary} from "../src/tracks.mjs";
test("commentary accepts only known IDs, deduplicates and discards supplied URLs",()=>{
 assert.deepEqual(commentaryTracks({tracks:[{id:"anis-a",label:" Arabic ",url:"https://example.test"},{id:"anis-a",label:"duplicate"},{id:"../../private",label:"invalid"},{id:"anis-b",label:""}]}),[{id:"anis-a",label:"Arabic"}]);
});
test("HLS and native audio selection never accepts nonexistent tracks",()=>{
 const video={audioTracks:[{label:"Arabic",enabled:true},{label:"English",enabled:false}]};
 assert.equal(selectTrack(video,null,"audio","native",1),true);
 assert.equal(video.audioTracks[0].enabled,false);assert.equal(video.audioTracks[1].enabled,true);
 const hls={audioTracks:[{name:"Arabic"},{name:"English"}],audioTrack:0};
 assert.equal(trackOptions(video,hls,"audio").source,"hls");
 assert.equal(selectTrack(video,hls,"audio","hls",7),false);
 assert.equal(selectTrack(video,hls,"audio","hls",1),true);assert.equal(hls.audioTrack,1);
});
test("native subtitles preserve noncaption tracks and support off",()=>{
 const video={textTracks:[{kind:"metadata",mode:"hidden"},{kind:"subtitles",label:"Arabic",mode:"disabled"}]};
 assert.equal(trackOptions(video,null,"subtitle").items[0].index,1);
 assert.equal(selectTrack(video,null,"subtitle","native",1),true);assert.equal(video.textTracks[1].mode,"showing");
 assert.equal(selectTrack(video,null,"subtitle","native",-1),true);assert.equal(video.textTracks[1].mode,"disabled");assert.equal(video.textTracks[0].mode,"hidden");
});
test("commentary mutes original only after audible playback and restores on failure",()=>{
 const video={muted:false,paused:false,seeking:false};let removed=false;
 const audio={play:()=>Promise.resolve(),pause(){},removeAttribute(){},load(){},remove(){removed=true;},readyState:4};
 const c=createCommentary({video,createAudio:()=>audio});
 assert.equal(c.start({id:"anis-a",label:"Arabic"}),true);assert.equal(video.muted,false);
 assert.equal(audio.src,"/api/commentary/anis-a");audio.onplaying();assert.equal(video.muted,true);
 audio.onerror();assert.equal(video.muted,false);assert.equal(c.active,false);assert.equal(removed,true);
});
test("commentary does not start when video is paused or when session is stale",()=>{
 const video={muted:true,paused:true,seeking:false};
 const c=createCommentary({video,createAudio:()=>{throw Error("must not create audio");}});
 assert.equal(c.start({id:"anis-a",label:"Arabic"}),false);
 assert.equal(video.muted,true);
});
