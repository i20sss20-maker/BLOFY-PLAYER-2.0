// Offline source transformation. No network, credentials, service restart or deployment.
// Usage: node stage-person-filmography.mjs <exported-tmdb-adapter.mjs> <candidate.mjs>
// Refuse source drift and never overwrite the input or an existing candidate.
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
const oldCall="const d=await get('/person/'+id,{language:'ar-SA'},signal);";
const oldReturn="return {id,name:str(d.name,120),biography,birthday:str(d.birthday,20),placeOfBirth:str(d.place_of_birth,200),profileUrl:image(d.profile_path,'w342')};";
const newReturn=`const titles=[];
    const seen=new Set();
    const credits=d.combined_credits;
    const rows=[...(Array.isArray(credits?.cast)?credits.cast:[]).slice(0,1500),
      ...(Array.isArray(credits?.crew)?credits.crew:[]).slice(0,1500).filter(x=>['Director','Writer','Screenplay','Creator','Story','Teleplay','Created By'].includes(x?.job))];
    rows.sort((a,b)=>(Number(b?.popularity)||0)-(Number(a?.popularity)||0));
    for(const x of rows){
      if(titles.length>=120)break;
      if(!x||!['movie','tv'].includes(x.media_type)||!Number.isSafeInteger(x.id)||x.id<1||x.id>2147483647||x.adult===true)continue;
      const kind=x.media_type==='tv'?'series':'movie';
      const title=str(x.title??x.name,200),key=kind+':'+x.id;
      if(!title||seen.has(key))continue;
      seen.add(key);
      titles.push({kind,tmdbId:x.id,title,originalTitle:str(x.original_title??x.original_name,200),
        year:year(x.release_date??x.first_air_date),posterUrl:image(x.poster_path,'w342')});
    }
    return {id,name:str(d.name,120),biography,birthday:str(d.birthday,20),placeOfBirth:str(d.place_of_birth,200),profileUrl:image(d.profile_path,'w342'),department:str(d.known_for_department,80),titles};`;
export function stage(source){
  function exactly(s,a,b){if(s.split(a).length!==2)throw Error('SOURCE_DRIFT: '+a.slice(0,45));return s.replace(a,b)}
  const a=exactly(source,oldCall,"const d=await get('/person/'+id,{language:'ar-SA',append_to_response:'combined_credits'},signal);");
  return exactly(a,oldReturn,newReturn);
}
if(process.argv[1]&&import.meta.url===pathToFileURL(path.resolve(process.argv[1])).href){
  const [input,output]=process.argv.slice(2);
  if(!input||!output||path.resolve(input)===path.resolve(output))throw Error('Separate input and output required');
  const source=fs.readFileSync(input,'utf8');
  const candidate=stage(source);
  fs.writeFileSync(output,candidate,{flag:'wx',mode:0o600});
  console.log('PERSON_FILMOGRAPHY_CANDIDATE_WRITTEN; PRODUCTION_UNCHANGED');
}
