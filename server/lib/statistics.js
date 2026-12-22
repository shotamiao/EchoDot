// Private statistics use a separate pair of keys per device. No application,
// telemetry, credentials or even the public timeline enter this reader.
const dayMs=86400000;
const offset=8*3600000;
export const statsKeys=id=>['period','archive'].map(k=>'echodot:v4:'+id+':'+k);
export const statsRead=roster=>['MGET',...roster.flatMap(d=>statsKeys(d.id))];
export const statsEnabled=env=>typeof env.ECHODOT_STATS_TOKEN==='string' &&
  /^[\w-]{43}$/.test(env.ECHODOT_STATS_TOKEN) &&
  new Set(env.ECHODOT_STATS_TOKEN).size>=10 &&
  ![env.KV_REST_API_TOKEN,env.UPSTASH_REDIS_REST_TOKEN,env.ECHODOT_PEER_TOKEN].includes(env.ECHODOT_STATS_TOKEN);

// Share just this pure calculation with the local, synthetic demo.
// BEGIN AGGREGATE
function aggregate(raw, now, roster) {
  if(!Number.isSafeInteger(now) || raw.length!==2*roster.length)throw Error('Invalid statistics');
  const midnight=Math.floor((now+offset)/dayMs)*dayMs-offset;
  const today=new Date(midnight+offset).toISOString().slice(0,10);
  const rows=roster.map(({id,name,platform},i)=>{
    const meta=raw[2*i], archive=raw[2*i+1];
    const ranges=[];
    if(meta===null)return {id,name,platform,first:null,ranges};
    if(typeof meta!=='string' || !/^\d{1,15},\d{1,15},\d{1,15}$/.test(meta))throw Error('Invalid period');
    const [first,start,end]=meta.split(',').map(Number);
    if(!first || !start!==!end || (start && (start<first || start>=end)))throw Error('Invalid span');
    if(archive!==null) {
      if(typeof archive!=='string'||archive.length>140000)throw Error('Invalid archive');
      for(const row of archive.split(';')) {
        if(!row)continue;
        if(!/^\d{1,15},\d{1,15}$/.test(row))throw Error('Bad interval');
        const [a,b]=row.split(',').map(Number);
        if(a>=b)throw Error('Bad interval');
        ranges.push([a,b]);
      }
    }
    if(start)ranges.push([start,end]);
    return {id,name,platform,first,ranges};
  });
  function summarize(ranges,first,count) {
    const from=midnight-(count-1)*dayMs;
    const days=Array.from({length:count},(_,i)=>first==null || first>=from+(i+1)*dayMs ? null:0);
    const merged=[];
    for (const [start,end] of ranges.sort((a,b)=>a[0]-b[0])) {
      const a=Math.max(start,first,from),b=Math.min(end,now);
      if(b<=a)continue;
      const prev=merged.at(-1);
      if(prev && prev[1]>=a)prev[1]=Math.max(prev[1],b);
      else merged.push([a,b]);
    }
    let total=0,longest=0;
    for(const [a,b] of merged) {
      total+=b-a;
      longest=Math.max(longest,b-a);
      for(let pos=a;pos<b;) {
        const index=Math.floor((pos-from)/dayMs);
        const next=Math.min(b,from+(index+1)*dayMs);
        days[index]+=next-pos;
        pos=next;
      }
    }
    return {days,total,longest};
  }
  const periods={};
  const first=rows.reduce((start,r)=>r.first==null?start:Math.min(start??r.first,r.first),null);
  const all=rows.flatMap(r=>r.ranges.map(([a,b])=>[Math.max(a,r.first),b]));
  for (const count of [7,30]) {
    const devices=rows.map(({id,name,platform,ranges,first})=>({
      id,name,platform,...summarize(ranges,first,count)
    }));
    periods[count]={...summarize(all,first,count),devices};
  }
  return {asOf:now,today,periods};
}
// END AGGREGATE
export {aggregate};

// Appended to the same atomic transition as the public heartbeat. The
// archive is only rewritten when a session closes. Never backdate opt-in.
export const recordStats=String.raw`
local retention = tonumber(ARGV[8]) or 0
if retention == 0 then
  redis.call('DEL', KEYS[6], KEYS[7])
else
  local stats = redis.call('GET', KEYS[6])
  local since, begin, untilTime = t, 0, 0
  local floor = t - retention
  if stats then
    local a,b,c = string.match(stats, '^(%d+),(%d+),(%d+)$')
    if not a then return redis.error_reply('Invalid statistics') end
    since, begin, untilTime = tonumber(a), tonumber(b), tonumber(c)
  end
  since = math.max(floor, since)
  if begin > 0 and (lease == 0 or t >= untilTime) then
    local finish = math.min(t, untilTime)
    local log = redis.call('GET', KEYS[7]) or ''
    local segments = {}
    for a,b in string.gmatch(log, '(%d+),(%d+);') do
      if tonumber(b) > floor then
        segments[#segments+1] = math.max(tonumber(a),floor)..','..b..';'
      end
    end
    if finish > math.max(floor,begin) then
      segments[#segments+1] = math.max(floor,begin)..','..finish..';'
    end
    if #segments>4096 then
      since = math.max(since,tonumber(string.match(segments[#segments-4096],',(%d+);')))
      for i=1,#segments-4096 do segments[i]='' end
    end
    if #segments>0 then
      redis.call('SET',KEYS[7],table.concat(segments),'EX',retention/1000)
    else
      redis.call('DEL',KEYS[7])
    end
    begin, untilTime = 0, 0
  end
  if lease > 0 then
    if begin==0 then begin=t end
    begin,untilTime=math.max(floor,begin),t+lease
  end
  if stats or lease>0 then
    redis.call('SET',KEYS[6],table.concat({since,begin,untilTime},','),'EX',(retention+lease)/1000)
  end
end
`;
