#!/usr/bin/env bash
# PostgreSQL, iki Redis ve Kafka hazır olana kadar bekler (120 sn zaman aşımı).
set -u
TIMEOUT="${WAIT_TIMEOUT:-120}"
USER_DB="${POSTGRES_USER:-ticketing}"

check() { # ad, komut...
  local name=$1; shift
  local deadline=$((SECONDS + TIMEOUT))
  until "$@" >/dev/null 2>&1; do
    if [ $SECONDS -ge $deadline ]; then echo "TIMEOUT: $name hazır değil ($TIMEOUT sn)"; exit 1; fi
    sleep 2
  done
  echo "ok: $name"
}

check postgres        docker exec ctp-postgres pg_isready -U "$USER_DB" -d postgres
check redis-queue     docker exec ctp-redis-queue redis-cli ping
check redis-inventory docker exec ctp-redis-inventory redis-cli ping
check kafka           docker exec ctp-kafka /opt/kafka/bin/kafka-broker-api-versions.sh --bootstrap-server localhost:9092
