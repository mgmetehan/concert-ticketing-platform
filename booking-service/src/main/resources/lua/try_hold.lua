-- KEYS: koltuk anahtarları; ARGV[1]=holdId, ARGV[2]=geçici TTL (ms)
-- Hepsi boşsa (veya zaten bu holdId'nindir) hepsini yazar; biri başkasınınsa hiçbirini yazmaz ve çakışan anahtarları döner.
-- Aynı holdId'nin mevcut anahtarlarına dokunulmaz: tekrar çağrı, confirm_hold ile uzatılmış TTL'i kısaltmaz.
local conflicts = {}
for _, key in ipairs(KEYS) do
  local v = redis.call('GET', key)
  if v and v ~= ARGV[1] then
    conflicts[#conflicts + 1] = key
  end
end
if #conflicts > 0 then
  return conflicts
end
for _, key in ipairs(KEYS) do
  if not redis.call('GET', key) then
    redis.call('SET', key, ARGV[1], 'PX', ARGV[2])
  end
end
return {}
