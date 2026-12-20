#!/usr/bin/env bash
# config-server, discovery-server, catalog-service, booking-service başlatılır ve platform davranışı doğrulanır.
cd "$(dirname "$0")/.." || exit 1
RUN=./scripts/local-run.sh
MODS="config-server discovery-server catalog-service booking-service"
fail() { echo "FAIL: $*"; $RUN stop $MODS; exit 1; }
trap '$RUN stop $MODS >/dev/null 2>&1' EXIT

$RUN start $MODS || fail "başlatılamadı"

echo "-- Eureka kaydı (60 sn)"
deadline=$((SECONDS + 60))
until python3 - <<'PY'
import json,urllib.request
r=urllib.request.Request("http://localhost:8761/eureka/apps",headers={"Accept":"application/json"})
apps={a["name"]:[i["status"] for i in a["instance"]] for a in json.load(urllib.request.urlopen(r))["applications"]["application"]}
raise SystemExit(0 if all("UP" in apps.get(n,[]) for n in ("CATALOG-SERVICE","BOOKING-SERVICE")) else 1)
PY
do [ $SECONDS -ge $deadline ] && fail "servisler 60 sn içinde UP olmadı"; sleep 3; done
echo "ok: iki servis UP"

echo "-- Config Server içeriği"
curl -sf localhost:8888/booking-service/local | grep -q 8103 || fail "booking-service/local içinde 8103 yok"
echo "ok: 8103"

echo "-- Config Server yokken fail-fast"
$RUN stop config-server >/dev/null
start=$SECONDS
./gradlew :booking-service:bootRun --args='--spring.profiles.active=local --server.port=0' > .run/failfast.log 2>&1 &
gpid=$!
while kill -0 $gpid 2>/dev/null; do
  [ $((SECONDS - start)) -ge 60 ] && { pkill -P $gpid; kill $gpid; fail "60 sn içinde çıkmadı"; }
  sleep 1
done
wait $gpid; rc=$?
elapsed=$((SECONDS - start))
[ $rc -ne 0 ] || fail "fail-fast ile çıkmadı (rc=$rc)"
grep -qiE "ConfigClientFailFast|Could not locate PropertySource|config server" .run/failfast.log || fail "fail-fast hatası log'da yok"
echo "ok: fail-fast ($elapsed sn, gradle başlangıcı dahil)"
echo "PASS"
