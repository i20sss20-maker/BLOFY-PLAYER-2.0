import http from 'node:http';
import {readFile} from 'node:fs/promises';
import {createMetadataResolver,contentIdentity,providerEnabled} from './universal-metadata-core.mjs';

// Isolated metadata-only HTTP service. Bind privately behind the existing TLS gateway.
// Config is read on demand so license switches require no APK rebuild.
const disabled={enabled:false,revision:'disabled',providers:{}};
export async function loadMetadataConfig(path=process.env.BLOFY_METADATA_CONFIG_FILE) {
  if(!path) return disabled;
  try {
    const raw=JSON.parse(await readFile(path,'utf8'));
    if(typeof raw.revision!=='string'||!raw.revision||raw.revision.length>100) return disabled;
    return raw;
  } catch {return disabled;}
}
export function createMetadataServer({getConfig=loadMetadataConfig,adapters={}}={}) {
  const resolver=createMetadataResolver({getConfig,adapters});
  let active=0, tokens=60, windowStart=Date.now();
  const discoveryCache=new Map(), discoveryPending=new Map();
  const send=(res,status,body)=>{
    res.writeHead(status,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff'});
    res.end(JSON.stringify(body));
  };
  return http.createServer({requestTimeout:8000,headersTimeout:5000,maxHeaderSize:8192},async(req,res)=>{
    try {
      const path=req.url;
      if(path==='/api/metadata/v1/config' && ['GET','HEAD'].includes(req.method)){
        const cfg=await getConfig();
        return send(res,200,{enabled:cfg.enabled===true,revision:cfg.revision,
          providers:Object.fromEntries(['imdb','tmdb'].map(n=>[n,providerEnabled(cfg,n)&&typeof adapters[n]?.lookup==='function']))});
      }
      const url=new URL(path,'http://localhost');
      if(url.pathname==='/api/metadata/v1/discover'){
        if(req.method!=='GET')return send(res,405,{error:'method_not_allowed'});
        const kind=url.searchParams.get('kind'),mode=url.searchParams.get('mode');
        if(!['movie','series'].includes(kind)||!['daily','weekly','top_rated'].includes(mode)||
           [...url.searchParams.keys()].some(k=>!['kind','mode'].includes(k)))return send(res,400,{error:'invalid_discovery'});
        const cfg=await getConfig();
        if(!providerEnabled(cfg,'tmdb')||typeof adapters.tmdb?.discover!=='function'){
          discoveryCache.clear();return send(res,200,{status:'disabled',items:[]});
        }
        const key=JSON.stringify([cfg.revision,kind,mode]);
        const now=Date.now(), cached=discoveryCache.get(key);
        if(cached&&cached.expires>now)return send(res,200,cached.value);
        if(now-windowStart>=60000){tokens=60;windowStart=now;}
        if(!discoveryPending.has(key)){
          if(active>=8||tokens<=0)return send(res,429,{error:'rate_limited'});
          tokens--;active++;
          const task=(async()=>{
            try {
              const items=await adapters.tmdb.discover(kind,mode);
              const latest=await getConfig();
              if(latest.revision!==cfg.revision||!providerEnabled(latest,'tmdb'))return {status:'disabled',items:[]};
              const value={status:'ready',source:'tmdb',items};
              const ttl=Math.max(0,Math.min(3600000,Number(cfg.cacheTtlMs)||0));
              if(ttl){while(discoveryCache.size>=12)discoveryCache.delete(discoveryCache.keys().next().value);
                discoveryCache.set(key,{value,expires:Date.now()+ttl});}
              return value;
            } finally {active--;discoveryPending.delete(key);}
          })();
          discoveryPending.set(key,task);
        }
        return send(res,200,await discoveryPending.get(key));
      }
      if(path!=='/api/metadata/v1/resolve')return send(res,404,{error:'not_found'});
      if(req.method!=='POST')return send(res,405,{error:'method_not_allowed'});
      if(!String(req.headers['content-type']??'').startsWith('application/json'))return send(res,415,{error:'unsupported_media'});
      const now=Date.now();
      if(now-windowStart>=60000){tokens=60;windowStart=now;}
      if(active>=8||tokens<=0)return send(res,429,{error:'rate_limited'});
      tokens--;active++;
      try {
        let size=0;const chunks=[];
        for await(const chunk of req){
          size+=chunk.length;
          if(size>4096){send(res,413,{error:'too_large'});return;}
          chunks.push(chunk);
        }
        let input;
        try {input=JSON.parse(Buffer.concat(chunks));}
        catch{return send(res,400,{error:'invalid_json'});}
        if(!input||typeof input!=='object'||Array.isArray(input)||
           Object.keys(input).some(k=>!['kind','title','year','imdbId','tmdbId','locale'].includes(k)))
          return send(res,400,{error:'invalid_fields'});
        let identity;
        try{identity=contentIdentity(input);}catch{return send(res,400,{error:'invalid_identity'});}
        return send(res,200,await resolver.resolve(identity));
      } finally {active--;}
    } catch {if(!res.headersSent)send(res,503,{error:'metadata_unavailable'});}
  });
}
