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
