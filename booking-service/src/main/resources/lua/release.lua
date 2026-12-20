-- KEYS: koltuk anahtarları; ARGV[1]=holdId. Yalnızca değeri holdId olanları siler (compare-and-delete), silinen sayıyı döner.
local n = 0
for _, key in ipairs(KEYS) do
  if redis.call('GET', key) == ARGV[1] then
    redis.call('DEL', key)
    n = n + 1
  end
end
return n
