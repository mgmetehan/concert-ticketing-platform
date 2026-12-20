#!/bin/sh
set -e
BS="${KAFKA_BOOTSTRAP:-kafka:9092}"
T=/opt/kafka/bin/kafka-topics.sh
$T --bootstrap-server "$BS" --create --if-not-exists --topic order-events       --partitions 6 --replication-factor 1
$T --bootstrap-server "$BS" --create --if-not-exists --topic payment-events     --partitions 6 --replication-factor 1
$T --bootstrap-server "$BS" --create --if-not-exists --topic order-events.DLT   --partitions 1 --replication-factor 1
$T --bootstrap-server "$BS" --create --if-not-exists --topic payment-events.DLT --partitions 1 --replication-factor 1
$T --bootstrap-server "$BS" --list
