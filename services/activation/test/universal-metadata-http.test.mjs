import {test} from 'node:test';
import assert from 'node:assert/strict';
import {createMetadataServer} from '../src/universal-metadata-http.mjs';
import {createTmdbAdapter} from '../src/universal-metadata-tmdb.mjs';

test('HTTP: disabled by default; reject credentials and wrong method',async()=>{
  let calls=0;
  const server=createMetadataServer({getConfig:async()=>({enabled:false,revision:'off',providers:{}}),
    adapters:{tmdb:{lookup:async()=>{calls++;return [];}}}});
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  try {
    const root='http://127.0.0.1:'+server.address().port;
    const cfg=await (await fetch(root+'/api/metadata/v1/config')).json();
    assert.equal(cfg.enabled,false);assert.equal(cfg.providers.tmdb,false);
    const post=body=>fetch(root+'/api/metadata/v1/resolve',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body)});
    const valid={kind:'movie',title:'Synthetic fixture',year:2020};
    assert.deepEqual(await (await post(valid)).json(),{status:'disabled',results:{}});
    assert.equal((await post({...valid,password:'must-not-be-accepted'})).status,400);
    assert.equal((await post({...valid,streamUrl:'https://example.invalid'})).status,400);
    assert.equal((await fetch(root+'/api/metadata/v1/resolve')).status,405);
    assert.equal(calls,0);
  }finally {await new Promise(resolve=>server.close(resolve));}
});
test('TMDB adapter: synthetic data only, credentials in header, bounded artwork and rating',async()=>{
  const requests=[];
  const adapter=createTmdbAdapter({token:'synthetic-test-token',apiKey:'',fetchImpl:async(url,options)=>{
    requests.push({url:new URL(url),headers:options.headers});
    return {ok:true,json:async()=>url.pathname.endsWith('/search/movie')?
      {results:[{id:123,release_date:'2020-01-01'}]}:
      {id:123,title:'عنوان تجريبي',original_title:'Synthetic fixture',release_date:'2020-01-01',
        vote_average:8.2,vote_count:12,poster_path:'/fixture.jpg',backdrop_path:'https://invalid.test/x',
        credits:{cast:[],crew:[]},genres:[{name:'Drama'}]}};
  }});
  const matches=await adapter.lookup({kind:'movie',title:'Synthetic fixture',year:2020});
  assert.equal(matches.length,1);
  assert.equal(matches[0].metadata.rating,8.2);
  assert.equal(matches[0].metadata.posterUrl,'https://image.tmdb.org/t/p/w500/fixture.jpg');
  assert.equal(matches[0].metadata.backdropUrl,null);
  assert.ok(requests.every(r=>r.headers.authorization==='Bearer synthetic-test-token' && !r.url.searchParams.has('api_key')));
});

test('discovery: central enablement, revision cache and disabled response',async()=>{
  let config={enabled:true,revision:'v1',cacheTtlMs:60000,providers:{tmdb:{enabled:true,commercialLicenseVerified:true}}};
  let calls=0;
  const server=createMetadataServer({getConfig:async()=>config,adapters:{tmdb:{discover:async(kind,mode)=>{
    calls++;return [{kind,title:'Fixture',year:2020,tmdbId:12}];
  }}}});
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  try{
    const root='http://127.0.0.1:'+server.address().port+'/api/metadata/v1/resolve';
    const post=kind=>fetch(root,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({action:'discover',kind,mode:'daily'})});
    const load=()=>post('movie').then(r=>r.json());
    assert.equal((await load()).status,'ready');
    assert.equal((await load()).items.length,1);assert.equal(calls,1);
    config={...config,enabled:false,revision:'v2'};
    assert.deepEqual(await load(),{status:'disabled',items:[]});assert.equal(calls,1);
    assert.equal((await post('live')).status,400);
  }finally{await new Promise(resolve=>server.close(resolve));}
});
