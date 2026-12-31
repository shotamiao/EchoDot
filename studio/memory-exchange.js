// Preview the entire batch before one native transaction. Reuse Windows EchoDot.memory v1.
function createMemoryExchange({call,commit,open,guard,sourceTopic,location,warning,caption}){
  const limit=1000;
  function confirmFrom(previous,title){
    const heading=$('#panel-title').textContent,scroll=panel.scrollTop;
    const sheet=dialog(title);
    const restore=()=>{
      if(!sheet.isConnected||sheet.dataset.busy)return;
      dialog(heading);panel.replaceChildren(previous);panel.scrollTop=scroll;
    };
    sheet.onReturn=restore;
    return [sheet,restore];
  }
  async function applySheet(sheet,c,actions){
    if(sheet.dataset.busy)return;
    sheet.dataset.busy='1';
    try{return await commit(c,actions);}
    finally{delete sheet.dataset.busy;}
  }
  function menu(c,found,back){
    guard(c);
    const p=dialog('整理与交换');
    const own=found.filter(m=>!m.owner);
    sub(p,'当前筛选中有 '+own.length+' 条自己的记忆。收到的共享不参与整理和导出。');
    const actions=div(p,'sheet-tools');
    btn(actions,'导入记忆',()=>importFile(c,back),'','add');
    btn(actions,'按范围导出',()=>pick(c,own,false,back),'','arrow').disabled=!own.length;
    btn(actions,'检查重复与冲突',()=>review(c,own,false,back),'','review').disabled=own.length<2;
    btn(p,'批量移除',()=>pick(c,own,true,back),'danger').disabled=!own.length;
    btn(p,'返回记忆中心',back);
  }
  function excerpt(p,item,title){
    if(title)sub(p,title);
    el('p',p,'prose memory-copy',item.text);
    const props=[caption(item),item.topic].filter(Boolean).join(' · ');
    if(props)sub(p,props);
  }
  function pager(p,data,draw){
    const page=div(p,'stack'),bar=div(p,'line');
    const prev=btn(bar,'上一页',()=>show(Math.max(0,pos-16)),'soft');
    const label=el('span',bar,'sub flex');
    const next=btn(bar,'下一页',()=>show(pos+16),'soft');
    let pos=0;bar.hidden=data.length<=16;
    function show(index){
      pos=index;page.replaceChildren();
      const until=Math.min(index+16,data.length);
      for(let i=index;i<until;i++)draw(page,data[i],i);
      label.textContent=(index+1)+' – '+until+' / '+data.length;
      prev.disabled=!pos;next.disabled=until===data.length;
      if(p.isConnected)panel.scrollTop=0;
    }
    show(0);
    return ()=>show(pos);
  }
  function pick(c,items,forget,back){
    const p=dialog(forget?'选择要移除的记忆':'选择要导出的记忆');
    sub(p,forget?warning():'仅导出勾选的正文、分类、关键词、固定状态和时间。文件为未加密的 JSON，请选用可信的本机位置。');
    const selected=new Set(),bar=div(p,'line');
    const status=el('span',bar,'sub flex');
    const all=btn(bar,'全选此范围',()=>{
      if(items.length>limit)return notify('请先缩小筛选范围，每批最多 1000 条');
      for(const m of items)selected.add(m.id);update();redraw();
    },'soft');
    btn(bar,'清空',()=>{selected.clear();update();redraw();});
    const redraw=pager(p,items,(group,m)=>{
      const row=div(group,'memory-item');
      const box=check(row,m.text,selected.has(m.id));
      box.onchange=()=>{
        if(box.checked&&selected.size>=limit){box.checked=false;return notify('每批最多 1000 条');}
        if(box.checked)selected.add(m.id);else selected.delete(m.id);update();
      };
      const info=caption(m);if(info)sub(row,info);
    });
    const done=btn(p,'',async()=>{
      guard(c);
      const rows=items.filter(m=>selected.has(m.id));
      if(!rows.length||rows.length>limit)return;
      if(!forget){
        const result=await call(c,'export',{base:c.base,ids:rows.map(m=>m.id)});
        if(p.isConnected){back();notify('已导出 '+result.count+' 条记忆');}
        return;
      }
      const [form,restore]=confirmFrom(p,'确认移除 '+rows.length+' 条记忆？');
      sub(form,warning()+'聊天记录与生活条目仍保留，已发给模型的内容无法撤回。');
      const exclude=rows.some(sourceTopic)&&check(form,'同时排除相关原问答的摘要和上下文',true);
      btn(form,'确认移除',async()=>{
        await applySheet(form,c,rows.map(m=>({op:'forget',id:m.id,exclude:!!exclude?.checked})));
        if(form.isConnected){await open();notify('已移除选中的 '+rows.length+' 条记忆');}
      },'danger');
      btn(form,'取消',restore);
    },forget?'danger':'primary');
    function update(){
      status.textContent='已选 '+selected.size+' / '+items.length;
      all.disabled=selected.size===items.length;
      done.disabled=!selected.size;
      done.textContent=(forget?'移除':'导出')+'选中的 '+selected.size+' 条';
    }
    update();btn(p,'返回',back);
  }
  function importFile(c,back){
    const p=dialog('导入记忆');
    sub(p,'选择 Windows 或 Android 导出的 EchoDot 记忆 JSON。每次最多 1000 条、4 MB。导入前可逐项核对，不会导入聊天来源和授权。');
    sub(p,'接收角色 · '+currentName()+'。'+location());
    btn(p,'选择本机文件',async()=>{
      const data=await call(c,'import',{base:c.base});
      if(p.isConnected)return review(c,data.items,true,back);
    },'primary');
    btn(p,'取消',back);
  }
  function currentName(){return companion.current().name;}
  async function review(c,items,importing,back){
    const p=dialog(importing?'导入预览':'重复与冲突');
    const progress=sub(p,'正在本机比对…');
    guard(c);
    const index=memoryRules.index(),out=[];
    const prior=importing?c.own:[];
    for(let i=0;i<prior.length+items.length;i++){
      if(i%32===0){
        progress.textContent='已核对 '+i+' / '+(prior.length+items.length)+' 条';
        await new Promise(resolve=>setTimeout(resolve,0));
        if(!p.isConnected)return;
      }
      if(i<prior.length){index(prior[i],true);continue;}
      const m=items[i-prior.length],match=index(m);
      if(!importing&&!match)continue;
      out.push({m,match,choice:importing&&!match?'import':'skip'});
    }
    p.replaceChildren();
    const count=out.filter(x=>x.match?.duplicate).length,conflict=out.filter(x=>x.match&&!x.match.duplicate).length;
    if(!out.length){sub(p,'当前范围未发现重复或相近内容。');return btn(p,'返回',back,'soft');}
    sub(p,(importing?'新增 '+(out.length-count-conflict)+' · ':'')+'重复 '+count+' · 疑似冲突 '+conflict);
    sub(p,importing?'只预选新增项。替换会移除原有来源和共享权限。':'初始不做修改。逐对比较后，选择要移除的版本。');
    const top=div(p,'line'),status=el('span',top,'sub flex');
    status.setAttribute('role','status');
    if(importing)btn(top,'仅选新增',()=>{for(const x of out)x.choice=x.match?'skip':'import';refresh();update();},'soft');
    btn(top,'全不选',()=>{for(const x of out)x.choice='skip';refresh();update();});
    const refresh=pager(p,out,(group,row,i)=>{
      const card=div(group,'memory-item'),match=row.match;
      const title=match?(match.duplicate?'重复':'疑似冲突')+' · '+match.reason:'新增';
      el('strong',card,'',(i+1)+' · '+title);
      if(match)excerpt(card,match.other,importing?(match.other.id?'已有记忆':'文件内较早的一条'):'第一条');
      excerpt(card,row.m,importing?'文件内容':'第二条');
      const options=importing?
        [['skip','跳过'],['import',match?'另存一条':'导入']]:
        [['skip','本组不处理'],['first','移除第一条'],['second','移除第二条']];
      if(importing&&match?.other.id&&!match.duplicate)options.push(['replace','替换已有记忆']);
      const select=conversationStyle.selectRow(card,'处理方式',options,row.choice);
      select.onchange=()=>{row.choice=select.value;update();};
    });
    const exclude=check(p,'替换或移除时，同时排除相关原问答的摘要和上下文',true);
    const submit=btn(p,'',()=>{
      const actions=collect();
      if(!actions.length||actions.length>limit)return notify('每次请处理 1 至 1000 条');
      const changes=actions.filter(a=>a.id).length;
      const [sheet,restore]=confirmFrom(p,'核对本次操作');
      sub(sheet,'当前角色 · '+currentName());
      sub(sheet,'新增 '+(actions.length-changes)+' 条，'+(importing?'替换 ':'移除 ')+changes+' 条。');
      sub(sheet,importing?location():warning());
      if(changes)sub(sheet,'受影响的共享将撤回。'+(exclude.checked?'原问答会退出后续摘要与上下文。':'保留原问答的引用设置。'));
      btn(sheet,'确认'+(importing?'导入':'移除'),async()=>{
        const result=await applySheet(sheet,c,actions);
        if(sheet.isConnected){await open();notify('已处理 '+result.count+' 条记忆');}
      },importing?'primary':'danger');
      btn(sheet,'取消',restore);
    },importing?'primary':'danger');
    function collect(){
      if(!importing){
        const removed=new Map();
        out.forEach(({choice,match,m},i)=>{
          if(choice==='first')removed.set(match.other.id,i+1);
          if(choice==='second')removed.set(m.id,i+1);
        });
        out.forEach(({choice,match,m},i)=>{
          const first=removed.get(match.other.id),second=removed.get(m.id);
          if(first&&second){
            const clash=choice==='first'?second:first;
            throw Error('第 '+(i+1)+' 组的两条记忆都会被移除，请调整第 '+clash+' 组的选择。');
          }
        });
      }
      const seen=new Set(),actions=[];
      for(const row of out){
        if(row.choice==='skip')continue;
        const id=row.choice==='import'?'':row.choice==='second'?row.m.id:row.match.other.id;
        if(id&&seen.has(id)){
          if(importing)throw Error('同一条记忆被选中替换了多次，请只选一个版本。');
          continue;
        }
        if(id)seen.add(id);
        actions.push({op:importing?'import':'forget',id,item:importing?row.m:undefined,exclude:exclude.checked});
      }
      return actions;
    }
    function update(){
      try{
        const actions=collect();
        status.textContent='已选 '+actions.length+' 条';
        submit.textContent='核对 '+actions.length+' 项改动';
        submit.disabled=!actions.length||actions.length>limit;
        exclude.parentElement.hidden=!actions.some(a=>a.id&&sourceTopic(c.byKey.get(a.id)));
      }catch(e){submit.disabled=true;submit.textContent='请先处理选择冲突';status.textContent=e.message;}
    }
    update();btn(p,'放弃本次整理',back);
  }
  return {menu};
}
