// Metadata-only core. No playlist credentials, streaming URLs or media transport.
const norm = s => String(s ?? '').normalize('NFKC').toLowerCase()
  .replace(/[\p{P}\p{S}]+/gu, ' ').replace(/\s+/gu, ' ').trim();
const yearOf = y => Number.isInteger(y) && y >= 1888 && y <= 2100 ? y : null;
const imdbOf = s => /^tt\d{7,12}$/.test(String(s ?? '')) ? String(s) : null;
const tmdbOf = n => Number.isSafeInteger(n) && n > 0 ? n : null;
export function contentIdentity(input) {
  if (!input || !['movie','series'].includes(input.kind)) throw new TypeError('invalid_kind');
  const title = typeof input.title === 'string' ? input.title.trim().slice(0, 200) : '';
  const identity = {kind:input.kind,title,year:yearOf(input.year),imdbId:imdbOf(input.imdbId),tmdbId:tmdbOf(input.tmdbId)};
  if (!identity.title && !identity.imdbId && !identity.tmdbId) throw new TypeError('missing_identity');
  return identity;
}
export function chooseMatch(input, candidates) {
  const q=contentIdentity(input);
  const hits=[];
  for(const c of candidates ?? []) {
    if(!c || c.kind !== q.kind) continue;
    if(q.imdbId && imdbOf(c.imdbId) && q.imdbId !== c.imdbId) continue;
    if(q.tmdbId && tmdbOf(c.tmdbId) && q.tmdbId !== c.tmdbId) continue;
    if(q.year && yearOf(c.year) && q.year !== c.year) continue;
    const idMatch=Boolean((q.imdbId && q.imdbId===imdbOf(c.imdbId)) || (q.tmdbId && q.tmdbId===tmdbOf(c.tmdbId)));
    const titleMatch=Boolean(q.title && [c.title,...(Array.isArray(c.aliases)?c.aliases:[])].some(t=>norm(t)===norm(q.title)));
    const sameYear=Boolean(q.year && q.year===yearOf(c.year));
    const score=idMatch?100:(titleMatch&&sameYear?95:0);
    if(score) hits.push({candidate:c,score});
  }
  hits.sort((a,b)=>b.score-a.score);
  if(!hits.length || (hits[1] && hits[0].score===hits[1].score)) return null;
  return hits[0];
}
export function providerEnabled(config, name) {
  const p=config?.providers?.[name];
  return config?.enabled===true && p?.enabled===true && p?.commercialLicenseVerified===true;
}
export function createMetadataResolver({getConfig,adapters={},now=Date.now,maxEntries=2048}={}) {
  const cache=new Map(), pending=new Map();
  const limit=Math.max(1, Math.min(10000, Number(maxEntries)||2048));
  async function resolve(input) {
    const q=contentIdentity(input), config=await getConfig();
    const active=['imdb','tmdb'].filter(name=>providerEnabled(config,name) && typeof adapters[name]?.lookup==='function');
    if(!active.length) {cache.clear();return {status:'disabled',results:{}};}
    const key=JSON.stringify([config.revision??null,active,q]);
    const saved=cache.get(key);
    if(saved && saved.expires>now()) return saved.result;
    if(pending.has(key)) return pending.get(key);
    if(pending.size>=32) return {status:'busy',results:{}};
    const task=(async()=>{
      const results={}; let failures=0;
      await Promise.all(active.map(async name=>{
        try {
          const candidates=await adapters[name].lookup({...q});
          const match=chooseMatch(q,candidates);
          if(match) results[name]={confidence:match.score,metadata:match.candidate.metadata??{}};
        } catch {failures++;}
      }));
      // Never cache a response produced while licensing or enablement changed.
      const latest=await getConfig();
      if(latest.revision!==config.revision || active.some(n=>!providerEnabled(latest,n))) return {status:'disabled',results:{}};
      const result={status:Object.keys(results).length?'matched':failures?'unavailable':'not_matched',results};
      const ttl=Math.max(0,Math.min(86400000, Number(config.cacheTtlMs)||0));
      if(ttl && !failures) {
        while(cache.size>=limit) cache.delete(cache.keys().next().value);
        cache.set(key,{result,expires:now()+ttl});
      }
      return result;
    })();
    pending.set(key,task);
    try{return await task;}finally{pending.delete(key);}
  }
  return {resolve,clearCache:()=>cache.clear()};
}
