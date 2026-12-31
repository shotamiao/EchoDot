// Android's bundled document only. Keep provider keys, grants and temporary chat out of storage.
const companion=window.Journal?.chatRead && window.Journal?.chatWrite ? createCompanion(window.Journal) : null;
const mobileProfiles=!!companion&&window.Journal.supportsProfiles?.()===true;

function createCompanion(port){
  const original='0'.repeat(32),cache=new Map();
  const pageSize=18;
  let book=null,temp=null,timer,dirty=false,offset=0,focusId='';
  const current=()=>book.roles.find(r=>r.id===book.active);
  const thread=(r=current())=>r.sessions.find(t=>t.id===r.current);
  const key=(r,id=r.current,turn='')=>turn?'t:'+r.id+':'+id+':'+turn:'d:'+r.id+':'+id;
  function read(k){
    const raw=port.chatRead(k);
    if(typeof raw!=='string')throw Error('聊天资料无法解密，请检查设备密钥。原记录已保留。');
    return raw?JSON.parse(raw):null;
  }
  function message(t,id){
    const k=key(current(),t.id,id);
    if(!cache.has(k)){
      const item=read(k);
      if(!item||item.id!==id)throw Error('无法读取这条消息。');
      if(cache.size>=48)cache.delete(cache.keys().next().value);
      cache.set(k,item);
    }
    return cache.get(k);
  }
  function role(id,name,persona,life){
    return {id,name,persona,life,current:uuid(),sessions:[],memories:[]};
  }
  function init(){
    if(book)return;
    book=read('root')||{revision:0,active:original,roles:[role(original,'小铃','',true)]};
    try{restore();port.reconcileCare?.();}catch(e){book=null;throw e;}
  }
  // A failed transaction leaves the old index and composer intact.
  function change(edit,opening=false){
    if(temp)throw Error('临时聊天不会写入本机。');
    const next=JSON.parse(JSON.stringify(book)),r=next.roles.find(x=>x.id===next.active);
    next.revision++;
    const writes={root:next};
    edit(r,writes,next);
    // Read the destination draft before committing a role or thread switch.
    const destination=next.roles.find(x=>x.id===next.active);
    let restored=null;
    if(opening&&thread(destination)?.draft){
      const destKey=key(destination);
      restored=writes[destKey]||read(destKey);
      if(!restored)throw Error('无法读取目标草稿，请重新打开。');
    }
    if(!port.chatWrite(String(book.revision),JSON.stringify(writes)))
      throw Error('保存失败，请检查存储空间。若在其他窗口改过资料，请重新打开。');
    book=next;
    if(opening)port.reconcileCare?.();
    for(const k of Object.keys(writes))cache.delete(k);
    return restored;
  }
  function ensure(r){
    let t=thread(r);
    if(!t){t={id:r.current,title:'新会话',at:Date.now(),ids:[]};r.sessions.unshift(t);}
    return t;
  }
  function flush(){
    clearTimeout(timer);
    if(!book||temp||!dirty)return;
    change((r,w)=>{
      const has=!!draft.trim(),t=has?ensure(r):thread(r);
      w[key(r)]=has?{draft,mode,target,sources:draftSources,replay:draftReplay,sensitive:draftSensitive}:null;
      if(!t)return;
      t.draft=has;
      if(has)t.at=Date.now();
      else if(!t.ids.length)r.sessions=r.sessions.filter(x=>x.id!==t.id);
    });
    dirty=false;
  }
  function schedule(){
    if(!book||temp)return;
    dirty=true;clearTimeout(timer);
    timer=setTimeout(()=>{try{flush();}catch(e){fail(e);}},350);
  }
  function restore(record=!temp&&thread()?.draft?read(key(current())):null){
    const r=current();
    if(!temp&&thread()?.draft&&!record)throw Error('无法读取草稿，请重新打开。');
    conversationStyle.reset();
    clearTimeout(timer);dirty=false;mem.clear();cache.clear();offset=0;focusId='';
    draftReplay=!!record?.replay;draftSensitive=!!record?.sensitive;
    draftSources=record?.sources||(record?.target?[record.target]:[]);
    draft=record?.draft||'';mode=r.life&&record?.mode||'talk';target=r.life&&record?.target||'';
    answerText=lastPrompt=answerMode=answerTarget='';
    requestToken++;
  }
  function idle(){
    if(pendingAI)throw Error('请先停止等待或等回复结束。');
    flush();
  }
  function activate(edit,focus=''){
    idle();
    const record=change(edit,true);
    restore(record);focusId=focus;
    if(focus && thread()){
      const ids=thread().ids;
      offset=Math.floor((ids.length-1-ids.indexOf(focus))/pageSize)*pageSize;
    }
    return render();
  }
  function openFound(link){
    init();
    const [roleId,sessionId,turnId]=link.split(':');
    const role=book.roles.find(r=>r.id===roleId&&!r.archived);
    const session=role?.sessions.find(t=>t.id===sessionId);
    if(!session||(turnId&&!session.ids.includes(turnId)))throw Error('原会话或消息已移除。');
    return activate((r,w,next)=>{
      next.active=roleId;
      next.roles.find(x=>x.id===roleId).current=sessionId;
    },turnId);
  }
  // Keep any existing draft and history intact. Start an isolated thread after explicit selection.
  function fromReview(text,id,memoryId,value){
    idle();
    if(temp||current().archived||(id&&!current().life))throw Error('当前会话不能引用这条记录。');
    const record=change((r,w)=>{
      r.current=uuid();
      ensure(r).draft=true;
      w[key(r)]={draft:text,mode:'talk',target:'',sources:id?[id]:[]};
    },true);
    restore(record);
    if(memoryId)mem.set(memoryId,value);
    return render();
  }
  function jump(id){
    idle();
    const t=thread(),position=t?.ids.indexOf(id);
    if(!t||position<0)return notify('原消息已移除。');
    offset=Math.floor((t.ids.length-1-position)/pageSize)*pageSize;
    focusId=id;return render();
  }
  const context=createThreadContext({current,thread,message,change,key,idle,jump});
  const care=createCheckIns({port,current,thread,message,idle,activate,jump,isTemp:()=>!!temp});
  function reloadMemory(expected,next){
    if(expected===next)return;
    if(!book||temp||book.revision!==expected)throw Error('会话已更新，请重新打开陪伴。');
    const latest=read('root');
    if(!latest||latest.revision!==next||latest.active!==book.active)throw Error('记忆已更改，请重新打开陪伴核对。');
    book=latest;cache.clear();
  }
  const center=createMemoryCenter({port,current,revision:()=>book.revision,reload:reloadMemory,
    thread,idle,activate,isTemp:()=>!!temp,assertCurrent});
  function enterTemp(){
    idle();temp=[];restore();return render();
  }
  function exitChat(){
    stopWaiting();
    conversationStyle.reset();
    if(!temp){flush();return;}
    temp.length=0;temp=null;
    draft=answerText=target=lastPrompt=answerMode=answerTarget='';
    draftReplay=draftSensitive=false;draftSources=[];mem.clear();cache.clear();
    try{restore();}
    catch{book=null;notify('临时聊天已清除，请重新打开原会话。');}
  }
  function leaveTemp(){exitChat();return render();}
  function assertCurrent(){
    const next=read('root');
    if((next?.revision||0)!==book.revision||next&&next.active!==book.active)
      throw Error('角色或会话已更新，请重新打开后核对内容。');
  }
  function output(action,item){
    idle();const t=thread();
    if(!t?.ids.length||temp||!port.chatText)return notify('当前会话没有可用的普通问答');
    port.chatText(action,current().id,t.id,item?.id||'',String(book.revision));
  }
  function exportSheet(){
    const p=dialog('导出当前会话');
    sub(p,'只导出本次会话的普通问答。生活引用、工具操作、带隐私标记的问答、草稿和摘要会跳过。');
    sub(p,'导出的是未加密的 TXT 文件。请先核对聊天内容，再选择本机保存位置。');
    btn(p,'导出全部普通问答',()=>output('thread'),'primary');
    btn(p,'仅导出收藏的普通问答',()=>output('stars'),'soft');
    btn(p,'取消',hide);
  }
  function preferences(settings){
    idle();change(r=>{r.settings=settings;});
  }
  function saveReply(question,reply,kind,parent,sources=[],meta={}){
    const turn={id:uuid(),at:Date.now(),question,reply,kind,parent,sources,...meta};
    if(kind==='life'){
      Object.assign(turn,lifeAssistant.parse(reply));
      mode='talk';
    }
    if(temp)temp.push(turn);
    else change((r,w)=>{
      const t=ensure(r);
      if(!t.ids.length&&!t.renamed)t.title=question.replace(/\s+/g,' ').slice(0,48);
      t.ids.push(turn.id);t.at=turn.at;t.draft=false;
      w[key(r,t.id,turn.id)]=turn;w[key(r)]=null;
    });
    clearTimeout(timer);dirty=false;draftSources=[];draftReplay=draftSensitive=false;draft=target='';mem.clear();offset=0;
  }
  function recent(sources=new Set()){
    if(mode!=='talk')return '';
    const t=thread(),lines=[];let remaining=5000;
    const ids=temp||t?.ids||[];
    for(let i=ids.length-1;i>=0 && lines.length<6;i--){
      const item=temp?ids[i]:message(t,ids[i]);
      if(item.kind!=='talk'||item.privateContext)continue;
      const line='我：'+item.question+'\n'+current().name+'：'+item.reply;
      if(line.length>remaining)break;
      for(const id of item.sources||[])sources.add(id);
      lines.unshift(line);remaining-=line.length+2;
    }
    return lines.join('\n\n');
  }
  async function memory(op,...args){
    if(temp)throw Error('临时聊天不使用记忆。');
    if(center){
      if(op==='memory')return center.rows();
      throw Error('请从记忆中心操作。');
    }
    const owner=current().id;
    await unlockModule('memory');
    if(temp||current().id!==owner)throw Error('角色已切换，请重新打开记忆库。');
    if(owner===original)return rpc(op,...args);
    if(!current().memories){
      const latest=read('root');
      if(!latest||latest.revision!==book.revision)throw Error('角色资料已更新，请重新打开陪伴。');
      for(const role of book.roles){
        const saved=latest.roles.find(x=>x.id===role.id);
        if(!Array.isArray(saved?.memories))throw Error('请重新解锁记忆库。');
        role.memories=saved.memories;
      }
    }
    if(op==='memory')return current().memories;
    change(r=>{
      const [id,value]=args;
      if(op==='pin')r.memories.unshift([id,value]);
      else if(op==='clear')r.memories=[];
      else{
        const i=r.memories.findIndex(x=>x[0]===id);
        if(i<0)throw Error('记忆已变化，请重新打开。');
        if(op==='edit')r.memories[i][1]=value;
        else if(op==='unpin')r.memories.splice(i,1);
        else throw Error('无效操作');
      }
    });
  }
  // Like Kelivo Assistant.chatModelId, an empty selection follows the global default.
  // Persist only an opaque local profile ID. No role owns a copy of the API key.
  let connections=[];
  function resolveProfile(rows){
    connections=rows;
    const id=current().profileId;
    return id?rows.find(row=>row[0]===id):modelProfiles.current(rows);
  }
  function roles(){
    idle();
    const p=dialog('角色管理');
    const actions=div(p,'sheet-tools');
    btn(actions,'回复与相处偏好',conversationStyle.preferences,'','settings');
    btn(actions,'我的资料与授权',conversationStyle.profile,'','pen');
    if(care)btn(actions,'主动关心',care.settings,'','history');
    if(modelUsage)btn(actions,'模型用量',()=>modelUsage.open(),'','review');
    btn(actions,center?'记忆中心':'记忆库',()=>memories(false),'','memory');
    btn(p,'新建角色',()=>editRole(null),'primary','add');
    const q=field(p,'搜索角色','','32','search'),list=div(p,'stack');
    const archive=check(p,'只看已归档');
    function draw(){
      list.replaceChildren();
      const rows=book.roles.filter(r=>!!r.archived===archive.checked&&r.name.toLowerCase().includes(q.value.trim().toLowerCase()));
      rows.sort((a,b)=>Number(b.id===book.active)-Number(a.id===book.active));
      for(const r of rows){
        const row=div(list,'memory-item'),head=div(row,'line');
        el('strong',head,'flex',r.name);sub(head,r.id===book.active?'当前角色':r.archived?'已归档':'');
        sub(row,(r.life?'生活助手已开启':'仅聊天')+' · '+r.sessions.length+' 个会话');
        if(mobileProfiles)sub(row,r.profileId?'指定连接 · '+(connections.find(x=>x[0]===r.profileId)?.[1]||'已失效'):'跟随全局');
        const bar=div(row,'line');
        if(!r.archived){
          if(r.id===book.active)btn(bar,'编辑角色',()=>editRole(r),'soft');
          else btn(bar,'切换',()=>activate((_,w,next)=>next.active=r.id),'soft');
        }
        if(r.id!==original&&r.id!==book.active)btn(bar,r.archived?'恢复':'归档',()=>{
          change((_,w,next)=>next.roles.find(x=>x.id===r.id).archived=!r.archived);port.reconcileCare?.();draw();
        });
      }
      if(!rows.length)sub(list,'没有匹配的角色');
    }
    q.oninput=archive.onchange=draw;draw();p.insertBefore(archive.parentElement,list);
  }
  function editRole(old){
    const p=dialog(old?'编辑角色':'新建角色');
    const name=field(p,'角色名称',old?.name||'',16),persona=field(p,'角色设定',old?.persona||'',800,'area','性格、称呼和相处方式');
    const life=check(p,mobileLife?'允许生活助手、引用记录和拆分计划':'允许引用记录、整理笔记和拆分计划',!!old?.life);
    let pick;
    if(mobileProfiles){
      const label=el('label',p,'','角色模型连接');
      pick=el('select',label);pick.setAttribute('aria-label','角色模型连接');
      const global=modelProfiles.current(connections);
      pick.add(new Option('跟随全局 · '+(global?global[1]+' · '+global[4]:'未设置'),''));
      for(const [id,title,,,model] of connections)pick.add(new Option(title+' · '+model,id));
      if(old?.profileId&&!connections.some(x=>x[0]===old.profileId))
        pick.add(new Option('原连接已失效，请重新选择',old.profileId));
      pick.value=old?.profileId||'';
      sub(p,connections.length?'指定连接后，切换全局模型不会影响这个角色。':'请先在聊天页的 API 中保存连接。');
    }
    sub(p,'角色设定会出现在发送预览中。各角色分别保存历史、草稿和记忆。');
    btn(p,old?'保存角色':'创建并切换',()=>{
      const n=name.value.trim();
      if(!n||book.roles.some(r=>r.id!==old?.id&&r.name.toLowerCase()===n.toLowerCase()))return notify('请输入不重复的角色名称');
      return activate((r,w,next)=>{
        if(old)Object.assign(r,{name:n,persona:persona.value.trim(),life:life.checked});
        else{next.active=uuid();next.roles.push(role(next.active,n,persona.value.trim(),life.checked));}
        if(pick)next.roles.find(x=>x.id===next.active).profileId=pick.value;
      });
    },'primary');
  }
  // Ported from Kelivo side_drawer.dart _dateLabel and _groupByDate. See THIRD_PARTY.md.
  function dateLabel(at){
    const d=new Date(at),key=iso(d),now=today();
    if(key===now)return '今天';
    if(key===shift(now,-1))return '昨天';
    return (key.slice(0,4)===now.slice(0,4)?'':d.getFullYear()+' 年 ')+(d.getMonth()+1)+' 月 '+d.getDate()+' 日';
  }
  function highlight(parent,text,find){
    const result=el('span',parent,'thread-snippet');
    const match=find&&find.exec(text);
    if(!match){result.textContent=text.slice(0,72);return;}
    const offset=Math.max(0,match.index-18);
    result.append((offset?'…':'')+text.slice(offset,match.index));
    el('mark',result,'',match[0]);
    result.append(text.slice(match.index+match[0].length,match.index+match[0].length+46));
  }
  function history(){
    idle();
    const p=dialog('历史会话'),buttons=div(p,'line');
    btn(buttons,'新会话',()=>activate(r=>r.current=uuid()),'primary flex','add');
    btn(buttons,'临时聊天',enterTemp,'soft');
    const query=field(p,'搜索会话和消息','',100,'search','标题、草稿、提问或回复');
    const fav=check(p,'只看收藏消息'),list=div(p,'thread-list');
    let seq=0,delay;
    async function search(){
      const run=++seq,word=query.value.trim(),find=word?new RegExp(escapeStringRegexp(word),'iu'):null;
      list.replaceChildren();let last='',count=0,reads=0;
      const sessions=current().sessions.slice().sort((a,b)=>Number(!!b.pin)-Number(!!a.pin)||b.at-a.at);
      for(const t of sessions){
        let snippet='',focus='';
        if(!fav.checked&&t.draft)snippet=read(key(current(),t.id))?.draft||'';
        const titleHit=!fav.checked&&find?.test(t.title);
        if(fav.checked||!snippet||(find&&!find.test(snippet))){
          snippet='';
          for(let i=t.ids.length-1;i>=0;i--){
            if(++reads%8===0){
              await new Promise(resolve=>setTimeout(resolve,0));
              if(run!==seq||!list.isConnected)return;
            }
            const item=message(t,t.ids[i]);
            if(fav.checked&&!item.star)continue;
            const hit=[item.question,item.reply].find(s=>!find||find.test(s));
            if(hit){snippet=hit;if(find||fav.checked)focus=item.id;break;}
          }
          if(!snippet&&!titleHit)continue;
        }
        const group=t.pin?'置顶会话':dateLabel(t.at);
        if(group!==last)el('h3',list,'',last=group);
        const card=div(list,'memory-item'),open=btn(card,'',()=>activate(r=>r.current=t.id,focus),'thread-open');
        el('strong',open,'',(t.draft?'草稿 · ':'')+(t.branch?'分支 · ':'')+t.title);
        if(snippet||titleHit)highlight(open,titleHit?t.title:snippet,find);
        const actions=div(card,'line');
        if(t.id===current().current)sub(actions,'当前');
        div(actions,'flex');
        btn(actions,t.pin?'取消置顶':'置顶',()=>{change(r=>r.sessions.find(x=>x.id===t.id).pin=!t.pin);return history();},'chip soft');
        btn(actions,'改名',()=>{
          const form=dialog('会话改名'),name=field(form,'会话标题',t.title,64);
          btn(form,'保存标题',()=>{
            if(!name.value.trim())return notify('请填写会话标题');
            change(r=>Object.assign(r.sessions.find(x=>x.id===t.id),{title:name.value.trim(),renamed:true}));
            return history();
          },'primary');
        },'chip');
        const erase=async()=>{
          await activate((r,w)=>{
            for(const id of t.ids)w[key(r,t.id,id)]=null;
            w[key(r,t.id)]=null;r.sessions=r.sessions.filter(x=>x.id!==t.id);
            if(r.current===t.id)r.current=r.sessions.slice().sort((a,b)=>b.at-a.at)[0]?.id||uuid();
          });
          return history();
        };
        btn(actions,'删除',()=>center?center.remove(t,null,erase,history):
          confirmAction('删除会话','会同时删除这段聊天和草稿。独立分支、记忆与已保存的生活记录会保留。',erase,'确认删除'),'chip danger');
        count++;
      }
      if(!count)sub(list,word||fav.checked?'没有匹配的会话':'还没有会话，发消息或写下草稿后会保存在这里。');
    }
    query.oninput=()=>{seq++;clearTimeout(delay);delay=setTimeout(()=>search().catch(fail),160);};
    fav.onchange=()=>search().catch(fail);return search();
  }
  function manage(item){
    idle();
    const t=thread();
    if(!t?.ids.includes(item.id))return notify('原消息已移除');
    item=message(t,item.id);
    const p=dialog('管理消息');
    const stamp=new Date(item.at);
    sub(p,dateLabel(item.at)+' '+pad(stamp.getHours())+':'+pad(stamp.getMinutes())+' · '+item.question.slice(0,128));
    if(item.kind==='talk'){
      function replay(again){
        const edit=async()=>{
          mem.clear();await setText(item.question,'talk','',item.sources,true,!!item.privateContext);
          if(again)return previewSend();
        };
        if(draft.trim())return confirmAction('替换当前草稿？','原问答会保留。旧问题将放入输入框，未发送的草稿会被替换。',edit,'替换');
        return edit();
      }
      const actions=div(p,'sheet-tools');
      btn(actions,'编辑后重发',()=>replay(false),'','pen');
      btn(actions,'再答一次',()=>replay(true),'','ai');
      if(care)btn(actions,'稍后关心我',()=>care.schedule(item),'','history');
      if(center&&!item.privateContext&&!item.sources?.length)
        btn(actions,'记住这段',()=>center.remember(item,()=>manage(item)),'','memory');
      if(port.chatText&&!item.privateContext&&!item.sources?.length){
        btn(actions,'复制提问',()=>output('question',item),'','task');
        btn(actions,'复制回复',()=>output('reply',item),'','task');
        btn(actions,'导出这轮问答',()=>output('single',item),'','arrow');
      }
    }
    if(center&&item.memoryRefs?.length)btn(p,'这次用了哪些记忆',()=>center.usage(item,()=>manage(item)),'soft','memory');
    btn(p,item.star?'取消收藏':'收藏消息',()=>{
      const latest=message(thread(),item.id);
      change((r,w)=>w[key(r,t.id,item.id)]={...latest,star:!latest.star});
      focusId=item.id;return render();
    },'soft');
    btn(p,'引用回复',()=>{
      const text='> '+item.reply.replace(/\n/g,'\n> ')+'\n'+draft;
      if(text.length>16000)return notify('引用后超过 16000 字，请先缩短草稿。');
      draftSources=[...new Set([...draftSources,...(item.sources||[])])];
      draftReplay=true;draftSensitive||=!!item.privateContext;
      draft=text;mode='talk';target='';schedule();return render();
    });
    if(current().life&&item.reply.length<=8192){
      const diary=item.kind==='review';
      btn(p,diary?'另存为日记':'另存为备忘',()=>write(diary?1:2,diary?current().name+'复盘':item.question.slice(0,65),item.reply,today(),item.sources||[]));
    }
    if(item.kind==='talk')btn(p,'问答摘要与引用',()=>context.edit(item,()=>manage(message(thread(),item.id))),'soft','review');
    if(item.kind==='talk')btn(p,'从这里另开分支',()=>confirmAction('另开分支','复制截至这条消息的聊天问答和当前草稿，跳过生活助手操作。之后两边独立编辑。',()=>{
      // As in NextChat forkSession, allocate new message IDs for the independent copy.
      return activate((r,w)=>{
        const old=r.current;r.current=uuid();
        const branch=ensure(r);branch.title=t.title;branch.branch=true;
        if(t.context)branch.context={...t.context};
        for(const id of t.ids){
          const turn=message(t,id);
          if(turn.kind==='talk'){
            const copy={...turn,id:uuid(),star:false};
            branch.ids.push(copy.id);w[key(r,r.current,copy.id)]=copy;
          }
          if(id===item.id)break;
        }
        if(t.draft){branch.draft=true;w[key(r)]=read(key(r,old));}
      });
    },'创建分支'),'soft');
    const erase=()=>activate((r,w)=>{
        const topic=thread(r),first=topic.ids[0]===item.id;
        topic.context={...topic.context,version:uuid()};
        topic.ids=topic.ids.filter(id=>id!==item.id);w[key(r,topic.id,item.id)]=null;
        if(!topic.ids.length&&!topic.draft)r.sessions=r.sessions.filter(x=>x.id!==topic.id);
        else if(first&&!topic.renamed)topic.title=topic.ids.length?message(t,topic.ids[0]).question.slice(0,48):'新会话';
      });
    btn(p,'删除本轮',()=>center?center.remove(t,item.id,erase,()=>manage(item)):
      confirmAction('删除本轮','会移除这次提问和回复，保留草稿、独立分支与已保存的生活记录。',erase,'确认删除'),'danger');
  }
  function entries(){
    const t=thread(),rows=temp||t?.ids||[],end=rows.length-offset;
    const items=rows.slice(Math.max(0,end-pageSize),end);
    return temp?items:items.map(id=>message(t,id));
  }
  let writingLife=false;
  async function commitLife(item,rows,undo){
    idle();
    const r=current(),t=thread();
    if(!mobileLife||temp||!r.life||!t?.ids.includes(item.id))throw Error('请重新打开原角色的会话。');
    if(writingLife)throw Error('请等待上一次操作完成。');
    const p=panel.firstChild;
    writingLife=true;
    try{
      if(!undo){
        // Never replace the encrypted undo snapshot if a previous call timed out.
        await checkSources(item.sources||[]);
        const existing=await rpc('lifeStates',item.id);
        if(!p?.isConnected)return;
        if(existing.length)return saved('已处理过这份草稿。');
        change((role,w)=>w[key(role,t.id,item.id)]={...item,reviewed:true,lifeRows:rows,reply:lifeAssistant.summary(rows)});
      }
      await rpc(undo?'lifeUndo':'lifeAdd',r.id,t.id,item.id);
      if(p?.isConnected||shade.hidden&&page==='ai'&&current().id===r.id&&thread()?.id===t.id&&!temp){
        focusId=item.id;
        await saved((undo?'已撤销 ':'已添加到生活空间 · ')+rows.length+' 项');
      }
    }finally{writingLife=false;}
  }
  function draw(root,items,states){
    const total=temp?temp.length:thread()?.ids.length||0;
    if(total>offset+items.length)btn(root,'更早的消息',()=>{
      offset+=pageSize;return render();
    },'chip soft').disabled=pendingAI;
    let previousDay='',previousAt=0;
    for(const item of items){
      const stamp=new Date(item.at),label=dateLabel(item.at);
      const time=pad(stamp.getHours())+':'+pad(stamp.getMinutes());
      if(previousDay!==label||stamp.getTime()-previousAt>=30*60000){
        sub(root,(previousDay!==label?label+'  ':'')+time).className='chat-date sub';
      }
      previousDay=label;previousAt=stamp.getTime();
      const question=el('p',root,'question prose',item.question);
      question.dataset.turn=item.id;
      const result=div(root,'reply stack'),bar=div(result,'row');
      el('h2',bar,'',(item.star?'★ ':'')+(item.kind==='talk'?current().name:modes[item.kind][0]));
      sub(bar,(item.kind==='talk'&&item.caption?item.caption+'  ·  ':'')+time);
      if(item.kind==='talk'){
        result.classList.add('chat-reply');
        if(item.star)result.classList.add('starred');
      }
      if(!temp)btn(bar,'',()=>manage(item),'chip','more','管理消息').disabled=pendingAI;
      if(item.kind==='life'){
        result.classList.add('life-card');
        if(!temp&&current().life)lifeAssistant.draw(result,item,states.get(item.id),commitLife);
        else sub(result,'当前角色未开启生活助手。');
        continue;
      }
      el('p',result,'prose',item.reply);
      if(!temp&&current().life&&item.kind==='plan'&&!item.saved){
        const plan=parsePlan(item.reply);
        if(plan)btn(result,'核对并选择待办',()=>planForm(plan,item.parent,item.id,item.sources||[]),'primary').disabled=pendingAI;
      }
    }
    if(offset)btn(root,'较新的消息',()=>{
      offset-=pageSize;focusId='start';return render();
    },'chip soft').disabled=pendingAI;
    const dest=focusId;focusId='';
    requestAnimationFrame(()=>{
      const match=dest&&Array.from(root.children).find(n=>n.dataset.turn===dest);
      if(dest==='start')root.scrollTop=0;
      else if(match){match.classList.add('located');root.scrollTop+=match.getBoundingClientRect().top-root.getBoundingClientRect().top-6;}
      else root.scrollTop=root.scrollHeight;
    });
  }
  function markSaved(id){
    if(!id)return;
    const t=thread(),item=message(t,id);
    change((r,w)=>w[key(r,t.id,id)]={...item,saved:true});
  }
  function header(model){
    const h=$('h1');h.replaceChildren();
    const b=btn(h,'',roles,'role-link','','角色');b.disabled=!!temp||pendingAI;
    if(current().id===original)b.append($('.brand img').cloneNode());
    else el('span',b,'role-avatar',Array.from(current().name).slice(0,2).join(''));
    const title=el('span',b,'identity');
    el('strong',title,'',temp?'临时聊天':current().name+' ⌄');
    el('span',title,'status-line',temp?'退出后清除':model);
    if(temp){btn(tools,'结束临时',()=>confirmAction('结束临时聊天','本次问答和输入会被清除。',leaveTemp,'结束并返回'),'soft').disabled=pendingAI;}
    else{
      btn(tools,'',history,'','history','历史').disabled=pendingAI;
    }
    btn(tools,'',config,'','settings','API').disabled=pendingAI;
  }
  document.addEventListener('visibilitychange',()=>{if(document.hidden)try{flush();}catch(e){fail(e);}});
  window.addEventListener('pagehide',()=>{try{flush();}catch(e){fail(e);}});
  return {init,openFound,fromReview,exitChat,preferences,context,care,center,assertCurrent,exportSheet,flush,schedule,current,saveReply,recent,memory,entries,draw,header,markSaved,resolveProfile,editCurrent:()=>editRole(current()),
    get temporary(){return !!temp;},get localMemory(){return current().id!==original;}};
}
