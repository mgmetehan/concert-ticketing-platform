# ADR 0002: Hold iki katmanlıdır

Durum: kabul edildi

## Bağlam

1 milyon kullanıcı aynı koltuklara saldırırken PostgreSQL'e her deneme gitmemeli; ama Redis kaybolabilir ve tek başına doğruluk kaynağı olamaz.

## Karar

(a) Redis Lua: istenen tüm koltuk anahtarları boşsa hepsini `holdId` ile `PX` yazar, biri doluysa hiçbirini yazmaz. (b) PostgreSQL tek transaction'da koşullu UPDATE (`AVAILABLE` ya da süresi dolmuş `HELD`), etkilenen satır sayısı istenenle eşit değilse rollback. (c) PG commit'ten sonra Redis TTL'i uzatılır. PG hatasında Redis anahtarları compare-and-delete ile geri alınır.

## Sonuçlar

Çoğu çakışma Redis'te biter, PostgreSQL yalnızca Redis'ten geçenleri görür. Redis'in geçirip PG'nin reddettiği hold sayılır (`hold_pg_conflict_total`): bu sayı artıyorsa Redis ile PG ayrışmıştır (runbook). Multi-seat Lua tek `redis-inventory` primary üzerinde çalışır; ölçek için Cluster gerekirse `{event:section}` hash tag'i ve ürün kuralı değişikliği (yeni ADR) gerekir.
