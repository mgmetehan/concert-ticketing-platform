# Runbook: üç zayıf nokta

Grafana: http://localhost:3000 (admin / admin), dashboard **Weak Points**. Prometheus: http://localhost:9090.
İç uçlar servis portlarından çağrılır ve `X-Internal-Token` ister (`APP_INTERNAL_TOKEN`, `.env`); gateway ve edge'den geçmezler.
Eşik değerleri bu depoda ölçülmemiştir: önce normal akıştaki seviyeyi (baseline) not edin, sapmaya göre karar verin.
Her müdahaleden sonra `make invariants` çalıştırın, çıktı boş olmalı.

```bash
docker compose --profile observability up -d --wait
set -a; . ./.env; set +a      # APP_INTERNAL_TOKEN
```

## 1. Redis envanter (hold yolu)

**Neden zayıf:** satışın tüm hold trafiği tek `redis-inventory` primary üzerindeki multi-seat Lua'dan geçer.

| Metrik | Ne gösterir |
|---|---|
| `redis_lua_hold_seconds` (p95, p99) | Lua çağrısının süresi; yükselirse Redis tek iş parçacığı doymuştur |
| `hold_attempts_total{result}` | `success`, `replay`, `redis_conflict`, `pg_conflict`, `error` dağılımı |
| `hold_pg_conflict_total` | Redis'in geçirip PostgreSQL'in reddettiği hold. **Sıfırdan sürekli ayrılıyorsa Redis ile PG ayrışmıştır** |
| `orders_by_status` | HELD ve PAYMENT_PENDING birikimi |

**İlk müdahale**

1. `error` sonucu artıyor ve Lua süresi yüksekse: `docker stats ctp-redis-inventory`, RedisInsight (http://localhost:5540) ile `SLOWLOG GET`.
2. `pg_conflict` artıyorsa ya da Redis boşaldıysa (restart, `FLUSHALL`, failover): anahtarları PostgreSQL'den yeniden kurun.
   ```bash
   curl -X POST http://localhost:8103/internal/admin/rebuild-inventory -H "X-Internal-Token: $APP_INTERNAL_TOKEN"
   ```
   Rebuild sırasında hold'lar PostgreSQL'e düşer ve doğru çalışır (yalnızca yavaşlar). Doğrulama: chaos senaryosu `scripts/chaos/01-redis-inventory-flush.sh`.
3. Yetim anahtar şüphesi (booking ölmüş): geçici TTL (30 sn) kendiliğinden temizler, müdahale gerekmez (senaryo 04).
4. Seat map ve doluluk bayat görünüyorsa catalog snapshot'ı kontrol edin: `curl -sI http://localhost:8102/events/<id>/availability` (`X-Generated-At`).

**Sınır:** tek Redis primary tavandır. Ölçek gerekirse `{event:section}` hash tag'li Cluster yolu bir ürün kuralı değişikliğidir, ADR ister (ADR 0002).

## 2. Ödeme sağlayıcı

**Neden zayıf:** sağlayıcı dış sistemdir; timeout olsa bile para çekilmiş olabilir, webhook gecikebilir, kaybolabilir ya da iki kez gelebilir.

| Metrik | Ne gösterir |
|---|---|
| `payment_provider_call_seconds{op,outcome}` | `charge`, `status`, `refund` çağrı süresi ve `ok`/`error` |
| `payments_pending_older_than_5m` | 5 dakikadır sonuçlanmamış INITIATED/PENDING ödeme sayısı |
| `payments_unknown_total` | 30 dk sonra bile belirsiz kalıp UNKNOWN'a düşenler (manuel inceleme) |
| `outbox_unpublished_count` | payment-service ve booking-service'te taşınmamış olay |

**İlk müdahale**

1. `outcome="error"` yükseliyor, `payments_pending_older_than_5m` artıyor: **kullanıcıya ikinci ödeme açtırmayın**. Ödeme PENDING'dir, reconciliation (60 sn, 2 dk, 5 dk) sağlayıcıya sorar ve sonucu uygular. Koltuk 30 dk boyunca bırakılmaz.
2. Sağlayıcı düzeldiyse reconciliation kendiliğinden toparlar. Order durumu: `GET /api/booking/orders/{id}` (poll ödeme kontrolünü de tetikler).
3. Webhook kaybı şüphesi: `payment_events` tablosunda `RECONCILE_CHECK` kayıtlarına bakın (payment_db). Kayıt artmıyorsa reconciler çalışmıyordur: payment-service log'u ve ShedLock.
4. `payments_unknown_total` arttıysa: UNKNOWN ödemeler manuel inceleme kuyruğudur, otomatik karar yoktur: her biri için sağlayıcıdaki gerçek durumu doğrulayın. Başarılı ödeme gelip order EXPIRED ise koltuk satılmaz, iade `RefundRequested` ile gider.
5. Outbox birikiyorsa Kafka ya da poller sorunudur: `docker compose ps kafka`, Kafka UI (http://localhost:8089), poller log'u.

Yerelde arızayı yeniden üretmek ve geri almak (mock):
```bash
curl -X POST http://localhost:8104/internal/mock/payment/config -H "X-Internal-Token: $APP_INTERNAL_TOKEN" \
  -H 'Content-Type: application/json' -d '{"timeoutRate":1,"dropWebhookRate":1}'
curl -X POST http://localhost:8104/internal/mock/payment/config -H "X-Internal-Token: $APP_INTERNAL_TOKEN" \
  -H 'Content-Type: application/json' -d '{"timeoutRate":0,"dropWebhookRate":0}'
```
Doğrulama: `scripts/chaos/02-payment-timeout-and-lost-webhook.sh` (ADR 0007).

## 3. Admission controller (waiting room)

**Neden zayıf:** sırayı tek denetleyici (ShedLock) ilerletir; durursa ya da tavan dolu kalırsa herkes bekler. `redis-queue` çökerse sistem bilerek kapanır (fail-closed 503).

| Metrik | Ne gösterir |
|---|---|
| `queue_served{event}` | Denetleyicinin çağırdığı kişi sayısı; **düz çizgi = denetleyici ilerlemiyor** (Grafana'da hız olarak `deriv`) |
| `queue_active_sessions{event}` | Aktif oturum; tavana (dev 200, prod hedefi 10.000) yapışık kalıyorsa oturumlar serbest bırakılmıyordur |
| `queue_poll_seconds` | Status isteği süresi; poll başına Redis komutu olmamalı, yükselirse `redis-queue` sorunludur |
| `hold_attempts_total{result="success"}` | Admitted kişilerin gerçekten satın aldığını doğrular |

**İlk müdahale**

1. `queue_served` düzse: queue-service ayakta mı (`curl localhost:8101/actuator/health`), ShedLock anahtarı Redis'te takılı mı, kill-switch açık mı (`pause:{e}` anahtarı, `/internal/admin/queue/{e}/resume`).
2. `queue_active_sessions` tavanda ve satın alma yok: oturumlar `OrderPaid`, `HoldExpired`, `HoldReleased` olaylarıyla serbest kalır. Kafka tüketicisi (`queue-service` grubu) gecikiyor olabilir: Kafka UI'da lag'e bakın. Oturumlar 15 dk sonra kendiliğinden düşer.
3. Hold yolu aşırı yüklenirse kuyruğu yavaşlatmak için duraklatın, sonra sürdürün:
   ```bash
   curl -X POST http://localhost:8101/internal/admin/queue/<eventId>/pause  -H "X-Internal-Token: $APP_INTERNAL_TOKEN"
   curl -X POST http://localhost:8101/internal/admin/queue/<eventId>/resume -H "X-Internal-Token: $APP_INTERNAL_TOKEN"
   ```
4. Kullanıcılar 503 görüyorsa ve `redis-queue` sağlıklıysa gateway'in rate limit'i Redis zaman aşımına uğruyor olabilir (soğuk JVM, GC): gateway log'unda "Rate limit store unavailable". Satıştan önce yığını ısıtın (`make load` ısınma turu bunu yapar, ASSUMPTIONS T32).
5. `redis-queue` gerçekten düştüyse 503 beklenen davranıştır; geri gelince `served` ve sıra korunur (Redis kalıcılığı `redisq-data` volume'ünde). Doğrulama: `scripts/chaos/05-redis-queue-down.sh` (ADR 0005, ADR 0008).

## Genel arıza tablosu

| Belirti | Bakılacak yer |
|---|---|
| Hiçbir servis ayağa kalkmıyor | `config-server` (fail-fast) ve `discovery-server` sırası, `docker compose ps` |
| Gateway 503 "No servers available" | Eureka kayıtları: http://localhost:8761 (discovery yeniden başladıysa kayıtlar dönene kadar bekleyin) |
| Çift satış şüphesi | `make invariants`; ihlal varsa DUP_TICKET, SOLD_NO_TICKET gibi adlı satırlar çıkar |
| E-posta gelmedi | bilet DB'de durur; `email_dispatch` (notification_db) ve `.DLT` topic'i, mock: `/internal/mock/emails?orderId=` |
