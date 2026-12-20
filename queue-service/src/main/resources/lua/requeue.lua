-- Hakkını kaçıran kullanıcıyı sona yazar. KEYS: [1] queue:{e}, [2] qseq:{e}. ARGV: [1] userId, [2] pencere ms
-- Skor = pencere + yeni sıra no: her zaman mevcut herkesin arkası. Dönüş: yeni 0 tabanlı sıra.
local seq = redis.call('INCR', KEYS[2])
redis.call('ZADD', KEYS[1], tonumber(ARGV[2]) + seq, ARGV[1])
return redis.call('ZRANK', KEYS[1], ARGV[1])
