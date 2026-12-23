import {handle} from '../space.mjs';
export default async function handler(req,res){
  res.setHeader('Cache-Control','private, no-store');
  res.setHeader('Content-Type','text/plain; charset=utf-8');
  res.setHeader('X-Content-Type-Options','nosniff');
  if(req.method!=='POST')return res.status(405).end();
  try{
    const [code,text,cookie,ttl]=await handle(req.headers,req.body);
    if(cookie!==undefined)res.setHeader('Set-Cookie','__Host-ed9='+cookie+'; Path=/; Secure; HttpOnly; SameSite=Strict'+(ttl===null?'':'; Max-Age='+ttl));
    res.status(code).end(text);
  }catch{res.status(503).end('retry');}
}
