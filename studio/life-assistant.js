// Android adaptation of EchoDot's windows/dashboard/life-assistant.js and fluent/chat.py.
// A model can propose content only. IDs, action names and lifecycle are local.
const mobileLife=!!companion&&window.Journal.supportsLife?.()===true;
const lifeAssistant=(()=>{
  const codes={note:'0',task:'3',event:'6'},names={'0':'记录','3':'待办','6':'日程'};
  const dateOk=d=>/^\d{4}-\d\d-\d\d$/.test(d)&&iso(date(d))===d;
  const timeOk=t=>/^([01]\d|2[0-3]):[0-5]\d$/.test(t);
  function wants(text){
    if(/不要|不用|不想|不需要|不必|无需|别(?:再)?(?:帮|记|安排|添加)/.test(text))return false;
    return /(?:^|[，。！,!\n])\s*(?:麻烦你?|请你?)?(?:帮我|替我|给我)?(?:记一下|记下|记一笔|记录一下|安排一下|加个待办|(?:新建|创建|新增|添加|安排)(?:一条|一个|个)?(?:任务|记录|待办|日程|随记)|(?:待办|记录|日程|随记)[：:])|(?:帮我|替我|请你?)(?:记录|安排|记个|加个|记(?!住))/.test(text);
  }
  function prompt(text){
    const now=new Date();
    return '你是生活助手。当地时间 '+iso(now)+' '+pad(now.getHours())+':'+pad(now.getMinutes())+' 星期'+'日一二三四五六'[now.getDay()]+
      '。把明确要求新增的项目整理成草稿，只返回 JSON，不声称已保存。按当地时间换算相对日期。'+
      '格式 {"items":[{"kind":"task","title":"标题","body":"","day":"YYYY-MM-DD","start":"HH:mm","end":""}]}。'+
      'kind 仅限 task 待办、note 记录、event 日程。记录默认今天，待办无日期则留空。时间用 24 小时制，同日日程须有起止，缺失留空让用户补充。'+
      '最多 8 条，标题最多 96 字，正文最多 1500 字。缺少的字段用空字符串。不能修改、删除、设闹钟或查询。需求不明时返回 {"items":[],"question":"需要补充什么？"}。'+
      '\n\n用户内容\n'+text;
  }
  function parse(raw){
    try{
      const data=JSON.parse(raw.trim().replace(/^\x60{3}(?:json)?\s*([\s\S]*?)\s*\x60{3}$/i,'$1'));
      if(!Array.isArray(data?.items)||data.items.length>8||Object.keys(data).some(k=>!['items','question'].includes(k)))throw Error();
      if(!data.items.length)return {reply:'尚未添加。'+(typeof data.question==='string'?data.question.slice(0,180):'请补充要记录或安排的内容。')};
      const lifeRows=data.items.map(x=>{
        if(typeof x?.kind!=='string'||!Object.hasOwn(codes,x.kind)||
          Object.keys(x).some(k=>!['kind','title','body','day','start','end'].includes(k)))throw Error();
        function read(k,max){
          const s=x[k]??'';
          if(typeof s!=='string'||s.length>max||s.includes('\0'))throw Error();
          return s.trim();
        }
        const title=read('title',96),day=read('day',10),start=read('start',5),end=read('end',5);
        if(!title||/[\r\n]/.test(title)||day&&!dateOk(day)||start&&!timeOk(start)||end&&!timeOk(end))throw Error();
        return [uuid(),codes[x.kind],title,read('body',1500),day|| (x.kind==='note'?today():''),start,end];
      });
      unique(lifeRows);
      return {reply:summary(lifeRows),lifeRows};
    }catch{return {reply:'没有生成有效草稿，未添加任何项目。请明确写出事项和时间后重试。'};}
  }
  function unique(rows){
    if(new Set(rows.map(r=>JSON.stringify(r.slice(1)))).size!==rows.length)throw Error('有重复的项目，请修改或取消勾选。');
  }
  const summary=rows=>rows.map(([,k,title])=>names[k]+' · '+title).join('\n');
  function details(root,rows){
    for(const [,k,title,body,day,start,end] of rows){
      const row=div(root,'life-item');
      el('strong',row,'prose',names[k]+' · '+title);
      sub(row,[day||'未排期',start+(end?' – '+end:'')].filter(Boolean).join('  '));
      if(body)el('p',row,'prose',body);
    }
  }
  function review(item,commit){
    const p=dialog('核对生活草稿');
    p.addEventListener('input',()=>{$('#toast').hidden=true;});
    sub(p,'只添加勾选的项目。日程需要同一天的开始和结束时间，不会设置系统提醒。');
    const read=item.lifeRows.map(([id,k,title,body,day,start,end])=>{
      const card=div(p,'card life-edit'),keep=check(card,names[k],true);
      const fields=div(card,'life-fields'),name=field(fields,'标题',title,96);
      const note=field(fields,'备注',body,1500,'area'),when=field(fields,'日期',day,10,'date');
      const times=k==='0'&&!start&&!end?null:div(fields,'life-times');
      const from=times&&field(times,'开始时间',start,5,'time');
      const to=(k==='6'||end)&&field(times,'结束时间',end,5,'time');
      keep.onchange=()=>fields.hidden=!keep.checked;
      return ()=>{
        if(!keep.checked)return null;
        const day=when.value,start=from?.value||'',end=to?.value||'';
        if(!name.value.trim())throw Error('请填写标题。');
        if((k==='6'||start||end)&&!day)throw Error('请补充日期。');
        if(day&&!dateOk(day))throw Error('请核对日期。');
        if(k==='6'&&(!start||!end)||end&&!start)throw Error('请补充开始和结束时间。');
        if(start&&!timeOk(start)||end&&!timeOk(end))throw Error('请核对时间。');
        if(end&&end<=start)throw Error('结束时间应晚于开始时间。');
        return [id,k,name.value.trim(),note.value.trim(),day,start,end];
      };
    });
    btn(p,'确认添加',()=>{
      const rows=read.map(fn=>fn()).filter(Boolean);
      if(!rows.length)throw Error('请至少保留一项。');
      unique(rows);
      return commit(item,rows,false);
    },'primary');
    btn(p,'取消',hide);
  }
  function draw(root,item,state,commit){
    if(!item.lifeRows)return el('p',root,'prose',item.reply);
    const rows=item.lifeRows,n=rows.length;
    if(state==='undone')return sub(root,'已撤销 '+n+' 项');
    sub(root,state==='saved'?'已添加 '+n+' 项':'草稿 · 尚未添加');
    details(root,rows);
    if(state==='saved'){
      btn(root,'撤销本次添加',()=>{
        const p=dialog('撤销本次添加？');
        sub(p,'以下项目将一起移入回收站。若有项目已被修改，本次撤销会停止。');
        details(p,rows);
        btn(p,'确认撤销',()=>commit(item,rows,true),'danger');
        btn(p,'取消',hide);
      },'soft').disabled=pendingAI;
    }else btn(root,'核对并添加',()=>review(item,commit),'primary').disabled=pendingAI;
  }
  return {wants,prompt,parse,summary,draw};
})();
