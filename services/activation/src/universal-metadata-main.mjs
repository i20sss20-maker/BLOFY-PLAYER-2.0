import {readFileSync} from 'node:fs';
import {createMetadataServer,loadMetadataConfig} from './universal-metadata-http.mjs';
import {createTmdbAdapter} from './universal-metadata-tmdb.mjs';
// No IMDb adapter until a licensed source has been verified. A flag alone cannot enable it.
// Reuse a locally provisioned secret without exposing it in Docker environment or app.
let credential={};
try {
  const secret=JSON.parse(readFileSync('/config/tmdb-credential.json','utf8'));
  if(typeof secret.apiKey==='string'&&/^[a-f0-9]{32}$/i.test(secret.apiKey))credential.apiKey=secret.apiKey;
  if(typeof secret.token==='string'&&/^[A-Za-z0-9._-]{40,2048}$/.test(secret.token))credential.token=secret.token;
} catch {}
const server=createMetadataServer({getConfig:loadMetadataConfig,adapters:{tmdb:createTmdbAdapter(credential)}});
const port=Number(process.env.BLOFY_METADATA_PORT||18476);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('invalid_port');
server.listen(port,'127.0.0.1');
