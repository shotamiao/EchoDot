const demo=false;
const encoder=new TextEncoder(),decoder=new TextDecoder('utf-8',{fatal:true});
const hex=s=>Array.from(encoder.encode(s),b=>b.toString(16).padStart(2,'0')).join('');
function decode(s){
  const bytes=new Uint8Array(s.length/2);
  for(let i=0;i<bytes.length;i++)bytes[i]=parseInt(s.slice(i*2,i*2+2),16);
  return decoder.decode(bytes);
}
let serial=0;
const pending=new Map();
function answer(raw){
  const [id,status,...lines]=raw.split('\n'),job=pending.get(id);
  if(!job)return;
  clearTimeout(job.timer);pending.delete(id);
  if(/^http\d{3}$/.test(status)){
    const code=status.slice(4);
    const why={401:'请检查 API 密钥',403:'请检查账户权限或可用区域',404:'请检查接口地址或模型 ID',429:'请求过于频繁或额度不足'};
    return job.reject(Error('HTTP '+code+' · '+(why[code]||'服务未接受此请求')));
  }
  if(status==='limit')return job.reject(Error('当前角色已达到本机用量上限。请到「模型用量」核对。'));
  if(status==='rate')return job.reject(Error('已启用费用预算，请先在「模型用量」填写当前模型单价。'));
  if(status==='stale')return job.reject(Error('连接、角色或预算已变化，请刷新后重新预览。'));
  if(status==='locked')return job.reject(Error('模块仍已锁定。'));
  if(status==='changed')return job.reject(Error('记录已有变化或已撤销，本次没有改动。'));
  if(status==='listing')return job.reject(Error('此接口无法推导模型列表地址。'));
  if(status!=='ok')return job.reject(Error(status==='network'?'服务请求失败，请核对地址、模型、密钥和网络。':'操作失败，原记录未改动。'));
  try{job.resolve(lines.map(line=>line.split('|').map(decode)));}
  catch{job.reject(Error('返回内容无法读取。'));}
}
const edge=window.chrome?.webview;
if(edge)edge.addEventListener('message',e=>answer(e.data));
function cancelChatRequest(){
  for(const [id,job] of pending){
    if(!['ask','askProfile'].includes(job.op))continue;
    clearTimeout(job.timer);pending.delete(id);window.Journal?.cancelRequest?.(id);
    // The caller checks its invalidated request token before reading the answer.
    job.resolve([['']]);
  }
}
function rpc(op,...args){
  return new Promise((resolve,reject)=>{
    if(args.some(s=>String(s).includes('\0')))return reject(Error('文本包含无效字符。'));
    const id=String(++serial),raw=[id,op,...args.map(s=>hex(String(s)))].join('|');
    if(raw.length>500000)return reject(Error('选中的文字太长，请减少内容。'));
    const timer=setTimeout(()=>{pending.delete(id);window.Journal?.cancelRequest?.(id);reject(Error('等待超时，请检查连接。'));},['ask','askProfile','stream','probe','discover'].includes(op)?95000:op==='unlock'?120000:16000);
    pending.set(id,{op,resolve,reject,timer});
    if(edge)edge.postMessage(raw);else window.Journal.post(raw);
  });
}
