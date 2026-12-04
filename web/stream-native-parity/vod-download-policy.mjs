// Browser VOD download policy. Only authenticated, explicitly enabled,
// single-file movie/episode transfers. Never offer LIVE or HLS segment downloads.
export function vodDownloadPath(kind,id,extension){
 const type=String(kind||''),number=String(id||''),ext=String(extension||'').toLowerCase();
 if(!['movie','series'].includes(type)||!/^[1-9][0-9]{0,14}$/.test(number)||
    !['mp4','mkv','avi','mov','ts'].includes(ext))return null;
 return '/api/download/'+type+'/'+number+'.'+ext;
}
export function downloadableResponse(status,contentType,contentRange=null,contentLength=null){
 const type=String(contentType||'').split(';')[0].trim().toLowerCase();
 if(!['application/octet-stream','video/mp4','video/x-matroska','video/matroska','video/x-msvideo','video/quicktime','video/mp2t'].includes(type))return false;
 if(status===200)return contentRange===null;
 if(status!==206)return false;
 // A 206 is safe as a complete attachment ONLY if it covers every byte.
 const m=/^bytes 0-([0-9]{1,15})\/([1-9][0-9]{0,14})$/.exec(String(contentRange||''));
 if(!m||!/^[1-9][0-9]{0,14}$/.test(String(contentLength||'')))return false;
 const last=Number(m[1]),total=Number(m[2]),length=Number(contentLength);
 return Number.isSafeInteger(last)&&Number.isSafeInteger(total)&&Number.isSafeInteger(length)&&last===total-1&&length===total;
}
export function attachmentFilename(kind,id,ext){
 const path=vodDownloadPath(kind,id,ext);
 if(!path)throw Error('invalid_download_asset');
 return 'BLOFY-STREAM-'+kind+'-'+id+'.'+ext;
}

// Resume only an open-ended byte range with a strong representation validator.
// Never append bytes from a different or unverified representation.
export function strongDownloadTag(value){
 return typeof value==='string'&&/^"[A-Za-z0-9_.:-]{1,128}"$/.test(value)?value:null;
}
export function parseDownloadResume(range,ifRange){
 if(range===null||range===undefined)return {ok:true,offset:0,tag:null};
 const m=/^bytes=([1-9][0-9]{0,14})-$/.exec(String(range));
 const tag=strongDownloadTag(ifRange);
 if(!m||!tag)return {ok:false};
 const offset=Number(m[1]);
 return Number.isSafeInteger(offset)?{ok:true,offset,tag}:{ok:false};
}
export function verifiedDownloadResume(status,mime,range,length,tag,resume){
 if(!resume||!resume.ok||!resume.offset||status!==206||strongDownloadTag(tag)!==resume.tag)return false;
 if(!downloadableResponse(200,mime))return false;
 const m=/^bytes ([1-9][0-9]{0,14})-([0-9]{1,15})\/([1-9][0-9]{0,14})$/.exec(String(range||''));
 if(!m||!/^[1-9][0-9]{0,14}$/.test(String(length||'')))return false;
 const start=Number(m[1]),end=Number(m[2]),total=Number(m[3]),size=Number(length);
 return [start,end,total,size].every(Number.isSafeInteger)&&start===resume.offset&&end===total-1&&end>=start&&size===total-start;
}
