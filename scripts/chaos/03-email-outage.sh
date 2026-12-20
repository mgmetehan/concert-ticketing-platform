#!/usr/bin/env bash
# (c) E-posta sağlayıcı çöker: bilet yine de DB'de durur (e-posta asenkron), sağlayıcı düzelince e-posta yeniden denemeyle gider.
source "$(dirname "$0")/_lib.sh"
require_stack
trap restore_mocks EXIT

U=$(new_user)
ORDER=$(hold "$U" "k-$U" "$(free_seats 1)") || fail "hold alınamadı"
mock_email '{"failRate":1}'
[ "$(pay "$U" "$ORDER")" = 202 ] || fail "ödeme başlatılamadı"
for _ in $(seq 1 60); do [ "$(order_status "$ORDER")" = PAID ] && break; sleep 1; done
[ "$(order_status "$ORDER")" = PAID ] || fail "order PAID olmadı"

[ "$(tickets_of "$ORDER")" = 1 ] || fail "e-posta kesintisinde de bilet DB'de olmalı"
[ "$(emails_of "$ORDER")" = 0 ] || fail "kesintide e-posta gitmemeli"

# yeniden deneme penceresi (1+2+4+8 sn) dolmadan sağlayıcıyı düzelt
mock_email '{"failRate":0}'
for _ in $(seq 1 40); do [ "$(emails_of "$ORDER")" = 1 ] && break; sleep 1; done
[ "$(emails_of "$ORDER")" = 1 ] || fail "sağlayıcı düzelince tek e-posta gitmedi ($(emails_of "$ORDER"))"
finish
