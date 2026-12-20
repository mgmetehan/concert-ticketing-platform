# Varsayımlar

Her varsayım tek cümle.

- Gradle 9.9.4 kullanıldı (wrapper); Spring Boot 4.2 eklentisi Gradle 8.14+ veya 9.x ister, 9.9.4 yazım anındaki güncel sürümdür.
- Boot BOM'u `common` modülünde (Boot plugin'siz kütüphane) `SpringBootPlugin.BOM_COORDINATES` ile alınır, uygulamalarda plugin zaten ekler.
- Java paket adı kısa servis adıdır (`com.concertticketing.booking` gibi), modül adı `booking-service` kalır.
- `.gitignore` içindeki `*.jar` kuralına `gradle-wrapper.jar` için istisna eklendi.
- T00'da her modülün yerel `application.yml`'i port ve virtual thread ayarını taşır; T05/T07 bunları `config-repo/`'ya taşır.
- `TASKS.md` ve `CLAUDE.md` `docs/brief.md`'den birebir türetildi (Bölüm 2 ve Bölüm 4 bloğu).
- `scripts/check-config-repo.sh` yalnızca anahtarı `password|secret|token|key` ile biten satırlara bakar, böylece `access-token-minutes` gibi sabitler gizli sayılmaz.
- Config-repo'daki gizli placeholder'larda varsayılan değer yoktur (`${APP_INTERNAL_TOKEN}`); `make run` ve yerel script'ler `.env`'i yükler.
- Adresler `infra.*` anahtarlarıyla profil dosyalarında tutulur, `<modül>.yml` bunları `${infra.postgres.url}/booking_db` gibi birleştirir.
- Config import ana `application.yml`'de `on-profile: "!test"` belgesindedir; `application-test.yml` ile `spring.config.import` boşaltmak import'u engellemediği için (profil dosyaları sonra yüklenir) böyle yapıldı.
- Booking smoke test (`BookingServiceApplicationTest`) kaldırıldı: context artık PostgreSQL ister, `AbstractIntegrationTest` tabanlı IT'ler context yüklemesini zaten kapsar.
- Entity'lerde yalnızca Seat/Event→Venue ve Ticket→Order ilişkileri `LAZY` ManyToOne'dur; `event_seats.order_id` ve `orders.event_id` düz id kolonudur (CAS sorguları ve 50.000 satırlık okumalar için).
- Catalog controller yolları servis içi `/events/...` (gateway/edge `/api/catalog` önekini keser); seatmap zarfsız ham JSON döner (CDN statik içeriği), event detayı `ApiResponse` zarfındadır.
- Redis `holdId` = `userId:Idempotency-Key` (order id Redis yazımından sonra belli olduğu için); aynı anahtarla gelen tekrar istek, farklı koltuk istese bile mevcut order'ı döner (201 yeni, 200 tekrar).
- Kullanıcının süresi dolmuş ama süpürülmemiş HELD order'ı, yeni hold isteğinde hemen EXPIRED yapılır (kısmi UNIQUE yüzünden); sweeper (T15) aynı `OrderLifecycleService.expireHeldOrder` yolunu kullanır.
- `GlobalExceptionHandler` `ResponseEntityExceptionHandler`'dan türer: Spring MVC hataları (404, 405, 400...) durum kodunu koruyarak `ApiResponse` zarfına girer.

## Gözlemler

(İlgisiz ölü kod gözlemleri buraya.)
- T17: `getStatus` için ek bir mock ayarı `statusUnknownRate` eklendi (T21'in "sağlayıcı belirsiz dönerse" senaryosu için); `timeoutRate` yalnızca `charge`'ı etkiler, çünkü T17 testi timeout sonrası `getStatus`'un `SUCCEEDED` dönmesini ister.
- T17: Mock webhook `eventId`'si `evt_<providerRef>`'tir; tekrar ve yinelenen gönderimler aynı `provider_event_id`'yi taşır, böylece `payment_events` UNIQUE'i tekilleştirir. Başarısız (decline) ödeme için de webhook gider.
- T18: `payments.amount_cents` INITIATED anında bilinmediği için null'a izin verir; `begin-payment` yanıtındaki `totalCents` ile `PENDING` geçişinde yazılır. Akış spec sırasını izler: önce `INSERT ... ON CONFLICT DO NOTHING`, çakışmadaki kayıt (aynı key ya da aynı order'daki aktif ödeme) olduğu gibi döner.
- T18: `begin-payment` hata verirse (410/409/5xx) ödeme `INITIATED → FAILED` yapılır ve kullanıcı yeni key ile tekrar deneyebilir. Okuma timeout'unda booking tarafı `PAYMENT_PENDING`'e geçmiş olabilir; `begin-payment` idempotent olduğu için tekrar güvenlidir.
- T18: `PAYMENT_PENDING` koltukları PG'de `hold_expires_at = now() + 100 yıl`, Redis'te 36.500 gün TTL ile dondurulur; `orders.hold_expires_at` özgün süreyi korur (T20 `PAYMENT_PENDING → HELD` dönüşünde koltuk süresi buradan geri yazılır).
- Gözlem (T18): `begin-payment` sonrası hiç tahsilat denenmeden kalan `PAYMENT_PENDING` order (ör. payment-service çökmesi) şimdilik elle ya da T21'de ele alınmalı; sweeper `PAYMENT_PENDING`'e dokunmaz.
- T19: `OutboxStore` uygulaması her serviste ayrı yazılmak yerine `common`'daki `JdbcOutboxStore` olarak ortaktır (iki servisin `outbox` tablosu aynı yapıdadır, DRY). `OutboxPoller` bean'i her serviste `config/OutboxConfig` ile kurulur.
- T19: Testcontainers 2.x `KafkaContainer` ile `apache/kafka:3.9.0` bu ortamda açılmadı (advertised.listeners 0.0.0.0 hatası); `OutboxPollerIT` `ConfluentKafkaContainer("confluentinc/cp-kafka:7.5.0")` kullanır. Çalışma zamanı Kafka'sı yine `apache/kafka:3.9.0`'dır.
- T19: Poller bir turda gönderdiği mesajların ilk hatasından sonrasını `published_at` ile işaretlemez (sıra korunur); commit öncesi çökme tekrar üretir, kayıp üretmez.
- T20: `OrderPaidEvent.contactEmail` boş olabilir (hold isteğinde e-posta zorunlu değil); e-posta servisi adres yoksa göndermez.
- T20: Başarılı ödeme yalnızca `PAYMENT_PENDING` order'ı `PAID` yapar. `EXPIRED`, `CANCELLED` ya da `HELD`'e dönmüş order için gelen başarı `RefundRequested` üretir (para çekilmiş, koltuk satılmaz).
- T20: Biletler `INSERT ... SELECT` ile `event_seats`'in SOLD satırlarından tek ifadede üretilir; `qr_code` PostgreSQL `gen_random_uuid()` (tireleri atılmış 32 karakter). Koltuk/bilet sayısı order'daki koltuk sayısıyla eşleşmezse transaction geri alınır.
- T20: Webhook'ta ödeme `idempotencyKey` ile bulunur (timeout'ta `provider_ref` yazılamamış olabilir); `provider_ref` webhook ile tamamlanır. Webhook ve reconciliation aynı `PaymentResultService.settle` yolunu kullanır.
- T20: Kafka tüketici hataları 3 denemeden sonra `<topic>.DLT` (partition 0) topic'ine gider.
- T21: `payments` tablosunda deneme sayacı kolonu olmadığı için reconciliation denemeleri `payment_events`'e `type='RECONCILE_CHECK'` satırı olarak yazılır; deneme sayısı ve son deneme zamanı buradan türer (ilk kontrol 60 sn, ikincisi 120 sn, sonrakiler 300 sn aralıkla). `UNKNOWN` ödemeler artık sorgulanmaz; gerçek sonuç webhook ile gelirse `UNKNOWN`'dan çıkılır.
- T21: Timeout nedeniyle `provider_ref` yazılamamış ve webhook'u gelmemiş ödeme, aynı `idempotencyKey` ile `charge` tekrar çağrılarak çözülür (sağlayıcı aynı ödemeyi/ref'i döner, yeni tahsilat yapmaz).
- T21: Order başına ödeme kontrolü throttle'ı `redis-inventory` üzerinde `paycheck:{orderId}` (SET NX PX 5000) anahtarıdır; `GET /orders/{id}` ödeme servisi hata verse de 200 döner, sonuç Kafka'dan da gelir.
- T21: "`dropWebhookRate=1` iken order reconciliation ile `PAID` olur" akışı servisler arası olduğu için parça parça doğrulanır: `ReconciliationIT` (ödeme `SUCCEEDED` + `PaymentSucceeded` outbox) ve `PaymentFinalizationIT` (olaydan `PAID`); uçtan uca `scripts/e2e-happy-path.sh` (T22).
- T22: `make invariants` psql'i `-tA` ile çalıştırır (başlık ve "(0 rows)" yok); çıktı boş değilse hata kodu döner. Yarış testi 200 iterasyonda süreyi 0-15 ms sınırında bırakır; sweeper'ın `expireIfStale` ve `begin-payment`'ın `beginPayment` CAS koşulları (`hold_expires_at < now()` / `> now()`) satır kilidiyle karşılıklı dışlayıcıdır.
- T22: Dev'de Eureka istemci fetch aralığı 5 sn ve loadbalancer cache TTL 5 sn'dir (`config-repo/application.yml`); aksi halde yeni açılan servis, çağıranın önbelleğine 30 sn geç düşer.
- T23: Satış açılış zamanı `redis-queue`'da `sale:{e}` (epoch ms) anahtarındadır ve `POST /internal/admin/queue/{e}/sale-start?at=<ISO>` ile yazılır (queue-service `booking_db`'ye dokunmaz). Anahtar yoksa ya da zaman gelmediyse join 425 döner.
- T23: Sıra 1 tabanlıdır (`rank = ZRANK + 1`), `position = rank - served`; `position <= 0` ise sıra gelmiştir (spec'teki `rank <= served`). Pencere sonrası skor `lotteryWindowMs + INCR qseq:{e}` (Lua'da atomik) olduğundan lottery üyelerinin hep arkasında ve aynı milisaniyede bile kesin FIFO'dur.
- T23: `redis-queue` erişilemezse (`DataAccessException`) `QueueExceptionHandler` 503 + `Retry-After` döner (fail-closed); `served` önbelleği Redis hatasında bayat değer sunmaz.
- T23: `ErrorCode.TOO_EARLY(425)` ve `SERVICE_UNAVAILABLE(503)` common'a eklendi.
- T24: `active:{e}` yalnızca claim edilmiş oturumları sayar; `served` her saniye `min(adım, cap - aktif, kuyrukta çağrılmamış kişi)` kadar ilerler (kuyruğun önüne geçmez). Sert tavan claim Lua'sında atomiktir (`ZCARD >= cap` ise bekle), bu yüzden `served` claim gecikmesiyle öne geçse bile `active` cap'i aşmaz.
- T24: Claim hakkı pozisyonla ölçülür: `claimSlots = admission-step x claim-window-seconds` (dev 50 x 180); `served - rank > claimSlots` olan hayalet kullanıcı sona yazılır ve yeni rank'lı `queueToken` alır. `accessToken` claim'leri: `sub`, `eid`, `typ=access`, 15 dk; aktif oturum yeniden poll'da yeni slot harcamaz.
- T24: queue-service Kafka tüketicisi `order-events`'ten `OrderPaid`, `HoldExpired`, `HoldReleased` ile kullanıcının aktif slotunu bırakır; `redis-queue` komut zaman aşımı 2 sn (kuyruk Redis'i takılırsa 503, fail-closed). Admission job ve tüketici `app.jobs.enabled=false` iken yoktur (testler elle çağırır).
- T24: `booking-service` access token'ı `X-Access-Token` header'ında bekler ve `typ=access`, kullanıcı ve etkinlik eşleşmesini arar; `app.security.access-token.enabled` config-repo'da `true`, testlerde varsayılan `false` (`AccessTokenIT` açar). `e2e-happy-path.sh` satışı 2 dk geriye açıp kuyruktan accessToken alır.
- T25: Gateway reactive olduğu için katman kuralları (ServiceImpl/Repository ayrımı, DTO sınıfı) orada uygulanmadı: filtreler ve tek controller (`AuthController`) doğrudan çalışır. `common`'ın servlet `GlobalExceptionHandler`'ı gateway'de devrede olmadığından küçük bir `GatewayExceptionHandler` vardır; filtreler reddi aynı `ApiResponse` zarfıyla yazar. `ErrorCode.TOO_MANY_REQUESTS(429)` eklendi.
- T25: JWT sözleşmesi: `sub` = userId, `typ=user`, `reg` (kayıtlı mı), HS256 (`TokenSigner`, ortak `app.security.token-signing-key`). `typ` zorunlu olduğundan aynı anahtarla imzalı `queueToken`/`accessToken` Authorization olarak kabul edilmez. `registered=false` token'ı verilir ama her istekte 403 alır. `dev-token` yalnızca `local`/`docker` profillerinde vardır, süresi `app.gateway.dev-token-minutes` (60).
- T25: Kimlik kapısı herkese açık tek istisnayı bilir: `GET /api/catalog/**` (CDN'in herkes için önbelleğe aldığı katalog okumaları); diğer tüm rotalar JWT ister. İstemciden gelen `X-User-Id` ve `X-Internal-Token` her istekte silinir, `X-User-Id` JWT'den yazılır; yol `/internal/` içeriyorsa 404 (rotalar öneki kestiği için `/api/booking/internal/**` aksi halde servise ulaşırdı).
- T25: Rate limit `redis-queue` üzerinde Lua token bucket'tır (`rl:user:{id}`, `rl:ip:{ip}`, `rl:device:{id}`), zamanı Redis `TIME` verir. Kova değerleri (kullanıcı 20/10 sn, IP 100/50 sn, cihaz 30/15 sn: kapasite/dolum) ölçülmemiş dev varsayılanlarıdır, `config-repo/api-gateway.yml`'de ayarlanır. IP, edge'in eklediği `X-Forwarded-For`'un en sağ kaydıdır (tek güvenilir proxy varsayımı); `X-Device-Id` istemci beyanıdır, yalnızca yumuşak sınırdır. `redis-queue` erişilemezse fail-closed 503 (`Retry-After: 5`).
- T25: `queue/join` için `X-Captcha-Token` zorunlu (stub: `dev-pass`, `app.external.captcha.mode=mock`); doğrulayıcı hata fırlatırsa fail-soft geçer (CLAUDE.md §4.5).
- T25: Hesap başına etkinlik başına 4 koltuk sınırı `HoldServiceImpl`'de `HELD + PAYMENT_PENDING + PAID` koltuk toplamıyla kontrol edilir ve aktif-order 409 kontrolünden önce çalışır (sınır aşımı her zaman 422). Eşzamanlı iki farklı `Idempotency-Key` yarışını kısmi UNIQUE (aktif order başına tek) kapatır; ödenmiş order ile yarış `invariant-check.sql` sorgu 5 ile izlenir.
- T25: Gateway testleri rotaları `config-repo/api-gateway.yml`'den `spring.config.import=file:../config-repo/...` ile okur (rota kopyası yok); downstream servisler JDK `HttpServer` stub'ıdır.
