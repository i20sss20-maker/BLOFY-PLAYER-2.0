#!/usr/bin/env node
import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const [input, output] = process.argv.slice(2);
if (!input || !output || resolve(input) === resolve(output))
  throw new Error('Usage: node prepare-tvmaze-http.mjs CURRENT_HTTP NEW_HTTP_CANDIDATE');
let candidate = await readFile(input,'utf8');
const anchor = "        if(input && input.action==='discover'){";
if (candidate.includes('universal-metadata-tvmaze.mjs') || candidate.split(anchor).length !== 2)
  throw new Error('Metadata source does not match expected resolve handler');
candidate = candidate.replace(anchor, `        if(input && input.action==='tvmazeSeries'){
          if(!validTvmazeInput(input))return send(res,400,{error:'invalid_tvmaze_input'});
          return send(res,200,await tvmazeSeries(input));
        }
${anchor}`);
const entry = candidate.startsWith('#!') ? candidate.indexOf('\n')+1 : 0;
await writeFile(output,candidate.slice(0,entry)+"import {tvmazeSeries,validTvmazeInput} from './universal-metadata-tvmaze.mjs';\n"+candidate.slice(entry),{flag:'wx',mode:0o600});
