# ADR 0006: Outbox ve poller (CDC yok)

Durum: kabul edildi

## Bağlam

Olay yayını ile iş verisi tek atomik adımda olmalı; Kafka'ya doğrudan yazmak commit ile yayın arasında tutarsızlık bırakır.

## Karar

Olay iş verisiyle aynı transaction'da `outbox`'a yazılır. `@Scheduled` poller (`FOR UPDATE SKIP LOCKED`, idempotent producer, `key = aggregate_id`) Kafka'ya taşır. Tüketiciler at-least-once varsayar ve `processed_messages (consumer, message_id)` ile dedup eder. Hata: üstel bekleme, sonra `.DLT`.

## Sonuçlar

Debezium/CDC yoktur (ek altyapı yok). Poller commit öncesi çökerse yayını tekrarlar, kayıp üretmez; çift mesajı tüketici dedup'ı yutar. Bekleyen satır sayısı `outbox_unpublished_count` ile izlenir. Aynı transaction kuralı sold-out duyurusunda biraz farklıdır: son ödeme commit olduktan sonra ayrı transaction'da yazılır (yarış nedeniyle, bkz. ASSUMPTIONS T32).
