# Concert Ticketing Platform

50.000 koltuklu stadyum, satış 20:00'da açılır, 1 milyon kullanıcı aynı anda gelir. Aynı koltuk iki kişiye satılmaz.
Proje kuralları için `CLAUDE.md`, görev listesi için `TASKS.md`, ayrıntılı brief için `docs/brief.md`.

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
| edge (nginx, CDN emülasyonu) | `ctp-edge` | 8080 | `edge:80` | http://localhost:8080 |

Host portu doluysa `.env` içindeki `*_PORT` değişkenini değiştir.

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
