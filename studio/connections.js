// Shared by the Windows dashboard and the journal. The native store retains
// the original protocol/URL/model tuple for the active profile.
const modelConnections=(()=>{
 const chat=(name,host,models,hint='')=>({name,url:'https://'+host+'/chat/completions',models,hint,protocol:'chat'});
 const services={
  deepseek:chat('DeepSeek · 深度求索','api.deepseek.com',['deepseek-flash','deepseek-v4-pro']),
  qwen:chat('通义千问 · 阿里云百炼（北京）','dashscope.aliyuncs.com/compatible-mode/v1',['qwen-plus','qwen4-max'],'使用北京地域密钥。其他地域或业务空间专属域名请选择自定义。'),
  kimi:chat('Kimi · 月之暗面（国内）','api.moonshot.cn/v1',['kimi-k3.1-pro','kimi-k3.1-pro-highspeed']),
  glm:chat('智谱 GLM · BigModel','open.bigmodel.cn/api/paas/v4',['glm-5.4']),
  doubao:chat('豆包 · 火山方舟','ark.cn-beijing.volces.com/api/v3',['doubao-seed-2-2-turbo-261215','doubao-seed-2-1-pro-260915'],'也可以填写方舟控制台的推理接入点 ID（ep-…）。'),
  hunyuan:chat('腾讯混元 · TokenHub','tokenhub.tencentmaas.com/v1',['hy3'],'使用境内按量接口。套餐专属地址请选择自定义。'),
  ernie:chat('百度文心 · 千帆','qianfan.baidubce.com/v2',['ernie-4.5-turbo-128k'],'填写千帆控制台已开通的模型或推理服务 ID。'),
  silicon:chat('硅基流动 · SiliconFlow','api.siliconflow.cn/v1',['Qwen/Qwen2.5-72B-Instruct','Pro/zai-org/GLM-5.1'],'请保留模型 ID 中的组织名和斜杠。'),
  openai:chat('OpenAI','api.openai.com/v1',['gpt-4.1-mini']),
  custom:{name:'自定义 · OpenAI 兼容',url:'',protocol:'chat',models:[],hint:'适用于支持 Chat Completions 和 Bearer 密钥的 HTTPS 服务。'}
 };
 function identify(old){
  if(!old)return 'deepseek';
  if(old[0]!=='chat')return old[0];
  return Object.keys(services).find(k=>services[k].url===old[1])||'custom';
 }
 function label(saved){
  return services[identify(saved)]?.name||'';
 }
 function resolve(input,mode){
  const raw=input.trim();
  if(!/^https:\/\/[a-zA-Z0-9.-]+(?::\d{1,5})?(?:\/[a-zA-Z0-9._/:+~-]*)?$/.test(raw)||
      /\/\.{1,2}(?:\/|$)/.test(raw))throw Error('请填写 HTTPS 地址，不含账号、密钥、查询参数或片段。');
  let u;
  try{u=new URL(raw)}catch{throw Error('请检查服务域名和端口。')}
  if(u.port==='0'||u.hostname.split('.').some(s=>!s||s.length>63||s.startsWith('-')||s.endsWith('-')))throw Error('请检查服务域名和端口。');
  if(mode==='base'){
   let path=u.pathname.replace(/\/+$/,'')||'/v1';
   if(!path.endsWith('/chat/completions'))path+='/chat/completions';
   u.pathname=path;
  }
  if(u.pathname==='/'||u.href.length>480)throw Error('完整请求地址需要包含接口路径，且不超过 480 个字符。');
  return u.href;
 }
 function form(old,{journal=false,demo=false,profile=false}={}){
  const all={...services};
  if(journal)for(const k of ['claude','gemini']){
   const [name,url,model]=providers[k];all[k]={name,url,models:[model],protocol:k};
  }
  const initial=old&&all[identify(old)]?identify(old):'deepseek';
  const create=(tag,cls='',text='')=>{
   const node=document.createElement(tag);node.className=cls;node.textContent=text;return node;
  };
  const root=create('div','connection-form');
  function control(title,name,type,max){
   const wrap=create('label'),caption=create('span','',title);
   const f=create(type==='select'?'select':'input');
   f.name=name;f.autocomplete='off';
   if(type!=='select'){f.type=type;f.maxLength=max;f.spellcheck=false}
   wrap.append(caption,f);root.append(wrap);return f;
  }
  const service=control('模型服务','service','select');
  for(const [k,v] of Object.entries(all))service.add(new Option(v.name,k));
  service.value=initial;
  const hint=create('small','connection-hint');root.append(hint);
  const mode=control('地址类型','addressMode','select');
  mode.add(new Option('基础地址 · 自动补全对话路径','base'));
  mode.add(new Option('完整请求地址 · 保留原路径','full'));
  const address=control('HTTPS 地址','endpoint','url',480);
  const model=control('模型 ID · 可直接修改','model','text',120);
  model.placeholder='填写服务商提供的模型 ID';
  const choices=create('div','model-options');
  const destination=create('div','connection-destination'),target=create('code','connection-target');
  destination.append(create('small','','实际请求地址'),target);
  root.append(choices,destination);
  const secret=control('API 密钥','secret','password',512);
  secret.autocomplete='new-password';secret.disabled=demo;
  const same=(k,url,m)=>old&&old[0]===k&&old[1]===url&&(profile||old[2]===m)&&old[3]==='1';
  function endpointValue(){
   const k=service.value;
   if(k==='custom')return resolve(address.value,mode.value);
   return all[k].protocol==='chat'?all[k].url:address.value.trim();
  }
  function refresh(modelOnly=false){
   if(!profile||modelOnly!==true)secret.value='';
   const name=service.value,preset=all[name];
   address.placeholder=mode.value==='base'?'https://example.com/v1':'https://example.com/v1/chat/completions';
   for(const b of choices.children)b.setAttribute('aria-pressed',String(b.textContent===model.value.trim()));
   let url='';
   try{url=endpointValue()}catch{}
   target.textContent=url?url.replace('{model}',model.value.trim()):'填写有效地址后显示';
   secret.placeholder=demo?'离线演示，不可保存':same(preset.protocol,url,model.value.trim())?'密钥已保存，留空保留':'输入此连接的密钥';
  }
  function change(restore=false){
   const name=service.value,preset=all[name],custom=name==='custom';
   const useSaved=restore&&old&&old[0]===preset.protocol;
   hint.textContent=preset.hint||'使用已开通的模型，或直接填写其他模型 ID。';
   mode.parentNode.hidden=!custom;
   address.parentNode.hidden=!custom&&preset.protocol==='chat';
   address.value=useSaved?old[1]:preset.url;
   mode.value=custom&&!useSaved?'base':'full';
   model.value=useSaved?old[2]:(preset.models[0]||'');
   choices.replaceChildren();
   if(preset.models.length>1)for(const id of preset.models){
    const b=create('button','',id);b.type='button';
    b.onclick=()=>{if(model.value!==id){model.value=id;refresh(true);model.dispatchEvent(new Event("input",{bubbles:true}))}};
    choices.append(b);
   }
   refresh();
  }
  service.onchange=()=>change(false);
  address.oninput=mode.onchange=refresh;model.oninput=()=>refresh(true);
  change(true);
  function read(listing=false){
   if(demo)throw Error('演示中不可保存连接。');
   const k=all[service.value].protocol,url=endpointValue(),id=model.value.trim(),key=secret.value.trim();
   if(!listing&&!/^[A-Za-z0-9._/+:~-]{1,120}$/.test(id))throw Error('请填写有效的模型 ID，不能含空格，最多 120 个字符。');
   if(!key&&!same(k,url,id))throw Error(profile?'请为此服务地址输入 API 密钥。':'切换服务、地址或模型后，请输入对应的 API 密钥。');
   if(key&&!/^[\x21-\x7e]{1,512}$/.test(key))throw Error('请检查 API 密钥，不要包含空格或换行。');
   return [k,url,id,key];
  }
  return {root,read,model,secret,service,clear:()=>{secret.value=''}};
 }
 return {form,label};
})();
