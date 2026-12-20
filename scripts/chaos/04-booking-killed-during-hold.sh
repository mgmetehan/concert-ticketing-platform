#!/usr/bin/env bash
# (d) booking-service eşzamanlı hold'lar sırasında öldürülür: Redis'te kalan yetim anahtarlar geçici TTL (30 sn) ile
# temizlenir, PostgreSQL'de HELD olan koltuklar yeniden başlangıçta Redis'e yazılır; iki taraf tutarlı kalır.
source "$(dirname "$0")/_lib.sh"
require_stack
REDIS="docker exec ctp-redis-inventory redis-cli"
N=30
SEATS=$(free_seats $N)
export -f hold access_token
export EVENT_ID BOOKING SIGNING_KEY

# N kullanıcı, her biri ayrı koltuk, aynı anda hold ister
i=0
for seat in ${SEATS//,/ }; do
  i=$((i + 1))
  u="kill-$$-$i"
  ( hold "$u" "k-$u" "$seat" >/dev/null 2>&1 ) &
done
sleep 0.6
docker kill ctp-booking-service >/dev/null
wait
docker start ctp-booking-service >/dev/null
wait_for "booking-service sağlıklı" 120 container_healthy ctp-booking-service

# geçici TTL (30 sn) + rebuild payı
sleep 35
bad=0
for seat in ${SEATS//,/ }; do
  status=$($PSQL_BOOKING -c "select status from event_seats where event_id = $EVENT_ID and seat_id = $seat")
  key=$($REDIS GET "seat:$EVENT_ID:$seat" | tr -d '\r')
  if [ "$status" = AVAILABLE ] && [ -n "$key" ]; then echo "yetim anahtar: koltuk $seat PG=AVAILABLE ama Redis=$key"; bad=1; fi
  if [ "$status" = HELD ] && [ -z "$key" ]; then echo "eksik anahtar: koltuk $seat PG=HELD ama Redis boş"; bad=1; fi
done
[ $bad = 0 ] || fail "Redis ve PostgreSQL tutarsız"
held=$($PSQL_BOOKING -c "select count(*) from event_seats where event_id = $EVENT_ID and seat_id in ($SEATS) and status = 'HELD'")
echo "bilgi: $held/$N hold PostgreSQL'e yazılmıştı, kalanı temizlendi"

# servis toparlandı mı: yeni hold alabiliyor
U=$(new_user)
hold "$U" "k-$U" "$(free_seats 1)" >/dev/null || fail "restart sonrası hold alınamıyor"
finish
