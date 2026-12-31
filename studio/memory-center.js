// Native scope and version checks happen again in MemoryBridge + MemoryShelf.
function createMemoryCenter({port,current,revision,reload,thread,idle,activate,isTemp,assertCurrent}){
  if(port.supportsMemoryCenter?.()!==true)return null;
  const calls=new Map();
  let seq=0;
  window.memoryAnswer=(id,error,raw)=>{
    const task=calls.get(id);
    if(!task)return;
    calls.delete(id);
    if(error)return task.reject(Error(error));
    try{task.resolve(JSON.parse(raw));}catch{task.reject(Error('无法读取记忆结果。'));}
  };
  const {categories,normalize,state,freshness}=memoryRules;
  const scopes=['全部','我保存的','已固定','已淡出','收到的共享','我共享的'];
  const selectRow=conversationStyle.selectRow;
  function guard(c){
    if(page!=='ai'||isTemp()||pendingAI||current().id!==c.role||revision()!==c.revision)
      throw Error('会话已变化，请重新打开记忆中心。');
  }
  function call(c,op,body={}){
    guard(c);
    return new Promise((resolve,reject)=>{
      const id=String(++seq);
      calls.set(id,{resolve,reject});
      try{port.memoryRequest(id,op,c.role,String(c.revision),JSON.stringify(body));}
      catch(e){calls.delete(id);reject(e);}
    });
  }
  const key=m=>m.owner?m.owner+'.'+m.id:m.id;
  const sourceName=m=>m.owner?'来自 '+m.sender:m.origin==='chat'?'来自聊天':m.origin==='import'?'文件导入':m.origin==='legacy'?'已有记忆':'手动添加';
  const location=()=>companion.localMemory?'本机加密保存，仅本人授权后可共享。':'小铃的记忆正文沿用生活同步设置。分类、来源和共享权限只保存在本机。';
  async function load(){
    idle();assertCurrent();
    const c={role:current().id,revision:revision()};
    const data=await call(c,'view');guard(c);
    const byKey=new Map(data.items.map(m=>[key(m),m]));
    return {...c,...data,byKey,own:data.items.filter(m=>!m.owner)};
  }
  async function rows(){
    const c=await load();return c.items.map(m=>[key(m),m.text,m.tag||'']);
  }
  async function commit(c,actions){
    guard(c);assertCurrent();
    const result=await call(c,'apply',{base:c.base,actions});
    reload(c.revision,result.revision);
    for(const a of actions)if(a.id)mem.delete(a.id);
    return result;
  }
  async function withData(title,show){
    const p=dialog(title);sub(p,'正在核对当前角色的记忆…');
    try{
      const c=await load();
      if(p.isConnected)return await show(c);
    }catch(error){
      if(!p.isConnected)return;
      p.replaceChildren();
      el('strong',p,'','未能打开记忆');
      sub(p,error?.message||'请重新核对角色与解锁状态。');
      btn(p,'重试',()=>withData(title,show),'primary');
      btn(p,'返回聊天',hide);
    }
  }
  function open(select=false,filters={}){
    return withData(select?'选择记忆':'记忆中心',c=>list(c,select,filters));
  }
  function filtered(items,q='',category='',scope='全部'){
    const terms=normalize(q).split(' ').filter(Boolean);
    return items.filter(m=>{
      if(category&&m.category!==category)return false;
      if(scope==='我保存的'&&m.owner||scope==='收到的共享'&&!m.owner||
        scope==='我共享的'&&!m.share?.length||scope==='已固定'&&!m.pinned||
        scope==='已淡出'&&state(m)!=='已淡出')return false;
      const text=normalize([m.text,m.topic,m.category,sourceName(m)].join(' '));
      return terms.every(word=>text.includes(word));
    });
  }
  function caption(m,reason=''){
    return [reason,m.category!=='未分类'&&m.category,state(m)!=='普通'&&state(m),m.owner&&sourceName(m),
      m.share?.length&&'共享给 '+m.share.length+' 个角色'].filter(Boolean).join(' · ');
  }
  function list(c,select,filters={}){
    guard(c);
    const p=dialog(select?'本次使用的记忆':'记忆中心');
    for(const [id,text] of mem)if(c.byKey.get(id)?.text!==text)mem.delete(id);
    const selected=new Map(mem);
    const header=div(p,'line memory-top');
    el('strong',header,'flex',current().name);
    if(!select){
      btn(header,'整理与交换',()=>{draw();exchange.menu(c,found,back);},'soft');
      btn(header,'新增',()=>edit(c,null,back),'primary','add');
    }
    sub(p,select?'推荐只在本机计算。勾选后仅用于本次发送。':location());
    const search=field(p,'搜索记忆',filters.q||'',120,'search','内容、关键词或角色');
    const bar=div(p,'line'),status=el('span',bar,'sub flex');
    status.setAttribute('aria-live','polite');
    const toggle=btn(bar,'筛选',()=>{options.hidden=!options.hidden;toggle.setAttribute('aria-expanded',String(!options.hidden));},'soft');
    const options=div(p,'preference-rows');
    const scope=selectRow(options,'范围',scopes.map(x=>[x,x]),filters.scope||'全部');
    const category=selectRow(options,'分类',[['','所有分类'],...categories.map(x=>[x,x])],filters.cat||'');
    options.hidden=!filters.cat&&(!filters.scope||filters.scope==='全部');
    toggle.setAttribute('aria-expanded',String(!options.hidden));
    const area=div(p,'memory-list');
    const reasons=new Map((select?memoryRules.recommend(c.items,draft):[]).map(({m,reason})=>[key(m),reason]));
    let found=[],offset=0;
    const filtersNow=()=>({q:search.value,cat:category.value,scope:scope.value});
    const back=()=>list(c,select,filtersNow());
    const count=()=>{status.textContent=found.length+' / '+c.items.length+' 条'+(select?' · 已选 '+selected.size:'');};
    function draw(){
      area.replaceChildren();
      found=filtered(c.items,search.value,category.value,scope.value);
      const rank=new Map([...reasons.keys()].map((id,i)=>[id,10-i]));
      found.sort((x,y)=>(rank.get(key(y))||0)-(rank.get(key(x))||0)||
        Number(y.pinned)-Number(x.pinned)||freshness(y)-freshness(x));
      offset=0;count();more();
      if(!found.length)empty(area,c.items.length?'没有匹配的记忆':'还没有保存记忆。');
    }
    function more(){
      const end=Math.min(offset+16,found.length);
      for(;offset<end;offset++){
        const m=found[offset],id=key(m),info=caption(m,reasons.get(id));
        const card=div(area,'memory-item');
        if(info)sub(card,info);
        if(select){
          const choice=check(card,m.text,selected.get(id)===m.text);
          choice.onchange=()=>{if(choice.checked)selected.set(id,m.text);else selected.delete(id);count();};
        }else{
          const line=btn(card,'',()=>detail(c,m,back,filtersNow()),'memory-link');
          el('span',line,'',m.text);icon(line,'next');
          if(m.topic)sub(card,'关键词 · '+m.topic);
        }
      }
      if(offset<found.length)btn(area,'再显示一些',b=>{b.remove();more();},'soft');
    }
    let timer;
    search.oninput=()=>{clearTimeout(timer);timer=setTimeout(()=>{if(p.isConnected)draw();},130);};
    category.onchange=scope.onchange=draw;draw();
    if(select){
      const action=div(p,'line memory-bottom');
      btn(action,'管理记忆',()=>open(false),'soft');
      btn(action,'完成选择',()=>{
        guard(c);mem.clear();for(const [id,text] of selected)mem.set(id,text);return render();
      },'primary flex');
    }
  }
  function sourceTopic(m){
    return m.session&&current().sessions.find(t=>t.id===m.session&&t.ids.includes(m.turn));
  }
  function detail(c,m,back,filters={}){
    guard(c);
    const p=dialog(m.owner?'收到的共享':'记忆详情');
    sub(p,sourceName(m)+' · '+m.category+' · '+state(m));
    el('p',p,'prose memory-copy',m.text);
    if(m.topic)sub(p,'关键词 · '+m.topic);
    const updated=freshness(m);
    if(updated)sub(p,'上次整理 · '+iso(new Date(updated)));
    if(m.owner){
      sub(p,'由原角色管理，撤回后无法再选用。不提供原会话、编辑、转发和导出。');
      return btn(p,'返回',back,'soft');
    }
    if(m.origin==='chat'){
      const t=sourceTopic(m);
      if(t)btn(p,(m.part==='reply'?'角色回复':'我的消息')+' · '+t.title,
        ()=>activate(r=>r.current=t.id,m.turn),'sheet-action','history');
      else sub(p,'原会话或消息已移除。');
    }
    const actions=div(p,'sheet-tools');
    const again=async(action,why)=>{
      await commit(c,[action]);
      if(p.isConnected){await open(false,filters);notify(why);}
    };
    btn(actions,'纠正记忆',()=>edit(c,m,()=>detail(c,m,back,filters),null,filters),'','pen');
    btn(actions,m.pinned?'取消固定':'固定记忆',()=>again({op:'pin',id:m.id},m.pinned?'已取消固定':'已固定'),'','memory');
    btn(actions,'重新记起',()=>again({op:'renew',id:m.id},'已更新记忆时间'),'','history');
    btn(actions,m.share?.length?'管理共享 · '+m.share.length:'共享给角色',()=>share(c,m,()=>detail(c,m,back,filters),filters),'','arrow');
    sub(p,'未固定的记忆满 30 天后只按关键词推荐，满 90 天停止推荐。仍能手动找到和使用。');
    btn(p,'忘记这条记忆',()=>forget(c,m,()=>detail(c,m,back,filters),filters),'danger');
    btn(p,'返回',back);
  }
  function share(c,m,back,filters){
    const p=dialog('共享给角色');
    el('p',p,'prose memory-copy',m.text);
    sub(p,'接收角色可以在本机引用这条记忆，看不到原对话。取消勾选即可撤回。已发给模型的文字和历史消息无法收回。');
    if(!c.roles.length)sub(p,'暂无其他可选角色。');
    const choices=c.roles.map(r=>[r.id,check(p,r.name,!!m.share?.includes(r.id))]);
    const finish=async(ids)=>{
      await commit(c,[{op:'share',id:m.id,share:ids}]);
      if(p.isConnected){await open(false,filters);notify(ids.length?'已更新共享':'已撤回共享');}
    };
    if(c.roles.length)btn(p,'确认共享范围',()=>finish(choices.filter(([,v])=>v.checked).map(([id])=>id)),'primary');
    if(m.share?.length)btn(p,'撤回全部共享',()=>finish([]),'danger');
    btn(p,'返回',back);
  }
  const warning=()=>companion.localMemory?'从本机当前角色移除，同时撤回共享。':'从小铃记忆中移除，同时撤回共享。开启生活同步后会同步移除。生活回收站和旧备份可能还有副本。';
  function forget(c,m,back,filters){
    const p=dialog('忘记这条记忆？');
    el('p',p,'prose memory-copy',m.text);
    sub(p,warning()+'原对话仍保留，已发给模型的内容无法收回。');
    const exclude=sourceTopic(m)&&check(p,'不再将原问答用于摘要或上下文',true);
    btn(p,'确认忘记',async()=>{
      await commit(c,[{op:'forget',id:m.id,exclude:!!exclude?.checked}]);
      if(p.isConnected){await open(false,filters);notify('已移除这条记忆');}
    },'danger');
    btn(p,'取消',back);
  }
  function edit(c,old,back,source=null,filters={},draftItem=null){
    const p=dialog(old?'纠正记忆':source?'记住这段话':'新增记忆');
    const sample=draftItem||old||{};
    const raw=sample.text??source?.value??'';
    sub(p,current().name+' · '+location());
    const text=field(p,'记忆内容',Array.from(raw).slice(0,600).join(''),1200,'area','例如，难过时希望先有人听我说。');
    const size=sub(p,'');
    const show=()=>size.textContent=Array.from(text.value).length+' / 600 字';
    text.oninput=show;show();
    if(Array.from(raw).length>600)sub(p,'这里只带入前 600 个字，请提炼需要留下的部分。');
    if(source)sub(p,source.part==='reply'?'来自角色回复。请先核对事实，避免把猜测存成记忆。':'保留原消息入口，便于以后核对。');
    const topic=field(p,'关键词',sample.topic||'',200,'text','用空格隔开，例如 咖啡 饮食');
    const category=selectRow(p,'分类',categories.map(k=>[k,k]),sample.category||'未分类');
    const pinned=check(p,'固定这条记忆',!!sample.pinned);
    if(old?.share?.length)sub(p,'纠正后会撤回原有共享，可重新选择接收角色。');
    const exclude=old&&sourceTopic(old)&&check(p,'不再将原问答用于摘要或上下文',true);
    btn(p,old?'保存纠正':'确认记住',async()=>{
      const item={text:text.value.trim(),topic:topic.value.trim(),category:category.value,pinned:pinned.checked};
      if(!item.text||Array.from(item.text).length>600||Array.from(item.topic).length>100)return notify('请写 1 至 600 字的记忆，关键词不超过 100 字');
      const a={op:'save',id:old?.id||'',item,exclude:!!exclude?.checked};
      if(source)Object.assign(a,{session:source.session,turn:source.turn,part:source.part});
      const again=()=>edit(c,old,back,source,filters,item);
      const save=async(action,button)=>{
        await commit(c,[action]);
        if(!button.isConnected)return;
        if(source)hide();else await open(false,filters);
        notify(old?'已纠正记忆':'已保存到 '+current().name+' 的记忆');
      };
      const index=memoryRules.index();
      for(const m of c.own)if(m.id!==a.id)index(m,true);
      const match=index(item);
      if(!match)return save(a,p);
      const q=dialog(match.duplicate?'已有相同记忆':'确认两条记忆的关系');
      sub(q,match.reason+' · 已有内容');el('p',q,'prose memory-copy',match.other.text);
      sub(q,'本次内容');el('p',q,'prose memory-copy',item.text);
      if(!match.duplicate)btn(q,old?'继续保存纠正':'两条都保留',b=>save(a,b),'primary');
      if(!old&&!match.duplicate)btn(q,'改为纠正原记忆',()=>edit(c,match.other,again,null,filters,item),'soft');
      btn(q,'返回编辑',again,'soft');
      btn(q,'保留原样',back);
    },'primary');
    btn(p,'取消',back);
  }
  function remember(item,back){
    if(item.kind!=='talk'||item.privateContext||item.sources?.length)return;
    const t=thread();
    if(!t?.ids.includes(item.id))return;
    return withData('记住这段话',c=>{
      function pick(){
        const p=dialog('选择记忆来源');
        sub(p,'只保留你选中并确认的文字。');
        for(const [part,label] of [['question','我的消息'],['reply','角色回复']]){
          const group=div(p,'memory-item');el('strong',group,'',label);
          el('p',group,'prose',Array.from(item[part]).slice(0,140).join(''));
          btn(group,'编辑这段',()=>edit(c,null,pick,{session:t.id,turn:item.id,part,value:item[part]}),'soft');
        }
        btn(p,'取消',back);
      }
      pick();
    });
  }
  function usage(item,back){
    return withData('这次用了哪些记忆',c=>{
      const p=dialog('这次用了哪些记忆');
      sub(p,'这些记忆由你在发送前选中。这里不保留发送时的正文副本。');
      for(const [id,tag] of item.memoryRefs){
        const m=c.byKey.get(id);
        if(!m){sub(p,'一条记忆已移除或撤回。');continue;}
        const group=div(p,'memory-item');
        sub(group,(tag&&m.tag===tag?'当时选用的版本':'当前版本，可能已修改')+' · '+sourceName(m));
        el('p',group,'prose',m.text);
        btn(group,'查看记忆',()=>detail(c,m,()=>usage(item,back)),'soft');
      }
      btn(p,'返回消息',back);
    });
  }
  function remove(t,turn,erase,back){
    const title=turn?'删除本轮':'删除会话';
    const p=dialog(title);
    sub(p,(turn?'会移除这次提问和回复，保留草稿。':'会删除本会话的聊天和草稿。')+'独立分支与已保存的生活记录将保留。');
    btn(p,'只删聊天，保留记忆',erase,'danger');
    btn(p,'检查关联记忆',()=>withData('关联记忆',c=>{
      const linked=c.own.filter(m=>m.session===t.id&&(!turn||m.turn===turn));
      const sheet=dialog('关联记忆');
      sub(sheet,linked.length?'只忘记勾选的记忆。'+warning():'没有从这里保存的记忆。');
      const items=linked.map(m=>[m,check(sheet,m.text)]);
      btn(sheet,'继续删除',()=>{
        const actions=items.filter(([,x])=>x.checked).map(([m])=>({op:'forget',id:m.id}));
        if(!actions.length)return erase();
        return confirmAction(title+'并忘记 '+actions.length+' 条记忆？',
          '将先移除所选记忆，再删除聊天。其余记忆仍然保留。',async()=>{
            await commit(c,actions);return erase();
          },'确认删除');
      },'danger');
      btn(sheet,'返回',()=>remove(t,turn,erase,back));
    }),'soft');
    btn(p,'取消',back);
  }
  const exchange=createMemoryExchange({call,commit,open,guard,sourceTopic,location,warning,caption});
  return {open,rows,remember,usage,remove};
}
