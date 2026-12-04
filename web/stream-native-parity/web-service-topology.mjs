// Self-host transport policy: operator-selected mode only, never request input.
// Keep legacy mode for the existing release until the explicit migration.
// Self-host mode has no Railway fallback, even when a service is unavailable.
export function webServiceTopology(env={}){
 const mode=String(env.BLOFY_WEB_HOSTING_MODE||'legacy');
 if(mode==='legacy')return {
  mode,origin:'https://blofyplayer.com',
  media:'http://blofy-stream-web-media.railway.internal:8080',
  audio:'http://blofy-stream-web-audio.railway.internal:8080',
  ai:'https://blofy-ai-gateway-production.up.railway.app',
  compatAllowed:host=>/^http:\/\/(?:blofy-vidaa-(?:media-compat-pilot|hls-dynamic)|blofy-stream-web-media)\.railway\.internal:8080$/.test(host)
 };
 if(mode!=='selfhost')throw Error('invalid_web_hosting_mode');
 // Fixed service names on a private, operator-managed container network.
 // No arbitrary destination, public URL, credentials, query or redirect.
 const origin='http://blofy-web-origin:8080',media='http://blofy-web-media:8080',
  audio='http://blofy-web-audio:8080',ai='http://blofy-web-ai:8080';
 return {mode,origin,media,audio,ai,compatAllowed:host=>host===media};
}
