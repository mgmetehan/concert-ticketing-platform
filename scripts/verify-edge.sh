#!/usr/bin/env bash
# edge (8080) cache davranışı: aynı seatmap isteği önce MISS sonra HIT; queue/booking/payments cache'lenmez.
# Önkoşul: altyapı + seed edilmiş etkinlik 1. catalog-service çalışmıyorsa script başlatır ve işi bitince durdurur.
# Cache davranışını gateway'den bağımsız ölçmek için edge'i geçici olarak host'taki catalog-service'e çevirir
# (EDGE_UPSTREAM=host.docker.internal:8102, önek /api/catalog kesilir), bitince varsayılan upstream'e (api-gateway) döndürür.
cd "$(dirname "$0")/.." || exit 1
EDGE=${EDGE_URL:-http://localhost:8080}
STARTED=""
fail() { echo "FAIL: $*"; exit 1; }
edge_up() { docker compose up -d --force-recreate --wait edge >/dev/null 2>&1; }
cleanup() {
  [ -n "$STARTED" ] && ./scripts/local-run.sh stop $STARTED >/dev/null 2>&1
  env -u EDGE_UPSTREAM -u EDGE_STRIP_PREFIX docker compose up -d --force-recreate --wait edge >/dev/null 2>&1
}
trap cleanup EXIT

if ! curl -sf localhost:8102/actuator/health | grep -q '"status":"UP"'; then
  STARTED="catalog-service"
  curl -sf localhost:8888/actuator/health >/dev/null || STARTED="config-server $STARTED"
  curl -sf localhost:8761/actuator/health >/dev/null || STARTED="discovery-server $STARTED"
  # config-server, discovery-server sırası local-run.sh'a verilen sıradır
  ./scripts/local-run.sh start $(echo $STARTED | tr ' ' '\n' | sort -r | tr '\n' ' ') >/dev/null || fail "servisler başlamadı"
  for i in $(seq 1 60); do curl -sf localhost:8102/actuator/health | grep -q UP && break; sleep 2; done
fi

EDGE_UPSTREAM=host.docker.internal:8102 EDGE_STRIP_PREFIX=/api/catalog edge_up || fail "edge yeniden başlatılamadı"

status() { curl -s -D - -o /dev/null "$@" | tr -d '\r' | awk -F': ' 'tolower($1)=="x-cache-status"{print $2}'; }

URL="$EDGE/api/catalog/events/1/seatmap?v=1&cb=$(date +%s%N)"   # cb: her çalıştırmada taze cache anahtarı
first=$(status "$URL"); second=$(status "$URL")
[ "$first" = "MISS" ] || fail "ilk istek MISS olmalıydı, geldi: '$first'"
[ "$second" = "HIT" ] || fail "ikinci istek HIT olmalıydı, geldi: '$second'"
echo "ok: seatmap MISS -> HIT"

# availability: 2 sn micro-cache (cb: taze anahtar). İlk istek MISS, 2 sn içinde HIT, 3 sn sonra MISS/EXPIRED.
AV="$EDGE/api/catalog/events/1/availability?cb=$(date +%s%N)"
a1=$(status "$AV"); a2=$(status "$AV")
[ "$a1" = "MISS" ] || fail "availability ilk istek MISS olmalıydı, geldi: '$a1'"
[ "$a2" = "HIT" ] || fail "availability 2 sn içinde HIT olmalıydı, geldi: '$a2'"
sleep 3
a3=$(status "$AV")
case "$a3" in MISS|EXPIRED) ;; *) fail "availability 3 sn sonra MISS/EXPIRED olmalıydı, geldi: '$a3'";; esac
echo "ok: availability MISS -> HIT -> $a3 (3 sn sonra)"

for path in /api/queue/x /api/booking/x /api/payments/x; do
  s=$(status "$EDGE$path"); [ "$s" != "HIT" ] || fail "$path cache'lendi"
done
echo "ok: queue/booking/payments cache'lenmiyor"
echo "PASS"
