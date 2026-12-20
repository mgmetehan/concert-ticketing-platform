-- KEYS: koltuk anahtarları. TTL'siz SOLD yazar (PostgreSQL commit'inden sonra çağrılır).
for _, key in ipairs(KEYS) do
  redis.call('SET', key, 'SOLD')
end
return #KEYS
