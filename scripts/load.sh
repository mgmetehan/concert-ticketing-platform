#!/usr/bin/env bash
# Yük testi: LOAD_SEATS (varsayılan 2000) koltuklu yeni etkinlik, LOAD_VUS (varsayılan 1500) sanal kullanıcı, ardından invariant'lar.
# Ön koşul: `docker compose --profile apps up -d --wait`. Çıkış kodu k6 eşiklerini yansıtır.
# Önce küçük bir ısınma turu koşulur (eşikleri ölçüme girmez): soğuk JVM'ler (JIT, sınıf yükleme) ilk dalgada gateway'in
# Redis komutlarını zaman aşımına uğratıp rate limit'i fail-closed 503 yapıyordu. Satış öncesi ısınma canlıda da yapılır.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f .env ] && { set -a; . ./.env; set +a; }

PSQL="docker exec -i ctp-postgres psql -U ticketing -d booking_db"

# run_k6 SEATS VUS -> k6 çıkış kodu; $EID değişkenini ayarlar
run_k6() {
  local row first count
  row=$($PSQL -tA -v "seats=$1" <loadtest/seed-event.sql | head -1)
  IFS='|' read -r EID first count <<<"$row"
  [ -n "$EID" ] && [ -n "$first" ] || { echo "FAIL: yük etkinliği oluşturulamadı ($row)"; exit 1; }
  echo "yük etkinliği: id=$EID ilk koltuk=$first koltuk=$count vus=$2"
  LOAD_EVENT_ID=$EID LOAD_SEAT_FIRST=$first LOAD_SEAT_COUNT=$count LOAD_VUS=$2 \
    docker compose --profile loadtest run --rm k6
}

if [ "${LOAD_WARMUP:-1}" = 1 ]; then
  echo "== ısınma turu (sonucu değerlendirilmez)"
  run_k6 300 300 >/dev/null 2>&1 || true
fi

echo "== ölçüm"
rc=0
run_k6 "${LOAD_SEATS:-2000}" "${LOAD_VUS:-1500}" || rc=$?

$PSQL -c "select status, count(*) from event_seats where event_id = $EID group by status order by status"
make -s invariants || exit 1
exit $rc
