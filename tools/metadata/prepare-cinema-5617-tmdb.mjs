#!/usr/bin/env node
// Source staging only: never deploy or restart a service. Accept a fresh copy of
// the currently running adapter, not an older source snapshot.
import {readFile,writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {createHash} from 'node:crypto';
const [input,output]=process.argv.slice(2);
if(!input||!output||resolve(input)===resolve(output)) throw Error('Usage: node prepare-cinema-5617-tmdb.mjs CURRENT_ADAPTER NEW_CANDIDATE');
const original=await readFile(input,'utf8');
const sha=value=>createHash('sha256').update(value).digest('hex');
let candidate=original;
function exact(old,replacement){
  if(candidate.split(old).length!==2) throw Error('SOURCE_DRIFT: '+old.slice(0,100));
  candidate=candidate.replace(old,replacement);
}
exact("append_to_response:type==='tv'?'credits,external_ids,alternative_titles,images,content_ratings,videos':'credits,external_ids,alternative_titles,images,release_dates,videos'",
      "append_to_response:type==='tv'?'credits,external_ids,alternative_titles,images,content_ratings,videos,recommendations,similar':'credits,external_ids,alternative_titles,images,release_dates,videos,recommendations,similar'");
exact("      const date=d.release_date??d.first_air_date;",
`      const date=d.release_date??d.first_air_date;
      // Use the existing bounded request deadline. A failed English fallback
      // does not erase the already verified Arabic result or ratings.
      let trailer=officialTrailerKey(d);
      if(!trailer){
        try {
          const en=await get('/'+type+'/'+id+'/videos',{language:'en-US'},signal);
          trailer=officialTrailerKey({videos:en});
        }catch{}
      }
      const recommendedTmdbIds=[...new Set([
        ...(Array.isArray(d.recommendations?.results)?d.recommendations.results:[]),
        ...(Array.isArray(d.similar?.results)?d.similar.results:[])
      ].map(x=>x?.id).filter(n=>Number.isSafeInteger(n)&&n>0&&n!==id))].slice(0,40);`);
exact("metadata:{id,officialTrailerKey:officialTrailerKey(d),collectionId:",
      "metadata:{id,officialTrailerKey:trailer,recommendedTmdbIds,collectionId:");
// Do not edit core/http, license gates, cache policies, credentials, or playback.
await writeFile(output,candidate,{flag:'wx',mode:0o600});
console.log(JSON.stringify({sourceSha256:sha(original),candidateSha256:sha(candidate),candidate:resolve(output),productionChanged:false,buildStarted:false}));
