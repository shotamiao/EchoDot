// The draft byte estimate and separation of reported / estimated usage follow
// Kelivo's token_estimator.dart and usage_meter.dart. See THIRD_PARTY.md.
const modelUsage=mobileProfiles&&window.Journal.supportsModelTools?.()===true?(()=>{
  const number=n=>Number(n).toLocaleString('zh-CN');
  const value=n=>(Number(n)/1000000).toFixed(6).replace(/\.?0+$/,'');
  const money=n=>'¥'+value(n);
  const fieldValue=(n,price=false)=>Number(n)===0?'':price?value(n):String(n);
  const title=profile=>profile?profile[1]+' · '+profile[4]:'还没有可用连接';
  async function read(profile,scope='preview'){
    const role=companion.current().id;
    const [limit,rate,day,month,...details]=await rpc('modelStats',role,profile?.[0]||'',profile?.[7]||'',scope);
    if(companion.current().id!==role||page!=='ai')throw Error('角色已切换，请重新核对。');
    return {role,profile,limit,rate,day,month,details,scope};
  }
  function blocked(data){
    const {limit,day,month,rate}=data;
    if(+limit[0]&&+day[0]>=+limit[0]||+limit[2]&&+day[5]>=+limit[2])return '已达到当天的本机上限';
    if(+limit[1]&&+month[0]>=+limit[1]||+limit[3]&&+month[5]>=+limit[3])return '已达到当月的本机上限';
    if((+limit[2]||+limit[3])&&!rate[0])return '费用预算已开启，需要先填写单价';
    return '';
  }
  function preview(p,data){
    const note=sub(p,'');
    const extra=companion.temporary?'临时聊天也计入本机用量，不保存正文。':'';
    if(extra)sub(p,extra);
    const show=text=>{
      const tokens=Math.ceil(new TextEncoder().encode(text).length/4);
      let caption='本次输入约 '+number(tokens)+' Token';
      if(data.rate[0])caption+=' · 输入约 '+money(Math.round(tokens*Number(data.rate[0])));
      const {day,limit}=data;
      if(+limit[0])caption+=' · 今日已用 '+day[0]+'/'+limit[0]+' 次';
      note.textContent=caption;
    };
    const why=blocked(data);
    if(why){
      el('strong',p,'meter-warning',why);
      if(!companion.temporary)btn(p,'查看模型用量',()=>open(),'soft');
      else sub(p,'结束临时聊天后可查看本机用量。');
    }
    return {show,blocked:!!why,args:[data.role,data.limit[4],data.rate[2]]};
  }
  function row(box,label,text){
    const line=div(box,'meter-row');
    el('span',line,'',label);el('strong',line,'',text);
  }
  function cap(box,label,used,total,cash){
    if(!Number(total))return;
    const fmt=cash?money:number;
    row(box,label,fmt(used)+' / '+fmt(total)+(cash?'':' 次'));
    const bar=el('progress',box,'meter-progress');
    bar.max=Number(total);bar.value=Math.min(Number(total),Number(used));bar.setAttribute('aria-label',label);
  }
  async function open(scope='day'){
    if(companion.temporary||pendingAI)return;
    companion.flush();companion.assertCurrent();
    const p=dialog('模型用量');
    sub(p,'正在读取本机统计…');
    try{
      const profiles=await rpc('profiles');
      if(!p.isConnected)return;
      const profile=companion.resolveProfile(profiles);
      const data=await read(profile,scope);
      if(!p.isConnected)return;
      const daily=scope==='day',stats=daily?data.day:data.month,lim=data.limit;
      const [times,input,output,reported,priced,fee]=stats;
      p.replaceChildren();
      el('strong',p,'',companion.current().name+' · 本机统计');
      const tabs=div(p,'meter-tabs');
      for(const [key,label] of [['day','今天'],['month','本月']]){
        const b=btn(tabs,label,()=>open(key));
        b.setAttribute('aria-pressed',String(key===scope));
      }
      const group=div(p,'preference-rows');
      row(group,'模型请求',number(times)+' 次');
      row(group,'输入 Token',+reported?number(input):'—');
      row(group,'输出 Token',+reported?number(output):'—');
      row(group,'已估算费用',+priced?money(fee):'—');
      const notes=[];
      if(+times>+reported)notes.push(number(times-reported)+' 次未返回完整用量');
      if(+reported>+priced)notes.push(number(reported-priced)+' 次未设置单价');
      if(notes.length)sub(p,notes.join('，')+'，费用未计入。');
      const stop=blocked(data);
      if(stop)el('strong',p,'meter-warning',stop);
      cap(p,daily?'今日次数':'本月次数',times,lim[daily?0:1],false);
      cap(p,daily?'今日费用':'本月费用',fee,lim[daily?2:3],true);
      btn(p,'设置次数与费用预算',()=>limits(data),'sheet-action','settings');
      sub(p,'当前生效 · '+title(profile));
      if(profile){
        const [a,b]=data.rate;
        btn(p,a?'单价 · 输入 ¥'+a+' / 输出 ¥'+b:'填写当前模型单价',()=>price(data),'soft');
        if(a)sub(p,'人民币，每百万 Token。调整后从下一次请求开始按新单价估算。');
      }else btn(p,'管理连接',config,'soft');
      if(data.details.length){
        el('h3',p,'','按模型汇总');
        const details=div(p,'preference-rows');
        for(const [model,n,tin,tout,known,charged,cost] of data.details){
          const item=div(details,'meter-entry');
          el('strong',item,'',model);
          sub(item,[n+' 次',+known?number(Number(tin)+Number(tout))+' Token':'用量未知',
            +charged?money(cost):'费用未知'].join(' · '));
        }
      }
      sub(p,'按设备当地时间汇总当前角色的请求。停止等待和失败仍计次数，连接测试不在内。查看统计或发起聊天时清理上月以前的汇总，不存提示词或回复。');
      sub(p,'按服务返回量和你填写的单价估算。不同费率、缓存、推理与额外收费可能造成差异，以服务账单为准。');
      btn(p,'清除这个角色的统计',()=>confirmAction('清除用量统计？',
        '本机当前角色的所有用量会移除，今日和本月已用额度也会重置。保留上限、单价和连接，服务商账单不变。',async()=>{
          await rpc('modelWipe',data.role);await open(scope);
        },'确认清除'),'danger');
    }catch(error){
      if(!p.isConnected)throw error;
      p.replaceChildren();sub(p,error.message);btn(p,'重新读取',()=>open(scope),'soft');
    }
  }
  function numeric(p,label,initial,decimal=false,placeholder='不限'){
    const input=field(p,label,initial,decimal?13:6,'text',placeholder);
    input.inputMode=decimal?'decimal':'numeric';input.autocomplete='off';return input;
  }
  function limits(data){
    const p=dialog(companion.current().name+' 的预算'),cfg=data.limit;
    sub(p,'单独限制新请求。留空或填 0 表示不限。');
    const fields=['每日请求次数','每月请求次数','每日估算费用（元）','每月估算费用（元）'].map((label,i)=>
      numeric(p,label,fieldValue(cfg[i],i>1),i>1));
    sub(p,'次数上限在发出前检查。达到已知费用上限后停止下一次请求。单次回复可能超出余额，未返回用量的请求仍可能收费。');
    sub(p,'设置费用预算后，每个生效模型都需要填写单价。');
    btn(p,'保存预算',async()=>{
      const values=fields.map(i=>i.value.trim()||'0');
      if(values.some((s,i)=>!(i>1?/^(0|[1-9]\d{0,5})(\.\d{1,2})?$/:/^(0|[1-9]\d{0,5})$/).test(s)))
        return notify('请填写最多 6 位的非负数，次数用整数，费用最多 2 位小数');
      await rpc('modelLimit',data.role,...values,cfg[4]);
      if(p.isConnected){await open(data.scope);notify('预算已更新');}
    },'primary');
    btn(p,'取消',()=>open(data.scope));
  }
  function price(data){
    const p=dialog('模型单价'),row=data.profile;
    el('strong',p,'',title(row));
    sub(p,'每百万 Token 的人民币价格。所有使用这套配置和模型的角色共用此单价，历史统计保持原值。');
    const input=numeric(p,'输入单价',data.rate[0],true,'元 / 百万 Token');
    const output=numeric(p,'输出单价',data.rate[1],true,'元 / 百万 Token');
    async function save(a,b){
      await rpc('modelPrice',row[0],row[7],row[4],a,b,data.rate[2]);
      if(p.isConnected){await open(data.scope);notify(a?'单价已保存':'已移除单价');}
    }
    btn(p,'保存单价',()=>{
      const a=input.value.trim(),b=output.value.trim();
      if(![a,b].every(x=>/^(0|[1-9]\d{0,5})(\.\d{1,6})?$/.test(x)))return notify('请填写两项单价，最多 6 位整数和 6 位小数');
      return save(a,b);
    },'primary');
    if(data.rate[0])btn(p,'移除单价',()=>save('',''),'danger');
    btn(p,'取消',()=>open(data.scope));
  }
  return {open,read,preview};
})():null;
