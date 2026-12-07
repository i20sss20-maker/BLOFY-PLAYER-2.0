import test from 'node:test';
import assert from 'node:assert/strict';
import {contentIdentity,chooseMatch,providerEnabled,createMetadataResolver} from '../src/universal-metadata-core.mjs';
const movie={kind:'movie',title:'Example',year:2020,imdbId:'tt1234567',tmdbId:10,metadata:{rating:8}};
test('identity strips all provider credentials and playback fields',()=>{
  assert.deepEqual(contentIdentity({...movie,username:'secret',password:'secret',url:'https://example.org'}),{kind:'movie',title:'Example',year:2020,imdbId:'tt1234567',tmdbId:10});
});
test('exact ID or unique name and year, correct type only',()=>{
  assert.equal(chooseMatch({kind:'movie',title:'Example',year:2020},[movie]).score,95);
  assert.equal(chooseMatch({kind:'movie',imdbId:'tt1234567'},[movie]).score,100);
  assert.equal(chooseMatch({kind:'series',title:'Example',year:2020},[movie]),null);
  assert.equal(chooseMatch({kind:'movie',title:'Example'},[movie]),null);
  assert.equal(chooseMatch({kind:'movie',title:'Example',year:2020},[movie,{...movie,imdbId:'tt2222222',tmdbId:11}]),null);
  assert.equal(chooseMatch({...movie,tmdbId:99},[movie]),null);
});
test('disabled and unlicensed providers never called; central toggle and cache',async()=>{
  let config={enabled:true,revision:1,cacheTtlMs:1000,providers:{tmdb:{enabled:true,commercialLicenseVerified:false}}};
  let calls=0, clock=0;
  const service=createMetadataResolver({getConfig:()=>config,now:()=>clock,adapters:{tmdb:{lookup:async q=>{calls++;assert.equal(q.password,undefined);return [movie];}}}});
  assert.equal(providerEnabled(config,'tmdb'),false);
  assert.equal((await service.resolve(movie)).status,'disabled');
  assert.equal(calls,0);
  config={...config,revision:2,providers:{tmdb:{enabled:true,commercialLicenseVerified:true}}};
  assert.equal((await service.resolve(movie)).status,'matched');
  await service.resolve(movie);assert.equal(calls,1);
  clock=1001;await service.resolve(movie);assert.equal(calls,2);
  config={...config,revision:3,enabled:false};
  assert.equal((await service.resolve(movie)).status,'disabled');
});
test('provider failure never throws into playback path',async()=>{
  const config={enabled:true,revision:1,providers:{imdb:{enabled:true,commercialLicenseVerified:true}}};
  const s=createMetadataResolver({getConfig:()=>config,adapters:{imdb:{lookup:async()=>{throw Error('offline')}}}});
  assert.equal((await s.resolve(movie)).status,'unavailable');
});
