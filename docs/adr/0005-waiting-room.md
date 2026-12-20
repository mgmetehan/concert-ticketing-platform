# ADR 0005: Waiting room tasarımı

Durum: kabul edildi

## Bağlam

Satış açılışında 1 milyon kişi aynı anda gelir; erken gelen avantajı, bot saldırısı ve Redis'e poll başına komut yükü sorundur.

## Karar

Redis ZSET `queue:{e}`, `ZADD NX` ile join idempotent. İlk pencerede (dev 30 sn, prod 5 dk) skor rastgele (çekiliş), sonrası geliş zamanı. Pencere sonrası ilk poll'da tek `ZRANK`, rank HMAC imzalı `queueToken` içine gömülür; `position = rank - served`. `served` tek admission controller (ShedLock) tarafından ilerletilir, aktif oturum sayısı `active:{e}` ZSET ile tavanda tutulur (dev 200, prod hedefi 10.000). `accessToken` 15 dk, claim penceresi 3 dk, kaçıran sona yazılır. Tüm koltuklar SOLD olunca `EventSoldOut` olayıyla bekleyenler `SOLD_OUT` görür.

## Sonuçlar

Poll başına Redis komutu yoktur (`served` 1 sn önbellekte). Kuyruk ilerleyişi tek denetleyiciye bağlıdır: duraklarsa herkes bekler (runbook). Aktif oturum tavanı satın alma akışına giren kişi sayısını sınırlar, hold yoluna binen yük bu tavan ve ödeme süresiyle belirlenir.
