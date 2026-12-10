// Isolated TVmaze public-data adapter. No user credentials or playlist data.
// Integrate with the existing metadata gateway only after the release/license gate.
const origin = 'https://api.tvmaze.com';
const cache = new Map();
let queue = Promise.resolve(), last = 0, blockedUntil = 0;
const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
const str = (v, n=200) => typeof v === 'string' && v.trim() ? v.trim().slice(0,n) : null;
const rating = v => typeof v === 'number' && v > 0 && v <= 10 ? v : null;
const integer = v => Number.isInteger(v) && v >= 0 ? v : null;
function url(v, host, prefix) {
  try { const u=new URL(v); return u.protocol==='https:' && u.hostname===host && !u.username && !u.password && !u.port && u.pathname.startsWith(prefix) ? u.href : null; } catch { return null; }
}
function get(path) {
  const run=async()=>{
    if(Date.now()<blockedUntil) return null;
    await wait(Math.max(0, 650-(Date.now()-last)));
    last=Date.now();
    const r=await fetch(origin+path,{redirect:'manual',signal:AbortSignal.timeout(8000),headers:{'Accept':'application/json','User-Agent':'BLOFY Metadata/1.0'}});
    if(r.status===429){blockedUntil=Date.now()+Math.max(10,Math.min(900,Number(r.headers.get('retry-after'))||30))*1000;return null;}
    if(r.status===301 && path.startsWith('/lookup/shows?')){
      const loc=new URL(r.headers.get('location'),origin);
      if(loc.origin!==origin || !/^\/shows\/\d+$/.test(loc.pathname))return null;
      await wait(650);last=Date.now();
      const next=await fetch(loc.href,{redirect:'error',signal:AbortSignal.timeout(8000),headers:{'Accept':'application/json','User-Agent':'BLOFY Metadata/1.0'}});
      if(!next.ok)return null;
      return next.json();
    }
    if(!r.ok)return null;
    return r.json();
  };
  const p=queue.then(run,run);queue=p.catch(()=>null);return p.catch(()=>null);
}
function cached(key,fn) {
  const now=Date.now();const hit=cache.get(key);
  if(hit&&hit.until>now)return hit.promise;
  const entry={until:now+3600000,promise:null};
  entry.promise=Promise.resolve().then(fn).then(v=>{if(!v&&cache.get(key)===entry)cache.delete(key);return v;});
  cache.set(key,entry);while(cache.size>128)cache.delete(cache.keys().next().value);return entry.promise;
}
export async function tvmazeSeason(imdbId,season) {
  if(!/^tt\d{7,12}$/.test(imdbId)||!Number.isInteger(season)||season<1||season>500)return null;
  const show=await cached('show:'+imdbId,()=>get('/lookup/shows?imdb='+encodeURIComponent(imdbId)));
  if(!show||show.externals?.imdb!==imdbId||!Number.isInteger(show.id)||show.id<=0)return null;
  const source=url(show.url,'www.tvmaze.com','/shows/'+show.id+'/');if(!source)return null;
  const all=await cached('episodes:'+show.id,()=>get('/shows/'+show.id+'/episodes'));
  if(!Array.isArray(all))return null;
  const episodes=all.filter(e=>e.season===season&&Number.isInteger(e.number)&&e.number>0&&e.type==='regular').slice(0,500).map(e=>({
    episode:e.number,rating:rating(e.rating?.average),title:str(e.name),runtimeMinutes:integer(e.runtime),airDate:str(e.airdate,10),airStamp:str(e.airstamp,40),
    stillUrl:url(e.image?.medium,'static.tvmaze.com','/uploads/images/'),sourceUrl:url(e.url,'www.tvmaze.com','/episodes/'),tvmazeEpisodeId:integer(e.id)
  }));
  return {status:'ready',source:'tvmaze',data:{imdbId,season,tvmazeId:show.id,
    attribution:{name:'TVmaze',license:'CC BY-SA 4.0',url:source},
    status:str(show.status,80),premiered:str(show.premiered,10),ended:str(show.ended,10),runtimeMinutes:integer(show.averageRuntime??show.runtime),
    language:str(show.language,80),network:str(show.network?.name??show.webChannel?.name,120),
    nextEpisodeId:integer(Number(show._links?.nextepisode?.href?.split('/').pop())),episodes}};
}
