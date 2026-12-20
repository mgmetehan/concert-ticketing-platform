-- KEYS: koltuk anahtarları; ARGV[1]=holdId, ARGV[2]=TTL (ms). Yalnızca sahibi olunan anahtarların TTL'ini ayarlar, sayıyı döner.
local n = 0
for _, key in ipairs(KEYS) do
  if redis.call('GET', key) == ARGV[1] then
    redis.call('PEXPIRE', key, ARGV[2])
    n = n + 1
  end
end
return n
