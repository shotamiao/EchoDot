// Device-only ED9 endpoint. No life operations, public tokens or browser sessions.
import {createHash,randomBytes,createPublicKey} from 'node:crypto';
import {checkLogin,verifyRequest} from '../life-sync/space.mjs';
import {derive,valid} from '../life-sync/setup.mjs';
export const origin='https://devices.shotamiao.online';
const random=()=>randomBytes(32).toString('hex');
const denied=[403,'denied'],invalid=[400,'invalid'];
export function setup(db,password){
 if(!valid(password))throw Error('请使用 20 至 128 位独立强密码。');
 const salt=random(),auth=derive(origin,password,salt).auth;
 db.exec('BEGIN IMMEDIATE');
 try{
  db.exec('CREATE TABLE config(salt TEXT,auth TEXT); CREATE TABLE members(n INTEGER PRIMARY KEY AUTOINCREMENT,id TEXT UNIQUE,pub TEXT,kind TEXT,seen INTEGER,pct TEXT,charge TEXT,threshold INTEGER DEFAULT 0,message TEXT DEFAULT \'-\'); CREATE TABLE once_value(k TEXT PRIMARY KEY,until INTEGER);');
  db.prepare('INSERT INTO config VALUES(?,?)').run(salt,auth.toString('hex'));db.exec('COMMIT');
 }catch(e){db.exec('ROLLBACK');throw e}
}
function snapshot(db,self,now){
 const list=['F1'];
 for(const r of db.prepare('SELECT * FROM members ORDER BY n').all()){
  const age=r.seen?Math.max(0,Math.floor((now-r.seen)/1000)):-1;
  const online=age>=0&&age<(['phone','tablet'].includes(r.kind)?420:150);
  list.push([r.n,r.kind,Number(r.id===self),online?'online':'offline',online?r.pct:'-',online?r.charge:'-',age,r.threshold,r.message].join(' '));
 }
 return [200,list.join('\n')];
}
export function exchange(db,body,authorization,now=Date.now()){
 if(typeof body!=='string'||body.length>1024||/[^\x20-\x7e]/.test(body))return invalid;
 db.prepare('DELETE FROM once_value WHERE until<=?').run(now);
 if(body==='hello'||body.startsWith('login ')){
  const cfg=db.prepare('SELECT * FROM config').get();
  if(body==='hello'){
   if(db.prepare("SELECT count(*) n FROM once_value WHERE k LIKE 'c:%'").get().n>=100)return [429,'wait'];
   const challenge=random();
   db.prepare('INSERT INTO once_value VALUES(?,?)').run('c:'+challenge,now+120000);
   return [200,cfg.salt+' '+challenge];
  }
  const match=/^login ([a-f0-9]{64}) ((phone|tablet|laptop|windows|desktop) ([a-f0-9]{128}) view) ([a-f0-9]{64})$/.exec(body);
  if(!match)return invalid;
  const [,nonce,identity,kind,pub,proof]=match;
  if(!db.prepare('DELETE FROM once_value WHERE k=?').run('c:'+nonce).changes||!checkLogin(cfg,nonce,identity,proof))return denied;
  try{createPublicKey({format:'der',type:'spki',key:Buffer.from('3059301306072a8648ce3d020106082a8648ce3d03010703420004'+pub,'hex')})}catch{return invalid}
  const id=createHash('sha256').update(Buffer.from(pub,'hex')).digest('hex');
  if(db.prepare('SELECT count(*) n FROM members').get().n>=32)return [409,'full'];
  if(!db.prepare('INSERT OR IGNORE INTO members(id,pub,kind) VALUES(?,?,?)').run(id,pub,kind).changes)return denied;
  return [200,id+' - '+'0'.repeat(64)];
 }
 const m=/^ED9 ([0-9a-f]{64}) (\d{10} [0-9a-f]{32}) ([0-9a-f]{128,144})$/.exec(authorization||'');
 if(!m)return denied;
 const [,id,meta,sig]=m;
 const r=db.prepare('SELECT pub FROM members WHERE id=?').get(id);
 if(!r||!verifyRequest(r.pub,meta,sig,body,now))return denied;
 if(!db.prepare('INSERT OR IGNORE INTO once_value VALUES(?,?)').run(id+':'+meta.slice(11),now+620000).changes)return denied;
 if(body==='logout'){db.prepare('DELETE FROM members WHERE id=?').run(id);return [200,'OK']}
 if(/^fleet (?:(?:100|[1-9]?\d) [01]|- -)$/.test(body)){
  const [,pct,charging]=body.split(' ');
  db.prepare('UPDATE members SET seen=?,pct=?,charge=? WHERE id=?').run(now,pct,charging,id);
 }else{
  const change=/^rule ([1-9]\d{0,7}) (100|[1-9]?\d) (-|(?:[0-9a-f]{2}){1,240})$/.exec(body);
  if(!change)return invalid;
  const [,n,threshold,message]=change;
  if(message!=='-'){
   let s;try{s=new TextDecoder('utf-8',{fatal:true}).decode(Buffer.from(message,'hex'))}catch{return invalid}
   if(s.length>80||!s.trim()||/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]/u.test(s))return invalid;
  }
  if(!db.prepare('UPDATE members SET threshold=?,message=? WHERE n=?').run(+threshold,message,+n).changes)return [409,'missing'];
 }
 return snapshot(db,id,now);
}
