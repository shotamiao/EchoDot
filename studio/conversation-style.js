// Android companion preferences and the local, screen-only quiet clock.
// Intent routing is adapted from fluent/chat.py and fluent/chat_quiet.py.
const conversationStyle=(()=>{
  const styles={
    normal:['日常聊天','像平常聊天一样回应，先接住对方的话。对方刚提到好消息时让对方自己揭晓，不要抢着猜。'],
    listen:['只听我说','先听对方说，回应具体的感受。不列步骤，不主动给建议，不把倾诉变成任务。'],
    advice:['一起想办法','先弄清对方卡在哪里，给一两个能做的小建议，不替对方决定。'],
    study:['陪我学习','围绕正在学的内容简短答疑。先给线索，让对方试试，别布置无关任务。']
  };
  const details=[
    ['nickname','我的称呼',24,'希望对方怎么叫我'],
    ['birthday','生日',10,'月-日 或 年-月-日'],
    ['interests','兴趣',160,'喜欢的事物或话题'],
    ['routine','作息',160,'平时的作息时间'],
    ['habits','生活习惯',160,'平时的习惯'],
    ['communication','交流偏好',240,'比如，难过时先听我说']
  ];
  const reply=[
    ['length','回复长短',['自然','简短','详细']],
    ['tone','语气',['自然','温柔','轻松','直接']],
    ['emoji','表情频率',['自然','不用表情','偶尔使用','经常使用']]
  ];
  let selected='',quiet=null,timer=0;
  const prefs=()=>companion.temporary?{}:companion.current().settings||{};
  const active=()=>selected||(Object.prototype.hasOwnProperty.call(styles,prefs().usual)?prefs().usual:'normal');
  function syncQuiet(){
    window.Journal?.quietUntil?.(String(!quiet?0:quiet.duration?quiet.at+quiet.duration*60000:9999999999999));
  }
  function reset(){
    selected='';quiet=null;clearTimeout(timer);timer=0;syncQuiet();
  }
  function prompt(text){
    const cfg=prefs(),plain=text.split('\n').filter(l=>!l.trimStart().startsWith('>')).join('\n');
    let intent=active();
    if(/只(?:是)?想(?:吐槽|倾诉|说说|聊聊)|只听我说|听我说就好|(?:别|不用|不要)给我?(?:点|些)?建议/.test(plain))intent='listen';
    else if(/(?:^|[，。！？,!?；;\n])\s*(?:现在|这次|那|你)?\s*(?:可以|能不能|能|请你?)?(?:帮我想想办法|给我(?:点|一些|些|个)?建议|我(?:该|应该)怎么办|一起想想办法)(?:吗|呢|吧|呀|啊)?(?:$|[，。！？,!?；;\n])/.test(plain))intent='advice';
    const style=reply.filter(([k,,list])=>list.includes(cfg[k])&&cfg[k]!==list[0]).map(([k,label])=>label+' '+cfg[k]);
    const now=new Date(),lines=['当地时间 '+iso(now)+' '+pad(now.getHours())+':'+pad(now.getMinutes())+' 星期'+'日一二三四五六'[now.getDay()],
      '本轮按「'+styles[intent][0]+'」回应。'+styles[intent][1],style.join('，'),
      cfg.relationship&&'相处方式 '+cfg.relationship,cfg.limits&&'交流边界 '+cfg.limits,
      '不声称已经保存记录、设置提醒或在后台完成操作。'];
    const personal=details.filter(([key])=>cfg.allow?.includes(key)&&cfg.about?.[key]).map(([key,name])=>name+' '+cfg.about[key]);
    return {intent,prompt:lines.filter(Boolean).join('\n'),personal:personal.join('\n'),label:styles[intent][0]};
  }
  function selectRow(p,label,options,value){
    const wrap=el('label',p,'talk-option',label),control=el('select',wrap);
    for(const [key,title] of options)control.add(new Option(title,key));
    control.value=options.some(([key])=>key===value)?value:options[0][0];
    return control;
  }
  function apply(settings){
    companion.preferences(settings);selected='';
    return render().then(()=>notify('已为当前角色保存'));
  }
  function preferences(){
    if(companion.temporary)return;
    companion.flush();
    const cfg=prefs(),p=dialog(companion.current().name+' 的陪伴偏好');
    sub(p,'这些设置只影响当前角色。临时聊天不读取你的资料和长期偏好。');
    const group=div(p,'preference-rows');
    const usual=selectRow(group,'平时怎么聊',Object.entries(styles).map(([k,v])=>[k,v[0]]),cfg.usual);
    const options=reply.map(([key,title,values])=>[key,selectRow(group,title,values.map(v=>[v,v]),cfg[key])]);
    const pace=selectRow(group,'回复间隔',[['0','立即显示'],['3','至少 3 秒'],['8','至少 8 秒'],['15','至少 15 秒']],cfg.pace);
    const relation=field(p,'相处方式',cfg.relationship||'',180,'area','比如，像刚认识的朋友，慢慢熟悉');
    const limits=field(p,'交流边界',cfg.limits||'',240,'area','比如，不用亲昵称呼，不追问私事');
    sub(p,'相处方式和交流边界会显示在对话发送预览中。');
    btn(p,'保存偏好',()=>{
      const settings={...cfg,usual:usual.value,pace:pace.value,relationship:relation.value.trim(),limits:limits.value.trim()};
      for(const [key,option] of options)settings[key]=option.value;
      return apply(settings);
    },'primary');
    btn(p,'取消',hide,'soft');
  }
  function profile(){
    if(companion.temporary)return;
    companion.flush();
    const cfg=prefs(),p=dialog('我的资料');
    sub(p,'只为「'+companion.current().name+'」填写。勾选的字段可以在发送预览里选择附带，其他角色看不到。');
    const fields=details.map(([k,label,n,hint])=>{
      const group=div(p,'memory-item');
      const input=field(group,label,cfg.about?.[k]||'',n,n>100?'area':'text',hint);
      const grant=check(group,'允许引用'+label,!!cfg.allow?.includes(k));
      return [k,input,grant];
    });
    btn(p,'保存资料与授权',()=>{
      const about={},allow=[];
      for(const [k,input,grant] of fields){
        const value=input.value.trim();if(!value)continue;
        if(k==='birthday'){
          const isoDay=/^\d\d-\d\d$/.test(value)?'2000-'+value:value;
          if(!/^\d{4}-\d\d-\d\d$/.test(isoDay)||iso(date(isoDay))!==isoDay){
            input.focus();return notify('请填有效的生日，如 02-29 或 2000-02-29');
          }
        }
        about[k]=value;if(grant.checked)allow.push(k);
      }
      return apply({...cfg,about,allow});
    },'primary');
    if(Object.keys(cfg.about||{}).length)btn(p,'清空本角色的资料',()=>confirmAction('清空资料？',
      '清空此角色的资料字段和授权。不会删除原聊天或撤回已发出的文字。',()=>apply({...cfg,about:{},allow:[]}),'确认清空'),'danger');
    btn(p,'取消',hide,'soft');
  }
  function command(raw){
    if(draftSources.length||mem.size||mode!=='talk')return '';
    const name=companion.current().name;
    let text=raw.trim().replace(/[。！？!?~～]+$/,'').trim();
    if(text.startsWith(name)&&/^[，,、\s]+/.test(text.slice(name.length)))
      text=text.slice(name.length).replace(/^[，,、\s]+/,'');
    if(/^(?:请你?|能不能|可以)?(?:开启|进入|开始|切换到)?(?:安静陪伴(?:模式)?|(?:安静|静静)地?陪[着伴]?我|陪我安静)(?:一会儿?|一下)?(?:吧|吗|好吗)?$/.test(text))return 'quiet';
    if(/^(?:请?(?:退出|结束|关闭|停止)安静陪伴(?:模式)?吧?|可以继续聊天了|我们继续聊天吧|继续聊天吧)$/.test(text))return 'resume';
    if(/^(?:开启|进入|切换到)(?:倾听模式|只听我说)$/.test(text))return 'listen';
    if(/^(?:开启|进入|切换到)(?:建议模式|一起想办法)$/.test(text))return 'advice';
    if(/^(?:开启|进入|切换到)(?:学习模式|陪我学习)$/.test(text))return 'study';
    if(/^(?:恢复|切换到)(?:日常聊天|普通聊天)$/.test(text))return 'normal';
    return '';
  }
  function choose(value,duration=0,clear=false){
    if(pendingAI)return;
    if(clear){draft='';target='';companion.schedule();companion.flush();}
    clearTimeout(timer);timer=0;
    if(value==='quiet')quiet={at:Date.now(),duration};
    else{
      quiet=null;
      if(value!=='resume')selected=value;
    }
    syncQuiet();mode='talk';target='';companion.schedule();
    return render();
  }
  function sheet(){
    if(pendingAI)return;
    const p=dialog('陪伴方式'),rows=div(p,'preference-rows');
    sub(p,'切换只在当前聊天期间生效。想长期使用，可以保存为角色偏好。');
    for(const [key,[name]] of Object.entries(styles)){
      const on=!quiet&&active()===key&&mode==='talk';
      const button=btn(rows,name,()=>choose(key),'talk-choice',on?'yes':'',name);
      button.setAttribute('aria-pressed',String(on));
    }
    if(quiet)btn(p,'结束安静陪伴',()=>choose('resume'),'primary');
    else{
      const limit=selectRow(p,'安静陪伴时长', [['0','不限时'],['15','15 分钟'],['25','25 分钟'],['45','45 分钟'],['60','60 分钟']],'0');
      btn(p,'开始安静陪伴',()=>choose('quiet',Number(limit.value)),'soft');
      sub(p,'只在本机计时，不会自动发消息或消耗模型额度。');
    }
    if(!companion.temporary){
      btn(p,'回复与相处偏好',preferences,'sheet-action','settings');
      btn(p,'我的资料与授权',profile,'sheet-action','pen');
    }
  }
  function clockText(){
    const elapsed=Math.max(0,Math.floor((Date.now()-quiet.at)/1000));
    const time=quiet.duration?Math.max(0,quiet.duration*60-elapsed):elapsed;
    return (quiet.duration?'剩余 ':'已陪伴 ')+pad(Math.floor(time/60))+':'+pad(time%60);
  }
  function show(dock){
    clearTimeout(timer);
    if(!quiet&&(!companion||mode!=='talk'||active()==='normal'))return;
    const line=div(dock,'talk-inset');
    if(!quiet){
      btn(line,styles[active()][0],sheet,'','ai').disabled=pendingAI;
      btn(line,'日常聊天',()=>choose('normal'),'').disabled=pendingAI;
      return;
    }
    const label=el('span',line,'quiet-clock');
    const button=btn(line,'结束',()=>choose('resume'));button.disabled=pendingAI;
    const tick=()=>{
      if(!line.isConnected||!quiet)return;
      if(quiet.duration&&Date.now()-quiet.at>=quiet.duration*60000){
        quiet=null;syncQuiet();window.refreshCare?.();label.textContent='本次陪伴已结束';
        const input=dock.querySelector('textarea');
        if(input)input.placeholder=mode==='talk'?'和'+companion.current().name+'说说话…':modes[mode][1];
        button.textContent='知道了';return;
      }
      label.textContent='安静陪伴 · '+clockText();
      if(!document.hidden)timer=setTimeout(tick,1000);
    };
    tick();conversationStyle.tick=tick;
  }
  document.addEventListener('visibilitychange',()=>{
    clearTimeout(timer);
    if(!document.hidden&&quiet)conversationStyle.tick?.();
  });
  return {sheet,profile,preferences,command,prompt,choose,show,reset,selectRow,
    get pace(){const n=Number(prefs().pace);return [3,8,15].includes(n)?n*1000:0;},
    get quiet(){return !!quiet;},get label(){return quiet?'安静陪伴':styles[active()][0];}};
})();
