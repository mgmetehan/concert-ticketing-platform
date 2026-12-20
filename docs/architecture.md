# Mimari

Değişmez kural: **aynı koltuk iki kişiye satılmaz.** Redis hızlı birinci filtredir, PostgreSQL son sözü söyler
(`event_seats` koşullu UPDATE ve `tickets` UNIQUE). Redis kaybı veri kaybı değildir, PostgreSQL'den yeniden kurulur.
Kararların gerekçeleri `docs/adr/` altındadır, ilk müdahale adımları `docs/runbook.md` içindedir.

## Bileşenler

```
                 kullanıcı
                    |
              +-----v-----+   statik içerik, micro-cache (nginx)
              |   edge    |   /seatmap: immutable, /availability: 2 sn
              +-----+-----+
                    |
              +-----v------+  JWT, rate limit, captcha        redis-queue
              | api-gateway+------------------------------->  (rl:*, queue:*, active:*, served:*)
              +--+--+--+--++
   lb://         |  |  |  |
     +-----------+  |  |  +------------+
     |              |  |               |
+----v----+   +-----v--v--+      +-----v-----+
| queue-  |   | catalog-  |      | payment-  |   payment_db
| service |   | service   |      | service   +----------------+
+----+----+   +-----+-----+      +-----+-----+                |
     |              | okuma            | begin-payment        | outbox
 redis-queue        |                  v (Feign, X-Internal)  v
                    |            +-----------+          +-----------+
                    +----------> | booking-  | -------> |   Kafka   | order-events
                 booking_db (ro) | service   | <------- |           | payment-events
                    |            +--+-----+--+  outbox  +-----+-----+
          redis-inventory <---------+     |                    |
          (seat:{e}:{s})            booking_db          +------+-------+---------+
                                                        |              |         |
                                                  notification-   invoice-   reporting-
                                                  service         service    service
                                                  notification_db invoice_db reporting_db

config-server (config-repo/, native)  ->  tüm servisler açılışta config çeker (fail-fast)
discovery-server (Eureka, tek node)   ->  lb://servis-adı, Prometheus hedef keşfi
```

## Hold (koltuk tutma): iki katman

```
POST /events/{e}/holds  (X-Access-Token, Idempotency-Key)
  |
  |  hesap başına 4 koltuk sınırı, aktif order var mı (PostgreSQL)
  v
Redis Lua (tek primary): tüm seat:{e}:{s} boş mu?
  |-- biri dolu ---> hiçbirini yazma ---------------------> 409 (redis_conflict)
  |-- hepsi boş ---> hepsini holdId ile PX 30 sn yaz
  v
PostgreSQL tek transaction: UPDATE event_seats SET status='HELD'
  WHERE status='AVAILABLE' OR (status='HELD' AND hold_expires_at < now())
  |-- etkilenen satır != istenen ---> rollback, Redis anahtarları compare-and-delete --> 409 (pg_conflict)
  |-- eşit ---> commit
  v
Redis TTL 605 sn (PG hold_expires_at = now()+600 sn; Redis PG'den önce bırakmasın)
```

Süre üç katmanlıdır: Redis TTL, PG `hold_expires_at` (lazy: süresi dolmuş HELD satır yeni hold'a açıktır) ve sweeper
(30 sn, ShedLock). Zaman otoritesi PostgreSQL `now()`'dır.

## Order state machine (geçişler CAS: `UPDATE ... WHERE status = beklenen`)

```
           +------------------ ödeme başarısız, süre kaldı -----------------+
           v                                                                |
 HELD ---------> PAYMENT_PENDING ---------> PAID  (bilet aynı transaction'da)
  |  |                  |
  |  +-> CANCELLED      +--- ödeme başarısız, süre bitti ---> EXPIRED
  +----> EXPIRED (sweeper / lazy)
```

`PAYMENT_PENDING` hold sayacını durdurur (para çekilmiş olabilir, sweeper dokunmaz). `EXPIRED` order için başarılı
ödeme gelirse koltuk satılmaz, `RefundRequested` üretilir.

## Ödeme

```
istemci --Idempotency-Key--> payment-service
  payments INSERT ... ON CONFLICT (idempotency_key) DO NOTHING   (aynı order'da tek aktif ödeme: kısmi UNIQUE)
  booking begin-payment (HELD -> PAYMENT_PENDING)
  sağlayıcı charge  --- timeout ---> PENDING kalır (başarısızlık değil)
                      \-- sonuç  --> webhook (HMAC, provider_event_id UNIQUE) ya da reconciliation (60 sn, 2 dk, 5 dk)
  PaymentSucceeded/Failed ---outbox---> Kafka payment-events ---> booking: PAID + bilet + OrderPaid (aynı transaction)
  30 dk sonra hâlâ belirsiz ---> UNKNOWN, manuel inceleme
```

## Waiting room

```
join (captcha) --ZADD NX--> queue:{e}      ilk pencere (dev 30 sn): skor rastgele (çekiliş), sonra geliş zamanı
poll  -> pencere sonrası ilk poll'da tek ZRANK, rank HMAC'li queueToken'a gömülür
         position = rank - served   (Redis'e her poll'da gidilmez, served 1 sn önbellekte)
admission controller (ShedLock, 1 sn): served'ı ilerletir, active:{e} ZSET tavanı (dev 200)
sıra gelince claim: accessToken (15 dk), kaçıran sona yazılır (claim penceresi 3 dk)
ödeme/iptal/süre dolumu (OrderPaid, HoldExpired, HoldReleased) -> aktif oturum serbest
tüm koltuklar SOLD (EventSoldOut) -> soldout:{e} -> status SOLD_OUT
redis-queue çökerse: fail-closed 503
```

## Asenkron akış (outbox)

```
iş transaction'ı: iş verisi + outbox satırı (aynı transaction)
OutboxPoller (@Scheduled, FOR UPDATE SKIP LOCKED, idempotent producer, key = aggregate_id) -> Kafka
tüketici (at-least-once): processed_messages (consumer, message_id) ile dedup, hata -> üstel bekleme -> .DLT
OrderPaid -> notification (bilet e-postası, mock gönderici)  invoice (sipariş başına tek fatura)  reporting (dakikalık satış)
```

## Hata davranışı (chaos senaryoları: `make chaos`)

| Arıza | Davranış |
|---|---|
| `redis-inventory` kaybı | PG'den `POST /internal/admin/rebuild-inventory` ile yeniden kurulur |
| ödeme sağlayıcı timeout, webhook kaybı | ödeme PENDING kalır, reconciliation sonucu bulur |
| e-posta sağlayıcı çöker | bilet DB'de durur, e-posta yeniden denemeyle gider |
| `booking-service` hold sırasında ölür | Redis geçici TTL (30 sn) yetim anahtarı temizler |
| `redis-queue` çöker | waiting room ve gateway 503 (fail-closed), dönünce devam |
| PostgreSQL yeniden başlar | bağlantı havuzları toparlanır |
| `discovery-server` durur | çalışan servisler ve gateway istemci cache'iyle yönlendirir |
| `config-server` durur | çalışanlar etkilenmez, yeniden başlayan fail-fast ile açılmaz |
