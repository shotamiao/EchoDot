const $=s=>document.querySelector(s),view=$('#view'),tools=$('#tools'),shade=$('#shade'),panel=$('#panel');
const paths={
 shield:'M12 3l8 3v5c0 5-3 8-8 11-5-3-8-6-8-11V6z M8.5 12l2.5 2.5 4.5-5',
 history:'M4 10A8.5 8.5 0 1 1 5 17 M4 4v6h6 M12 7v5l3 2',
 send:'M12 19V5 M5 12l7-7 7 7',stop:'M6 6h12v12H6z',
 memory:'M12 21S2 15 2 8a5 5 0 0 1 10-1 5 5 0 0 1 10 1c0 7-10 13-10 13z',
 pen:'M4 16L16 4l4 4L8 20l-5 1z M14 6l4 4',
 task:'M5 5h14v14H5z M8 12l3 3 5-6',
 calendar:'M5 5h14q2 0 2 2v12q0 2-2 2H5q-2 0-2-2V7q0-2 2-2M7 3v4m10-4v4M3 10h18M8 14h1m5 0h1m-7 3h1',
 habit:'M20 9a9 9 0 1 1-6-6M8 11l4 4 9-11',
 review:'M4 4v16h17M9 15v-4m5 4V5m5 10V9',
 ai:'M4 17l1-3a8 8 0 1 1 5 5l-6 1zM9 10h.1m5 0h.1M10 14q2 1 4 0',
 prev:'M15 5l-7 7 7 7',next:'M9 5l7 7-7 7',close:'M6 6l12 12M6 18L18 6',
 add:'M12 5v14M5 12h14',yes:'M5 12l5 5L20 6',more:'M5 12h.2m6.8 0h.2m6.8 0h.2',
 settings:'M3 8h5m4 0h9M3 16h10m4 0h4M8 6h4v4H8zM13 14h4v4h-4z',
 arrow:'M4 12h16m-6-6 6 6-6 6'
};
const pages={calendar:'日历',habit:'习惯',review:'复盘',ai:'小铃'},types=['随记','日记','备忘','待办','目标','里程碑','日程'];
function el(tag,parent,cls='',text=''){
  const n=document.createElement(tag);n.className=cls;n.textContent=text;if(parent)parent.append(n);return n;
}
const div=(p,c='',t)=>el('div',p,c,t);
const sub=(p,t)=>el('p',p,'sub',t);
function svg(p,viewBox='0 0 24 24'){
  const s=document.createElementNS('http://www.w3.org/2000/svg','svg');
  s.setAttribute('viewBox',viewBox);s.setAttribute('aria-hidden','true');p.append(s);return s;
}
function shape(s,d,fill='none',stroke='none'){
  const n=document.createElementNS(s.namespaceURI,'path');
  for(const [k,v] of Object.entries({d,fill,stroke,'stroke-width':1.8,'stroke-linecap':'round','stroke-linejoin':'round'}))n.setAttribute(k,v);
  s.append(n);
}
function icon(b,name){shape(svg(b),paths[name],'none','currentColor');}
let notifyTimer;
function notify(s){
  const n=$('#toast');n.textContent=s;n.hidden=false;clearTimeout(notifyTimer);notifyTimer=setTimeout(()=>n.hidden=true,3400);
}
const fail=e=>notify(e?.message||'操作未完成');
function btn(p,label,fn,cls='',ico='',alt=''){
  const b=el('button',p,cls);b.type='button';
  if(ico)icon(b,ico);if(label)b.append(label);
  if(alt){b.setAttribute('aria-label',alt);b.title=alt;}
  b.onclick=async()=>{if(b.busy)return;b.busy=true;try{await fn(b);}catch(e){fail(e);}finally{b.busy=false;}};
  return b;
}
function field(p,label,value='',max=96,kind='text',hint=''){
  const l=el('label',p,'',label),x=el(kind==='area'?'textarea':'input',l);
  if(kind!=='area')x.type=kind;
  x.autocomplete='off';x.spellcheck=false;x.maxLength=max;x.value=value;x.placeholder=hint;return x;
}
function check(p,label,on=false){
  const line=el('label',p,'check'),c=el('input',line);c.type='checkbox';c.checked=on;line.append(label);return c;
}
function empty(p,s,label,fn){const e=div(p,'empty',s);if(label){el('br',e);btn(e,label,fn,'soft');}}
function hide(){shade.hidden=true;panel.replaceChildren();$('#layout').inert=false;document.body.style.overflow='';}
function dismissSheet(){
  const sheet=panel.firstElementChild;
  if(sheet?.onReturn)return sheet.onReturn();
  hide();
}
function dialog(title){
  clearTimeout(notifyTimer);$('#toast').hidden=true;
  $('#panel-title').textContent=title;panel.replaceChildren();shade.hidden=false;$('#layout').inert=true;
  document.body.style.overflow='hidden';panel.scrollTop=0;$('#dismiss').focus();return div(panel,'stack');
}
function confirmAction(title,description,doIt,label='确认'){
  const p=dialog(title);el('p',p,'',description);btn(p,label,doIt,'primary');btn(p,'取消',hide);
}
const pad=n=>String(n).padStart(2,'0'),iso=d=>[d.getFullYear(),pad(d.getMonth()+1),pad(d.getDate())].join('-');
const today=()=>iso(new Date()),date=s=>new Date(s+'T12:00:00');
function shift(s,n){const d=date(s);d.setDate(d.getDate()+n);return iso(d);}
const month=s=>s.slice(0,7)+'-01';
function move(s,n){const d=date(month(s));d.setMonth(d.getMonth()+n);return iso(d);}
const monday=s=>shift(s,-((date(s).getDay()+6)%7)),week='一二三四五六日';
const md=s=>+s.slice(5,7)+'月'+ +s.slice(-2)+'日',wd=s=>'周'+week[(date(s).getDay()+6)%7];
const monthName=s=>s.slice(0,4)+' 年 '+ +s.slice(5,7)+' 月';
const arr=(n,f)=>Array.from({length:n},(_,i)=>f(i));
function range(start,end){let days=[];for(let d=start;d<=end&&days.length<400;d=shift(d,1))days.push(d);return days;}
function uuid(){return Array.from(crypto.getRandomValues(new Uint8Array(16)),v=>v.toString(16).padStart(2,'0')).join('');}
const directChat=window.Journal?.openChat?.()===true;
let page=directChat?'ai':'calendar',day=today(),period='week',generation=0;
async function saved(msg='已保存'){
  hide();await render();notify(msg);
}
function cover(p,title,subtitle){
  const c=div(p,'card cover');el('h2',c,'',title);sub(c,subtitle);
  const s=svg(c,'0 0 250 125');s.classList.add('land');s.setAttribute('preserveAspectRatio','xMaxYMax slice');
  shape(s,'M184 39a15 15 0 1 1 30 0a15 15 0 1 1-30 0','#edaa72');
  shape(s,'M0 125Q50 117 116 76T260 51V125Z','#a1c7b4');
  shape(s,'M0 125Q78 76 159 91T258 56V130H0','#659e8d');
  shape(s,'M46 125Q130 112 176 93T255 82V130H46','#306f64');
  shape(s,'M113 41q4-1 8 4 3-7 9-7m10-11q3 0 6 3 2-5 6-5','none','#547e73');
}
function pager(p,title,fn){
  const r=div(p,'row');el('h2',r,'',title);const g=div(r,'line');
  btn(g,'',()=>fn(-1),'mini','prev','上一期');btn(g,'',()=>fn(1),'mini','next','下一期');
}
function recordLine(p,id,k,title,info,txt){
  const b=btn(p,'',()=>openNote(id),'item');
  el('span',b,'',info||types[k]);const t=div(b,'flex');el('strong',t,'',title);if(txt)el('small',t,'clip',txt);
}
async function openNote(id){
  const row=(await rpc('entry',id))[0];if(!row)return notify('这条记录已移除');
  const [title,body,k,d]=row,p=dialog(types[k]+(d?' · '+md(d):''));
  el('h2',p,'',title);el('p',p,'prose',body);
  const actions=div(p,'line');btn(actions,'用小铃整理',()=>useText(title+'\n'+body,'sort','',[id]),'soft');
  if(+k===4)btn(actions,'拆分目标',()=>useText(title+'\n'+body,'plan',id),'soft');
  if(!demo)btn(actions,'打开原记录',()=>{keepCompanion();return rpc('open',id);},'primary');
}
function write(kind,title='',body='',d=day,sources=[]){
  const p=dialog('写'+types[kind]),n=field(p,'标题',title),t=field(p,'正文',body,8192,'area'),when=field(p,'日期',d,10,'date');
  btn(p,'保存到'+types[kind],async()=>{
    if(!n.value.trim()||!when.value)return notify('请填写标题和日期');
    await unlockModule('notes');
    const row=[uuid(),kind,n.value.trim(),t.value,when.value,''];
    if(mobileLife&&sources.length)await rpc('derived',sources.join(''),...row);
    else await rpc('insert',...row);
    await saved();
  },'primary');
}
async function calendar(root){
  btn(tools,'今天',()=>{day=today();return render();},'soft');
  btn(tools,'新建',()=>{const p=dialog('新建 · '+md(day));for(const k of [1,2,3,4])btn(p,types[k],()=>write(k),'soft');},'primary','add');
  const grid=div(root,'split'),left=div(grid,'stack'),cal=div(left,'card calendar'),right=div(grid,'card');
  const start=month(day),end=shift(move(day,1),-1),chosen=day;
  pager(cal,monthName(day),n=>{day=move(day,n);return render();});
  const g=div(cal,'grid');
  for(const d of week)el('small',g,'',d);
  const data=await rpc('month',start,end),marked=new Set(data.map(x=>x[0]));
  arr((date(start).getDay()+6)%7,()=>div(g));
  for(const d of range(start,end)){
    const b=btn(g,String(+d.slice(-2)),()=>{day=d;return render();},(d===today()?'today ':'')+(d===chosen?'chosen':''),'',d+(marked.has(d)?' 有记录':''));
    if(marked.has(d))b.dataset.has='';
    b.setAttribute('aria-pressed',d===chosen);
  }
  const foot=div(cal,'row foot');sub(foot,'本月有记录 '+marked.size+' 天');btn(foot,'本月复盘',()=>{period='month';return go('review');},'chip','review');
  const h=div(right,'row');el('h2',h,'',md(chosen)+' · '+wd(chosen));
  btn(h,'写日记',()=>write(1),'soft chip');
  async function list(offset){
    const rows=await rpc('day',chosen,offset);
    if(!rows.length&&!offset)empty(right,'这一天还没有安排。','记一件待办',()=>write(3));
    for(const [id,k,title,body,time,end,done] of rows.slice(0,30))
      recordLine(right,id,k,title,time||types[k],(time?types[k]+(end?' 至 '+end:'')+'  ':'')+(+done?'已完成  ':'')+body);
    if(rows.length>30)btn(right,'更多记录',async b=>{await list(offset+30);b.remove();});
  }
  await list(0);
}
async function habits(root){
  const first=monday(day),last=shift(first,6),now=today(),days=range(first,last);
  const [all,marks]=await Promise.all([rpc('habits'),rpc('ticks',shift(first,-366),last)]);
  const active=all.filter(r=>!+r[3]),done=new Set(marks.map(([id,d])=>id+d));
  function addHabit(){
    const p=dialog('新增每日习惯'),name=field(p,'习惯名称','',48,'text','例如 睡前读十页'),since=field(p,'开始日期',now,10,'date');
    since.max=now;
    btn(p,'添加习惯',async()=>{if(!name.value.trim()||!since.value||since.value>now)return notify('请填写名称并选择开始日期');
      await rpc('insert',uuid(),2,name.value.trim(),'#ED10:habit',since.value,'');day=now;await saved('已添加习惯');},'primary');
  }
  btn(tools,'本周',()=>{day=now;return render();},'soft');btn(tools,'新习惯',addHabit,'primary','add');
  const stack=div(root,'stack');
  const count=active.filter(([id])=>done.has(id+now)).length;
  cover(stack,days.includes(now)?'今天已打卡 '+count+' / '+active.length:'这一周的足迹','点击圆圈打卡，再点一次撤销。');
  const card=div(stack,'card');
  pager(card,md(first)+' – '+md(last),n=>{day=shift(day,n*7);return render();});
  const head=div(card,'habit head');sub(head,'每日习惯').classList.add('name');
  for(const d of days){const c=div(head);el('small',c,'',wd(d));el('strong',c,'',+d.slice(-2));if(d===now)c.style.color='var(--accent)';}
  div(head,'more');
  for(const [id,name,since] of active){
    const r=div(card,'habit'),n=div(r,'name');el('strong',n,'',name);let streak=0;
    const until=last<now?last:now;
    if(first<=now){
      let d=until===now&&!done.has(id+now)?shift(now,-1):until;
      while(streak<366&&done.has(id+d)){streak++;d=shift(d,-1);}
    }
    el('small',n,'',days.filter(d=>done.has(id+d)).length+' 天'+(streak?' · 连续 '+streak+(streak===366?'+':'')+' 天':''));
    for(const d of days){
      const on=done.has(id+d);
      const b=btn(r,'',async()=>{if(on)await rpc('uncheck',id,d);else await rpc('check',uuid(),id,d);await render();},on?'dot active':'dot',on?'yes':'',name+' '+d);
      b.disabled=d>now||d<since;b.setAttribute('aria-pressed',on);
    }
    btn(r,'',()=>confirmAction('归档习惯','归档「'+name+'」后保留过去的打卡，随时可以恢复。',async()=>{await rpc('archive',id);await saved('已归档');},'归档'),'more','more','管理'+name);
  }
  if(!active.length)empty(card,'从一件每天可以做的小事开始。','新增习惯',addHabit);
  if(all.length>active.length)btn(stack,'已归档 · '+(all.length-active.length),()=>{
    const p=dialog('已归档');for(const [id,name,,archived] of all)if(+archived)btn(p,'恢复 · '+name,async()=>{await rpc('restore',id);await saved();},'soft');
  });
}
async function review(root){
  const weekly=period==='week',start=weekly?monday(day):month(day),end=weekly?shift(start,6):shift(move(start,1),-1);
  const days=range(start,end),title=weekly?'周复盘':'月复盘';
  const group=div(tools,'segment');
  for(const [k,label] of [['week','按周'],['month','按月']])btn(group,label,()=>{period=k;return render();},period===k?'selected':'');
  const [data,marks,all]=await Promise.all([rpc('month',start,end),rpc('ticks',start,end),rpc('habits')]);
  const sum=i=>data.reduce((a,r)=>a+Number(r[i]),0);
  const left=div(root,'stack');
  const block=div(left,'card');
  pager(block,weekly?start.slice(0,4)+' · '+md(start)+' – '+md(end):monthName(start),n=>{day=weekly?shift(start,n*7):move(start,n);return render();});
  const stats=div(block,'metrics');
  for(const [label,n] of [['有记录的天数',data.length],['已完成待办',sum(4)+' / '+sum(3)],['习惯打卡',marks.length]]){
    const c=div(stats);el('b',c,'',n);el('small',c,'',label);
  }
  const chart=div(block,'chart'),max=Math.max(1,...data.map(r=>+r[1]));
  for(const d of days){
    const n=+(data.find(x=>x[0]===d)?.[1]||0),b=btn(chart,'',()=>{day=d;return go('calendar');},day===d?'active':'','查看'+d+' · '+n+' 条');
    b.style.height=Math.max(4,82*n/max)+'%';if(weekly)el('b',b,'',n);
  }
  const axis=div(block,'chart-axis');axis.style.setProperty('--days',days.length);
  days.forEach((d,i)=>{
    if(weekly)el('small',axis,'',wd(d));
    else if(i%5===0&&i<days.length-2)el('small',axis,'',+d.slice(-2)).style.gridColumn=(i+1)+' / span 2';
  });
  sub(block,'每日记录按所选日期统计。待办按安排日期和当前状态计算。').classList.add('foot');
  const split=div(left,'split'),habit=div(split,'card'),notes=div(split,'card stack');
  const h=div(habit,'row');el('h2',h,'','打卡天数');btn(h,'习惯',()=>go('habit'),'chip','next');
  const lines=[];
  for(const [id,name,since,arch] of all){
    const count=marks.filter(x=>x[0]===id).length;
    if(since>end||(+arch&&!count))continue;
    const r=div(habit,'row');el('span',r,'',name);el('small',r,'',count+' 天');
    el('i',div(habit,'bar')).style.width=(100*count/days.length)+'%';
    lines.push(name+' '+count+' 天');
  }
  if(!lines.length)sub(habit,'这一期还没有习惯。');
  if(companion){
    // Goals stay in the local review, outside the summary sent to the composer.
    const goals=div(left,'card');
    el('h2',goals,'','目标进展');
    sub(goals,'按本期排到的待办统计，点目标可打开原记录。');
    async function goalPage(offset){
      const rows=await rpc('goals',start,end,offset);
      if(!offset&&!rows.length)sub(goals,'这一期还没有排入目标的待办。');
      for(const [id,name,total,done] of rows.slice(0,40)){
        const row=btn(goals,'',()=>{keepCompanion();return rpc('open',id);},'item goal-open');
        el('strong',row,'flex',name);
        el('small',row,'',done+' / '+total);
        icon(row,'next');
        el('i',div(goals,'bar')).style.width=(100*Number(done)/Number(total))+'%';
      }
      if(rows.length>40)btn(goals,'更多目标',async b=>{await goalPage(offset+40);b.remove();});
    }
    await goalPage(0);
  }
  el('h2',notes,'','回看这段时间');
  const summary=start+' 至 '+end+'\n有记录 '+data.length+' 天，共 '+sum(1)+' 条，日记 '+sum(2)+' 篇，备忘 '+sum(6)+' 条，日程 '+sum(5)+' 项，待办完成 '+sum(4)+' / '+sum(3)+'，习惯打卡 '+marks.length+' 次。';
  sub(notes,summary.split('\n')[1]);
  btn(notes,'写'+title,()=>write(1,title+' · '+md(start),summary+'\n'+lines.join('\n')+'\n\n最想记住的事\n\n遇到的困难\n\n下一步\n',today()<end&&today()>=start?today():end),'primary');
  btn(notes,'让小铃帮我回顾',()=>useText(summary,'review'),'soft');
}
async function render(){
  mobileComposer.detach?.();
  const seq=++generation;
  document.body.classList.toggle('chatting',page==='ai');
  document.body.classList.toggle('pocket',page==='ai'&&!!companion);
  document.body.classList.toggle('mobile-journal',page!=='ai'&&!!companion);
  document.body.classList.toggle('direct-chat',directChat && page==='ai');
  hide();tools.replaceChildren();view.replaceChildren();
  $('h1').textContent=pages[page]+(demo && page!=='ai'?' · 预览':'');
  for(const b of $('#pages').children){b.classList.toggle('selected',b.dataset.page===page);b.setAttribute('aria-current',b.dataset.page===page?'page':'false');}
  const root=div(view);
  try{await ({calendar,habit:habits,review,ai:assistant})[page](root);}
  catch(e){if(generation===seq){root.replaceChildren();empty(root,'暂时无法读取本机资料。','重试',render);fail(e);}}
}
async function unlockModule(name){
  if(window.Journal?.hasModuleLock?.())await rpc('unlock',name);
}
async function go(p){
  await unlockModule(p==='ai'?'chat':'notes');
  const leaving=page==='ai'&&p!=='ai'&&companion;
  if(leaving)companion.exitChat();
  if(p==='habit'&&window.Journal?.habitPage){
    if(leaving){page='calendar';await render();}
    window.Journal.habitPage(day);return;
  }
  page=p;window.scrollTo(0,0);return render();
}
// Android owns the four destinations. Hiding this view must never select another thread.
const inShell=directChat&&window.Journal?.inShell?.()===true;
let shellShown=true,parked=null,restoreFrame=0;
function installShell(){
  document.body.classList.add('in-shell');
  function restorePosition(){
    if(!shellShown||!parked)return;
    const list=$('.conversation');
    if(!list?.clientHeight)return;
    list.scrollTop=parked.end?list.scrollHeight:parked.top;
    parked=null;
  }
  window.shellVisibility=(shown,dark)=>{
    document.body.dataset.appearance=dark?'dark':'light';
    if(shown===shellShown)return;
    shellShown=shown;
    cancelAnimationFrame(restoreFrame);
    if(!shown){
      const list=$('.conversation');
      if(list?.clientHeight&&!parked)parked={
        top:list.scrollTop,end:list.scrollHeight-list.scrollTop-list.clientHeight<40
      };
      document.activeElement?.blur();
      try{companion.flush();}catch(error){fail(error);}
    }else{
      restoreFrame=requestAnimationFrame(()=>{restoreFrame=requestAnimationFrame(restorePosition);});
    }
  };
  window.addEventListener('resize',()=>{if(shellShown&&parked)requestAnimationFrame(restorePosition);});
  window.shellVisibility(true,window.Journal.darkTheme?.()??matchMedia('(prefers-color-scheme: dark)').matches);
  let ready=render();
  window.shellTarget=(kind,value)=>{
    ready=ready.then(async()=>{
      if(!shellShown)return;
      if(kind==='models')return config();
      if(kind==='checkIn'&&companion.care)return companion.care.openNotice(value);
      if(kind==='review')return offerReviewed(value);
      if(kind==='target'){parked=null;return companion.openFound(value);}
    }).catch(fail);
    return ready;
  };
  return ready;
}
function start(){
  window.flushJournal=()=>companion?.flush();
  resumeCompanion();
  if(!inShell)for(const [k,label] of Object.entries(pages))btn($('#pages'),label,()=>go(k),'',k).dataset.page=k;
  icon($('#dismiss'),'close');$('#dismiss').onclick=dismissSheet;
  icon($('#up'),'prev');$('#up').onclick=$('#back').onclick=()=>{
    if(inShell){
      try{companion.flush();}catch(error){return fail(error);}
      return window.Journal.post('0|back');
    }
    try{if(page==='ai'&&companion)companion.exitChat();else keepCompanion();}catch(e){return fail(e);}
    return demo?notify('本地演示使用虚构记录'):rpc('back');
  };
  window.studioBack=()=>{if(!shade.hidden)dismissSheet();else if(!directChat && page!=='calendar')go('calendar');else $('#back').click();};
  document.addEventListener('keydown',e=>{if(e.key==='Escape'){e.preventDefault();window.studioBack();}});
  if(inShell&&companion)return installShell();
  if(directChat&&companion){
    const checkIn=window.Journal.careTarget?.();
    if(checkIn&&companion.care)return render().then(()=>companion.care.openNotice(checkIn)).catch(fail);
    const review=window.Journal.reviewTarget?.();
    if(review)return render().then(()=>offerReviewed(review)).catch(fail);
    const link=window.Journal.searchTarget?.();
    if(link){
      try{return companion.openFound(link);}
      catch(error){render().then(()=>fail(error));return;}
    }
  }
  render();
}
