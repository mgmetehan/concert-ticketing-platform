-- KEYS[1] = queue:{e} (ZSET), KEYS[2] = qseq:{e} (sayaç)
-- ARGV[1] = userId, ARGV[2] = LOTTERY | FIFO, ARGV[3] = rastgele skor (LOTTERY), ARGV[4] = pencere uzunluğu ms
-- LOTTERY: rastgele skor ile NX ekler. FIFO: skor = pencere + artan sıra no; böylece lottery skorlarının hep arkasında
-- ve aynı milisaniyede bile kesin geliş sırasındadır. Mevcut üye hiç değişmez (idempotent).
-- Dönüş: 1 yeni eklendi, 0 zaten vardı.
if ARGV[2] == 'LOTTERY' then
  return redis.call('ZADD', KEYS[1], 'NX', ARGV[3], ARGV[1])
end
if redis.call('ZSCORE', KEYS[1], ARGV[1]) then
  return 0
end
local seq = redis.call('INCR', KEYS[2])
return redis.call('ZADD', KEYS[1], 'NX', tonumber(ARGV[4]) + seq, ARGV[1])
