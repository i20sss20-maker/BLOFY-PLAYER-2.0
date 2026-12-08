#!/usr/bin/env node
// Create candidate from a fresh HTTP source. Never deploy or overwrite existing files.
import {readFile,writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {createHash} from 'node:crypto';
const [input,output]=process.argv.slice(2);
if(!input||!output||resolve(input)===resolve(output))throw Error('Usage: node prepare-cinema-5617-awards-http.mjs CURRENT_HTTP NEW_HTTP_CANDIDATE');
const original=await readFile(input,'utf8');
let candidate=original;
function exact(old,replacement){
  if(candidate.split(old).length!==2)throw Error('SOURCE_DRIFT: '+old.slice(0,100));
  candidate=candidate.replace(old,replacement);
}
exact("import {readFile} from 'node:fs/promises';","import {readFile} from 'node:fs/promises';\nimport {wikidataAwards} from './universal-metadata-wikidata-awards.mjs';");
exact("        if(input && input.action==='discover'){",`        if(input && input.action==='awards'){
          const id=input.tmdbId,kind=input.kind;
          if(!['movie','series'].includes(kind)||!Number.isSafeInteger(id)||id<=0||id>2147483647||
             Object.keys(input).some(k=>!['action','kind','tmdbId'].includes(k)))
            return send(res,400,{error:'invalid_awards'});
          const cfg=await getConfig();
          if(!providerEnabled(cfg,'tmdb'))return send(res,200,{status:'disabled'});
          return send(res,200,await wikidataAwards(kind,id));
        }
        if(input && input.action==='discover'){`);
await writeFile(output,candidate,{flag:'wx',mode:0o600});
const sha=s=>createHash('sha256').update(s).digest('hex');
console.log(JSON.stringify({sourceSha256:sha(original),candidateSha256:sha(candidate),productionChanged:false,buildStarted:false}));
