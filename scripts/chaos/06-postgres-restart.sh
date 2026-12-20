#!/usr/bin/env bash
# (f) PostgreSQL yeniden başlar: servisler bağlantı havuzunu yenileyip toparlanır, uçtan uca akış yine çalışır.
source "$(dirname "$0")/_lib.sh"
require_stack

docker restart ctp-postgres >/dev/null
wait_for "postgres sağlıklı" 120 container_healthy ctp-postgres
for port in 8103 8104 8105 8106 8107; do
  wait_for "port $port readiness" 120 ready "$port"
done

# toparlanma: tam akış (edge üzerinden) bir kaç denemede geçmeli (Hikari kopan bağlantıları yeniler)
ok=0
for attempt in 1 2 3 4 5; do
  if E2E_NO_START=1 ./scripts/e2e-happy-path.sh >/tmp/chaos-pg-e2e.log 2>&1; then ok=1; break; fi
  sleep 10
done
[ $ok = 1 ] || { tail -5 /tmp/chaos-pg-e2e.log; fail "PostgreSQL restart sonrası akış toparlanmadı"; }
finish
