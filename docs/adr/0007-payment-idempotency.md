# ADR 0007: Ödeme idempotency ve timeout

Durum: kabul edildi

## Bağlam

Ağ zaman aşımında para sağlayıcıda çekilmiş olabilir; tekrar denemek çift tahsilat, başarısız saymak kayıp satış demektir.

## Karar

İstemci `Idempotency-Key` gönderir, `payments.idempotency_key` UNIQUE. Aynı order için yalnızca bir aktif ödeme (kısmi UNIQUE). **Timeout başarısızlık değildir:** ödeme `PENDING` kalır, reconciliation sağlayıcıya sorar (60 sn, 2 dk, 5 dk). Webhook HMAC imzalı, `provider_event_id` UNIQUE ile tekilleştirilir. 30 dk sonra sonuç yoksa `UNKNOWN`.

## Sonuçlar

Aynı key ile çift tıklama tek ödemedir. Kaybolan ya da gecikmiş webhook reconciliation ile telafi edilir (chaos senaryosu 02). Belirsiz ödemeler `payments_pending_older_than_5m` ve `payments_unknown_total` ile izlenir. Sağlayıcı mock'tur (`PaymentProviderClient`), gerçek adaptör yoktur.
