import test from 'node:test';
import assert from 'node:assert/strict';
import {compileCatalogSearch} from './smart-catalog-search.mjs';
import {downloadableResponse} from './vod-download-policy.mjs';

const searches=[
 ['Matrix',{name:'The Matrix'},3],
 ['The Matrix',{name:'The Matrix'},5],
 ['matrix',{name:'Matrix Reloaded'},4],
 ['رحلة',{name:'الرِّحْلَة'},2],
 ['أفلام',{name:'افلام'},5],
 ['٢٠١٠',{name:'Inception (2010)'},3],
 ['2010 Inception',{name:'Inception (2010)'},2],
 ['matirx',{name:'Matrix'},1],
 ['matrix',{name:'Matrx'},1],
 ['Keanu Reeves',{name:'The Matrix',cast:['Keanu Reeves']},2],
 ['Nolan 2010',{name:'Inception',director:'Christopher Nolan',year:2010},2],
 ['completely absent',{name:'Matrix'},0],
 ['',{name:'Matrix'},0],
 ['test',null,0],
 ['arabic title',{name:'اسم',title_en:'Arabic Title'},5]
];
for(const [query,item,expected] of searches)test('search: '+query,()=>assert.equal(compileCatalogSearch(query)(item),expected));
const downloads=[
 [200,'video/mp4',null,null,true],
 [200,'video/mp4','bytes 0-99/100','100',false],
 [206,'video/x-matroska','bytes 0-99/100','100',true],
 [206,'video/mp4','bytes 0-49/100','50',false],
 [206,'video/mp4','bytes 50-99/100','50',false],
 [206,'video/mp4','bytes 0-99/100','99',false],
 [206,'video/mp4','bytes 0-99/*','100',false],
 [206,'text/html','bytes 0-99/100','100',false],
 [302,'video/mp4',null,null,false]
];
downloads.forEach(([status,mime,range,length,expected],i)=>test('download: '+i,()=>assert.equal(downloadableResponse(status,mime,range,length),expected)));

import {readFileSync} from 'node:fs';
const app=readFileSync(new URL('./app.js',import.meta.url),'utf8');
const doctorStart=app.indexOf('function webDoctorSummary('),doctorEnd=app.indexOf('function webDoctorCapabilities(',doctorStart);
assert.ok(doctorStart>=0&&doctorEnd>doctorStart);
const doctor=new Function(app.slice(doctorStart,doctorEnd)+';return webDoctorSummary')();
const caps={nativeHls:true,avc:true,hevc:false};
test('doctor detects local offline state without claiming source failure',()=>assert.match(doctor(null,caps,false,null).join(' '),/غير متصل/));
test('doctor distinguishes confirmed active subscription',()=>assert.match(doctor(null,caps,true,'active').join(' '),/جلسة نشطة/));
test('doctor reports measured instability and preserves uncertainty',()=>assert.match(doctor({mode:'hls',startupMs:12500,bufferingEvents:4,bufferingMs:7000,errors:1},caps,true,'unavailable').join(' '),/عدم استقرار/));
test('doctor does not expose an arbitrary engine name or URL',()=>assert.doesNotMatch(doctor({mode:'https://secret.example',errors:0},caps,true,null).join(' '),/secret/));
test('doctor does not claim current source is healthy from historical samples',()=>assert.match(doctor({mode:'direct',startupMs:500,bufferingEvents:0,bufferingMs:0,errors:0},caps,true,'active').join(' '),/لا تثبت/));

const selectorStart=app.indexOf('function smartInitialTransport('),selectorEnd=app.indexOf('function resumeSelectedLiveTransport(',selectorStart);
assert.ok(selectorStart>=0&&selectorEnd>selectorStart);
const {smartInitialTransport,webMp4Supported}=new Function(app.slice(selectorStart,selectorEnd)+';return {smartInitialTransport,webMp4Supported}')();
for(const [kind,ext,caps,preference,expected] of [
 ['live','ts',{nativePreferred:true,directEligible:true},'auto','hls'],
 ['live','ts',{directEligible:true},'auto','mpegts'],
 ['live','ts',{directEligible:true},'hls','hls'],
 ['live','ts',{},'auto','hls'],
 ['movie','mp4',{mp4:true},'auto','direct'],
 ['movie','mp4',{mp4:false},'auto','vodhls'],
 ['series','mkv',{mp4:true},'auto','vodhls'],
 ['series','mp4',{mp4:null},'auto','direct'],
 ['movie','mp4',{mp4:true},'hls','vodhls'],
 ['unknown','mp4',{},'auto','unsupported']
])test('single transport selection '+kind+' '+expected+' '+preference,()=>assert.equal(smartInitialTransport(kind,ext,caps,preference),expected));
test('MP4 capability probe treats unknown support differently from explicit rejection',()=>{
 assert.equal(webMp4Supported({canPlayType:()=>''}),false);
 assert.equal(webMp4Supported({canPlayType:()=>'maybe'}),true);
 assert.equal(webMp4Supported(null),null);
 assert.equal(webMp4Supported({canPlayType:()=>{throw Error('unsupported probe')}}),null);
});

const offlineStart=app.indexOf('function offlineResumeTag('),offlineEnd=app.indexOf('async function saveOfflineDownload(',offlineStart);
assert.ok(offlineStart>=0&&offlineEnd>offlineStart);
const {offlineResumeMatches,offlineTransferProgress}=new Function(app.slice(offlineStart,offlineEnd)+';return {offlineResumeMatches,offlineTransferProgress}')();
const rangeHeaders={etag:'"v1"','accept-ranges':'bytes','content-range':'bytes 30-99/100','content-length':'70','content-disposition':'attachment; filename=x'};
const rangeResponse=(status,h)=>({status,body:{},headers:{get:key=>h[key]??null}});
test('offline recovery accepts only the exact remaining range of the same representation',()=>{
 assert.equal(offlineResumeMatches(rangeResponse(206,rangeHeaders),'"v1"',30,100),true);
 for(const [status,headers] of [[200,rangeHeaders],[206,{...rangeHeaders,etag:'"v2"'}],[206,{...rangeHeaders,'content-range':'bytes 31-99/100'}],[206,{...rangeHeaders,'content-length':'69'}],[206,{...rangeHeaders,'accept-ranges':'none'}],[206,{...rangeHeaders,'content-disposition':'inline'}]])assert.equal(offlineResumeMatches(rangeResponse(status,headers),'"v1"',30,100),false);
 assert.equal(offlineResumeMatches(rangeResponse(206,rangeHeaders),'"v1"',0,100),false);
});
test('offline progress displays observed byte speed and actual completion fraction',()=>{
 const task={name:'Test'};assert.match(offlineTransferProgress(task,1048576,2097152,2000),/0.5 MB\/s/);assert.equal(task.pct,50);
});

const voiceStart=app.indexOf('function voiceSearchLanguage('),voiceEnd=app.indexOf('function cancelSearch(',voiceStart);
assert.ok(voiceStart>=0&&voiceEnd>voiceStart);
const {startVoiceSearch}=new Function('S',app.slice(voiceStart,voiceEnd)+';return {startVoiceSearch}')({});
function fakeVoice(){
 let instance;
 class Recognition{constructor(){instance=this}start(){}abort(){this.aborted=true}}
 const queries=[],messages=[];
 return {Recognition,queries,messages,instance:()=>instance,submit:q=>queries.push(q),status:m=>messages.push(m)};
}
test('voice search submits only a final result and uses explicit language',()=>{
 const f=fakeVoice();startVoiceSearch(f.Recognition,'en-US',()=>true,f.submit,f.status);
 assert.equal(f.instance().lang,'en-US');
 f.instance().onresult({results:[[{transcript:'Matrix'}]]});f.instance().onend();
 assert.deepEqual(f.queries,['Matrix']);
});
test('voice cancellation and obsolete accounts cannot submit a search',()=>{
 const f=fakeVoice();const stop=startVoiceSearch(f.Recognition,'other',()=>true,f.submit,f.status);
 assert.equal(f.instance().lang,'ar-SA');stop();assert.equal(f.instance().aborted,true);
 f.instance().onresult({results:[[{transcript:'stale'}]]});
 startVoiceSearch(f.Recognition,'ar-SA',()=>false,f.submit,f.status);
 f.instance().onresult({results:[[{transcript:'stale'}]]});assert.deepEqual(f.queries,[]);
});
test('microphone permission failures leave typed search available',()=>{
 const f=fakeVoice();startVoiceSearch(f.Recognition,'ar-SA',()=>true,f.submit,f.status);
 f.instance().onerror({error:'not-allowed'});
 assert.match(f.messages.at(-1),/الميكروفون/);assert.deepEqual(f.queries,[]);
});

const categoryStart=app.indexOf('function categoryRefreshResult('),categoryEnd=app.indexOf('function pageRequest(',categoryStart);
assert.ok(categoryStart>=0&&categoryEnd>categoryStart);
const checkCategories=new Function(app.slice(categoryStart,categoryEnd)+';return categoryRefreshResult')();
test('category failure is not an authoritative empty list',()=>{
 assert.equal(checkCategories(503,[]).ok,false);
 assert.equal(checkCategories(200,{}).ok,false);
 assert.equal(checkCategories(200,[null]).ok,false);
 assert.equal(checkCategories(200,[{category_id:'bad',category_name:'Sports'}]).ok,false);
 assert.deepEqual(checkCategories(200,[]),{ok:true,items:[]});
});
test('valid categories retain original identity and deduplicate identical identifiers',()=>{
 const row={category_id:'4',category_name:'Sports'};
 assert.deepEqual(checkCategories(200,[row,{category_id:4,category_name:'Duplicate'}]),{ok:true,items:[row]});
});
