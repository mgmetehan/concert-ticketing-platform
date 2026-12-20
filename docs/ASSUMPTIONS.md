# Varsayımlar

Her varsayım tek cümle.

- Gradle 9.9.4 kullanıldı (wrapper); Spring Boot 4.2 eklentisi Gradle 8.14+ veya 9.x ister, 9.9.4 yazım anındaki güncel sürümdür.
- Boot BOM'u `common` modülünde (Boot plugin'siz kütüphane) `SpringBootPlugin.BOM_COORDINATES` ile alınır, uygulamalarda plugin zaten ekler.
- Java paket adı kısa servis adıdır (`com.concertticketing.booking` gibi), modül adı `booking-service` kalır.
- `.gitignore` içindeki `*.jar` kuralına `gradle-wrapper.jar` için istisna eklendi.
- T00'da her modülün yerel `application.yml`'i port ve virtual thread ayarını taşır; T05/T07 bunları `config-repo/`'ya taşır.
- `TASKS.md` ve `CLAUDE.md` `docs/brief.md`'den birebir türetildi (Bölüm 2 ve Bölüm 4 bloğu).

## Gözlemler

(İlgisiz ölü kod gözlemleri buraya.)
