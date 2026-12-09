// Staging-only server adapter. Never ship provider credentials in the Android app.
const BASE = 'https://api.football-data.org/v4/matches';
const DAY = /^\d{4}-\d{2}-\d{2}$/;
const STATUS = new Set(['SCHEDULED','TIMED','IN_PLAY','PAUSED','FINISHED','POSTPONED','SUSPENDED','CANCELLED','AWARDED']);
const string = (v, max=120) => typeof v === 'string' ? v.trim().slice(0,max) : '';
const score = v => Number.isSafeInteger(v) && v >= 0 ? v : null;
function day(v) { return typeof v === 'string' && DAY.test(v) && Number.isFinite(Date.parse(v+'T00:00:00Z')) && new Date(v+'T00:00:00Z').toISOString().slice(0,10)===v; }
export function normalizeMatches(payload) {
  if (!Array.isArray(payload?.matches)) throw Error('invalid_provider_response');
  return payload.matches.slice(0,150).flatMap(m => {
    if (!m || !Number.isSafeInteger(m.id) || !STATUS.has(m.status) || typeof m.utcDate!=='string' || !Number.isFinite(Date.parse(m.utcDate))) return [];
    const home=string(m.homeTeam?.name), away=string(m.awayTeam?.name);
    if (!home || !away) return [];
    const hasResult=['IN_PLAY','PAUSED','FINISHED','AWARDED','SUSPENDED'].includes(m.status);
    return [{id:String(m.id), competition:string(m.competition?.name), startUtc:new Date(m.utcDate).toISOString(), status:m.status, home, away, homeScore:hasResult?score(m.score?.fullTime?.home):null, awayScore:hasResult?score(m.score?.fullTime?.away):null}];
  });
}
export function createFootballResults({token='',enabled=false,fetchImpl=globalThis.fetch,now=Date.now,ttlMs=300_000}={}) {
  const cache=new Map(), pending=new Map();
  let lastAttempt = -Infinity;
  const safeTtl=Math.max(60_000,Math.min(ttlMs,900_000));
  const info={source:'Football-Data.org API',freshness:'may_be_delayed'};
  const result=(status,matches=[],fetchedAt=null)=>({status,...info,matches,fetchedAt});
  return async function get(dateFrom,dateTo=dateFrom) {
    if (!day(dateFrom)||!day(dateTo)||Date.parse(dateTo)<Date.parse(dateFrom)||Date.parse(dateTo)-Date.parse(dateFrom)>2*86400000) return result('invalid_date');
    if (!enabled || !token.trim()) return result('disabled');
    const key=dateFrom+'_'+dateTo, cached=cache.get(key), stamp=now();
    if (cached&&stamp-cached.at<safeTtl) return result('ok',cached.matches,new Date(cached.at).toISOString());
    if(pending.has(key))return pending.get(key);
    // Global throttling protects the 10 requests/minute free tier even across dates.
    if(pending.size>=1 || stamp-lastAttempt<10_000) return cached&&stamp-cached.at<3600000?result('stale',cached.matches,new Date(cached.at).toISOString()):result('temporarily_unavailable');
    lastAttempt=stamp;
    const work=(async()=>{
      try {
        const url=new URL(BASE);
        if(dateFrom===dateTo) url.searchParams.set('date',dateFrom);
        else { url.searchParams.set('dateFrom',dateFrom); url.searchParams.set('dateTo',new Date(Date.parse(dateTo)+86400000).toISOString().slice(0,10)); }
        const r=await fetchImpl(url,{headers:{'X-Auth-Token':token,Accept:'application/json'},redirect:'error',signal:AbortSignal.timeout(5000)});
        if(!r.ok)throw Error('provider_unavailable');
        const matches=normalizeMatches(await r.json()), at=now();
        cache.set(key,{matches,at});while(cache.size>16)cache.delete(cache.keys().next().value);
        return result('ok',matches,new Date(at).toISOString());
      }catch{
        const at=now();return cached&&at-cached.at<3600000?result('stale',cached.matches,new Date(cached.at).toISOString()):result('temporarily_unavailable');
      }
    })(); pending.set(key,work);try{return await work}finally{pending.delete(key)};
  };
}

// Only the server's current UTC date is exposed through the public metadata action.
const currentResults=createFootballResults({enabled:process.env.BLOFY_FOOTBALL_RESULTS_ENABLED==='true',token:process.env.BLOFY_FOOTBALL_DATA_TOKEN||''});
export async function todayFootballResults() {
  const date=new Date().toISOString().slice(0,10);
  const data=await currentResults(date);
  if(data.status!=='ok'&&data.status!=='stale')return {status:data.status,source:'football-data.org'};
  return {status:'ready',source:'football-data.org',data:{...data,date}};
}
