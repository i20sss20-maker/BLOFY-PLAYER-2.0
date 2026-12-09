// Separate attributed, opt-in TVmaze dataset. Never mix it into IMDb/TMDB scores.
const BASE = 'https://api.tvmaze.com';
const ID = /^tt[0-9]{7,12}$/;
const MAX_BYTES = 512 * 1024;
export function validTvmazeInput(input) {
  return input?.action === 'tvmazeSeries' && typeof input.imdbId === 'string' && ID.test(input.imdbId)
    && Object.keys(input).every(key => ['action','imdbId'].includes(key));
}
const str = (v, n=160) => typeof v === 'string' ? v.trim().slice(0,n) || null : null;
const date = v => typeof v === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v) ? v : null;
const num = v => Number.isSafeInteger(v) && v >= 0 ? v : null;
async function json(response) {
  if (!response.ok || !response.body) return null;
  const reader = response.body.getReader(), chunks = [];
  let count = 0;
  try {
    for (;;) {
      const {done,value} = await reader.read();
      if(done) break;
      count += value.byteLength;
      if(count > MAX_BYTES) return null;
      chunks.push(Buffer.from(value));
    }
    return JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } finally { await reader.cancel().catch(()=>{}); }
}
export function createTvmazeResolver({enabled=false, fetchImpl=fetch, now=Date.now}={}) {
  const cache=new Map(), pending=new Map();
  let nextRequest=0, blockedUntil=0;
  const ready = (id,data) => ({status:'ready',source:'tvmaze',data:{imdbId:id,...data}});
  async function get(path) {
    const time=now();
    if(time < blockedUntil) return null;
    const wait = Math.max(0,nextRequest-time);
    if(wait > 2000) return null;
    nextRequest = Math.max(nextRequest,time)+750;
    if(wait) await new Promise(resolve=>setTimeout(resolve,wait));
    const url=new URL(path,BASE);
    if(url.origin!==BASE) return null;
    const options={headers:{Accept:'application/json','User-Agent':'BLOFY-Metadata/58'},redirect:'manual',signal:AbortSignal.timeout(3500)};
    let response=await fetchImpl(url,options);
    if([301,302,307,308].includes(response.status)) {
      const location=response.headers.get('location');
      await response.body?.cancel().catch(()=>{});
      if(!location) return null;
      const next=new URL(location,url);
      if(next.origin!==BASE || !/^\/shows\/\d+$/.test(next.pathname) || next.search || next.hash || next.username || next.password) return null;
      response=await fetchImpl(next,options);
    }
    if(response.status===429) blockedUntil=now()+60000;
    if(!response.ok) { await response.body?.cancel().catch(()=>{}); return null; }
    return json(response);
  }
  return async input => {
    if(!validTvmazeInput(input)) return {status:'invalid'};
    if(!enabled) return {status:'disabled'};
    const id=input.imdbId, hit=cache.get(id);
    if(hit?.expires>now()) return hit.result;
    if(pending.has(id)) return pending.get(id);
    if(pending.size>=2 || now()<blockedUntil) return {status:'unavailable'};
    const work=(async()=>{
      try {
        const show=await get('/lookup/shows?imdb='+encodeURIComponent(id));
        if(!show || show.externals?.imdb!==id || !Number.isSafeInteger(show.id) || show.id<=0)
          return {status:'unavailable'};
        const url=new URL(String(show.url||''));
        if(url.origin!=='https://www.tvmaze.com' || !url.pathname.startsWith('/shows/'+show.id+'/'))
          return {status:'unavailable'};
        const result=ready(id,{
          tvmazeId:show.id, title:str(show.name), status:str(show.status,80), premiered:date(show.premiered),
          ended:date(show.ended), runtimeMinutes:num(show.averageRuntime??show.runtime),
          attribution:{name:'TVmaze',url:url.href,license:'CC BY-SA 4.0',licenseUrl:'https://creativecommons.org/licenses/by-sa/4.0/'}
        });
        while(cache.size>=256) cache.delete(cache.keys().next().value);
        cache.set(id,{result,expires:now()+3600000});
        return result;
      } catch { return {status:'unavailable'}; }
    })();
    pending.set(id,work);
    try{return await work;} finally{pending.delete(id);}
  };
}
export const tvmazeSeries = createTvmazeResolver({enabled:process.env.BLOFY_TVMAZE_ENABLED==='1'});
