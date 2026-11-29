import test from 'node:test';
import assert from 'node:assert/strict';
import {sealXtreamHlsTicket,unsealXtreamHlsTicket,
  rewriteXtreamHlsManifest,readXtreamHlsManifest,
  refreshExpiredXtreamHlsTicket} from '../src/xtream-hls-playback.mjs';

const keyHex='a'.repeat(64);
const accountId='550e8400-e29b-41d4-a716-446655440000';
const sourceId='660e8400-e29b-41d4-a716-446655440000';
const gatewayId='1312444';
const args={keyHex,accountId,sourceId,gatewayId,username:'AbCd1234',
  password:'abcDEF123456',publicOrigin:'https://bfy.up.railway.app'};
const now=Date.parse('2026-11-11T06:15:00Z');

test('HLS media playlist rewrites provider segment paths with authenticated opaque URLs',()=>{
  const original='#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\n/hls/secret-source/5511_1.ts\n#EXTINF:10,\n../hls/secret-source/5511_2.ts\n';
  const rewritten=rewriteXtreamHlsManifest({...args,now,depth:0,manifest:original,
    playlistUrl:'http://provider.example.com/live/provider/secret/1312444.m3u8'});
  assert.match(rewritten,/^#EXTM3U/);
  assert.equal((rewritten.match(/https:\/\/bfy\.up\.railway\.app\/hls\//g)||[]).length,2);
  assert.doesNotMatch(rewritten,/provider\.example\.com|secret-source/);
  const tickets=[...rewritten.matchAll(/\/hls\/AbCd1234\/abcDEF123456\/1312444\/([A-Za-z0-9_-]+)/g)].map(x=>x[1]);
  const first=unsealXtreamHlsTicket(tickets[0],{now,keyHex});
  assert.equal(first.a,accountId);
  assert.equal(first.s,sourceId);
  assert.equal(first.g,gatewayId);
  assert.equal(first.d,1);
  assert.equal(new URL(first.u).pathname,'/hls/secret-source/5511_1.ts');
});
test('rewrites nested playlists, alternate audio and encrypted key URIs',()=>{
  const manifest=['#EXTM3U','#EXT-X-KEY:METHOD=AES-128,URI="keys/key.bin"',
    '#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",URI="../audio/main.m3u8"',
    '#EXT-X-STREAM-INF:BANDWIDTH=1280000','variant_1.m3u8',''].join('\n');
  const next=rewriteXtreamHlsManifest({...args,now,manifest,
    playlistUrl:'https://cdn.example.net/live/index.m3u8'});
  assert.doesNotMatch(next,/keys\/key.bin|audio\/main\.m3u8|variant_1\.m3u8/);
  assert.equal((next.match(/\/hls\/AbCd1234/g)||[]).length,3);
});
test('HLS tickets reject tampering and expire without revealing provider addresses',()=>{
  const ticket=sealXtreamHlsTicket({keyHex,accountId,sourceId,gatewayId,depth:1,now,
    url:'https://cdn.example.com/s/video.ts?signature=topsecret'});
  assert.doesNotMatch(ticket,/topsecret|cdn\.example/);
  assert.equal(unsealXtreamHlsTicket(ticket,{keyHex,now:now+1000}).g,gatewayId);
  const offset=Math.floor(ticket.length/2);
  const altered=ticket.slice(0,offset)+(ticket[offset]==='A'?'B':'A')+ticket.slice(offset+1);
  assert.equal(unsealXtreamHlsTicket(altered,{keyHex,now}),null);
  assert.equal(unsealXtreamHlsTicket(ticket,{keyHex,now:now+13*60*1000}),null);
  const renewal=refreshExpiredXtreamHlsTicket(ticket,{keyHex,now:now+13*60*1000});
  assert.equal(typeof renewal?.ticket,'string');
  assert.equal(unsealXtreamHlsTicket(renewal.ticket,{keyHex,now:now+13*60*1000}).a,accountId);
  assert.equal(refreshExpiredXtreamHlsTicket(ticket,{keyHex,now:now+13*60*60*1000}),null);
});
test('HLS playlists cannot point to localhost, file URLs or unbounded loops',()=>{
  const base={...args,now,manifest:'#EXTM3U\nfile:///etc/passwd',
    playlistUrl:'https://cdn.example.net/a.m3u8'};
  assert.throws(()=>rewriteXtreamHlsManifest(base),/hls_destination_denied/);
  assert.throws(()=>rewriteXtreamHlsManifest({...base,manifest:'#EXTM3U\nhttp://localhost/foo.ts'}),/hls_destination_denied/);
  assert.throws(()=>rewriteXtreamHlsManifest({...base,depth:5,manifest:'#EXTM3U\nhttps://cdn.example.net/a.ts'}),/hls_manifest_depth_exceeded/);
});
test('HLS bounded reader accepts UTF-8 chunks',async()=>{
  const stream=new ReadableStream({start(c){
    c.enqueue(new TextEncoder().encode('#EXTM3U\nsegment.ts\n'));c.close();
  }});
  const result=await readXtreamHlsManifest(stream.getReader());
  assert.equal(result,'#EXTM3U\nsegment.ts\n');
});

test('recursive HLS variants retain initial session deadline; old tickets cannot renew forever',()=>{
 const original=sealXtreamHlsTicket({keyHex,accountId,sourceId,gatewayId,now,
   url:'https://cdn.example.com/live/master.m3u8'});
 const rotated=refreshExpiredXtreamHlsTicket(original,{keyHex,now:now+13*60*1000});
 assert.ok(rotated?.ticket);
 const second=unsealXtreamHlsTicket(rotated.ticket,{keyHex,now:now+13*60*1000});
 const playlist=rewriteXtreamHlsManifest({...args,now:now+13*60*1000,
  depth:second.d,sessionStartedAt:second.b,
  manifest:'#EXTM3U\nchild.m3u8',
  playlistUrl:'https://cdn.example.com/live/variant.m3u8'});
 const child=playlist.match(/\/hls\/AbCd1234\/abcDEF123456\/1312444\/([A-Za-z0-9_-]+)/)?.[1];
 assert.ok(child);
 assert.equal(unsealXtreamHlsTicket(child,{keyHex,now:now+13*60*1000}).b,now);
 assert.equal(refreshExpiredXtreamHlsTicket(rotated.ticket,{keyHex,now:now+12*60*60*1000+1}),null);
});

import {m3uExportExtension} from '../src/xtream-gateway-core.mjs';
import {readFileSync} from 'node:fs';

test('M3U export honors explicit HLS output for live only, retaining TS default and VOD extensions',()=>{
  for(const value of [undefined,null,'','ts','unsupported','../../m3u8'])
    assert.equal(m3uExportExtension('live','mp4',value),'ts');
  for(const value of ['m3u8','hls',' M3U8 ']){
    assert.equal(m3uExportExtension('live','ts',value),'m3u8');
    assert.equal(m3uExportExtension('movie','mkv',value),'mkv');
  }
  assert.equal(m3uExportExtension('movie','../invalid','m3u8'),'mp4');
  const hook=readFileSync(new URL('../src/xtream-gateway-hook.mjs',import.meta.url),'utf8');
  assert.match(hook,/m3uExportExtension\(mediaType, row\.container_extension, url\.searchParams\.get\('output'\)\)/);
});
