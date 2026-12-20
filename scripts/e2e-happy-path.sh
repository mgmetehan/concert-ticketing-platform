#!/usr/bin/env bash
# Uçtan uca mutlu yol: hold → ödeme başlat → (mock webhook ya da reconciliation) → order PAID, biletler, invariantlar.
# Önkoşul: docker altyapısı ayakta (make up) ve etkinlik seed edilmiş (make seed).
# booking-service ve payment-service çalışmıyorsa script başlatır ve işi bitince durdurur.
# Ortam: BOOKING_URL, PAYMENT_URL (varsayılan localhost:8103 / :8104), EVENT_ID (varsayılan 1).
cd "$(dirname "$0")/.." || exit 1
[ -f .env ] && { set -a; . ./.env; set +a; }
BOOKING=${BOOKING_URL:-http://localhost:8103}
PAYMENT=${PAYMENT_URL:-http://localhost:8104}
EVENT_ID=${EVENT_ID:-1}
STARTED=""
PSQL="docker exec -i ctp-postgres psql -U ticketing -d booking_db -tA"

fail() { echo "FAIL: $*"; exit 1; }
cleanup() { [ -n "$STARTED" ] && ./scripts/local-run.sh stop $STARTED >/dev/null 2>&1; }
trap cleanup EXIT

healthy() { curl -sf "http://localhost:$1/actuator/health" | grep -q '"status":"UP"'; }

# platform + uygulamalar (yalnızca eksik olanlar)
need=""
healthy 8888 || need="config-server $need"
healthy 8761 || need="$need discovery-server"
healthy 8103 || need="$need booking-service"
healthy 8104 || need="$need payment-service"
if [ -n "$need" ]; then
  ./scripts/local-run.sh start $need >/dev/null || fail "servisler başlamadı: $need"
  STARTED="$need"
  for port in 8103 8104; do
    for _ in $(seq 1 90); do healthy $port && break; sleep 2; done
    healthy $port || fail "port $port ayağa kalkmadı"
  done
  sleep 12 # Eureka kayıt/önbellek yayılımı (fetch 5 sn + loadbalancer cache 5 sn)
fi

n=$($PSQL -c "select count(*) from event_seats where event_id = $EVENT_ID") || fail "booking_db'ye erişilemedi (make up?)"
[ "${n:-0}" -gt 0 ] || fail "etkinlik $EVENT_ID seed edilmemiş (make seed)"

USER="e2e-$(date +%s)-$RANDOM"
KEY="hold-$USER"
SEATS=$($PSQL -c "select seat_id from event_seats where event_id = $EVENT_ID and status = 'AVAILABLE' order by random() limit 2" | paste -sd, -)
[ -n "$SEATS" ] || fail "boş koltuk yok"
echo "kullanıcı=$USER koltuklar=$SEATS"

# 1. hold
resp=$(curl -s -w '\n%{http_code}' -X POST "$BOOKING/events/$EVENT_ID/holds" \
  -H "X-User-Id: $USER" -H "Idempotency-Key: $KEY" -H 'Content-Type: application/json' \
  -d "{\"seatIds\":[$SEATS],\"contactEmail\":\"$USER@example.com\"}")
[ "$(echo "$resp" | tail -1)" = "201" ] || fail "hold 201 vermedi: $resp"
ORDER=$(echo "$resp" | sed '$d' | jq -r '.data.orderId')
echo "ok: hold order=$ORDER"

# 2. ödeme (aynı key ile çift tıklama: tek ödeme)
for i in 1 2; do
  code=$(curl -s -o /tmp/e2e-pay.json -w '%{http_code}' -X POST "$PAYMENT/orders/$ORDER/payments" \
    -H "X-User-Id: $USER" -H "Idempotency-Key: pay-$USER")
  [ "$code" = "202" ] || fail "ödeme #$i 202 vermedi ($code): $(cat /tmp/e2e-pay.json)"
done
echo "ok: ödeme başlatıldı (iki istek, tek ödeme)"

# 3. PAID olana kadar bekle (webhook ~0.5 sn, kaybolursa reconciliation; GET /orders ödeme kontrolünü tetikler)
status=""
for _ in $(seq 1 60); do
  status=$(curl -s "$BOOKING/orders/$ORDER" -H "X-User-Id: $USER" | jq -r '.data.status')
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

# 5. değişmez kurallar
make -s invariants || fail "invariant ihlali"
echo "PASS"
