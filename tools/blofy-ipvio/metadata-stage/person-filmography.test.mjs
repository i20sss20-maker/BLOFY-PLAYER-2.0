import assert from 'node:assert/strict';
import { stage } from './stage-person-filmography.mjs';
// Local fixture follows the archived adapter's exact person method anchors.
// No real API keys, provider access, accounts, or production services.
const fixture=`async function person(id,signal){
    const d=await get('/person/'+id,{language:'ar-SA'},signal);
    const biography=str(d.biography,5000);
    return {id,name:str(d.name,120),biography,birthday:str(d.birthday,20),placeOfBirth:str(d.place_of_birth,200),profileUrl:image(d.profile_path,'w342')};
}`;
const str=(v,n)=>typeof v==='string'?v.trim().slice(0,n):null;
const image=(v,size)=>typeof v==='string'&&/^\/[A-Za-z0-9_-]+\.jpg$/.test(v)?'https://image.tmdb.org/t/p/'+size+v:null;
const year=v=>typeof v==='string'&&/^\d{4}-/.test(v)?Number(v.slice(0,4)):null;
let requests=0;
const get=async(path,params)=>{
  requests++;
  assert.equal(path,'/person/42');
  assert.equal(params.append_to_response,'combined_credits');
  return {name:'Fixture',biography:'Bio',known_for_department:'Acting',combined_credits:{
    cast:[
      {id:7,media_type:'movie',title:'Film',release_date:'2024-01-01',poster_path:'/a.jpg',popularity:10},
      {id:7,media_type:'tv',name:'Series',first_air_date:'2025-01-01',popularity:9},
      {id:7,media_type:'movie',title:'Duplicate',popularity:1},
      {id:8,media_type:'movie',title:'Hidden',adult:true,popularity:20},
      {id:9,media_type:'other',title:'Unknown',popularity:20},
      ...Array.from({length:140},(_,n)=>({id:100+n,media_type:'movie',title:'Credit '+n,popularity:0}))
    ],
    crew:[{id:11,media_type:'movie',title:'Directed',job:'Director',popularity:8},{id:12,media_type:'movie',title:'Unrelated',job:'Lighting',popularity:30}]
  }};
};
const output=stage(fixture);
const person=new Function('get','str','image','year',output+';return person')(get,str,image,year);
const data=await person(42);
assert.equal(requests,1);
assert.equal(data.titles.length,120);
assert.equal(data.department,'Acting');
assert.deepEqual(data.titles.slice(0,3).map(x=>[x.kind,x.tmdbId]),[['movie',7],['series',7],['movie',11]]);
assert.equal(data.titles[0].year,2024);
assert.equal(data.titles[0].posterUrl,'https://image.tmdb.org/t/p/w342/a.jpg');
assert.ok(!data.titles.some(x=>[8,9,12].includes(x.tmdbId)));
assert.throws(()=>stage(fixture.replace("language:'ar-SA'","language:'en-US'")),/SOURCE_DRIFT/);
assert.throws(()=>stage(output),/SOURCE_DRIFT/);
console.log('BLOFY_FILMOGRAPHY_STAGE=PASS; NO_PRODUCTION_NETWORK');
