// Run locally on the owner's trusted computer. No key material in command-line arguments.
import {randomBytes,createHash} from 'node:crypto';
import {makeConfig,generate,valid,configure} from './setup.mjs';
import {cfgKey,roster} from './space.mjs';
import {access,log,redis} from './storage.mjs';
import {createInterface} from 'node:readline';
import {Writable} from 'node:stream';
const digest=x=>createHash('sha256').update(x).digest('hex');
const random=()=>randomBytes(32).toString('hex');
async function secret(prompt="输入 64 位恢复密钥（隐藏输入）"){
  if(!process.stdin.isTTY)throw Error();
  process.stdout.write(prompt+'\n');
  const rl=createInterface({input:process.stdin,output:new Writable({write(s,e,cb){cb();}}),terminal:true,historySize:0});
  try{return await new Promise(resolve=>rl.question('',answer=>resolve(answer)));}finally{rl.close();}
}
async function main(){
  const [mode,label]=process.argv.slice(2);
  if(mode==='generate'){
    if(!process.stdout.isTTY)throw Error();
    console.log('请存入密码管理器，仅显示一次。');
    console.log(generate(Number(label||32)));return;
  }
  if(['init','upgrade','password'].includes(mode)){
    const fresh=mode==='init';
    if(!process.stdout.isTTY)throw Error();
    const key=fresh?random():await secret();
    if(fresh){
      console.log('离线保存以下资料库恢复密钥。恢复备份和重设密码都需要它。');
      console.log(key);
      if(await secret('请再次输入刚保存的恢复密钥')!==key)throw Error();
    }
    let pw=await secret('设置个人密码（20 至 128 字符，直接回车自动生成 32 位）');
    if(!pw){pw=generate();console.log('请保存到密码管理器，勿截图。');console.log(pw);}
    if(!valid(pw))throw Error('weak');
    const cfg=makeConfig(process.env.LIFE_HOST,pw,key);
    if(await secret('再次输入保存的个人密码')!==pw)throw Error();
    if(await redis(['EVAL',configure,4,access,log,cfgKey,roster,mode,cfg.vault,JSON.stringify(cfg)])!==1)throw Error();
    console.log('设置成功。请重新登录各设备，并清除终端与剪贴板历史。');return;
  }
  if(await redis(['EXISTS',cfgKey])){
    const devices=await redis(['HGETALL',roster]);
    let found=false;
    for(let i=0;i<devices.length;i+=2){
      const {kind,n,seen}=JSON.parse(devices[i+1]);
      if(mode==='list'){console.log(n,kind,new Date(Number(seen)).toISOString());found=true;}
      if(mode==='revoke'&&String(n)===label){
        if(await redis(['HDEL',roster,devices[i]])!==1)throw Error();
        console.log('已撤销设备 '+label);return;
      }
    }
    if(mode==='list'){if(!found)console.log('尚无授权设备');return;}
    throw Error();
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
  throw Error();
}
main().catch(e=>{console.error(e.message==='weak'?'密码过短或过于常见，请改用随机密码。':'未完成。请检查管理权限、现有资料库、操作和输入是否一致。');process.exitCode=1;});
