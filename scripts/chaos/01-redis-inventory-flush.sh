#!/usr/bin/env bash
# (a) Aktif hold'lar ve satılmış koltuk varken redis-inventory FLUSHALL, ardından rebuild: PostgreSQL gerçeği geri yüklenir.
source "$(dirname "$0")/_lib.sh"
require_stack
REDIS="docker exec ctp-redis-inventory redis-cli"

A=$(new_user); B=$(new_user)
SEATS_A=$(free_seats 2); ORDER_A=$(hold "$A" "k-$A" "$SEATS_A") || fail "hold A alınamadı"
SEATS_B=$(free_seats 1); ORDER_B=$(hold "$B" "k-$B" "$SEATS_B") || fail "hold B alınamadı"
SOLD=$($PSQL_BOOKING -c "select seat_id from event_seats where event_id = $EVENT_ID and status = 'SOLD' limit 1")

$REDIS FLUSHALL >/dev/null
[ "$($REDIS DBSIZE | tr -dc 0-9)" = 0 ] || fail "FLUSHALL sonrası Redis boş değil"

curl -sf -X POST "$BOOKING/internal/admin/rebuild-inventory" -H "$INTERNAL" >/dev/null || fail "rebuild çağrısı başarısız"

for seat in ${SEATS_A//,/ } $SEATS_B; do
  v=$($REDIS GET "seat:$EVENT_ID:$seat" | tr -d '\r')
  [ -n "$v" ] || fail "hold koltuğu $seat Redis'e geri yazılmadı"
  ttl=$($REDIS TTL "seat:$EVENT_ID:$seat" | tr -dc '0-9-')
  [ "$ttl" -gt 0 ] || fail "koltuk $seat TTL'i pozitif değil ($ttl)"
done
if [ -n "$SOLD" ]; then
  [ "$($REDIS GET "seat:$EVENT_ID:$SOLD" | tr -d '\r')" = SOLD ] || fail "SOLD koltuk $SOLD geri yazılmadı"
  [ "$($REDIS TTL "seat:$EVENT_ID:$SOLD" | tr -dc '0-9-')" = -1 ] || fail "SOLD koltuk TTL'siz olmalı"
fi

# Redis'in hızlı filtresi yeniden çalışıyor: başkası aynı koltuğu alamaz
C=$(new_user)
hold "$C" "k-$C" "${SEATS_A%%,*}" >/dev/null 2>&1 && fail "rebuild sonrası dolu koltuk ikinci kişiye verildi"
finish
