// Live owner-only power data. No app labels, activity log or control path.
export const peerKey=id=>'echodot:v5:peer:'+id;
export const peerEnabled=env=>typeof env.ECHODOT_PEER_TOKEN==='string' &&
  /^[A-Za-z0-9_-]{43}$/.test(env.ECHODOT_PEER_TOKEN) && new Set(env.ECHODOT_PEER_TOKEN).size>=10 &&
  ![env.ECHODOT_STATS_TOKEN,env.KV_REST_API_TOKEN,env.UPSTASH_REDIS_REST_TOKEN].some(v=>v?.trim()===env.ECHODOT_PEER_TOKEN);
const valid=value=>typeof value==='string' && value.length<=32 && value.split(',').length===7 &&
  value.split(',').every((v,i)=>i===1?/^[0-3]$/.test(v):i===6?/^[01]$/.test(v):/^(?:-|100|[1-9]?[0-9])$/.test(v));
export function privateReport(headers,device,online,env){
  const value=headers.get('x-echodot-peer');
  if(value===null)return '';
  if(!online || !valid(value))throw Error('Peer data');
  return peerEnabled(env) && !device.hideDetails?.includes('peer')?value:'';
}
export function peerView(roster,raw,now){
  if(!Array.isArray(raw)||raw.length!==roster.length)throw Error('Peer storage');
  const rows=['ED5'];
  roster.forEach(({name,platform,hideDetails},i)=>{
    if(hideDetails?.includes('peer'))return;
    const value=raw[i],parts=typeof value==='string'?value.split('|'):[];
    const age=now-Number(parts[0]);
    const ttl=platform==='android'?420000:150000;
    if(parts.length!==2 || !Number.isSafeInteger(age) || age<0 || age>=ttl || !valid(parts[1])){
      rows.push([name,platform,'未连接','暂无实时读数','0'].join('\t'));return;
    }
    const [power,state,audio,left,right,box,away]=parts[1].split(',');
    const words=[];
    if(power!=='-')words.push(power+'%');
    if(state!=='0')words.push(['','充电中','已充满','外接电源'][state]);
    [audio,left,right,box].forEach((n,j)=>{if(n!=='-')words.push(['耳机 ','左 ','右 ','盒 '][j]+n+'%');});
    rows.push([name,platform,away==='1'?'暂离':'在线',words.join(' · ')||'无电量读数',
      Math.min(60,Math.ceil((ttl-age)/1000))].join('\t'));
  });
  return rows.join('\n');
}

// Only on authenticated heartbeats. No readings enter the public response or history.
export function batteryReply(roster,raw,now){
  if(!Array.isArray(raw) || raw.length!==roster.length)return 'ED6';
  const rows=['ED6'];
  roster.forEach(({name,id,platform},i)=>{
    const [ts,value,...rest]=typeof raw[i]==='string'?raw[i].split('|'):[];
    const age=now-Number(ts);
    if(rest.length || !valid(value) || !Number.isSafeInteger(age) || age<0 || age>=(platform==='android'?420000:150000))return;
    const [level,charge]=value.split(',');
    if(level!=='-')rows.push([id,level,charge,Buffer.from(name).toString('hex')].join(','));
  });
  return rows.join(';');
}
