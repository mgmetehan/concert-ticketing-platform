#!/usr/bin/env bash
# Chaos senaryoları için ortak yardımcılar (source edilir, doğrudan koşmaz).
# Önkoşul: `docker compose --profile apps up -d --wait` ve seed edilmiş etkinlik (make seed).
# Mock kontrol uçları ve internal uçlar servis portlarından çağrılır (gateway'den geçmezler).
cd "$(dirname "${BASH_SOURCE[0]}")/../.." || exit 1
[ -f .env ] && { set -a; . ./.env; set +a; }
NAME=$(basename "$0" .sh)
EVENT_ID=${EVENT_ID:-1}
BOOKING=http://localhost:8103
PAYMENT=http://localhost:8104
NOTIFICATION=http://localhost:8105
QUEUE=http://localhost:8101
INTERNAL="X-Internal-Token: ${APP_INTERNAL_TOKEN:-dev-internal-token}"
SIGNING_KEY=${APP_TOKEN_SIGNING_KEY:-dev-signing-key-change-me-32-bytes-min}
PSQL_BOOKING="docker exec -i ctp-postgres psql -U ticketing -d booking_db -tA"
PSQL_PAYMENT="docker exec -i ctp-postgres psql -U ticketing -d payment_db -tA"

fail() { echo "FAIL: $NAME: $*"; exit 1; }
finish() { make -s invariants >/dev/null 2>&1 || { make -s invariants; fail "invariant ihlali"; }; echo "PASS: $NAME"; }

# wait_for "açıklama" saniye komut...
wait_for() {
  local desc=$1 secs=$2; shift 2
  local end=$((SECONDS + secs))
  until "$@" >/dev/null 2>&1; do
    [ $SECONDS -ge $end ] && fail "zaman aşımı: $desc"
    sleep 1
  done
}

ready() { curl -sf "http://localhost:$1/actuator/health/readiness" | grep -q UP; }
container_healthy() { [ "$(docker inspect -f '{{.State.Health.Status}}' "$1" 2>/dev/null)" = healthy ]; }

require_stack() {
  for port in 8100 8101 8102 8103 8104 8105 8106 8107 8761 8888; do
    ready "$port" || fail "yığın ayakta değil (port $port). Önce: docker compose --profile apps up -d --wait"
  done
  if [ "$($PSQL_BOOKING -c "select count(*) from event_seats where event_id = $EVENT_ID")" -eq 0 ]; then
    make -s seed >/tmp/chaos-seed.log 2>&1 || { tail -5 /tmp/chaos-seed.log; fail "make seed başarısız"; }
  fi
  [ "$($PSQL_BOOKING -c "select count(*) from event_seats where event_id = $EVENT_ID")" -gt 0 ] || fail "etkinlik $EVENT_ID seed edilmemiş (make seed)"
}

# Gateway tüm hedefleri Eureka cache'inden çözebiliyor mu (503 = "No servers available").
routable() {
  local api=${API_URL:-http://localhost:8080} jwt path code
  jwt=$(curl -sf -X POST "$api/api/auth/dev-token?userId=routable" | jq -r '.data.token') || return 1
  for path in catalog/events/$EVENT_ID queue/events/$EVENT_ID/queue/status booking/orders/1 payments/orders/1/payments; do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$api/api/$path" -H "Authorization: Bearer $jwt")
    case "$code" in 000|502|503|504) return 1 ;; esac
  done
}

# free_seats N -> boşluk ayrımlı N boş koltuk
free_seats() { $PSQL_BOOKING -c "select seat_id from event_seats where event_id = $EVENT_ID and status = 'AVAILABLE' order by random() limit $1" | paste -sd, -; }

# access_token KULLANICI -> waiting room'dan alınmış gibi imzalı accessToken (HS256, kid k1)
access_token() {
  python3 - "$1" "$EVENT_ID" "$SIGNING_KEY" <<'PY'
import base64, hashlib, hmac, json, sys, time
user, event, key = sys.argv[1], int(sys.argv[2]), sys.argv[3]
b = lambda x: base64.urlsafe_b64encode(x).rstrip(b"=").decode()
now = int(time.time())
h = b(json.dumps({"alg": "HS256", "typ": "JWT", "kid": "k1"}).encode())
p = b(json.dumps({"sub": user, "eid": event, "typ": "access", "iat": now, "exp": now + 900}).encode())
print(f"{h}.{p}." + b(hmac.new(key.encode(), f"{h}.{p}".encode(), hashlib.sha256).digest()))
PY
}

# hold KULLANICI ANAHTAR "1,2" -> stdout: orderId (başarısızsa boş), dönüş kodu 0/1
hold() {
  local resp code
  resp=$(curl -s -w '\n%{http_code}' -X POST "$BOOKING/events/$EVENT_ID/holds" \
    -H "X-User-Id: $1" -H "X-Access-Token: $(access_token "$1")" -H "Idempotency-Key: $2" \
    -H 'Content-Type: application/json' -d "{\"seatIds\":[$3],\"contactEmail\":\"$1@example.com\"}")
  code=$(echo "$resp" | tail -1)
  [ "$code" = 201 ] || { echo "$code" >&2; return 1; }
  echo "$resp" | sed '$d' | jq -r '.data.orderId'
}

# pay KULLANICI SİPARİŞ -> HTTP kodu
pay() {
  curl -s -o /dev/null -w '%{http_code}' -X POST "$PAYMENT/orders/$2/payments" -H "X-User-Id: $1" \
    -H "Idempotency-Key: pay-$1-$2"
}

order_status() { $PSQL_BOOKING -c "select status from orders where id = $1"; }
tickets_of() { $PSQL_BOOKING -c "select count(*) from tickets where order_id = $1"; }
new_user() { echo "chaos-$$-$RANDOM-$(date +%s)"; }

mock_payment() { curl -sf -X POST "$PAYMENT/internal/mock/payment/config" -H "$INTERNAL" -H 'Content-Type: application/json' -d "$1" >/dev/null || fail "mock ödeme ayarı başarısız: $1"; }
mock_email() { curl -sf -X POST "$NOTIFICATION/internal/mock/email/config" -H "$INTERNAL" -H 'Content-Type: application/json' -d "$1" >/dev/null || fail "mock e-posta ayarı başarısız: $1"; }
emails_of() { curl -sf "$NOTIFICATION/internal/mock/emails?orderId=$1" -H "$INTERNAL" | jq -r '.data | length'; }

# Her senaryo kendi çıkışında mock ayarlarını sağlam hale getirir
restore_mocks() {
  mock_payment '{"timeoutRate":0,"dropWebhookRate":0,"failRate":0}' 2>/dev/null
  mock_email '{"failRate":0}' 2>/dev/null
}
