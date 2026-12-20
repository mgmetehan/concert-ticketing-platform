#!/usr/bin/env bash
# Kullanım: scripts/local-run.sh start|stop|status <modül...>
# Modülleri host'ta ./gradlew :<modül>:bootRun ile başlatır. pid ve log: .run/<modül>.{pid,log}
# Sıra: config-server (health bekler), discovery-server (health bekler), diğerleri.
set -u
cd "$(dirname "$0")/.." || exit 1
RUN_DIR=.run
mkdir -p "$RUN_DIR"
[ -f .env ] && { set -a; . ./.env; set +a; }

port_of() {
  case $1 in
    config-server) echo 8888;; discovery-server) echo 8761;; api-gateway) echo 8100;;
    queue-service) echo 8101;; catalog-service) echo 8102;; booking-service) echo 8103;;
    payment-service) echo 8104;; notification-service) echo 8105;; invoice-service) echo 8106;;
    reporting-service) echo 8107;; *) echo "bilinmeyen modül: $1" >&2; exit 1;;
  esac
}

kill_tree() { # gradle bootRun çocuk java süreci başlatır; ağacın tamamını kapat
  local pid=$1 child
  for child in $(pgrep -P "$pid" 2>/dev/null); do kill_tree "$child"; done
  kill "$pid" 2>/dev/null
}

is_running() { [ -f "$RUN_DIR/$1.pid" ] && kill -0 "$(cat "$RUN_DIR/$1.pid")" 2>/dev/null; }

wait_health() { # modül, zaman aşımı
  local port; port=$(port_of "$1")
  local deadline=$((SECONDS + ${2:-120}))
  until curl -sf "http://localhost:$port/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; do
    is_running "$1" || { echo "HATA: $1 süreci çıktı, bkz $RUN_DIR/$1.log"; return 1; }
    [ $SECONDS -ge $deadline ] && { echo "HATA: $1 health zaman aşımı"; return 1; }
    sleep 2
  done
}

start_one() {
  if is_running "$1"; then echo "$1 zaten çalışıyor"; return 0; fi
  local profile=local
  nohup ./gradlew ":$1:bootRun" --args="--spring.profiles.active=$profile" > "$RUN_DIR/$1.log" 2>&1 &
  echo $! > "$RUN_DIR/$1.pid"
  echo "başlatıldı: $1 (pid $(cat "$RUN_DIR/$1.pid"))"
}

stop_one() {
  if is_running "$1"; then kill_tree "$(cat "$RUN_DIR/$1.pid")"; echo "durduruldu: $1"; fi
  rm -f "$RUN_DIR/$1.pid"
}

cmd=${1:-}; shift || true
[ $# -gt 0 ] || { echo "kullanım: $0 start|stop|status <modül...>"; exit 1; }
case $cmd in
  start)
    for m in "$@"; do
      start_one "$m"
      case $m in config-server|discovery-server) wait_health "$m" 180 || exit 1;; esac
    done;;
  stop)
    for m in "$@"; do stop_one "$m"; done;;
  status)
    for m in "$@"; do
      if is_running "$m"; then
        h=$(curl -sf "http://localhost:$(port_of "$m")/actuator/health" 2>/dev/null | grep -o '"status":"[A-Z_]*"' | head -1)
        echo "$m: çalışıyor ${h:-(health yok)}"
      else echo "$m: durdu"; fi
    done;;
  *) echo "kullanım: $0 start|stop|status <modül...>"; exit 1;;
esac
