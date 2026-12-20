# Concert Ticketing Platform: Claude Code Proje Brief'i

Bu dosya Claude Code için tek kaynaklı proje brief'idir. Konser bileti satış sistemini (50.000 koltuk, 20:00'da 1 milyon kullanıcı, çift satış yok) baştan sona geliştireceksin. Kullanıcıdan destek almadan bitirmen beklenir.

## 0. Claude Code için çalışma protokolü (önce bunu oku)

1. İlk iş **T00**'dır: bu brief'i `docs/brief.md` olarak kaydet, Bölüm 4'teki içeriği `CLAUDE.md` olarak yaz, Bölüm 2'deki task listesini `TASKS.md` olarak yaz. Sonraki oturumlarda önce `CLAUDE.md`, sonra `TASKS.md` okunur.
2. Task'ları **sırayla** yap. Bir task'ın **Verify** adımı geçmeden sonrakine geçme.
3. Her task bitince: Verify'ı çalıştır, `TASKS.md`'de checkbox'ı işaretle, `T<NN>: <başlık>` mesajıyla commit at.
4. Belirsiz bir nokta olursa en makul varsayımı seç, `docs/ASSUMPTIONS.md`'ye **tek cümleyle** yaz ve devam et. Kullanıcıya soru sorma.
5. Verify başarısız olursa nedenini teşhis et ve düzelt. Aynı task'ta 5 farklı denemeden sonra hâlâ geçmiyorsa `BLOCKED.md`'ye durumu ve denediklerini yaz, dur.
6. Tek durma sebebi Docker daemon'ın çalışmaması veya geri alınamaz bir veri kaybı riskidir. Durumu raporla.
7. Task kapsamının dışına çıkma. Başka bir task'ın işini önceden yapma, ilgisiz kodu refactor etme.

### Brief'in dayandığı varsayımlar

- Build aracı Gradle (Groovy DSL, multi-module, Gradle Wrapper). Sebep: verdiğin `springCloudVersion` satırı Gradle sözdizimidir. Maven kullanılmaz.
- Java 21, **Spring Boot 4.2.1**, **Spring Cloud 2026.0.1** (Spring Framework 7, Jackson 3, Hibernate 7 ailesi). Sürümler kullanıcı tarafından sabitlenmiştir, değiştirilmez.
- Kimlik doğrulama için gerçek IdP kapsam dışıdır. Dev ortamında gateway kısa ömürlü HS256 JWT üreten bir `dev-token` endpoint'i sunar.
- **Dış sistemler mock'tur** ve gerçek adaptörleri yazılmaz: ödeme sağlayıcı (`PaymentProviderClient` → `MockPaymentProviderClient`, `payment-service` içinde), e-posta (`EmailSender` → `MockEmailSender`, `notification-service` içinde), kimlik sağlayıcı (gateway `dev-token`), CAPTCHA (`CaptchaVerifier` stub'ı), CDN (nginx `edge`). Ayrı simülatör modülü ve SMTP/Mailpit yoktur.
- **Config Server** (native backend, repo içindeki `config-repo/`) ve **Eureka** (tek node) vardır. Servisler birbirini Eureka adıyla bulur, statik host:port kullanılmaz. Git backend, Vault, Spring Cloud Bus ve Eureka kümelemesi kapsam dışıdır.
- Tek PostgreSQL instance'ı içinde 5 ayrı veritabanı bulunur. Prod'da bunlar ayrı instance olur.
- CDN yerelde nginx `proxy_cache` ile taklit edilir (`edge` container'ı).
- Şemaya, orijinal tasarıma ek olarak `orders.contact_email varchar(254)` kolonu eklenir (e-posta bildirimi için).
- Veritabanı UI'ı olarak pgAdmin yerine Adminer kullanılır (giriş sürtünmesi yok).
- Mock e-postalar `notification_db.mock_emails` tablosunda tutulur, Adminer'dan izlenir ve `GET /internal/mock/emails` ile sorgulanır.
- Yük testi için k6 kullanılır (yalnızca test aracı, uygulama stack'ine girmez).

---

## 1. GitHub repo adı

Öneriler:

1. `concert-ticketing-platform`
2. `stadium-ticket-rush`
3. `peak-sale-ticketing`

**Seçim: `concert-ticketing-platform`.** Domain'i doğrudan söyler ve tüm modüller için kalıcı bir kök ad (Gradle `group` öneki, paket adı) sağlar. Diğer ikisi yalnızca yük senaryosunu yansıtır.

Kök Java paketi: `com.concertticketing`. Gradle `group`: `com.concertticketing`.

---

## 2. Task listesi

Format: her task'ta **Amaç**, **Yapılacaklar**, **Dokunulacak**, **Verify** bulunur. Altyapı detayları Bölüm 3'te, kural ve kararlar Bölüm 4'tedir (`CLAUDE.md`). Test komutlarındaki `IT` sınıfları Testcontainers kullanır, Docker çalışıyor olmalıdır.

### Faz 0: İskelet ve yerel altyapı

#### T00: Repo iskeleti ve proje hafızası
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

#### T01: Docker altyapı çekirdeği
- **Amaç:** `docker compose up -d --wait` ile PostgreSQL, iki Redis ve Kafka ayağa kalksın.
- **Yapılacaklar:** Bölüm 3'teki tabloya göre `postgres`, `redis-queue`, `redis-inventory`, `kafka` (KRaft), `kafka-init` servislerini yaz. Her servise healthcheck ekle, `depends_on` için `service_healthy` ve `service_completed_successfully` kullan. `.env` değişkenlerini kullan. PostgreSQL init script'i 5 veritabanı ve `catalog_ro` kullanıcısını oluştursun. `kafka-init` topic'leri oluştursun.
- **Dokunulacak:** `docker-compose.yml`, `.env.example`, `infra/postgres/init/01-create-databases.sql`, `infra/kafka/create-topics.sh`.
- **Verify:**
  - `docker compose up -d --wait` exit code 0 ve `docker compose ps` tüm servisleri `healthy` gösterir.
  - `docker exec ctp-postgres psql -U ticketing -lqt` çıktısında `booking_db`, `payment_db`, `notification_db`, `invoice_db`, `reporting_db` var.
  - `docker exec ctp-redis-queue redis-cli ping` ve `docker exec ctp-redis-inventory redis-cli ping` `PONG` döner.
  - `docker exec ctp-kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list` çıktısında `order-events`, `payment-events`, `order-events.DLT`, `payment-events.DLT` var.

#### T02: İzleme UI'ları
- **Amaç:** Her altyapı bileşeni için izlenebilir bir UI.
- **Yapılacaklar:** `kafka-ui`, `redisinsight`, `adminer` servislerini ekle. Kafka UI'ı `local` cluster'ına bağla. Healthcheck koyulabilen servislere koy, koyulamayanlara (imajda araç yoksa) not düş.
- **Dokunulacak:** `docker-compose.yml`.
- **Verify:** `curl -s -o /dev/null -w "%{http_code}"` ile `localhost:8089`, `localhost:5540`, `localhost:8081` adreslerinin hepsi `200` döner. `curl -s localhost:8089/api/clusters` cluster'ı `online` gösterir.

#### T03: Makefile, bekleme script'i ve README
- **Amaç:** Tek komutla başlatma ve port haritasının belgelenmesi.
- **Yapılacaklar:**
  - Makefile hedefleri: `up`, `down`, `reset` (volume'larla birlikte siler), `ps`, `logs`, `wait-infra`, `psql`, `build`, `test`, `seed`, `invariants`, `e2e`, `chaos`, `load` ve `run SVC=<modül>` (önce `wait-infra` çalıştırır, sonra `./gradlew :<modül>:bootRun --args='--spring.profiles.active=local'`; böylece host'ta koşan uygulama altyapı hazır olmadan başlamaz).
  - `scripts/wait-for-infra.sh`: PostgreSQL, iki Redis ve Kafka hazır olana kadar bekler, 120 sn'de zaman aşımına düşer.
  - README: önkoşullar, `docker compose up -d --wait` adımları, port haritası tablosu, her UI'ın adresi, RedisInsight'a bağlantı eklerken kullanılacak container-içi host:port bilgisi, kimlik bilgileri, sorun giderme.
  - `scripts/check-readme-ports.sh`: `docker-compose.yml`'deki her host portunun README'de geçtiğini doğrular.
- **Dokunulacak:** `Makefile`, `scripts/`, `README.md`.
- **Verify:** `make reset && make up` exit 0. `make wait-infra` exit 0. `scripts/check-readme-ports.sh` exit 0.

### Faz 1: Ortak modül, platform (Config Server, Eureka) ve katalog

#### T04: `common` modülü
- **Amaç:** Servisler arası ortak sözleşmeler.
- **Yapılacaklar:** `ApiResponse`, `ErrorCode`, `BusinessException` ailesi (`ConflictException`, `GoneException`, `ValidationException`, `UnauthorizedException`), otomatik yapılandırılan `GlobalExceptionHandler` (`@RestControllerAdvice`), `IdempotencyHeaders` sabitleri, event sözleşmeleri (`EventEnvelope`, `OrderPaidEvent`, `HoldExpiredEvent`, `HoldReleasedEvent`, `PaymentSucceededEvent`, `PaymentFailedEvent`, `RefundRequestedEvent`), `TokenSigner` (HMAC-SHA256, `kid` ile anahtar döndürme, expiry), `OutboxPoller` için `OutboxStore` arayüzü.
- **Dokunulacak:** `common/`.
- **Verify:** `./gradlew :common:test`. Testler: `TokenSigner` geçerli, bozuk imza, süresi dolmuş ve eski `kid` durumlarını doğrular. Handler her exception türünü beklenen HTTP koduna (409, 410, 422, 401) çevirir.

#### T05: `config-server` ve `config-repo`
- **Amaç:** Tüm servislerin konfigürasyonunu merkezi, sürümlenebilir bir yerden sunmak.
- **Yapılacaklar:**
  - `config-server` modülü (port 8888): `spring-cloud-config-server`, `native` profile, `spring.cloud.config.server.native.search-locations=file:${CONFIG_REPO_PATH:../config-repo}`. Kendi ayarları yerel `application.yml`'dedir: kendinden config çekmez, Eureka'ya kayıt olmaz. Actuator health açık. Git backend, Vault ve Spring Cloud Bus **yok**: config değişince istemci yeniden başlatılır.
  - Repo kökünde `config-repo/`: `application.yml` (ortak: actuator ve metrik ayarları, `spring.threads.virtual.enabled=true`, Eureka istemci ayarları), `application-local.yml` (`localhost` adresleri: PostgreSQL 5432, Redis 6379 ve 6380, Kafka 9094, Eureka `http://localhost:8761/eureka`), `application-docker.yml` (container-içi adresler: `postgres`, `redis-queue`, `redis-inventory`, `kafka:9092`, `http://discovery-server:8761/eureka`), her modül için `<modül>.yml` (port, veritabanı adı, servise özel `app.*` değerleri).
  - Gizli değerler (HMAC anahtarı, `X-Internal-Token`, veritabanı parolası) config-repo'ya **yazılmaz**. Dosyada `${APP_INTERNAL_TOKEN}` gibi placeholder durur, istemci bunu `.env` veya ortam değişkeninden çözer. `.env.example` güncellenir.
  - Kural (CLAUDE.md §4.13): bundan sonra eklenen her `app.*` property'sinin değeri `config-repo/<modül>.yml` içine yazılır, modülün yerel `application.yml`'ine değil.
- **Dokunulacak:** `config-server/`, `config-repo/`, `.env.example`, `scripts/check-config-repo.sh`.
- **Verify:** `./gradlew :config-server:test --tests '*ConfigServerIT'`. Test: `/booking-service/local` yanıtı `server.port` ve `spring.datasource.url` içerir, `/application/docker` yanıtı container-içi PostgreSQL adresini içerir, placeholder'lar çözülmeden döner. `scripts/check-config-repo.sh` exit 0: `password`, `secret`, `token`, `key` içeren her anahtarın değeri `${...}` biçimindedir.

#### T06: `discovery-server` (Eureka)
- **Amaç:** Servis kaydı ve adla keşif.
- **Yapılacaklar:**
  - `discovery-server` modülü (port 8761): `spring-cloud-starter-netflix-eureka-server`, tek node standalone (`register-with-eureka=false`, `fetch-registry=false`), kendi yerel `application.yml`'i (config-server'dan çekmez). Dev ayarları: `eureka.server.enable-self-preservation=false`, `eviction-interval-timer-in-ms=5000`, `response-cache-update-interval-ms=3000`. Dashboard: http://localhost:8761.
  - `config-repo/application.yml` içine istemci varsayılanları: `eureka.instance.prefer-ip-address=true`, `lease-renewal-interval-in-seconds=5`, `lease-expiration-duration-in-seconds=15`; `defaultZone` profile dosyalarında (T05).
  - Servis adı = modül adı = `spring.application.name` (`booking-service` gibi). Servisler birbirini yalnızca bu adla bulur.
- **Dokunulacak:** `discovery-server/`, `config-repo/application.yml`.
- **Verify:** `./gradlew :discovery-server:test --tests '*DiscoveryServerIT'`: context ayağa kalkar, `GET /eureka/apps` 200 döner ve `Accept: application/json` ile JSON verir.

#### T07: Servislerin Config ve Eureka istemcisi olması, yerel çalıştırma
- **Amaç:** Her uygulama modülü config'i Config Server'dan alsın, Eureka'ya kaydolsun. Testler bu ikisinden bağımsız kalsın.
- **Yapılacaklar:**
  - Tüm uygulama modüllerine `spring-cloud-starter-config`, `spring-cloud-starter-netflix-eureka-client`, `spring-cloud-starter-loadbalancer` (gateway dahil) bağımlılıkları. Modülün yerel `application.yml`'i yalnızca şunları taşır: `spring.application.name`, `spring.config.import=configserver:${CONFIG_SERVER_URL:http://localhost:8888}`, `spring.cloud.config.fail-fast=true` ve retry ayarı (5 deneme, 1 sn başlangıç, 2x). Retry için gereken bağımlılığı ekle. Config Server yokken uygulamanın hata ile çıkması beklenen davranıştır.
  - `src/test/resources/application-test.yml` her modülde: `spring.cloud.config.enabled=false`, `spring.config.import` boş bırakılır (yerel `application.yml`'deki değeri ezer), `eureka.client.enabled=false`, servisler arası çağrı gerekiyorsa `spring.cloud.discovery.client.simple.instances.<servis-adı>[0].uri=...`. Testlerin ihtiyaç duyduğu değerler test config'inden veya Testcontainers `@DynamicPropertySource`'tan gelir.
  - `scripts/local-run.sh start|stop|status <modül...>`: modülleri arka planda `./gradlew :<modül>:bootRun` ile başlatır, pid ve log'ları `.run/` altına yazar. Sıra: `config-server` (health bekler), `discovery-server` (health bekler), diğerleri. `scripts/wait-for-infra.sh`'a `--platform` bayrağı ekle (`localhost:8888` ve `localhost:8761` health).
  - Makefile: `platform-up` (config-server + discovery-server), `local-up` (platform + tüm uygulamalar), `local-down`, `local-status`. `run SVC=` platform modülü değilse `wait-for-infra.sh --platform` ile bekler.
  - `scripts/verify-platform.sh` yaz.
- **Dokunulacak:** her uygulama modülünün `build.gradle`, yerel `application.yml` ve `src/test/resources/application-test.yml`, `scripts/`, `Makefile`, `config-repo/`.
- **Verify:** `./gradlew test` hâlâ geçer (testler Config Server ve Eureka olmadan koşar). `scripts/verify-platform.sh` exit 0: config-server, discovery-server, `catalog-service` ve `booking-service` başlatılır. 60 sn içinde `curl -s -H 'Accept: application/json' localhost:8761/eureka/apps` iki servisi de `UP` gösterir. `curl -s localhost:8888/booking-service/local` içinde `8103` portu vardır. Config Server durdurulunca `./gradlew :booking-service:bootRun` 30 sn içinde fail-fast hatasıyla çıkar. Sonunda hepsi durdurulur.

#### T08: `booking_db` şeması ve constraint testleri
- **Amaç:** Değişmez kuralı veritabanına gömmek.
- **Yapılacaklar:** Flyway `V1`: `venues`, `seats`, `events`, `event_seats`, `orders`, `tickets`, `outbox`, `processed_messages`, `shedlock` (şema `CLAUDE.md` §6'dadır). JPA entity ve repository'leri standartlara göre yaz. `orders.contact_email` kolonunu ekle. `event_seats` için `event_id` ile partition kullan, dev'de tek default partition yeterlidir.
- **Dokunulacak:** `booking-service/src/main/resources/db/migration/`, `booking-service/.../entity`, `.../repository`.
- **Verify:** `./gradlew :booking-service:test --tests '*SchemaConstraintsIT'`. Testler: (1) aynı `(event_id, seat_id)` için ikinci `tickets` insert'i ihlal verir. (2) kullanıcı başına ikinci aktif (`HELD`, `PAYMENT_PENDING`) order ihlal verir. (3) `status='AVAILABLE'` iken `order_id` dolu olması `CHECK` ihlali verir. (4) tekrarlanan `idempotency_key` ihlal verir.

#### T09: Seed verisi
- **Amaç:** 50.000 koltuklu gerçekçi etkinlik verisi.
- **Yapılacaklar:** `local` profilinde idempotent `SeedRunner`: 1 venue, 50.000 koltuk (50 section × 20 sıra × 50 koltuk), 5 fiyat kademesi, 1 etkinlik. `event_seats` tek `INSERT ... SELECT generate_series` ile yazılır. `seed.event.seat-count` ve `seed.event.sale-starts-at` property'leri test ve demo için küçük/yakın etkinlik üretir. `make seed` hedefini bağla.
- **Dokunulacak:** `booking-service/.../seed`, `Makefile`.
- **Verify:** `make seed` sonrası `make psql` içinde `select count(*) from event_seats where event_id=1` = 50000. Ikinci çalıştırma sayıyı değiştirmez. Seed 30 sn'den kısa sürer.

#### T10: `catalog-service`
- **Amaç:** Statik içeriğin CDN'e uygun servis edilmesi.
- **Yapılacaklar:** `GET /events/{id}` (sanatçı bilgisi), `GET /events/{id}/seatmap?v={mapVersion}` (statik geometri JSON'u). Seatmap yanıtı `ETag` ve `Cache-Control: public, max-age=31536000, immutable` taşır. Servis `booking_db`'yi yalnızca `catalog_ro` kullanıcısıyla okur (prod'da read replica).
- **Dokunulacak:** `catalog-service/`.
- **Verify:** `./gradlew :catalog-service:test`. IT: seatmap yanıtı 50.000 koltuk içerir, header'larda `immutable` vardır, `catalog_ro` ile yazma denemesi başarısız olur.

#### T11: `edge` (CDN emülasyonu)
- **Amaç:** Statik içeriğin origin'e inmemesi.
- **Yapılacaklar:** `edge` adında nginx container'ı (host portu 8080). `proxy_cache` ile `Cache-Control` değerine uyar, `proxy_cache_lock on`, `X-Cache-Status` header'ı ekler. `/api/queue/**`, `/api/booking/**`, `/api/payments/**` cache'lenmez. Şimdilik upstream `catalog-service`. `scripts/verify-edge.sh` yaz.
- **Dokunulacak:** `docker-compose.yml`, `infra/edge/nginx.conf`, `scripts/verify-edge.sh`.
- **Verify:** `scripts/verify-edge.sh` exit 0: aynı seatmap isteği önce `MISS`, sonra `HIT` döner. README port tablosu `scripts/check-readme-ports.sh` ile hâlâ tutarlıdır.

### Faz 2: Çekirdek, koltuk hold'u

#### T12: Redis envanter katmanı (Lua)
- **Amaç:** Atomik, all-or-nothing hold.
- **Yapılacaklar:** `RedisSeatInventoryRepository` (`redis-inventory`'ye bağlı). Lua script'leri `src/main/resources/lua/` altında: `try_hold` (tüm anahtarları kontrol et, hepsi boşsa hepsini `holdId` ile `PX` yazar, biri doluysa hiç yazmaz ve çakışan `seatId` listesini döner, aynı `holdId` tekrarında OK döner), `confirm_hold` (TTL'i uzatır), `release` (yalnızca değeri `holdId` ise siler), `mark_sold` (TTL'siz `SOLD`). Anahtar: `seat:{eventId}:{seatId}`.
- **Dokunulacak:** `booking-service/.../repository/redis`, `.../resources/lua`.
- **Verify:** `./gradlew :booking-service:test --tests '*RedisSeatInventoryIT'`. Testler: (a) 4 koltuktan biri doluysa hiçbiri yazılmaz. (b) aynı `holdId` tekrar OK. (c) `release` yalnızca sahibi için çalışır. (d) TTL milisaniye hassasiyetiyle ayarlanır. (e) 200 thread aynı koltuğa denerse tam 1 kazanan çıkar.

#### T13: PostgreSQL CAS katmanı
- **Amaç:** Son söz sahibi katmanın koşullu güncellemesi.
- **Yapılacaklar:** `EventSeatRepository` içinde `@Modifying @Query` ile `holdSeats` (koşul: `AVAILABLE` veya süresi dolmuş `HELD`), `markSold`, `releaseByOrder`. Etkilenen satır sayısı istenen sayıya eşit değilse servis transaction'ı rollback eder.
- **Dokunulacak:** `booking-service/.../repository/EventSeatRepository.java`, `.../service`.
- **Verify:** `./gradlew :booking-service:test --tests '*EventSeatCasIT'`. Testler: 100 thread aynı koltuğa yalnızca PostgreSQL ile denerse 1 kazanan çıkar. Süresi dolmuş hold yeniden alınabilir. 4 koltuktan birinde çakışma olursa dördünde de değişiklik olmaz.

#### T14: Hold API
- **Amaç:** İki katmanı birleştiren hold akışı.
- **Yapılacaklar:**
  - `POST /events/{eventId}/holds` (gövde: `seatIds`, 1-4), `DELETE /orders/{orderId}/holds`, `GET /orders/{orderId}`.
  - Akış: doğrulama, `Idempotency-Key` ile mevcut order kontrolü, Redis `try_hold` (30 sn geçici TTL), tek PostgreSQL transaction'da order `HELD` ve `holdSeats` CAS, Redis `confirm_hold` (605 sn). PostgreSQL hatasında Redis anahtarları `release` ile geri alınır.
  - Hata kodları: çakışmada 409 ve `unavailableSeatIds`, 4'ten fazlada 422, süresi dolmuşta 410.
  - Kimlik şimdilik `X-User-Id` header'ından gelir (`app.security.access-token.enabled=false`). T24 ve T25 bunu değiştirir.
  - `DELETE` hold'u bırakır ve outbox'a `HoldReleased` yazar.
- **Dokunulacak:** `booking-service/.../controller`, `.../service`, `.../dto`.
- **Verify:** `./gradlew :booking-service:test --tests '*HoldApiIT'`. Testler: all-or-nothing (4 koltuktan biri alınamıyorsa diğer üçü tutulmaz), aynı `Idempotency-Key` ile tekrar aynı `orderId`'yi döner, PostgreSQL hatası enjekte edildiğinde Redis anahtarları temizlenir, geçici TTL (testte 2 sn) dolunca yetim anahtar kalkar, 100 kullanıcı 200 koltukta çakışan seçimlerle yarışırken hiçbir koltuk iki aktif order'da bulunmaz.

#### T15: Sweeper ve Redis yeniden inşası
- **Amaç:** Süresi dolan hold'ların bırakılması ve Redis kaybından kurtulma.
- **Yapılacaklar:**
  - `HoldExpirySweeper` (`@Scheduled` 30 sn, ShedLock JDBC): süresi dolmuş `HELD` order'ları `EXPIRED` yapar, koltukları serbest bırakır, outbox'a `HoldExpired` yazar. `PAYMENT_PENDING` order'lara dokunmaz.
  - `InventoryReconciler`: açılışta ve `POST /internal/admin/rebuild-inventory` ile `redis-inventory` anahtarlarını PostgreSQL'den yeniden yazar (`HELD` için kalan süreyle, `SOLD` kalıcı).
- **Dokunulacak:** `booking-service/.../job`, `.../service`, `.../controller/internal`.
- **Verify:** `./gradlew :booking-service:test --tests '*SweeperIT' --tests '*InventoryRebuildIT'`. Testler: süresi dolan order `EXPIRED` olur ve koltuk yeniden satılabilir. `redis-inventory` `FLUSHALL` sonrası rebuild hold ve satılmış koltukları geri getirir. Sweeper `PAYMENT_PENDING` order'ı değiştirmez.

#### T16: Doluluk snapshot'ı
- **Amaç:** Haritanın ucuz ve tutarlı doluluk bilgisi.
- **Yapılacaklar:** `catalog-service` içinde her saniye `redis-inventory` anahtarlarını pipeline'lı `MGET` ile (50.000 anahtar, 5 batch) okuyup koltuk başına 2 bit (0 boş, 1 tutuluyor, 2 satıldı) kodlayan snapshot job'u. `GET /events/{id}/availability` snapshot'ı bellekten gzip'li döner. Header'lar: `X-Snapshot-Version`, `X-Generated-At`, `Cache-Control: public, max-age=2`. Edge'de `/availability` için 2 sn micro-cache ekle.
- **Dokunulacak:** `catalog-service/.../snapshot`, `infra/edge/nginx.conf`.
- **Verify:** `./gradlew :catalog-service:test --tests '*AvailabilitySnapshotIT'`. Encode/decode round-trip doğru. Hold ve satış sonrası ilgili bitler değişir. `scripts/verify-edge.sh` `/availability` için 2 sn içinde `HIT`, 3 sn sonra yeniden `MISS` veya `EXPIRED` görür.

### Faz 3: Ödeme

#### T17: Mock ödeme sağlayıcısı (`payment-service` içinde)
- **Amaç:** Dış ödeme servisini, gerçek bir adaptör yazmadan hata senaryolarıyla taklit etmek.
- **Yapılacaklar:**
  - `payment-service` içinde `PaymentProviderClient` arayüzü (`charge(idempotencyKey, amountCents)`, `getStatus(providerRef)`, `refund(providerRef)`) ve `PaymentProviderTimeoutException`. Gerçek HTTP adaptörü **yazılmaz**. `app.external.payment.mode=mock` tek uygulanan moddur ve varsayılandır.
  - `MockPaymentProviderClient` (`provider/mock` paketi, bellek içi `ConcurrentHashMap`): `charge` aynı `idempotencyKey` için aynı `providerRef`'i döner. Başarılı ödemeden `webhookDelayMs` sonra payment-service'in kendi `POST /webhooks/payments` adresine HMAC imzalı callback gönderir (loopback HTTP çağrısı, gerçek webhook yolu çalışsın).
  - Davranış ayarları `app.mock.payment.*` (çalışırken `POST /internal/mock/payment/config` ile değişir): `latencyMs`, `failRate`, `timeoutRate`, `dropWebhookRate`, `duplicateWebhookRate`, `webhookDelayMs`. `GET /internal/mock/payment/stats` çağrı sayaçlarını döner. İki endpoint yalnızca `mock` modunda vardır ve `X-Internal-Token` ister.
  - `timeoutRate`: mock ödemeyi sağlayıcı tarafında **gerçekleştirir** (webhook planlanır) ama çağırana `PaymentProviderTimeoutException` fırlatır. "Timeout ≠ failure" davranışı böyle gerçekçi kalır.
- **Dokunulacak:** `payment-service/.../provider`, `.../provider/mock`, `.../controller/internal`.
- **Verify:** `./gradlew :payment-service:test --tests '*MockPaymentProviderTest'`. Testler: aynı `idempotencyKey` ikinci kez yeni ödeme yaratmaz. `dropWebhookRate=1` iken callback gelmez ama `getStatus` sonucu döner. `duplicateWebhookRate=1` iken callback iki kez gider. `timeoutRate=1` iken çağıran timeout görür ama `getStatus` `SUCCEEDED` döner.

#### T18: Ödeme başlatma
- **Amaç:** Çift tıklamaya dayanıklı ödeme başlangıcı.
- **Yapılacaklar:** `payment_db` Flyway: `payments`, `payment_events`, `outbox`, `shedlock`. `POST /orders/{orderId}/payments` (`Idempotency-Key` zorunlu, 202 döner). Akış: `payments` tablosuna `INSERT ... ON CONFLICT DO NOTHING`, çakışmada kayıtlı durumu döner. Yeni insert ise OpenFeign ile (`@FeignClient(name = "booking-service")`, Eureka adıyla, statik URL yok) `booking-service` `POST /internal/orders/{id}/begin-payment` çağrılır (CAS `HELD → PAYMENT_PENDING`, süresi dolmuşsa 410). Ardından `PaymentProviderClient.charge` aynı idempotency key'iyle çağrılır. Timeout olursa ödeme `PENDING` kalır, yeni ödeme başlatılmaz. `booking-service` tarafında `begin-payment` endpoint'i `X-Internal-Token` ile korunur.
- **Dokunulacak:** `payment-service/`, `booking-service/.../controller/internal`.
- **Verify:** `./gradlew :payment-service:test --tests '*PaymentInitiationIT'`. Testler: aynı key iki istek mock sağlayıcıya 1 çağrı yapar (`/internal/mock/payment/stats`). Farklı key ile aynı order için ikinci ödeme kurulamaz ve mevcut ödeme döner. Süresi dolmuş order 410 alır ve mock sağlayıcı hiç çağrılmaz. Mock timeout verirse ödeme `PENDING` kalır.

#### T19: Outbox poller
- **Amaç:** Olayların kaybolmadan Kafka'ya taşınması.
- **Yapılacaklar:** `common` içinde `OutboxPoller` (`@Scheduled` 200 ms): `SELECT ... FOR UPDATE SKIP LOCKED LIMIT 100`, idempotent Kafka producer (`acks=all`), `key = aggregate_id`, başarıda `published_at` yazar. `booking-service` ve `payment-service` kendi `OutboxStore` uygulamalarını yazar. Yayınlanmamış satır sayısı için metrik ekle.
- **Dokunulacak:** `common/.../outbox`, `booking-service/.../outbox`, `payment-service/.../outbox`.
- **Verify:** `./gradlew :booking-service:test --tests '*OutboxPollerIT'`. Testler: 2 poller aynı anda 1.000 satırı işler, hepsinin `published_at` değeri dolar ve Kafka'da her mesaj en az bir kez bulunur. Producer'ın ortasında çökme simülasyonunda mesaj kaybolmaz (tekrar olabilir).

#### T20: Webhook ve `PAID` sonlandırması
- **Amaç:** Ödeme sonucunun bilete dönüşmesi.
- **Yapılacaklar:**
  - `payment-service`: `POST /webhooks/payments` (HMAC doğrulaması, `provider_event_id` UNIQUE ile tekrar eleme), ödemeyi `SUCCEEDED` veya `FAILED` yapar, outbox'a `PaymentSucceeded` veya `PaymentFailed` yazar (`payment-events` topic'i).
  - `booking-service`: `PaymentResultConsumer` tek transaction'da: order `PAID`, `event_seats` `SOLD`, `tickets` (benzersiz `qr_code`), outbox `OrderPaid`, `processed_messages` kaydı. Ardından Redis `mark_sold`.
  - `PaymentFailed` gelirse süre kaldıysa order `HELD`'e döner, kalmadıysa `EXPIRED` olur.
  - Order `EXPIRED` iken başarı gelirse outbox'a `RefundRequested` yazılır, koltuk satılmaz. `payment-service` bu olayı tüketip `PaymentProviderClient.refund` çağırır.
- **Dokunulacak:** `payment-service/.../webhook`, `booking-service/.../consumer`, `.../service`.
- **Verify:** `./gradlew :booking-service:test --tests '*PaymentFinalizationIT'`. Testler: başarılı ödeme sonrası order `PAID`, `tickets` sayısı koltuk sayısına eşit, koltuklar `SOLD`. Aynı webhook veya aynı Kafka mesajı iki kez gelirse tek bilet seti oluşur. Geçersiz imza 401 döner. `EXPIRED` order için gelen başarı iade olayı üretir ve koltuk satılmaz.

#### T21: Reconciliation ve `UNKNOWN`
- **Amaç:** Callback kaybolsa bile gerçeğe ulaşmak.
- **Yapılacaklar:** `PaymentReconciler` (`@Scheduled`, ShedLock): 60 sn'den eski `PENDING` ödemeler için `PaymentProviderClient.getStatus` sorgusu, aralık 60 sn, 2 dk, 5 dk. Sonuç T20'deki aynı yoldan işlenir. 30 dk (config) sonra belirsizse ödeme `UNKNOWN` olur, metrik artar, koltuk bırakılmaz. `booking-service` `GET /orders/{id}` order `PAYMENT_PENDING` iken `payment-service` `POST /internal/payments/by-order/{id}/check` çağırır (order başına 5 sn'de en fazla 1).
- **Dokunulacak:** `payment-service/.../job`, `booking-service/.../controller`.
- **Verify:** `./gradlew :payment-service:test --tests '*ReconciliationIT'` (aralıklar test config'iyle kısaltılır). `dropWebhookRate=1` iken ödeme reconciliation ile `SUCCEEDED` olur ve order `PAID` olur. Mock sürekli belirsiz dönerse ödeme `UNKNOWN` olur ve koltuk `PAYMENT_PENDING` kalır, sweeper bırakmaz.

#### T22: Yarış testleri ve invariant kontrolü
- **Amaç:** Değişmez kuralın otomatik denetimi.
- **Yapılacaklar:** `ExpiryVsPaymentRaceIT`: sweeper ile `begin-payment` 200 iterasyon eş zamanlı yarışır, her iterasyonda yalnızca biri kazanır. `scripts/invariant-check.sql` yaz (CLAUDE.md §5'te tanımlı 5 sorgu; ihlal yoksa hiç satır döner), `make invariants` hedefini bağla. `scripts/e2e-happy-path.sh`: hold, ödeme, webhook, bilet akışını `curl` ile koşar.
- **Dokunulacak:** `booking-service/src/test`, `scripts/`, `Makefile`.
- **Verify:** `./gradlew :booking-service:test --tests '*ExpiryVsPaymentRaceIT'`. Servisler çalışırken `scripts/e2e-happy-path.sh` exit 0 ve ardından `make invariants` hiç satır döndürmez.

### Faz 4: Waiting room ve geçit

#### T23: Kuyruk, çekiliş ve sıra
- **Amaç:** Adil sıralama ve O(1) poll.
- **Yapılacaklar:**
  - `POST /events/{id}/queue/join`: satış başlamadan önce 425 döner. Çekiliş penceresinde (dev 30 sn, prod 5 dk) `ZADD queue:{e} NX <rastgele skor> <userId>` yazar. Pencereden sonra skor geliş zamanı olur (sona eklenir). Aynı kullanıcı tekrar join ederse aynı kayıt döner. Yanıt: HMAC imzalı `queueToken`.
  - `GET /events/{id}/queue/status`: pencere sürerken `LOTTERY`. Pencere kapandıktan sonra kullanıcının ilk poll'unda tek `ZRANK` çalışır, rank yeni `queueToken` içine yazılır ve `retryAfter` rastgele dağıtılır. Sonraki poll'lar token'dan okur: `position = rank - served`. `served` Redis'ten 1 sn'de bir okunup bellekte tutulur.
- **Dokunulacak:** `queue-service/`.
- **Verify:** `./gradlew :queue-service:test --tests '*QueueJoinIT' --tests '*QueueStatusIT'`. Testler: aynı kullanıcı iki join yapınca ZSET'te tek üye vardır. Seed'li rastgelelikle pencere içindeki sıra geliş sırasından farklıdır. Pencere sonrası join'ler en sonda ve FIFO'dur. Rank dondurulduktan sonra poll başına Redis komutu sayısı 0'dır.

#### T24: Admission controller ve access token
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

#### T25: `api-gateway` ve kötüye kullanım koruması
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

#### T26: Uygulama container'ları ve edge entegrasyonu
- **Amaç:** Tüm sistem `docker compose` ile uçtan uca çalışsın.
- **Yapılacaklar:** `config-server` ve `discovery-server` dahil her uygulama için multi-stage Dockerfile (Temurin 21 JRE, Gradle `bootJar` ve katmanlı jar, Gradle cache'i ayrı katman). Compose `apps` profile'ı: `config-server` (`./config-repo` salt-okunur bind mount, `CONFIG_REPO_PATH=/config-repo`) ve `discovery-server` önce başlar ve `healthy` olur. Diğer uygulamalar `depends_on` ile bu ikisi, PostgreSQL, Redis, Kafka ve `kafka-init` hazır olmadan başlamaz (`CONFIG_SERVER_URL=http://config-server:8888`, `SPRING_PROFILES_ACTIVE=docker`). Readiness healthcheck: `/actuator/health/readiness`. `docker` Spring profili container-içi adresleri kullanır. `edge` upstream'i `api-gateway` olur. `scripts/e2e-happy-path.sh` `edge` (8080) üzerinden çalışır. README'ye uygulama portlarını ekle.
- **Dokunulacak:** her modülün `Dockerfile`'ı, `docker-compose.yml`, `scripts/`, `README.md`.
- **Verify:** `docker compose --profile apps up -d --build --wait` exit 0 ve tüm container'lar `healthy`. `scripts/e2e-happy-path.sh` `edge` üzerinden exit 0. `make invariants` temiz. `scripts/check-readme-ports.sh` exit 0.

### Faz 5: Ödeme sonrası akış

#### T27: `notification-service`
- **Amaç:** Bilet e-postası, çift gönderim olmadan.
- **Yapılacaklar:** `notification_db`: `processed_messages (consumer, message_id PK)`, `email_dispatch (email_key UNIQUE, status SENDING|SENT)`. `mock_emails (id, email_key, to_address, subject, body, sent_at)` (UNIQUE yok, çift gönderim görünür olsun). `EmailSender` arayüzü ve tek uygulaması `MockEmailSender` (`app.external.email.mode=mock`, varsayılan): e-postayı `mock_emails`'e yazar ve loglar, SMTP yok. Ayarlar `app.mock.email.*` ve `POST /internal/mock/email/config` (`failRate`, `latencyMs`). `GET /internal/mock/emails?orderId=` gönderilenleri listeler (iki endpoint `X-Internal-Token` ister). `order-events` consumer'ı `OrderPaid` olayında `EmailSender` ile bilet e-postası yollar. `email_key = orderId:TICKET`. Spring Kafka `DefaultErrorHandler`: 5 deneme, üstel bekleme, ardından `order-events.DLT`. Gönderim ile commit arasındaki çökme için `SENDING` kayıtları yeniden denemede kontrol edilir.
- **Dokunulacak:** `notification-service/`.
- **Verify:** `./gradlew :notification-service:test --tests '*NotificationIT'`. Testler: `OrderPaid` `mock_emails`'te bir kayıt üretir. Aynı mesaj iki kez işlenirse kayıt sayısı 1 kalır. `failRate=1` ile kısa bir e-posta kesintisi (retry süresi içinde) simüle edilip sonra `0` yapılırsa bekleyen mesaj teslim edilir. Zehirli mesaj 5 denemeden sonra `order-events.DLT`'ye düşer.

#### T28: `invoice-service`
- **Amaç:** Siparişe tek fatura.
- **Yapılacaklar:** `invoice_db`: `invoices (id, order_id UNIQUE, invoice_no bigint sequence, amount_cents, created_at)` ve `processed_messages`. `OrderPaid` tüketir, idempotent fatura üretir. `GET /invoices/by-order/{orderId}`.
- **Dokunulacak:** `invoice-service/`.
- **Verify:** `./gradlew :invoice-service:test --tests '*InvoiceIT'`. Aynı olay iki kez gelse tek fatura vardır. Fatura numaraları artan ve benzersizdir.

#### T29: `reporting-service`
- **Amaç:** Yakın gerçek zamanlı satış raporu.
- **Yapılacaklar:** `reporting_db`: `sales_by_minute (event_id, minute, orders_count, seats_count, revenue_cents, PK(event_id, minute))` ve `processed_messages`. `OrderPaid` tüketir ve upsert eder. `GET /reports/sales?eventId=`.
- **Dokunulacak:** `reporting-service/`.
- **Verify:** `./gradlew :reporting-service:test --tests '*ReportingIT'`. 100 olay ve 20 tekrar gönderimden sonra toplamlar yalnızca 100 olayı yansıtır.

### Faz 6: Gözlem, dayanıklılık, yük

#### T30: Gözlemlenebilirlik
- **Amaç:** Zayıf noktaların metrikle görünmesi.
- **Yapılacaklar:** Micrometer metrikleri: `hold_attempts_total{result}`, `hold_pg_conflict_total` (Redis geçti, PostgreSQL reddetti), `redis_lua_hold_seconds`, `orders_by_status`, `payments_pending_older_than_5m`, `payment_provider_call_seconds`, `queue_active_sessions`, `queue_served`, `queue_poll_seconds`, `outbox_unpublished_count`. Compose `observability` profile'ı: Prometheus (9090) ve Grafana (3000), scrape konfigürasyonu, provisioning ile "Weak Points" dashboard'u (Redis envanter, ödeme sağlayıcı, admission controller panelleri).
- **Dokunulacak:** `config-repo/application.yml` ve ilgili `config-repo/<modül>.yml`, `infra/prometheus`, `infra/grafana`, `docker-compose.yml`, `README.md`.
- **Verify:** `curl -s localhost:8103/actuator/prometheus | grep hold_pg_conflict_total`. `curl -s localhost:9090/api/v1/targets` içinde tüm hedefler `up`. `curl -s -u admin:admin localhost:3000/api/search?query=Weak` dashboard'u döner.

#### T31: Hata senaryosu tatbikatları
- **Amaç:** Failure davranışlarının otomatik doğrulanması.
- **Yapılacaklar:** `scripts/chaos/` altında senaryo script'leri. Her biri PASS veya FAIL basar ve sonunda `make invariants` çalıştırır. Senaryolar: (a) aktif hold'lar varken `redis-inventory` `FLUSHALL`, ardından rebuild. (b) mock ödeme sağlayıcıya `timeoutRate=1` ve `dropWebhookRate=1` ver, sonra sıfırla, reconciliation `PAID` yapsın. (c) mock e-postaya `failRate=1` ver, sonra sıfırla, e-posta gitsin ve bilet e-posta kesintisinde de DB'de dursun. Mock kontrol uçları servis portlarından çağrılır (gateway'den değil). (d) `booking-service` container'ını hold sırasında öldür, geçici TTL yetim anahtarı temizlesin. (e) `redis-queue` durdur, status 503 olsun, geri gelince devam etsin. (f) PostgreSQL'i yeniden başlat, servisler toparlansın. (g) `discovery-server`'ı durdur: çalışan servisler ve gateway yönlendirmeye devam eder (istemci cache'i), sunucu dönünce kayıtlar geri gelir. (h) `config-server`'ı durdur: çalışan servisler etkilenmez, yeniden başlatılan servis fail-fast ile hata verir, sunucu dönünce başlar. `make chaos` hepsini sırayla koşar.
- **Dokunulacak:** `scripts/chaos/`, `Makefile`.
- **Verify:** `make chaos` exit 0 ve her senaryo PASS.

#### T32: Yük ve eşzamanlılık testi
- **Amaç:** Yerel ölçekte çift satış olmadığını kanıtlamak.
- **Yapılacaklar:** k6 senaryosu (compose `loadtest` profile'ı): 2.000 koltuklu etkinlik, 5.000 sanal kullanıcı, akış `dev-token`, `join`, poll, `hold`, `pay` (mock sağlayıcı), sold-out'a kadar. Eşikler: invariant ihlali 0, 5xx oranı %1'in altında, hold p95 < 300 ms (yerel, tahmin). Sold-out sonrası kuyruktakiler `SOLD_OUT` görür.
- **Dokunulacak:** `loadtest/`, `docker-compose.yml`, `Makefile`.
- **Verify:** `make load` k6 eşiklerini geçer (exit 0) ve ardından `make invariants` hiç satır döndürmez.

#### T33: Dokümantasyon ve kabul
- **Amaç:** Projeyi kapatmak.
- **Yapılacaklar:** `docs/architecture.md` (ASCII akış diyagramları), `docs/adr/` altında 9 kısa karar kaydı (config-server ve Eureka, hold iki katmanı, state machine ve CAS, TTL ve grace, waiting room, outbox poller, payment idempotency, fail-closed, edge cache), `docs/runbook.md` (3 zayıf nokta için ilk müdahale ve metrikler), README son hâli, `TASKS.md` tümü işaretli.
- **Dokunulacak:** `docs/`, `README.md`, `TASKS.md`.
- **Verify:** Temiz klon simülasyonu: `make reset && make up && make build && make test && docker compose --profile apps up -d --build --wait && make e2e && make chaos && make load` hepsi exit 0.

---

## 3. Yerel altyapı (Docker)

Hedef: `cp .env.example .env && docker compose up -d --wait` komutu, tüm altyapıyı ve izleme UI'larını sağlıklı hâlde ayağa kaldırsın. Uygulamalar önce host'ta (`make run SVC=...`), T26'ten sonra container'da (`--profile apps`) koşar.

### 3.1 Port haritası (host)

| Servis | Container adı | Host portu | Container-içi adres | Amaç | UI / erişim |
|---|---|---|---|---|---|
| PostgreSQL 17 | `ctp-postgres` | 5432 | `postgres:5432` | 5 veritabanı | Adminer: http://localhost:8081 |
| Redis (queue) | `ctp-redis-queue` | 6379 | `redis-queue:6379` | waiting room, rate limit, ShedLock | RedisInsight: http://localhost:5540 |
| Redis (inventory) | `ctp-redis-inventory` | 6380 | `redis-inventory:6379` | koltuk hold anahtarları | RedisInsight: http://localhost:5540 |
| Kafka 3.9 (KRaft) | `ctp-kafka` | 9094 (EXTERNAL) | `kafka:9092` (INTERNAL) | olay yolu | Kafka UI: http://localhost:8089 |
| Kafka init | `ctp-kafka-init` | none | none | topic oluşturur, biter | none |
| Kafka UI | `ctp-kafka-ui` | 8089 | `kafka-ui:8080` | topic, mesaj, consumer group izleme | http://localhost:8089 |
| RedisInsight | `ctp-redisinsight` | 5540 | `redisinsight:5540` | iki Redis'i görüntüleme | http://localhost:5540 |
| Adminer | `ctp-adminer` | 8081 | `adminer:8080` | SQL arayüzü | http://localhost:8081 |
| edge (nginx, CDN emülasyonu) | `ctp-edge` | 8080 | `edge:80` | istemci giriş noktası | http://localhost:8080 |
| Prometheus (`observability`) | `ctp-prometheus` | 9090 | `prometheus:9090` | metrik | http://localhost:9090 |
| Grafana (`observability`) | `ctp-grafana` | 3000 | `grafana:3000` | dashboard (admin / admin) | http://localhost:3000 |

Uygulama portları (host'ta ve `apps` profile'ında aynı):

| Modül | Port | Modül | Port |
|---|---|---|---|
| `api-gateway` | 8100 | `payment-service` (mock ödeme sağlayıcı dahil) | 8104 |
| `queue-service` | 8101 | `notification-service` (mock e-posta dahil) | 8105 |
| `catalog-service` | 8102 | `invoice-service` | 8106 |
| `booking-service` | 8103 | `reporting-service` | 8107 |
| `config-server` (JSON uçları: http://localhost:8888/booking-service/local) | 8888 | `discovery-server` (Eureka dashboard: http://localhost:8761) | 8761 |

Host portu doluysa `.env` içindeki `*_PORT` değişkenini değiştir.

### 3.2 Bağlantı bilgileri (dev, `.env.example` varsayılanları)

- PostgreSQL: kullanıcı `ticketing`, parola `ticketing`, veritabanları `booking_db`, `payment_db`, `notification_db`, `invoice_db`, `reporting_db`. Ek salt-okunur kullanıcı `catalog_ro` / `catalog_ro` (yalnızca `booking_db` SELECT).
- Adminer girişi: System `PostgreSQL`, Server `postgres`, kullanıcı `ticketing`, parola `ticketing`, veritabanı `booking_db`. `ADMINER_DEFAULT_SERVER=postgres` ile server alanı hazır gelir.
- RedisInsight, ilk açılışta bağlantıları elle ekletir. README'ye iki bağlantıyı yaz: host `redis-queue` port `6379`, host `redis-inventory` port `6379` (RedisInsight aynı Docker ağında olduğu için container-içi adresler kullanılır, host portları değil).
- Kafka: host'ta koşan uygulama `localhost:9094`, container'daki uygulama `kafka:9092` kullanır. Kafka UI cluster adı `local`, bootstrap `kafka:9092`.
- Spring profilleri: `local` (host'ta çalışan uygulama, `localhost` adresleri), `docker` (container-içi adresler). Adresler `config-repo/application-local.yml` ve `application-docker.yml` içindedir.
- Config Server: host'ta `http://localhost:8888`, container'da `http://config-server:8888`. Eureka: `http://localhost:8761/eureka` ve `http://discovery-server:8761/eureka`.
- Host'ta koşan ve container'da koşan uygulamaları **karıştırma**: Eureka'ya kayıtlı adresler diğer tarafa ulaşamaz. Ya `make local-up` ya da `--profile apps`.

### 3.3 Compose kuralları

1. **Sağlık kontrolü:** her servis `healthcheck` taşır.
   - `postgres`: `pg_isready -U ticketing -d postgres`.
   - `redis-*`: `redis-cli ping`.
   - `kafka`: `/opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092`.
   - `kafka-ui`, `adminer`, `redisinsight`, `edge`: `wget -q --spider` veya `curl -f` ile kendi HTTP portuna. İmajda `wget` ve `curl` yoksa servis için healthcheck'i atlama, imajın barındırdığı bir aracı kullan veya `depends_on` ile bağımlı olduğu servisi `service_healthy` bekletip README'ye "healthcheck yok, sebebi: ..." diye not düş.
   - Uygulamalar (T26): `/actuator/health/readiness`.
2. **Başlatma sırası:** `depends_on` + `condition: service_healthy`. `kafka-init` Kafka sağlıklı olunca koşar. Uygulamalar `kafka-init: service_completed_successfully` ve diğer altyapılar için `service_healthy` bekler. UI servisleri ilgili servise `service_healthy` ile bağlanır.
3. **Host'ta koşan uygulama için:** `make run SVC=...` önce `scripts/wait-for-infra.sh` çalıştırır (T07'den sonra `--platform` ile Config Server ve Eureka'yı da bekler).
4. **Kalıcılık:** adlandırılmış volume'lar (`pgdata`, `redisinv-data`, `redisq-data`, `kafka-data`, `redisinsight-data`). `make reset` hepsini siler.
5. **Redis ayarları:** `redis-inventory`: `--appendonly yes --appendfsync everysec --maxmemory-policy noeviction`. `redis-queue`: `--appendonly yes --maxmemory-policy noeviction`.
6. **PostgreSQL:** `-c max_connections=300`. Init script'leri `infra/postgres/init/` altından `docker-entrypoint-initdb.d`'ye bağlanır.
7. **Kafka:** `apache/kafka` imajı, KRaft tek node. İki listener: `INTERNAL://kafka:9092`, `EXTERNAL://localhost:9094`. Topic'ler: `order-events` (6 partition), `payment-events` (6), `order-events.DLT` (1), `payment-events.DLT` (1). `kafka-init` `--if-not-exists` kullanır.
8. **Profile'lar:** varsayılan (altyapı + UI + edge), `apps`, `observability`, `loadtest`.
9. **İmaj sürümleri:** `:latest` kullanma. Her imaj için etiketin gerçekten var olduğunu `docker pull` ile doğrula ve sabit etiketi compose'a yaz. Başlangıç önerileri: `postgres:17-alpine`, `redis:7.4-alpine`, `apache/kafka:3.9.0`, `provectuslabs/kafka-ui:v0.7.2`, `adminer:5`, `nginx:1.27-alpine`; `redis/redisinsight` için güncel sabit etiketi kendin seç.
10. **Container adları** sabittir (`ctp-*`), Verify komutları bunlara dayanır.

### 3.4 Başlatma adımları (README'ye aynen yazılacak)

```bash
cp .env.example .env
docker compose up -d --wait          # altyapı + UI'lar, hepsi healthy olunca döner
make seed                            # 50.000 koltuklu etkinlik (T09 sonrası)
make platform-up                     # config-server + discovery-server (T07 sonrası)
make local-up                        # platform + tüm uygulamalar host'ta, log'lar .run/ altında (T26'ya kadar)
make run SVC=booking-service         # tek uygulamayı ön planda başlat
docker compose --profile apps up -d --build --wait   # T26 sonrası: uygulamalar da container'da
docker compose --profile observability up -d --wait  # Prometheus + Grafana
make reset                           # her şeyi volume'larla siler
```

### 3.5 `edge` yönlendirme notu

- T11: nginx `/api/catalog/` isteklerini önek keserek `host.docker.internal:8102`'ye iletir (`extra_hosts: host.docker.internal:host-gateway`). Cache kuralları: `/api/catalog/events/*/seatmap` ve `.../availability`.
- T16: `availability` için `proxy_cache_valid 200 2s`.
- T26: tüm `/api/` trafiği önek kesilmeden `api-gateway:8100`'e gider, cache kuralları aynen kalır. Bu geçişi `EDGE_UPSTREAM` ortam değişkeni ile yap.

---

## 4. CLAUDE.md içeriği

Aşağıdaki bloğu (dış çit hariç) repo kökünde `CLAUDE.md` olarak kaydet.

````markdown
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
````

---

## 5. Brief sonu

T00'dan başla. Her task'ı Verify geçince commit'le, `TASKS.md`'de işaretle ve bir sonrakine geç.
