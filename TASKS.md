# TASKS

Sırayla ilerle, Verify geçmeden sonrakine geçme. Her task bitince checkbox'ı işaretle ve `T<NN>: <başlık>` ile commit at. Ayrıntılar: `docs/brief.md` §2.


Format: her task'ta **Amaç**, **Yapılacaklar**, **Dokunulacak**, **Verify** bulunur. Altyapı detayları Bölüm 3'te, kural ve kararlar Bölüm 4'tedir (`CLAUDE.md`). Test komutlarındaki `IT` sınıfları Testcontainers kullanır, Docker çalışıyor olmalıdır.

## Faz 0: İskelet ve yerel altyapı

- [x] **T00: Repo iskeleti ve proje hafızası**
- **Amaç:** Build edilebilir Gradle multi-module iskelet ve Claude Code'un oturumlar arası hafızası.
- **Yapılacaklar:**
  - Repo kökünde boş bir `config-repo/` klasörü aç (T05 doldurur). Brief'i `docs/brief.md` olarak kaydet. Bölüm 4'ü (dış çit hariç) `CLAUDE.md`, Bölüm 2'yi checkbox'lı `TASKS.md` olarak yaz.
  - Gradle (Groovy DSL): `settings.gradle`, kök `build.gradle`, Gradle Wrapper. Java 21 toolchain, Spring Boot plugin `4.2.1`, `ext { set('springCloudVersion', "2026.0.1") }` ve her Spring modülünde `dependencyManagement { imports { mavenBom "org.springframework.cloud:spring-cloud-dependencies:${springCloudVersion}" } }`. Lombok, UTF-8, `tasks.withType(Test) { useJUnitPlatform() }` (`*Test` ve `*IT` aynı `test` görevinde koşar). Tam pin CLAUDE.md §2'dedir.
  - Bir bağımlılık Boot 4.2.1 ile çözülmezse veya uyumsuzsa (ShedLock, Testcontainers, Awaitility vb.) çalışan en yakın uyumlu sürümü seç ve `docs/ASSUMPTIONS.md`'ye tek cümleyle yaz. Boot ve Cloud sürümlerini değiştirme.
  - Boş modüller: `common`, `config-server`, `discovery-server`, `api-gateway`, `queue-service`, `catalog-service`, `booking-service`, `payment-service`, `notification-service`, `invoice-service`, `reporting-service`.
  - Her uygulama modülüne `@SpringBootApplication` ve actuator health. `virtual threads` açık (`spring.threads.virtual.enabled=true`).
  - `.gitignore`, `.editorconfig`, `.env.example`, `docs/ASSUMPTIONS.md`.
- **Dokunulacak:** `settings.gradle`, kök `build.gradle`, her modülün `build.gradle` ve ana sınıfı, `CLAUDE.md`, `TASKS.md`, `docs/`.
- **Verify:** `./gradlew build -x test` başarılı. `CLAUDE.md`, `TASKS.md`, `docs/brief.md` mevcut. İlk commit mesajı `T00:` ile başlar.

- [x] **T01: Docker altyapı çekirdeği**
- **Amaç:** `docker compose up -d --wait` ile PostgreSQL, iki Redis ve Kafka ayağa kalksın.
- **Yapılacaklar:** Bölüm 3'teki tabloya göre `postgres`, `redis-queue`, `redis-inventory`, `kafka` (KRaft), `kafka-init` servislerini yaz. Her servise healthcheck ekle, `depends_on` için `service_healthy` ve `service_completed_successfully` kullan. `.env` değişkenlerini kullan. PostgreSQL init script'i 5 veritabanı ve `catalog_ro` kullanıcısını oluştursun. `kafka-init` topic'leri oluştursun.
- **Dokunulacak:** `docker-compose.yml`, `.env.example`, `infra/postgres/init/01-create-databases.sql`, `infra/kafka/create-topics.sh`.
- **Verify:**
  - `docker compose up -d --wait` exit code 0 ve `docker compose ps` tüm servisleri `healthy` gösterir.
  - `docker exec ctp-postgres psql -U ticketing -lqt` çıktısında `booking_db`, `payment_db`, `notification_db`, `invoice_db`, `reporting_db` var.
  - `docker exec ctp-redis-queue redis-cli ping` ve `docker exec ctp-redis-inventory redis-cli ping` `PONG` döner.
  - `docker exec ctp-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list` çıktısında `order-events`, `payment-events`, `order-events.DLT`, `payment-events.DLT` var.

- [x] **T02: İzleme UI'ları**
- **Amaç:** Her altyapı bileşeni için izlenebilir bir UI.
- **Yapılacaklar:** `kafka-ui`, `redisinsight`, `adminer` servislerini ekle. Kafka UI'ı `local` cluster'ına bağla. Healthcheck koyulabilen servislere koy, koyulamayanlara (imajda araç yoksa) not düş.
- **Dokunulacak:** `docker-compose.yml`.
- **Verify:** `curl -s -o /dev/null -w "%{http_code}"` ile `localhost:8089`, `localhost:5540`, `localhost:8081` adreslerinin hepsi `200` döner. `curl -s localhost:8089/api/clusters` cluster'ı `online` gösterir.

- [x] **T03: Makefile, bekleme script'i ve README**
- **Amaç:** Tek komutla başlatma ve port haritasının belgelenmesi.
- **Yapılacaklar:**
  - Makefile hedefleri: `up`, `down`, `reset` (volume'larla birlikte siler), `ps`, `logs`, `wait-infra`, `psql`, `build`, `test`, `seed`, `invariants`, `e2e`, `chaos`, `load` ve `run SVC=<modül>` (önce `wait-infra` çalıştırır, sonra `./gradlew :<modül>:bootRun --args='--spring.profiles.active=local'`; böylece host'ta koşan uygulama altyapı hazır olmadan başlamaz).
  - `scripts/wait-for-infra.sh`: PostgreSQL, iki Redis ve Kafka hazır olana kadar bekler, 120 sn'de zaman aşımına düşer.
  - README: önkoşullar, `docker compose up -d --wait` adımları, port haritası tablosu, her UI'ın adresi, RedisInsight'a bağlantı eklerken kullanılacak container-içi host:port bilgisi, kimlik bilgileri, sorun giderme.
  - `scripts/check-readme-ports.sh`: `docker-compose.yml`'deki her host portunun README'de geçtiğini doğrular.
- **Dokunulacak:** `Makefile`, `scripts/`, `README.md`.
- **Verify:** `make reset && make up` exit 0. `make wait-infra` exit 0. `scripts/check-readme-ports.sh` exit 0.

## Faz 1: Ortak modül, platform (Config Server, Eureka) ve katalog

- [ ] **T04: `common` modülü**
- **Amaç:** Servisler arası ortak sözleşmeler.
- **Yapılacaklar:** `ApiResponse`, `ErrorCode`, `BusinessException` ailesi (`ConflictException`, `GoneException`, `ValidationException`, `UnauthorizedException`), otomatik yapılandırılan `GlobalExceptionHandler` (`@RestControllerAdvice`), `IdempotencyHeaders` sabitleri, event sözleşmeleri (`EventEnvelope`, `OrderPaidEvent`, `HoldExpiredEvent`, `HoldReleasedEvent`, `PaymentSucceededEvent`, `PaymentFailedEvent`, `RefundRequestedEvent`), `TokenSigner` (HMAC-SHA256, `kid` ile anahtar döndürme, expiry), `OutboxPoller` için `OutboxStore` arayüzü.
- **Dokunulacak:** `common/`.
- **Verify:** `./gradlew :common:test`. Testler: `TokenSigner` geçerli, bozuk imza, süresi dolmuş ve eski `kid` durumlarını doğrular. Handler her exception türünü beklenen HTTP koduna (409, 410, 422, 401) çevirir.

- [ ] **T05: `config-server` ve `config-repo`**
- **Amaç:** Tüm servislerin konfigürasyonunu merkezi, sürümlenebilir bir yerden sunmak.
- **Yapılacaklar:**
  - `config-server` modülü (port 8888): `spring-cloud-config-server`, `native` profile, `spring.cloud.config.server.native.search-locations=file:${CONFIG_REPO_PATH:../config-repo}`. Kendi ayarları yerel `application.yml`'dedir: kendinden config çekmez, Eureka'ya kayıt olmaz. Actuator health açık. Git backend, Vault ve Spring Cloud Bus **yok**: config değişince istemci yeniden başlatılır.
  - Repo kökünde `config-repo/`: `application.yml` (ortak: actuator ve metrik ayarları, `spring.threads.virtual.enabled=true`, Eureka istemci ayarları), `application-local.yml` (`localhost` adresleri: PostgreSQL 5432, Redis 6379 ve 6380, Kafka 9094, Eureka `http://localhost:8761/eureka`), `application-docker.yml` (container-içi adresler: `postgres`, `redis-queue`, `redis-inventory`, `kafka:9092`, `http://discovery-server:8761/eureka`), her modül için `<modül>.yml` (port, veritabanı adı, servise özel `app.*` değerleri).
  - Gizli değerler (HMAC anahtarı, `X-Internal-Token`, veritabanı parolası) config-repo'ya **yazılmaz**. Dosyada `${APP_INTERNAL_TOKEN}` gibi placeholder durur, istemci bunu `.env` veya ortam değişkeninden çözer. `.env.example` güncellenir.
  - Kural (CLAUDE.md §4.13): bundan sonra eklenen her `app.*` property'sinin değeri `config-repo/<modül>.yml` içine yazılır, modülün yerel `application.yml`'ine değil.
- **Dokunulacak:** `config-server/`, `config-repo/`, `.env.example`, `scripts/check-config-repo.sh`.
- **Verify:** `./gradlew :config-server:test --tests '*ConfigServerIT'`. Test: `/booking-service/local` yanıtı `server.port` ve `spring.datasource.url` içerir, `/application/docker` yanıtı container-içi PostgreSQL adresini içerir, placeholder'lar çözülmeden döner. `scripts/check-config-repo.sh` exit 0: `password`, `secret`, `token`, `key` içeren her anahtarın değeri `${...}` biçimindedir.

- [ ] **T06: `discovery-server` (Eureka)**
- **Amaç:** Servis kaydı ve adla keşif.
- **Yapılacaklar:**
  - `discovery-server` modülü (port 8761): `spring-cloud-starter-netflix-eureka-server`, tek node standalone (`register-with-eureka=false`, `fetch-registry=false`), kendi yerel `application.yml`'i (config-server'dan çekmez). Dev ayarları: `eureka.server.enable-self-preservation=false`, `eviction-interval-timer-in-ms=5000`, `response-cache-update-interval-ms=3000`. Dashboard: http://localhost:8761.
  - `config-repo/application.yml` içine istemci varsayılanları: `eureka.instance.prefer-ip-address=true`, `lease-renewal-interval-in-seconds=5`, `lease-expiration-duration-in-seconds=15`; `defaultZone` profile dosyalarında (T05).
  - Servis adı = modül adı = `spring.application.name` (`booking-service` gibi). Servisler birbirini yalnızca bu adla bulur.
- **Dokunulacak:** `discovery-server/`, `config-repo/application.yml`.
- **Verify:** `./gradlew :discovery-server:test --tests '*DiscoveryServerIT'`: context ayağa kalkar, `GET /eureka/apps` 200 döner ve `Accept: application/json` ile JSON verir.

- [ ] **T07: Servislerin Config ve Eureka istemcisi olması, yerel çalıştırma**
- **Amaç:** Her uygulama modülü config'i Config Server'dan alsın, Eureka'ya kaydolsun. Testler bu ikisinden bağımsız kalsın.
- **Yapılacaklar:**
  - Tüm uygulama modüllerine `spring-cloud-starter-config`, `spring-cloud-starter-netflix-eureka-client`, `spring-cloud-starter-loadbalancer` (gateway dahil) bağımlılıkları. Modülün yerel `application.yml`'i yalnızca şunları taşır: `spring.application.name`, `spring.config.import=configserver:${CONFIG_SERVER_URL:http://localhost:8888}`, `spring.cloud.config.fail-fast=true` ve retry ayarı (5 deneme, 1 sn başlangıç, 2x). Retry için gereken bağımlılığı ekle. Config Server yokken uygulamanın hata ile çıkması beklenen davranıştır.
  - `src/test/resources/application-test.yml` her modülde: `spring.cloud.config.enabled=false`, `spring.config.import` boş bırakılır (yerel `application.yml`'deki değeri ezer), `eureka.client.enabled=false`, servisler arası çağrı gerekiyorsa `spring.cloud.discovery.client.simple.instances.<servis-adı>[0].uri=...`. Testlerin ihtiyaç duyduğu değerler test config'inden veya Testcontainers `@DynamicPropertySource`'tan gelir.
  - `scripts/local-run.sh start|stop|status <modül...>`: modülleri arka planda `./gradlew :<modül>:bootRun` ile başlatır, pid ve log'ları `.run/` altına yazar. Sıra: `config-server` (health bekler), `discovery-server` (health bekler), diğerleri. `scripts/wait-for-infra.sh`'a `--platform` bayrağı ekle (`localhost:8888` ve `localhost:8761` health).
  - Makefile: `platform-up` (config-server + discovery-server), `local-up` (platform + tüm uygulamalar), `local-down`, `local-status`. `run SVC=` platform modülü değilse `wait-for-infra.sh --platform` ile bekler.
  - `scripts/verify-platform.sh` yaz.
- **Dokunulacak:** her uygulama modülünün `build.gradle`, yerel `application.yml` ve `src/test/resources/application-test.yml`, `scripts/`, `Makefile`, `config-repo/`.
- **Verify:** `./gradlew test` hâlâ geçer (testler Config Server ve Eureka olmadan koşar). `scripts/verify-platform.sh` exit 0: config-server, discovery-server, `catalog-service` ve `booking-service` başlatılır. 60 sn içinde `curl -s -H 'Accept: application/json' localhost:8761/eureka/apps` iki servisi de `UP` gösterir. `curl -s localhost:8888/booking-service/local` içinde `8103` portu vardır. Config Server durdurulunca `./gradlew :booking-service:bootRun` 30 sn içinde fail-fast hatasıyla çıkar. Sonunda hepsi durdurulur.

- [ ] **T08: `booking_db` şeması ve constraint testleri**
- **Amaç:** Değişmez kuralı veritabanına gömmek.
- **Yapılacaklar:** Flyway `V1`: `venues`, `seats`, `events`, `event_seats`, `orders`, `tickets`, `outbox`, `processed_messages`, `shedlock` (şema `CLAUDE.md` §6'dadır). JPA entity ve repository'leri standartlara göre yaz. `orders.contact_email` kolonunu ekle. `event_seats` için `event_id` ile partition kullan, dev'de tek default partition yeterlidir.
- **Dokunulacak:** `booking-service/src/main/resources/db/migration/`, `booking-service/.../entity`, `.../repository`.
- **Verify:** `./gradlew :booking-service:test --tests '*SchemaConstraintsIT'`. Testler: (1) aynı `(event_id, seat_id)` için ikinci `tickets` insert'i ihlal verir. (2) kullanıcı başına ikinci aktif (`HELD`, `PAYMENT_PENDING`) order ihlal verir. (3) `status='AVAILABLE'` iken `order_id` dolu olması `CHECK` ihlali verir. (4) tekrarlanan `idempotency_key` ihlal verir.

- [ ] **T09: Seed verisi**
- **Amaç:** 50.000 koltuklu gerçekçi etkinlik verisi.
- **Yapılacaklar:** `local` profilinde idempotent `SeedRunner`: 1 venue, 50.000 koltuk (50 section × 20 sıra × 50 koltuk), 5 fiyat kademesi, 1 etkinlik. `event_seats` tek `INSERT ... SELECT generate_series` ile yazılır. `seed.event.seat-count` ve `seed.event.sale-starts-at` property'leri test ve demo için küçük/yakın etkinlik üretir. `make seed` hedefini bağla.
- **Dokunulacak:** `booking-service/.../seed`, `Makefile`.
- **Verify:** `make seed` sonrası `make psql` içinde `select count(*) from event_seats where event_id=1` = 50000. Ikinci çalıştırma sayıyı değiştirmez. Seed 30 sn'den kısa sürer.

- [ ] **T10: `catalog-service`**
- **Amaç:** Statik içeriğin CDN'e uygun servis edilmesi.
- **Yapılacaklar:** `GET /events/{id}` (sanatçı bilgisi), `GET /events/{id}/seatmap?v={mapVersion}` (statik geometri JSON'u). Seatmap yanıtı `ETag` ve `Cache-Control: public, max-age=31536000, immutable` taşır. Servis `booking_db`'yi yalnızca `catalog_ro` kullanıcısıyla okur (prod'da read replica).
- **Dokunulacak:** `catalog-service/`.
- **Verify:** `./gradlew :catalog-service:test`. IT: seatmap yanıtı 50.000 koltuk içerir, header'larda `immutable` vardır, `catalog_ro` ile yazma denemesi başarısız olur.

- [ ] **T11: `edge` (CDN emülasyonu)**
- **Amaç:** Statik içeriğin origin'e inmemesi.
- **Yapılacaklar:** `edge` adında nginx container'ı (host portu 8080). `proxy_cache` ile `Cache-Control` değerine uyar, `proxy_cache_lock on`, `X-Cache-Status` header'ı ekler. `/api/queue/**`, `/api/booking/**`, `/api/payments/**` cache'lenmez. Şimdilik upstream `catalog-service`. `scripts/verify-edge.sh` yaz.
- **Dokunulacak:** `docker-compose.yml`, `infra/edge/nginx.conf`, `scripts/verify-edge.sh`.
- **Verify:** `scripts/verify-edge.sh` exit 0: aynı seatmap isteği önce `MISS`, sonra `HIT` döner. README port tablosu `scripts/check-readme-ports.sh` ile hâlâ tutarlıdır.

## Faz 2: Çekirdek, koltuk hold'u

- [ ] **T12: Redis envanter katmanı (Lua)**
- **Amaç:** Atomik, all-or-nothing hold.
- **Yapılacaklar:** `RedisSeatInventoryRepository` (`redis-inventory`'ye bağlı). Lua script'leri `src/main/resources/lua/` altında: `try_hold` (tüm anahtarları kontrol et, hepsi boşsa hepsini `holdId` ile `PX` yazar, biri doluysa hiç yazmaz ve çakışan `seatId` listesini döner, aynı `holdId` tekrarında OK döner), `confirm_hold` (TTL'i uzatır), `release` (yalnızca değeri `holdId` ise siler), `mark_sold` (TTL'siz `SOLD`). Anahtar: `seat:{eventId}:{seatId}`.
- **Dokunulacak:** `booking-service/.../repository/redis`, `.../resources/lua`.
- **Verify:** `./gradlew :booking-service:test --tests '*RedisSeatInventoryIT'`. Testler: (a) 4 koltuktan biri doluysa hiçbiri yazılmaz. (b) aynı `holdId` tekrar OK. (c) `release` yalnızca sahibi için çalışır. (d) TTL milisaniye hassasiyetiyle ayarlanır. (e) 200 thread aynı koltuğa denerse tam 1 kazanan çıkar.

- [ ] **T13: PostgreSQL CAS katmanı**
- **Amaç:** Son söz sahibi katmanın koşullu güncellemesi.
- **Yapılacaklar:** `EventSeatRepository` içinde `@Modifying @Query` ile `holdSeats` (koşul: `AVAILABLE` veya süresi dolmuş `HELD`), `markSold`, `releaseByOrder`. Etkilenen satır sayısı istenen sayıya eşit değilse servis transaction'ı rollback eder.
- **Dokunulacak:** `booking-service/.../repository/EventSeatRepository.java`, `.../service`.
- **Verify:** `./gradlew :booking-service:test --tests '*EventSeatCasIT'`. Testler: 100 thread aynı koltuğa yalnızca PostgreSQL ile denerse 1 kazanan çıkar. Süresi dolmuş hold yeniden alınabilir. 4 koltuktan birinde çakışma olursa dördünde de değişiklik olmaz.

- [ ] **T14: Hold API**
- **Amaç:** İki katmanı birleştiren hold akışı.
- **Yapılacaklar:**
  - `POST /events/{eventId}/holds` (gövde: `seatIds`, 1-4), `DELETE /orders/{orderId}/holds`, `GET /orders/{orderId}`.
  - Akış: doğrulama, `Idempotency-Key` ile mevcut order kontrolü, Redis `try_hold` (30 sn geçici TTL), tek PostgreSQL transaction'da order `HELD` ve `holdSeats` CAS, Redis `confirm_hold` (605 sn). PostgreSQL hatasında Redis anahtarları `release` ile geri alınır.
  - Hata kodları: çakışmada 409 ve `unavailableSeatIds`, 4'ten fazlada 422, süresi dolmuşta 410.
  - Kimlik şimdilik `X-User-Id` header'ından gelir (`app.security.access-token.enabled=false`). T24 ve T25 bunu değiştirir.
  - `DELETE` hold'u bırakır ve outbox'a `HoldReleased` yazar.
- **Dokunulacak:** `booking-service/.../controller`, `.../service`, `.../dto`.
- **Verify:** `./gradlew :booking-service:test --tests '*HoldApiIT'`. Testler: all-or-nothing (4 koltuktan biri alınamıyorsa diğer üçü tutulmaz), aynı `Idempotency-Key` ile tekrar aynı `orderId`'yi döner, PostgreSQL hatası enjekte edildiğinde Redis anahtarları temizlenir, geçici TTL (testte 2 sn) dolunca yetim anahtar kalkar, 100 kullanıcı 200 koltukta çakışan seçimlerle yarışırken hiçbir koltuk iki aktif order'da bulunmaz.

- [ ] **T15: Sweeper ve Redis yeniden inşası**
- **Amaç:** Süresi dolan hold'ların bırakılması ve Redis kaybından kurtulma.
- **Yapılacaklar:**
  - `HoldExpirySweeper` (`@Scheduled` 30 sn, ShedLock JDBC): süresi dolmuş `HELD` order'ları `EXPIRED` yapar, koltukları serbest bırakır, outbox'a `HoldExpired` yazar. `PAYMENT_PENDING` order'lara dokunmaz.
  - `InventoryReconciler`: açılışta ve `POST /internal/admin/rebuild-inventory` ile `redis-inventory` anahtarlarını PostgreSQL'den yeniden yazar (`HELD` için kalan süreyle, `SOLD` kalıcı).
- **Dokunulacak:** `booking-service/.../job`, `.../service`, `.../controller/internal`.
- **Verify:** `./gradlew :booking-service:test --tests '*SweeperIT' --tests '*InventoryRebuildIT'`. Testler: süresi dolan order `EXPIRED` olur ve koltuk yeniden satılabilir. `redis-inventory` `FLUSHALL` sonrası rebuild hold ve satılmış koltukları geri getirir. Sweeper `PAYMENT_PENDING` order'ı değiştirmez.

- [ ] **T16: Doluluk snapshot'ı**
- **Amaç:** Haritanın ucuz ve tutarlı doluluk bilgisi.
- **Yapılacaklar:** `catalog-service` içinde her saniye `redis-inventory` anahtarlarını pipeline'lı `MGET` ile (50.000 anahtar, 5 batch) okuyup koltuk başına 2 bit (0 boş, 1 tutuluyor, 2 satıldı) kodlayan snapshot job'u. `GET /events/{id}/availability` snapshot'ı bellekten gzip'li döner. Header'lar: `X-Snapshot-Version`, `X-Generated-At`, `Cache-Control: public, max-age=2`. Edge'de `/availability` için 2 sn micro-cache ekle.
- **Dokunulacak:** `catalog-service/.../snapshot`, `infra/edge/nginx.conf`.
- **Verify:** `./gradlew :catalog-service:test --tests '*AvailabilitySnapshotIT'`. Encode/decode round-trip doğru. Hold ve satış sonrası ilgili bitler değişir. `scripts/verify-edge.sh` `/availability` için 2 sn içinde `HIT`, 3 sn sonra yeniden `MISS` veya `EXPIRED` görür.

## Faz 3: Ödeme

- [ ] **T17: Mock ödeme sağlayıcısı (`payment-service` içinde)**
- **Amaç:** Dış ödeme servisini, gerçek bir adaptör yazmadan hata senaryolarıyla taklit etmek.
- **Yapılacaklar:**
  - `payment-service` içinde `PaymentProviderClient` arayüzü (`charge(idempotencyKey, amountCents)`, `getStatus(providerRef)`, `refund(providerRef)`) ve `PaymentProviderTimeoutException`. Gerçek HTTP adaptörü **yazılmaz**. `app.external.payment.mode=mock` tek uygulanan moddur ve varsayılandır.
  - `MockPaymentProviderClient` (`provider/mock` paketi, bellek içi `ConcurrentHashMap`): `charge` aynı `idempotencyKey` için aynı `providerRef`'i döner. Başarılı ödemeden `webhookDelayMs` sonra payment-service'in kendi `POST /webhooks/payments` adresine HMAC imzalı callback gönderir (loopback HTTP çağrısı, gerçek webhook yolu çalışsın).
  - Davranış ayarları `app.mock.payment.*` (çalışırken `POST /internal/mock/payment/config` ile değişir): `latencyMs`, `failRate`, `timeoutRate`, `dropWebhookRate`, `duplicateWebhookRate`, `webhookDelayMs`. `GET /internal/mock/payment/stats` çağrı sayaçlarını döner. İki endpoint yalnızca `mock` modunda vardır ve `X-Internal-Token` ister.
  - `timeoutRate`: mock ödemeyi sağlayıcı tarafında **gerçekleştirir** (webhook planlanır) ama çağırana `PaymentProviderTimeoutException` fırlatır. "Timeout ≠ failure" davranışı böyle gerçekçi kalır.
- **Dokunulacak:** `payment-service/.../provider`, `.../provider/mock`, `.../controller/internal`.
- **Verify:** `./gradlew :payment-service:test --tests '*MockPaymentProviderTest'`. Testler: aynı `idempotencyKey` ikinci kez yeni ödeme yaratmaz. `dropWebhookRate=1` iken callback gelmez ama `getStatus` sonucu döner. `duplicateWebhookRate=1` iken callback iki kez gider. `timeoutRate=1` iken çağıran timeout görür ama `getStatus` `SUCCEEDED` döner.

- [ ] **T18: Ödeme başlatma**
- **Amaç:** Çift tıklamaya dayanıklı ödeme başlangıcı.
- **Yapılacaklar:** `payment_db` Flyway: `payments`, `payment_events`, `outbox`, `shedlock`. `POST /orders/{orderId}/payments` (`Idempotency-Key` zorunlu, 202 döner). Akış: `payments` tablosuna `INSERT ... ON CONFLICT DO NOTHING`, çakışmada kayıtlı durumu döner. Yeni insert ise OpenFeign ile (`@FeignClient(name = "booking-service")`, Eureka adıyla, statik URL yok) `booking-service` `POST /internal/orders/{id}/begin-payment` çağrılır (CAS `HELD → PAYMENT_PENDING`, süresi dolmuşsa 410). Ardından `PaymentProviderClient.charge` aynı idempotency key'iyle çağrılır. Timeout olursa ödeme `PENDING` kalır, yeni ödeme başlatılmaz. `booking-service` tarafında `begin-payment` endpoint'i `X-Internal-Token` ile korunur.
- **Dokunulacak:** `payment-service/`, `booking-service/.../controller/internal`.
- **Verify:** `./gradlew :payment-service:test --tests '*PaymentInitiationIT'`. Testler: aynı key iki istek mock sağlayıcıya 1 çağrı yapar (`/internal/mock/payment/stats`). Farklı key ile aynı order için ikinci ödeme kurulamaz ve mevcut ödeme döner. Süresi dolmuş order 410 alır ve mock sağlayıcı hiç çağrılmaz. Mock timeout verirse ödeme `PENDING` kalır.

- [ ] **T19: Outbox poller**
- **Amaç:** Olayların kaybolmadan Kafka'ya taşınması.
- **Yapılacaklar:** `common` içinde `OutboxPoller` (`@Scheduled` 200 ms): `SELECT ... FOR UPDATE SKIP LOCKED LIMIT 100`, idempotent Kafka producer (`acks=all`), `key = aggregate_id`, başarıda `published_at` yazar. `booking-service` ve `payment-service` kendi `OutboxStore` uygulamalarını yazar. Yayınlanmamış satır sayısı için metrik ekle.
- **Dokunulacak:** `common/.../outbox`, `booking-service/.../outbox`, `payment-service/.../outbox`.
- **Verify:** `./gradlew :booking-service:test --tests '*OutboxPollerIT'`. Testler: 2 poller aynı anda 1.000 satırı işler, hepsinin `published_at` değeri dolar ve Kafka'da her mesaj en az bir kez bulunur. Producer'ın ortasında çökme simülasyonunda mesaj kaybolmaz (tekrar olabilir).

- [ ] **T20: Webhook ve `PAID` sonlandırması**
- **Amaç:** Ödeme sonucunun bilete dönüşmesi.
- **Yapılacaklar:**
  - `payment-service`: `POST /webhooks/payments` (HMAC doğrulaması, `provider_event_id` UNIQUE ile tekrar eleme), ödemeyi `SUCCEEDED` veya `FAILED` yapar, outbox'a `PaymentSucceeded` veya `PaymentFailed` yazar (`payment-events` topic'i).
  - `booking-service`: `PaymentResultConsumer` tek transaction'da: order `PAID`, `event_seats` `SOLD`, `tickets` (benzersiz `qr_code`), outbox `OrderPaid`, `processed_messages` kaydı. Ardından Redis `mark_sold`.
  - `PaymentFailed` gelirse süre kaldıysa order `HELD`'e döner, kalmadıysa `EXPIRED` olur.
  - Order `EXPIRED` iken başarı gelirse outbox'a `RefundRequested` yazılır, koltuk satılmaz. `payment-service` bu olayı tüketip `PaymentProviderClient.refund` çağırır.
- **Dokunulacak:** `payment-service/.../webhook`, `booking-service/.../consumer`, `.../service`.
- **Verify:** `./gradlew :booking-service:test --tests '*PaymentFinalizationIT'`. Testler: başarılı ödeme sonrası order `PAID`, `tickets` sayısı koltuk sayısına eşit, koltuklar `SOLD`. Aynı webhook veya aynı Kafka mesajı iki kez gelirse tek bilet seti oluşur. Geçersiz imza 401 döner. `EXPIRED` order için gelen başarı iade olayı üretir ve koltuk satılmaz.

- [ ] **T21: Reconciliation ve `UNKNOWN`**
- **Amaç:** Callback kaybolsa bile gerçeğe ulaşmak.
- **Yapılacaklar:** `PaymentReconciler` (`@Scheduled`, ShedLock): 60 sn'den eski `PENDING` ödemeler için `PaymentProviderClient.getStatus` sorgusu, aralık 60 sn, 2 dk, 5 dk. Sonuç T20'deki aynı yoldan işlenir. 30 dk (config) sonra belirsizse ödeme `UNKNOWN` olur, metrik artar, koltuk bırakılmaz. `booking-service` `GET /orders/{id}` order `PAYMENT_PENDING` iken `payment-service` `POST /internal/payments/by-order/{id}/check` çağırır (order başına 5 sn'de en fazla 1).
- **Dokunulacak:** `payment-service/.../job`, `booking-service/.../controller`.
- **Verify:** `./gradlew :payment-service:test --tests '*ReconciliationIT'` (aralıklar test config'iyle kısaltılır). `dropWebhookRate=1` iken ödeme reconciliation ile `SUCCEEDED` olur ve order `PAID` olur. Mock sürekli belirsiz dönerse ödeme `UNKNOWN` olur ve koltuk `PAYMENT_PENDING` kalır, sweeper bırakmaz.

- [ ] **T22: Yarış testleri ve invariant kontrolü**
- **Amaç:** Değişmez kuralın otomatik denetimi.
- **Yapılacaklar:** `ExpiryVsPaymentRaceIT`: sweeper ile `begin-payment` 200 iterasyon eş zamanlı yarışır, her iterasyonda yalnızca biri kazanır. `scripts/invariant-check.sql` yaz (CLAUDE.md §5'te tanımlı 5 sorgu; ihlal yoksa hiç satır döner), `make invariants` hedefini bağla. `scripts/e2e-happy-path.sh`: hold, ödeme, webhook, bilet akışını `curl` ile koşar.
- **Dokunulacak:** `booking-service/src/test`, `scripts/`, `Makefile`.
- **Verify:** `./gradlew :booking-service:test --tests '*ExpiryVsPaymentRaceIT'`. Servisler çalışırken `scripts/e2e-happy-path.sh` exit 0 ve ardından `make invariants` hiç satır döndürmez.

## Faz 4: Waiting room ve geçit

- [ ] **T23: Kuyruk, çekiliş ve sıra**
- **Amaç:** Adil sıralama ve O(1) poll.
- **Yapılacaklar:**
  - `POST /events/{id}/queue/join`: satış başlamadan önce 425 döner. Çekiliş penceresinde (dev 30 sn, prod 5 dk) `ZADD queue:{e} NX <rastgele skor> <userId>` yazar. Pencereden sonra skor geliş zamanı olur (sona eklenir). Aynı kullanıcı tekrar join ederse aynı kayıt döner. Yanıt: HMAC imzalı `queueToken`.
  - `GET /events/{id}/queue/status`: pencere sürerken `LOTTERY`. Pencere kapandıktan sonra kullanıcının ilk poll'unda tek `ZRANK` çalışır, rank yeni `queueToken` içine yazılır ve `retryAfter` rastgele dağıtılır. Sonraki poll'lar token'dan okur: `position = rank - served`. `served` Redis'ten 1 sn'de bir okunup bellekte tutulur.
- **Dokunulacak:** `queue-service/`.
- **Verify:** `./gradlew :queue-service:test --tests '*QueueJoinIT' --tests '*QueueStatusIT'`. Testler: aynı kullanıcı iki join yapınca ZSET'te tek üye vardır. Seed'li rastgelelikle pencere içindeki sıra geliş sırasından farklıdır. Pencere sonrası join'ler en sonda ve FIFO'dur. Rank dondurulduktan sonra poll başına Redis komutu sayısı 0'dır.

- [ ] **T24: Admission controller ve access token**
- **Amaç:** Çekirdeğe giren kullanıcı sayısını tavanda tutmak.
- **Yapılacaklar:**
  - `AdmissionController` (`@Scheduled` 1 sn, ShedLock Redis): `active:{e}` ZSET'inden süresi dolanları `ZREMRANGEBYSCORE` ile siler, `ZCARD` ile aktif sayıyı bulur. Pause bayrağı yoksa `served:{e}` değerini `min(adım, cap - active)` kadar ilerletir. Dev `cap = 200`, prod hedefi 10.000.
  - Status poll'u `rank <= served` bulursa 15 dk geçerli `accessToken` üretir (HMAC, `kid`, `userId`, `eventId`) ve `active`'e ekler. `ZCARD >= cap` ise kullanıcı beklemeye devam eder (sert tavan).
  - Hak düşürme: `served - rank > claimSlots` ise kullanıcı sona yeniden yazılır.
  - `POST /internal/admin/queue/{e}/pause` ve `/resume` kill-switch'i yönetir.
  - `queue-service`, `order-events` topic'inden `OrderPaid`, `HoldExpired`, `HoldReleased` olaylarını tüketip ilgili kullanıcıyı `active`'ten çıkarır.
  - `booking-service` `POST /holds` için `accessToken`'ı doğrular (`app.security.access-token.enabled=true`). Token yoksa 401.
- **Dokunulacak:** `queue-service/.../admission`, `booking-service/.../security`.
- **Verify:** `./gradlew :queue-service:test --tests '*AdmissionIT' :booking-service:test --tests '*AccessTokenIT'`. Testler: 1.000 kullanıcı ve `cap=50` ile `active` hiçbir an 50'yi aşmaz. Pause `served`'ı durdurur. Hayalet kullanıcının hakkı düşer. `redis-queue` durursa status 503 döner ve `served` ilerlemez (fail-closed). Token'sız hold isteği 401 alır.

- [ ] **T25: `api-gateway` ve kötüye kullanım koruması**
- **Amaç:** Tek giriş noktası, kimlik ve rate limit.
- **Yapılacaklar:**
  - Spring Cloud Gateway rotaları (`config-repo/api-gateway.yml` içinde, hedefler Eureka adıyla `lb://catalog-service` gibi): `/api/catalog/**`, `/api/queue/**`, `/api/booking/**`, `/api/payments/**`.
  - `POST /api/auth/dev-token?userId=&registered=` HS256 JWT üretir (yalnızca `local` ve `docker` profilleri).
  - JWT filtresi `X-User-Id` header'ını enjekte eder. `registered=false` ise 403.
  - Rate limit filtresi: `redis-queue` üzerinde token bucket, kullanıcı, IP ve `X-Device-Id` bazında. Aşımda 429 ve `Retry-After`.
  - `CaptchaVerifier` arayüzü ve dev stub'ı (token `dev-pass`). `queue/join` captcha ister.
  - `booking-service`: hesap başına etkinlik başına toplam 4 koltuk sınırı (aktif ve ödenmiş order'lar dahil), aşımda 422.
- **Dokunulacak:** `api-gateway/`, `booking-service/.../service`.
- **Verify:** `./gradlew :api-gateway:test --tests '*GatewayIT' :booking-service:test --tests '*SeatLimitIT'`. Testler: JWT'siz istek 401. `registered=false` 403. Eşik üstü istek 429 ve `Retry-After` döner. Captcha token'sız join 403 alır. Hesap 4 koltuktan fazlasını almaya çalışırsa 422.

- [ ] **T26: Uygulama container'ları ve edge entegrasyonu**
- **Amaç:** Tüm sistem `docker compose` ile uçtan uca çalışsın.
- **Yapılacaklar:** `config-server` ve `discovery-server` dahil her uygulama için multi-stage Dockerfile (Temurin 21 JRE, Gradle `bootJar` ve katmanlı jar, Gradle cache'i ayrı katman). Compose `apps` profile'ı: `config-server` (`./config-repo` salt-okunur bind mount, `CONFIG_REPO_PATH=/config-repo`) ve `discovery-server` önce başlar ve `healthy` olur. Diğer uygulamalar `depends_on` ile bu ikisi, PostgreSQL, Redis, Kafka ve `kafka-init` hazır olmadan başlamaz (`CONFIG_SERVER_URL=http://config-server:8888`, `SPRING_PROFILES_ACTIVE=docker`). Readiness healthcheck: `/actuator/health/readiness`. `docker` Spring profili container-içi adresleri kullanır. `edge` upstream'i `api-gateway` olur. `scripts/e2e-happy-path.sh` `edge` (8080) üzerinden çalışır. README'ye uygulama portlarını ekle.
- **Dokunulacak:** her modülün `Dockerfile`'ı, `docker-compose.yml`, `scripts/`, `README.md`.
- **Verify:** `docker compose --profile apps up -d --build --wait` exit 0 ve tüm container'lar `healthy`. `scripts/e2e-happy-path.sh` `edge` üzerinden exit 0. `make invariants` temiz. `scripts/check-readme-ports.sh` exit 0.

## Faz 5: Ödeme sonrası akış

- [ ] **T27: `notification-service`**
- **Amaç:** Bilet e-postası, çift gönderim olmadan.
- **Yapılacaklar:** `notification_db`: `processed_messages (consumer, message_id PK)`, `email_dispatch (email_key UNIQUE, status SENDING|SENT)`. `mock_emails (id, email_key, to_address, subject, body, sent_at)` (UNIQUE yok, çift gönderim görünür olsun). `EmailSender` arayüzü ve tek uygulaması `MockEmailSender` (`app.external.email.mode=mock`, varsayılan): e-postayı `mock_emails`'e yazar ve loglar, SMTP yok. Ayarlar `app.mock.email.*` ve `POST /internal/mock/email/config` (`failRate`, `latencyMs`). `GET /internal/mock/emails?orderId=` gönderilenleri listeler (iki endpoint `X-Internal-Token` ister). `order-events` consumer'ı `OrderPaid` olayında `EmailSender` ile bilet e-postası yollar. `email_key = orderId:TICKET`. Spring Kafka `DefaultErrorHandler`: 5 deneme, üstel bekleme, ardından `order-events.DLT`. Gönderim ile commit arasındaki çökme için `SENDING` kayıtları yeniden denemede kontrol edilir.
- **Dokunulacak:** `notification-service/`.
- **Verify:** `./gradlew :notification-service:test --tests '*NotificationIT'`. Testler: `OrderPaid` `mock_emails`'te bir kayıt üretir. Aynı mesaj iki kez işlenirse kayıt sayısı 1 kalır. `failRate=1` ile kısa bir e-posta kesintisi (retry süresi içinde) simüle edilip sonra `0` yapılırsa bekleyen mesaj teslim edilir. Zehirli mesaj 5 denemeden sonra `order-events.DLT`'ye düşer.

- [ ] **T28: `invoice-service`**
- **Amaç:** Siparişe tek fatura.
- **Yapılacaklar:** `invoice_db`: `invoices (id, order_id UNIQUE, invoice_no bigint sequence, amount_cents, created_at)` ve `processed_messages`. `OrderPaid` tüketir, idempotent fatura üretir. `GET /invoices/by-order/{orderId}`.
- **Dokunulacak:** `invoice-service/`.
- **Verify:** `./gradlew :invoice-service:test --tests '*InvoiceIT'`. Aynı olay iki kez gelse tek fatura vardır. Fatura numaraları artan ve benzersizdir.

- [ ] **T29: `reporting-service`**
- **Amaç:** Yakın gerçek zamanlı satış raporu.
- **Yapılacaklar:** `reporting_db`: `sales_by_minute (event_id, minute, orders_count, seats_count, revenue_cents, PK(event_id, minute))` ve `processed_messages`. `OrderPaid` tüketir ve upsert eder. `GET /reports/sales?eventId=`.
- **Dokunulacak:** `reporting-service/`.
- **Verify:** `./gradlew :reporting-service:test --tests '*ReportingIT'`. 100 olay ve 20 tekrar gönderimden sonra toplamlar yalnızca 100 olayı yansıtır.

## Faz 6: Gözlem, dayanıklılık, yük

- [ ] **T30: Gözlemlenebilirlik**
- **Amaç:** Zayıf noktaların metrikle görünmesi.
- **Yapılacaklar:** Micrometer metrikleri: `hold_attempts_total{result}`, `hold_pg_conflict_total` (Redis geçti, PostgreSQL reddetti), `redis_lua_hold_seconds`, `orders_by_status`, `payments_pending_older_than_5m`, `payment_provider_call_seconds`, `queue_active_sessions`, `queue_served`, `queue_poll_seconds`, `outbox_unpublished_count`. Compose `observability` profile'ı: Prometheus (9090) ve Grafana (3000), scrape konfigürasyonu, provisioning ile "Weak Points" dashboard'u (Redis envanter, ödeme sağlayıcı, admission controller panelleri).
- **Dokunulacak:** `config-repo/application.yml` ve ilgili `config-repo/<modül>.yml`, `infra/prometheus`, `infra/grafana`, `docker-compose.yml`, `README.md`.
- **Verify:** `curl -s localhost:8103/actuator/prometheus | grep hold_pg_conflict_total`. `curl -s localhost:9090/api/v1/targets` içinde tüm hedefler `up`. `curl -s -u admin:admin localhost:3000/api/search?query=Weak` dashboard'u döner.

- [ ] **T31: Hata senaryosu tatbikatları**
- **Amaç:** Failure davranışlarının otomatik doğrulanması.
- **Yapılacaklar:** `scripts/chaos/` altında senaryo script'leri. Her biri PASS veya FAIL basar ve sonunda `make invariants` çalıştırır. Senaryolar: (a) aktif hold'lar varken `redis-inventory` `FLUSHALL`, ardından rebuild. (b) mock ödeme sağlayıcıya `timeoutRate=1` ve `dropWebhookRate=1` ver, sonra sıfırla, reconciliation `PAID` yapsın. (c) mock e-postaya `failRate=1` ver, sonra sıfırla, e-posta gitsin ve bilet e-posta kesintisinde de DB'de dursun. Mock kontrol uçları servis portlarından çağrılır (gateway'den değil). (d) `booking-service` container'ını hold sırasında öldür, geçici TTL yetim anahtarı temizlesin. (e) `redis-queue` durdur, status 503 olsun, geri gelince devam etsin. (f) PostgreSQL'i yeniden başlat, servisler toparlansın. (g) `discovery-server`'ı durdur: çalışan servisler ve gateway yönlendirmeye devam eder (istemci cache'i), sunucu dönünce kayıtlar geri gelir. (h) `config-server`'ı durdur: çalışan servisler etkilenmez, yeniden başlatılan servis fail-fast ile hata verir, sunucu dönünce başlar. `make chaos` hepsini sırayla koşar.
- **Dokunulacak:** `scripts/chaos/`, `Makefile`.
- **Verify:** `make chaos` exit 0 ve her senaryo PASS.

- [ ] **T32: Yük ve eşzamanlılık testi**
- **Amaç:** Yerel ölçekte çift satış olmadığını kanıtlamak.
- **Yapılacaklar:** k6 senaryosu (compose `loadtest` profile'ı): 2.000 koltuklu etkinlik, 5.000 sanal kullanıcı, akış `dev-token`, `join`, poll, `hold`, `pay` (mock sağlayıcı), sold-out'a kadar. Eşikler: invariant ihlali 0, 5xx oranı %1'in altında, hold p95 < 300 ms (yerel, tahmin). Sold-out sonrası kuyruktakiler `SOLD_OUT` görür.
- **Dokunulacak:** `loadtest/`, `docker-compose.yml`, `Makefile`.
- **Verify:** `make load` k6 eşiklerini geçer (exit 0) ve ardından `make invariants` hiç satır döndürmez.

- [ ] **T33: Dokümantasyon ve kabul**
- **Amaç:** Projeyi kapatmak.
- **Yapılacaklar:** `docs/architecture.md` (ASCII akış diyagramları), `docs/adr/` altında 9 kısa karar kaydı (config-server ve Eureka, hold iki katmanı, state machine ve CAS, TTL ve grace, waiting room, outbox poller, payment idempotency, fail-closed, edge cache), `docs/runbook.md` (3 zayıf nokta için ilk müdahale ve metrikler), README son hâli, `TASKS.md` tümü işaretli.
- **Dokunulacak:** `docs/`, `README.md`, `TASKS.md`.
- **Verify:** Temiz klon simülasyonu: `make reset && make up && make build && make test && docker compose --profile apps up -d --build --wait && make e2e && make chaos && make load` hepsi exit 0.


