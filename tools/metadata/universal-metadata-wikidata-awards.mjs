// Optional source-only adapter. Explicit opt-in; no title searches, scraping,
// account credentials or requests from poster grids. Wikidata structured data: CC0.
const endpoint='https://query.wikidata.org/sparql';
const cache=new Map(), pending=new Map();
let nextAt=0, blockedUntil=0;
export async function wikidataAwards(kind,id,{fetchImpl=fetch,now=Date.now}={}){
  if(process.env.BLOFY_WIKIDATA_AWARDS_ENABLED!=='1')return {status:'disabled'};
  if(!['movie','series'].includes(kind)||!Number.isSafeInteger(id)||id<=0||id>2147483647)
    return {status:'invalid_identity'};
  const contact=process.env.BLOFY_WIKIDATA_CONTACT;
  if(!contact||!/^https:\/\/[^\s]+$/.test(contact))return {status:'disabled'};
  const key=kind+':'+id;
  const saved=cache.get(key);
  if(saved&&saved.expires>now())return saved.value;
  if(pending.has(key))return pending.get(key);
  if(pending.size>0||now()<Math.max(nextAt,blockedUntil))return {status:'busy'};
  nextAt=now()+3000;
  const property=kind==='movie'?'P4947':'P4983';
  const query=`SELECT DISTINCT ?work ?award ?awardLabel ?won ?date WHERE {
    ?work wdt:${property} "${id}" .
    OPTIONAL {
      { ?work p:P166 ?statement . ?statement ps:P166 ?award . BIND(true AS ?won) }
      UNION
      { ?work p:P1411 ?statement . ?statement ps:P1411 ?award . BIND(false AS ?won) }
      FILTER NOT EXISTS { ?statement wikibase:rank wikibase:DeprecatedRank }
      OPTIONAL { ?statement pq:P585 ?date }
    }
    SERVICE wikibase:label { bd:serviceParam wikibase:language "ar,en". }
  } LIMIT 81`;
  const work=(async()=>{
    try{
      const url=new URL(endpoint);url.searchParams.set('query',query);url.searchParams.set('format','json');
      const res=await fetchImpl(url,{headers:{accept:'application/sparql-results+json',
        'user-agent':'BLOFY-Metadata/1.0 ('+contact+')'},signal:AbortSignal.timeout(4000),redirect:'error'});
      if(res.status===429||res.status===503){
        const retry=Number(res.headers.get('retry-after'));
        blockedUntil=now()+Math.max(60000,Math.min(3600000,Number.isFinite(retry)?retry*1000:60000));
        return {status:'unavailable'};
      }
      if(!res.ok)return {status:'unavailable'};
      const raw=await res.text();if(Buffer.byteLength(raw)>256000)return {status:'unavailable'};
      const rows=JSON.parse(raw)?.results?.bindings;
      if(!Array.isArray(rows))return {status:'unavailable'};
      const ids=[...new Set(rows.map(r=>r.work?.value).filter(Boolean))];
      if(ids.length!==1||!/^https?:\/\/www\.wikidata\.org\/entity\/Q\d+$/.test(ids[0]))
        return {status:'not_matched'};
      const awards=[];
      for(const r of rows.slice(0,80)){
        const name=r.awardLabel?.value?.trim();
        const award=r.award?.value;
        if(!name||/^Q\d+$/.test(name)||!/^https?:\/\/www\.wikidata\.org\/entity\/Q\d+$/.test(award??''))continue;
        if(!['true','false','1','0'].includes(r.won?.value))continue;
        const year=Number(r.date?.value?.slice(0,4));
        const won=['true','1'].includes(r.won.value);
        awards.push({name:name.slice(0,160),year:Number.isInteger(year)&&year>=1888&&year<=2100?year:null,won,award});
      }
      const unique=new Map();
      for(const entry of awards){
        const k=entry.award+':'+entry.year;
        if(!unique.has(k)||entry.won)unique.set(k,entry);
      }
      const value={status:'ready',source:'wikidata',data:{tmdbId:id,kind,
        awards:[...unique.values()].slice(0,40).map(({award,...record})=>record)}};
      while(cache.size>=2048)cache.delete(cache.keys().next().value);
      cache.set(key,{value,expires:now()+86400000});return value;
    }catch{return {status:'unavailable'};}
  })();
  pending.set(key,work);
  try{return await work;}finally{pending.delete(key);}
}
