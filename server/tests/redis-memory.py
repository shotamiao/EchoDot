"""Execute the actual transition in Lua 5.1 with a tiny offline Redis API.
Only used by redis.local.mjs. No host, credentials or network required.
"""
import json
import sys

from lupa.lua51 import LuaRuntime

lua = LuaRuntime(register_eval=False, register_builtins=False)
state, lifetimes = {}, {}


def call(op, key, *args):
    if op == "INCR":
        state[key] = str(int(state.get(key, 0)) + 1)
        return int(state[key])
    if op == "EXPIRE":
        lifetimes[key] = args[0]
        return 1
    if op == "GET":
        return state.get(key)
    if op == "SET":
        state[key] = args[0]
        if len(args) == 3:
            assert args[1] == "EX" and int(args[2]) > 0
            lifetimes[key] = args[2]
        else:
            assert len(args) == 1
            lifetimes.pop(key, None)
        return "OK"
    if op == "DEL":
        for k in (key, *args):
            state.pop(k, None)
            lifetimes.pop(k, None)
        return 1
    raise ValueError("Unsupported call")


def fail(reason):
    raise ValueError(reason)


lua.globals().redis = lua.table(call=call, error_reply=fail)
output = []
for command in json.loads(sys.stdin.buffer.read()):
    if command[0] == "EVAL":
        size = command[2]
        lua.globals().KEYS = lua.table_from(command[3:3 + size])
        lua.globals().ARGV = lua.table_from([str(x) for x in command[3 + size:]])
        output.append(lua.execute(command[1]))
    elif command[0] == "MGET":
        output.append([state.get(k) for k in command[1:]])
    elif command[0] == "TTL":
        output.append(lifetimes.get(command[1]))
    else:
        output.append(call(*command))

print(json.dumps(output, ensure_ascii=True))
