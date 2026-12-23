"""In-memory Redis adapter for executing the shipped Lua, no credentials or network."""
import sys,json
from lupa.lua51 import LuaRuntime
lua=LuaRuntime()
values={}
def call(op,k,*a):
    if op=='GET':return values.get(k)
    if op=='GETDEL':return values.pop(k,None)
    if op=='EXISTS':return int(k in values)
    if op=='DEL':
        for key in (k,*a):values.pop(key,None)
        return 1
    if op=='INCR':
        values[k]=int(values.get(k,0))+1
        return values[k]
    if op=='SET':
        if 'NX' in a and k in values:return False
        values[k]=a[0]
        return "OK"
    if op=='EXPIRE':return 1
    if op=='HLEN':return len(values.get(k,{}))
    if op=='HGET':return values.get(k,{}).get(a[0])
    if op=='HSET':values.setdefault(k,{})[a[0]]=a[1];return 1
    if op=='HDEL':return int(values.get(k,{}).pop(a[0],None)!=None)
    if op=='HVALS':return lua.table_from(list(values.get(k,{}).values()))
    if op=='HGETALL':return lua.table_from([x for p in values.get(k,{}).items() for x in p])
    if op=='LLEN':return len(values.get(k,[]))
    if op=='LRANGE':return lua.table_from(values[k][a[0]:a[1]+1])
    if op=='RPUSH':values.setdefault(k,[]).extend(a);return len(values[k])
    raise AssertionError(op)
lua.globals().redis=lua.table(call=call)
lua.globals().cjson=lua.table(encode=lambda t:json.dumps(dict(t)),decode=lambda s:lua.table_from(json.loads(s)))
for line in sys.stdin:
    cmd=json.loads(line)
    if cmd[0]=='EVAL':
        n=cmd[2]
        lua.globals().KEYS=lua.table_from(cmd[3:3+n])
        lua.globals().ARGV=lua.table_from(list(map(str,cmd[3+n:])))
        result=lua.execute(cmd[1])
    else:result=call(*cmd)
    if hasattr(result,'items'):result=list(result.values())
    print(json.dumps(result),flush=True)
