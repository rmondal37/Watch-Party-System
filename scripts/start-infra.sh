#!/usr/bin/env bash
# Starts Postgres (:5433), Kafka (:9092) and Kafka UI (:8090) and waits until they are healthy.
set -euo pipefail
cd "$(dirname "$0")/.."
docker compose up -d
echo -n "Waiting for Postgres and Kafka"
for _ in $(seq 1 60); do
  if docker compose ps --format '{{.Name}} {{.Status}}' | grep -q 'wp-postgres.*healthy' \
     && docker compose ps --format '{{.Name}} {{.Status}}' | grep -q 'wp-kafka .*healthy'; then
    echo " ready."; exit 0
  fi
  echo -n "."; sleep 2
done
echo " timed out"; docker compose ps; exit 1
