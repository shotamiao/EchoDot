const providers={
 chat:['OpenAI 兼容','https://api.openai.com/v1/chat/completions','gpt-4.1-mini'],
 claude:['Anthropic','https://api.anthropic.com/v1/messages','claude-sonnet-4-5'],
 gemini:['Gemini','https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent','gemini-2.5-flash']
};
const modes={
 talk:['对话','想聊什么？','请用中文回答。'],
 ...(mobileLife?{life:['生活助手','例如，帮我记下今天跑步半小时，明早九点去取快递。']}:{}),
 sort:['整理笔记','把零散的想法写在这里，或选择已有记录。','将材料整理成简明的中文备忘，分为要点与下一步，不添加未提供的事实。'],
 plan:['拆分计划','例如 在六周内完成一本旅行相册','将目标拆成可执行的计划。只输出 JSON 对象 {"goal":"目标标题","stages":[{"name":"里程碑","tasks":["具体待办"]}]} 。最多 6 个里程碑，每个 6 条待办，每项不超过 80 字。'],
 review:['写复盘','这段时间，哪些事值得记住？','根据所选内容写一份中文复盘。分为进展、困难、下一步，区分事实和建议，不编造经历。']
};
let mode='talk',draft='',target='',answerText='',provider=null,mem=new Map(),pendingAI=false,requestToken=0,answerMode='',answerTarget='',lastPrompt='';
// Older preview hosts retain only an in-process exchange.
function keepCompanion(){
  if(companion)return companion.flush();
  if(!window.Journal?.keepChat)return;
  const state={mode,draft,target,answerText,answerMode,answerTarget,lastPrompt};
  let json=JSON.stringify(state);
  if(json.length>160000)json=JSON.stringify({mode,draft,target});
  window.Journal.keepChat(json);
}
function resumeCompanion(){
  if(companion)return;
  const raw=window.Journal?.resumeChat?.();
  if(!raw)return;
  const data=JSON.parse(raw);
  if(!Object.prototype.hasOwnProperty.call(modes,data.mode)||typeof data.draft!=='string')return;
  mode=data.mode;draft=data.draft;target=data.target||'';
  if(data.answerText && Object.prototype.hasOwnProperty.call(modes,data.answerMode)){
    answerText=data.answerText;answerMode=data.answerMode;answerTarget=data.answerTarget||'';lastPrompt=data.lastPrompt||'';
  }
}
// Keep only stable local IDs alongside drafts. A user can tighten access while a draft is parked.
let draftSources=[],draftReplay=false,draftSensitive=false;
async function checkSources(ids){
  if(!ids.length||!mobileLife)return;
  await unlockModule('notes');
  for(const id of new Set(ids)){
    if(!(await rpc('entry',id)).length)throw Error('引用的记录已移除或受限。请清空输入并重新选择，或取消附带最近问答。');
  }
}
async function useText(text,p,id='',sources=id?[id]:[]){
  await unlockModule('chat');
  if(pendingAI)return notify('请先等待当前回复结束。');
  if(companion){
    companion.init();
    if(companion.temporary||!companion.current().life)return notify('请先切换到允许使用生活助手的普通会话。');
    if(draft.trim())return confirmAction('替换当前草稿？','当前角色未发送的文字将被替换。',()=>setText(text,p,id,sources),'替换');
  }
  return setText(text,p,id,sources);
}
function setText(text,p,id,sources,replay=false,sensitive=false){
  draftReplay=replay;draftSensitive=sensitive;
  draftSources=sources||[];draft=text;target=id;mode=p;answerText='';companion?.schedule();return go('ai');
}
function endpoint(kind,url,model){
  if(kind==='gemini'&&window.Journal?.supportsModelTools?.()===true&&
    (url.includes('{model}')?url.indexOf('{model}')!==url.lastIndexOf('{model}'):!url.endsWith('/models/'+model+':generateContent')))
    throw Error('Gemini 地址与模型不一致，请核对地址，或在模型名称处使用 {model}。');
  const full=url.replace('{model}',model);
  if(!/^https:\/\/[a-zA-Z0-9.-]+(:[0-9]{1,5})?\/[a-zA-Z0-9._~/:+-]+$/.test(full)||full.length>480||
     !/^[a-zA-Z0-9._/+:~-]{1,120}$/.test(model)||!Object.hasOwn(providers,kind))throw Error('请填写完整的 HTTPS 接口路径和有效模型名，不要包含密钥、查询参数或空格。');
  const parsed=new URL(full);if(parsed.href!==full||parsed.pathname==='/')throw Error('请使用规范的 HTTPS 地址，域名小写，填写完整的接口路径。');
  return full;
}
let selectedProfile=null;
function profileLabel(row,pinned){
  return (pinned?'角色':'全局')+' · '+row[1]+' · '+row[4];
}
async function config(){
  if(!demo&&(edge||mobileProfiles)){
    if(pendingAI)return notify('请先等待当前回复结束。');
    companion?.flush();
    const p=dialog('连接模型');
    const editor=await modelProfiles.editor({journal:true,mobile:mobileProfiles,done:saved,cancel:hide});
    if(p.isConnected)p.append(editor);return;
  }
  const p=dialog('连接模型');
  sub(p,demo?'演示中未连接服务，请勿输入真实密钥。':'由你提供服务，调用可能产生费用。连接配置仅保存在这台设备。');
  const form=modelConnections.form(provider,{journal:true,demo});p.append(form.root);
  const status=sub(p,'保存会替换当前连接。服务地址和模型会显示在发送确认页。');
  const save=btn(p,'保存到本机',async()=>{
    if(demo)return;
    let fields;
    try{fields=form.read();endpoint(...fields);}catch(e){status.textContent=e.message;return;}
    if(fields[3]){form.clear();await rpc('config',...fields);}
    await saved('连接设置已保存，未发送任何内容');
  },'primary');save.disabled=demo;
  if(provider)btn(p,'移除本机连接和密钥',()=>confirmAction('移除连接','清除本机配置和已保存的 API 密钥。',async()=>{await rpc('forget');provider=null;await saved('已移除');}),'danger');
}
const memoryCall=(op,...args)=>companion?companion.memory(op,...args):rpc(op,...args);
async function memories(select=false){
  if(companion?.center)return companion.center.open(select);
  const token=requestToken;
  const rows=await memoryCall('memory');
  if(token!==requestToken||page!=='ai')return;
  const valid=new Map(rows);for(const [id,s] of mem)if(valid.get(id)!==s)mem.delete(id);
  const p=dialog(select?'本次使用的记忆':'记忆管理');
  sub(p,select?'仅本次发送可用。下次发送需重新勾选。':companion?.localMemory?'仅保存在本机，只有当前角色可用。':'只保存你主动添加的内容。开启生活同步后，记忆会随资料加密同步。');
  if(!select){
    const text=field(p,'新增记忆','',512,'area','例如 我通常在周末安排长时间阅读。');
    btn(p,'保存记忆',async()=>{if(!text.value.trim())return notify('请填写记忆');await memoryCall('pin',uuid(),text.value.trim());await memories();},'primary');
  }
  const query=field(p,'搜索记忆','',120,'search','输入一个或多个关键词');
  const bar=div(p,'line'),status=el('span',bar,'flex sub');
  status.setAttribute('aria-live','polite');
  const clearQuery=btn(bar,'清除搜索',()=>{query.value='';filter();query.focus();},'soft');
  const list=div(p,'memory-list'),items=[];
  const emptyList=sub(list,'');
  function filter(){
    const terms=query.value.toLowerCase().trim().split(/\s+/);
    let count=0;
    for(const item of items){
      item.node.hidden=!terms.every(term=>item.content.includes(term));
      if(!item.node.hidden)count++;
    }
    clearQuery.hidden=!query.value;
    status.textContent=count+' / '+rows.length+' 条'+(select?' · 已选 '+mem.size+' 条':'');
    emptyList.hidden=count>0;
    emptyList.textContent=rows.length?'没有匹配的记忆':'还没有保存记忆。';
  }
  query.oninput=filter;
  for(const [id,text] of rows){
    const card=div(list,'memory-item');
    items.push({node:card,content:text.toLowerCase()});
    if(select){
      const c=check(card,text,mem.has(id));
      c.onchange=()=>{if(c.checked)mem.set(id,text);else mem.delete(id);filter();};
    }else{
      el('p',card,'prose',text);
      const row=div(card,'line');
      btn(row,'编辑',()=>{
        const editor=dialog('编辑记忆'),value=field(editor,'记忆内容',text,512,'area');
        btn(editor,'保存修改',async()=>{
          if(!value.value.trim())return notify('请填写记忆');
          await memoryCall('edit',id,value.value.trim());mem.delete(id);await memories();
        },'primary');
      },'chip soft');
      btn(row,'移除',()=>confirmAction('移除记忆',companion?.localMemory?'永久删除本机这条记忆。':'此角色将不再使用这条记忆。可在生活回收站管理副本。',async()=>{
        await memoryCall('unpin',id);mem.delete(id);await memories();
      }),'danger chip');
    }
  }
  filter();
  if(select){
    const actions=div(p,'line');
    btn(actions,'完成选择',render,'primary flex');btn(actions,'管理记忆',()=>memories(false),'soft');
  }else if(rows.length)btn(p,'移除全部记忆',()=>confirmAction('移除全部记忆',companion?.localMemory?'永久删除本机当前角色的所有记忆，包括搜索结果以外的内容。':'将移除所有记忆，包括搜索结果以外的内容，也会同步到其他已连接设备。回收站和以前的备份仍可能含有副本。',async()=>{
    await memoryCall('clear');mem.clear();await saved('已移除');
  }),'danger');
}
// The native review page passes a local identifier only. Re-read the record in the
// receiving role and require a second explicit choice before creating a draft.
async function offerReviewed(link){
  if(!companion||pendingAI||page!=='ai')return;
  const token=requestToken,role=companion.current();
  const [kind,first,second]=link.split(':');
  const memory=kind==='memory';
  if(memory&&role.id!==first)throw Error('角色已切换。请回到共同回忆重新选择。');
  if(!memory&&(kind!=='entry'||!role.life))throw Error('当前角色未开启生活记录引用，请回到回顾页重新选择。');
  async function read(){
    if(memory)return new Map(await memoryCall('memory')).get(second);
    await unlockModule('notes');
    const row=(await rpc('entry',first))[0];
    return row&&[row[0],row[1]].filter(Boolean).join('\n');
  }
  const source=await read();
  if(token!==requestToken||page!=='ai')return;
  if(!source)throw Error('往事已移除或访问权限已改变。');
  const panel=dialog('和'+role.name+'聊这条往事');
  sub(panel,memory?'新会话只勾选这条记忆。退出后需重新选择。':'新会话的草稿只引用标题和正文，不含附件、心情评分或其他往事。');
  el('p',panel,'card prose',source);
  sub(panel,'原会话和草稿会保留。发送前还可以编辑和核对。');
  btn(panel,'新建聊天草稿',async()=>{
    if(token!==requestToken||pendingAI)return;
    const selected=await read();
    if(token!==requestToken||page!=='ai'||pendingAI||!panel.isConnected||shade.hidden)return;
    if(selected!==source)throw Error('内容已变化，请重新选择。');
    return companion.fromReview(memory?'我想和你聊聊这段回忆。':source,memory?'':first,memory?second:'',memory?source:'');
  },'primary');
  btn(panel,'取消',hide);
}
async function pickNote(){
  await unlockModule('notes');
  const token=requestToken;
  const p=dialog('引用生活记录'),search=field(p,'按标题查找','','96','search'),list=div(p);
  const include=new Map();let seq=0;
  const use=btn(p,'加入输入框',async()=>{
    if(!include.size)return notify('请先选择记录');
    const picked=[...include.keys()];
    const rows=await Promise.all(picked.map(id=>rpc('entry',id)));
    if(rows.some(r=>!r.length))return notify('记录已移除或受限，请重新选择');
    const text=[draft,...rows.map(r=>r[0]?.slice(0,2).join('\n'))].filter(Boolean).join('\n\n');
    if(text.length>16000)return notify('合计超过 16000 字，请减少所选记录');
    if(token!==requestToken||page!=='ai')return;
    draftSources=[...new Set([...draftSources,...picked])];draft=text;companion?.schedule();await render();
  },'primary');
  p.insertBefore(use,list);
  async function show(offset=0){
    const cur=++seq,rows=await rpc('notes',search.value.trim(),offset);if(cur!==seq)return;
    list.replaceChildren();
    for(const [id,k,title,d] of rows.slice(0,40)){
      const c=check(list,(d?d.slice(5)+' · ':'')+types[k]+' · '+title,include.has(id));
      c.onchange=()=>{if(c.checked&&include.size>=8){c.checked=false;return notify('每次最多选 8 条');}
        c.checked?include.set(id,true):include.delete(id);use.textContent='加入输入框 · '+include.size;};
    }
    if(!rows.length)sub(list,'没有匹配的记录。');
    if(offset)btn(list,'上一页',()=>show(offset-40));
    if(rows.length>40)btn(list,'下一页',()=>show(offset+40));
  }
  search.oninput=()=>show().catch(fail);await show();
}
function payload(p,s){
  const [k,u,model]=p;endpoint(k,u,model);
  if(k==='gemini')return {contents:[{role:'user',parts:[{text:s}]}]};
  return {model,messages:[{role:'user',content:s}],...(k==='claude'?{max_tokens:3072}:{})};
}
function extract(k,raw){
  const r=JSON.parse(raw);
  const text=k==='chat'?r.choices?.[0]?.message?.content:
    (k==='claude'?r.content:r.candidates?.[0]?.content?.parts)?.filter(x=>!x.thought&&typeof x.text==='string').map(x=>x.text).join('\n');
  if(typeof text!=='string'||!text.trim()||text.length>60000)throw Error();
  return text.trim();
}
function stopWaiting(){
  requestToken++;pendingAI=false;
  if(typeof cancelChatRequest==='function')cancelChatRequest();
}
async function previewSend(){
  if(pendingAI)return;
  const scope=++requestToken;
  const snapshot=()=>JSON.stringify([draft,mode,target,draftReplay,draftSensitive,draftSources,[...mem]]);
  const form=snapshot();
  const unchanged=()=>scope===requestToken&&page==='ai'&&snapshot()===form;
  companion?.flush();
  if(!draft.trim())return notify('请先写下想法或选择一条记录');
  const question=draft.trim(),parent=target,role=companion?.current();
  if(companion?.care?.stopCommand(question))return companion.care.stop(unchanged);
  const local=companion&&!draftReplay&&conversationStyle.command(question);
  if(local)return conversationStyle.choose(local,0,true);
  const tone=companion&&mode==='talk'?conversationStyle.prompt(question):null;
  const canAdd=mobileLife&&role?.life&&!companion.temporary;
  const kind=mode==='talk'&&canAdd&&!conversationStyle.quiet&&tone?.intent==='normal'&&
    !draftReplay&&!draftSources.length&&!mem.size&&lifeAssistant.wants(question)?'life':mode;
  const ticket=kind==='talk'&&!draftReplay?companion?.care?.ticket():null;
  if(kind==='life'&&!canAdd)throw Error('请先切换到允许使用生活助手的普通会话。');
  if(kind!=='life'&&mem.size){
    const valid=new Map(await memoryCall('memory'));
    if(!unchanged())return;
    for(const [id,s] of mem)if(valid.get(id)!==s){mem.clear();return notify('记忆已更新，请重新选择。');}
  }
  const sources=[...draftSources],recentSources=new Set();
  if(sources.length&&role&&!role.life)throw Error('当前角色未开启生活记录引用。请清空输入或切换角色。');
  await checkSources(sources);
  if(!unchanged())return;
  const history=kind==='talk'&&companion&&!companion.temporary?companion.context.prepare(question):null;
  const recent=kind==='talk'?(history?history.raw:companion?.recent(recentSources)):'';
  if(role&&!role.life&&kind!=='talk')throw Error('当前角色未开启生活助手。');
  const profile=selectedProfile,pinned=!!role?.profileId;
  const usage=profile&&modelUsage?await modelUsage.read(profile):null;
  if(!unchanged())return;
  const p=dialog('发送前确认'),cfg=provider?.slice(0,3);
  if(cfg){
    el('strong',p,'',profile?profileLabel(profile,pinned):(modelConnections.label(cfg)||providers[cfg[0]][0])+' · '+cfg[2]);
    try{sub(p,endpoint(...cfg));}catch(error){
      sub(p,error.message);return btn(p,'核对连接',config,'primary');
    }
  }
  else if(mobileProfiles&&pinned){
    if(companion.temporary)return sub(p,'角色连接已失效。请结束临时聊天后编辑角色。');
    sub(p,'角色连接已失效。请重新选择，草稿已保留。');
    return btn(p,'编辑角色',companion.editCurrent,'primary');
  }
  else sub(p,'尚未配置模型。下方是将发送的完整文字。');
  const personal=kind==='talk'&&tone?.personal?check(p,'本次附带已授权的个人资料'):null;
  const include=recent?check(p,'附带最近问答（最多 '+(history?.depth||6)+' 轮）'):null;
  const notes=history?.notes?check(p,'附带较早的摘要（'+history.noteIds.length+' 条）'):null;
  if(companion&&conversationStyle.quiet)sub(p,'安静陪伴仍在继续，只有确认后才会向模型发送这一条。');
  if(kind==='life')sub(p,'生活助手只生成草稿。核对并确认添加后才会写入生活空间。');
  const meter=usage?modelUsage.preview(p,usage):null;
  const preview=el('p',p,'card prose');
  function updatePreview(){
    if(kind==='life'){preview.textContent=lifeAssistant.prompt(question);meter?.show(preview.textContent);return;}
    preview.textContent=[modes[kind][2],role&&'角色名：'+role.name,role?.persona&&'角色设定：'+role.persona,
      kind==='talk'&&tone?.prompt,personal?.checked&&'用户授权的个人资料\n'+tone.personal,
      notes?.checked&&'较早的问答摘要（仅供参考）\n'+history.notes,
      include?.checked&&'最近问答\n'+recent,mem.size&&'本次参考的记忆\n'+[...mem.values()].join('\n'),
      '用户内容\n'+question].filter(Boolean).join('\n\n');
    meter?.show(preview.textContent);
  }
  if(include)include.onchange=updatePreview;
  if(personal)personal.onchange=updatePreview;
  if(notes)notes.onchange=updatePreview;
  updatePreview();
  sub(p,'这次仅把上面的文字提交给所选第三方服务。请先核对隐私信息和接收地址。');
  if(meter?.blocked)return btn(p,'返回编辑',hide,'soft');
  if(!cfg)return btn(p,'设置 API',config,'primary');
  btn(p,'确认发送',async()=>{
    if(pendingAI||!unchanged()||!p.isConnected||shade.hidden)return;
    const prompt=preview.textContent;
    const meta={caption:kind==='talk'&&tone&&tone.intent!=='normal'?tone.label:'',
      privateContext:!!personal?.checked||mem.size>0||draftSensitive||sources.length>0,
      usedContext:!!(include?.checked||notes?.checked),contextVersion:history?.version||''};
    const references=[...new Set(include?.checked?[...sources,...recentSources]:sources)];
    if(references.length&&role&&!role.life)throw Error('当前角色未开启生活记录引用，请取消附带最近问答。');
    if(kind!=='life'&&mem.size){
      const visible=await memoryCall('memory'),valid=new Map(visible);
      if(!unchanged()||pendingAI||shade.hidden||!p.isConnected)return;
      if(companion?.center)meta.memoryRefs=visible.filter(([id])=>mem.has(id)).map(([id,,tag])=>[id,tag]);
      for(const [id,value] of mem)if(valid.get(id)!==value){mem.clear();await render();return notify('记忆已更新，请重新选择。');}
    }
    if(!p.isConnected||shade.hidden||preview.textContent!==prompt||!unchanged())return;
    if(companion&&!companion.temporary)companion.assertCurrent();
    const delay=kind==='talk'&&companion?conversationStyle.pace:0;
    const token=++requestToken;pendingAI=true;mem.clear();answerText='';
    try{
      await render();
      if(token!==requestToken)return;
      await checkSources(references);
      if(token!==requestToken)return;
      if(companion&&!companion.temporary)companion.assertCurrent();
      const started=performance.now();
      const body=JSON.stringify(payload(cfg,prompt));
      const [[raw]]=profile
        ?await rpc('askProfile',profile[0],profile[7],pinned?'1':'0',...cfg,body,...(meter?.args||[]))
        :await rpc('ask',...cfg,body);
      if(token!==requestToken)return;
      let reply;
      try{reply=extract(cfg[0],raw);}catch{throw Error('服务返回的内容无法读取，请核对接口格式。');}
      const wait=delay-(performance.now()-started);
      if(wait>0)await new Promise(resolve=>setTimeout(resolve,wait));
      if(token!==requestToken)return;
      if(companion){
        companion.saveReply(question,reply,kind,parent,references,meta);
        if(ticket)companion.care.answered(ticket);
      }
      else{answerText=reply;lastPrompt=question;answerMode=kind;answerTarget=parent;}
    }finally{if(token===requestToken){pendingAI=false;if(page==='ai')await render();}}
  },'primary');
  btn(p,'返回编辑',hide);
}
function planForm(data,parent='',turnId='',sources=draftSources){
  const p=dialog('核对计划');
  sub(p,parent?'已选目标保持原样，只添加下方阶段和待办。':'保存后会在「计划」中创建一个目标，原记录保持不变。');
  const goal=field(p,'目标',String(data.goal||'').slice(0,96));goal.disabled=!!parent;
  const groups=[],container=div(p,'stack');
  function stage(title,tasks){
    if(groups.length>=6)return notify('最多 6 个阶段');
    const block=div(container,'card stack'),name=field(block,'里程碑',String(title||'').slice(0,96)),list=[];
    function task(t){
      if(list.length>=6)return notify('每个阶段最多 6 条');
      const line=div(block,'row'),c=check(line,'',true),x=field(line,'',String(t||'').slice(0,96),96,'text','待办内容');
      x.parentElement.className='flex';x.setAttribute('aria-label','待办内容');c.setAttribute('aria-label','保留这条待办');const when=field(block,'','',10,'date');when.setAttribute('aria-label','安排日期，可留空');
      when.parentElement.className='task-date';
      list.push([c,x,when]);
    }
    for(const s of tasks)task(s);
    btn(block,'添加待办',()=>task(''),'soft chip','add');
    groups.push([name,list]);
  }
  for(const g of data.stages)stage(g.name,g.tasks);
  btn(p,'添加里程碑',()=>stage('',['']),'soft','add');
  btn(p,'确认写入计划',async()=>{
    const id=parent||uuid(),rows=[],title=goal.value.trim();
    if(!parent&&!title)return notify('请填写目标');
    if(!parent)rows.push(id,4,title,'','','');
    let count=0;
    for(const [n,list] of groups){
      const tasks=list.filter(([c,x])=>c.checked&&x.value.trim()).map(([,x,d])=>[x.value.trim(),d.value]);
      if(!tasks.length)continue;
      if(!n.value.trim())return notify('请填写里程碑名称');
      const mid=uuid();rows.push(mid,5,n.value.trim(),'','',id);
      for(const [s,d] of tasks){rows.push(uuid(),3,s,'',d,mid);count++;}
    }
    if(!count)return notify('请保留至少一条待办');
    await unlockModule('notes');
    const refs=[...new Set([...sources,...(parent?[parent]:[])])];
    if(mobileLife&&refs.length)await rpc('derived',refs.join(''),...rows);
    else await rpc('batch',...rows);
    answerText='';target='';
    if(turnId)companion.markSaved(turnId);
    await saved('已保存到计划 · '+count+' 条待办');
  },'primary');
}
function parsePlan(raw){
  try{
    const v=JSON.parse(raw.replace(/^\x60{3}(?:json)?\s*|\s*\x60{3}$/gi,''));
    if(typeof v.goal==='string'&&Array.isArray(v.stages)&&v.stages.length&&v.stages.length<=6&&
       v.stages.every(x=>typeof x.name==='string'&&Array.isArray(x.tasks)&&x.tasks.length&&x.tasks.length<=6&&x.tasks.every(t=>typeof t==='string')))return v;
  }catch{}
  return null;
}
async function assistant(root){
  const stack=div(root,'stack ai');
  companion?.init();
  const life=!companion||companion.current().life;
  const temp=companion?.temporary;
  const items=companion?.entries()||[];
  if(!companion){
    btn(tools,'记忆库',()=>memories(false),'soft').disabled=pendingAI;
    btn(tools,'API',config,'','settings').disabled=pendingAI;
  }
  const tickets=mobileLife&&life&&!temp?items.filter(x=>x.lifeRows).map(x=>x.id):[];
  const rows=await rpc(mobileProfiles?'profiles':'public');
  const states=new Map(tickets.length?await rpc('lifeStates',...tickets):[]);
  if(!root.isConnected)return;
  const previous=selectedProfile;
  selectedProfile=mobileProfiles?companion.resolveProfile(rows):null;
  if(mobileProfiles&&previous?.[7]!==selectedProfile?.[7])mem.clear();
  provider=mobileProfiles?selectedProfile?.slice(2,5):rows[0]||null;
  const model=mobileProfiles?(selectedProfile?profileLabel(selectedProfile,companion.current().profileId):
    companion.current().profileId?'角色连接已失效':'尚未连接模型'):
    provider?(modelConnections.label(provider)||providers[provider[0]][0])+' · '+provider[2]:'尚未连接模型';
  companion?.header(model);
  const conversation=div(stack,'conversation');
  conversation.setAttribute('aria-live','polite');
  if(items.length)companion.draw(conversation,items,states);
  if(!answerText && !pendingAI && !items.length){
    const title=div(conversation,'welcome');
    if(companion?.localMemory)div(title,'role-avatar',Array.from(companion.current().name).slice(0,2).join(''));
    else title.append($('.brand img').cloneNode());
    el('h2',title,'',temp?'和'+companion.current().name+'临时聊天':mode==='talk'?'今天过得怎么样？':modes[mode][0]);
    sub(title,temp?'退出后清除，不读写记忆。':mode==='talk'?'开心的事、烦心的事，都可以慢慢说。':modes[mode][1]);
    if(companion&&!provider)btn(title,companion.current().profileId?'编辑角色':'连接模型',companion.current().profileId&&!temp?companion.editCurrent:config,'soft');
  }else if(pendingAI)sub(conversation,'正在等待回复…');
  if(companion)return mobileComposer(stack,conversation,life,temp);
  const dock=div(stack,'chat-dock');
  const bar=div(dock,'modes');
  for(const [k,[label]] of Object.entries(life&&!temp?modes:{})){
    const b=btn(bar,label,()=>{mode=k;if(k!=='plan')target='';companion?.schedule();return render();},'chip'+(mode===k?' soft':''));
    b.disabled=pendingAI;
    b.setAttribute('aria-pressed',String(mode===k));
  }
  const box=div(dock,'card composer'),t=el('textarea',box);t.setAttribute('aria-label','给'+(companion?.current().name||'小铃')+'的内容');t.value=draft;t.placeholder=modes[mode][1];t.maxLength=16000;
  t.readOnly=pendingAI;
  t.oninput=()=>{draft=t.value;if(!draft&&!target)draftSources=[];companion?.schedule();};
  t.onkeydown=e=>{if(e.ctrlKey && e.key==='Enter'&&!e.isComposing&&!pendingAI){e.preventDefault();previewSend().catch(fail);}};
  const row=div(box,'line compose-tools');
  if(life&&!temp&&mode!=='life')btn(row,'引用记录',pickNote,'chip','add').disabled=pendingAI;
  if(mode==='life')sub(row,'先核对，再保存');
  else if(!temp)btn(row,'选记忆'+(mem.size?' · '+mem.size:''),()=>memories(true),'chip').disabled=pendingAI;
  else sub(row,'不保存聊天');
  div(row,'flex');
  if(pendingAI)btn(row,'停止等待',()=>{pendingAI=false;requestToken++;return render();},'soft');
  else btn(row,'预览发送',previewSend,'primary','arrow');
  if(target)sub(dock,'拆分已有目标，保存时只追加新阶段和待办。');
  const local=div(dock,'line status-line');
  sub(local,model);
  div(local,'flex');
  if(mode==='plan'&&life&&!temp)btn(local,'手动拆分',()=>planForm({goal:draft.split('\n')[0],stages:[{name:'第一阶段',tasks:['']}]},target),'chip soft').disabled=pendingAI;
  btn(local,companion?'清空输入':'清空',()=>{draftSources=[];draft=answerText=target=lastPrompt=answerMode=answerTarget='';mem.clear();pendingAI=false;requestToken++;companion?.schedule();keepCompanion();return render();},'chip').disabled=pendingAI;
  if(answerText){
    el('p',conversation,'question prose',lastPrompt);
    const result=div(conversation,'reply stack'),plan=answerMode==='plan'?parsePlan(answerText):null;
    el('h2',result,'',answerMode==='talk'?'小铃':modes[answerMode][0]+' · 草稿');
    if(plan){
      el('strong',result,'',plan.goal);
      for(const s of plan.stages)el('p',result,'prose',s.name+'\n'+s.tasks.map(x=>'· '+x).join('\n'));
      btn(result,'核对并选择待办',()=>planForm(plan,answerTarget),'primary');
    }else{
      if(answerMode==='plan')sub(result,'返回格式无法直接拆分，可编辑后保存为备忘。');
      el('p',result,'prose',answerText);
      const actions=div(result,'line');
      btn(actions,'另存为'+(answerMode==='review'?'日记':'备忘'),()=>write(answerMode==='review'?1:2,answerMode==='review'?'小铃复盘':lastPrompt.split('\n')[0].slice(0,65),answerText.slice(0,8192),today()),'soft').disabled=answerText.length>8192;
      if(answerText.length>8192)sub(result,'超过单篇 8192 字上限，请分段复制。');
      btn(actions,'继续追问',()=>{draft=('上一次提问\n'+lastPrompt+'\n上一次回复\n'+answerText+'\n接着问\n').slice(-15000);mode='talk';target='';return render();},'soft');
    }
  }
}
