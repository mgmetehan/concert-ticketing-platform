#!/usr/bin/env bash
# (b) Ödeme sağlayıcı timeout verir ve webhook kaybolur: ödeme PENDING kalır (başarısızlık değil), koltuk bırakılmaz;
# sağlayıcı düzelince reconciliation order'ı PAID yapar.
source "$(dirname "$0")/_lib.sh"
require_stack
trap restore_mocks EXIT

U=$(new_user)
ORDER=$(hold "$U" "k-$U" "$(free_seats 1)") || fail "hold alınamadı"
mock_payment '{"timeoutRate":1,"dropWebhookRate":1}'
[ "$(pay "$U" "$ORDER")" = 202 ] || fail "ödeme başlatılamadı"

sleep 3
[ "$($PSQL_PAYMENT -c "select status from payments where order_id = $ORDER")" = PENDING ] || fail "timeout sonrası ödeme PENDING olmalı"
[ "$(order_status "$ORDER")" = PAYMENT_PENDING ] || fail "order PAYMENT_PENDING olmalı"
[ "$(tickets_of "$ORDER")" = 0 ] || fail "ödeme sonuçlanmadan bilet çıkmamalı"

mock_payment '{"timeoutRate":0,"dropWebhookRate":0}'
# GET /orders ödeme kontrolünü tetikler (5 sn'de bir), zamanlanmış reconciler de aynı işi yapar
for _ in $(seq 1 120); do
  [ "$(curl -s "$BOOKING/orders/$ORDER" -H "X-User-Id: $U" | jq -r '.data.status')" = PAID ] && break
  sleep 1
done
[ "$(order_status "$ORDER")" = PAID ] || fail "reconciliation order'ı PAID yapmadı (son durum: $(order_status "$ORDER"))"
[ "$(tickets_of "$ORDER")" = 1 ] || fail "PAID order için 1 bilet olmalı"
finish
