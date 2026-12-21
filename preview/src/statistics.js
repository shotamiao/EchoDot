function createStatistics(page) {
  'use strict';
  const $=id=>document.getElementById(id);
  const section=$('statistics'),toggle=$('stats-toggle'),body=$('stats-body');
  const chart=$('stat-plot'),heat=$('heatmap'),shares=$('shares'),filter=$('stats-select');
  const key=$('stats-key'),gate=$('stats-gate'),unlock=$('stats-load'),note=$('stats-message');
  const day=86400000,hour=3600000,minute=60000;
  const weekdays=['日','一','二','三','四','五','六'];
  const live=page.live;
  // An iframe can be used for the public page. Keep the private prompt
  // entirely outside the frame, even when it was opened with #owner.
  const standalone=window.top===window;
  if(live && !standalone)gate?.remove();
  const authorizedView=()=>!live || (standalone && location.protocol==='https:' && location.hash==='#owner');
  let available=false,model=null,records=null,device='',range=7,index=29;
  let pending=null,deadline=null,shown=[],snapshot=null;
  function el(tag,cls,text) {
    const node=document.createElement(tag);
    if(cls)node.className=cls;
    if(text!=null)node.textContent=text;
    return node;
  }
  function duration(ms) {
    if(ms==null)return '暂无记录';
    if(ms>0 && ms<minute)return '不足 1 分钟';
    const mins=Math.floor(ms/minute);
    return mins<60?mins+' 分钟':Math.floor(mins/60)+' 小时 '+mins%60+' 分';
  }
  function date(i) {
    const t=new Date(Date.parse(model.today+'T00:00:00Z')-(29-i)*day);
    return {label:(t.getUTCMonth()+1)+'/'+t.getUTCDate(),week:t.getUTCDay()};
  }
  function valid(data) {
    if(!/^\d{4}-\d{2}-\d{2}$/.test(data?.today) || !Number.isSafeInteger(data.asOf) ||
       new Date(data.asOf+8*hour).toISOString().slice(0,10)!==data.today)return false;
    function metric(m,n) {
      return Array.isArray(m?.days) && m.days.length===n &&
        m.days.every(v=>v==null || Number.isSafeInteger(v) && v>=0 && v<=day) &&
        m.total===m.days.reduce((s,v)=>s+(v??0),0) &&
        Number.isSafeInteger(m.longest) && m.longest>=0 && m.longest<=m.total;
    }
    for(const n of [7,30]){
      const row=data.periods?.[n];
      if(!metric(row,n)||!Array.isArray(row.devices)||row.devices.length>32 ||
        !row.devices.every(d=>metric(d,n) && /^[a-z][a-z0-9_-]{0,31}$/.test(d.id) &&
          typeof d.name==='string' && d.name.length<=48 && ['windows','android'].includes(d.platform)))return false;
    }
    const short=data.periods[7].devices,long=data.periods[30].devices;
    return short.length===long.length && short.every((d,i)=>d.id===long[i].id);
  }

  function selectDate(i,focus) {
    index=Math.max(0,Math.min(29,i));
    if(index<30-range) {range=30;render();}
    for (const container of [chart,heat]) {
      for(const b of container.querySelectorAll('button')) {
        const selected=Number(b.dataset.index)===index;
        b.setAttribute('aria-pressed',String(selected));
        b.tabIndex=selected?0:-1;
        if(selected && focus===container)b.focus({preventScroll:true});
      }
    }
    const d=date(index);
    $('stat-tip').textContent=d.label+' 周'+weekdays[d.week]+' · '+duration(records.days[index]);
  }
  function dayButton(i,kind) {
    const b=el('button',kind);
    const v=records.days[i],d=date(i);
    b.dataset.index=i;
    b.title=d.label+' 周'+weekdays[d.week]+' · '+duration(v);
    b.setAttribute('aria-label',b.title);
    if(v===null)b.classList.add('no-data');
    b.onclick=()=>selectDate(i);
    b.onkeydown=e=>{
      const isHeat=kind==='heat-day';
      const k={ArrowLeft:i-(isHeat?7:1),ArrowRight:i+(isHeat?7:1),ArrowUp:i-1,ArrowDown:i+1,
        Home:isHeat?0:30-range,End:29}[e.key];
      if(k==null)return;
      e.preventDefault();
      selectDate(isHeat?k:Math.max(k,30-range),isHeat?heat:chart);
    };
    return b;
  }
  function plot(points) {
    const max=Math.max(6,Math.ceil(Math.max(...points.map(v=>v??0))/(6*hour))*6);
    chart.replaceChildren();
    chart.dataset.count=range;
    const grid=el('div','stat-grid');
    grid.setAttribute('aria-hidden','true');
    for(const n of [max,max/2,0])grid.append(el('span','',n+'h'));
    const bars=el('div','daily-bars');
    const axis=el('div','date-axis');
    axis.setAttribute('aria-hidden','true');
    for(let j=0;j<range;j++){
      const i=30-range+j,v=points[j];
      const b=dayButton(i,'daily-bar');
      const bar=el('i');
      bar.style.height=v>0?'max(3px,'+(100*v/(hour*max))+'%)':'2px';
      if(!v)b.classList.add('flat');
      b.append(bar);
      bars.append(b);
      if(range===7 || [0,7,14,21,29].includes(j)) {
        const tick=el('span','',date(i).label);
        tick.style.left=(100*(j+0.5)/range)+'%';
        axis.append(tick);
      }
    }
    chart.append(grid,bars,axis);
    heat.replaceChildren();
    const dow=(date(0).week+6)%7;
    for(const n of [1,3,5,7]){
      const label=el('span','','周'+weekdays[n%7]);
      label.style.gridArea=n+' / 1';
      heat.append(label);
    }
    for(let i=0;i<30;i++){
      const cell=dayButton(i,'heat-day');
      cell.style.gridArea=((dow+i)%7+1)+' / '+(2+Math.floor((dow+i)/7));
      const value=records.days[i];
      cell.dataset.level=value==null?'none':value===0?0:value<4*hour?1:value<8*hour?2:value<12*hour?3:4;
      heat.append(cell);
    }
    selectDate(index);
  }
  function distribution(rows) {
    const sum=rows.reduce((s,d)=>s+d.total,0);
    shares.replaceChildren();
    if(!rows.length)shares.append(el('p','','没有纳入统计的设备'));
    for(const d of [...rows].sort((a,b)=>b.total-a.total)){
      const row=el('button','share-device '+(d.platform==='android'?'phone':'pc'));
      const value=sum?100*d.total/sum:0;
      const recorded=d.days.some(v=>v!=null);
      const time=recorded?duration(d.total):'暂无记录';
      const share=recorded && sum?value.toFixed(1)+'%':'—';
      row.setAttribute('aria-pressed',String(device===d.id));
      row.setAttribute('aria-label',(device===d.id?'返回全部设备，当前':'查看')+d.name+'，'+time+(share==='—'?'':'，占比 '+share));
      row.append(el('span','share-name',d.name),el('span','share-time',time),el('b','',share));
      const track=el('i');
      track.style.setProperty('--part',value+'%');
      row.append(track);
      row.onclick=()=>{
        device=device===d.id?'':d.id;
        filter.value=device;
        const i=[...shares.children].indexOf(row);
        render();shares.children[i].focus({preventScroll:true});
      };
      shares.append(row);
    }
  }
  function metric(name,ms,known) {
    const node=$(name);
    node.replaceChildren();
    node.removeAttribute('aria-label');
    if(!known){node.textContent='暂无记录';return;}
    if(ms>0 && ms<minute){node.textContent='< 1 分';return;}
    const minutes=Math.floor(ms/minute),h=Math.floor(minutes/60);
    if(h)node.append(el('b','',h),' 时 ');
    node.append(el('b','',minutes%60),' 分');
    node.setAttribute('aria-label',duration(ms));
  }
  function render(){
    if(!model)return;
    const period=model.periods[range];
    const row=p=>p.devices.find(d=>d.id===device) || p;
    const view=row(period);
    records=row(model.periods[30]);
    for(const b of body.querySelectorAll('[data-days]'))b.setAttribute('aria-pressed',String(+b.dataset.days===range));
    const known=view.days.some(v=>v!=null);
    metric('stat-total',view.total,known);
    metric('stat-longest',view.longest,known);
    $('stat-count').replaceChildren(el('b','',known?view.days.filter(v=>v>0).length:'—'),' 天');
    plot(view.days);
    distribution(period.devices);
    const time=new Date(model.asOf+8*hour).toISOString().slice(11,16);
    $('stat-at').textContent=(live?'统计截至 ':'模拟数据 · ')+model.today+' '+time+'（北京时间）'+
      (view.days.includes(null)?' · 空心格表示暂无记录':'');
  }
  function present(data) {
    if(!valid(data))throw Error('统计结果异常，请重新读取。');
    model=data;
    const list=data.periods[30].devices;
    if(!list.some(d=>d.id===device))device='';
    filter.replaceChildren(new Option('全部设备',''),...list.map(d=>new Option(d.name,d.id)));
    filter.value=device;
    render();
    if(gate)gate.hidden=true;
    $('stat-data').hidden=false;
    $('stats-kind').textContent=live?'仅自己可见':'本地示例';
    if(live){
      $('stats-lock').hidden=false;
      deadline=setTimeout(close,300000);
      filter.focus({preventScroll:true});
    }
  }
  function close() {
    pending?.abort();pending=null;
    clearTimeout(deadline);
    model=records=null;
    device='';range=7;index=29;
    if(gate) {
      key.value='';unlock.disabled=false;key.disabled=false;gate.hidden=true;
      note.textContent='';$('stats-lock').hidden=true;
    }
    for(const element of [chart,heat,shares,filter,$('stat-tip'),$('stat-at'),$('stat-count'),$('stat-total'),$('stat-longest')]) {
      element.replaceChildren();
      element.removeAttribute('aria-label');
    }
    chart.setAttribute('aria-label','每日在线时长柱状图，左右键切换日期');
    heat.setAttribute('aria-label','近 30 天在线热力图，上下移动一天，左右移动一周');
    filter.setAttribute('aria-label','选择统计设备');
    $('stat-data').hidden=body.hidden=true;
    $('stats-kind').textContent=live?'仅自己可见 · 已锁定':'本地示例';
    toggle.setAttribute('aria-expanded','false');
  }
  function show(ok,visible,source) {
    available=ok;
    section.hidden=!ok || !authorizedView();
    if(section.hidden){close();return;}
    if(!live){
      shown=visible;snapshot=source;
      if(!body.hidden)present(demoStatistics(shown,snapshot));
    }
  }
  toggle.onclick=()=>{
    if(!body.hidden){close();return;}
    if(!authorizedView())return;
    body.hidden=false;
    toggle.setAttribute('aria-expanded','true');
    if(live) {
      gate.hidden=false;
      note.textContent='此处只读。收起、切到后台或 5 分钟后自动锁定。';
      key.focus();
    } else present(demoStatistics(shown,snapshot));
  };
  filter.onchange=()=>{device=filter.value;render();};
  for(const b of body.querySelectorAll('[data-days]'))b.onclick=()=>{
    range=+b.dataset.days;
    if(index<30-range)index=29;
    render();
  };
  if(live) {
    const lock=()=>{close();toggle.focus({preventScroll:true});};
    $('stats-lock').onclick=lock;
    body.addEventListener('keydown',e=>{if(e.key==='Escape')lock();});
    key.onkeydown=e=>{if(e.key==='Enter'){e.preventDefault();unlock.click();}};
    unlock.onclick=async()=>{
      if(pending || !authorizedView() || body.hidden || document.hidden)return;
      let input=key.value.trim();
      key.value='';
      if(!/^[A-Za-z0-9_-]{43}$/.test(input)){note.textContent='请填写 43 位统计密钥。';return;}
      const controller=pending=new AbortController();
      key.disabled=unlock.disabled=true;
      note.textContent='正在验证…';
      const timeout=setTimeout(()=>controller.abort(),9000);
      try{
        const query=requestStatistics(input,controller.signal);
        input='';
        const data=await query;
        if(pending===controller && !document.hidden && authorizedView())present(data);
      } catch(error) {
        if(pending===controller){
          note.textContent=['统计密钥无效，请核对后重试。','此服务尚未开启个人统计。','请通过 HTTPS 打开个人视图。'].includes(error.message)?
            error.message:'未能读取统计，请稍后再试。';
        }
      } finally {
        clearTimeout(timeout);
        if(pending===controller){
          pending=null;key.disabled=unlock.disabled=false;
          if(!gate.hidden)key.focus({preventScroll:true});
        }
      }
    };
    addEventListener('pagehide',close);
    addEventListener('hashchange',()=>{close();section.hidden=!available || !authorizedView();});
    document.addEventListener('visibilitychange',()=>{if(document.hidden)close();});
  }
  close();
  return {show};
}
