# Konser Bileti Sistemi: System Design Mülakat Hazırlığı

Dec 20, 2026

## Varsayımlar ve Yüksek Seviye Mimari

Tasarım üç ilkeye dayanır: talebi waiting room ile 10.000 aktif kullanıcıya düşürmek, koltuk kararını Redis’te milisaniyede vermek, kesin hükmü PostgreSQL’de vermek.

### Kapsam

Kapsam içi: bekleme odası, koltuk seçimi, hold, ödeme, bilet üretimi, ödeme sonrası bildirimler. Kapsam dışı: kullanıcı kaydı detayları, iade akışı, fiyatlandırma, vergi. Kullanıcılar etkinlikten bir gün önce ön kayıt yapar ve telefon doğrulamasından geçer. Bu kural Soru 9’daki bot savunmasının temelidir.

### Varsayımlar

| Konu | Varsayım |
| --- | --- |
| Kullanıcı | 1.000.000 ön kayıtlı hesap, tamamı 20:00’da gelir |
| Varış dağılımı | %50 ilk 10 sn, %80 ilk 60 sn (tahmin) |
| Peak süre | Join patlaması 60 sn. Satış 13-15 dk’da biter (Soru 8’deki Little yasası hesabı). İkinci dalga: T+10 dk’da süresi dolan hold’lar |
| Sipariş boyutu | Ortalama 2,5 koltuk (tahmin). 50.000 / 2,5 = 20.000 ödenmiş sipariş |
| Hold → ödeme dönüşümü | %60 (tahmin). 20.000 / 0,6 ≈ 33.000 hold gerekir |
| Koltuk başına istek dağılımı | Denemelerin %50’si en iyi 5.000 koltuğa, bunun %30’u en sıcak 100 koltuğa gider (tahmin) |
| Eşzamanlı aktif alışveriş | En fazla 10.000 kullanıcı. Limiti waiting room uygular |
| Ödeme servisi SLA | 100 TPS üst sınır, p95 < 3 sn, %99,9 erişilebilirlik, webhook en-az-bir-kez, idempotency key destekler |

### Servisler

- `queue-service`: join, status, admission controller. `redis-queue` kullanır.
- `catalog-service`: etkinlik, sanatçı, salon haritası, doluluk snapshot’ı. PostgreSQL read replica’dan okur.
- `booking-service`: hold, order, ticket, outbox. `redis-inventory` ve `booking_db` kullanır.
- `payment-service`: dış servis adaptörü, webhook, reconciliation. `payment_db` kullanır.
- `notification-service`, `invoice-service`, `reporting-service`: Kafka consumer’ları.

Servis sınırı transaction sınırını izler. Hold, order ve ticket aynı DB transaction’ında değiştiği için `booking-service` içinde kalır. Ayrılırsa her adım saga ve compensation ister, karşılığında kazanç yoktur. `redis-queue` ve `redis-inventory` ayrı instance’lardır (bulkhead): kuyruk fırtınası envanter kararını yavaşlatamaz.

### Akış

```
Kullanıcı ─► CDN/WAF ─► API Gateway
                           ├─► queue-service ───► redis-queue
                           ├─► catalog-service ─► PG replica + snapshot
                           └─► booking-service ─┬─► redis-inventory  (hızlı katman)
                                                └─► PG booking_db    (son söz)
                                 ▲   │ outbox
         payment-service ────────┘   ▼
           ▲  │                    Kafka ─► notification / invoice / reporting
           │  ▼
      Dış ödeme servisi
```

1. 19:30: pod’lar önceden ölçeklenir (pre-warm), statik içerik CDN’e yüklenir.
2. 20:00: kullanıcı `join` çağırır, waiting room’a girer.
3. Admission controller sıradakilere kısa ömürlü access token verir.
4. Kullanıcı 1-4 koltuk seçer. `booking-service` Redis Lua ile hold’u alır, PostgreSQL’de CAS ile doğrular. Order `HELD` olur, süre 10 dk.
5. Kullanıcı öder. `payment-service` dış servisi çağırır. Sonuç webhook veya reconciliation ile gelir. Order `PAID` olur, ticket satırları aynı transaction’da yazılır.
6. Outbox kaydı Kafka’ya gider. E-posta, fatura ve rapor asenkron üretilir.

### Katman sorumluluğu

Redis hızlı katmandır: hold, kuyruk, doluluk snapshot’ı. Redis’teki hiçbir kayıt tek başına bilet hakkı doğurmaz. PostgreSQL son söz sahibidir: `event_seats` satırında koşullu `UPDATE` (CAS) ve `tickets` tablosunda `UNIQUE (event_id, seat_id)` kuralı çift satışı engeller. Redis tüm verisini kaybetse bile çift satış olmaz. Olan tek şey kısa süreli kullanıcı sürtünmesidir.

### Stack dışı bileşenlerin gerekçesi

- **CDN:** 1.000.000 kullanıcı × yaklaşık 500 KB statik içerik (JS, harita, görseller) = 500 GB. Bu yük 60 sn’de dağılırsa ≈ 67 Gbps eder. Origin çıkışını 10 Gbps varsayarsak (tahmin) tek başına taşıyamaz.
- **WAF ve CAPTCHA (edge):** Dağıtık botlar IP bazlı Redis rate limit’ini aşar. Cihaz ve davranış sinyali edge’de üretilir (Soru 9).
- **SSE/WebSocket kullanılmıyor.** Gerekçe Soru 8 ve 10’da.

## Soru 1: Capacity Estimation

**1. Sistem ne kadar yük alır? RPS, concurrent user ve read/write oranını tahmin et.**

Tasarım hedefini şöyle koyarım: edge’de 120.000 RPS, `booking-service` çekirdeğinde 3.000 RPS, ödemede 85 TPS. Çekirdek rakamı düşük kalır, çünkü waiting room aktif kullanıcıyı 10.000 ile sınırlar. Kuyruğun görevi yükü bu seviyeye indirmektir.

| Katman | Hesap | Sonuç (tahmin) |
| --- | --- | --- |
| Statik içerik | 1M × 500 KB, 60 sn | 500 GB, ≈ 67 Gbps (CDN’e gider) |
| Queue join | 500.000 kişi / 10 sn | 50.000 RPS, yazma |
| Queue status poll | 1M bekleyen / ortalama 15 sn aralık | ≈ 67.000 RPS, okuma |
| Hold denemesi | 10.000 aktif × 3 deneme / 10 sn | 3.000 RPS, yazma |
| Doluluk okuma | 10.000 aktif / 3 sn | ≈ 3.300 RPS (CDN micro-cache ile origin’e ≈ 0) |
| Ödeme | 25.000 deneme / 900 sn ≈ 28 TPS, 3× burst | ≈ 85 TPS |

**Concurrent user:** kuyrukta 1.000.000 eşzamanlı oturum, aktif alışverişte en fazla 10.000.

**Read/write oranı:** 15 dakikalık satışta 1M × 900 / 15 = 60M poll okuması, yazma tarafı ≈ 1M join + 100K hold denemesi + 25K ödeme ≈ 1,1M. Oran ≈ 55:1 okuma ağırlıklı. Envanter fazında oran ≈ 1:1’dir (3.300 okuma, 3.000 yazma). Bu yüzden okuma yükünü CDN ve uygulama cache’i, yazma yükünü Redis taşır.

**Reddedilen alternatif:** kuyruksuz tasarım. 1M × 3 deneme / 10 sn = 300.000 RPS doğrudan `booking-service`’e gelir, bu çekirdeğin 100 katıdır.

**Failure:** Gerçek trafik tahminin 2 katı çıkarsa gateway 429 ve `Retry-After` döner, CDN statik “yoğunluk” sayfası sunar. Booking’e giren trafik waiting room limitiyle sabit olduğu için çekirdek etkilenmez.

**Çift satış garantisi:** Bu yük hesabı kuralı değiştirmez. PostgreSQL yalnızca Redis’ten geçen başarılı hold’ları görür (≈ 100-300 yazma/sn). Kuralı yine `event_seats` CAS’i ve `tickets` unique constraint’i garanti eder.

## Soru 2: API Tasarımı

**2. API tasarımı nasıl olur? Hangi endpoint’ler var?**

REST/JSON seçerim ve endpoint’leri üç sınıfa ayırırım: CDN’den servis edilen okumalar, waiting room çağrıları, transactional yazmalar. Yazma çağrıları `Idempotency-Key` header’ı ister. Bu ayrım her sınıfın cache ve rate limit politikasını bağımsız belirlememizi sağlar.

| Endpoint | Amaç | Not |
| --- | --- | --- |
| `GET /events/{id}` | Etkinlik ve sanatçı bilgisi | CDN, versiyonlu |
| `GET /events/{id}/seatmap?v={hash}` | Salon geometrisi | CDN, 1 yıl cache, immutable |
| `GET /events/{id}/availability` | Doluluk bitmap’i | CDN micro-cache 2 sn |
| `POST /events/{id}/queue/join` | Kuyruğa gir, `queueToken` al | Giriş zorunlu, idempotent |
| `GET /events/{id}/queue/status` | Durum, `Retry-After`, sıra geldiyse `accessToken` | Poll |
| `POST /events/{id}/holds` | Gövde: `seatIds` (1-4). Hold al | 201, 409 (`unavailableSeatIds`), 422 (4’ten fazla) |
| `DELETE /orders/{orderId}/holds` | Hold’u bırak | Idempotent |
| `POST /orders/{orderId}/payments` | Ödeme başlat | `Idempotency-Key` zorunlu, 202 |
| `GET /orders/{orderId}` | Durum ve biletler | `HELD`, `PAYMENT_PENDING`, `PAID`, `EXPIRED` |
| `POST /webhooks/payments` | Sağlayıcı callback’i | İmza doğrulamalı, `payment-service` |

Status code kararları: 409 koltuk çakışması, 410 hold süresi dolmuş, 429 rate limit (`Retry-After` ile), 202 asenkron kabul.

**Reddedilen alternatifler:** Koltukları `PUT /seats/{id}` ile tek tek almak. All-or-nothing ancak tek istekte garanti edilir. GraphQL: sorgu bazlı cache CDN’de zorlaşır, 1M kullanıcıda cache hit oranı düşer.

**Failure:** Hold isteği timeout verirse client aynı `Idempotency-Key` ile tekrar dener. `orders.idempotency_key` UNIQUE olduğu için sunucu aynı `orderId`’yi döner, ikinci hold oluşmaz.

**Çift satış garantisi:** API katmanı kuralı garanti etmez, yalnızca 409’u anlamlı kılar. Garanti `booking-service` içinde Redis Lua ve PostgreSQL CAS’indedir.

## Soru 3: Tablolar

**3. Tablolar nasıl olur?**

Koltuk envanterini etkinlik başına koltuk başına bir satır (`event_seats`) olarak tutarım. Her koltuğun durumu tek satırda yaşadığı için koşullu `UPDATE` doğal bir CAS olur ve satır kilidi aynı koltuğa gelen ikinci yazmayı serileştirir. Üç ayrı kilit mekanizması gerekmez.

### booking\_db

- `events`: `id` bigint PK; `name` varchar(200) NOT NULL; `artist_info` jsonb NOT NULL; `venue_id` bigint FK NOT NULL; `starts_at` timestamptz NOT NULL; `sale_starts_at` timestamptz NOT NULL; `status` varchar(20) NOT NULL.
- `venues`: `id` bigint PK; `name` varchar(200) NOT NULL; `map_version` varchar(64) NOT NULL (statik harita hash’i).
- `seats` (statik): `id` bigint PK; `venue_id` bigint FK; `section` varchar(20); `row_label` varchar(10); `seat_no` int; `price_tier` smallint; UNIQUE (`venue_id`, `section`, `row_label`, `seat_no`).
- `event_seats`: `event_id` bigint FK; `seat_id` bigint FK; `status` varchar(12) NOT NULL CHECK IN (`AVAILABLE`, `HELD`, `SOLD`); `order_id` uuid NULL FK; `hold_expires_at` timestamptz NULL; `price_cents` int NOT NULL; PK (`event_id`, `seat_id`); CHECK (`status = 'AVAILABLE'` ise `order_id IS NULL`); `event_id` ile partition.
- `orders`: `id` uuid PK; `user_id` bigint NOT NULL; `event_id` bigint NOT NULL; `status` varchar(20) NOT NULL (`HELD`, `PAYMENT_PENDING`, `PAID`, `EXPIRED`, `CANCELLED`); `seat_count` smallint CHECK 1-4; `total_cents` int NOT NULL; `currency` char(3); `hold_expires_at` timestamptz; `idempotency_key` varchar(64) NOT NULL UNIQUE; `version` int NOT NULL; `created_at`, `updated_at` timestamptz. Partial UNIQUE (`user_id`, `event_id`) WHERE `status IN ('HELD','PAYMENT_PENDING')`: kullanıcı başına tek aktif hold.
- `tickets`: `id` uuid PK; `order_id` uuid FK NOT NULL; `event_id` bigint; `seat_id` bigint; `qr_code` varchar(128) NOT NULL UNIQUE; `issued_at` timestamptz; UNIQUE (`event_id`, `seat_id`). Bu constraint çift satışın son duvarıdır.
- `outbox`: `id` bigserial PK; `aggregate_id` uuid NOT NULL; `event_type` varchar(50) NOT NULL; `payload` jsonb NOT NULL; `created_at` timestamptz; `published_at` timestamptz NULL; partial index WHERE `published_at IS NULL`.

### payment\_db

- `payments`: `id` uuid PK; `order_id` uuid NOT NULL; `amount_cents` int NOT NULL; `status` varchar(12) NOT NULL (`INITIATED`, `PENDING`, `SUCCEEDED`, `FAILED`, `UNKNOWN`); `provider_ref` varchar(100) UNIQUE NULL; `idempotency_key` varchar(64) NOT NULL UNIQUE; `created_at`, `updated_at`. Partial UNIQUE (`order_id`) WHERE `status IN ('INITIATED','PENDING','SUCCEEDED')`: siparişe tek aktif ödeme.
- `payment_events`: `id` bigserial PK; `payment_id` uuid FK; `provider_event_id` varchar(100) NOT NULL UNIQUE; `payload` jsonb; `received_at` timestamptz. Webhook tekrarlarını bu UNIQUE eler.

Her consumer servisin kendi DB’sinde `processed_messages` tablosu bulunur: PK (`consumer`, `message_id`). Soru 11’de kullanılır.

**Reddedilen alternatif:** yalnızca satılan koltukları tutmak ve müsaitliği `NOT EXISTS` ile bulmak. Satır olmadığı için kilitlenecek bir şey yoktur, çift satışı yalnızca unique constraint çözer ve hold durumu ayrı bir yerde yaşar. Seçtiğim modelin maliyeti etkinlik başına 50.000 satırdır, ihmal edilebilir.

**Failure:** Redis tüm hold’ları kaybederse `event_seats` ve `orders` satırları durumu yeniden inşa etmeye yeter (Soru 12).

**Çift satış garantisi:** PostgreSQL. Önce `event_seats` CAS’ı, ardından `tickets` UNIQUE (`event_id`, `seat_id`).

## Soru 4: Veritabanı Seçimi

**4. Hangi veritabanını kullanırdın ve neden?**

PostgreSQL’i kayıt sistemi (system of record) olarak seçerim. Redis geçici ve hızlı durumu taşır: hold, kuyruk, doluluk snapshot’ı, rate limit. Redis’i kayıt sistemi yapmam.

**Neden PostgreSQL:** Hold, order ve ticket aynı ACID transaction’ında değişir. `UNIQUE`, partial index ve `CHECK` ile değişmez kural veritabanına gömülür. Koşullu `UPDATE` ve satır kilidi CAS’ı sağlar. `FOR UPDATE SKIP LOCKED` outbox okumasını destekler. Hacim de küçüktür: Soru 1’e göre başarılı yazma 100-300/sn, etkinlik başına 50.000 `event_seats` satırı ve yaklaşık 33.000 order vardır. Tek primary yeter. Ölçek sorunu veritabanında değil trafiktedir, onu waiting room ve Redis çözer.

**Neden Redis kayıt sistemi değil:** `appendfsync everysec` ayarında son saniyenin yazmaları kaybolabilir. Asenkron replikasyonda failover da yazma kaybettirir. Constraint mekanizması yoktur. Ödenmiş bir bilet bu garantilerle tutulamaz.

**Dayanıklılık:** Primary ve bir synchronous standby (`synchronous_commit = on`). Ödenmiş sipariş için RPO = 0 olur. Bedel yazma gecikmesinde 1-2 ms artıştır (tahmin). `catalog-service` read replica’dan okur. Bağlantı sayısı için PgBouncer kullanırım (stack uzantısı): 30 pod × 20 Hikari bağlantısı = 600 bağlantı, PostgreSQL’in rahat taşıdığı sayının üstündedir.

| Alternatif | Reddetme nedeni |
| --- | --- |
| MongoDB | Çok satırlı transaction ve unique garantileri daha zayıf, partial index yok |
| Cassandra | Paxos tabanlı LWT normal yazmadan birkaç kat yavaş, hold için gereken koşullu çoklu satır güncellemesi zor |
| Yalnızca Redis | Dayanıklılık ve constraint eksik |

**Failure:** Primary çökerse standby promote edilir (otomasyon aracıyla, tahmin: 30 sn). Bu sürede hold ve ödeme yazmaları 503 döner, admission controller yeni kullanıcı almayı durdurur, ödeme webhook’ları sağlayıcıdan tekrar gelir. Redis’teki hold’lar TTL ile yaşar, `hold_expires_at` PostgreSQL’de kayıtlı olduğundan failover sonrası kayıp olmaz.

**Çift satış garantisi:** PostgreSQL. Redis kaybolsa bile `event_seats` CAS’ı ve `tickets` unique constraint’i kuralı korur.

## Soru 5: Eşzamanlı Koltuk Seçimi

**5. İki kişi aynı anda aynı koltuğa tıklarsa ne olur?**

Redis’te tek bir Lua script ile atomik hold alırım, ardından PostgreSQL’de koşullu `UPDATE` ile doğrularım. İlk gelen kazanır, ikinci istek 409 alır.

Redis komutları tek thread’de sırayla işlenir ve bir Lua script çalışırken başka komut araya giremez. Script her koltuk için `seat:{eventId}:{seatId}` anahtarına bakar. Anahtar boşsa `holdId` değerini `PX` (süre) ile yazar. Kilit ve bekleme yoktur, sırayı Redis’in komut kuyruğu belirler.

```
A ─┐                       ┌─ Lua: seat:7 boş, SET holdA ─► PG CAS ─► 201
   ├─► booking-service ─────┤
B ─┘                       └─ Lua: seat:7 dolu ─► conflict ─► 409 (PG'ye gitmez)
```

Kazanan PostgreSQL’e gider: `UPDATE event_seats SET status='HELD', order_id=..., hold_expires_at=now()+10 dk WHERE event_id=.. AND seat_id=.. AND (status='AVAILABLE' OR (status='HELD' AND hold_expires_at < now()))`. Etkilenen satır sayısı istenenden azsa transaction rollback olur.

**İki katmanın gerekçesi:** Redis kazananı milisaniyede seçer ve kaybedenleri PostgreSQL’e yaklaştırmaz. Sıcak bir koltukta yüzlerce deneme olsa bile PostgreSQL’e en fazla biri ulaşır. PostgreSQL ise Redis’in yanılabildiği durumlarda (veri kaybı, failover, TTL kayması) son sözü söyler.

**Reddedilen alternatifler:** Yalnızca PostgreSQL `SELECT ... FOR UPDATE`: sıcak koltukta yüzlerce transaction aynı satır kilidinde bekler, connection pool tükenir. `WATCH`/`MULTI`: iyimser retry fırtınası yaratır. Redlock: ek round-trip ve saat varsayımı getirir, tek Redis primary’de gereksizdir.

**Trade-off:** İki sisteme yazılır, aradaki tutarsızlık compensation ister.

**Failure:** Redis OK, PostgreSQL hata verirse `booking-service` anahtarları compare-and-delete Lua’su ile siler (yalnızca değeri kendi `holdId`’si ise). Servis bu aralıkta çökerse anahtarların ömrü 30 sn geçici TTL ile sınırlıdır. PostgreSQL commit’inden sonra TTL 10 dk + 5 sn’ye uzatılır.

**Çift satış garantisi:** Redis ilk filtredir. Redis iki kişiye `OK` dese bile (failover sonrası) ikinci `UPDATE` 0 satır etkiler ve hold reddedilir. Son söz PostgreSQL’dedir.

### Alt soru: all-or-nothing

**↳ 4 koltuktan biri alınamıyorsa diğer üçü ne olur? (all-or-nothing)**

Hiçbiri tutulmaz. İstek 409 ve `unavailableSeatIds` listesiyle döner. Lua script önce dört anahtarın hepsini kontrol eder. Hepsi boşsa dördünü yazar, biri doluysa hiç yazma yapmaz. Script atomik olduğu için “üçü yazıldı” ara durumunu hiçbir istemci görmez. PostgreSQL tarafında tek transaction’da dört satır güncellenir. Etkilenen satır sayısı 4 değilse rollback olur.

**Reddedilen alternatif:** Kısmi hold (üçünü tut, kullanıcıya sor). Grup biletinde kişiler ayrı oturmak istemez, tutulan üç koltuk 10 dk boşa bloke olur ve diğer kullanıcıların şansını düşürür. UI 409’dan sonra haritayı yeniler ve önerilen alternatifleri gösterir.

**Failure:** Yanıt kaybolursa istemci aynı `Idempotency-Key` ile tekrar dener. Script `holdId` eşleşmesine bakar: anahtar zaten aynı `holdId`’yi taşıyorsa OK döner, ikinci hold oluşmaz.

**Redis sınırı:** Lua birden çok anahtara erişir. `redis-inventory` tek primary olduğundan bu sınırsız çalışır. Cluster’a geçilirse koltukların aynı hash slot’ta olması gerekir (Soru 12).

## Soru 6: Hold ve TTL Yönetimi

**6. 10 dakikalık hold/TTL’i nasıl yönetirsin?**

Üç katmanlı süre yönetimi kurarım. Redis anahtar TTL’i koltuğu hızlıca bırakır. PostgreSQL’deki `hold_expires_at` gerçek zaman otoritesidir ve tembel (lazy) değerlendirilir. 30 sn’de bir çalışan sweeper temizlik yapar ve olay üretir. Saat kaynağı PostgreSQL `now()` değeridir.

- **Redis:** hold anahtarı `PX 605000` ile yazılır (10 dk + 5 sn grace). Süre bitince Redis anahtarı kendisi siler, cron gerekmez.
- **Grace gerekçesi:** Redis PostgreSQL’den erken bırakırsa yeni kullanıcı Redis’ten geçer ama PostgreSQL CAS’ı (`hold_expires_at < now()` koşulu) henüz geçmiş saymaz, istek reddedilir. Hata güvenli yöndedir. Kural: Redis hiçbir zaman PostgreSQL’den önce bırakmaz.
- **PostgreSQL:** CAS koşulu süresi dolmuş `HELD` satırı boş sayar. Doğruluk sweeper’a bağlı değildir.
- **Sweeper:** ShedLock ile tek instance çalışır. `orders` satırlarını `EXPIRED` yapar, `event_seats` serbest bırakır, outbox’a `HoldExpired` yazar.

```
        ödeme başlat (CAS)            webhook / reconciliation
HELD ────────────────► PAYMENT_PENDING ────────────────► PAID
 │  ▲                         │
 │  └── ödeme başarısız ──────┘  (süre kaldıysa)
 │ süre doldu (CAS)
 ▼
EXPIRED
```

**Reddedilen alternatifler:** Redis keyspace notification’ları en-fazla-bir-kez teslim eder, bağlantı kopunca olay kaybolur. Kafka’da gecikmeli mesaj için yerleşik destek yoktur. Bellekteki `@Scheduled` timer restart’ta kaybolur. Yalnızca DB polling doğrudur ama 13.000 hold’un (33.000 hold - 20.000 ödeme) T+10 dk civarında toplu bırakılmasında gecikme ve yük yaratır. Polling’i yalnızca güvenlik ağı olarak tutarım.

**Trade-off:** İki saat kaynağı (Redis, PostgreSQL) vardır. Grace bu farkı güvenli yöne çevirir, bedeli en fazla 5 sn boşta kalan koltuktur.

**Failure:** Sweeper çökerse doğruluk bozulmaz, yalnızca order durumu ve bildirimler gecikir (metrik: süresi geçmiş `HELD` order sayısı). Redis tüm anahtarları kaybederse PostgreSQL’deki `HELD` satırlarından yeniden inşa edilir.

**Çift satış garantisi:** TTL yalnızca kullanıcı deneyimini hızlandırır. Bir koltuğun satılabilirliğine PostgreSQL koşulu karar verir.

### Alt soru: TTL ve ödeme yarışı

**↳ 10. dakikada TTL doldu, tam o sırada ödeme onaylandı. Koltuk kimde kalır?**

Koltuk, `orders` satırını PostgreSQL’de önce geçiren tarafta kalır. Sweeper `HELD → EXPIRED`, ödeme başlatma `HELD → PAYMENT_PENDING` geçişini dener. İkisi de `WHERE status = 'HELD'` koşullu `UPDATE`’tir, satır kilidi yalnızca birinin kazanmasını sağlar.

Kritik karar: `PAYMENT_PENDING` durumunda süre sayacı durur. Koltuk, ödeme sonucu belli olana kadar bırakılmaz (üst sınır 30 dk, sonrası manuel inceleme). Kullanıcı 09:58’de ödeye bastıysa, onay 10:01’de gelse bile koltuk onundur. 10:00’dan sonra bastıysa CAS 0 satır etkiler, istek 410 alır ve ödeme dış servise hiç gitmez, yani para çekilmez.

**Reddedilen alternatif:** Ödeme onayını hold süresinden bağımsız “her durumda kabul et” demek. Koltuk başkasına geçmişse çift satış riskini ödeme servisine devretmiş olur.

**Failure:** Beklenmeyen şekilde `EXPIRED` order için ödeme başarı bilgisi gelirse sistem otomatik iade başlatır (`RefundRequested` outbox olayı). Koltuk geri verilmez.

## Soru 7: Çift Tıklama ve Kayıp Callback

**7. Kullanıcı ödeme butonuna bastı, interneti kesildi, tekrar bastı. Ne olur?**

İki katmanlı idempotency kurarım. Birincisi client’ın ürettiği `Idempotency-Key`: aynı niyet aynı key’i taşır. İkincisi veritabanındaki kural: siparişe tek aktif ödeme. Çift tıklama tek ödemeye çöker, yeni key ile bile ikinci ödeme kurulamaz.

1. İstemci “Öde”ye basınca UUID üretir, tarayıcıda saklar ve header’a koyar. Tekrar basışta aynı key’i kullanır.
2. `payment-service` `payments` tablosuna `INSERT ... ON CONFLICT DO NOTHING` ile yazar. Insert başarılıysa order `HELD → PAYMENT_PENDING` CAS’ı alınır, ardından dış servis çağrılır. Aynı key sağlayıcıya da iletilir.
3. Conflict varsa kayıtlı durum döner: devam ediyorsa 202, bittiyse sonuç. Dış servis ikinci kez çağrılmaz.
4. Yeni key ile gelen ikinci istek (sayfa yenileme) `payments(order_id)` üzerindeki partial UNIQUE’e (`INITIATED`, `PENDING`, `SUCCEEDED`) takılır. Mevcut ödeme döner.

**Reddedilen alternatifler:** Butonu UI’da disable etmek yalnızca UX’tir, bağlantı kopmasında, sayfa yenilemede ve ikinci cihazda işe yaramaz. Redis `SETNX` kilidi TTL ile açılır, kalıcı değildir. Yalnızca sağlayıcının idempotency’sine güvenmek, sağlayıcı davranışını kontrolümüzün dışına taşır.

**Trade-off:** Her ödeme isteği PostgreSQL’e bir yazma ekler. 85 TPS’te bu yük ihmal edilebilir.

**Failure:** Dış servis çağrısı timeout verirse sonuç bilinmiyordur. “Timeout = başarısız” varsayımı yapmam, çünkü para çekilmiş olabilir. Ödeme `PENDING`’de kalır, reconciliation sonucu bulur, yeni ödeme başlatılmaz.

**Çift satış garantisi:** Order CAS’ı ve `payments` unique kuralı çift ödemeyi engeller. Ödeme bir şekilde iki kez başarılı olsa bile `tickets` UNIQUE (`event_id`, `seat_id`) ikinci bileti yazdırmaz.

### Alt soru: Callback gelmedi

**↳ Ödeme başarılı oldu ama callback gelmedi. Koltuk ne olur?**

Koltuk `PAYMENT_PENDING`’de kalır, bırakılmaz. Gerçeği callback beklemeden biz arıyoruz. Callback yalnızca bir ipucudur.

- **Webhook:** Sağlayıcı bir süre tekrar dener (varsayım: saatlerce). İmza doğrulanır, `provider_event_id` UNIQUE tekrarı eler.
- **Reconciliation job:** `PENDING` ve 60 sn’den eski ödemeler için sağlayıcıya durum sorar (`provider_ref` veya idempotency key ile). Aralık 60 sn, 2 dk, 5 dk olarak artırır.
- **Kullanıcı poll’u:** `GET /orders/{id}` aynı sorguyu anında tetikler.
- **Sonuç:** `SUCCEEDED` ise tek transaction’da order `PAID`, `event_seats` `SOLD`, `tickets` insert, outbox kaydı. `FAILED` ise süre kaldıysa order `HELD`’e döner, kalmadıysa `EXPIRED` olur. 30 dk sonra hâlâ belirsizse `UNKNOWN` işaretlenir, alarm çalışır, koltuk yine bırakılmaz.

**Reddedilen alternatif:** “Callback gelmedi, iade et ve koltuğu bırak.” Para çekilmişken bilet vermemek ve koltuğu başkasına satmak müşteri ve hukuk riski doğurur. Beklemenin bedeli düşüktür: ödemelerin %0,5’inde callback gecikirse (tahmin) ≈ 100 sipariş, ≈ 250 koltuk (50.000’in %0,5’i) geçici bloke olur.

**Failure:** `payment-service` çökerse webhook 5xx alır ve sağlayıcı tekrar dener. Servis ayağa kalkınca reconciliation eksikleri yakalar.

## Soru 8: 1 Milyon Kişilik Anlık Yük

**8. 20:00’da 1 milyon kişi aynı anda geldi. Sistem bunu nasıl karşılar?**

Yükü katmanlarla emerim. Statik içerik CDN’de biter, 1 milyon kişi waiting room’a girer, çekirdeğe (`booking-service`) yalnızca 10.000 aktif kullanıcı geçer. Sistemin ölçeği kullanıcı sayısına değil, kuyruğun çıkış hızına bağlıdır.

```
1.000.000 ─► CDN (statik, %99 hit) ─► Gateway (rate limit) ─► queue-service
                                                                     │
                          admission controller (tavan: 10.000 aktif) ▼
                                               booking-service ─► Redis ─► PG
```

**Hesap (Little yasası):** aktif kullanıcı = giriş hızı × oturum süresi. 10.000 = λ × 240 sn (ortalama oturum 4 dk, tahmin), yani λ ≈ 42 kullanıcı/sn. Dönüşüm %60 ile ≈ 25 sipariş/sn çıkar. 20.000 sipariş / 25 ≈ 800 sn ≈ 13 dk (Soru 1 ve varsayımlarla tutarlı). Kapasiteyi ilk 50 sn’de doldurmak için 200 kullanıcı/sn rampa uygulanır. Sonuç: 1M kişiden ≈ 44.000’i (10.000 + 42 × 800) içeri girer, kalan ≈ 956.000 kişi `SOLD_OUT` görür (tahmin). Hedef herkesi içeri almak değil, adil ve çökmeden reddetmektir.

**Önlemler:**

1. **CDN:** statik içerik ve bekleme sayfası origin’e inmez.
2. **Pre-warm:** Autoscaler dakikalar sürer, 20:00 patlamasını yakalayamaz. 19:30’da `queue-service` sabit replica’ya (≈ 20 pod, tahmin) çıkarılır, bağlantı havuzları ısıtılır.
3. **O(1) poll:** Poll istekleri HMAC imzalı token’ı doğrular ve bellekteki `served` sayaçını okur (Redis’ten 1 sn’de bir yenilenir). 67.000 RPS / 20 pod ≈ 3.350 RPS/pod, Java 21 virtual thread ile taşınır (tahmin).
4. **Load shedding:** Satış tükenince bekleyenlere CDN’den statik `SOLD_OUT` yanıtı gider, 1M poll anında kesilir.

**SSE/WebSocket neden yok:** 1M kalıcı bağlantı node başına ≈ 50.000 bağlantıyla 20 node ve yeniden bağlanma fırtınası demektir (tahmin). Durum sunucuda tutulur. Poll stateless ve CDN dostudur. Bedeli 5-15 sn güncelleme gecikmesidir, sıra ilerlemesi saniye hassasiyeti gerektirmez.

**Reddedilen alternatifler:** Yalnızca autoscale (dakikalar sürer). Çekirdeği korumadan herkesi içeri almak: 1M × 3 deneme ≈ 300.000 RPS.

**Failure:**

- `queue-service` pod’u çökerse state token’dadır, başka pod devam eder.
- `redis-queue` çökerse fail-closed çalışır: admission durur, bekleyenler bekler. Replica promote edilir. AOF `everysec` ile en fazla 1 sn’lik join kaybı olur, istemci join’i idempotent tekrar eder. Fail-open reddedilir, çünkü herkes içeri girer ve çekirdek çöker.

**Çift satış garantisi:** Waiting room çift satışı garanti etmez, yalnızca çekirdeğe giren yükü sınırlar. Kural çekirdekte kalır: Redis ilk filtre, PostgreSQL son söz.

## Soru 9: Virtual Waiting Room

**9. Virtual waiting room’u nasıl tasarlarsın? İnsanları satın almaya nasıl sırayla alırsın?**

Redis Sorted Set tabanlı kuyruk, imzalı token ve saniyede bir ilerleyen `served` sayacı kurarım. İlk 5 dakika sıra çekilişle belirlenir, sonrası FIFO işler.

```
join ─► [çekiliş penceresi 5 dk] ─► rank sabitlenir ─► WAITING ─(rank ≤ served)─► ADMITTED ─► satın alma
```

1. **Join (20:00-20:05):** `ZADD queue:{event} NX <rastgele skor> <userId>`. Skor pencere içinde rastgele olduğu için hız avantajı yoktur. Pencereden sonra gelenler geliş zamanıyla arkaya eklenir.
2. **Sıra sabitlenir:** Pencere kapanınca her kullanıcının ilk poll’unda tek bir `ZRANK` çalışır. İstemciye 0-60 sn rastgele gecikme verilir, böylece ZRANK dalgası 67.000 RPS yerine yaklaşık 17.000 RPS olur (tahmin). Sonuç `queueToken` içine yazılır ve HMAC ile imzalanır.
3. **Poll:** Sıra = `rank - served`. Hesap bellekte yapılır, Redis çağrılmaz. `rank ≤ served` ise 15 dk geçerli `accessToken` verilir.
4. **Admission controller:** Tek instance (ShedLock). Her saniye `served` değerini `cap - active` kadar ilerletir. `active`, `active:{event}` ZSET’inin `ZCARD` değeridir, süresi dolanlar `ZREMRANGEBYSCORE` ile temizlenir.

**Reddedilen alternatifler:** Kafka partition’ı kuyruk olarak: sıra sorgusu ve rastgele erişim yoktur. Her poll’da `ZRANK`: 67.000 RPS gereksiz Redis yükü. Sade FIFO: botlara hız avantajı verir.

**Trade-off:** Sıra yaklaşıktır. `served` 1 sn gecikmelidir, ekranda “≈ 412.000” gibi yuvarlak gösterilir.

**Failure:** `redis-queue` verisi kaybolursa son 1 sn’lik join’ler istemciden yeniden gelir ve rank değişebilir, bunu kabul ederim. Token imza anahtarı sızarsa `kid` ile anahtar döndürülür.

**Çift satış garantisi:** Waiting room yük ve adalet katmanıdır, bütünlük katmanı değildir. Kural PostgreSQL’dedir.

### Alt soru: Sekme kapatıp açma

**↳ Kuyruktaki biri sekmeyi kapatıp açarsa sırası ne olur?**

Sırası değişmez. Sıra `userId`’ye bağlıdır, tarayıcıya değil. `ZADD NX` tekrar join’de aynı kaydı döndürür, kullanıcı yeni token alır. Sırası gelince 3 dk içinde poll etmezse hakkı düşer: `served - rank > 7.500` (42 kullanıcı/sn × 180 sn) koşulunda kullanıcı sona yazılır. Bu sınır hayalet kullanıcıların kapasiteyi boşa tutmasını engeller. **Reddedilen:** sürekli heartbeat yazmak (67.000 yazma/sn, gereksiz).

### Alt soru: Bot ve çoklu hesap

**↳ Botları ve çoklu hesapları nasıl engellersin?**

Kesin engel yoktur, hedef botun maliyetini yükseltmektir. Katmanlar:

1. **Kimlik:** Ön kayıt, SMS doğrulamalı telefon, telefon başına tek hesap. Kayıt 24 saat önce kapanır, son dakika hesap açan bot elenir.
2. **Çekiliş penceresi:** Hızlı istek atmak avantaj sağlamaz. Hesap başına tek bilet vardır.
3. **Edge (stack dışı):** WAF ve CAPTCHA/cihaz sinyali. Gerekçe: dağıtık botlar IP bazlı Redis rate limit’ini aşar, cihaz ve davranış sinyali edge’de üretilir.
4. **Rate limit:** Gateway’de IP, hesap ve cihaz başına token bucket. NAT arkasındaki kurum ağları için IP tek başına hard-block nedeni değildir, skora girer.
5. **Alım limiti:** Hesap başına toplam 4 koltuk, kart parmak izi başına 8 koltuk (tahmin). Çoklu hesap aynı kartta yakalanır.

**Reddedilen:** Yalnızca IP limiti (NAT ve proxy ile aşılır) ve yalnızca CAPTCHA (çözücü servislerle aşılır).

**Failure:** CAPTCHA sağlayıcısı çökerse kuyruk açık kalır (fail-soft), kimlik ve limit katmanları sıkılaştırılır. Metrik: hesap başına join/hold oranı.

## Soru 10: Salon Haritası ve Doluluk

**10. Salon haritasını ve sanatçı bilgisini kullanıcıya nasıl gösterirsin?**

Veriyi ikiye bölerim. Statik kısım (harita geometrisi, sanatçı bilgisi, görseller) CDN’de immutable durur. Dinamik kısım (doluluk) küçük bir bitmap olarak saniyelik snapshot’tan servis edilir.

- **Statik:** İçerik hash’li URL (`seatmap?v=ab12`) ve `Cache-Control: public, max-age=31536000, immutable`. Origin’e yalnızca harita değişince gidilir.
- **Dinamik:** `catalog-service` içinde bir snapshot job her saniye `redis-inventory` anahtarlarını pipeline’lı `MGET` ile okur (50.000 anahtar, 5 batch × 10.000). Koltuk başına 2 bit (müsait, tutuluyor, satıldı) = 100.000 bit = 12,5 KB. `GET /availability` bellekten döner, CDN 2 sn micro-cache uygular.
- **Hesap:** 3.300 RPS × 12,5 KB ≈ 41 MB/s ≈ 330 Mbps (CDN olmadan origin’de). CDN ile origin’e yalnızca edge nokta sayısı / 2 sn istek gelir.

**Reddedilen alternatif:** Gerçek zamanlı push (SSE/WebSocket). 10.000 bağlantı taşınabilir, fakat her koltuk değişimini herkese yaymak 100-300 değişim/sn × 10.000 kullanıcı = 1-3 milyon mesaj/sn üretir. Saniyelik snapshot aynı bilgiyi tek yanıtla verir.

**Failure:** Snapshot job çökerse son snapshot servis edilmeye devam eder. Yanıttaki `generatedAt` alanı 5 sn’den eskiyse UI “bilgi güncel olmayabilir” uyarısı gösterir. Hold kararı zaten Redis ve PostgreSQL’de verildiği için eski harita yanıltmaz, yalnızca boşa tıklatabilir.

**Çift satış garantisi:** Harita bilgilendirir, karar vermez. Garanti PostgreSQL’dedir.

### Alt soru: Doluluk tazeliği

**↳ Doluluk bilgisi ne kadar güncel olmalı? Gerçek zamanlı mı, yaklaşık mı?**

Yaklaşık yeterlidir: 1-3 sn gecikme kabul edilir. Gerekçe: gösterim karar vermez, hold anında karar verir. Eski haritaya bakarak dolu koltuğa tıklayan kullanıcı 409 alır, UI haritayı yeniler ve çakışan koltuğu işaretler. Hatanın maliyeti tek bir boş tıklamadır. Admission öncesi kuyruktaki 1M kullanıcıya koltuk bazlı değil, bölüm bazlı doluluk yüzdesi gösterilir (5-10 sn cache).

## Soru 11: Ödeme Sonrası Akış

**11. Ödeme tamamlandı. Bilet e-postası, fatura ve satış raporu ne zaman ve nasıl üretilir? Senkron mu, asenkron mu?**

Bileti senkron, gerisini asenkron üretirim. Ödeme onayının transaction’ında `tickets` satırları ve outbox kaydı yazılır (milisaniyeler). E-posta, fatura ve rapor Kafka consumer’larında üretilir. Bilet müşterinin ödediği şeydir ve ödeme onayıyla atomik doğmalıdır. E-posta ve fatura dış sistemlere (SMTP sağlayıcı, e-fatura) bağlıdır, senkron olsalar kesintileri ödeme onayını bozardı.

```
PAID transaction: orders=PAID + event_seats=SOLD + tickets + outbox(OrderPaid)
        │  (poller, FOR UPDATE SKIP LOCKED, 200 ms)
        ▼
Kafka order-events (key = orderId) ──► notification-service ─► e-posta
                                   ├─► invoice-service      ─► fatura
                                   └─► reporting-service    ─► satış raporu
```

**Hedefler (tahmin):** bilet API’de anında görünür, e-posta p95 < 30 sn, fatura < 5 dk, rapor < 1 dk.

**Outbox neden poller:** Hacim 20.000 sipariş × 3 olay ≈ 60.000 olay / 900 sn ≈ 67 olay/sn. Spring `@Scheduled` poller ve idempotent Kafka producer bunu rahat taşır. Debezium (CDC) reddedilir: Kafka Connect ve replication slot işletme yükü getirir, stack dışıdır ve bu hacimde gerekmez. Hacim 100 kat artarsa yeniden değerlendirilir.

**Reddedilen alternatifler:** Senkron çağrı zinciri (ödemeyi dış sistemlere bağlar). Transaction sonrasında doğrudan Kafka’ya yazmak (dual write: commit başarılı, produce başarısız olabilir ve olay kaybolur).

**Çift satış garantisi:** Bu akış koltuk hakkını değiştirmez. `tickets` UNIQUE (`event_id`, `seat_id`) aynı transaction’da korur.

### Alt soru: E-posta çökmesi ve tekrar

**↳ E-posta servisi çökerse bilet kaybolur mu? Aynı e-posta iki kez gitmesin, nasıl önlersin?**

**Bilet kaybolmaz.** Bilet `tickets` tablosundadır ve `GET /orders/{id}/tickets` ile indirilir. E-posta yalnızca teslimat kanalıdır. Mesaj Kafka’da kalır (retention 7 gün, varsayım), consumer lag birikir, servis dönünce işlenir. 5 denemeden sonra mesaj DLQ topic’ine gider ve alarm çalar.

**Tekrarı önleme:** Uçtan uca exactly-once yoktur, etkisi tek olan (effectively-once) işlem kurarım. Consumer, `processed_messages` tablosuna (`consumer`, `message_id`) PK ile yazar, çakışma varsa mesaj atlanır. E-posta için `email_dispatch` tablosunda `email_key = orderId:TICKET` UNIQUE’tir, durum `SENDING` → `SENT` ilerler. Sağlayıcıya aynı key iletilir. Gönderim ile commit arasında çökme olursa, sağlayıcı dedupe desteklemiyorsa nadir bir çift e-posta olabilir. İçerik aynıdır, zararsızdır. Bunu kabul edilen trade-off olarak yazarım.

## Soru 12: En Zayıf Nokta

**12. Tasarımın en zayıf noktası neresi? İpucu: en iyi koltuklara normalden çok fazla istek gelecek (hot key / hot partition).**

En zayıf nokta `redis-inventory` primary’sidir. Tüm hold kararları tek thread’de seri hale gelir, instance tektir, replikasyon asenkrondur. Hot seat tehdidini waiting room büyük ölçüde sönümler, kalan tehdit Redis’te toplanır.

**Hesap (Varsayımlar bölümündeki dağılımla):** Denemelerin %15’i en sıcak 100 koltuğa gider (%50 × %30).

| Senaryo | Deneme | Sıcak 100 koltuk | Koltuk başına |
| --- | --- | --- | --- |
| Waiting room yok | 1M × 3 = 3.000.000 | 450.000 | 4.500 |
| Waiting room var | 10.000 × 3 = 30.000 | 4.500 | 45 |

Kuyruk sıcak koltuk baskısını 100 kat azaltır.

**Katman katman hot key:**

- **PostgreSQL:** Redis Lua kaybedenleri eler, sıcak koltuk için PostgreSQL’e en fazla bir yazma ulaşır. Satır kilidi çekişmesi oluşmaz.
- **Redis:** Lua script komut başına on mikrosaniye mertebesindedir (tahmin). 3.000 RPS, tek primary’nin kapasitesinin (≈ 100.000 ops/sn, tahmin) çok altındadır.
- **Kafka:** Hold yolunda yoktur. Olsaydı `key = seatId` ile sıcak partition doğurur, bu yüzden hold’u Kafka’dan geçirmem.

**Gerçek zayıflık:** Failover’da asenkron replikasyon son yazmaları kaybettirir. Yeni primary aynı koltuğu ikinci kişiye `OK` diyebilir, PostgreSQL bunu yakalar ama kullanıcı hold’unu kaybeder. Uzun süren bir komut (örn. büyük `MGET`) tek thread’i de bloke eder.

**Önlemler (etki sırasıyla):**

1. **Negatif cache:** Dolu ve tutulan koltuk uygulama belleğinde 2 sn “dolu” işaretlenir, istek Redis’e gitmeden 409 alır. Sıcak denemelerin ≈ %90’ı Redis’e ulaşmaz (tahmin).
2. **Snapshot okuması replica’dan:** `MGET` primary’yi bloke etmez.
3. **Failover sonrası güvenli mod:** Admission 5 sn durur, PostgreSQL’deki `HELD` ve `SOLD` satırlarından Redis anahtarları yeniden yazılır.
4. **Talebi yaymak:** Kullanıcı başına koltuk başına 1 deneme/sn limiti. 409’dan sonra UI benzer koltukları önerir.
5. **Ölçek gerekirse:** Redis Cluster ve `{event:section}` hash tag’i ile bölüm bazlı sharding. Bedeli: tek hold’daki koltuklar aynı bölümde olmalıdır (çapraz slot Lua çalışmaz), bu bir ürün kuralı olur.

**Reddedilen alternatif:** Key salting (anahtarı parçalara bölmek). Sıcak koltuk tek bir kaynaktır ve yazmaları tek anahtarda seri olmalıdır. Salting okuma yükünü dağıtır, tekil koltuk atomikliğini bozar.

**Failure:** Primary çökerse replica promote edilir (tahmin: 10-30 sn). Bu sürede hold istekleri 503 alır, başlamış order’lar PostgreSQL’de güvendedir.

**Çift satış garantisi:** Redis zayıflasa bile kural PostgreSQL’dedir. Bedeli kullanıcı sürtünmesidir, tutarsız satış değil.

## Tasarımın Zayıf Noktaları

En zayıf üç nokta sırasıyla `redis-inventory` primary’si, ödeme sağlayıcı bağımlılığı ve admission controller’dır. Üçünde de çift satış oluşmaz, çünkü kural PostgreSQL’dedir. Zarar kullanıcı sürtünmesi ve kaçan satıştır. Eşik değerleri tahmindir ve yük testiyle kalibre edilir.

| # | Zayıf nokta | Neden zayıf | İlk müdahale | Production’da hangi metrikle fark edilir |
| --- | --- | --- | --- | --- |
| 1 | `redis-inventory` primary | Tek instance, asenkron replikasyon. Failover son yazmaları kaybettirir, uzun komut tek thread’i bloke eder | Replica’yı promote et. Admission’ı kill-switch ile durdur. PostgreSQL’deki `HELD` ve `SOLD` satırlarından Redis anahtarlarını yeniden yaz. Ardından admission’ı aç | Lua script p99 gecikmesi (> 5 ms alarm). Replikasyon offset farkı. Hold’ların Redis’ten geçip PostgreSQL CAS’ında reddedilme oranı (normalde ≈ 0, > %1 alarm). Bu oran Redis ve PostgreSQL sapmasının doğrudan işaretidir |
| 2 | Ödeme sağlayıcı bağımlılığı | Sağlayıcı yavaşlarsa `PAYMENT_PENDING` siparişler birikir ve koltuklar bloke kalır. 100 TPS üst sınırı aşılırsa kuyruk dolar | Circuit breaker açılır. Admission controller yeni kullanıcı almayı durdurur (yeni hold üretmek koltuğu boşa bloke eder). Reconciliation çalışmaya devam eder. Kullanıcıya “ödeme geçici olarak yavaş” mesajı gösterilir | Sağlayıcı çağrısı p95 (> 3 sn alarm). Hata oranı (> %5). 5 dk’dan eski `PENDING` ödeme sayısı. Webhook gecikmesi |
| 3 | Admission controller ve `redis-queue` | Tek instance (ShedLock). Geri besleme gecikmeli olduğu için `served` fazla ilerlerse 10.000 tavanı aşılır. Leader düşerse admission durur | Kill-switch ile `served` sabitlenir. Sabit hızlı moda geçilir (42 kullanıcı/sn). Yeni leader seçilir | `active_sessions` / tavan (> %110 alarm). `served` ilerleme hızı (10 sn’den uzun süre 0 ise alarm). Poll p99 gecikmesi ve 5xx oranı. CDN origin hit oranı |

## Terimler Sözlüğü

Sözlükte yalnızca cevaplarda geçen terimler vardır. Her terim için tanım, bu senaryodaki rolü ve mümkünse Java/Spring/Kafka analojisi verilir.

- **ACID** — Transaction’ın dört garantisi: atomicity, consistency, isolation, durability. *Senaryoda:* hold, order ve ticket tek transaction’da değişir, yarım kalmaz. *Analoji:* `@Transactional` içindeki tüm repository çağrıları birlikte commit olur ya da birlikte rollback olur.
- **Admission controller** — Kuyruktan çekirdeğe giren kullanıcı sayısını ayarlayan döngü. *Senaryoda:* her saniye `served` sayacını `cap - active` kadar ilerletir ve aktif kullanıcıyı 10.000’de tutar. *Analoji:* Kafka consumer’ında `max.poll.records` ile tüketim hızını sınırlamak.
- **AOF (Append Only File)** — Redis’in her yazmayı dosyaya eklediği kalıcılık modu. `appendfsync everysec` ayarında disk saniyede bir senkronlanır, son saniye kaybolabilir. *Senaryoda:* Redis’in kayıt sistemi olmamasının gerekçesi. *Analoji:* Kafka producer’da `acks=1`: hızlıdır, son yazma kaybolabilir.
- **API Gateway** — İstemci ile servisler arasındaki tek giriş noktası; kimlik doğrulama, rate limit ve yönlendirme yapar. *Senaryoda:* join ve hold öncesi token doğrulaması ve rate limit. *Analoji:* Spring Cloud Gateway.
- **Asenkron replikasyon (primary/replica, failover, promote)** — Primary yazmayı onaylar, replica’ya sonradan iletir. Primary çökerse replica primary’ye terfi eder (failover, promote) ve henüz iletilmemiş yazmalar kaybolur. *Senaryoda:* `redis-inventory` zayıflığının kaynağı. *Analoji:* Kafka’da `acks=1` ile leader yazıp çökmesi.
- **At-least-once, at-most-once, exactly-once** — Teslim garantileri: en az bir kez (tekrar olabilir), en fazla bir kez (kayıp olabilir), tam bir kez (uçtan uca pratikte zordur). *Senaryoda:* webhook’lar en-az-bir-kez gelir, `processed_messages` tekrarı eler ve etki tek olur (effectively-once). *Analoji:* Kafka consumer’ında önce işle sonra offset commit et: at-least-once.
- **Autoscaling** — Yük metriğine göre pod sayısını otomatik değiştirmek. Yeni pod’ların hazır olması dakikalar sürer. *Senaryoda:* 20:00 patlamasını yakalayamaz, bu yüzden pre-warm uygulanır. *Analoji:* Kubernetes HPA.
- **Bitmap** — Her öğe için bir ya da birkaç bit tutan sıkı veri yapısı. *Senaryoda:* koltuk başına 2 bit ile 50.000 koltuğun doluluğu 12,5 KB. *Analoji:* Java `BitSet`.
- **Bulkhead** — Bir bileşenin yükünün veya arızasının diğerine sızmasını engelleyen izolasyon. *Senaryoda:* `redis-queue` ve `redis-inventory` ayrı instance’lardır. *Analoji:* Resilience4j Bulkhead.
- **CAPTCHA** — Kullanıcının insan olduğunu doğrulayan test. *Senaryoda:* edge’de join sırasında botun maliyetini artırır.
- **CAS (compare-and-set)** — Bir değeri yalnızca beklenen durumdaysa değiştirmek. *Senaryoda:* `UPDATE ... WHERE status = 'HELD'` ile koltuk ve order geçişlerinde tek kazanan çıkar. *Analoji:* `AtomicReference.compareAndSet`.
- **CDC ve Debezium** — Change Data Capture: veritabanı değişikliklerini log’dan okuyup yayınlamak. Debezium bunu Kafka Connect ile yapar ve PostgreSQL’de replication slot kullanır. *Senaryoda:* outbox için değerlendirilip reddedildi. *Analoji:* Outbox tablosunu poller yerine veritabanı log’undan okuyan yöntem.
- **CDN (edge, origin)** — İçeriği kullanıcıya yakın edge noktalarından sunan ağ. Asıl sunucu origin’dir. *Senaryoda:* 500 GB statik yük edge’de karşılanır, origin’e inmez.
- **Çekiliş penceresi** — Kuyruğun ilk 5 dakikasında gelenlere rastgele sıra veren aralık. *Senaryoda:* hız avantajını kaldırır, botlara fayda sağlamaz.
- **Circuit breaker** — Bir bağımlılık sürekli hata verirse çağrıları geçici olarak kesen koruma. *Senaryoda:* ödeme sağlayıcı yavaşlayınca açılır. *Analoji:* Resilience4j CircuitBreaker.
- **Compensation** — Tamamlanmış bir adımı geri alan telafi işlemi. *Senaryoda:* Redis OK, PostgreSQL hata verirse Redis anahtarları silinir. `EXPIRED` order için ödeme gelirse iade başlar. *Analoji:* Saga’daki telafi adımı.
- **Connection pool (HikariCP, PgBouncer)** — Açık veritabanı bağlantılarını yeniden kullanan havuz. HikariCP uygulama içindedir, PgBouncer veritabanı önünde bağlantıları birleştirir. *Senaryoda:* 30 pod × 20 = 600 bağlantıyı PostgreSQL’e doğrudan göndermemek için kullanılır.
- **Consumer lag** — Consumer’ın işlediği son mesaj ile topic’in sonu arasındaki fark. *Senaryoda:* e-posta servisi çökünce lag birikir, servis dönünce erir. *Analoji:* `kafka-consumer-groups` çıktısındaki LAG kolonu.
- **DLQ (Dead Letter Queue)** — Tekrar denemelerden sonra işlenemeyen mesajların gittiği ayrı topic. *Senaryoda:* 5 denemeden sonra e-posta mesajı DLQ’ya gider. *Analoji:* Spring Kafka `DeadLetterPublishingRecoverer`.
- **Dual write** — Aynı bilgiyi iki sisteme ayrı ayrı yazmak (örn. veritabanı ve Kafka). Biri başarısız olursa tutarsızlık doğar. *Senaryoda:* outbox ile önlenir.
- **Fail-open, fail-closed, fail-soft** — Bir koruma bileşeni çökünce izin vermek (open), reddetmek (closed) ya da kuralları gevşeterek sürdürmek (soft). *Senaryoda:* `redis-queue` çökünce fail-closed, CAPTCHA sağlayıcısı çökünce fail-soft.
- **FOR UPDATE ve SKIP LOCKED (satır kilidi)** — `FOR UPDATE` seçilen satırları kilitler, `SKIP LOCKED` kilitli satırları atlar. *Senaryoda:* outbox poller’ın birden çok instance’ta aynı satırı almamasını sağlar. Koltuk hold’unda tek başına kullanılması reddedildi. *Analoji:* JPA `@Lock(PESSIMISTIC_WRITE)`.
- **GraphQL** — İstemcinin hangi alanları istediğini sorguda belirttiği API stili. *Senaryoda:* sorgu bazlı cache CDN’de zorlaştığı için reddedildi.
- **Hash tag, hash slot, sharding** — Redis Cluster anahtarı 16.384 slot’tan birine atar. Anahtardaki `{...}` kısmı slot’u belirler. Aynı slot’taki anahtarlar tek Lua script’inde kullanılabilir. Sharding veriyi parçalara bölmektir. *Senaryoda:* ölçek gerekirse bölüm bazlı sharding. *Analoji:* Kafka partition key.
- **HMAC (kid)** — Gizli anahtarla üretilen imza, veriyi değiştirmeyi engeller. `kid` hangi anahtarın kullanıldığını gösterir ve anahtar döndürmeyi mümkün kılar. *Senaryoda:* `queueToken` ve `accessToken` imzası. *Analoji:* JWT HS256 imzası.
- **Hold** — Koltuğu satın alma süresince geçici ayırmak. *Senaryoda:* 10 dakika sürer, ödeme başlayınca durur.
- **Hot key / hot partition (hot seat, key salting)** — Yükün tek anahtara ya da partition’a orantısız yığılması. Key salting anahtara ek ekler ve yükü dağıtır, ancak tek kaynağın atomik yazısını bölemez. *Senaryoda:* en iyi koltuklara gelen yoğun deneme. *Analoji:* Kafka’da tek `key` yüzünden bir partition’ın şişmesi.
- **Idempotency key (idempotent)** — Aynı isteğin tekrarında aynı sonucu veren tasarım. İstemci her niyet için benzersiz bir anahtar gönderir. *Senaryoda:* hold ve ödeme isteklerinin tekrarı ikinci hold ya da ikinci ödeme yaratmaz. *Analoji:* Kafka idempotent producer’ın tekrar eden mesajı elemesi.
- **Immutable (Cache-Control)** — `Cache-Control: immutable` içeriğin değişmeyeceğini söyler, tarayıcı ve CDN yeniden doğrulamaz. *Senaryoda:* hash’li harita dosyası 1 yıl cache’lenir.
- **Kafka (topic, partition, partition key, retention, idempotent producer)** — Mesajlar topic’lerde saklanır. Her topic partition’lara bölünür ve aynı key aynı partition’a gider. Retention mesajın ne kadar saklanacağını belirler. Idempotent producer tekrar gönderimde mesajı çiftlemez. *Senaryoda:* `order-events` topic’i (key = `orderId`) e-posta, fatura ve rapor consumer’larını besler.
- **Keyspace notification** — Redis’in anahtar süresi dolunca yayınladığı bildirim. En-fazla-bir-kez teslim eder, bağlantı kopunca kaybolur. *Senaryoda:* hold bitişi için güvenilmez bulunup reddedildi.
- **Kill-switch** — Bir davranışı kod değiştirmeden anında durduran yapılandırma bayrağı. *Senaryoda:* admission’ı donduran bayrak. *Analoji:* Spring Cloud Config ile açılıp kapanan feature flag.
- **Lazy evaluation (tembel değerlendirme)** — Bir durumu arka plan işiyle değil, okunulduğu anda hesaplamak. *Senaryoda:* süresi dolmuş `HELD` satırı CAS koşulunda boş sayılır. *Analoji:* JPA `FetchType.LAZY`: veri ihtiyaç anında yüklenir.
- **Little yasası** — Sistemdeki ortalama öğe sayısı = giriş hızı × sistemde kalma süresi. *Senaryoda:* 10.000 aktif = λ × 240 sn denkleminden admission hızı (≈ 42/sn) bulunur.
- **Load shedding** — Aşırı yükte istekleri bilerek ucuz bir yanıtla reddetmek. *Senaryoda:* `SOLD_OUT` durumunda 1M poll statik yanıtla kesilir.
- **LWT ve Paxos** — Cassandra’nın koşullu yazması (Lightweight Transaction) Paxos konsensüsünü kullanır ve normal yazmadan yavaştır. *Senaryoda:* Cassandra’yı reddetme gerekçesi.
- **Lua script (Redis)** — Redis’in sunucu tarafında çalıştırdığı script. Tek thread’de, araya komut girmeden atomik çalışır. *Senaryoda:* 1-4 koltuğun all-or-nothing hold’u. *Analoji:* Veritabanında stored procedure.
- **MGET ve pipeline** — `MGET` çok sayıda anahtarı tek komutla okur, pipeline birden çok komutu tek round-trip’te gönderir. *Senaryoda:* snapshot job’u 50.000 anahtarı 5 batch’te okur.
- **Micro-cache** — Çok kısa süreli (1-2 sn) cache. *Senaryoda:* `GET /availability` CDN’de 2 sn tutulur, binlerce istek tek origin çağrısına iner.
- **NAT** — Birden çok cihazın tek dış IP ile çıktığı ağ çevirisi. *Senaryoda:* kurum ağındaki gerçek kullanıcılar IP bazlı hard-block’a takılmasın diye IP skor girdisi olarak kullanılır.
- **Negative cache** — “Dolu” ya da “yok” gibi olumsuz sonucu kısa süre bellekte tutmak. *Senaryoda:* dolu koltuk 2 sn işaretlenir, istek Redis’e gitmeden 409 alır. *Analoji:* Caffeine’de kısa TTL’li cache.
- **NX ve PX** — Redis seçenekleri: `NX` anahtar yoksa yaz, `PX` süreyi milisaniye olarak belirler. `SETNX` kilit amacıyla kullanılan eski komuttur. *Senaryoda:* hold anahtarı süreli yazılır. `ZADD NX` tekrar join’i aynı kayıtta tutar.
- **Optimistic concurrency (WATCH/MULTI, version)** — Çakışmayı kilitlemeden, commit anında kontrol edip çakışırsa yeniden denemek. Redis’te `WATCH`/`MULTI`, JPA’da `@Version` kullanılır. *Senaryoda:* sıcak koltukta retry fırtınası yarattığı için hold’da seçilmedi.
- **Outbox (poller)** — Olayı iş verisiyle aynı transaction’da `outbox` tablosuna yazıp ayrı bir süreçle (poller) Kafka’ya taşıma deseni. *Senaryoda:* `PAID` transaction’ıyla yazılan olay kaybolmaz. *Analoji:* Spring `@Scheduled` ile çalışan publisher.
- **Partial index / partial UNIQUE** — Yalnızca bir koşulu sağlayan satırları kapsayan index. *Senaryoda:* siparişe tek aktif ödeme, kullanıcıya tek aktif hold kuralını veritabanına gömer.
- **Partitioning (PostgreSQL)** — Büyük tabloyu bir anahtara göre fiziksel parçalara ayırmak. *Senaryoda:* `event_seats` tablosu `event_id` ile bölünür.
- **Pre-warm** — Beklenen yükten önce pod, bağlantı ve cache’i hazır etmek. *Senaryoda:* 19:30’da `queue-service` sabit replica sayısına çıkarılır.
- **Rate limit (token bucket)** — Belirli sürede kabul edilen istek sayısını sınırlamak. Token bucket kovaya sabit hızla jeton ekler, her istek bir jeton harcar. *Senaryoda:* gateway’de IP, hesap ve cihaz başına uygulanır. *Analoji:* Resilience4j RateLimiter.
- **Read replica** — Yalnızca okuma için kullanılan veritabanı kopyası. *Senaryoda:* `catalog-service` buradan okur ve primary’yi korur.
- **Reconciliation** — İki sistemin kayıtlarını karşılaştırıp farkı kapatmak. *Senaryoda:* callback gelmeyen ödemenin durumunu sağlayıcıdan sormak, Redis’i PostgreSQL’den yeniden kurmak.
- **Redlock** — Redis üzerinde dağıtık kilit algoritması. Birden çok node ve saat varsayımı gerektirir. *Senaryoda:* tek primary’de gereksiz bulunup reddedildi.
- **Retry-After** — Sunucunun istemciye ne kadar sonra tekrar deneyeceğini söylediği HTTP header’ı. *Senaryoda:* 429 yanıtında ve poll aralığında kullanılır.
- **RPO (Recovery Point Objective)** — Felakette kabul edilen veri kaybı süresi. *Senaryoda:* ödenmiş sipariş için RPO = 0, synchronous standby ile.
- **RPS, TPS, p95/p99** — Saniyedeki istek (RPS) ve transaction (TPS) sayısı. p95/p99 isteklerin %95/%99’unun altında kaldığı gecikmedir. *Senaryoda:* kapasite hesabı ve alarm eşikleri.
- **Saga** — Dağıtık işlemi, her adımı telafi edilebilen yerel transaction’lar zinciriyle yönetmek. *Senaryoda:* hold, order ve ticket tek serviste tutularak saga’dan kaçınıldı.
- **ShedLock (leader election)** — Zamanlanmış bir işin birden çok instance’tan yalnızca birinde çalışmasını sağlayan kilit. *Senaryoda:* sweeper ve admission controller tek instance’ta çalışır. *Analoji:* Spring `@Scheduled` ile ShedLock.
- **Snapshot** — Bir verinin belirli andaki kopyası. *Senaryoda:* doluluk bitmap’i saniyede bir üretilir.
- **Sorted Set (ZSET)** — Skora göre sıralı, üyeleri tekil Redis veri yapısı. `ZADD` ekler, `ZRANK` sırayı verir, `ZCARD` eleman sayısını verir, `ZREMRANGEBYSCORE` skor aralığını siler. *Senaryoda:* bekleme kuyruğu ve aktif oturumlar. *Analoji:* Java `TreeMap`.
- **SSE ve WebSocket** — Sunucunun istemciye anında veri ittiği kalıcı bağlantılar (SSE tek yönlü, WebSocket iki yönlü). *Senaryoda:* 1M bağlantı maliyeti ve yeniden bağlanma fırtınası yüzünden kullanılmadı.
- **Stateless** — Servisin istekler arası durum tutmaması. Durum token’da ya da dış depoda durur. *Senaryoda:* `queue-service` pod’u çökse başka pod devam eder. *Analoji:* Spring REST controller’da session yerine JWT kullanmak.
- **Sweeper** — Süresi dolmuş kayıtları periyodik temizleyen arka plan işi. *Senaryoda:* 30 sn’de bir `HELD` order’ları `EXPIRED` yapar.
- **Synchronous standby** — Primary’nin commit’i onaylamadan önce yazının ulaştığı yedek veritabanı (`synchronous_commit = on`). *Senaryoda:* ödenmiş sipariş için RPO = 0 sağlar, yazma gecikmesini 1-2 ms artırır.
- **System of record** — Bir verinin resmi ve nihai kaynağı olan sistem. *Senaryoda:* PostgreSQL.
- **TTL (Time To Live)** — Bir kaydın otomatik silinmeden önce yaşayacağı süre. *Senaryoda:* hold anahtarının 10 dk + 5 sn ömrü. *Analoji:* Kafka topic’in `retention.ms` ayarı.
- **UNIQUE ve CHECK constraint** — Veritabanının tekrarı ve geçersiz değeri reddeden kuralları. *Senaryoda:* `tickets` UNIQUE (`event_id`, `seat_id`) çift satışın son duvarıdır. *Analoji:* Bean Validation’ın veritabanı seviyesindeki karşılığı.
- **Virtual thread (Java 21)** — JVM’in yönettiği, binlercesi açılabilen hafif thread. Bloklayan I/O sırasında platform thread’i serbest bırakır. *Senaryoda:* poll endpoint’inin yüksek eşzamanlılığı. *Analoji:* Spring Boot’ta `spring.threads.virtual.enabled=true`.
- **WAF** — Web Application Firewall: kötü amaçlı trafiği edge’de filtreler. *Senaryoda:* CDN önünde bot ve saldırı trafiği için kullanılır.
- **Waiting room** — Girişi kontrollü sıraya alıp çekirdeğe sınırlı sayıda kullanıcı bırakan katman. *Senaryoda:* 1M kişiyi 10.000 aktif kullanıcıya düşürür.
- **Webhook** — Sağlayıcının bir olay olunca bizim endpoint’imizi çağırması. *Senaryoda:* ödeme sonucu callback’i. İmza doğrulanır, tekrarı `provider_event_id` UNIQUE ile elenir.
