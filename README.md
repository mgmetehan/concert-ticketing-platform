# Concert Ticketing Platform

50.000 koltuklu stadyum, satış 20:00'da açılır, 1 milyon kullanıcı aynı anda gelir. Aynı koltuk iki kişiye satılmaz.
Proje kuralları için `CLAUDE.md`, görev listesi için `TASKS.md`, ayrıntılı brief için `docs/brief.md`.
Nereden başlayacağınızı bilmiyorsanız: `docs/reading-guide.md`.
Mimari: `docs/architecture.md`, kararlar: `docs/adr/`, işletim: `docs/runbook.md`, varsayımlar: `docs/ASSUMPTIONS.md`.

## Önkoşullar

- Java 21, Docker (Compose v2), `make`
- Gradle kurulumu gerekmez (`./gradlew` wrapper kullanılır)

## Başlatma

```bash
cp .env.example .env
docker compose up -d --wait          # altyapı + UI'lar, hepsi healthy olunca döner
make reset                           # her şeyi volume'larla siler
```

Sonraki adımlar (ilgili task'lar bitince çalışır): `make seed`, `make platform-up`, `make local-up`,
`make run SVC=booking-service`, `docker compose --profile apps up -d --build --wait`.

## Port haritası (host)

| Servis | Container adı | Host portu | Container-içi adres | UI / erişim |
|---|---|---|---|---|
| PostgreSQL 17 | `ctp-postgres` | 5432 | `postgres:5432` | Adminer: http://localhost:8081 |
| Redis (queue) | `ctp-redis-queue` | 6379 | `redis-queue:6379` | RedisInsight: http://localhost:5540 |
| Redis (inventory) | `ctp-redis-inventory` | 6380 | `redis-inventory:6379` | RedisInsight: http://localhost:5540 |
| Kafka 3.9 (KRaft) | `ctp-kafka` | 9094 (EXTERNAL) | `kafka:9092` (INTERNAL) | Kafka UI: http://localhost:8089 |
| Kafka init | `ctp-kafka-init` | none | none | topic oluşturur, biter |
| Kafka UI | `ctp-kafka-ui` | 8089 | `kafka-ui:8080` | http://localhost:8089 |
| RedisInsight | `ctp-redisinsight` | 5540 | `redisinsight:5540` | http://localhost:5540 |
| Adminer | `ctp-adminer` | 8081 | `adminer:8080` | http://localhost:8081 |
| edge (nginx, CDN emülasyonu; upstream `api-gateway:8100`) | `ctp-edge` | 8080 | `edge:80` | http://localhost:8080 |
| Prometheus (`--profile observability`) | `ctp-prometheus` | 9090 | `prometheus:9090` | http://localhost:9090 |
| Grafana (`--profile observability`) | `ctp-grafana` | 3000 | `grafana:3000` | http://localhost:3000 (admin / admin), dashboard "Weak Points" |
| config-server (`--profile apps`) | `ctp-config-server` | 8888 | `config-server:8888` | http://localhost:8888/application/default |
| discovery-server / Eureka (`--profile apps`) | `ctp-discovery-server` | 8761 | `discovery-server:8761` | http://localhost:8761 |
| api-gateway (`--profile apps`) | `ctp-api-gateway` | 8100 | `api-gateway:8100` | edge üzerinden: http://localhost:8080/api/... |
| queue-service (`--profile apps`) | `ctp-queue-service` | 8101 | `queue-service:8101` | `/internal/**` yalnızca doğrudan, `X-Internal-Token` ile |
| catalog-service (`--profile apps`) | `ctp-catalog-service` | 8102 | `catalog-service:8102` | |
| booking-service (`--profile apps`) | `ctp-booking-service` | 8103 | `booking-service:8103` | |
| payment-service (`--profile apps`) | `ctp-payment-service` | 8104 | `payment-service:8104` | |
| notification-service (`--profile apps`) | `ctp-notification-service` | 8105 | `notification-service:8105` | |
| invoice-service (`--profile apps`) | `ctp-invoice-service` | 8106 | `invoice-service:8106` | |
| reporting-service (`--profile apps`) | `ctp-reporting-service` | 8107 | `reporting-service:8107` | |

Host portu doluysa `.env` içindeki `*_PORT` değişkenini değiştir. Uygulama portlarının ayarı: `CONFIG_SERVER_PORT`, `DISCOVERY_PORT`,
`API_GATEWAY_PORT`, `QUEUE_SERVICE_PORT`, `CATALOG_SERVICE_PORT`, `BOOKING_SERVICE_PORT`, `PAYMENT_SERVICE_PORT`, `NOTIFICATION_SERVICE_PORT`,
`INVOICE_SERVICE_PORT`, `REPORTING_SERVICE_PORT`, `PROMETHEUS_PORT`, `GRAFANA_PORT`.

### Gözlem

```bash
docker compose --profile observability up -d --wait   # Prometheus (9090) ve Grafana (3000, admin / admin)
```

Prometheus uygulamaları Eureka'dan keşfeder (`/actuator/prometheus`; host'ta ya da container'da çalışsalar da), config-server ve discovery-server statiktir.
Grafana'da "Weak Points" dashboard'u hazır gelir: hold sonuçları, PostgreSQL CAS reddi, Redis Lua süresi, ödeme sağlayıcı süresi ve bekleyen ödemeler, admission controller ve kuyruk.
Ana metrikler: `hold_attempts_total{result}`, `hold_pg_conflict_total`, `redis_lua_hold_seconds`, `orders_by_status`, `payments_pending_older_than_5m`, `payment_provider_call_seconds`, `queue_active_sessions`, `queue_served`, `queue_poll_seconds`, `outbox_unpublished_count`.

### Uygulamaları container'da çalıştırma

```bash
docker compose --profile apps up -d --build --wait   # config-server + discovery-server önce, sonra tüm servisler (healthy olana kadar bekler)
make seed && make e2e                                # etkinliği seed et, edge (8080) üzerinden uçtan uca mutlu yol
```

Tüm uygulamalar tek `Dockerfile`'dan (`--build-arg MODULE=<modül>`) derlenir, `docker` Spring profiliyle container-içi adresleri kullanır.
Config Server `./config-repo` dizinini salt-okunur bağlar. Host'ta çalıştırmak için `make local-up`; bu durumda edge'i host'taki gateway'e
çevirmek için `EDGE_UPSTREAM=host.docker.internal:8100 docker compose up -d --force-recreate edge`.

### Yük testi

```bash
docker compose --profile apps up -d --wait
make load        # 2.000 koltuklu yeni etkinlik, 1.500 sanal kullanıcı, ardından make invariants
```

`make load` önce küçük bir ısınma turu (300 kullanıcı, 300 koltuk), sonra ölçüm turunu koşar. Ölçüm turunda herkes aynı anda gelir: `dev-token`, captcha'lı `join`, poll, doluluk bitmap'inden boş koltuk seçip `hold`, ödeme, `PAID`. Koltuklar bitince kuyruktakiler `SOLD_OUT` görür. Eşikler: 5xx oranı %1'in altında, hold p95 < 300 ms, `SOLD_OUT` görülmüş olmalı, satılan koltuk sayısı koltuk sayısını aşmamalı. Bitişte `make invariants` boş dönmelidir.
Ölçek `LOAD_VUS` ve `LOAD_SEATS` ile değişir. Brief'teki 5.000 sanal kullanıcı bu makinede (Docker VM 7,6 GB, 8 CPU) sığmadı, ayrıntı ve ölçümler `docs/ASSUMPTIONS.md` içinde (T32).

## Kimlik bilgileri (dev)

- PostgreSQL: `ticketing` / `ticketing`; veritabanları `booking_db`, `payment_db`, `notification_db`, `invoice_db`, `reporting_db`. Salt-okunur `catalog_ro` / `catalog_ro` (yalnızca `booking_db`).
- Adminer: System `PostgreSQL`, Server `postgres` (hazır gelir), kullanıcı `ticketing`, parola `ticketing`, veritabanı `booking_db`.
- Kafka: host'taki uygulama `localhost:9094`, container'daki uygulama `kafka:9092`. Kafka UI cluster adı `local`.

## RedisInsight bağlantıları

İlk açılışta bağlantıları elle ekle. RedisInsight aynı Docker ağında olduğu için **container-içi** adresler kullanılır (host portları değil):

| Ad | Host | Port |
|---|---|---|
| queue | `redis-queue` | `6379` |
| inventory | `redis-inventory` | `6379` |

## Healthcheck notları

Tüm servislerin healthcheck'i var. `kafka-init` tek seferlik iş olduğu için healthcheck taşımaz (`Exited (0)` normaldir).
RedisInsight healthcheck'i `localhost` yerine `127.0.0.1` kullanır (imajdaki `wget` `localhost`'u IPv6'ya çözüp bağlanamıyor).

## Sorun giderme

- `docker compose up` bekleyip zaman aşımına düşerse: `make logs` ve `docker compose ps -a`.
- Port çakışması: `.env` içinde ilgili `*_PORT` değerini değiştir.
- Postgres init script'leri yalnızca boş volume'da çalışır; değiştirdiysen `make reset`.
- Altyapı hazır mı: `make wait-infra`.
