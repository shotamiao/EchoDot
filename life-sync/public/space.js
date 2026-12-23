'use strict';
const ui=id=>document.getElementById(id),encoder=new TextEncoder();
const names={desktop:'台式机',windows:'Windows 电脑',laptop:'笔记本',phone:'手机',tablet:'平板'};
let sequence=0,timer;
function hex(b){return Array.from(new Uint8Array(b),v=>v.toString(16).padStart(2,'0')).join('');}
async function hmac(key,text){
  const k=await crypto.subtle.importKey('raw',key,{name:'HMAC',hash:'SHA-256'},false,['sign']);
  return crypto.subtle.sign('HMAC',k,encoder.encode(text));
}
async function api(body){
  const response=await fetch('/api/space',{method:'POST',headers:{'Content-Type':'text/plain'},body,
    cache:'no-store',credentials:'same-origin',redirect:'error',signal:AbortSignal.timeout(16000)});
  if(!response.ok)throw Error(String(response.status));
  return response.text();
}
async function signIn(e){
  e.preventDefault();ui('submit').disabled=true;
  const pw=encoder.encode(ui('password').value);
  ui('password').value='';
  try{
    ui('message').textContent='正在验证…';
    const info=await api('hello');
    if(!/^[a-f0-9]{64} [a-f0-9]{64}$/.test(info))throw Error();
    const salt=new Uint8Array([...info.slice(0,64).match(/../g).map(x=>parseInt(x,16)),...encoder.encode(location.origin)]);
    const base=await crypto.subtle.importKey('raw',pw,'PBKDF2',false,['deriveBits']);
    const root=await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt,iterations:600000},base,256);
    const msg=info.slice(65)+(ui('remember').checked?' remember':' web');
    const proof=hex(await hmac(await hmac(root,'web'),msg));
    new Uint8Array(root).fill(0);
    await api('login '+msg+' '+proof);
    await refresh();
  }catch(e){
    ui('message').textContent=e.message==='429'?'尝试过多，请稍后再试。':'验证失败，请检查网址、密码和网络。';
  }finally{pw.fill(0);ui('submit').disabled=false;}
}
function element(tag,text,cls=''){
  const node=document.createElement(tag);node.textContent=text;node.className=cls;return node;
}
function lock(text){
  clearTimeout(timer);++sequence;
  ui('devices').replaceChildren();ui('password').value='';
  ui('dashboard').hidden=true;ui('login').hidden=false;ui('message').textContent=text;
}
async function refresh(){
  if(document.hidden)return;
  const current=++sequence;
  clearTimeout(timer);
  try{
    const text=await api('web');
    if(current!==sequence)return;
    const [head,...rows]=text.split('\n');
    if(head!=='ED9'||rows.length>32)throw Error();
    const cards=rows.map(row=>{
      const [type,num,status,battery,charge,age]=row.split(' ');
      const card=element('article',''),heading=element('div','','heading');
      const online=status==='online';
      heading.append(element('h2',names[type]+' '+num),element('span',online?'● 在线':'○ 离线',online?'online':''));
      card.append(heading);
      if(online&&battery!=='-')card.append(element('strong',battery+'%'+(charge==='1'?' · 充电中':'')));
      const when=age==='-'?'暂无上报':new Date(Date.now()-Number(age)*1000).toLocaleString();
      card.append(element('p','最近更新　'+when));return card;
    });
    ui('devices').replaceChildren(...cards);ui('dashboard').hidden=false;ui('login').hidden=true;
    ui('message').textContent=cards.length?cards.length+' 台设备 · 仅本人可见':'尚无已登录设备。请先在客户端登录。';
    timer=setTimeout(refresh,60000);
  }catch(e){if(current===sequence)lock(e.message==='403'?'使用私人空间的密码查看设备。':'暂时无法连接，已隐藏旧快照。');}
}
ui('login').onsubmit=signIn;ui('refresh').onclick=refresh;
ui('exit').onclick=async()=>{
  lock('正在退出…');
  try{await api('exit');ui('message').textContent='已退出登录。';}
  catch{ui('message').textContent='退出失败，请恢复网络后重试，或清除此站点数据。';}
};
document.addEventListener('visibilitychange',()=>{
  if(document.hidden){clearTimeout(timer);++sequence;ui('devices').replaceChildren();}
  else if(!ui('dashboard').hidden)refresh();
});
window.addEventListener('pagehide',()=>lock('已隐藏设备。'));
window.addEventListener('pageshow',e=>{if(e.persisted)refresh();});
refresh();
