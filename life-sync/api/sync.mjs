import {createHash} from 'node:crypto';
import {access,log,redis} from '../storage.mjs';

// One private vault per deployment. A stale writer first consumes the intervening
// events. A lost acknowledgement therefore never appends a second copy.
export const script=String.raw`
if redis.call('HGET',KEYS[1],'vault')~=ARGV[1] or redis.call('HEXISTS',KEYS[1],ARGV[2])~=1 then return 'DENIED' end
local n=redis.call('LLEN',KEYS[2])
local cursor=tonumber(ARGV[3])
if cursor>n then return 'RESET' end
if cursor<n then
  local rows=redis.call('LRANGE',KEYS[2],cursor,cursor+7)
  return 'P '..(cursor+#rows)..'\n'..table.concat(rows,'\n')
end
if #ARGV>3 then n=redis.call('RPUSH',KEYS[2],unpack(ARGV,4)) end
return 'A '..n
`;
export async function exchange(h,body,run=redis){
  const token=/^Bearer ([0-9a-f]{64})$/.exec(h.authorization||'')?.[1],vault=h['x-echo-vault'];
  if(!token||!(/^[0-9a-f]{64}$/.test(vault)))return [403,'denied'];
  if(typeof body!=='string'||body.length>1060000||!/^text\/plain\b/i.test(h['content-type']))return [400,'invalid'];
  const [cursor,...rows]=body.split('\n');
  if(!/^(0|[1-9]\d{0,8})$/.test(cursor)||rows.length>8)return [400,'invalid'];
  const seen=new Set();
  for(const row of rows){
    if(row.length<97||row.length>131200||row.length%2===0||!(/^[a-f0-9]{32} [a-f0-9]+$/.test(row))||seen.has(row.slice(0,32)))return [400,'invalid'];
    seen.add(row.slice(0,32));
  }
  const reply=await run(['EVAL',script,2,access,log,vault,createHash('sha256').update(token).digest('hex'),cursor,...rows]);
  if(reply==='DENIED')return [403,'denied'];
  if(reply==='RESET')return [409,'check storage'];
  if(typeof reply!=='string'||!/^[AP] /.test(reply))return [503,'retry'];
  return [200,reply];
}
export default async function handler(req,res){
  res.setHeader('Cache-Control','private, no-store');res.setHeader('Content-Type','text/plain; charset=utf-8');
  if(req.method!=='POST')return res.status(405).end();
  try{
    const [code,text]=await exchange(req.headers,req.body);res.status(code).end(text);
  }catch{res.status(503).end('retry');}
}
