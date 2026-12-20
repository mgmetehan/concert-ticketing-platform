#!/usr/bin/env bash
# Uçtan uca mutlu yol, edge (8080) üzerinden: dev-token → kuyruk (captcha) → accessToken → hold → ödeme →
# (mock webhook ya da reconciliation) → order PAID, biletler, fatura/e-posta/rapor, invariantlar.
# Önkoşul: docker altyapısı (make up) ve seed edilmiş etkinlik (make seed). Uygulamalar ya `--profile apps` ile
# container'larda ya da host'ta çalışır; eksik olanları script host'ta başlatır ve işi bitince durdurur.
# Ortam: API_URL (varsayılan edge http://localhost:8080), QUEUE_URL (internal uç, varsayılan :8101), EVENT_ID (1).
cd "$(dirname "$0")/.." || exit 1
[ -f .env ] && { set -a; . ./.env; set +a; }
API=${API_URL:-http://localhost:8080}
QUEUE_INTERNAL=${QUEUE_URL:-http://localhost:8101}
EVENT_ID=${EVENT_ID:-1}
STARTED=""
EDGE_REPOINTED=""
PSQL="docker exec -i ctp-postgres psql -U ticketing -d booking_db -tA"

fail() { echo "FAIL: $*"; exit 1; }
cleanup() {
  [ -n "$STARTED" ] && ./scripts/local-run.sh stop $STARTED >/dev/null 2>&1
  [ -n "$EDGE_REPOINTED" ] && env -u EDGE_UPSTREAM docker compose up -d --force-recreate --wait edge >/dev/null 2>&1
}
trap cleanup EXIT

healthy() { curl -sf "http://localhost:$1/actuator/health" | grep -q '"status":"UP"'; }

# platform + uygulamalar (yalnızca eksik olanlar)
need=""
healthy 8888 || need="config-server $need"
healthy 8761 || need="$need discovery-server"
for pair in 8100:api-gateway 8101:queue-service 8102:catalog-service 8103:booking-service 8104:payment-service 8105:notification-service 8106:invoice-service 8107:reporting-service; do
  healthy "${pair%%:*}" || need="$need ${pair##*:}"
done
# E2E_NO_START=1: eksik servis başlatma (chaos senaryoları bir servisi bilerek durdurur)
if [ -n "$need" ] && [ -z "${E2E_NO_START:-}" ]; then
  ./scripts/local-run.sh start $need >/dev/null || fail "servisler başlamadı: $need"
  STARTED="$need"
  for port in 8100 8101 8102 8103 8104 8105 8106 8107; do
    for _ in $(seq 1 90); do healthy $port && break; sleep 2; done
    healthy $port || fail "port $port ayağa kalkmadı"
  done
  sleep 12 # Eureka kayıt/önbellek yayılımı (fetch 5 sn + loadbalancer cache 5 sn)
fi

# edge gateway'e ulaşamıyorsa (gateway host'ta çalışıyor): edge'i host'taki gateway'e çevir
probe() { curl -s -o /dev/null -w '%{http_code}' -X POST "$API/api/auth/dev-token?userId=probe"; }
if [ "$(probe)" != "200" ]; then
  EDGE_UPSTREAM=host.docker.internal:8100 docker compose up -d --force-recreate --wait edge >/dev/null 2>&1
  EDGE_REPOINTED=1
  [ "$(probe)" = "200" ] || fail "edge ($API) api-gateway'e ulaşamıyor"
fi

n=$($PSQL -c "select count(*) from event_seats where event_id = $EVENT_ID") || fail "booking_db'ye erişilemedi (make up?)"
if [ "${n:-0}" -eq 0 ]; then # temiz kurulum: seed yalnızca local profilde otomatik çalışır, container yığınında make seed gerekir
  echo "etkinlik $EVENT_ID yok, make seed çalıştırılıyor"
  make -s seed >/tmp/e2e-seed.log 2>&1 || { tail -5 /tmp/e2e-seed.log; fail "make seed başarısız"; }
  n=$($PSQL -c "select count(*) from event_seats where event_id = $EVENT_ID")
fi
[ "${n:-0}" -gt 0 ] || fail "etkinlik $EVENT_ID seed edilmemiş (make seed)"

USER="e2e-$(date +%s)-$RANDOM"
KEY="hold-$USER"
SEATS=$($PSQL -c "select seat_id from event_seats where event_id = $EVENT_ID and status = 'AVAILABLE' order by random() limit 2" | paste -sd, -)
[ -n "$SEATS" ] || fail "boş koltuk yok"
echo "kullanıcı=$USER koltuklar=$SEATS"

# 0. kimlik: dev-token (JWT'siz istek reddedilmeli)
code=$(curl -s -o /dev/null -w '%{http_code}' "$API/api/booking/orders/1")
[ "$code" = "401" ] || fail "JWT'siz istek 401 vermedi ($code)"
JWT=$(curl -sf -X POST "$API/api/auth/dev-token?userId=$USER&registered=true" | jq -r '.data.token') || fail "dev-token alınamadı"
AUTH="Authorization: Bearer $JWT"
echo "ok: JWT alındı, JWT'siz istek 401"

# 1. waiting room: satış 2 dk önce açılmış (çekiliş penceresi kapalı), captcha + join + poll → accessToken
SALE_AT=$(python3 -c 'import datetime;print((datetime.datetime.now(datetime.timezone.utc)-datetime.timedelta(minutes=2)).strftime("%Y-%m-%dT%H:%M:%SZ"))')
curl -sf -X POST "$QUEUE_INTERNAL/internal/admin/queue/$EVENT_ID/sale-start?at=$SALE_AT" -H "X-Internal-Token: $APP_INTERNAL_TOKEN" >/dev/null || fail "sale-start yazılamadı"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API/api/queue/events/$EVENT_ID/queue/join" -H "$AUTH")
[ "$code" = "403" ] || fail "captcha'sız join 403 vermedi ($code)"
QTOKEN=$(curl -sf -X POST "$API/api/queue/events/$EVENT_ID/queue/join" -H "$AUTH" -H "X-Captcha-Token: dev-pass" | jq -r '.data.queueToken') || fail "join başarısız"
ACCESS=""
for _ in $(seq 1 60); do
  r=$(curl -sf "$API/api/queue/events/$EVENT_ID/queue/status" -H "$AUTH" -H "X-Queue-Token: $QTOKEN") || fail "status başarısız"
  QTOKEN=$(echo "$r" | jq -r '.data.queueToken')
  [ "$(echo "$r" | jq -r '.data.status')" = "ADMITTED" ] && { ACCESS=$(echo "$r" | jq -r '.data.accessToken'); break; }
  sleep 1
done
[ -n "$ACCESS" ] || fail "accessToken alınamadı (admission controller çalışıyor mu?)"
echo "ok: kuyruktan geçildi"

# 2. hold (accessToken'sız istek reddedilmeli)
HOLDS="$API/api/booking/events/$EVENT_ID/holds"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$HOLDS" -H "$AUTH" \
  -H "Idempotency-Key: noauth-$USER" -H 'Content-Type: application/json' -d "{\"seatIds\":[$SEATS]}")
[ "$code" = "401" ] || fail "accessToken'sız hold 401 vermedi ($code)"
resp=$(curl -s -w '\n%{http_code}' -X POST "$HOLDS" -H "$AUTH" -H "X-Access-Token: $ACCESS" \
  -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[$SEATS],\"contactEmail\":\"$USER@example.com\"}")
[ "$(echo "$resp" | tail -1)" = "201" ] || fail "hold 201 vermedi: $resp"
ORDER=$(echo "$resp" | sed '$d' | jq -r '.data.orderId')
echo "ok: hold order=$ORDER"

# 3. ödeme (aynı key ile çift tıklama: tek ödeme), sonra PAID olana kadar bekle
# (webhook ~0.5 sn, kaybolursa reconciliation; GET /orders ödeme kontrolünü tetikler)
for i in 1 2; do
  code=$(curl -s -o /tmp/e2e-pay.json -w '%{http_code}' -X POST "$API/api/payments/orders/$ORDER/payments" \
    -H "$AUTH" -H "Idempotency-Key: pay-$USER")
  [ "$code" = "202" ] || fail "ödeme #$i 202 vermedi ($code): $(cat /tmp/e2e-pay.json)"
done
echo "ok: ödeme başlatıldı (iki istek, tek ödeme)"
status=""
for _ in $(seq 1 60); do
  status=$(curl -s "$API/api/booking/orders/$ORDER" -H "$AUTH" | jq -r '.data.status')
  [ "$status" = "PAID" ] && break
  sleep 1
done
[ "$status" = "PAID" ] || fail "order PAID olmadı, son durum: $status"
echo "ok: order PAID"

# 4. biletler ve koltuklar
tickets=$($PSQL -c "select count(*) from tickets where order_id = $ORDER")
sold=$($PSQL -c "select count(*) from event_seats where order_id = $ORDER and status = 'SOLD'")
[ "$tickets" = "2" ] && [ "$sold" = "2" ] || fail "bilet=$tickets SOLD=$sold, ikisi de 2 olmalıydı"
payments=$(docker exec -i ctp-postgres psql -U ticketing -d payment_db -tAc "select count(*) from payments where order_id = $ORDER and status = 'SUCCEEDED'")
[ "$payments" = "1" ] || fail "SUCCEEDED ödeme sayısı $payments, 1 olmalıydı"
echo "ok: 2 bilet, 2 SOLD koltuk, 1 ödeme"

# 5. ödeme sonrası asenkron akış (Kafka, birkaç sn): tek fatura, tek bilet e-postası, rapora yansıma
INV=""; MAILS=0; SALES=0
for _ in $(seq 1 40); do
  INV=$(curl -s "http://localhost:8106/invoices/by-order/$ORDER" | jq -r '.data.invoiceNo // empty')
  MAILS=$(curl -s "http://localhost:8105/internal/mock/emails?orderId=$ORDER" -H "X-Internal-Token: $APP_INTERNAL_TOKEN" | jq -r '.data | length')
  SALES=$(curl -s "http://localhost:8107/reports/sales?eventId=$EVENT_ID" | jq -r '.data.ordersCount')
  [ -n "$INV" ] && [ "$MAILS" = "1" ] && [ "${SALES:-0}" -ge 1 ] && break
  sleep 1
done
[ -n "$INV" ] || fail "fatura oluşmadı"
[ "$MAILS" = "1" ] || fail "bilet e-postası sayısı $MAILS, 1 olmalıydı"
[ "${SALES:-0}" -ge 1 ] || fail "satış raporuna yansımadı"
echo "ok: fatura no=$INV, 1 e-posta, rapor siparişi sayıyor"

# 6. değişmez kurallar
make -s invariants || fail "invariant ihlali"
echo "PASS"
