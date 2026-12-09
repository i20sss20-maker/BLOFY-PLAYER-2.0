import test from 'node:test';
import assert from 'node:assert/strict';
import { createTvmazeResolver, validTvmazeInput } from './universal-metadata-tvmaze.mjs';
const input={action:'tvmazeSeries',imdbId:'tt0944947'};
const show={id:82,name:'Fixture',externals:{imdb:input.imdbId},url:'https://www.tvmaze.com/shows/82/fixture',premiered:'2011-04-17',averageRuntime:55,rating:{average:8.9}};
test('rejects arbitrary URLs or other inputs; disabled by default',async()=>{
  assert.equal(validTvmazeInput({...input,url:'https://evil.example'}),false);
  assert.equal(validTvmazeInput({...input,imdbId:'unverified'}),false);
  assert.equal((await createTvmazeResolver()(input)).status,'disabled');
});
test('exact IMDb match, source attribution, shared cache; no fabricated rating',async()=>{
  let calls=0;
  const resolve=createTvmazeResolver({enabled:true,fetchImpl:async()=>{calls++;return Response.json(show);}});
  const a=await resolve(input),b=await resolve(input);
  assert.equal(a.status,'ready');assert.equal(a.data.tvmazeId,82);assert.equal(a.data.attribution.name,'TVmaze');
  assert.equal(a.data.rating,undefined);assert.deepEqual(a,b);assert.equal(calls,1);
});
test('reject mismatched identity',async()=>{
  const resolve=createTvmazeResolver({enabled:true,fetchImpl:async()=>Response.json({...show,externals:{imdb:'tt1234567'}})});
  assert.equal((await resolve(input)).status,'unavailable');
});
test('allow only same-origin canonical show redirect',async()=>{
  let calls=0;
  const resolve=createTvmazeResolver({enabled:true,fetchImpl:async()=>++calls===1
    ?new Response(null,{status:301,headers:{location:'https://api.tvmaze.com/shows/82'}}):Response.json(show)});
  assert.equal((await resolve(input)).status,'ready');assert.equal(calls,2);
  let blocked=0;
  const malicious=createTvmazeResolver({enabled:true,fetchImpl:async()=>{blocked++;return new Response(null,{status:301,headers:{location:'https://evil.example/shows/82'}});}});
  assert.equal((await malicious(input)).status,'unavailable');assert.equal(blocked,1);
});
test('rate limiting does not manufacture data',async()=>{
  let calls=0;
  const resolve=createTvmazeResolver({enabled:true,fetchImpl:async()=>{calls++;return new Response(null,{status:429});}});
  assert.equal((await resolve(input)).status,'unavailable');
  assert.equal((await resolve({...input,imdbId:'tt1234567'})).status,'unavailable');assert.equal(calls,1);
});
