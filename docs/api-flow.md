# Uçtan uca API akışı (curl)

Doğal bir satın alma akışını sırayla gösterir. Aynı akışın Postman karşılığı `postman/` altındadır.
Önkoşul: `docker compose --profile apps up -d --wait` ve `make seed` (etkinlik 1, 50.000 koltuk).
Tüm blokları sırayla aynı kabukta çalıştırın (değişkenler birbirine taşınır). `jq` ve `python3` gerekir.

Kullanıcı istekleri edge (8080) üzerinden gateway'e gider. `/internal/**` uçları gateway ve edge'den **geçmez**, servis
portlarından `X-Internal-Token` ile çağrılır.

## 0. Hazırlık

```bash
BASE=http://localhost:8080          # edge -> api-gateway
EVENT=1
IT="X-Internal-Token: dev-internal-token"   # .env: APP_INTERNAL_TOKEN
USER_ID="alice-$(date +%s)"
```

Satışı 2 dakika önce açılmış say (çekiliş penceresi kapalı, kuyruk FIFO):

```bash
SALE_AT=$(python3 -c 'import datetime as d;print((d.datetime.now(d.timezone.utc)-d.timedelta(minutes=2)).strftime("%Y-%m-%dT%H:%M:%SZ"))')
curl -s -X POST "http://localhost:8101/internal/admin/queue/$EVENT/sale-start?at=$SALE_AT" -H "$IT"
```

Mock ödeme sağlayıcısını sağlıklı moda al:

```bash
curl -s -X POST http://localhost:8104/internal/mock/payment/config -H "$IT" -H 'Content-Type: application/json' \
  -d '{"latencyMs":0,"failRate":0,"timeoutRate":0,"dropWebhookRate":0,"duplicateWebhookRate":0,"webhookDelayMs":500,"statusUnknownRate":0}'
```

## 1. Kimlik

```bash
JWT=$(curl -s -X POST "$BASE/api/auth/dev-token?userId=$USER_ID&registered=true" | jq -r '.data.token')
AUTH="Authorization: Bearer $JWT"
echo "$JWT"
```

## 2. Katalog (GET herkese açık)

```bash
curl -s "$BASE/api/catalog/events/$EVENT" | jq
curl -s "$BASE/api/catalog/events/$EVENT/seatmap?v=1" -o /dev/null -w 'seatmap: %{http_code} %{size_download} bayt\n'
```

Doluluk bitmap'i (koltuk başına 2 bit: 0 boş, 1 tutuluyor, 2 satıldı, gzip). İki boş koltuk seç
(koltuk id = indeks + 1, temiz seed'de):

```bash
SEATS=$(curl -s --compressed "$BASE/api/catalog/events/$EVENT/availability" | python3 -c '
import random, sys
b = sys.stdin.buffer.read()
free = [i + 1 for i in range(len(b) * 4) if (b[i >> 2] >> ((i & 3) * 2)) & 3 == 0]
print(",".join(map(str, random.sample(free, 2))))')
echo "seçilen koltuklar: $SEATS"
```

## 3. Waiting room

Captcha stub'ı `dev-pass` kabul eder (başlık yoksa 403):

```bash
QTOKEN=$(curl -s -X POST "$BASE/api/queue/events/$EVENT/queue/join" -H "$AUTH" -H 'X-Captcha-Token: dev-pass' | jq -r '.data.queueToken')
```

Sıra gelene kadar durum sorgula. Her yanıt yeni bir `queueToken` döner (rank gömülü), onu kullanın:

```bash
ACCESS=""
for i in $(seq 1 60); do
  R=$(curl -s "$BASE/api/queue/events/$EVENT/queue/status" -H "$AUTH" -H "X-Queue-Token: $QTOKEN")
  QTOKEN=$(echo "$R" | jq -r '.data.queueToken')
  STATUS=$(echo "$R" | jq -r '.data.status'); echo "durum: $STATUS sıra: $(echo "$R" | jq -r '.data.position')"
  [ "$STATUS" = ADMITTED ] && { ACCESS=$(echo "$R" | jq -r '.data.accessToken'); break; }
  [ "$STATUS" = SOLD_OUT ] && { echo "tükendi"; break; }
  sleep 2
done
```

Durumlar: `LOTTERY` (çekiliş penceresi sürüyor), `WAITING`, `ADMITTED` (accessToken 15 dk geçerli), `SOLD_OUT`.

## 4. Koltuk tutma

`X-Access-Token` ve `Idempotency-Key` zorunlu. Koltuk başkasındaysa 409, hesap başına 4 koltuk aşılırsa 422:

```bash
ORDER=$(curl -s -X POST "$BASE/api/booking/events/$EVENT/holds" -H "$AUTH" -H "X-Access-Token: $ACCESS" \
  -H "Idempotency-Key: $USER_ID-hold-1" -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[$SEATS],\"contactEmail\":\"$USER_ID@example.com\"}" | tee /dev/stderr | jq -r '.data.orderId')
echo "order: $ORDER"
```

Aynı `Idempotency-Key` ile tekrar: 200 ve aynı order, yeni order açılmaz:

```bash
curl -s -o /dev/null -w 'tekrar: %{http_code}\n' -X POST "$BASE/api/booking/events/$EVENT/holds" -H "$AUTH" -H "X-Access-Token: $ACCESS" \
  -H "Idempotency-Key: $USER_ID-hold-1" -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[$SEATS],\"contactEmail\":\"$USER_ID@example.com\"}"
curl -s "$BASE/api/booking/orders/$ORDER" -H "$AUTH" | jq '.data | {status, seatIds, totalCents, holdExpiresAt}'
```

## 5. Ödeme (mock sağlayıcı)

202 döner, mock sağlayıcı ~0,5 sn sonra webhook yollar. Aynı anahtarla ikinci istek tek ödemedir:

```bash
for i in 1 2; do
  curl -s -o /dev/null -w "ödeme #$i: %{http_code}\n" -X POST "$BASE/api/payments/orders/$ORDER/payments" -H "$AUTH" -H "Idempotency-Key: $USER_ID-pay-1"
done
for i in $(seq 1 60); do
  S=$(curl -s "$BASE/api/booking/orders/$ORDER" -H "$AUTH" | jq -r '.data.status'); echo "order: $S"
  [ "$S" = PAID ] && break; sleep 1
done
```

## 6. Ödeme sonrası (Kafka üzerinden, birkaç sn içinde)

```bash
sleep 3
curl -s "http://localhost:8106/invoices/by-order/$ORDER" | jq                                   # fatura (invoice-service)
curl -s "http://localhost:8105/internal/mock/emails?orderId=$ORDER" -H "$IT" | jq '.data | length' # 1 e-posta (mock gönderici)
curl -s "http://localhost:8107/reports/sales?eventId=$EVENT" | jq '.data | {ordersCount, seatsCount, revenueCents}'
make invariants                                                                                   # çıktı boş olmalı
```

## 7. Güvenlik denetimleri (beklenen kodlar)

```bash
curl -s -o /dev/null -w 'JWT yok: %{http_code} (401)\n' "$BASE/api/booking/orders/1"
curl -s -o /dev/null -w 'captcha yok: %{http_code} (403)\n' -X POST "$BASE/api/queue/events/$EVENT/queue/join" -H "$AUTH"
curl -s -o /dev/null -w 'accessToken yok: %{http_code} (401)\n' -X POST "$BASE/api/booking/events/$EVENT/holds" -H "$AUTH" \
  -H 'Idempotency-Key: x' -H 'Content-Type: application/json' -d '{"seatIds":[1]}'
curl -s -o /dev/null -w 'internal gateway üzerinden: %{http_code} (404)\n' -X POST "$BASE/api/booking/internal/admin/rebuild-inventory" -H "$IT"
```

## 8. Yönetim ve arıza enjeksiyonu

```bash
# kuyruğu duraklat / sürdür (kill-switch)
curl -s -X POST "http://localhost:8101/internal/admin/queue/$EVENT/pause"  -H "$IT"
curl -s -X POST "http://localhost:8101/internal/admin/queue/$EVENT/resume" -H "$IT"

# redis-inventory kaybolursa PostgreSQL'den yeniden kur
curl -s -X POST http://localhost:8103/internal/admin/rebuild-inventory -H "$IT"

# ödeme sağlayıcı: timeout + kayıp webhook (ödeme PENDING kalır, reconciliation sonucu bulur), sonra sıfırla
curl -s -X POST http://localhost:8104/internal/mock/payment/config -H "$IT" -H 'Content-Type: application/json' -d '{"timeoutRate":1,"dropWebhookRate":1}'
curl -s http://localhost:8104/internal/mock/payment/stats -H "$IT"
curl -s -X POST http://localhost:8104/internal/mock/payment/reset -H "$IT"

# e-posta sağlayıcısı: bozdur ve düzelt (bilet DB'de kalır, e-posta yeniden denemeyle gider)
curl -s -X POST http://localhost:8105/internal/mock/email/config -H "$IT" -H 'Content-Type: application/json' -d '{"failRate":1}'
curl -s -X POST http://localhost:8105/internal/mock/email/config -H "$IT" -H 'Content-Type: application/json' -d '{"failRate":0}'

# hold'dan vazgeç (yalnızca HELD order; yeni kullanıcı + yeni hold ile deneyin)
curl -s -X DELETE "$BASE/api/booking/orders/$ORDER/holds" -H "$AUTH"

# ödeme webhook'u: gövdenin HMAC-SHA256 imzası (hex) X-Signature başlığında
BODY='{"eventId":"evt_manual_1","providerRef":"prov_REPLACE","idempotencyKey":"'$USER_ID'-pay-1","status":"SUCCEEDED","amountCents":10000}'
SIG=$(printf '%s' "$BODY" | openssl dgst -sha256 -hmac dev-webhook-secret | awk '{print $NF}')
curl -s -X POST http://localhost:8104/webhooks/payments -H "X-Signature: $SIG" -H 'Content-Type: application/json' -d "$BODY"
```
