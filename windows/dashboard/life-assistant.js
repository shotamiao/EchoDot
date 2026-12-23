// Only the local reviewer can turn model output into life rows. No RPC name,
// SQL, parent link, row ID, done flag or receipt comes from the model.
let assistantMode=false,writingPlan=false;
const planTypes={note:['0','记录','pen'],diary:['1','日记','book'],task:['3','待办','tick'],event:['6','日程','clock']};
function wantsPlan(text){
 if(/不要|别帮|不用|不想|不需要|不必/.test(text))return false;
 return /(?:帮我|替我|请|麻烦你)?(?:记下|记一下|记录一下|记一笔|提醒我|添加|新建|创建|新增|记个|加个待办|记到|安排一下)|(?:帮我|替我|请)(?:记录|安排|记|加)|(?:加入|放进|列入).{0,8}(?:待办|日程|日历)|^(?:待办|日程|记录|随记)[：:]/.test(text);
}
function assistantPrompt(now){
 return '你是生活助手，只整理用户要求创建的项目，无权执行操作。当地时间 '+dayKey(now)+' '+clock(now)+' 星期'+'日一二三四五六'[now.getDay()]+
  '。根据此时间换算今天、明晚、下周等相对日期。只返回 JSON 对象，不要代码围栏、解释或完成声明。'+
  '格式 {"items":[{"kind":"task","title":"简短标题","body":"补充内容","day":"YYYY-MM-DD","start":"HH:mm","end":"","alarm":"YYYY-MM-DD HH:mm"}]}。'+
  '每项 kind 只能是 note 随记、diary 日记、task 待办、event 日程。记录已发生的事并保留时长和细节。未来行动用待办，有明确起止或时长的活动用日程。多个意图分别列出，最多 8 项，避免重复。'+
  '标题最多96字，内容最多1500字。缺省内容和时间用空字符串。记录未指定日期用今天，待办未指定日期留空。24小时制，日程须同日且结束晚于开始，缺起止时间留空由用户补充，不擅自填时长。仅在用户要求提醒时填写 alarm，使用完整本地日期与时间。'+
  '如提醒时间不明确、日期有歧义、跨日或请求不完整，返回 {"items":[],"question":"需要用户补充的简短问题"}。不支持删除、修改、重复安排或查询，遇到这些请求返回 {"items":[]}。';
}
function parsePlan(raw){
 const data=JSON.parse(raw.trim().replace(/^```(?:json)?\s*([\s\S]*?)\s*```$/i,'$1'));
 if(!Array.isArray(data?.items)||data.items.length>8||Object.keys(data).some(k=>!['items','question'].includes(k)))throw Error('无效项目');
 if(!data.items.length){
  if(data.question&&typeof data.question==='string'&&data.question.length<=180&&/[?？]$/.test(data.question.trim()))
   return {reply:'尚未添加。'+data.question,plan:{state:'question'}};
  return {reply:'没有可添加的项目。可以告诉我想记录的内容，或要安排的事情和时间。',plan:{state:'question'}};
 }
 const rows=data.items.map(item=>{
  if(typeof item?.kind!=='string'||!Object.hasOwn(planTypes,item.kind)||Object.keys(item).some(k=>!['kind','title','body','day','start','end','alarm'].includes(k)))throw Error('无效类型');
  const read=(k,max)=>{
   const s=item[k]??'';
   if(typeof s!=='string'||s.length>max||s.includes('\0'))throw Error('无效字段');
   return s.trim();
  };
  const title=read('title',96),day=read('day',10),start=read('start',5),end=read('end',5),alarm=read('alarm',16).replace('T',' ');
  const dateOk=d=>/^\d{4}-\d\d-\d\d$/.test(d)&&dayKey(new Date(d+'T12:00'))===d;
  const timeOk=s=>/^([01]\d|2[0-3]):[0-5]\d$/.test(s);
  if(!title||/[\r\n]/.test(title)||day&&!dateOk(day)||start&&!timeOk(start)||end&&!timeOk(end)||
    alarm&&(!dateOk(alarm.slice(0,10))||alarm[10]!==' '||!timeOk(alarm.slice(11))))throw Error('格式无效');
  return [uid(),planTypes[item.kind][0],title,read('body',1500),day,start,end,'','0',alarm];
 });
 if(new Set(rows.map(r=>JSON.stringify(r.slice(1)))).size!==rows.length)throw Error('重复项目');
 return {reply:'整理了 '+rows.length+' 项，请核对后再添加。',plan:{state:'pending',rows}};
}
function planButton(input){
 const b=button('生活助手',()=>{assistantMode=!assistantMode;update();input.focus()},'assistant-mode','spark');
 function update(){
  b.setAttribute('aria-pressed',String(assistantMode));
  input.placeholder=assistantMode?'例如，帮我记下今天读书 30 分钟，明早 9 点提醒我还书':'和'+prefs.name+'说说话…';
 }
 b.title='将这条消息整理为待办、记录或日程';b.disabled=!!active;update();return b;
}
function planView(t){
 const {state,rows=[]}=t.plan,box=el('div','plan-box');
 if(state==='question'){
  box.append(button('补充原请求',()=>{
   if(draft.trim())throw Error('请先处理输入框里的草稿。');
   draft=t.text+' ';assistantMode=true;showThread();$('.entry textarea').focus();
  },'link'));return box;
 }
 const group=selected;
 for(const [,k,title,body,day,start,end,,,alarm] of rows){
  const [,name,sym]=Object.values(planTypes).find(v=>v[0]===k);
  const when=[day||'未排期',start+(end?' – '+end:''),alarm?'提醒 '+alarm:''].filter(Boolean).join(' · ');
  const content=el('div','grow',el('b','',title),el('div','plan-when',when));
  if(body)content.append(el('div','plan-body',body));
  box.append(el('div','plan-line',el('span','plan-tag k'+k,icon(sym),name),content));
 }
 const actions=el('div','plan-actions');
 if(state==='pending'){
  actions.append(el('small','grow','尚未写入'),button('核对并添加',()=>reviewPlan(t,group),'action'));
 }else if(state==='saved'){
  actions.append(button('查看今天',()=>switchPage('today'),'link'),button('撤销本次添加',()=>commitPlan(t,group,rows,true),'link plan-undo'));
 }
 for(const b of actions.querySelectorAll('button'))b.disabled=!!active||writingPlan;
 if(actions.childElementCount)box.append(actions);
 return box;
}
function reviewPlan(t,group){
 if(active||writingPlan||t.plan.state!=='pending'||group!==selected)return;
 const list=el('div','plan-list'),confirm=button('',save,'action');
 const choices=t.plan.rows.map((r,i)=>{
  const card=el('div','plan-card');
  const check=toggle('添加第 '+(i+1)+' 项',true),include=check.firstChild;include.name='include';
  const type=el('select','');type.name='kind';type.setAttribute('aria-label','类型');
  for(const [k,name] of Object.values(planTypes))type.add(new Option(name,k));
  type.value=r[1];
  const header=el('div','plan-fields',check,type,field('日期','day',r[4],'date'));
  const title=field('标题','title',r[2]);
  const times=el('div','plan-fields',field('开始','start',r[5],'time'),field('结束','end',r[6],'time'));
  const body=field('内容','body',r[3],'textarea',1500);
  const extra=el('details','',el('summary','','内容与提醒'),body,field('提醒时间（可选）','alarm',r[9].replace(' ','T'),'datetime-local'));
  extra.open=!!r[9]||!!r[3];
  function sync(){
   times.hidden=!['3','6'].includes(type.value)&&!r[5]&&!r[6];
   card.classList.toggle('skipped',!include.checked);
   for(const f of card.querySelectorAll('input,textarea,select'))if(f!==include)f.disabled=!include.checked;
  }
  type.onchange=sync;include.onchange=()=>{sync();update()};
  card.append(header,title,times,extra);sync();list.append(card);
  return ()=>{
   if(!include.checked)return null;
   const get=name=>card.querySelector('[name="'+name+'"]').value;
   const k=type.value,day=get('day'),title=get('title').trim(),alarm=get('alarm').replace('T',' ');
   const start=times.hidden?'':get('start'),end=times.hidden?'':get('end');
   const invalid=msg=>{card.scrollIntoView({block:'nearest'});throw Error('第 '+(i+1)+' 项，'+msg)};
   if(card.querySelector('input:invalid'))invalid('请检查日期或时间是否完整。');
   if(!title)invalid('请填写标题。');
   if(!day&&(k!=='3'||start||end||alarm))invalid('请填写日期。');
   if((k==='6'&&(!start||!end))||(end&&(!start||end<=start)))invalid('请补齐同一天的起止时间，结束需晚于开始。');
   if(alarm&&new Date(alarm.replace(' ','T')).getTime()<=Date.now())invalid('请把提醒设在未来，或清空提醒时间。');
   return [r[0],k,title,get('body'),day,start,end,'','0',alarm];
  };
 });
 function update(){
  const n=list.querySelectorAll('[name=include]:checked').length;
  confirm.textContent='确认添加 '+n+' 项';confirm.disabled=!n;
 }
 async function save(){
  const rows=choices.map(read=>read()).filter(Boolean);
  if(!rows.length)return;
  if(new Set(rows.map(r=>JSON.stringify(r.slice(1)))).size!==rows.length)throw Error('有完全相同的项目，请取消重复项。');
  await commitPlan(t,group,rows,false);
 }
 list.oninput=()=>{const error=$('dialog .error');if(error)error.textContent=''};
 update();
 modal('核对生活安排',el('p','hint','仅添加勾选的项目。'+(temporary?'临时聊天结束后，已添加的生活记录仍会保留。':'')+'已开启生活同步时，新增内容也会同步。'),
  list,el('div','buttons',cancel(),confirm));
}
async function commitPlan(t,group,rows,undo){
 if(writingPlan||active||group!==selected||!turns.includes(t)||t.plan.state!==(undo?'saved':'pending'))return;
 writingPlan=true;
 const next={...t,reply:(undo?'已撤销 ':'已添加 ')+rows.length+' 项。',plan:{state:undo?'undone':'saved',rows}};
 const lock=e=>e.preventDefault();
 dlg.addEventListener('cancel',lock);
 const form=dlg.querySelector('.plan-list');
 const actions=form?.nextElementSibling;
 if(form){form.inert=true;actions.inert=true}
 try{
  await rpc(undo?'undoBatch':'createBatch',temporary?'':group,t.id,temporary?'':JSON.stringify(next),...rows.flat());
 }catch(e){
  if(e.message.includes('超时'))throw Error('写入状态未确认，请重新打开会话和仪表盘核对。');
  throw Error(undo?'无法撤销，记录可能已修改或删除。请核对生活记录。':'整批未能保存，请检查各项内容或重新打开会话。');
 }finally{
  writingPlan=false;dlg.removeEventListener('cancel',lock);if(form){form.inert=false;actions.inert=false}
 }
 Object.assign(t,next);
 if(form&&dlg.contains(form))closeDialog();
 if(group===selected&&section==='chat'){
  const article=$('#companion article'),offset=article.scrollTop;
  showThread();
  if(t!==turns.at(-1))$('#companion article').scrollTop=offset;
 }
 for(const k in offsets)offsets[k]=0;
 await refreshHome(true);
 notice(next.reply,undo?null:async()=>{
  if(selected!==group||!turns.includes(t)||active)throw Error('请回到原会话，使用卡片上的撤销按钮。');
  await commitPlan(t,group,rows,true);
 });
}
