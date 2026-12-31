// Android's local, opt-in check-ins. Time parsing and consent flows adapted from fluent/chat_care.py.
function createCheckIns({port,current,thread,message,idle,activate,jump,isTemp}){
  if(port.supportsCare?.()!==true)return null;
  const levels=[['0','关闭'],['1','只按约定'],['2','约定和每日问候']];
  const stamp=d=>iso(d)+' '+pad(d.getHours())+':'+pad(d.getMinutes());
  const now=()=>stamp(new Date());
  const local=s=>s.replace(' ','T');
  const timeOf=input=>input.value.replace('T',' ');
  function when(s){
    const d=s.slice(0,10);
    return (d===today()?'今天':d===shift(today(),1)?'明天':d.slice(0,4)===today().slice(0,4)?md(d)+' '+wd(d):d)+' '+s.slice(11);
  }
  function valid(s){
    const d=new Date(local(s));
    return s>now()&&Number.isFinite(d.getTime())&&stamp(d)===s;
  }
  // Only offer a suggestion for one unambiguous day + range. Never queue it without a tap.
  function suggest(item){
    const dates=item.question.match(/今天|明天|后天/g);
    if(dates?.length!==1||!item.at)return '';
    const text=item.question.replace(/[一二三四五六七八九两]/g,c=>'1234567892'['一二三四五六七八九两'.indexOf(c)])
      .replace(/([1-5]?)十(\d?)/g,(_,t,u)=>(t||'1')+(u||'0'));
    const clock='(上午|下午|晚上)?\\s*(\\d{1,2})(?:点(半|\\d{1,2}分?)?|[:：](\\d\\d))';
    const spans=Array.from(text.matchAll(new RegExp(clock+'\\s*(?:到|至|[-~～])\\s*'+clock,'g')));
    if(spans.length!==1)return '';
    const match=spans[0];
    function at(i){
      const d=new Date(item.at);
      d.setDate(d.getDate()+['今天','明天','后天'].indexOf(dates[0]));
      let h=Number(match[i+1]),period=match[i]||match[1];
      if(h<12&&(period==='下午'||period==='晚上'))h+=12;
      const digit=match[i+2]||match[i+3]||'0',m=digit==='半'?30:Number(digit.replace('分',''));
      if(h>23||m>59)return NaN;
      d.setHours(h,m,0,0);
      return d.getHours()===h&&d.getMinutes()===m?d.getTime():NaN;
    }
    const start=at(1),end=at(5);
    if(!(end>start))return '';
    const value=stamp(new Date(end+300000));
    return valid(value)?value:'';
  }
  function identity(){
    if(page!=='ai'||isTemp())throw Error('请在普通会话里设置主动关心。');
    idle();companion.assertCurrent();
    const r=current();
    return {id:r.id,session:r.current,name:r.name,life:r.life};
  }
  function matches(c){
    return page==='ai'&&!isTemp()&&current().id===c.id&&current().current===c.session;
  }
  async function read(c){
    const [cfg,[primary],...items]=await rpc('careRead',c.id);
    return {cfg,primary:primary==='1',items};
  }
  async function settings(){
    const c=identity(),panel=dialog('主动关心');
    sub(panel,'正在读取约定…');
    const {cfg,primary,items}=await read(c);
    if(!panel.isConnected||!matches(c))return;
    panel.replaceChildren();
    const [mode,gap,quota,from,to,pause,daily]=cfg;
    const group=div(panel,'preference-rows');
    btn(group,c.name+' · '+levels[Number(mode)][1]+'  ›',()=>edit(c,cfg,items),'talk-choice');
    if(mode!=='0'){
      sub(panel,(mode==='2'?'每天 '+daily+' 问候 · ':'')+'每次至少间隔 '+gap+' 分钟，每天最多 '+quota+' 次。');
      if(from)sub(panel,from+' 至 '+to+' 免打扰'+(pause>now()?' · 已暂停至 '+when(pause):''));
      else if(pause>now())sub(panel,'已暂停至 '+when(pause));
      if(!primary)sub(panel,'这台设备没有设为主提醒端，到点会跳过。可在同步设置中调整。');
    }else sub(panel,'由你决定什么时候再聊。约定只留在本机，到点不会自动请求模型。');
    if(mode==='0'){
      btn(panel,'设置主动关心',()=>edit(c,cfg,items),'primary');
      return;
    }
    if(c.life)btn(panel,'选一项日程，结束后问候',()=>events(c),'sheet-action','calendar');
    el('h3',panel,'','我的约定'+(items.length?' · '+items.length:''));
    if(!items.length)sub(panel,'还没有单次约定。点聊天消息旁的「···」，选「稍后关心我」。');
    const list=div(panel,'stack');let shown=0;
    function more(){
      const end=Math.min(shown+12,items.length);
      for(;shown<end;shown++){
        const [id,,session,turn,event,due,delivered]=items[shown];
        const box=div(list,'memory-item');
        const topic=current().sessions.find(t=>t.id===session);
        el('strong',box,'',when(due)+(delivered==='1'?' · 已送达':''));
        sub(box,event?'日程结束 5 分钟后':turn?'聊天 · '+(topic?.title||'原会话'):'每日问候');
        const bar=div(box,'line');
        if(event&&c.life)btn(bar,'原日程',()=>source(c,id,event,settings),'soft');
        if(turn&&topic?.ids.includes(turn)){
          btn(bar,'原消息',()=>activate(r=>r.current=session,turn),'soft');
          if(delivered!=='1')btn(bar,'改时间',()=>plan(c,topic,turn,due,cfg,primary),'soft');
        }
        btn(bar,delivered==='1'?'知道了':'取消约定',async()=>{
          await rpc('careRemove',c.id,id);
          if(panel.isConnected&&matches(c)){await settings();refresh();}
        },delivered==='1'?'soft':'danger');
      }
      if(shown<items.length)btn(list,'更多约定',b=>{b.remove();more();},'soft');
    }
    more();
    sub(panel,'安静陪伴、暂停或免打扰时跳过，不会补发。取消约定会保留原聊天和日程。');
  }
  function inQuiet(time,from,to){
    return !!from&&(from<to?time>=from&&time<to:time>=from||time<to);
  }
  function edit(c,cfg,items,resume){
    const p=dialog(c.name+' 的主动关心');
    const fields=div(p,'preference-rows');
    const level=conversationStyle.selectRow(fields,'问候方式',levels,resume?'1':cfg[0]);
    const rest=div(p,'stack');
    const daily=field(rest,'每天问候时间',cfg[6],5,'time');
    const group=div(rest,'preference-rows');
    const gap=conversationStyle.selectRow(group,'最短间隔',[30,60,120,240,480].map(n=>[String(n),n<60?n+' 分钟':n/60+' 小时']),cfg[1]);
    const quota=conversationStyle.selectRow(group,'每日上限',[1,2,3,4,5].map(n=>[String(n),n+' 次']),cfg[2]);
    const quiet=check(rest,'设定免打扰时段',!!cfg[3]);
    const times=div(rest,'care-times');
    const from=field(times,'开始',cfg[3]||'22:00',5,'time'),to=field(times,'结束',cfg[4]||'08:00',5,'time');
    const pause=field(rest,'暂停至（可留空）',cfg[5]>now()?local(cfg[5]):'',16,'datetime-local');
    const actions=div(rest,'line');
    btn(actions,'暂停 24 小时',()=>{pause.value=local(stamp(new Date(Date.now()+86400000)));},'chip soft');
    btn(actions,'取消暂停',()=>{pause.value='';},'chip');
    const hint=sub(p,'');
    function draw(){
      rest.hidden=level.value==='0';daily.parentElement.hidden=level.value!=='2';times.hidden=!quiet.checked;
      hint.textContent=level.value==='0'?'关闭会取消这个角色的全部约定。':'系统免打扰和通知中心的设置仍然有效。关心只在本机主提醒端触发，不会调用模型。';
    }
    level.onchange=quiet.onchange=draw;draw();
    btn(p,'保存',async()=>{
      if(!matches(c))return;
      const enabled=level.value!=='0';
      if(enabled&&quiet.checked&&(!from.value||!to.value||from.value===to.value))return notify('请选择不同的免打扰开始和结束时间');
      if(level.value==='2'&&!daily.value)return notify('请选择每日问候时间');
      if(level.value==='2'&&quiet.checked&&inQuiet(daily.value,from.value,to.value)){
        daily.focus();return notify('每日问候落在免打扰时段，请调整时间');
      }
      if(enabled&&pause.value&&!valid(timeOf(pause)))return notify('请把暂停期限设在未来，或取消暂停');
      const values=enabled?[level.value,gap.value,quota.value,quiet.checked?from.value:'',quiet.checked?to.value:'',timeOf(pause),daily.value||cfg[6]]:['0',...cfg.slice(1,7)];
      async function save(button){
        await rpc('careSave',c.id,...values);
        if(!button.isConnected||!matches(c))return;
        refresh();
        if(enabled&&resume)return resume();
        return settings();
      }
      if(!enabled&&items.length)return confirmAction('关闭主动关心？','将取消 '+items.length+' 个约定，保留聊天和日程。',save,'确认关闭');
      return save(p);
    },'primary');
    btn(p,'取消',resume?hide:settings);
  }
  function warning(cfg,due){
    const [,gap,quota,from,to,pause,,last,used]=cfg;
    if(!due||!valid(due))return '';
    const time=due.slice(11);
    if(pause>due)return '这个时间还在暂停期，请调整时间。';
    if(inQuiet(time,from,to))return '这个时间在免打扰时段，请调整时间。';
    if(last&&last.slice(0,10)===due.slice(0,10)&&Number(used)>=Number(quota))return '当天问候已达上限，请换一天。';
    if(last&&new Date(local(due))-new Date(local(last))<Number(gap)*60000)return '离上次问候太近，请稍后一些。';
    return '';
  }
  function plan(c,topic,turn,existing,cfg,primary=true){
    const item=message(topic,turn),guess=existing||suggest(item);
    const p=dialog(existing?'调整问候时间':'稍后关心我');
    sub(p,item.question.slice(0,128));
    const input=field(p,'希望 '+c.name+' 什么时候再问你？',local(guess),16,'datetime-local');
    input.min=local(now());
    if(!existing&&guess)sub(p,'按原消息日期推算，预填了结束后 5 分钟。可以改时间。');
    if(!primary)sub(p,'这台设备当前不是主提醒端，到点会跳过。');
    const notice=sub(p,'');
    input.onchange=()=>notice.textContent=warning(cfg,timeOf(input));input.onchange();
    sub(p,'只在本机问候一次。到点时仍会遵守免打扰和每日上限。');
    btn(p,'确认时间',async()=>{
      const due=timeOf(input);
      if(!valid(due))return notify('请选择未来的日期和时间');
      if(warning(cfg,due))return notify(warning(cfg,due));
      if(!matches(c))return;
      await rpc('careWatch',c.id,topic.id,turn,'',due);
      if(p.isConnected&&matches(c)){hide();refresh();notify('已约好 · '+when(due));}
    },'primary');
    btn(p,'取消',hide);
  }
  async function schedule(item){
    const c=identity(),t=thread();
    if(!t?.ids.includes(item.id))return notify('原消息已移除');
    const p=dialog('稍后关心我');sub(p,'正在读取约定…');
    const {cfg,items,primary}=await read(c);
    if(!p.isConnected||!matches(c))return;
    if(cfg[0]==='0')return edit(c,cfg,items,()=>schedule(item));
    const old=items.find(it=>it[3]===item.id);
    return plan(c,t,item.id,old?.[5]||'',cfg,primary);
  }
  async function source(c,id,event,back){
    if(!matches(c)||!current().life)return notify('当前角色无法查看日程');
    const p=dialog('原日程');
    sub(p,'正在核对日程…');
    await unlockModule('notes');
    if(!p.isConnected||!matches(c))return;
    const [row]=await rpc('careSource',c.id,id,event);
    if(!p.isConnected||!matches(c))return;
    p.replaceChildren();
    if(row){
      const [title,day,start,end,body]=row;
      el('h3',p,'',title);sub(p,day+' '+wd(day)+' · '+start+' – '+end);
      if(body)el('p',p,'prose',body);
    }else sub(p,'约定已取消或日程已不可用。');
    btn(p,back?'返回主动关心':'返回聊天',back||hide,'soft');
  }
  async function events(c,offset=0){
    const p=dialog('日程结束后问候');
    sub(p,'仅显示未结束、允许读取的日程。');
    await unlockModule('notes');
    if(!p.isConnected||!matches(c))return;
    const rows=await rpc('careEvents',c.id,String(offset));
    const {cfg,items,primary}=await read(c);
    if(!p.isConnected||!matches(c))return;
    if(!rows.length)sub(p,'暂无可选日程。');
    const list=div(p,'preference-rows');
    for(const [id,title,d,start,end,due] of rows.slice(0,30)){
      const picked=items.some(x=>x[4]===id);
      const choice=btn(list,'',()=>{
        const sheet=dialog('约定一次问候');
        el('strong',sheet,'',title);sub(sheet,when(d+' '+start)+' – '+end);
        sub(sheet,c.name+' 会在 '+when(due)+' 问候你。改期后跟随新的结束时间，日程删除后自动取消。');
        if(!primary)sub(sheet,'这台设备当前不是主提醒端，到点会跳过。');
        const why=warning(cfg,due);
        if(why)sub(sheet,why);
        else btn(sheet,'确认约定',async()=>{
          if(!matches(c)||!valid(due))return notify('时间已过，请重新选择');
          await rpc('careWatch',c.id,'','',id,due);
          if(sheet.isConnected&&matches(c)){await settings();notify('已约好 · '+when(due));}
        },'primary');
        btn(sheet,'返回选择',()=>events(c,offset));
      },'care-event');
      el('strong',choice,'',title);el('span',choice,'',when(d+' '+start)+' – '+end+(picked?' · 已约定':''));
      choice.disabled=picked;
    }
    const bar=div(p,'line');
    if(offset)btn(bar,'上一页',()=>events(c,offset-30),'soft');
    if(rows.length>30)btn(bar,'下一页',()=>events(c,offset+30),'soft');
    btn(p,'返回主动关心',settings);
  }
  let generation=0,slot=null,live=null,preferred='';
  function attach(dock){
    live=null;slot=div(dock,'care-inset');slot.hidden=true;
    refresh();
  }
  async function refresh(){
    const seq=++generation,box=slot;
    if(!box?.isConnected||page!=='ai')return;
    live=null;box.hidden=true;box.replaceChildren();
    if(isTemp()||pendingAI||conversationStyle.quiet||mode!=='talk')return;
    const c={id:current().id,session:current().current};
    let item;
    try{[item]=await rpc('careLive',c.id,c.session,preferred);}catch{return;}
    if(!item||!box.isConnected||seq!==generation||!matches(c))return;
    const [id,,turn,event]=item;
    preferred=id;live={...c,notice:id};box.hidden=false;
    const text=el('span',box,'flex',event?'刚才的日程还顺利吗？':turn?'上次说的事，后来怎么样了？':'今天过得怎么样？');
    text.setAttribute('role','status');
    if(turn)btn(box,'原消息',()=>jump(turn));
    if(event)btn(box,'原日程',()=>source(c,id,event));
    btn(box,'知道了',()=>dismiss(c,id,false));
    btn(box,'',()=>{
      const p=dialog('这次问候');
      sub(p,when(item[4])+' · '+text.textContent);
      if(turn)btn(p,'回到原消息',()=>jump(turn),'soft');
      btn(p,turn||event?'不再问这件事':'关闭每日问候',()=>dismiss(c,id,true),'danger');
      btn(p,'主动关心设置',settings);
    },'','more','管理这次问候');
  }
  window.refreshCare=refresh;
  async function dismiss(c,id,stop){
    if(!matches(c))return;
    await rpc(stop?'careStop':'careAnswer',c.id,c.session,id);
    if(!matches(c))return;
    if(stop)hide();
    preferred='';await refresh();
  }
  function answered(ticket){
    if(!ticket||!matches(ticket))return;
    preferred='';live=null;
    rpc('careAnswer',ticket.id,ticket.session,ticket.notice).catch(()=>notify('回复已保存，问候未能关闭，可手动忽略。'));
  }
  function ticket(){
    if(!live||!slot?.isConnected||slot.hidden||!shade.hidden||document.hidden)return null;
    return {...live};
  }
  function stopCommand(text){
    return !isTemp()&&mode==='talk'&&!draftReplay&&!draftSources.length&&!mem.size&&!target&&
      /^(?:请你?)?(?:别再问了|不要再问了|不用再问了|别再问我了|不想再聊这件事了)[。！!]*$/.test(text);
  }
  async function stop(unchanged){
    const c=identity(),visible=ticket();
    const {items,cfg}=await read(c);
    if(!unchanged()||!matches(c))return;
    const relevant=items.filter(x=>x[2]===c.session||!x[2]);
    const hit=visible&&relevant.find(x=>x[0]===visible.notice);
    const clear=()=>{
      if(!unchanged()||!matches(c))return;
      draft='';target='';draftSensitive=false;companion.schedule();companion.flush();
      return render();
    };
    if(!hit&&(relevant.length>1||relevant.length===1&&(relevant[0][2]||relevant[0][4])&&cfg[0]==='2')){
      await clear();await settings();return notify('有几项约定，请选要取消的那一项。');
    }
    if(!hit&&!relevant.length&&cfg[0]!=='2'){
      await clear();return notify('已停止，没有待处理的问候。');
    }
    const id=hit?.[0]||relevant[0]?.[0]||'';
    await rpc('careStop',c.id,c.session,id);
    preferred='';await clear();notify('好的，不再问了。');
  }
  async function openNotice(id){
    const seq=generation;
    const [item]=await rpc('careOpen',id);
    if(!item||page!=='ai'||isTemp()||seq!==generation||pendingAI||!shade.hidden)return;
    const [,role,session,turn]=item;
    preferred=id;
    return activate((r,w,next)=>{
      const target=next.roles.find(x=>x.id===role&&!x.archived);
      if(!target||session&&!target.sessions.some(t=>t.id===session&&t.ids.includes(turn)))throw Error('原消息已移除。');
      next.active=role;
      if(session)target.current=session;
    },turn);
  }
  return {settings,schedule,attach,openNotice,answered,ticket,stopCommand,stop};
}
