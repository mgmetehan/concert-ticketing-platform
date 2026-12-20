# Okuma rehberi

Projeyi anlamak için önerilen sıra: önce ne yapıldığı ve neden, sonra aynı akışı kendi gözünüzle çalıştırmak, en son kodu okumak.

Vaktiniz azsa şu beş dosya projenin büyük kısmını anlatır: `CLAUDE.md` §4-§5, `booking-service/src/main/resources/db/migration/V1__init.sql`, `HoldServiceImpl`, `PaymentFinalizationServiceImpl`, `scripts/invariant-check.sql`. Sonra `make e2e` ve `make chaos` çıktısını izleyin.

## Aşama 1: Ne ve neden (yaklaşık 45 dk, sadece Markdown)

1. [README.md](../README.md): projeyi ayağa kaldırma, port haritası, yük testi.
2. [CLAUDE.md](../CLAUDE.md): projenin kuralları. Özellikle **§4 kritik kararlar**, **§5 invariant sorguları**, **§6 veri modeli**. Gerisi referanstır.
3. [architecture.md](architecture.md): ASCII diyagramlarla hold, state machine, ödeme, waiting room ve asenkron akış.
4. [adr/](adr/): 9 kısa karar kaydı (0001-0009). Her biri "neden böyle" sorusunu cevaplar.
5. [ASSUMPTIONS.md](ASSUMPTIONS.md): her task'ta verilen küçük kararlar, bulunan hatalar ve yük testi ölçümleri. Baştan sona okumak gerekmez, merak ettiğiniz konuyu `T<NN>` ile arayın.
6. [TASKS.md](../TASKS.md): task sırası. `git log --oneline` ile birlikte okunursa projenin hangi sırayla büyüdüğü görülür.

[brief.md](brief.md) orijinal brief'tir. CLAUDE.md okunduysa ilk turda atlanabilir.

## Aşama 2: Çalıştırıp görmek (yaklaşık 30 dk)

7. `docker compose --profile apps up -d --wait`, ardından `make seed`.
8. [api-flow.md](api-flow.md) ya da [postman/](../postman/) ile akışı elle yürütün: JWT, kuyruk, hold, ödeme, fatura.
9. [scripts/e2e-happy-path.sh](../scripts/e2e-happy-path.sh): aynı akışın otomatiği, adım adım okunabilir.
10. Grafana (http://localhost:3000, "Weak Points" dashboard'u, `--profile observability` gerekir), Eureka (8761), Kafka UI (8089).

## Aşama 3: Kod, çekirdekten dışa

### a) Ortak zemin: `common/`

- `api/ApiResponse`, `exception/`: hata sözleşmesi.
- `event/EventTypes`, `EventEnvelope`: Kafka olay sözleşmesi.
- `outbox/OutboxPoller`, `JdbcOutboxStore`, `KafkaErrorHandlers`.
- `security/TokenSigner`: kuyruk ve access token imzası.

### b) Projenin kalbi: `booking-service`

"Aynı koltuk iki kişiye satılmaz" kuralı burada korunur.

1. `src/main/resources/db/migration/V1__init.sql`: şema, CHECK ve UNIQUE kısıtları. Güvenceler önce buradadır.
2. `lua/try_hold.lua`, `repository/redis/RedisSeatInventoryRepository`: Redis katmanı.
3. `repository/EventSeatRepository`: PostgreSQL koşullu UPDATE'ler (son söz).
4. `service/HoldServiceImpl`, `SeatAllocationServiceImpl`, `HoldPersistenceServiceImpl`: iki katmanlı hold.
5. `service/OrderLifecycleServiceImpl`, `PaymentTransitionServiceImpl`, `PaymentFinalizationServiceImpl`: state machine, CAS geçişleri, ödeme sonucunun işlenmesi.
6. `job/HoldExpirySweeper`, `service/HoldSweepServiceImpl`, `InventoryReconcilerImpl`: süre dolumu ve Redis'i yeniden kurma.
7. `service/SoldOutServiceImpl`: sold-out sinyali.
8. Testler: `EventSeatCasIT`, `HoldApiIT`, `ExpiryVsPaymentRaceIT`. Eşzamanlılık kanıtları bunlardır.

### c) Ödeme: `payment-service`

`PaymentServiceImpl`, `PaymentResultServiceImpl`, `PaymentReconciliationServiceImpl`, `webhook/`, `provider/` (mock sağlayıcı). Timeout'un başarısızlık sayılmadığı yer burasıdır. Test: `ReconciliationIT`.

### d) Waiting room: `queue-service`

`lua/join.lua`, `admit.lua`, `claim.lua`, `repository/RedisQueueRepository`, `service/QueueServiceImpl`, `admission/AdmissionServiceImpl`. Testler: `QueueJoinIT`, `QueueStatusIT`, `AdmissionIT`.

### e) Giriş kapısı: `api-gateway`

Reactive, katman kuralları burada geçerli değildir. `filter/JwtAuthFilter`, `RateLimitFilter` (yük testinde bulunan bir hata burada düzeltildi), `CaptchaFilter`, `lua/token_bucket.lua`. Rotalar: [config-repo/api-gateway.yml](../config-repo/api-gateway.yml).

### f) Tüketici servisler

`notification-service`, `invoice-service`, `reporting-service`: hepsi `consumer/OrderEventsConsumer` → `service` → `repository` kalıbını izler. Biri anlaşılınca üçü de anlaşılır.

### g) `catalog-service`

`snapshot/AvailabilityCodec` (2 bit'lik doluluk bitmap'i) ve `AvailabilitySnapshotServiceImpl`.

### h) Platform

`config-server`, `discovery-server` ve [config-repo/](../config-repo/): önce ortak `application.yml`, sonra servise özgü dosyalar.

## Aşama 4: Altyapı ve script'ler

- [docker-compose.yml](../docker-compose.yml): profiller (`apps`, `observability`, `loadtest`) ve x-anchor'lar. [Dockerfile](../Dockerfile): tek dosya, `MODULE` argümanıyla her servisi derler.
- [Makefile](../Makefile): komut kısayolları. [scripts/invariant-check.sql](../scripts/invariant-check.sql): 5 değişmez kural sorgusu, projenin en önemli 30 satırından biri.
- [infra/edge/nginx.conf](../infra/edge/nginx.conf) (CDN rolü), [infra/prometheus](../infra/prometheus), [infra/grafana](../infra/grafana).
- [scripts/verify-edge.sh](../scripts/verify-edge.sh) (cache davranışı), [scripts/local-run.sh](../scripts/local-run.sh) (servisleri host'ta çalıştırma).

## Aşama 5: Arıza ve yük

- [scripts/chaos/_lib.sh](../scripts/chaos/_lib.sh), sonra `01` ile `08` arası senaryolar. Her biri bir arızayı gerçekten yaratıp sistemin davranışını doğrular, sonunda `make invariants` çalıştırır.
- [loadtest/load.js](../loadtest/load.js), [loadtest/seed-event.sql](../loadtest/seed-event.sql), [scripts/load.sh](../scripts/load.sh). Ölçümler ve 5.000 yerine neden 1.500 kullanıcı koşulduğu ASSUMPTIONS içinde (T32).
- [runbook.md](runbook.md): üç zayıf nokta için ilk müdahale. Önceki her şeyi bildiğinizi varsaydığı için en sona bırakın.

## Mülakat hazırlığı

Mülakat materyali `docs/` dışında, ayrı [interview/](../interview/README.md) klasöründedir: system design çalışması ([md](../interview/system-design-interview.md), [PDF](../interview/system-design-interview.pdf)) ve bu repodan çıkarılmış sorular ([interview-questions.md](../interview/interview-questions.md)).
