// Build a central candidate from an audited gateway source. Never install it,
// restart a service, open a database connection or modify the source file.
import {readFile,writeFile,mkdir,copyFile} from 'node:fs/promises';
import {createHash} from 'node:crypto';
import {resolve,join} from 'node:path';
import {fileURLToPath} from 'node:url';
const [source,out]=process.argv.slice(2);
if(!source||!out||resolve(source)===resolve(out))throw Error('usage: node prepare-central-page.mjs ORIGINAL_GATEWAY NEW_QA_DIRECTORY');
const original=await readFile(source,'utf8');
const expected='175b46a155bd95910fd7000b6772ccad6b057a54dc016666f1694f48da9a4f4d';
if(createHash('sha256').update(original).digest('hex')!==expected)throw Error('gateway_source_changed_review_required');
const marker="  if(action==='get_blofy_catalog_version'){";
if(original.split(marker).length!==2)throw Error('gateway_route_marker_missing');
const route=`  if(action==='get_blofy_web_catalog_page'){
    // Private bearer only; use the existing account, source and merchant ACL.
    if(process.env.BLOFY_WEB_CENTRAL_PAGE_QA!=='1')return json(res,501,{error:'catalog_page_not_enabled'});
    if(!bearerAccount||username||password)return json(res,401,{error:'activation_required'});
    let page;
    try{page=centralPageRequest(url.searchParams)}
    catch{return json(res,400,{error:'invalid_catalog_page'})}
    const source=account.source_id||null;
    try{
      await ensureCategoryMaps(page.kind,source);
      const filter=await categoryFilter(page.kind,page.category,source);
      await ensureItemMaps(page.kind,source);
      const hidden=await distributorCatalog.hiddenIds(distributorScope,page.kind);
      if(distributorScope&&!(hidden instanceof Set))return json(res,503,{error:'catalog_visibility_unknown'});
      if(res.destroyed||res.writableEnded)return;
      const result=await readCentralCatalogPage(pool,{...page,sourceId:source,filter,hiddenIds:hidden??null},{format:formatGatewayItem});
      if(res.destroyed||res.writableEnded)return;
      const renewed=await authenticateAppBearer(req);
      if(!renewed||renewed.id!==account.id||String(renewed.source_id||'')!==String(source||''))return json(res,401,{error:'activation_required'});
      const currentScope=await distributorCatalog.forAccount(renewed);
      // Recompute visibility before delivery; changes discard the page.
      if(JSON.stringify(currentScope??null)!==JSON.stringify(distributorScope??null))return json(res,409,{error:'catalog_authority_changed'});
      const currentHidden=await distributorCatalog.hiddenIds(currentScope,page.kind);
      if(currentScope&&!(currentHidden instanceof Set))return json(res,503,{error:'catalog_visibility_unknown'});
      const before=hidden??new Set(),after=currentHidden??new Set();
      if(before.size!==after.size||[...before].some(id=>!after.has(id)))return json(res,409,{error:'catalog_authority_changed'});
      return json(res,200,result);
    }catch(error){
      if(!res.destroyed&&!res.writableEnded)return json(res,error?.status===404?404:503,{error:'catalog_page_unavailable'});
    }
    return;
  }
`;
const candidate="import {centralPageRequest,readCentralCatalogPage} from './central-page.mjs';\n"+original.replace(marker,route+marker);
await mkdir(out,{recursive:false});
await writeFile(join(out,'xtream-gateway-hook.mjs'),candidate,{flag:'wx'});
await copyFile(fileURLToPath(new URL('./central-page.mjs',import.meta.url)),join(out,'central-page.mjs'));
await writeFile(join(out,'manifest.json'),JSON.stringify({originalSha256:expected,candidateSha256:createHash('sha256').update(candidate).digest('hex'),productionChanged:false,requiredFlag:'BLOFY_WEB_CENTRAL_PAGE_QA=1',sqlVerified:false},null,2),{flag:'wx'});
console.log('QA candidate only; no service changes.');
