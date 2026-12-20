# ADR 0004: TTL değerleri ve Redis payı

Durum: kabul edildi

## Bağlam

Redis anahtarı PG'den önce düşerse başka biri süresi dolmamış bir koltuğu Redis'ten geçirebilir; saat kayması da çift satış riskidir.

## Karar

Hold süresi 600 sn (`app.hold.ttl-seconds`). Redis geçici TTL 30 sn (`provisional-ttl-seconds`), PG commit sonrası 605 sn (`redis-grace-seconds=5`): Redis, PG'den önce bırakmaz. Zaman otoritesi PostgreSQL `now()`'dır, uygulama saati değil. Üç katman: Redis TTL, PG `hold_expires_at` (lazy), sweeper (30 sn, ShedLock).

## Sonuçlar

Keyspace notification, Kafka delayed message ve yalnızca bellek zamanlayıcısı kullanılmaz (hepsi kayıp ya da yeniden başlama riski taşır). Booking hold sırasında ölürse yetim Redis anahtarını 30 sn'lik geçici TTL temizler (chaos senaryosu 04).
