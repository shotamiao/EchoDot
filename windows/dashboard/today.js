const $=s=>document.querySelector(s);
function el(tag,cls,...items){
 const node=document.createElement(tag);node.className=cls;
 node.append(...items);return node;
}
const tpl=id=>$('#'+id).content.firstElementChild.cloneNode(true);
const icon=name=>tpl('i-'+name);
const uid=()=>hexBytes(crypto.getRandomValues(new Uint8Array(16)));
function hexBytes(bytes){return Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('')}
function action(node,fn){
 node.onclick=async e=>{
  e.preventDefault();
  if(node.disabled)return;
  node.disabled=true;
  try{await fn()}catch(err){fail(err)}finally{node.disabled=false}
 };return node;
}
function button(text,fn,cls='',symbol=''){
 const b=el('button',cls);b.type='button';
 if(symbol)b.append(icon(symbol));
 b.append(text);return action(b,fn);
}
let timer;
function notice(text,undo){
 clearTimeout(timer);
 const bar=$('#notice');bar.hidden=false;bar.replaceChildren(text);
 if(undo)bar.append(button('撤销',async()=>{bar.hidden=true;await undo()}));
 timer=setTimeout(()=>{bar.hidden=true},undo?12000:4500);
}
function fail(e){
 const p=$('dialog[open] .error');
 const text=e?.message||'操作未完成，请重试。';
 if(p)p.textContent=text;else notice(text);
}
const dlg=$('dialog');
function modal(title, ...items){
 const heading=el('h2','',title);heading.id='modalTitle';
 dlg.replaceChildren(heading,...items,el('div','error'));$('.error').role='alert';
 if(!dlg.open)dlg.showModal();
 dlg.scrollTop=0;
}
dlg.addEventListener('close',()=>{if(!dlg.open)dlg.replaceChildren()});
const closeDialog=()=>dlg.close();
const cancel=()=>button('取消',closeDialog);
function field(label,name,value='',type='text',max=96){
 const f=el(type==='textarea'?'textarea':'input','');
 if(type!=='textarea')f.type=type;
 f.name=name;f.value=value;f.maxLength=max;f.autocomplete='off';
 return el('label','',label,f);
}
const val=name=>dlg.querySelector('[name="'+name+'"]').value;
const pad=v=>String(v).padStart(2,'0');
const dayKey=d=>[d.getFullYear(),pad(d.getMonth()+1),pad(d.getDate())].join('-');
const clock=d=>pad(d.getHours())+':'+pad(d.getMinutes());
const kindLabels=['随记','日记','备忘','待办','目标','里程碑','日程'];
let date='',offsets={tasks:0,agenda:0,notesToday:0},renderId=0,dark,section='today';
function theme(on){
 dark=on;document.body.classList.toggle('dark',on);
 const b=$('.theme');b.replaceChildren(icon(on?'sun':'moon'),el('span','',on?'浅色模式':'深色模式'));
 b.setAttribute('aria-label',on?'浅色模式':'深色模式');
}
function route(name){
 if(writingPlan)throw Error('请等待本次保存完成。');
 if(active)throw Error('请先停止回复，再打开其他窗口。');
 if(draft.trim()||(temporary&&turns.length)){
  askConfirm('打开原生窗口？','未发送的草稿和临时对话将在切换后清除。','继续',()=>rpc('route',name));
  return;
 }
 return rpc('route',name);
}
async function record(id){
 const [r]=await rpc('getItem',id);
 if(!r)throw Error('记录已变化，请刷新后再试。');
 return r;
}
async function apply(old,next,undo=false){
 try{
  await rpc(old?(next?'editItem':'removeItem'):'newItem',...(old||[]),...(next||[]));
 }catch{
  await refreshHome();
  throw Error('未能写入。请检查日期、时间或其他设备的修改，重新打开记录后再试。');
 }
 if(dlg.open)closeDialog();
 notice(undo?'已撤销':!next?'已删除':'已保存',undo?null:()=>apply(next,old,true));
 await refreshHome();
}
function edit(old=null,kind='0'){
 const r=old||[uid(),kind,'','',dayKey(new Date()),'','','','0',''];
 const pick=el('select','');pick.name='kind';
 for(const k of [0,3,6,1,2])pick.add(new Option(kindLabels[k],String(k)));
 pick.value=r[1];pick.disabled=!!old;
 const times=el('div','row',field('开始','start',r[5],'time'),field('结束','end',r[6],'time'));
 const done=el('input','');done.type='checkbox';done.checked=r[8]==='1';
 const complete=el('label','row',done,'已完成');
 const update=()=>{complete.hidden=pick.value!=='3';times.hidden=!['3','6'].includes(pick.value)&&!r[5]};
 pick.onchange=update;update();
 async function save(){
  const title=val('title').trim(),body=val('body'),k=pick.value;
  const day=val('day'),start=times.hidden?'':val('start'),end=times.hidden?'':val('end');
  if(!title)throw Error('请填写标题。');
  if(!day&&(!['2','3'].includes(k)||start||end))throw Error('请选择日期。');
  if((k==='6'&&(!start||!end))||(end&&(!start||end<=start)))throw Error('请填写同一天的起止时间，结束时间需晚于开始时间。');
  if(k==='2'&&body.startsWith('#ED10:'))throw Error('请避开手帐保留的 #ED10: 前缀。');
  await apply(old,[r[0],k,title,body,day,start,end,r[7],k==='3'&&done.checked?'1':'0',val('alarm').replace('T',' ')]);
 }
 const commands=el('div','buttons',cancel(),button('保存',save,'action'));
 if(old)commands.prepend(button('删除',()=>modal('删除这条记录？',el('p','',old[2]),el('div','buttons',button('返回',()=>edit(old)),button('确认删除',()=>apply(old,null),'danger'))),'danger'));
 modal(old?'编辑'+kindLabels[r[1]]:kind==='0'?'快速记录':'新建'+kindLabels[kind],
  el('div','row',el('label','', '类型',pick),field('日期','day',r[4],'date')),
  field('标题','title',r[2]),times,field('内容','body',r[3],'textarea',8192),
  field('提醒时间（可选）','alarm',r[9].replace(' ','T'),'datetime-local'),complete,commands);
 dlg.querySelector('[name=title]').focus();
}
const empties={tasks:'今天还没有待办，可以从一件小事开始。',agenda:'今天没有安排日程。',notesToday:'还没有记录。用「快速记录」记下想法。'};
function list(name,rows,now){
 const area=$('#'+name);area.replaceChildren();let next=offsets.agenda!==0;
 if(!rows.length)area.append(el('div','empty',empties[name]));
 for(const [id,title,a,b] of rows.slice(0,40)){
  const open=async()=>edit(await record(id));
  if(name==='tasks'){
   const check=el('input','');check.type='checkbox';check.checked=b==='1';
   check.setAttribute('aria-label',(check.checked?'撤销完成 ':'完成 ')+title);
   check.onchange=async()=>{
    check.disabled=true;
    try{
     const old=await record(id);
     if(old[8]!==b)throw Error('状态已变化，请刷新后重试。');
     const updated=old.slice();updated[8]=check.checked?'1':'0';await apply(old,updated);
    }catch(e){check.checked=b==='1';fail(e)}finally{check.disabled=false}
   };
   area.append(el('div','task'+(b==='1'?' done':''),check,button(title,open,'grow'),el('time','',b==='1'?'已完成':a)));
  }else if(name==='agenda'){
   const item=button('',open,'event');
   item.append(el('time','',a,el('small','',b)),el('div','line',el('u','')),el('b','grow',title));
   if(b>now&&!next){item.append(el('strong','',a<=now?'进行中':'下一项'));next=true}
   area.append(item);
  }else area.append(el('div','task',button(title,open,'grow'),el('small','',kindLabels[a])));
 }
 const move=n=>{offsets[name]+=n;return refreshHome()};
 if(offsets[name])area.append(button('上一页',()=>move(-40),'more'));
 if(rows.length>40)area.append(button('下一页',()=>move(40),'more'));
}
function duration(sec){
 if(sec<0)return '暂无数据';
 if(!sec)return '0 分钟';
 if(sec<60)return '不足 1 分钟';
 return (sec>=3600?Math.floor(sec/3600)+' 小时 ':'')+Math.floor(sec%3600/60)+' 分钟';
}
function device(row){
 const [net,power,mode,queued,conflicts,...history]=row;
 if(edge)refreshFleet().catch(()=>$('#fleet').replaceChildren());
 if(dark===undefined)theme(mode==='2'||(mode==='0'&&matchMedia('(prefers-color-scheme:dark)').matches));
 $('#sync').textContent=queued==='-1'?'仅本机':+conflicts?'有同步冲突':+queued?'待同步 '+queued+' 项':'已启用同步';
 const [level,state]=power.split(';'),ac=level==='ac';
 const powerLabel=ac?'交流供电':level?level+'%':'读数未知';
 const info={battery:'电池供电',charging:'正在充电',plugged:'已接电源',full:'已充满'}[state]||'';
 const meter=el('em','',el('u',''));meter.firstChild.style.width=(Number(level)||0)+'%';meter.hidden=!level||ac;
 const pc=button('',()=>route('devices'),'dev');
 pc.append(tpl('pc'),el('div','grow',el('b','','这台电脑'),el('small','',el('span',net==='1'?'online':'',net==='1'?'在线':net==='0'?'离线':'网络未知'),'Windows')),
 el('aside','',el('b','',meter,powerLabel),el('small','',info)));
 $('#device').replaceChildren(pc,el('small','timeText','本机读取于 '+clock(new Date())));
 const seconds=history.map(Number),max=Math.max(1,...seconds);
 const bars=el('div','bars'),time=Date.now()+8*3600000;
 for(let n=6;n>=0;n--){
  const d=new Date(time-n*86400000),s=seconds[n],bar=el('u','');
  bar.style.height=s<=0?'0':Math.max(3,s/max*70)+'px';
  const part=el('div','',s<=0?el('span','',s<0?'—':'0'):bar,n?'日一二三四五六'[d.getUTCDay()]:'今');
  part.title=d.toISOString().slice(0,10)+' '+duration(s);part.role='img';part.setAttribute('aria-label',part.title);bars.append(part);
 }
 $('#chart').replaceChildren(el('div','metric',duration(seconds[0]),el('small','','今天 · 本机')),bars);
}
async function refreshHome(force=false){
 if(section!=='today'&&force!==true)return;
 const run=++renderId,d=new Date(),day=dayKey(d),now=clock(d);
 if(day!==date){date=day;for(const name in offsets)offsets[name]=0}
 $('#date').textContent=d.toLocaleDateString('zh-CN',{year:'numeric',month:'long',day:'numeric',weekday:'long'});
 $('#hello').textContent=d.getHours()<6?'夜深了':d.getHours()<12?'早安':d.getHours()<18?'下午好':'晚上好';
 const keys=Object.keys(offsets);
 try{
  const [[sum],up,...groups]=await Promise.all([rpc('totals',day),rpc('upcoming',day,now),...keys.map(k=>rpc(k,day,offsets[k]))]);
  if(run!==renderId)return;
  const [total,done,late,undated]=sum.map(Number);
  $('#count').textContent=done+' / '+total;$('.progress u').style.width=(total?100*done/total:0)+'%';
  $('#summary').textContent=(total===0?'今天还没有待办':total===done?'今天的待办都完成了':'还有 '+(total-done)+' 件待办')+
    (up.length?(up[0][1]<=now?'，日程进行中。':'，下一项日程在 '+up[0][1]+'。'):'。');
  $('#older').hidden=!late&&!undated;$('#older').textContent='逾期 '+late+' · 未排期 '+undated+'　查看全部';
  for(const [idx,key] of keys.entries()){
   if(!groups[idx].length&&offsets[key]){offsets[key]-=40;return refreshHome(force)}
   list(key,groups[idx],now);
  }
 }catch{
  $('#summary').textContent='读不到生活记录，请重新打开生活空间。';
  for(const key of keys)$('#'+key).replaceChildren(button('重新读取',refreshHome,'link'));
  $('#count').textContent='—';$('.progress u').style.width='0%';$('#older').hidden=true;
 }
 try{const [r]=await rpc('device');if(run===renderId)device(r)}
 catch{$('#device').textContent='设备读数暂不可用';$('#chart').replaceChildren()}
}
function startHome(){
 const nav=$('nav');
 action($('#fleetOpen'),()=>openFleet());
 for(const [key,name,sym] of [['today','今天','today'],['life','生活与工作','book'],['devices','设备与洞察','device'],['chat','陪伴','chat'],['settings','设置','settings']]){
  const b=button(name,()=>key==='today'||key==='chat'?switchPage(key):key==='settings'?showSettings():route(key),'',sym);
  b.dataset.page=key;nav.append(b);
 }
 for(const b of document.querySelectorAll('[data-route]'))action(b,()=>route(b.dataset.route));
 action($('#quick'),()=>edit());action($('#new'),()=>edit(null,'3'));action($('#newEvent'),()=>edit(null,'6'));
 action($('#older'),()=>route('life'));action($('.theme'),async()=>{
  const on=!dark;
  await rpc('theme',on?'2':'1');theme(on);
 });
 switchPage('today').catch(fail);
 setInterval(()=>{
  if(document.hidden||dlg.open||section!=='today')return;
  if(document.activeElement.closest('.left')&&date===dayKey(new Date())){
   rpc('device').then(([row])=>device(row)).catch(()=>{});
  }else refreshHome().catch(fail);
 },30000);
 document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshHome().catch(fail)});
}
async function switchPage(key){
 if(key==='chat')await openChat();
 section=key;
 for(const b of document.querySelectorAll('nav button'))b.setAttribute('aria-current',b.dataset.page===key?'page':'false');
 $('#home').hidden=key!=='today';$('#companion').hidden=key!=='chat';
 document.body.classList.toggle('dash',key==='today');document.body.classList.toggle('talk',key==='chat');
 if(key==='today')await refreshHome();else showThread();
}
