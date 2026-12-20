-- Aktif oturum alma (sert tavan). KEYS: [1] active:{e}. ARGV: [1] userId, [2] şimdi ms, [3] bitiş ms, [4] cap
-- Dönüş: oturumun bitiş ms'i; tavan doluysa -1. Zaten aktifse mevcut bitişi döner (uzatmaz).
local existing = redis.call('ZSCORE', KEYS[1], ARGV[1])
if existing and tonumber(existing) > tonumber(ARGV[2]) then
  return tonumber(existing)
end
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', ARGV[2])
if redis.call('ZCARD', KEYS[1]) >= tonumber(ARGV[4]) then
  return -1
end
redis.call('ZADD', KEYS[1], ARGV[3], ARGV[1])
return tonumber(ARGV[3])
