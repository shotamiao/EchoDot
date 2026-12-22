export const access='{life8}:access',log='{life8}:log';
export async function redis(cmd){
  const url=process.env.LIFE_REDIS_URL,token=process.env.LIFE_REDIS_TOKEN;
  if(!/^https:\/\/[a-z0-9-]+\.upstash\.io\/?$/.test(url)||!token)throw new Error('storage not configured');
  const r=await fetch(url,{method:'POST',redirect:'error',signal:AbortSignal.timeout(9000),
    headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},body:JSON.stringify(cmd)});
  if(!r.ok)throw new Error('unavailable');
  const data=await r.json();
  if(data.error || !('result' in data))throw new Error('storage rejected request');
  return data.result;
}
