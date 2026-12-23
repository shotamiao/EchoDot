import {createCipheriv,createHash,createHmac,pbkdf2Sync,randomBytes,randomInt} from 'node:crypto';
const groups=['ABCDEFGHJKLMNPQRSTUVWXYZ','abcdefghijkmnpqrstuvwxyz','23456789','!@#$%+-_'];
export function generate(n=32){
  if(![24,32,48].includes(n))throw Error();
  const chars=groups.join('');
  for(;;){
    const s=Array.from({length:n},()=>chars[randomInt(chars.length)]).join('');
    if(groups.every(g=>[...s].some(c=>g.includes(c))))return s;
  }
}
export function valid(s){
  const plain=s.toLowerCase().replace(/[\W_]+/gu,'');
  return [...s].length>=20&&[...s].length<=128&&s===s.trim()&&!/[\p{C}]/u.test(s)&&
    new Set(s).size>=10&&!/^(.{1,64})\1+$/u.test(s)&&
    !/password|qwerty|12345678|abcdefgh|echodot|letmein|admin123|iloveyou/.test(plain);
}
export function derive(host,pw,salt){
  const master=pbkdf2Sync(pw,Buffer.concat([Buffer.from(salt,'hex'),Buffer.from(host)]),600000,32,'sha256');
  const sub=label=>createHmac('sha256',master).update(label).digest();
  try{return {auth:sub('auth'),wrap:sub('wrap'),web:sub('web')};}finally{master.fill(0);}
}
export function makeConfig(host,pw,key){
  if(!valid(pw)||!/^https:\/\/[a-z0-9][a-z0-9.-]*\.[a-z]{2,}$/.test(host)||host.length>238||
     !/^[0-9a-f]{64}$/.test(key))throw Error();
  const salt=randomBytes(32).toString('hex'),iv=randomBytes(12),{auth,web,wrap}=derive(host,pw,salt);
  const cipher=createCipheriv('aes-256-gcm',wrap,iv);
  cipher.setAAD(Buffer.from('ED8\n0\npassword'));
  const box=Buffer.concat([iv,cipher.update(key),cipher.final(),cipher.getAuthTag()]).toString('hex');
  wrap.fill(0);
  return {host,salt,box,auth:auth.toString('hex'),web:web.toString('hex'),vault:createHash('sha256').update(key).digest('hex')};
}

export const configure=`
local v=redis.call('HGET',KEYS[1],'vault')
if ARGV[1]=='init' then
 if v or redis.call('EXISTS',KEYS[2])==1 then return 0 end
elseif v~=ARGV[2] then return 0 end
if (ARGV[1]=='password')~=(redis.call('EXISTS',KEYS[3])==1) then return 0 end
redis.call('DEL',KEYS[1],KEYS[4])
redis.call('HSET',KEYS[1],'vault',ARGV[2])
redis.call('SET',KEYS[3],ARGV[3])
return 1
`;
