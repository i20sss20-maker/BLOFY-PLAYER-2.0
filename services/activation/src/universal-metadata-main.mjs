import {createMetadataServer,loadMetadataConfig} from './universal-metadata-http.mjs';
import {createTmdbAdapter} from './universal-metadata-tmdb.mjs';
// No IMDb adapter until a licensed source has been verified. A flag alone cannot enable it.
const server=createMetadataServer({getConfig:loadMetadataConfig,adapters:{tmdb:createTmdbAdapter()}});
const port=Number(process.env.BLOFY_METADATA_PORT||18476);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('invalid_port');
server.listen(port,'127.0.0.1');
