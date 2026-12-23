import test from 'node:test';
import assert from 'node:assert/strict';
import {generateKeyPairSync,randomBytes,sign,createHmac} from 'node:crypto';
import {DatabaseSync} from 'node:sqlite';
import {derive} from '../life-sync/setup.mjs';
import {setup,exchange,origin} from '../device-sync/relay.mjs';
test('single password, isolated identities, own readings, shared rules, expiry and logout',()=>{
 const db=new DatabaseSync(':memory:'),password=randomBytes(24).toString('hex');
 let now=1800000000000;
 setup(db,password);
 const request=(body,auth)=>exchange(db,body,auth,now);
 function login(kind,secret=password){
  const [salt,challenge]=request('hello')[1].split(' ');
  const keys=generateKeyPairSync('ec',{namedCurve:'prime256v1'});
  const pub=keys.publicKey.export({type:'spki',format:'der'}).subarray(-64).toString('hex');
  const proof=challenge+' '+kind+' '+pub+' view';
  const body='login '+proof+' '+createHmac('sha256',derive(origin,secret,salt).auth).update(proof).digest('hex');
  const [code,result]=request(body);
  assert.equal(request(body)[0],403);
  if(secret!==password){assert.equal(code,403);return}
  assert.equal(code,200);const [id]=result.split(' ');
  return msg=>{
   const meta=Math.floor(now/1000)+' '+randomBytes(16).toString('hex');
   const sig=sign('sha256',Buffer.from('ED9 '+meta+'\n'+msg),{key:keys.privateKey,dsaEncoding:kind==='phone'?'der':'ieee-p1363'});
   const auth='ED9 '+id+' '+meta+' '+sig.toString('hex');
   const pair=request(msg,auth);if(pair[0]===200)assert.equal(request(msg,auth)[0],403);
   return pair;
  };
 }
 login('phone','wrong');
 const win=login('laptop'),phone=login('phone');
 assert.equal(request('fleet 14 0')[0],403);
 assert.equal(win('fleet 101 0')[0],400);
 assert.equal(win('sync\n0')[0],400);
 assert.match(win('fleet 80 1')[1],/1 laptop 1 online 80 1 0 0 -/);
 assert.match(phone('fleet 14 0')[1],/1 laptop 0 online 80 1 0 0 -/);
 const text=Buffer.from('快给手机充电').toString('hex');
 assert.equal(win('rule 2 101 '+text)[0],400);
 assert.equal(win('rule 2 25 0a')[0],400);
 assert.equal(win('rule 2 25 '+text)[0],200);
 assert.match(phone('fleet 14 0')[1],new RegExp('2 phone 1 online 14 0 0 25 '+text));
 now+=151000;
 assert.match(phone('fleet 14 0')[1],/1 laptop 0 offline - - 151 0 -/);
 now+=421000;
 assert.match(win('fleet - -')[1],/2 phone 0 offline - - 421 25/);
 assert.equal(phone('logout')[0],200);assert.equal(phone('fleet 12 0')[0],403);
 assert.doesNotMatch(win('fleet 70 0')[1],/phone/);db.close();
});
