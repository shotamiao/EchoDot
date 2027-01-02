// Jetchat's input selector and Kelivo's tools affordance inspired this layout.
// The journal's existing sheet owns Android back, focus and dismissal.
function mobileComposer(stack,conversation,life,temp){
  const dock=div(stack,'chat-dock');
  function select(k){
    if(k!=='talk'&&conversationStyle.quiet)conversationStyle.reset();
    mode=k;
    if(k!=='plan')target='';
    if(k==='life')mem.clear();
    companion.schedule();
    return render();
  }
  function toolsSheet(){
    const p=dialog('聊天工具');
    btn(p,'陪伴方式  ·  '+conversationStyle.label,conversationStyle.sheet,'sheet-action','ai');
    if(life&&!temp){
      const actions=div(p,'sheet-tools');
      for(const [k,ico] of [['life','task'],['sort','pen'],['plan','add'],['review','review']]){
        if(!modes[k])continue;
        const b=btn(actions,modes[k][0],()=>select(k),mode===k?'soft':'',ico);
        b.setAttribute('aria-pressed',String(mode===k));
      }
      if(mode!=='life')btn(actions,'引用记录',pickNote,'','calendar');
    }
    if(!temp&&companion.care)btn(p,'主动关心',companion.care.settings,'sheet-action','history');
    if(!temp)btn(p,'上下文与摘要',()=>companion.context.open(),'sheet-action','review');
    if(!temp&&mode!=='life')btn(p,'选记忆',()=>memories(true),'sheet-action','memory');
    if(!temp)btn(p,companion.center?'记忆中心':'记忆库',()=>memories(false),'sheet-action','pen');
    if(!temp&&modelUsage)btn(p,'模型用量与预算',()=>modelUsage.open(),'sheet-action','review');
    if(!temp&&window.Journal?.chatText)btn(p,'导出当前会话',companion.exportSheet,'sheet-action','arrow');
    if(window.Journal?.enterPrivacy)btn(p,'开启隐私模式',()=>{
      // Even if a draft fails to save, keep it in memory and cover the conversation.
      try{companion.flush();}finally{hide();window.Journal.enterPrivacy();}
    },'sheet-action','shield');
    if(draft||mem.size||target)btn(p,'清空输入',()=>{
      draftSources=[];draftReplay=draftSensitive=false;draft=answerText=target=lastPrompt=answerMode=answerTarget='';
      mem.clear();companion.schedule();keepCompanion();return render();
    },'sheet-action','close');
  }
  if(!temp)companion.care?.attach(dock);
  conversationStyle.show(dock);
  if(mode!=='talk'||mem.size){
    const info=div(dock,'line mode-info');
    if(mode!=='talk')btn(info,modes[mode][0],()=>select('talk'),'soft','close','返回对话').disabled=pendingAI;
    if(mode==='plan')btn(info,'手动拆分',()=>planForm({goal:draft.split('\n')[0],stages:[{name:'第一阶段',tasks:['']}]},target),'chip').disabled=pendingAI;
    if(mem.size)btn(info,'已选 '+mem.size+' 条记忆',()=>memories(true),'chip soft').disabled=pendingAI;
  }
  if(target)sub(dock,'拆分已有目标，保存时只追加新阶段和待办。');
  const box=div(dock,'composer');
  btn(box,'',toolsSheet,'chat-plus','add','聊天工具').disabled=pendingAI;
  const capsule=div(box,'chat-field');
  const input=el('textarea',capsule);
  input.setAttribute('aria-label','给'+companion.current().name+'的内容');
  input.rows=1;input.maxLength=16000;input.readOnly=pendingAI;input.value=draft;
  input.placeholder=conversationStyle.quiet?'安静陪伴中，想聊时再发消息…':mode==='talk'?'和'+companion.current().name+'说说话…':'输入'+modes[mode][0]+'的内容…';
  function fit(){
    if(!shellShown||!conversation.clientHeight)return;
    const nearEnd=conversation.scrollHeight-conversation.scrollTop-conversation.clientHeight<45;
    input.style.height='auto';
    input.style.height=Math.min(input.scrollHeight,Math.max(48,window.innerHeight*0.22))+'px';
    if(nearEnd)conversation.scrollTop=conversation.scrollHeight;
  }
  input.oninput=()=>{if(!pendingAI)requestToken++;draft=input.value;if(!draft&&!target){draftSources=[];draftReplay=draftSensitive=false;}companion.schedule();fit();};
  input.onkeydown=e=>{if(e.ctrlKey&&e.key==='Enter'&&!e.isComposing&&!pendingAI){e.preventDefault();previewSend().catch(fail);}};
  requestAnimationFrame(fit);
  let lastHeight=conversation.clientHeight;
  const resize=()=>{
    if(!shellShown||!conversation.isConnected||!conversation.clientHeight||parked)return;
    const atEnd=conversation.scrollHeight-conversation.scrollTop-lastHeight<48;
    lastHeight=conversation.clientHeight;
    if(atEnd)conversation.scrollTop=conversation.scrollHeight;
  };
  window.addEventListener('resize',resize);
  mobileComposer.detach=()=>window.removeEventListener('resize',resize);
  if(pendingAI)btn(capsule,'',()=>{stopWaiting();return render();},'send','stop','停止等待');
  else btn(capsule,'',previewSend,'primary send','send','预览发送');
}
