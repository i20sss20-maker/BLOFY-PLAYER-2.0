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