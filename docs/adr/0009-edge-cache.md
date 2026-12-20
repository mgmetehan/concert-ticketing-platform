# ADR 0009: Edge cache: seat map ve doluluk

Durum: kabul edildi

## Bağlam

50.000 koltuğun haritası ve doluluğu milyonlarca kez istenir; origin'e gitmemeli ama doluluk bilgisi kısa sürede bayatlamamalı.

## Karar

Statik geometri hash'li URL ve `immutable` cache ile servis edilir (`/seatmap?v=`). Doluluk, koltuk başına 2 bit'lik bitmap (50.000 koltuk = 12,5 KB), catalog'da 1 sn'de bir snapshot, edge'de 2 sn micro-cache. Yaklaşık tazelik (1-3 sn) kabul edilir. Kuyruk, booking ve ödeme yolları cache'lenmez. CDN yerelde nginx `edge`'dir.

## Sonuçlar

Bayat tıklama 409 alır, doğruluk bozulmaz (hold PG'de karar verilir). Sold-out sonrası bitmap yine de tüm koltukları SOLD gösterir. Catalog, `booking_db`'yi yalnızca `catalog_ro` ile okur ve `redis-inventory`'yi okur. `scripts/verify-edge.sh` HIT/MISS davranışını doğrular.
