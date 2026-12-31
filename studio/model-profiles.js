// WebView2 and Android. Public rows contain no key or encrypted key material.
const modelProfiles=(()=>{
 const current=rows=>rows.find(r=>r[6]==='1');
 const streamFor=(r,fallback)=>r&&r[5]!==''?r[5]==='1':fallback;
 function ids(data){
  const list=Array.isArray(data)?data:data?.data?.models??data?.data??data?.models??data?.result?.items;
  if(!Array.isArray(list))return [];
  // Adapted from Kelivo model_provider.dart L330-366 (AGPL-3.0, see THIRD_PARTY.md).
  const keys=list.filter(x=>x?.supportedGenerationMethods==null||
     Array.isArray(x.supportedGenerationMethods)&&x.supportedGenerationMethods.includes('generateContent'))
   .map(x=>typeof x==='string'?x:x?.id??x?.modelId??x?.name?.replace?.(/^(?:publishers\/google\/)?models\//,''));
  return [...new Set(keys.filter(k=>typeof k==='string'&&/^[a-zA-Z0-9._/+:~-]{1,120}$/.test(k)))].sort();
 }
 function validReply(data){
  const msg=data?.choices?.[0]?.message;
  return !data?.error&&[msg?.content,msg?.reasoning_content,data?.content?.[0]?.text,data?.candidates?.[0]?.content?.parts?.[0]?.text]
   .some(s=>typeof s==='string'&&s.trim());
 }
 async function editor({journal=false,stream=true,mobile=false,done,cancel}){
  const rows=await rpc('profiles'),active=current(rows);
  const visible=rows.filter(r=>journal||r[2]==='chat');
  function make(tag,text='',cls=''){
   const node=document.createElement(tag);node.className=cls;node.textContent=text;return node;
  }
  function select(name,label){
   const s=make('select');s.name=name;s.setAttribute('aria-label',label);return s;
  }
  const root=make('div','','profile-editor');
  function render(row){
   const pick=select('profile','已保存配置');
   pick.add(new Option('新配置',''));
   for(const r of visible)pick.add(new Option((r===active?(mobile?'全局 · ':'当前 · '):'')+r[1]+' · '+r[4],r[0]));
   pick.value=row?.[0]||'';
   pick.onchange=()=>render(visible.find(r=>r[0]===pick.value));
   const toolbar=make('div','','profile-bar'),name=make('input');
   name.name='profileName';name.maxLength=64;name.autocomplete='off';name.value=row?.[1]||'';
   name.placeholder='例如 日常聊天';name.setAttribute('aria-label','配置名称');
   const label=make('label','配置名称');label.append(name);
   const form=modelConnections.form(row?[...row.slice(2,5),'1']:null,{journal,profile:true});
   const streamBox=make('input');streamBox.type='checkbox';streamBox.checked=streamFor(row,stream);
   const streaming=make('label','','profile-stream');streaming.append(streamBox,'流式回复');
   const status=make('div','','profile-status');status.role='status';
   const list=select('available','服务返回的模型');list.hidden=true;
   const search=make('input');search.type='search';search.name='modelSearch';search.hidden=true;
   search.placeholder='搜索模型 ID';search.setAttribute('aria-label',search.placeholder);
   search.autocomplete='off';
   const checks=make('div','','profile-bar'),actions=make('div','','profile-bar profile-actions');
   const live=()=>root.isConnected&&root.contains(status)&&!root.closest('[hidden],dialog:not([open])');
   function report(msg,error=false){
    status.textContent=msg;status.classList.toggle('problem',error);
    if(live()&&msg)status.scrollIntoView({block:'nearest'});
   }
   function button(title,run,cls=''){
    const b=make('button',title,cls);b.type='button';
    b.onclick=async()=>{
     if(root.inert)return;
     root.inert=true;
     try{await run()}catch(e){report(e.message,true)}finally{root.inert=false}
    };
    return b;
   }
   const finish=async msg=>{form.clear();if(live())await done(msg)};
   if(visible.length)toolbar.append(pick);
   if(row){
    toolbar.append(button('新建',()=>render()));
    if(row!==active)toolbar.append(button('切换使用',async()=>{
     await rpc('profileUse',row[0],...(mobile?[row[7]]:[]));await finish((mobile?'全局':'')+'已切换到 '+row[1]);
    },'profile-accent'));
   }
   const clearList=()=>{list.hidden=search.hidden=true;search.value='';search.oninput=null;list.replaceChildren();report('')};
   for(const f of form.root.querySelectorAll('input,select')){
    f.addEventListener(f.tagName==='SELECT'?'change':'input',()=>{
     if(f===form.model){list.value=f.value;report('')}else clearList();
    });
   }
   list.onchange=()=>{
    if(!list.value)return;
    form.model.value=list.value;form.model.dispatchEvent(new Event('input',{bubbles:true}));
   };
   async function query(test){
    const fields=form.read(!test);
    if(journal)endpoint(fields[0],fields[1],test||fields[0]==='gemini'&&!fields[1].includes('{model}')?fields[2]:'list');
    const args=[row?.[0]||'',...fields,...(mobile?[row?.[7]||'']:[])];
    async function fetchData(op){
     const response=await rpc(op,...args);
     try{return JSON.parse(response[0][0])}catch{throw Error('服务未返回有效的 JSON。')}
    }
    clearList();
    let prefix='';
    if(test){
     report('正在测试连接…');const start=performance.now();
     if(!validReply(await fetchData('probe')))throw Error('未收到有效的模型回复，请检查模型 ID 和接口。');
     if(!live())return;
     prefix='连接成功 · '+(mobile?fields[2]+' · ':'')+((performance.now()-start)/1000).toFixed(2)+' 秒。';
    }
    report(prefix+'正在获取模型…');
    try{
     const models=ids(await fetchData('discover'));
     if(!models.length)throw Error('未返回可选模型。');
     search.oninput=()=>{
      const q=search.value.trim().toLowerCase(),matches=models.filter(id=>id.toLowerCase().includes(q));
      list.replaceChildren(new Option(matches.length?'选择模型 · 共 '+matches.length+' 个':'没有匹配的模型',''));
      for(const id of matches)list.add(new Option(id,id));
     };
     search.oninput();search.hidden=!mobile;
     list.hidden=false;
     report(prefix+'已获取 '+models.length+' 个模型，请确认所选模型支持对话。');
    }catch(e){report(prefix+'获取模型失败，'+e.message+' 可手动填写模型 ID。',!test)}
   }
   checks.append(button('测试连接',()=>query(true),'profile-accent'),button('获取模型',()=>query(false),'profile-accent'));
   if(!journal)checks.append(streaming);
   if(row)actions.append(button('删除',()=>{
    const question=make('div','','profile-confirm');
    question.append(make('p','删除「'+row[1]+'」和本机密钥？'+(mobile?
      (active===row?'全局连接将停用。':'')+'指定此配置的角色需重新选择连接。':active===row?'删除后将暂停使用模型，直到你选择其他配置。':'')),
     button('取消',()=>{question.remove();actions.hidden=false}),button('确认删除',async()=>{
      await rpc('profileDelete',row[0],...(mobile?[row[7]]:[]));await finish('已删除配置');
     },'danger'));
    actions.before(question);question.scrollIntoView({block:'nearest'});
    actions.hidden=true;
   },'danger'));
   async function save(use){
    const title=name.value.trim()||form.model.value.trim().slice(0,64);
    const fields=form.read();
    if(journal)endpoint(...fields);
    if(rows.some(r=>r!==row&&r[1].toLowerCase()===title.toLowerCase()))throw Error('配置名称已存在，请换一个名称。');
    await rpc('profileSave',row?.[0]||'',title,...fields,streamBox.checked?'1':'0',...(mobile?[use?'1':'0',row?.[7]||'']:[]));
    await finish((!use?'已保存 ':mobile?'全局使用 ':'正在使用 ')+title);
   }
   actions.append(button('取消',()=>{form.clear();cancel()}));
   if(mobile&&(!row||row!==active))actions.append(button('仅保存',()=>save(false),'profile-accent'));
   actions.append(button(mobile?'保存为全局':'保存并使用',()=>save(true),journal?'primary':'action'));
   const pair=make('div','','profile-pair');
   pair.append(label,form.service.parentNode);form.root.prepend(pair);
   const note=make('small',(!journal&&active&&active[2]!=='chat'?'当前连接仅供手帐使用。':'')+
    (mobile?'在「编辑角色」里指定连接。修改配置会影响使用它的角色。':'陪伴与手帐共用配置，')+
    '密钥在本机加密。测试仅发送「Reply OK」，可能计费，成功后自动获取模型。');
   root.replaceChildren(toolbar,form.root,note,checks,search,list,status,actions);
  }
  render(visible.includes(active)?active:undefined);
  return root;
 }
 return {editor,current,streamFor};
})();
