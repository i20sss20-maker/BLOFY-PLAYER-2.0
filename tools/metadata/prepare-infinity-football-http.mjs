#!/usr/bin/env node
import {readFile,writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
const [input,output]=process.argv.slice(2);
if(!input||!output||resolve(input)===resolve(output))throw Error('Usage: node prepare-infinity-football-http.mjs CURRENT_HTTP NEW_HTTP_CANDIDATE');
let candidate=await readFile(input,'utf8');
const anchor="        if(input && input.action==='discover'){";
if(candidate.includes('infinity-football-results.mjs')||candidate.split(anchor).length!==2)throw Error('Metadata source does not match expected resolve handler');
candidate=candidate.replace(anchor,`        if(input && input.action==='footballResults'){
          return send(res,200,await todayFootballResults());
        }
${anchor}`);
const entry=candidate.startsWith('#!')?candidate.indexOf('\n')+1:0;
await writeFile(output,candidate.slice(0,entry)+"import {todayFootballResults} from './infinity-football-results.mjs';\n"+candidate.slice(entry),{flag:'wx',mode:0o600});
