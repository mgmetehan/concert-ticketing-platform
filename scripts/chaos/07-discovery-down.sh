#!/usr/bin/env bash
# (g) discovery-server durur: çalışan servisler ve gateway istemci cache'iyle yönlendirmeye devam eder;
# sunucu dönünce kayıtlar geri gelir.
source "$(dirname "$0")/_lib.sh"
require_stack
trap 'docker start ctp-discovery-server >/dev/null 2>&1' EXIT

docker stop ctp-discovery-server >/dev/null
sleep 20 # birkaç fetch/heartbeat turu başarısız olsun, LB cache'i (5 sn) yenilenmeye çalışsın
E2E_NO_START=1 ./scripts/e2e-happy-path.sh >/tmp/chaos-discovery-e2e.log 2>&1 || { tail -5 /tmp/chaos-discovery-e2e.log; fail "discovery kapalıyken akış bozuldu"; }

docker start ctp-discovery-server >/dev/null
wait_for "discovery-server sağlıklı" 60 container_healthy ctp-discovery-server
apps_registered() {
  local n; n=$(curl -sf -H 'Accept: application/json' http://localhost:8761/eureka/apps | jq '[.applications.application[].name] | length')
  [ "${n:-0}" -ge 8 ]
}
wait_for "tüm servisler Eureka'ya geri kayıt oldu" 90 apps_registered
wait_for "gateway tüm hedefleri yeniden çözüyor" 90 routable
finish
