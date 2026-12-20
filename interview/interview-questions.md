# Mülakat soruları

Bu projeden çıkarılmış sorular ve kısa örnek cevaplar. Daha geniş bir system design çalışması için [system-design-interview.md](system-design-interview.md) ([PDF sürümü](system-design-interview.pdf), 26 sayfa: 12 soru, kapasite hesapları, sözlük) ile birlikte okuyun; PDF'in tasarımı ile bu repodaki gerçek uygulama arasındaki farklar en sondaki bölümde. Cevaplar projedeki gerçek kararlara dayanır, ayrıntı için ilgili dosyaya bakın.
Her bölümün sonunda "derinleştirme" soruları, mülakatçının devam edebileceği yönü gösterir.

Kısaltmalar: **PG** PostgreSQL, **CAS** compare-and-set, **ADR** `docs/adr/`.

## 1. Genel mimari

**1. Sistemi iki cümleyle anlat.**
50.000 koltuklu bir stadyumda satış 20:00'da açılıyor ve 1 milyon kullanıcı aynı anda geliyor. Değişmez kural, aynı koltuğun iki kişiye satılmaması. Redis hızlı birinci filtre, PostgreSQL son söz sahibi; Redis kaybolursa veri değil hız kaybedilir.

**2. Neden mikroservis? Servis sınırlarını nasıl çizdin?**
Yük profilleri farklı: kuyruk (Redis ağırlıklı), hold (PG + Redis), ödeme (dış sistem), e-posta/fatura/rapor (asenkron, kritik değil). Servis sınırı transaction sınırıdır: servisler birbirinin veritabanına dokunmaz. Tek istisna `catalog-service`'in `booking_db`'yi `catalog_ro` rolüyle salt okunur okuması. E-posta servisi çökse de bilet vardır, çünkü bilet `PAID` transaction'ında yazılır.

**3. Neden iki ayrı Redis var?**
Bulkhead. `redis-queue` (waiting room, rate limit) ile `redis-inventory` (koltuk anahtarları) birbirini etkilemesin: kuyruk saldırı altındayken koltuk kilitleme yavaşlamasın. Multi-seat Lua tek `redis-inventory` primary üzerinde çalışır. Cluster'a geçmek bir ürün kuralı değişikliğidir ve ADR ister ([ADR 0002](../docs/adr/0002-two-layer-hold.md)).

**4. Config Server ve Eureka neden var? Kubernetes yok mu?**
Brief'in sabit kararı: merkezi konfigürasyon (`config-repo/`, native backend) ve tek node Eureka. Servisler `lb://booking-service` ile bulunur, statik adres yazılmaz. Config değişince servis yeniden başlar (Bus yok). Config yoksa servis açılmaz (`fail-fast`). Kubernetes discovery bilerek kapsam dışı ([ADR 0001](../docs/adr/0001-config-server-and-eureka.md)).

*Derinleştirme:* Config Server düşerse ne olur? (Çalışanlar etkilenmez, yeniden başlayan açılmaz; chaos senaryosu 08.) Eureka düşerse? (İstemci cache'i yönlendirmeye devam eder; senaryo 07.)

## 2. Çift satışı önleme (projenin kalbi)

**5. "Aynı koltuk iki kişiye satılmaz" nasıl garanti ediliyor?**
Üç katman. (a) Redis Lua: istenen tüm koltuk anahtarları boşsa hepsini `holdId` ile yazar, biri doluysa hiçbirini. (b) PG tek transaction'da koşullu UPDATE (`AVAILABLE` ya da süresi dolmuş `HELD`), etkilenen satır sayısı istenenle eşit değilse rollback. (c) `tickets` tablosunda `UNIQUE(event_id, seat_id)`. Redis hızlandırıcıdır; doğruluk PG kısıtlarındadır, Redis tamamen boşalsa bile çift satış olmaz.

**6. Redis geçirip PG reddederse ne olur?**
Redis anahtarları compare-and-delete ile geri alınır ve 409 döner. Bu durum `hold_pg_conflict_total` metriğiyle sayılır: sürekli artıyorsa Redis ile PG ayrışmıştır ve `rebuild-inventory` çalıştırılır.

**7. Neden Lua? Neden `SETNX` döngüsü değil?**
Birden fazla koltuğu (en fazla 4) hep ya da hiç yazmak gerekir. Döngüyle yaparsan ortada kalan kısmi kilitler olur. Lua Redis'te atomiktir. Karşılığı: tek primary tavanı.

**8. TTL değerlerini nasıl seçtin? Redis PG'den önce bırakırsa?**
Hold 600 sn. Redis geçici TTL 30 sn, PG commit'ten sonra 605 sn (5 sn pay): Redis, PG'den önce bırakmasın ki süresi dolmamış koltuk başka birine Redis'ten geçmesin. Zaman otoritesi PG `now()`, uygulama saati değil. Süre üç katmanlı: Redis TTL, PG `hold_expires_at` (lazy: süresi dolmuş HELD satır yeni hold'a açık) ve sweeper (30 sn, ShedLock). Keyspace notification ve Kafka delayed message bilerek kullanılmadı ([ADR 0004](../docs/adr/0004-ttl-and-grace.md)).

**9. Hold sırasında booking-service ölürse?**
Redis anahtarı yazıldı ama PG commit olmadıysa yetim anahtar kalır. 30 sn'lik geçici TTL bunu kendiliğinden temizler. Test: `scripts/chaos/04-booking-killed-during-hold.sh` (rastgele sayıda hold PG'ye yazılmış olabilir; kural sabit: yetim anahtar kalmaz, PG'de HELD olanın Redis anahtarı vardır).

**10. Redis tamamen silinirse (FLUSHALL)?**
Veri kaybı yok. Hold'lar PG'ye düşer (yavaşlar ama doğru çalışır). `POST /internal/admin/rebuild-inventory` HELD ve SOLD koltukları PG'den geri yazar. Test: chaos senaryosu 01.

**11. Invariant'lar neden SQL sorgusu?**
Testlerin "geçti" demesi yetmez; sistemin gerçekten tutarlı olduğunu veriden kanıtlamak gerekir. `scripts/invariant-check.sql` 5 kural içerir (çift bilet, SOLD ama biletsiz koltuk, koltuk-order uyumsuzluğu, PAID order'da bilet sayısı, 4 koltuk sınırı). Her test, chaos ve yük testi sonunda `make invariants` çalışır, çıktı boş olmalı.

*Derinleştirme:* Sweeper ile ödeme yarışını nasıl çözdün? (Aşağıda, bölüm 3.)

## 3. Order state machine ve yarışlar

**12. State machine'i anlat. Geçişler nasıl yarışsız yapılıyor?**
`HELD → PAYMENT_PENDING → PAID`, `HELD → EXPIRED`, `PAYMENT_PENDING → HELD` (ödeme başarısız, süre kaldı), `PAYMENT_PENDING → EXPIRED`, `HELD → CANCELLED`. Her geçiş `UPDATE ... WHERE status = beklenen` (CAS): etkilenen satır 0 ise başkası geçişi yapmıştır. Kilit tutulmaz ([ADR 0003](../docs/adr/0003-order-state-machine-and-cas.md)).

**13. Ödeme sürerken hold süresi dolarsa?**
`PAYMENT_PENDING` hold sayacını durdurur, sweeper dokunmaz: para çekilmiş olabilir. 30 dk sınırından sonra ödeme `UNKNOWN` olur ve manuel incelemeye gider. `EXPIRED` order için başarılı ödeme gelirse koltuk satılmaz, `RefundRequested` üretilir. Bu yarış `ExpiryVsPaymentRaceIT` ile test edilir.

**14. Neden `PAYMENT_PENDING` koltukları PG'de 100 yıl sonrasına süreleniyor?**
Sayacı durdurmanın en basit yolu: lazy süre kontrolü (`hold_expires_at < now()`) bu koltuklara asla true olmaz. Özgün süre `orders.hold_expires_at` içinde saklanır, `PAYMENT_PENDING → HELD` dönüşünde geri yazılır (ASSUMPTIONS T18).

## 4. Ödeme

**15. Ödeme idempotency'sini nasıl sağladın?**
İstemci `Idempotency-Key` gönderir, `payments.idempotency_key` UNIQUE. Ek olarak aynı order için tek aktif ödeme kısmi UNIQUE ile (`INITIATED/PENDING/SUCCEEDED`). Akış `INSERT ... ON CONFLICT DO NOTHING` ile başlar, çift tıklama aynı kaydı döner ([ADR 0007](../docs/adr/0007-payment-idempotency.md)).

**16. Ödeme sağlayıcı timeout verirse başarısız mı sayarsın?**
Hayır. Timeout belirsizliktir: para çekilmiş olabilir. Ödeme `PENDING` kalır, reconciliation sağlayıcıya sorar (60 sn, 2 dk, 5 dk). Webhook HMAC imzalı ve `provider_event_id` UNIQUE ile tekilleştirilir; gecikebilir, kaybolabilir, iki kez gelebilir. Test: chaos senaryosu 02.

**17. Webhook güvenliği?**
Gövdenin HMAC-SHA256 imzası `X-Signature` başlığında; sabit zamanlı karşılaştırma (`MessageDigest.isEqual`). İmzasız ya da yanlış imzalı istek 401.

**18. Neden gerçek ödeme adaptörü yok?**
Brief'in kuralı: dış sistemler mock. İş mantığı yalnızca `PaymentProviderClient` arayüzüne bağlı, mock sınıfına doğrudan referans vermez. Mock gerçek gibi davranır (timeout'a rağmen ödeme gerçekleşmiş olabilir) ve `/internal/mock/**` ile hata enjekte edilir.

## 5. Olay akışı (Kafka, outbox)

**19. Outbox pattern neden?**
Olay yayını ile iş verisi tek atomik adımda olmalı. Olay iş verisiyle aynı transaction'da `outbox` tablosuna yazılır; poller (`FOR UPDATE SKIP LOCKED`, idempotent producer, `key = aggregate_id`) Kafka'ya taşır. Commit öncesi çökme olay üretmez, commit sonrası çökme tekrar üretir ama kayıp olmaz ([ADR 0006](../docs/adr/0006-outbox-poller.md)).

**20. Neden Debezium/CDC değil?**
Ek altyapı ve operasyon yükü. Poller yeterli ve test edilebilir. Karşılığı: poller aralığı kadar gecikme.

**21. Tüketicide çift mesajı nasıl yönetiyorsun?**
At-least-once varsayılır. `processed_messages (consumer, message_id)` ile dedup: `eventId` tüketicide anahtar. Hata olursa 3 deneme (1 sn arayla), sonra `.DLT`; yalnızca e-posta tüketicisinde 5 deneme ve üstel aralıklar vardır (dış servis yavaşlayabilir). E-posta için `email_dispatch.email_key = orderId:TICKET` UNIQUE; "effectively-once", nadir çift e-posta kabul edilir (mock e-posta tablosunda UNIQUE bilerek yok, çift gönderim görünür olsun).

**22. Kafka'da sıralama garantisi?**
`order-events` ve `payment-events` için `key = orderId`: aynı order'ın olayları aynı partition'da sıralı. Sold-out olayı için key eventId.

## 6. Waiting room

**23. 1 milyon kişiyi nasıl sıraya koyuyorsun?**
Redis ZSET. `ZADD NX` join'i idempotent yapar. İlk pencerede (dev 30 sn, prod 5 dk) skor rastgele (çekiliş, erken gelen avantajı yok), sonrası geliş zamanı. Pencere sonrası ilk poll'da tek `ZRANK`, rank HMAC imzalı `queueToken`'a gömülür. `position = rank - served`: poll başına Redis komutu yok, `served` 1 sn bellekte önbellekte ([ADR 0005](../docs/adr/0005-waiting-room.md)).

**24. Kuyruktan içeri kimleri, kaç kişi alıyorsun?**
Tek admission controller (ShedLock ile) `served`'ı ilerletir. Aktif oturum sayısı `active:{e}` ZSET'iyle tavanda tutulur (dev 200, prod hedefi 10.000). `accessToken` 15 dk, claim penceresi 3 dk, kaçıran sona yazılır. Aktif oturum, kullanıcının order'ı `OrderPaid`, `HoldExpired` veya `HoldReleased` olayına ulaşınca serbest bırakılır; böylece tavan dolu kalmaz ve sıradaki içeri girer.

**25. Redis çökerse kuyruk ne yapar? Neden fail-closed?**
503 döner. Sıra güvencesi olmadan kimse hold alanına geçmesin. CAPTCHA sağlayıcısı çökerse tersine fail-soft: bot riski kabul edilir, satış durmaz. Test: chaos senaryosu 05 ([ADR 0008](../docs/adr/0008-fail-closed.md)).

**26. Sold-out sonrası kuyruktakiler ne görür?**
`SOLD_OUT`. Booking, son ödeme commit olduktan sonra *ayrı transaction'da* (`REQUIRES_NEW`) tüm koltuklar SOLD mu diye bakıp `EventSoldOut` olayı yazar. Kontrol, ödeme transaction'ı commit olduktan sonra çalışır, böylece yeni SOLD olan koltuk görünür; sinyal yazılamazsa ödemenin kendisi bozulmaz.

*Derinleştirme:* `REQUIRES_NEW` yerine `REQUIRED` yazsaydın? (afterCommit içinde zaten commit olmuş transaction'a katılır, outbox satırı hiç yazılmazdı. Bunu geliştirirken yakaladık: ilk sürümde sinyal sessizce kayboluyordu.)

## 7. Kod standartları ve Spring

**27. Katman kuralları neler?**
Controller'da iş mantığı ve try-catch yok, hatalar `@RestControllerAdvice`'da. İş mantığı `XServiceImpl`'de, SQL/JPQL yalnızca repository'de. Entity controller'a sızmaz, DTO kullanılır. Kafka consumer, job ve webhook sınıfları controller gibi ince kalır. Redis/Lua ve outbox `repository` altında.

**28. DTO'lar neden record değil, class?**
Proje kuralı: Java class, `@Getter`, constructor'da null/blank doğrulaması, Jackson için `@JsonCreator`. Doğrulama constructor'da olduğu için geçersiz nesne hiç oluşmaz. Lombok'ta `@Data` yasak (entity'de `equals/hashCode` ve lazy ilişki sorunları).

**29. Spring Boot 4 / Framework 7'de ne değişti?**
Starter'lar modüler (`spring-boot-starter-webmvc`, ayrı test starter'ları), Jackson 3 (`tools.jackson.*`; annotation paketi `com.fasterxml.jackson.annotation` kalır), `@MockBean` yerine `@MockitoBean`, Hibernate 7. Testcontainers 2.x'te sınıf paketleri de değişti.

**30. Virtual thread'ler nerede açık, nerede değil?**
MVC servislerinde (blocking IO çok: JDBC, Feign). Gateway reactive (WebFlux), katman kuralları orada uygulanmaz.

## 8. Test ve doğrulama

**31. Eşzamanlılık testlerini nasıl yazdın?**
`ExecutorService` + `CountDownLatch` ile gerçek paralellik, `Thread.sleep` yerine Awaitility. Testcontainers ile gerçek PG, Redis ve Kafka. İş kuralı için `*Test`, katman sınırı ve eşzamanlılık için `*IT`. Saat gerekirse `Clock` enjekte edilir, TTL testlerinde kısa süreli config kullanılır.

**32. Mock'a rağmen gerçekçi arıza nasıl test ediliyor?**
Chaos script'leri gerçek container'ları durdurur, öldürür, yeniden başlatır (`make chaos`, 8 senaryo): Redis flush, ödeme timeout + kayıp webhook, e-posta kesintisi, booking'in ölmesi, redis-queue kesintisi, PG restart, Eureka ve Config Server kesintisi. Hepsi sonunda `make invariants` çalıştırır.

## 9. Yük testi ve bulduğumuz hatalar

**33. Yük testini nasıl kurdun? Sonuçlar?**
k6, tek makinede (Docker VM 7,6 GB, 8 CPU). 2.000 koltuk, herkes aynı anda gelir: `dev-token`, captcha'lı join, poll, doluluk bitmap'inden boş koltuk, hold, ödeme, `PAID`. Eşikler: 5xx < %1, hold p95 < 300 ms, `SOLD_OUT` görülmeli, satılan ≤ koltuk. **1.500 kullanıcıda geçti** (hold p95 ~25-300 ms koşuya göre, 2.000 koltuk satıldı, invariant temiz). 3.000'de eşikler geçmedi, 5.000'de container'lar bellek yüzünden öldü. Rakamlar bu makineye aittir, üretim kapasitesi değildir (ASSUMPTIONS T32).

**34. Yük testinde hangi gerçek hataları buldun?**
- `RateLimitFilter` reddettiği isteği (429 ve fail-closed 503) cevap yazıldıktan sonra yine hedef servise iletiyordu: boş `Mono<Void>`'a bağlı `switchIfEmpty`. Hedefte yan etki oluşuyordu. Düzeltildi, test hedefe çağrı gitmediğini doğrular.
- Soğuk JVM'de ilk dalgada gateway'in Redis komutları 500 ms'de zaman aşımına uğrayıp rate limit'i fail-closed yapıyordu. Satış öncesi ısınma turu eklendi.
- Gateway 768 MB'de OOM oldu (exit 137); 1280 MB ve G1 GC'ye çıkarıldı (Serial GC duraklamaları Lettuce zaman aşımlarını toplu tetikliyordu).
- `make reset` yalnızca varsayılan profili siliyordu, app container'ları sıfırlanan altyapıyla ayakta kalıyordu.

**35. 1 milyon kullanıcıya nasıl ölçeklersin?**
Dürüst cevap: bu repo bunu kanıtlamıyor. Yol: gateway ve MVC servislerini yatay ölçekle (Eureka zaten hazır), `redis-queue` için ayrı instance'lar, `redis-inventory` için `{event:section}` hash tag'li Cluster (ADR gerektirir), PG'de `event_seats`'i `event_id` ile partition'la, admission tavanını (10.000) ödeme hattının kapasitesine göre ayarla, yük testini ayrı makineden koş. Hold yolunun darboğazı tek Redis primary'deki Lua ve PG yazma hızıdır.

## 10. Gözlemlenebilirlik ve işletim

**36. Hangi metrikleri izliyorsun, neden?**
Üç zayıf nokta için ([runbook](../docs/runbook.md)): Redis envanteri (`redis_lua_hold_seconds`, `hold_attempts_total{result}`, `hold_pg_conflict_total`), ödeme sağlayıcı (`payment_provider_call_seconds`, `payments_pending_older_than_5m`, `payments_unknown_total`), admission controller (`queue_served`, `queue_active_sessions`, `queue_poll_seconds`). Ayrıca `orders_by_status` ve `outbox_unpublished_count`. Prometheus hedefleri Eureka'dan keşfeder.

**37. Bir gün `queue_served` düz çizgi olursa ne yaparsın?**
Denetleyici ilerlemiyor. Sırayla: queue-service sağlık, ShedLock anahtarı Redis'te takılı mı, kill-switch açık mı (`pause:{e}`), tavan dolu mu (`queue_active_sessions`; oturumlar `OrderPaid/HoldExpired/HoldReleased` ile serbest kalır, Kafka lag'i), gateway'de "Rate limit store unavailable" var mı.

## 11. Tasarım eleştirisi (zor sorular)

**38. Bu tasarımın en zayıf yeri neresi?**
Tek `redis-inventory` primary ve PG yazma hızı (hold yolu), tek admission controller, tek node Eureka ve Config Server, Kafka tek broker (yerelde). Ayrıca soğuk başlangıç hassasiyeti: ısınmadan gelen ilk dalga fail-closed 503 üretebiliyor.

**39. Eventual consistency nerede kabul edildi?**
Doluluk bitmap'i (1 sn snapshot + 2 sn edge cache; bayat tıklama 409 alır), fatura/e-posta/rapor (Kafka sonrası), sold-out sinyali (olay tabanlı). Satın almanın kendisi (hold, ödeme, bilet) güçlü tutarlı: PG transaction ve kısıtları.

**40. Bugün sıfırdan yazsan neyi farklı yapardın?**
Örnek cevaplar: gateway'in rate limit zaman aşımını yük testinden önce, tasarım aşamasında ele alırdım; hold p95 hedefini ısınmış/ısınmamış ayrı ölçerdim; log'larda görünen "No pending payment" 404 WARN'ını (ASSUMPTIONS T32 gözlemi) baştan sessiz yapardım; kapasiteyi de tek makinede değil, ayrı yük makinesiyle ölçerdim.

## 12. PDF'teki tasarım ile bu repo arasındaki farklar

[Bu çalışma](system-design-interview.md) mülakatta anlatılacak hedef tasarımdır ve rakamlarının çoğu kendi ifadesiyle "tahmin"dir. Repo ise o tasarımın tek makinede çalışan, ölçülmüş bir alt kümesidir. Mülakatta "yazdığın ile yaptığın aynı mı?" sorusuna dürüst cevap bu tablodur.

| Konu | PDF (hedef tasarım) | Bu repo (kodda doğrulandı) |
|---|---|---|
| Çekirdek kural ve katmanlar | Redis Lua + PG CAS + `tickets` UNIQUE, TTL 605 sn, sweeper 30 sn, PAYMENT_PENDING'de sayaç durur | Aynı |
| Ödeme, outbox, waiting room | Idempotency-Key, partial UNIQUE, reconciliation 60 sn / 2 dk / 5 dk, `FOR UPDATE SKIP LOCKED` poller, ZSET + `ZADD NX`, fail-closed | Aynı |
| Kimlikler | `uuid` order/payment id, `orders.version` kolonu | `bigint` identity, `version` kolonu yok (CAS durum koşuluyla yapılıyor) |
| Idempotency anahtarı | `orders.idempotency_key` UNIQUE | `UNIQUE(user_id, idempotency_key)` (anahtar kullanıcıya göre benzersiz) |
| Veritabanı | Primary + synchronous standby, read replica, PgBouncer | Tek PG instance; catalog `catalog_ro` rolüyle aynı DB'yi okur; replica ve PgBouncer yok |
| Edge | CDN + WAF + CAPTCHA | nginx `edge` (cache), `CaptchaVerifier` stub'ı (`dev-pass`) |
| Hot key önlemleri | Uygulama belleğinde 2 sn negatif cache, koltuk başına 1 deneme/sn limit, snapshot'ı replica'dan okuma | **Yok.** Rate limit yalnızca kullanıcı, IP ve cihaz başına |
| Bot savunması | SMS doğrulamalı ön kayıt, kart parmak izi başına 8 koltuk | Yok (kapsam dışı); yalnızca hesap başına 4 koltuk |
| Kuyruk tavanı | 10.000 aktif, 5 dk çekiliş penceresi | Dev'de 200 aktif, 30 sn pencere (prod değerleri config'te) |
| Pre-warm | 19:30'da sabit replica | Compose'ta tek instance; yük testinde ısınma turu |
| Kafka hata politikası | E-posta için 5 deneme sonra DLQ | E-posta tüketicisinde 5 deneme (üstel), diğerlerinde 3 deneme (1 sn); sonra `.DLT` |
| Ölçek kanıtı | 1M kullanıcı hesabı (tahmin) | 1.500 VU ölçüldü; 3.000'de eşikler geçmedi, 5.000'de OOM |

Soru olarak: *"PDF'teki negatif cache neden uygulanmadı?"* Cevap: hold yolunu yük testinde 1.500 VU'da hedefin altında tuttuk, ölçülmeyen bir önlemi eklemedik (CLAUDE.md §8.2, spekülatif abstraction yok). Darboğaz çıkarsa ilk eklenecek önlem budur (PDF Soru 12, önlem 1).

