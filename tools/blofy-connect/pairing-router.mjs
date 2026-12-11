
export function makeRouter(broker, gatewaySecret, equal) {
  if(typeof gatewaySecret!=="string"||gatewaySecret.length<48)throw Error("gateway_secret_required");
  const result=(status,body)=>({status,body});
  const fail=(status,error)=>result(status,{ok:false,error});
  const success=body=>result(200,{ok:true,...body});
  const validToken=t=>typeof t==="string"&&/^[a-f0-9]{64}$/.test(t);
  const routes=new Set(["/tv/create","/tv/status","/tv/approve","/tv/take","/tv/revoke","/tv/results","/phone/claim","/phone/status","/phone/send","/phone/results","/phone/revoke"]);
  return function route({method,path,headers,body}){
    if(method!=="POST")return fail(405,"method_not_allowed");
    if(!routes.has(path))return fail(404,"not_found");
    if(!equal(headers["x-blofy-gateway-secret"],gatewaySecret))return fail(403,"gateway_required");
    // The gateway, not the browser, must construct these headers. A TV
    // actor is the validated installation identity even before sign-in.
    const actor=headers["x-blofy-verified-actor"];
    const role=headers["x-blofy-verified-role"];
    if(!validToken(actor)||role!==(path.startsWith("/tv/")?"tv":"phone"))return fail(403,"identity_required");
    if(!body||typeof body!=="object"||Array.isArray(body))return fail(400,"invalid_request");
    const exact=(...keys)=>Object.keys(body).every(k=>keys.includes(k));
    try{
      broker.limit("api:"+actor,role==="tv"?240:120);
      if(path==="/tv/create"){
        if(!exact("mode"))return fail(400,"invalid_request");
        return success(broker.create(body.mode,actor));
      }
      if(path==="/phone/claim"){
        if(!exact("code","qrToken")||Boolean(body.code)===Boolean(body.qrToken)||
           (body.code&&!/^[0-9]{6}$/.test(body.code))||
           (body.qrToken&&!validToken(body.qrToken)))return fail(400,"invalid_request");
        return success(broker.claim(body,actor));
      }
      const token=body.token;
      if(!validToken(token))return fail(401,"invalid_session");
      if(role==="tv"){
        if(broker.owner(token).clientKey!==actor)return fail(403,"wrong_owner");
        if(path==="/tv/status"&&exact("token"))return success(broker.statusOwner(token));
        if(path==="/tv/approve"&&exact("token","allow")&&typeof body.allow==="boolean")return success(broker.approve(token,body.allow));
        if(path==="/tv/take"&&exact("token"))return success({command:broker.take(token)});
        if(path==="/tv/revoke"&&exact("token"))return success(broker.revoke(token));
        if(path==="/tv/results"&&exact("token","seq","items"))return success(broker.publish(token,body.seq,body.items));
      }else{
        if(broker.phone(token).phoneActor!==actor)return fail(403,"wrong_owner");
        if(path==="/phone/results"&&exact("token"))return success(broker.results(token));
        if(path==="/phone/revoke"&&exact("token")){broker.remove(broker.phone(token));return success({revoked:true})}
        if(path==="/phone/status"&&exact("token"))return success(broker.statusPhone(token));
        if(path==="/phone/send"&&exact("token","message"))return success(broker.send(token,body.message));
      }
      return fail(400,"invalid_request");
    }catch(e){
      const allowed={invalid_session:401,approval_required:409,pairing_unavailable:409,no_pending_request:409,activation_already_submitted:409,rate_limited:429,busy:503,queue_full:429,invalid_mode:400,invalid_command:400,invalid_results:400};
      const k=e?.message;
      return Object.hasOwn(allowed,k)?fail(allowed[k],k):fail(500,"internal_error");
    }
  };
}
