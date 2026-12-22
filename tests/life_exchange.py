"""Run the deployment's actual Lua against an isolated in-memory command adapter."""
from pathlib import Path
from lupa.lua51 import LuaRuntime

code=Path("life-sync/api/sync.mjs").read_text("utf8").split("String.raw\N{GRAVE ACCENT}")[1].split("\N{GRAVE ACCENT}")[0]
lua=LuaRuntime()
allowed={"phone","desktop"}
log=[]
def call(cmd,key,*args):
    if cmd=="HGET":return "vault1"
    if cmd=="HEXISTS":return int(args[0] in allowed)
    if cmd=="LLEN":return len(log)
    if cmd=="LRANGE":return lua.table_from(log[args[0]:args[1]+1])
    if cmd=="RPUSH":log.extend(args);return len(log)
    raise AssertionError(cmd)

lua.globals().redis=lua.table(call=call)
lua.globals().KEYS=lua.table_from(["access","vault"])
def sync(device,pos,*rows,vault="vault1"):
    lua.globals().ARGV=lua.table_from([vault,device,str(pos),*rows])
    return lua.execute(code)

assert sync("phone",0,"a","b")=="A 2"
assert sync("phone",0,"a","b")=="P 2\na\nb"
assert sync("desktop",0,"c")=="P 2\na\nb"
assert sync("desktop",2,"c")=="A 3"
assert log==["a","b","c"]
assert sync("phone",2)=="P 3\nc"
assert sync("phone",3,vault="other")=="DENIED"
assert sync("desktop",4)=="RESET"
allowed.remove("phone")
assert sync("phone",0)=="DENIED"
assert sync("phone",3,"blocked")=="DENIED"
assert sync("desktop",3,*map(str,range(8)))=="A 11"
assert sync("desktop",1)=="P 9\nb\nc\n0\n1\n2\n3\n4\n5"
print("Lua grant and revocation, atomic exchange, duplicate retry, stale cursor and paging OK")
