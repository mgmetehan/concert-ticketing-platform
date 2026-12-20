# ADR 0003: Order state machine ve CAS geçişleri

Durum: kabul edildi

## Bağlam

Webhook, sweeper, kullanıcı ve Kafka tüketicisi aynı order'a eşzamanlı dokunur; kilit tutmadan yarışları çözmek gerekir.

## Karar

Her geçiş `UPDATE ... WHERE status = beklenen` ile yapılır, etkilenen satır sayısı 0 ise geçiş başka biri tarafından yapılmıştır. Geçişler: `HELD → PAYMENT_PENDING → PAID`, `HELD → EXPIRED`, `PAYMENT_PENDING → HELD` (ödeme başarısız, süre kaldı), `PAYMENT_PENDING → EXPIRED` (ödeme başarısız, süre bitti), `HELD → CANCELLED`. `PAYMENT_PENDING` hold sayacını durdurur.

## Sonuçlar

Para çekilmiş olabilecek koltuk asla bırakılmaz (30 dk sınır, sonra ödeme `UNKNOWN`, manuel inceleme). `EXPIRED` order için başarılı ödeme gelirse koltuk satılmaz, `RefundRequested` üretilir. Süre-ödeme yarışı `ExpiryVsPaymentRaceIT` ile test edilir.
