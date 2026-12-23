// One private vault per deployment. A stale writer first consumes the intervening
// events. A lost acknowledgement therefore never appends a second copy.
export const script=String.raw`
if redis.call('HGET',KEYS[1],'vault')~=ARGV[1] or redis.call('HEXISTS',KEYS[1],ARGV[2])~=1 then return 'DENIED' end
local n=redis.call('LLEN',KEYS[2])
local cursor=tonumber(ARGV[3])
if cursor>n then return 'RESET' end
if cursor<n then
  local rows=redis.call('LRANGE',KEYS[2],cursor,cursor+7)
  return 'P '..(cursor+#rows)..'\n'..table.concat(rows,'\n')
end
if #ARGV>3 then n=redis.call('RPUSH',KEYS[2],unpack(ARGV,4)) end
return 'A '..n
`;
