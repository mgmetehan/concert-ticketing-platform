# CLAUDE.md: Concert Ticketing Platform

Bu dosyayı her oturumun başında oku, ardından `TASKS.md` ve `docs/ASSUMPTIONS.md`. Ayrıntılı brief: `docs/brief.md`.

## 1. Proje özeti

50.000 koltuklu stadyum, satış 20:00'da açılır, 1 milyon kullanıcı aynı anda gelir. Kullanıcı koltuğunu kendi seçer (en fazla 4). Seçilen koltuk 10 dakika tutulur, ödeme gelmezse bırakılır. Ödeme dış servistedir. **Değişmez kural: aynı koltuk iki kişiye satılamaz.**

**Katman sorumluluğu:** Redis hızlı birinci filtredir. PostgreSQL son sözü söyler (`event_seats` koşullu UPDATE ve `tickets` UNIQUE). Redis'in kaybı veri kaybı değildir, PostgreSQL'den yeniden kurulur.

## 2. Stack

- Java 21, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1** (Gateway, OpenFeign), **Gradle multi-module, Groovy DSL** (`./gradlew`). Sürümler sabittir, değiştirme:
  ```groovy
  plugins {
      id 'org.springframework.boot' version '4.2.1' apply false
      id 'io.spring.dependency-management' version '1.1.7' apply false
  }
  ext { set('springCloudVersion', "2026.0.1") }
  // her Spring modülünde:
  // dependencyManagement { imports { mavenBom "org.springframework.cloud:spring-cloud-dependencies:${springCloudVersion}" } }
  ```
- **Boot 4 / Framework 7 notları:** starter'lar modülerdir (web için `spring-boot-starter-webmvc`, test starter'ları ayrıdır), Jackson 3 kullanılır (`tools.jackson.*`, annotation paketi `com.fasterxml.jackson.annotation` kalır), `@MockBean` yerine `@MockitoBean`, Hibernate 7. Artifact ve paket adından emin değilsen tahmin etme, resmi Boot 4 migration guide'a ve derleme hatasına göre düzelt. Bir kütüphane Boot 4 ile uyumsuzsa uyumlu sürümü seç, `docs/ASSUMPTIONS.md`'ye yaz.
- PostgreSQL 17 + Flyway, Spring Data JPA, HikariCP. Redis 7 (Lettuce, Lua), Kafka 3.9 (Spring Kafka), ShedLock (JDBC ve Redis).
- Virtual threads açık (MVC servislerinde). Testler: JUnit 5, AssertJ, Testcontainers (postgres, redis, kafka), Awaitility. Yük testi: k6. Gözlem: Micrometer, Prometheus, Grafana.
- Spring Cloud Config Server (`native` backend, `config-repo/`) ve Eureka (tek node) **vardır**: konfigürasyon merkezi, servisler Eureka adıyla bulunur (`lb://booking-service`, `@FeignClient(name = ...)`). Statik servis adresi yazma. Consul, Kubernetes discovery, Config Server Git backend'i ve Spring Cloud Bus **kullanılmaz** (config değişince servis yeniden başlatılır). Stack dışı bileşen (CDN, WAF/CAPTCHA, WebSocket/SSE) gerekçe olmadan eklenmez. CDN yerelde nginx `edge`, CAPTCHA `CaptchaVerifier` stub'ıdır. SSE/WebSocket kullanılmaz (polling).

## 3. Servisler

| Modül | Port | Sorumluluk | Veri |
|---|---|---|---|
| `config-server` | 8888 | `config-repo/` içeriğini sunar (native backend). Eureka'ya kayıt olmaz, kendinden config çekmez | none |
| `discovery-server` | 8761 | Eureka, tek node, dashboard `http://localhost:8761` | bellek |
| `api-gateway` | 8100 | JWT, rate limit, captcha, yönlendirme (reactive, katman kuralları burada geçerli değil) | `redis-queue` |
| `queue-service` | 8101 | waiting room, çekiliş, admission controller, access token | `redis-queue` |
| `catalog-service` | 8102 | etkinlik, seat map, doluluk snapshot'ı | `booking_db` (salt-okunur), `redis-inventory` (okuma) |
| `booking-service` | 8103 | hold, order state machine, bilet, sweeper, outbox | `booking_db`, `redis-inventory` |
| `payment-service` | 8104 | ödeme başlatma, webhook, reconciliation, iade, mock ödeme sağlayıcı | `payment_db` |
| `notification-service` | 8105 | bilet e-postası (mock gönderici) | `notification_db` |
| `invoice-service` | 8106 | fatura | `invoice_db` |
| `reporting-service` | 8107 | satış raporu | `reporting_db` |
| `common` | none | ortak DTO, event, exception, `TokenSigner`, `OutboxPoller` | none |

Gateway yönlendirmesi: `/api/{catalog|queue|booking|payments}/**` önek (2 segment) kesilerek ilgili servise gider. Hedefler Eureka adıyla çözülür (`lb://booking-service`), rotalar `config-repo/api-gateway.yml` içindedir. `/internal/**` uçları gateway ve edge'den **geçmez**, `X-Internal-Token` header'ı ile korunur. Kullanıcı kimliği gateway'den `X-User-Id` header'ı ile gelir.

Kafka topic'leri: `order-events` (key = `orderId`: `OrderPaid`, `HoldExpired`, `HoldReleased`, `RefundRequested`), `payment-events` (key = `orderId`: `PaymentSucceeded`, `PaymentFailed`), her biri için `.DLT`. Her olay `EventEnvelope` (eventId, type, occurredAt, payload) taşır, `eventId` tüketicide dedup anahtarıdır.

## 4. Kritik kararlar (değiştirme, ADR olmadan)

1. **Hold iki katmanlıdır.** (a) Redis Lua: tüm koltuk anahtarları boşsa hepsini `holdId` ile `PX` yazar, biri doluysa hiçbirini yazmaz. (b) PostgreSQL tek transaction'da koşullu UPDATE: `status='AVAILABLE' OR (status='HELD' AND hold_expires_at < now())`, etkilenen satır sayısı istenenle eşit değilse rollback. (c) PG commit'ten sonra Redis TTL'i uzatılır. PG hatasında Redis anahtarları compare-and-delete ile geri alınır.
2. **TTL değerleri:** hold süresi 600 sn. Redis geçici TTL 30 sn, PG commit sonrası 605 sn (Redis, PG'den önce bırakmasın). Zaman otoritesi PostgreSQL `now()`'dır. Üç katman: Redis TTL, PG `hold_expires_at` (lazy), sweeper (30 sn, ShedLock). Keyspace notification, Kafka delayed message, yalnızca `@Scheduled` bellek zamanlayıcısı **kullanılmaz**.
3. **Order state machine** (geçişler CAS ile, `UPDATE ... WHERE status = beklenen`):
   `HELD → PAYMENT_PENDING → PAID`, `HELD → EXPIRED`, `PAYMENT_PENDING → HELD` (ödeme başarısız ve süre kaldıysa), `PAYMENT_PENDING → EXPIRED` (ödeme başarısız ve süre bittiyse), `HELD → CANCELLED` (kullanıcı bıraktı). `PAYMENT_PENDING` hold sayacını durdurur, sweeper dokunmaz. Para çekilmiş olabilecek koltuk asla bırakılmaz (30 dk sınır, sonra ödeme `UNKNOWN`, manuel inceleme). `EXPIRED` order için başarılı ödeme gelirse koltuk satılmaz, `RefundRequested` üretilir.
4. **Ödeme idempotency:** istemci `Idempotency-Key` gönderir. `payments.idempotency_key` UNIQUE. Aynı order için yalnızca bir aktif ödeme (kısmi UNIQUE). **Timeout başarısızlık değildir:** ödeme `PENDING` kalır, reconciliation sağlayıcıya sorar (60 sn, 2 dk, 5 dk). Webhook HMAC imzalı, `provider_event_id` UNIQUE ile tekilleştirilir.
5. **Waiting room:** Redis ZSET `queue:{e}`. `ZADD NX` join'i idempotent yapar. İlk pencerede (dev 30 sn, prod 5 dk) skor rastgele (çekiliş), sonrası geliş zamanı. Pencere sonrası ilk poll'da tek `ZRANK`, rank HMAC imzalı `queueToken` içine gömülür. `position = rank - served`, Redis'e her poll'da gidilmez. `served` tek admission controller (ShedLock) tarafından ilerletilir, aktif oturum sayısı `active:{e}` ZSET ile tavanda tutulur (dev 200, prod hedefi 10.000). `accessToken` 15 dk geçerli. Claim penceresi 3 dk, kaçıran sona yazılır. **`redis-queue` çökerse fail-closed** (503), CAPTCHA sağlayıcısı çökerse fail-soft.
6. **Outbox:** olay iş verisiyle aynı transaction'da `outbox`'a yazılır. `@Scheduled` poller (`FOR UPDATE SKIP LOCKED`, idempotent producer, `key = aggregate_id`) Kafka'ya taşır. Debezium/CDC kullanılmaz. Tüketiciler at-least-once varsayar, `processed_messages (consumer, message_id)` ile dedup eder.
7. **Servis sınırı = transaction sınırı.** Servisler birbirinin veritabanına dokunmaz. İstisna: `catalog-service` `booking_db`'yi `catalog_ro` ile okur.
8. **İki Redis ayrıdır** (bulkhead): `redis-queue` ve `redis-inventory`. Multi-seat Lua tek `redis-inventory` primary üzerinde çalışır. Ölçek gerekirse `{event:section}` hash tag'li Cluster yoludur, bu bir ürün kuralı değişikliği gerektirir (ADR).
9. **Seat map:** statik geometri hash'li URL ve `immutable` cache. Doluluk, koltuk başına 2 bit'lik bitmap (12,5 KB), 1 sn'de bir snapshot, edge'de 2 sn micro-cache. Yaklaşık tazelik (1-3 sn) kabul edilir, bayat tıklama 409 alır.
10. **E-posta, fatura, rapor asenkrondur.** Bilet `PAID` transaction'ında yazılır, e-posta servisi çökse de bilet vardır. `email_dispatch.email_key = orderId:TICKET` UNIQUE, nadir çift e-posta kabul edilir (effectively-once).
11. **Hesap başına etkinlik başına en fazla 4 koltuk** (aktif ve ödenmiş order'lar dahil).
12. **Dış sistemler mock'tur, gerçek adaptör yazılmaz:** ödeme sağlayıcı (`PaymentProviderClient` → `MockPaymentProviderClient`), e-posta (`EmailSender` → `MockEmailSender`), IdP (`dev-token`), CAPTCHA (`CaptchaVerifier` stub'ı), CDN (nginx `edge`). İş mantığı yalnızca arayüze bağlıdır, mock sınıfına doğrudan referans vermez. Mock'lar `app.external.<ad>.mode=mock` (varsayılan) ve `app.mock.<ad>.*` ile ayarlanır, hata enjeksiyonu için kontrol uçları `/internal/mock/**` altındadır (gateway'den geçmez, `X-Internal-Token` ister). Mock, gerçek sağlayıcı gibi davranır: timeout olsa bile ödeme sağlayıcı tarafında gerçekleşmiş olabilir, webhook gecikebilir, kaybolabilir veya iki kez gelebilir.
13. **Platform: Config Server ve Eureka.** Açılış sırası `config-server` ve `discovery-server`, sonra diğerleri. İstemciler `spring.config.import=configserver:...` ve `fail-fast=true` ile açılır, yani config yoksa başlamaz. Modülün yerel `application.yml`'i yalnızca `spring.application.name`, config import ve retry taşır. **Tüm diğer ayarlar `config-repo/` içindedir** (`application.yml` ortak, `application-<profil>.yml` ortama özgü, `<modül>.yml` servise özgü), yeni `app.*` property'leri `config-repo/<modül>.yml`'e yazılır. Gizli değerler config-repo'ya girmez, `${ENV_ADI}` placeholder'ı kullanılır. Eureka dev'de self-preservation kapalı, lease 5/15 sn. Gateway ve Feign `lb://` / servis adı kullanır, internal çağrılar yine `X-Internal-Token` taşır. Testlerde config client ve Eureka kapalıdır (`application-test.yml`).

Sabit değerler: `app.hold.ttl-seconds=600`, `app.hold.redis-grace-seconds=5`, `app.hold.provisional-ttl-seconds=30`, `app.max-seats-per-order=4`, `app.queue.access-token-minutes=15`, `app.queue.claim-window-seconds=180`, `app.queue.active-cap=200` (prod 10000), `app.payment.unknown-after-minutes=30`.

## 5. Değişmez kurallar ve invariant sorguları

`scripts/invariant-check.sql` aşağıdaki 5 sorguyu çalıştırır. **Hiç satır dönmemelidir.** Her test ve chaos senaryosu sonunda `make invariants` koşulur.

```sql
-- 1. aynı koltuk iki bilette
select 'DUP_TICKET' as violation, event_id, seat_id, count(*) from tickets group by event_id, seat_id having count(*) > 1;

-- 2. SOLD koltuk biletsiz, ya da bilet var ama koltuk SOLD değil
select 'SOLD_NO_TICKET' as violation, es.event_id, es.seat_id, null::bigint from event_seats es
  left join tickets t on t.event_id = es.event_id and t.seat_id = es.seat_id
  where es.status = 'SOLD' and t.id is null
union all
select 'TICKET_NOT_SOLD', t.event_id, t.seat_id, null from tickets t
  join event_seats es on es.event_id = t.event_id and es.seat_id = t.seat_id
  where es.status <> 'SOLD';

-- 3. koltuk durumu ile order durumu uyumsuz
select 'SEAT_ORDER_MISMATCH' as violation, es.event_id, es.seat_id, es.order_id from event_seats es
  join orders o on o.id = es.order_id
  where (es.status = 'HELD' and o.status not in ('HELD', 'PAYMENT_PENDING'))
     or (es.status = 'SOLD' and o.status <> 'PAID');

-- 4. PAID order'da bilet sayısı koltuk sayısına eşit değil
select 'PAID_TICKET_COUNT' as violation, o.id, o.seat_count, count(t.id) from orders o
  left join tickets t on t.order_id = o.id
  where o.status = 'PAID' group by o.id, o.seat_count having count(t.id) <> o.seat_count;

-- 5. kullanıcı etkinlik başına 4 koltuğu aşmış
select 'USER_SEAT_LIMIT' as violation, user_id, event_id, sum(seat_count) from orders
  where status in ('HELD', 'PAYMENT_PENDING', 'PAID') group by user_id, event_id having sum(seat_count) > 4;
```

(Sorgular `booking_db` içindir. `union all` kullanan sorguda sütun sayısı ve tipleri eşit kalmalı.)

## 6. Veri modeli

Tipler PostgreSQL tipleridir. Tüm kimlikler `bigint generated by default as identity` (JPA `GenerationType.IDENTITY`), zamanlar `timestamptz`. Para `integer` kuruş (`*_cents`). Her tablo Flyway migration ile gelir. **Şemada olmayan kolon uydurma.**

**booking_db**
- `venues`: id PK, name varchar(200) not null, city varchar(100).
- `seats`: id PK, venue_id FK not null, section varchar(10) not null, row_no int not null, seat_no int not null. UNIQUE(venue_id, section, row_no, seat_no).
- `events`: id PK, venue_id FK not null, name varchar(200) not null, artist varchar(200), starts_at, sale_starts_at, map_version int not null default 1.
- `event_seats`: PK(event_id, seat_id) (JPA'da `@EmbeddedId`, IDENTITY kuralının tek istisnası), price_tier smallint, price_cents int not null, status varchar(12) not null CHECK in (AVAILABLE, HELD, SOLD), hold_expires_at null, order_id null FK. CHECK: AVAILABLE iken order_id ve hold_expires_at NULL, HELD iken ikisi de dolu, SOLD iken order_id dolu. Index: (order_id), kısmi (hold_expires_at) where status='HELD'. `event_id` ile partition (dev'de tek default partition).
- `orders`: id PK, event_id FK, user_id varchar(64) not null, status varchar(20) not null CHECK in (HELD, PAYMENT_PENDING, PAID, EXPIRED, CANCELLED), seat_count smallint not null CHECK 1..4, total_cents int not null, contact_email varchar(254), idempotency_key varchar(100) not null, hold_expires_at, created_at, updated_at. UNIQUE(user_id, idempotency_key). Kısmi UNIQUE(user_id, event_id) where status in (HELD, PAYMENT_PENDING).
- `tickets`: id PK, order_id FK, event_id, seat_id, user_id, qr_code varchar(64) not null UNIQUE, issued_at. **UNIQUE(event_id, seat_id)**.
- `outbox`: id PK, aggregate_type varchar(50), aggregate_id varchar(64), event_type varchar(50), payload jsonb, created_at, published_at null. Kısmi index where published_at is null.
- `processed_messages`: PK(consumer varchar(100), message_id varchar(100)), processed_at.
- `shedlock`: name varchar(64) PK, lock_until, locked_at, locked_by.

**payment_db**
- `payments`: id PK, order_id bigint not null, user_id, amount_cents, status varchar(12) CHECK in (INITIATED, PENDING, SUCCEEDED, FAILED, UNKNOWN, REFUNDED), idempotency_key varchar(100) not null UNIQUE, provider_ref varchar(100), created_at, updated_at. Kısmi UNIQUE(order_id) where status in (INITIATED, PENDING, SUCCEEDED).
- `payment_events`: id PK, payment_id FK, provider_event_id varchar(100) not null UNIQUE, type varchar(30), payload jsonb, received_at.
- `outbox`, `shedlock`: booking_db ile aynı yapı.

**notification_db:** `processed_messages`, `email_dispatch` (id PK, email_key varchar(100) UNIQUE, order_id, status varchar(10) in SENDING/SENT, updated_at), `mock_emails` (id PK, email_key varchar(100) not null, to_address varchar(254), subject varchar(200), body text, sent_at; UNIQUE yok, çift gönderim görünür olsun).
**invoice_db:** `processed_messages`, `invoices` (id PK, order_id UNIQUE, invoice_no bigint sequence, amount_cents, created_at).
**reporting_db:** `processed_messages`, `sales_by_minute` (PK(event_id, minute), orders_count, seats_count, revenue_cents).

**Redis anahtarları**
- `redis-inventory`: `seat:{eventId}:{seatId}` = `holdId` (TTL'li) veya `SOLD` (TTL'siz).
- `redis-queue`: `queue:{e}` ZSET, `served:{e}` sayaç, `active:{e}` ZSET (skor = bitiş zamanı), `rl:{kind}:{id}` rate limit, ShedLock anahtarları.

## 7. Katman ve kod standartları (MVC servisleri)

**Katmanlar:**
1. İstek/yanıt yalnızca `@RestController` içinde. Controller'da iş mantığı ve try-catch yok. Hata yönetimi `@RestControllerAdvice` + `@ExceptionHandler`.
2. İş mantığı `ServiceImpl` içinde, veri erişimi Repository üzerinden. Controller doğrudan Repository'ye, `ServiceImpl` doğrudan SQL/JPQL'e erişmez (query'ler Repository method'larında).
3. Katmanlar arası taşıma DTO ile. Entity controller'a sızmaz.
4. Kafka consumer, scheduled job ve webhook sınıfları controller gibi ince kalır, `Service`'i çağırır.
5. Redis erişimi (Lua dahil) ve outbox, `repository` altında kendi sınıflarındadır.

**Controller:** `@RestController`, sınıf seviyesinde `@RequestMapping("/api/...")` (servis içi yol, gateway öneki hariç), dönüş `ResponseEntity<ApiResponse>`. Global handler hata gövdesini `ApiResponse.error(...)` ile döner.

**Entity:** `@Getter @Setter @NoArgsConstructor`. **`@Data` yasak.** `@Id` + `@GeneratedValue(strategy = GenerationType.IDENTITY)`. İlişkiler `FetchType.LAZY`. Validation annotation'ları eklenir.

**Repository:** `JpaRepository<Entity, ID>` extend eden interface, `@Repository`. Custom query JPQL (koşullu UPDATE'ler `@Modifying @Query`). N+1 için `@EntityGraph`. Çok join'li sonuçlar DTO projection ile.

**Service:** `XService` interface + `XServiceImpl` (`@Service`). Constructor injection (`@RequiredArgsConstructor`), **field injection yasak**. Dönüş tipi DTO. Varlık kontrolünde `.orElseThrow(() -> new ...)`. Birden fazla yazma varsa `@Transactional`.

**DTO:** Java **class** (record değil). `@Getter`. Constructor'da null/blank doğrulaması. Jackson için `@JsonCreator` constructor.

**Genel:** SOLID, DRY, KISS, YAGNI, OWASP. Lombok doğru annotation doğru yerde. Log'a kişisel veri, token veya anahtar yazma. Gizli değerler yalnızca `.env` ve config'ten gelir, kodda sabit olmaz.

**Gateway** reactive olabilir, katman kuralları orada uygulanmaz. Yine de kural ihlalini gerekçeyle `docs/ASSUMPTIONS.md`'ye yaz.

## 8. Claude Code çalışma ilkeleri

1. **Kodlamadan önce düşün.** Varsayımını açıkça yaz. Birden fazla yorum varsa sessizce birini seçme, `docs/ASSUMPTIONS.md`'ye tek cümleyle ekle. Geri alınamaz veya veri kaybettiren bir adımda dur.
2. **Önce basit.** Task'ın istediğinden fazlasını yazma: spekülatif abstraction, kullanılmayan konfigürasyon, imkansız senaryo için error handling yok. 200 satır 50 olabiliyorsa yeniden yaz.
3. **Cerrahi değişiklik.** Yalnızca task'a bağlanabilen satırlara dokun. Komşu kodu "iyileştirme", mevcut stile uy. İlgisiz ölü kod görürsen `docs/ASSUMPTIONS.md` altındaki "Gözlemler" bölümüne yaz, silme. Kendi değişikliğinin yetim bıraktığı import ve method'u temizle.
4. **Hedef odaklı yürüt.** Bug için önce başarısız testi yaz, sonra geçir. Her task'ın Verify'ı geçmeden bitmiş sayma. Verify'ı geçirmek için testi gevşetme, testi değiştirmen gerekiyorsa nedenini commit mesajına yaz.
5. **Veri ve rakam uydurma.** README, ADR ve runbook'taki rakamlar bu dosyadaki sabitlerden veya ölçümünden gelir. Ölçmediğin değere "tahmin" yaz.
6. **Test piramidi.** İş kuralı için unit test (`*Test`), katman sınırı ve eşzamanlılık için Testcontainers'lı integration test (`*IT`). Eşzamanlılık testleri `ExecutorService` + `CountDownLatch` ile gerçek paralellik kurar, `Thread.sleep` yerine Awaitility kullanır. Testlerde saat gerekiyorsa `Clock` enjekte et, TTL testlerinde kısa süreli config kullan. Testler `@ActiveProfiles("test")` ile Config Server ve Eureka olmadan koşar, servisler arası çağrı testlerinde `spring.cloud.discovery.client.simple.instances.*` kullanılır.
7. **Commit:** task başına bir commit, mesaj `T<NN>: <başlık>`. Commit atmadan önce o task'ın Verify'ı ve `./gradlew build -x test` geçmeli.
8. **Dış HTTP çağrıları** (Feign): connect timeout 1 sn, read timeout 3 sn. Mock ödeme sağlayıcıda aynı davranış `PaymentProviderTimeoutException` ile modellenir. Timeout'u hata değil "belirsiz" olarak ele al (bkz. §4.4).

## 9. Komutlar

```bash
cp .env.example .env
docker compose up -d --wait                 # altyapı + UI'lar
docker compose --profile apps up -d --build --wait
docker compose --profile observability up -d --wait
make up | down | reset | ps | logs          # compose kısayolları
make wait-infra                             # PG, Redis x2, Kafka hazır olana kadar bekler
make run SVC=booking-service                # host'ta bir servis (önce wait-infra --platform)
make platform-up                            # config-server + discovery-server
make local-up | local-down | local-status   # platform + tüm uygulamalar host'ta, log'lar .run/
make psql                                   # booking_db'ye psql
make seed                                   # 50.000 koltuklu etkinlik
make build                                  # ./gradlew build -x test
make test                                   # ./gradlew test (unit + IT, Docker gerekir)
make invariants                             # scripts/invariant-check.sql, çıktı boş olmalı
make e2e                                    # scripts/e2e-happy-path.sh
make chaos                                  # scripts/chaos/*, her senaryo PASS
make load                                   # k6 yük testi
./gradlew :<modül>:test --tests '*<Sınıf>'   # tek test sınıfı
```

Ana adresler: Eureka http://localhost:8761, Config Server http://localhost:8888, edge http://localhost:8080, Kafka UI :8089, RedisInsight :5540, Adminer :8081, Prometheus :9090, Grafana :3000. Tam port haritası README'dedir.

## 10. Repo yerleşimi

```
.
├── CLAUDE.md  TASKS.md  README.md  Makefile  docker-compose.yml  .env.example
├── settings.gradle  build.gradle  gradlew  common/  config-server/  discovery-server/  config-repo/  api-gateway/  queue-service/  catalog-service/
├── booking-service/  payment-service/
├── notification-service/  invoice-service/  reporting-service/
├── infra/{postgres,kafka,edge,prometheus,grafana}/
├── scripts/{wait-for-infra.sh,invariant-check.sql,e2e-happy-path.sh,verify-edge.sh,check-readme-ports.sh,chaos/}
├── loadtest/  docs/{brief.md,architecture.md,ASSUMPTIONS.md,runbook.md,adr/}
```

Paket yapısı (her serviste): `com.concertticketing.<servis>.{controller,service,repository,entity,dto,config,job,consumer,outbox,provider}`.
