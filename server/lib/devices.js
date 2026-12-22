// A public alias and stable ID are set by the operator. The client sends
// neither. References to independent environment variables keep keys out of
// the device list, and a key rotation does not change the device's history.
export const defaults = [
  {id:'windows',platform:'windows',name:'Windows 电脑',tokenEnv:'WINDOWS_TOKEN'},
  {id:'android',platform:'android',name:'Android 手机',tokenEnv:'ANDROID_TOKEN'}
];
const allowed = new Set(['id','platform','name','tokenEnv','sharePower','shareHeadset','hideDetails','trackStats']);
export const detailNames=['uptime','screen','locked','idle','charge','fast','low','left','right','case','sync'];
const privacyFields=[...detailNames,'app','away','peer'];
const keyName = /^(?:WINDOWS|ANDROID|ECHODOT_[A-Z0-9_]{1,40})_TOKEN$/;
const namePattern = /^[\p{L}\p{N}][\p{L}\p{N}\p{M} ._+()（）·-]{0,23}$/u;
const invalid = () => { throw new Error('Invalid device configuration'); };

export function deviceList(list=defaults) {
  if (!Array.isArray(list) || !list.length || list.length>32) invalid();
  const ids=new Set(), variables=new Set();
  return list.map(entry=>{
    if (!entry || typeof entry!=='object' || Object.keys(entry).some(k=>!allowed.has(k))) invalid();
    const {id,platform,name,tokenEnv,sharePower=true,shareHeadset=true,hideDetails=[],trackStats=true}=entry;
    if (typeof id!=='string' || !/^[a-z][a-z0-9_-]{0,31}$/.test(id) || id in Object.prototype ||
        ids.has(id) || !['windows','android'].includes(platform) ||
        (['windows','android'].includes(id) && id!==platform) ||
        typeof name!=='string' || !namePattern.test(name) || name.trim()!==name ||
        typeof tokenEnv!=='string' || !keyName.test(tokenEnv) || ['ECHODOT_STATS_TOKEN','ECHODOT_PEER_TOKEN'].includes(tokenEnv) || variables.has(tokenEnv) ||
        (tokenEnv==='WINDOWS_TOKEN' && platform!=='windows') ||
        (tokenEnv==='ANDROID_TOKEN' && platform!=='android') ||
        typeof sharePower!=='boolean' || typeof shareHeadset!=='boolean' ||
        typeof trackStats!=='boolean' || !Array.isArray(hideDetails) ||
        hideDetails.some(k=>!privacyFields.includes(k)) || new Set(hideDetails).size!==hideDetails.length) invalid();
    ids.add(id);
    variables.add(tokenEnv);
    return {id,platform,name,sharePower,shareHeadset,tokenEnv,
      ...(hideDetails.length?{hideDetails}:{}),...(!trackStats?{trackStats:false}:{})};
  });
}

export function registry(env) {
  const list=deviceList(env.ECHODOT_DEVICES===undefined ? undefined : JSON.parse(env.ECHODOT_DEVICES));
  const tokens=new Set();
  const entries=list.map(({tokenEnv,...info})=>{
    const token=env[tokenEnv]?.trim();
    if (!token || !/^[A-Za-z0-9_-]{24}$/.test(token) || tokens.has(token)) invalid();
    tokens.add(token);
    return {...info,token};
  });
  // A misconfigured display name or ID must not become a public credential.
  for (const {id,name} of entries) {
    const privateToken=env.ECHODOT_STATS_TOKEN;
    if(privateToken?.length>=24 && (id.includes(privateToken)||name.includes(privateToken)))invalid();
    for (const secret of tokens) if (id.includes(secret) || name.includes(secret)) invalid();
  }
  return entries;
}
