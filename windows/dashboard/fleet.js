const fleetNames={laptop:'笔记本',desktop:'台式机',phone:'手机',tablet:'平板',windows:'电脑'};
function fleetRows(raw,elapsed){
 if(!raw)return [];
 return raw.split('\n').slice(1).map(line=>{
  const [id,kind,self,state,pct,power,seconds,limit,hexText]=line.split(' ');
  const age=Number(seconds)<0?-1:Number(seconds)+Number(elapsed);
  const online=state==='online'&&age>=0&&age<(['phone','tablet'].includes(kind)?420:150);
  return {id,kind,name:fleetNames[kind]+' '+id,own:self==='1',age,online,pct:online&&pct!=='-'?+pct:null,
    charging:power==='1',limit:+limit,text:hexText==='-'?'':decode(hexText)};
 });
}
function fleetLine(r,settings){
 const b=button('',()=>openFleetRule(r),'fleet-line',r.kind==='phone'?'fleetPhone':'device');
 const ago=r.age<0?'等待首次上报':r.age<60?'刚刚更新':r.age<3600?Math.floor(r.age/60)+' 分钟前':r.age<86400?Math.floor(r.age/3600)+' 小时前':Math.floor(r.age/86400)+' 天前';
 const badge=el('small','',el('span',r.online?'online':'offline',r.online?'在线':'离线'),' · '+ago);
 const desc=el('div','grow',el('b','',r.name+(r.own?' · 本机':'')),badge);
 if(settings)desc.append(el('small','',r.limit?'低于 '+r.limit+'% 提醒':'低电量提醒已关闭'));
 const low=r.pct!==null&&r.pct<r.limit&&!r.charging;
 const power=el('div','fleet-power'+(low?' low':''),r.pct===null?(r.online?'无读数':'—'):r.pct+'%');
 if(r.pct!==null){
  const meter=el('em','',el('u',''));meter.firstChild.style.width=r.pct+'%';
  power.append(meter,el('small','',r.charging?'已接电源':low?'低电量':'电池供电'));
 }
 b.append(desc,power,icon('arrow'));return b;
}
async function refreshFleet(){
 const data=(await rpc('fleet'))[0];if(!data)return;
 const [joined,,busy,status,raw,elapsed]=data;
 const area=$('#fleet');area.replaceChildren();
 if(joined==='1'){
  const others=fleetRows(raw,elapsed).filter(r=>!r.own);
  for(const r of others)area.append(fleetLine(r,false));
  if(!others.length)area.append(el('small','timeText',busy==='1'?'正在同步…':raw?'还没有其他设备加入':status||'正在等待设备更新'));
 }
 return data;
}
async function fleetAction(op,...args){
 await rpc(op,...args);
 const note=el('p','hint','正在连接设备服务…');
 modal('多设备同步',note,el('div','buttons',button('关闭',closeDialog)));
 for(let n=0;n<150;n++){
  const data=await refreshFleet();
  if(!note.isConnected||!dlg.open)return;
  if(data[2]!=='1')return openFleet(data);
  await new Promise(resolve=>setTimeout(resolve,500));
 }
 note.textContent='仍在等待服务响应，请稍后查看。';
}
async function openFleet(data){
 const [joined,notify,busy,status,raw,elapsed]=data||await refreshFleet();
 if(busy==='1'){
  modal('多设备同步',el('p','hint','正在更新，请稍后刷新。'),el('div','buttons',cancel(),button('刷新',()=>openFleet(),'action')));return;
 }
 const title='多设备同步';
 if(joined!=='1'){
  const password=field('设备同步密码','fleetPassword','','password',256);
  password.lastChild.autocomplete='new-password';
  modal(title,el('p','hint','在电脑、手机和平板输入同一个设备密码即可加入。将同步在线状态、电量、供电和提醒规则，不会开启公开分享或生活同步。'),
   password,el('small','hint','内置服务 · devices.shotamiao.online'),el('p','hint',status),
   el('div','buttons',cancel(),button('加入同步',async()=>{
    const pw=val('fleetPassword');
    if([...pw].length<20||[...pw].length>128)throw Error('请输入服务端设置的 20 至 128 位设备密码。');
    password.lastChild.value='';await fleetAction('fleetJoin',pw);
   },'action')));
  return;
 }
 const alerts=toggle('在这台电脑弹窗提醒其他设备的低电量',notify==='1');
 alerts.firstChild.onchange=async e=>{
  const c=e.target;c.disabled=true;
  try{await rpc('fleetNotify',c.checked?'1':'0')}catch(err){c.checked=!c.checked;fail(err)}finally{c.disabled=false}
 };
 const leave=()=>askConfirm('退出多设备同步？','移除本机的设备身份并停止上报。其他设备和本机生活数据会保留。','确认退出',()=>fleetAction('fleetLeave'));
 modal(title,el('p','hint',status+' · 点击设备设置低电量提醒'),...fleetRows(raw,elapsed).map(r=>fleetLine(r,true)),alerts,
  el('div','buttons',button('退出同步',leave,'danger'),button('立即刷新',()=>fleetAction('fleetRefresh'),'link'),button('关闭',closeDialog,'action')));
}
function openFleetRule(r){
 const limit=field('低电量阈值（1–100%）','threshold',String(r.limit||20),'number');
 const input=limit.lastChild;input.min=1;input.max=100;
 const on=toggle('开启这台设备的低电量提醒',!!r.limit);
 const msg=field('弹窗内容','alertText',r.text,'text',80);msg.lastChild.placeholder='请及时充电';
 const preview=el('p','excerpt');
 function update(){preview.textContent=r.name+' · '+Math.max(0,Math.min(99,(+input.value||1)-1))+'%　'+(msg.lastChild.value.trim()||'请及时充电')}
 for(const f of [input,msg.lastChild])f.oninput=()=>{
  $('dialog .error').textContent='';on.firstChild.checked=true;update();
 };
 update();
 modal(r.name+' · 电量提醒',on,limit,msg,el('small','hint','通知预览'),preview,
  el('p','hint','电量低于阈值时，其他已开启弹窗的设备会收到提醒。充电或离线时不提醒。'),
  el('div','buttons',button('返回',()=>openFleet()),button('保存规则',async()=>{
   if(on.firstChild.checked&&(!Number.isInteger(+input.value)||+input.value<1||+input.value>100))throw Error('阈值请输入 1 到 100 的整数。');
   const text=msg.lastChild.value.trim();
   if(/[\p{Cc}\p{Cf}\p{Zl}\p{Zp}]/u.test(text))throw Error('请输入单行文字。');
   await fleetAction('fleetRule',r.id,on.firstChild.checked?String(+input.value):'0',text);
  },'action')));
}
