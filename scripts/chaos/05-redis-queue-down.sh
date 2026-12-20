#!/usr/bin/env bash
# (e) redis-queue durur: waiting room status 503 verir (fail-closed), gateway de 503 döner; Redis dönünce devam eder.
source "$(dirname "$0")/_lib.sh"
require_stack
trap 'docker start ctp-redis-queue >/dev/null 2>&1' EXIT

API=${API_URL:-http://localhost:8080}
U=$(new_user)
SALE_AT=$(python3 -c 'import datetime;print((datetime.datetime.now(datetime.timezone.utc)-datetime.timedelta(minutes=2)).strftime("%Y-%m-%dT%H:%M:%SZ"))')
curl -sf -X POST "$QUEUE/internal/admin/queue/$EVENT_ID/sale-start?at=$SALE_AT" -H "$INTERNAL" >/dev/null || fail "sale-start yazılamadı"
JWT=$(curl -sf -X POST "$API/api/auth/dev-token?userId=$U" | jq -r '.data.token') || fail "dev-token alınamadı"
QTOKEN=$(curl -sf -X POST "$QUEUE/events/$EVENT_ID/queue/join" -H "X-User-Id: $U" | jq -r '.data.queueToken') || fail "join başarısız"
status_code() { curl -s -o /dev/null -w '%{http_code}' "$QUEUE/events/$EVENT_ID/queue/status" -H "X-User-Id: $U" -H "X-Queue-Token: $QTOKEN"; }
status_ok() { [ "$(status_code)" = 200 ]; }
gw_ok() { [ "$(curl -s -o /dev/null -w '%{http_code}' "$API/api/queue/events/$EVENT_ID/queue/status" -H "Authorization: Bearer $JWT" -H "X-Queue-Token: $QTOKEN")" = 200 ]; }
status_ok || fail "Redis açıkken status 200 olmalı"
served_before=$(docker exec ctp-redis-queue redis-cli GET "served:$EVENT_ID" | tr -d '\r')

docker stop ctp-redis-queue >/dev/null
sleep 3 # served önbelleği (1 sn) bayatlasın, bağlantı kopsun
[ "$(status_code)" = 503 ] || fail "redis-queue kapalıyken status 503 olmalı (geldi: $(status_code))"
gw=$(curl -s -o /dev/null -w '%{http_code}' "$API/api/queue/events/$EVENT_ID/queue/status" -H "Authorization: Bearer $JWT" -H "X-Queue-Token: $QTOKEN")
[ "$gw" = 503 ] || fail "gateway fail-closed 503 vermeli (geldi: $gw)"

docker start ctp-redis-queue >/dev/null
wait_for "redis-queue sağlıklı" 60 container_healthy ctp-redis-queue
wait_for "status yeniden 200" 60 status_ok
wait_for "gateway yeniden çalışıyor" 60 gw_ok
served_after=$(docker exec ctp-redis-queue redis-cli GET "served:$EVENT_ID" | tr -d '\r')
[ "${served_after:-0}" -ge "${served_before:-0}" ] || fail "served geriye gitti ($served_before -> $served_after)"
finish
