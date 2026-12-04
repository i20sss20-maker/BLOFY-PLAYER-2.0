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
