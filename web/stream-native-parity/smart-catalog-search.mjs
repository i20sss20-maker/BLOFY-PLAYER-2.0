// Shared search ranking for the streamed catalog. Compile the query once per request.
export function normalizeSearch(text){
 return String(text??'').toLowerCase().normalize('NFKD')
  .replace(/[\u0300-\u036f\u064b-\u065f\u0670\u0640]/g,'')
  .replace(/[إأآٱ]/g,'ا').replace(/ى/g,'ي').replace(/ؤ/g,'و').replace(/ئ/g,'ي').replace(/ة/g,'ه')
  .replace(/[٠-٩]/g,c=>String(c.charCodeAt(0)-1632)).replace(/[۰-۹]/g,c=>String(c.charCodeAt(0)-1776))
  .replace(/[^\p{L}\p{N}]+/gu,' ').trim().replace(/\s+/g,' ');
}
function near(a,b){
 if(a===b)return true;
 if(a.length<5||b.length<4||Math.abs(a.length-b.length)>1||a.length>64||b.length>64)return false;
 if(a.length===b.length){
  let first=-1,second=-1;
  for(let i=0;i<a.length;i++)if(a[i]!==b[i]){if(first<0)first=i;else if(second<0)second=i;else return false}
  return second<0||(second===first+1&&a[first]===b[second]&&a[second]===b[first]);
 }
 if(a.length>b.length)[a,b]=[b,a];
 let i=0,j=0,skips=0;
 while(i<a.length&&j<b.length){if(a[i]===b[j]){i++;j++}else if(++skips>1)return false;else j++}
 return true;
}
const fields=['name','title','original_name','original_title','name_ar','name_en','title_ar','title_en'];
const meta=['cast','actors','director','directors','year','release_year','release_date','releasedate'];
function values(x){return typeof x==='string'||typeof x==='number'?[x]:Array.isArray(x)?x.slice(0,32).flatMap(v=>typeof v==='object'&&v?[v.name||'']:typeof v==='string'?[v]:[]):[]}
export function compileCatalogSearch(raw){
 const q=normalizeSearch(raw).slice(0,75).trim(),words=q.split(' ').filter(Boolean),compact=q.replace(/ /g,'');
 if(!words.length)return ()=>0;
 return item=>{
  if(!item||typeof item!=='object')return 0;
  const names=fields.flatMap(k=>values(item[k])).map(normalizeSearch).filter(Boolean);
  let best=0;
  for(const name of names){
   if(name===q||name.replace(/ /g,'')===compact)return 5;
   if(name.startsWith(q+' '))best=Math.max(best,4);
   else if((' '+name+' ').includes(' '+q+' '))best=Math.max(best,3);
   else if(name.includes(q)||name.replace(/ /g,'').includes(compact)||words.every(w=>name.includes(w)))best=Math.max(best,2);
   else if(words.every(w=>name.split(' ').some(t=>near(w,t))))best=Math.max(best,1);
  }
  if(best>=2)return best;
  const info=item.info&&typeof item.info==='object'?item.info:{};
  const extras=meta.flatMap(k=>[...values(item[k]),...values(info[k])]).map(normalizeSearch).filter(Boolean);
  const combined=[...names,...extras].join(' ');
  if(extras.length&&words.every(w=>combined.includes(w)))return 2;
  return best;
 };
}
