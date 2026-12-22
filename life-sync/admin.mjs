// Run locally on the owner's trusted computer. No key material in command-line arguments.
import {randomBytes,createHash} from 'node:crypto';
import {access,log,redis} from './storage.mjs';
import {createInterface} from 'node:readline';
import {Writable} from 'node:stream';
const digest=x=>createHash('sha256').update(x).digest('hex');
const random=()=>randomBytes(32).toString('hex');
async function secret(){
  if(!process.stdin.isTTY)throw Error();
  process.stdout.write('输入 64 位恢复密钥（隐藏输入）\n');
  const rl=createInterface({input:process.stdin,output:new Writable({write(s,e,cb){cb();}}),terminal:true,historySize:0});
  try{return await new Promise(resolve=>rl.question('',answer=>resolve(answer.trim())));}finally{rl.close();}
}
async function main(){
  const [mode,label]=process.argv.slice(2);
  if(mode==='init'){
    const key=random();
    const ok=await redis(['EVAL',"if redis.call('EXISTS',KEYS[1])==1 or redis.call('EXISTS',KEYS[2])==1 then return 0 end redis.call('HSET',KEYS[1],'vault',ARGV[1]) return 1",2,access,log,digest(key)]);
    if(ok!==1)throw Error();
    console.log('恢复密钥仅在此显示一次，请离线保管。不要放到 Vercel、Git 或日志。\n'+key);return;
  }
  const pairs=await redis(['HGETALL',access]);
  const devices=new Map();
  for(let i=0;i<pairs.length;i+=2)if(pairs[i]!=='vault')devices.set(pairs[i+1],pairs[i]);
  if(mode==='list'){console.log(Array.from(devices.keys()).join('\n')||'尚无授权设备');return;}
  if(!/^[\w-]{1,30}$/.test(label||''))throw Error();
  if(mode==='revoke'&&devices.has(label)){
    if(await redis(['HDEL',access,devices.get(label)])!==1)throw Error();
    console.log('已撤销该设备的服务访问权限');return;
  }
  if(mode!=='add'||devices.has(label))throw Error();
  const host=process.env.LIFE_HOST;
  if(!/^https:\/\/[a-z0-9.-]+\.[a-z]{2,}$/.test(host))throw Error();
  const key=await secret(),token=random();
  if(!/^[0-9a-f]{64}$/.test(key))throw Error();
  const grant="if redis.call('HGET',KEYS[1],'vault')~=ARGV[1] then return 0 end for _,v in ipairs(redis.call('HVALS',KEYS[1])) do if v==ARGV[3] then return 0 end end return redis.call('HSET',KEYS[1],ARGV[2],ARGV[3])";
  if(await redis(['EVAL',grant,1,access,digest(key),digest(token),label])!==1)throw Error();
  console.log('仅向这一台设备传递以下配对串，勿公开或截图。请清理剪贴板和终端历史。');
  console.log(host+'|'+token+'|'+key);
}
main().catch(()=>{console.error('操作未完成。请检查存储连接、操作名、设备别名和恢复密钥。');process.exitCode=1;});
