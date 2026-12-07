// TMDB v3 adapter. Credentials are server environment only. No external playback.
const origin='https://api.themoviedb.org/3';
const image=(path,size)=>typeof path==='string'&&/^\/[A-Za-z0-9_.-]+$/.test(path)?'https://image.tmdb.org/t/p/'+size+path:null;
const str=(v,max=200)=>typeof v==='string'?v.trim().slice(0,max):null;
const year=s=>typeof s==='string'&&/^\d{4}-/.test(s)?Number(s.slice(0,4)):null;
const score=v=>typeof v==='number'&&Number.isFinite(v)&&v>=0&&v<=10?v:null;
export function createTmdbAdapter({token=process.env.TMDB_READ_ACCESS_TOKEN,apiKey=process.env.TMDB_API_KEY,fetchImpl=fetch}={}) {
  async function get(path,params={},signal) {
    if(!token&&!apiKey)throw Error('tmdb_not_configured');
    const url=new URL(origin+path);
    for(const [k,v] of Object.entries(params))if(v!=null)url.searchParams.set(k,String(v));
    if(!token)url.searchParams.set('api_key',apiKey);
    const headers={accept:'application/json'};
    if(token)headers.authorization='Bearer '+token;
    const res=await fetchImpl(url,{headers,signal,redirect:'error'});
    if(!res.ok)throw Error('tmdb_unavailable');
    return res.json();
  }
  return {async discover(kind,mode) {
    const type=kind==='series'?'tv':'movie';
    const path=mode==='top_rated'?'/'+type+'/top_rated':'/trending/'+type+'/'+(mode==='daily'?'day':'week');
    const d=await get(path,{language:'ar-SA',page:1},AbortSignal.timeout(3500));
    return (d.results??[]).slice(0,20).map(x=>({
      kind,tmdbId:Number.isSafeInteger(x.id)?x.id:null,
      title:str(x.title??x.name),originalTitle:str(x.original_title??x.original_name),
      year:year(x.release_date??x.first_air_date),
      rating:score(x.vote_average),votes:Number.isSafeInteger(x.vote_count)?x.vote_count:null,
      posterUrl:image(x.poster_path,'w500')
    })).filter(x=>x.tmdbId&&x.title&&x.year);
  },async lookup(q) {
    const type=q.kind==='series'?'tv':'movie';
    const signal=AbortSignal.timeout(3700);
    let ids=[];
    if(q.tmdbId)ids=[q.tmdbId];
    else if(q.imdbId){
      const found=await get('/find/'+q.imdbId,{external_source:'imdb_id'},signal);
      ids=(found[type==='tv'?'tv_results':'movie_results']??[]).map(x=>x.id);
    }else if(q.title&&q.year){
      const search=await get('/search/'+type,{query:q.title,language:'en-US',include_adult:false,
        [type==='tv'?'first_air_date_year':'year']:q.year},signal);
      const items=(search.results??[]).filter(x=>year(x.release_date??x.first_air_date)===q.year);
      // Too many candidates is ambiguous: do not silently choose a subset.
      if(items.length>5)return [];
      ids=items.map(x=>x.id);
    }
    const result=await Promise.all([...new Set(ids)].filter(n=>Number.isSafeInteger(n)&&n>0).slice(0,5).map(async id=>{
      const d=await get('/'+type+'/'+id,{language:'ar-SA',append_to_response:'credits,external_ids,alternative_titles'},signal);
      const aliases=[d.original_title,d.original_name,d.title,d.name,...(d.alternative_titles?.titles??d.alternative_titles?.results??[]).map(x=>x.title)].filter(x=>typeof x==='string');
      const date=d.release_date??d.first_air_date;
      return {kind:q.kind,title:d.title??d.name,aliases,year:year(date),tmdbId:id,imdbId:d.external_ids?.imdb_id??d.imdb_id,
        metadata:{rating:score(d.vote_average),votes:Number.isSafeInteger(d.vote_count)?d.vote_count:null,overview:str(d.overview,5500),
          releaseDate:str(date,20),runtimeMinutes:d.runtime??d.episode_run_time?.[0]??null,
          genres:(d.genres??[]).slice(0,30).map(x=>str(x.name,100)).filter(Boolean),
          posterUrl:image(d.poster_path,'w500'),backdropUrl:image(d.backdrop_path,'w1280'),
          cast:(d.credits?.cast??[]).slice(0,24).map(x=>({id:x.id,name:str(x.name,120),character:str(x.character,120),profileUrl:image(x.profile_path,'w185')})),
          crew:(d.credits?.crew??[]).filter(x=>['Director','Writer','Screenplay','Creator'].includes(x.job)).slice(0,16).map(x=>({name:str(x.name,120),job:str(x.job,80),profileUrl:image(x.profile_path,'w185')}))
        }};
    }));
    return result;
  }};
}
