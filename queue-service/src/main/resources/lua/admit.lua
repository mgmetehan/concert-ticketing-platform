-- Admission controller adımı (tek atomik işlem).
-- KEYS: [1] active:{e} (ZSET, skor = bitiş ms), [2] served:{e}, [3] pause:{e}, [4] queue:{e}
-- ARGV: [1] şimdi ms, [2] cap, [3] adım
-- Süresi dolan aktifleri siler. Pause varsa dokunmaz (-1). Aksi halde served'ı
-- min(adım, cap - aktif, kuyrukta henüz çağrılmamış kişi sayısı) kadar ilerletir. Dönüş: güncel served.
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', ARGV[1])
if redis.call('EXISTS', KEYS[3]) == 1 then
  return -1
end
local served = tonumber(redis.call('GET', KEYS[2]) or '0')
local room = tonumber(ARGV[2]) - redis.call('ZCARD', KEYS[1])
local waiting = redis.call('ZCARD', KEYS[4]) - served
local n = math.min(tonumber(ARGV[3]), room, waiting)
if n > 0 then
  return redis.call('INCRBY', KEYS[2], n)
end
return served
