import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {setup,exchange} from '../device-sync/relay.mjs';
const db=new DatabaseSync(':memory:');
setup(db,'Test!private9.Zebra_37+only');
const children=[];
function run(name,args){
 const p=spawn(name,args,{windowsHide:true,stdio:['pipe','pipe','inherit']});
 children.push(p);
 const lines=createInterface({input:p.stdout})[Symbol.asyncIterator]();
 return {read:async()=>{const r=await lines.next();assert(!r.done,name);return r.value},send:line=>p.stdin.write(line+'\n')};
}
function request(body,signature){
 const [status,reply]=exchange(db,body,signature);
 assert.equal(status,200);return reply;
}
try{
 const win=run('.build/fleet-client.exe',[]),android=run('java',['-cp','.build/fleet-java','me.echodot.presence.FleetClient']);
 for(const c of [win,android]){
  assert.equal(await c.read(),'hello');c.send(request('hello'));
  const login=await c.read();assert.match(login,/ view /);c.send(request(login));
 }
 request('fleet 70 1',await win.read());
 request('rule 2 25 e58585e794b5',await win.read());
 const reply=request('fleet 14 0',await android.read());
 assert.match(reply,/2 phone 1 online 14 0 0 25 e58585e794b5/);
 android.send(Buffer.from(reply).toString('base64'));assert.equal(await android.read(),'OK');
 console.log('Windows C + Android Java ↔ device relay: password, signatures, power, synced Chinese rule, alert states OK');
}finally{for(const child of children)child.kill();db.close()}
