#!/usr/bin/env node
import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const [input, output] = process.argv.slice(2);
if (!input || !output || resolve(input) === resolve(output)) {
  throw new Error('Usage: node prepare-cinema-preview-http.mjs CURRENT_HTTP NEW_HTTP_CANDIDATE');
}
let candidate = await readFile(input, 'utf8');
const anchor = "        if(input && input.action==='discover'){";
if (candidate.includes('universal-metadata-cinema-preview.mjs') || candidate.split(anchor).length !== 2) {
  throw new Error('Metadata source does not match the expected resolve handler');
}
candidate = candidate.replace(anchor, `        if(input && input.action==='cinemaPreview'){
          if(!validCinemaPreviewInput(input))return send(res,400,{error:'invalid_cinema_preview'});
          const cfg=await getConfig();
          if(!providerEnabled(cfg,'tmdb'))return send(res,200,{status:'disabled'});
          return send(res,200,await cinemaPreview(input));
        }
${anchor}`);
const adapter = "import {cinemaPreview,validCinemaPreviewInput} from './universal-metadata-cinema-preview.mjs';\n";
const entry = candidate.startsWith('#!') ? candidate.indexOf('\n') + 1 : 0;
await writeFile(output, candidate.slice(0, entry) + adapter + candidate.slice(entry), { flag: 'wx', mode: 0o600 });
