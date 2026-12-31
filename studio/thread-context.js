// Mobile port of fluent/chat_context.py. Derive excerpts on-device, never ask a
// provider for a summary in the background, and do not keep a separate text index.
function createThreadContext({current,thread,message,change,key,idle,jump}){
  const limits=[0,2,4,6,8,12],windowSize=48,pageSize=12;
  const settings=t=>({depth:limits.includes(t?.context?.depth)?t.context.depth:6,
    notes:t?.context?.notes!==false,cut:t?.context?.cut||0,version:t?.context?.version||''});
  function excerpt(value,max){
    let best='',score=-1;
    for(const part of String(value).replace(/([。！？!?])/g,'$1\n').split(/[\r\n]+/)){
      const s=part.trim();if(!s)continue;
      const value=Math.min(s.length,max)+(/决定|改到|改为|取消|约好|计划|希望|喜欢|讨厌|担心|开心|难过|记得|周[一二三四五六日天]|\d+[月日点]|[？?]/.test(s)?max+1:0);
      if(value>score){best=s;score=value;}
    }
    return best.length<=max?best:Array.from(best).slice(0,max-1).join('')+'…';
  }
  function terms(text){
    const result=new Set();
    for(const word of text.toLowerCase().match(/[\u4e00-\u9fff]+|[a-z0-9]+/g)||[])
      for(let i=0;i+1<word.length;i++)result.add(word.slice(i,i+2));
    return result;
  }
  const summary=item=>item.contextNote??('我说「'+excerpt(item.question,68)+'」  对方回复「'+excerpt(item.reply,44)+'」');
  function blocked(item,cfg){
    if(item.kind!=='talk')return '工具消息';
    if(item.privateContext||item.sources?.length)return '含私密资料或生活引用';
    if(item.at<=cfg.cut)return '早于本次起点';
    if(item.usedContext&&item.contextVersion!==cfg.version)return '参考过已变更的上下文';
    if(!item.reply)return '没有回复';
    return '';
  }
  function prepare(query){
    const t=thread(),cfg=settings(t);
    const result={depth:cfg.depth,version:cfg.version,raw:'',notes:'',rawIds:[],noteIds:[]};
    if(!t?.ids.length||(!cfg.depth&&!cfg.notes))return result;
    const recent=[],older=[],topic=terms(query);
    let left=4800,full=false;
    for(const id of t.ids.slice(-windowSize).reverse()){
      const item=message(t,id);
      if(blocked(item,cfg)||item.contextNote==='')continue;
      const date=iso(new Date(item.at));
      if(!full&&recent.length<cfg.depth&&item.contextNote==null){
        const pair=date+'\n我：'+item.question+'\n'+current().name+'：'+item.reply;
        if(pair.length+2<=left){
          recent.unshift(pair);left-=pair.length+2;result.rawIds.unshift(id);continue;
        }
        full=true;
      }
      if(!cfg.notes)continue;
      const note=summary(item);
      let score=0;for(const word of terms(note))if(topic.has(word))score++;
      older.push({id,text:date+' '+note,order:older.length,manual:item.contextNote!=null,score});
    }
    older.sort((a,b)=>b.score-a.score||Number(b.manual)-Number(a.manual)||a.order-b.order);
    let budget=1200;
    const chosen=[];
    for(const row of older){
      if(row.text.length+1>budget)continue;
      chosen.push(row);budget-=row.text.length+1;
      if(chosen.length===12)break;
    }
    chosen.sort((a,b)=>b.order-a.order);
    result.raw=recent.join('\n\n');result.notes=chosen.map(r=>r.text).join('\n');
    result.noteIds=chosen.map(r=>r.id);
    return result;
  }
  function limitChange(edit){
    idle();
    const t=thread();if(!t)return notify('当前会话还没有消息');
    change((role,w)=>{
      const topic=thread(role);
      if(!topic||t.id!==topic.id)throw Error('请重新打开当前会话。');
      const cfg=settings(topic);
      edit(cfg,topic,w,role);
      topic.context=cfg;
    });
  }
  function configure(){
    idle();
    const cfg=settings(thread()),p=dialog('上下文设置');
    const group=div(p,'preference-rows');
    const depth=conversationStyle.selectRow(group,'最近问答',limits.map(v=>[String(v),v?v+' 轮':'关闭']),String(cfg.depth));
    const notes=check(p,'整理更早的问答摘要',cfg.notes);
    sub(p,'本机在最近 '+windowSize+' 轮中先保留完整问答，再按相关性选取最多 12 条摘要。发给模型前分别勾选。');
    if(cfg.cut)sub(p,'仅参考 '+new Date(cfg.cut).toLocaleString('zh-CN')+' 之后的消息。');
    btn(p,'保存设置',()=>{
      limitChange(next=>{next.depth=Number(depth.value);next.notes=notes.checked;});
      open();
    },'primary');
    btn(p,'从现在重新开始',()=>confirmAction('重新开始上下文？','保留历史消息。从现在起，旧问答和摘要不再自动参与当前会话的上下文选择。',()=>{
      limitChange(next=>{next.cut=Date.now();next.version=uuid();});open();
    },'重新开始'),'danger');
    btn(p,'返回',()=>open(),'soft');
  }
  function edit(item,back=()=>open()){
    idle();const t=thread();
    if(!t?.ids.includes(item.id))throw Error('原消息已删除。');
    const cfg=settings(t),why=blocked(item,cfg);
    const p=dialog('问答摘要');
    sub(p,iso(new Date(item.at))+'  ·  '+(why||(!summary(item)?'不参与上下文':item.contextNote?'已手动纠正':'本机自动摘录')));
    btn(p,'回到原文',()=>jump(item.id),'soft');
    if(why){sub(p,'这轮问答不参与自动上下文。');return btn(p,'返回',back);}
    const value=field(p,'只影响后续引用',summary(item),240,'area');
    sub(p,'纠正后按摘要引用，不再自动附带这轮原文。曾参考旧上下文的回复也会从后续候选中排除。');
    function write(note){
      limitChange((next,topic,w,r)=>{
        if(!topic.ids.includes(item.id))throw Error('原消息已移除。');
        const changed={...message(t,item.id)};
        if(note==null)delete changed.contextNote;
        else changed.contextNote=note;
        next.version=uuid();
        // The corrected turn itself is still usable. Other answers relying on the
        // previous version must not silently reintroduce it.
        if(changed.usedContext)changed.contextVersion=next.version;
        w[key(r,t.id,item.id)]=changed;
      });
      back();
    }
    btn(p,'保存纠正',()=>value.value.trim()?write(value.value.trim()):notify('请填写摘要，或选择不再引用。'),'primary');
    if(item.contextNote!=null)btn(p,'恢复自动摘录',()=>write(null),'soft');
    if(item.contextNote!=='')btn(p,'不再引用这轮',()=>write(''),'danger');
    btn(p,'取消',back);
  }
  function open(offset=0){
    idle();const t=thread(),p=dialog('上下文与摘要');
    if(!t?.ids?.length){sub(p,'还没有问答。聊过几轮后可以在这里核对摘要和原文。');return;}
    const selected=prepare(draft),cfg=settings(t);
    sub(p,'当前草稿可选 '+selected.rawIds.length+' 轮原文、'+selected.noteIds.length+' 条摘要。未勾选不会发送。');
    btn(p,'设置范围与起点',configure,'soft','settings');
    const ids=t.ids.slice().reverse();
    for(const id of ids.slice(offset,offset+pageSize)){
      const item=message(t,id),reason=blocked(item,cfg);
      const group=div(p,'memory-item');
      const state=reason||(!summary(item)?'已排除':selected.rawIds.includes(id)?'可附原文':
        selected.noteIds.includes(id)?'可附摘要':item.contextNote?'手动摘要':'未选用');
      sub(group,iso(new Date(item.at))+'  ·  '+state);
      if(!reason&&summary(item))el('p',group,'prose',summary(item));
      const bar=div(group,'line');
      btn(bar,'原文',()=>jump(item.id),'chip soft');
      if(!reason)btn(bar,item.contextNote===''?'恢复引用':'纠正或排除',()=>edit(item,()=>open(offset)),'chip');
    }
    const bar=div(p,'line');
    if(offset)btn(bar,'较新的消息',()=>open(offset-pageSize),'soft flex');
    if(offset+pageSize<t.ids.length)btn(bar,'更早的消息',()=>open(offset+pageSize),'soft flex');
  }
  return {prepare,edit,open};
}
