import test from 'node:test';
import assert from 'node:assert/strict';
import {createAudioSlots,audioContainer,audioWorkerHost,audioSlotLimit} from '../audio-worker-policy.mjs';
test('audio slot stays occupied until explicit process release',()=>{
 const slots=createAudioSlots(),release=slots.acquire('opaque-a');
 assert.ok(release);assert.equal(slots.acquire('opaque-a'),null);assert.equal(slots.acquire('opaque-b'),null);
 assert.deepEqual(slots.snapshot(),{active:1,limit:1,denied:2});
 release();release();assert.equal(slots.snapshot().active,0);assert.ok(slots.acquire('opaque-b'));
});
test('only known audio containers and exact private worker routes are accepted',()=>{
 assert.equal(audioContainer('Video/MP2T; charset=binary'),'video/mp2t');
 for(const v of ['text/html','application/json','application/octet-stream','audio/x-unknown'])assert.equal(audioContainer(v),null);
 assert.equal(audioWorkerHost('isolated'),'http://blofy-stream-web-audio.local:8080');
 assert.equal(audioWorkerHost(''),'http://blofy-stream-web-media.local:8080');
 assert.equal(audioWorkerHost('http://127.0.0.1'),null);
});

test('independent audio capacity is bounded and one account cannot hold duplicate conversions',()=>{
 for(const value of [undefined,0,-1,5,1.5,'invalid'])assert.equal(audioSlotLimit(value),1);
 assert.equal(audioSlotLimit('2'),2);
 const slots=createAudioSlots(2),a=slots.acquire('one'),b=slots.acquire('two');
 assert.ok(a&&b);assert.equal(slots.acquire('one'),null);assert.equal(slots.acquire('three'),null);
 a();assert.ok(slots.acquire('three'));b();assert.equal(slots.snapshot().active,1);
});

test('self-hosted worker origin is restricted to exact approved hostnames',async()=>{
 const {readFileSync}=await import('node:fs');
 const source=readFileSync(new URL('../server.ts',import.meta.url),'utf8');
 const start=source.indexOf('function localWorkerOrigin('),end=source.indexOf('\nconst MEDIA_WORKER',start);
 const get=new Function(source.slice(start,end).replace('raw:string,hosts:string[]','raw,hosts')+';return localWorkerOrigin')();
 const allow=['blofy-ai-production'];
 assert.equal(get('http://blofy-ai-production:8080',allow),'http://blofy-ai-production:8080');
 for(const value of ['https://blofy-ai-production:8080','http://evil.invalid','http://blofy-ai-production:8080/path','http://user@blofy-ai-production:8080','http://blofy-ai-production.evil.invalid'])assert.equal(get(value,allow),null);
 assert.doesNotMatch(source,/up\.railway\.app|\.railway\.internal/);
});
