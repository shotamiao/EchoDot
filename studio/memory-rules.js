// Adapted 2026-12-31 from Chevey339/Kelivo, memory_tokenizer.dart
// AGPL-3.0, see licenses/Kelivo.txt and THIRD_PARTY.md. No network queries.
// Remaining rules port fluent/chat_memory.py and fluent/chat_memory_io.py.
const memoryRules=(()=>{
  const categories=['未分类','偏好','进行中的项目','重要决定','生活背景','共同经历','人物与关系','约定与未来事项','日常琐事'];
  const chinese=['用户','的','了','是','在','和','与','会','要','对','这','那','他','她','它'];
  const english=new Set('the a an of to and or in on for with user users prefer prefers'.split(' '));
  function tokens(text){
    const out=new Set();
    const runs=text.toLowerCase().match(/[\u3040-\u30ff\u3400-\u9fff\uf900-\ufaff]+|[a-z0-9]{2,}/g)||[];
    for(const run of runs){
      if(/^[a-z0-9]/.test(run)){
        if(!english.has(run))out.add(run);
      }else for(let i=1;i<run.length&&out.size<8;i++){
        const pair=run.slice(i-1,i+1);
        if(!chinese.some(stop=>pair.includes(stop)))out.add(pair);
      }
      if(out.size===8)break;
    }
    return [...out];
  }
  const normalize=s=>s.normalize('NFKC').trim().toLowerCase().replace(/\s+/g,' ');
  const freshness=m=>m.renewed_at||m.updated_at||m.at||0;
  function state(m){
    if(m.pinned)return '已固定';
    const since=freshness(m);
    if(!since)return '普通';
    const age=(Date.now()-since)/86400000;
    return age>=90?'已淡出':age>=30?'仅匹配话题':'普通';
  }
  function recommend(items,query){
    const value=normalize(query),words=tokens(value);
    return items.flatMap(m=>{
      const scope=state(m);
      if(scope==='已淡出')return [];
      const topics=normalize(m.topic).split(' ').filter(Boolean);
      const hits=topics.filter(k=>value.includes(k));
      if(topics.length&&!hits.length||scope==='仅匹配话题'&&!hits.length)return [];
      const common=words.filter(k=>normalize(m.text).includes(k));
      if(!m.pinned&&!hits.length&&!common.length)return [];
      const reason=hits.length?'话题「'+hits[0]+'」':common.length?'提到「'+common[0]+'」':'已固定';
      return [{m,reason,score:(hits.length?20:0)+(m.pinned?10:0)+common.length}];
    }).sort((a,b)=>b.score-a.score||freshness(b.m)-freshness(a.m)).slice(0,4);
  }
  function fingerprint(m){
    let txt=normalize(m.text).replace(/([\u3400-\u9fff]) | (?=[\u3400-\u9fff])/g,'$1');
    txt=txt.replace(/[。.!！]+$/,'')||txt;
    const topics=[...new Set(normalize(m.topic).split(' ').filter(Boolean))].sort();
    const exact=JSON.stringify([txt,m.category,topics,!!m.pinned]);
    const negative=txt.replace(/不再|不|没有?|从未|讨厌|喜欢|最爱|厌恶/g,'');
    const field=/^(.{0,12}?(?:住在|住址|生日|名字|叫做|手机号|工作地|最喜欢的.{1,5}是|起床时间|睡觉时间|居住地))/.exec(txt)?.[1];
    const keys=[['正文相同，设置不同',txt]];
    if(negative.length>=2)keys.push(['表述接近，偏好可能不同',negative]);
    if(field)keys.push(['同一事项',field]);
    for(const word of topics)keys.push(['关键词相同',word]);
    const grams=new Set();
    for(let i=1;i<txt.length;i++)grams.add(txt.slice(i-1,i+1));
    return {exact,keys,grams};
  }
  // A candidate is always a suggestion. Batch review defaults to retaining the existing version.
  function index(){
    const exact=new Map(),keys=new Map(),phrases=new Map();
    return function add(m,onlyRegister=false){
      const f=fingerprint(m),entry={m,size:f.grams.size};
      let match=exact.get(f.exact),reason='正文和设置相同';
      const duplicate=!!match;
      if(!match&&!onlyRegister)for(const [note,k] of f.keys){
        const other=keys.get(note+'\0'+k);
        if(other){match=other;reason=note;break;}
      }
      if(!match&&!onlyRegister&&f.grams.size>=3){
        const counts=new Map();
        for(const gram of f.grams)for(const other of phrases.get(gram)||[])counts.set(other,(counts.get(other)||0)+1);
        let best=0;
        for(const [other,n] of counts){
          const score=2*n/(other.size+entry.size);
          if(score>=0.65&&score>best){best=score;match=other;reason='措辞相似';}
        }
      }
      if(!exact.has(f.exact))exact.set(f.exact,entry);
      for(const [note,k] of f.keys)if(!keys.has(note+'\0'+k))keys.set(note+'\0'+k,entry);
      for(const gram of f.grams){
        if(!phrases.has(gram))phrases.set(gram,[]);
        phrases.get(gram).push(entry);
      }
      return match?{other:match.m,reason,duplicate}:null;
    };
  }
  return {tokens,categories,state,freshness,recommend,normalize,index};
})();
