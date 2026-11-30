import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';

test('web gateway exposes original subtitle cues only with QA enabled and an authenticated isolated MKV session',async()=>{
 const gateway=readFileSync(new URL('../server.ts',import.meta.url),'utf8');
 const start=gateway.indexOf("if(p.startsWith('/api/vodfull/')"),end=gateway.indexOf("if(p.startsWith('/api/vod/')",start);
 assert.ok(start>=0&&end>start);
 const calls=[],env={VIDAA_COMPAT_KEY:'f'.repeat(64)};
 const run=vm.runInNewContext('(async function(p,u,method,h,req){'+gateway.slice(start,end)+'})',{
  Bun:{env},Number,URLSearchParams,Response,
  noCache:h=>h,json:(status,value)=>({status,value}),verifiedWorkerRetryHeaders:()=>({}),
  fetch:async(url,options)=>{calls.push({url,options});return new Response('{"ok":true}',{status:200})}
 });
 const sid='a'.repeat(32),auth={Authorization:'Bearer synthetic'},signal=new AbortController().signal;
 const request=(file,query='sid='+sid,headers=auth,ext='mkv',method='GET')=>{
  const u=new URL('https://qa.invalid/api/vodfull/movie/31/'+ext+'/0/120/'+file+'?'+query);
  return run(u.pathname,u,method,headers,{signal,headers:new Headers({'X-Blofy-Smart-Subtitles':'1'})})
 };
 assert.equal((await request('meta')).status,404);
 assert.equal((await request('subs-6-0.json')).status,404);
 assert.equal(calls.length,0);
 assert.equal((await request('index.m3u8')).status,200);
 assert.equal(calls[0].options.headers['X-Blofy-Smart-Subtitles'],undefined);
 env.BLOFY_QA_VOD_SUBTITLE_TEE='1';
 assert.equal((await request('meta','',auth)).status,404);
 assert.equal((await request('meta','sid='+sid,null)).status,401);
 assert.equal((await request('meta','sid='+sid,auth,'mp4')).status,404);
 assert.equal((await request('meta','sid='+sid,auth,'mkv','POST')).status,405);
 const result=await request('subs-6-1.json');
 assert.equal(result.status,200);assert.match(result.headers.get('content-type'),/application\/json/);
 assert.equal(calls.length,2);assert.equal(calls[1].options.headers['X-Blofy-Smart-Subtitles'],'1');
 assert.equal(calls[1].options.headers.Authorization,auth.Authorization);
 assert.equal(calls[1].options.signal,signal);assert.ok(calls[1].url.endsWith('/subs-6-1.json?sid='+sid));
});
