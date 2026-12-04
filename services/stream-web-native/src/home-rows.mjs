// Derive additional shelves from authenticated, bounded catalog samples only.
// No claim that the sample represents the full provider library.
export function nativeHomeRows(movies,series,categories=[],history=[]){
 const pool=[...movies,...series],categoryMap=new Map(categories.map(c=>[String(c.category_id),String(c.category_name||"")]));
 const genre=(item)=>[item.genre,categoryMap.get(item.categoryId)].filter(Boolean).join(" ");
 const recent=history.filter(x=>x.kind==="movie"||x.kind==="series");
 const watched=new Set(recent.map(x=>x.kind+":"+x.id));
 const affinities=new Set(pool.filter(x=>watched.has(x.kind+":"+x.id)&&x.categoryId).map(x=>x.categoryId));
 const match=(re)=>movies.filter(x=>re.test(genre(x))).slice(0,20);
 return {
  recommended:movies.filter(x=>affinities.has(x.categoryId)&&!watched.has(x.kind+":"+x.id)).slice(0,20),
  action:match(/\baction\b|أكشن|اكشن|حركة/i),
  comedy:match(/\bcomedy\b|كوميديا|كوميدي/i),
  drama:match(/\bdrama\b|دراما/i),
  rated:pool.filter(x=>Number(x.rating)>0&&Number(x.rating)<=10).sort((a,b)=>Number(b.rating)-Number(a.rating)).slice(0,24),
  uhd:pool.filter(x=>/(?:\b4k\b|\buhd\b|\b2160p?\b|\bhdr\b)/i.test(x.title+" "+genre(x))).slice(0,20)
 };
}

 
// Hydrate only visible recent entries using authenticated details; never persist
// source artwork URLs. Old episode history without a parent ID is left intact.
export function resumeDetailsKey(row){
 if(row?.kind==="movie"&&/^[1-9][0-9]{0,14}$/.test(String(row.id)))return ["movie",String(row.id)];
 if(row?.kind==="series"&&/^[1-9][0-9]{0,14}$/.test(String(row.seriesId||"")))return ["series",String(row.seriesId)];
 return null;
}
export function castEntries(info){
 const raw=info?.cast||info?.actors||[];
 const input=Array.isArray(raw)?raw:typeof raw==="string"?raw.split(/[,،;؛|\r\n]+/):[];
 const seen=new Set(),result=[];
 for(const value of input.slice(0,80)){
  const name=String(typeof value==="string"?value:value?.name||"").trim().slice(0,160);
  if(!name||seen.has(name.toLowerCase()))continue;
  seen.add(name.toLowerCase());result.push({name,photo:typeof value==="object"&&value?(value.profile_path||value.profile_url||value.photo||""):""});
  if(result.length>=40)break;
 }
 return result;
}
