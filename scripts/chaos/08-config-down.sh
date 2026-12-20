#!/usr/bin/env bash
# (h) config-server durur: çalışan servisler etkilenmez; yeniden başlatılan servis fail-fast ile açılmaz,
# config-server dönünce başlar.
source "$(dirname "$0")/_lib.sh"
require_stack
wait_for "gateway tüm hedefleri çözüyor" 60 routable
trap 'docker start ctp-config-server >/dev/null 2>&1; docker start ctp-queue-service >/dev/null 2>&1' EXIT

docker stop ctp-config-server >/dev/null
E2E_NO_START=1 ./scripts/e2e-happy-path.sh >/tmp/chaos-config-e2e.log 2>&1 || { tail -5 /tmp/chaos-config-e2e.log; fail "config-server kapalıyken çalışan servisler etkilendi"; }

# queue-service yeniden başlar: config alamaz, retry'lardan (~30 sn) sonra çıkar (fail-fast)
docker restart ctp-queue-service >/dev/null
exited() { [ "$(docker inspect -f '{{.State.Running}}' ctp-queue-service)" = false ]; }
wait_for "queue-service fail-fast ile çıktı" 150 exited
code=$(docker inspect -f '{{.State.ExitCode}}' ctp-queue-service)
[ "$code" != 0 ] || fail "queue-service config'siz sıfır koduyla çıktı"

docker start ctp-config-server >/dev/null
wait_for "config-server sağlıklı" 60 container_healthy ctp-config-server
docker start ctp-queue-service >/dev/null
wait_for "queue-service config ile başladı" 120 container_healthy ctp-queue-service
wait_for "gateway queue-service'i yeniden çözüyor" 60 routable
E2E_NO_START=1 ./scripts/e2e-happy-path.sh >/tmp/chaos-config-e2e2.log 2>&1 || { tail -5 /tmp/chaos-config-e2e2.log; fail "config-server dönünce akış toparlanmadı"; }
finish
