import {DatabaseSync} from 'node:sqlite';
import {createServer} from 'node:http';
import {createInterface} from 'node:readline/promises';
import {Writable} from 'node:stream';
import {setup,exchange,origin} from './relay.mjs';
import {existsSync} from 'node:fs';
process.umask(0o077);
const path=process.env.ECHODOT_DEVICE_DB||'echodot-devices.sqlite';
const [cmd,arg]=process.argv.slice(2);
if(!existsSync(path)&&cmd!=='init')throw Error('请先运行 init');
const db=new DatabaseSync(path);
if(cmd==='init'){
 if(!process.stdin.isTTY)throw Error('请在交互终端设置同步密码');
 const rl=createInterface({input:process.stdin,terminal:true,historySize:0,output:new Writable({write(s,e,cb){cb()}})});
 try{
  console.log('设置独立设备密码（20 至 128 位，输入隐藏）');
  const pw=await rl.question('');
  console.log('请再输入一次');
  if(await rl.question('')!==pw)throw Error('两次输入不一致');
  setup(db,pw);console.log('设备服务已初始化',origin);
 }finally{rl.close()}
}else if(cmd==='list')console.table(db.prepare('SELECT n,kind,seen FROM members').all());
else if(cmd==='revoke'&&/^[1-9]\d{0,7}$/.test(arg))console.log('移除数量',db.prepare('DELETE FROM members WHERE n=?').run(+arg).changes);
else if(cmd==='serve'){
 db.prepare('SELECT * FROM config').get();
 let start=Date.now(),attempts=0;
 createServer(async(req,res)=>{
  res.setHeader('Cache-Control','private, no-store');res.setHeader('Content-Type','text/plain; charset=utf-8');
  const reply=(status,text)=>{res.statusCode=status;res.end(text)};
  if(req.method!=='POST'||req.url!=='/api/space'||!/^text\/plain(?:;|$)/i.test(req.headers['content-type']||'')||req.headers.origin)return reply(400,'invalid');
  try{
   let body='';req.setEncoding('utf8');
   for await(const chunk of req){body+=chunk;if(body.length>1024)return reply(413,'invalid')}
   if(body==='hello'){
    if(Date.now()-start>=60000){start=Date.now();attempts=0}
    if(++attempts>30)return reply(429,'wait');
   }
   reply(...exchange(db,body,req.headers.authorization));
  }catch{reply(503,'retry')}
 }).listen(8791,'127.0.0.1',()=>console.log('EchoDot 127.0.0.1:8791'));
}else throw Error('init | serve | list | revoke <编号>');
