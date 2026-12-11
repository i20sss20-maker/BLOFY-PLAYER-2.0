import { createServer } from "node:http";
import { createHmac, randomBytes, timingSafeEqual } from "node:crypto";
import { readFile } from "node:fs/promises";
import { createBroker } from "./pairing-broker.mjs";
import { makeRouter } from "./pairing-router.mjs";
import { makeEdge } from "./pairing-edge.mjs";

// Candidate single-process service. No existing service, database, or gateway
// is modified. Deploy only behind an independently configured trusted TLS proxy.
const origin=process.env.BLOFY_CONNECT_ORIGIN||"https://blofyplayer.com";
const edgeSecret=process.env.BLOFY_CONNECT_EDGE_SECRET;
const cookieKey=process.env.BLOFY_CONNECT_COOKIE_KEY;
if(!edgeSecret||edgeSecret.length<48||!cookieKey||cookieKey.length<48||cookieKey===edgeSecret)throw Error("secret_configuration_required");
const brokerSecret=randomBytes(32).toString("hex");
const equal=(a,b)=>typeof a==="string"&&typeof b==="string"&&Buffer.byteLength(a)===Buffer.byteLength(b)&&timingSafeEqual(Buffer.from(a),Buffer.from(b));
const digest=s=>createHmac("sha256",cookieKey).update(s).digest("hex");
const broker=createBroker();
const route=makeRouter(broker,brokerSecret,equal);
const edge=makeEdge({origin,edgeSecret,brokerSecret,equal,digest,random:()=>randomBytes(32).toString("hex"),limit:(...a)=>broker.limit(...a),route});
const page=await readFile(new URL("./web/index.html",import.meta.url));
const script=await readFile(new URL("./web/connect.js",import.meta.url));
const headers={"Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","Content-Security-Policy":"default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; img-src https://image.tmdb.org; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'","Permissions-Policy":"camera=(), microphone=(), geolocation=()","Connection":"close"};
const server=createServer(async(req,res)=>{
  function write(status,data,type="application/json; charset=utf-8",cookie){
    if(res.destroyed)return;
    res.writeHead(status,{...headers,"Content-Type":type,...(cookie?{"Set-Cookie":cookie}:{})});
    res.end(Buffer.isBuffer(data)?data:JSON.stringify(data));
  }
  if(!equal(req.headers["x-blofy-edge-secret"],edgeSecret)){write(403,{ok:false,error:"edge_required"});return}
  if(req.url==="/connect/v2/"&&req.method==="GET"){write(200,page,"text/html; charset=utf-8");return}
  if(req.url==="/connect/v2/connect.js"&&req.method==="GET"){write(200,script,"text/javascript; charset=utf-8");return}
  if(req.method!=="POST"||!req.url.startsWith("/api/connect/v2/")||req.url.length>100||req.url.includes("?")){
    write(404,{ok:false,error:"not_found"});return;
  }
  if(!String(req.headers["content-type"]||"").startsWith("application/json")){write(415,{ok:false,error:"json_required"});return}
  try{
    const chunks=[];let size=0,cap=req.url==="/api/connect/v2/tv/results"?16384:4096;
    for await(const chunk of req){size+=chunk.length;if(size>cap){write(413,{ok:false,error:"payload_too_large"});return}chunks.push(chunk)}
    const body=JSON.parse(Buffer.concat(chunks).toString("utf8"));
    const r=edge({method:req.method,path:req.url,headers:req.headers,body});
    write(r.status,r.body,"application/json; charset=utf-8",r.setCookie);
  }catch{write(400,{ok:false,error:"invalid_request"})}
});
server.maxConnections=96;server.headersTimeout=3000;server.requestTimeout=6000;server.keepAliveTimeout=1000;
const port=Number(process.env.BLOFY_CONNECT_EDGE_PORT||18593);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error("invalid_port");
server.listen(port,"127.0.0.1");
const sweep=setInterval(()=>broker.sweep(),5000);sweep.unref();
for(const signal of ["SIGINT","SIGTERM"])process.on(signal,()=>{clearInterval(sweep);server.close(()=>process.exit(0))});
