#!/usr/bin/env bash
# Builds and starts everything for the local demo:
#   API Gateway :8080, WatchParty Service pod A :8081 and pod B :8083, Streaming Platform :8082,
#   frontend :5173. Logs go to ./logs, process ids to ./.run. Stop with scripts/stop-all.sh.
# Env: HOST_GRACE=60s (how long viewers wait for a disconnected host), SKIP_BUILD=1, SINGLE_POD=1.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p logs .run

./scripts/start-infra.sh

if [[ "${SKIP_BUILD:-0}" != "1" ]]; then
  echo "Building backend (first run downloads dependencies, takes a few minutes)..."
  # clean: iCloud-synced folders (e.g. ~/Documents) can leave 'X 2.class' copies in target/
  ./mvnw -q clean -DskipTests install
fi

start() { # name, command...
  local name=$1; shift
  if [[ -f ".run/$name.pid" ]] && kill -0 "$(cat ".run/$name.pid")" 2>/dev/null; then
    echo "$name already running (pid $(cat ".run/$name.pid"))"; return
  fi
  nohup "$@" > "logs/$name.log" 2>&1 &
  echo $! > ".run/$name.pid"
  echo "started $name (pid $!, log logs/$name.log)"
}

wait_http() { # name, url
  echo -n "waiting for $1"
  for _ in $(seq 1 90); do
    if curl -sf "$2" > /dev/null; then echo " up"; return 0; fi
    echo -n "."; sleep 1
  done
  echo " FAILED, see logs/$1.log"; return 1
}

export HOST_GRACE="${HOST_GRACE:-60s}"
start streaming-platform java -jar streaming-platform/target/streaming-platform-1.0.0-SNAPSHOT.jar
start watchparty-pod-a env SERVER_PORT=8081 POD_ID=pod-a java -jar watchparty-service/target/watchparty-service-1.0.0-SNAPSHOT.jar
if [[ "${SINGLE_POD:-0}" != "1" ]]; then
  start watchparty-pod-b env SERVER_PORT=8083 POD_ID=pod-b java -jar watchparty-service/target/watchparty-service-1.0.0-SNAPSHOT.jar
fi
start api-gateway java -jar api-gateway/target/api-gateway-1.0.0-SNAPSHOT.jar

if [[ ! -d frontend/node_modules ]]; then
  (cd frontend && npm install --no-audit --no-fund)
fi
start frontend npm --prefix frontend run dev

wait_http streaming-platform http://localhost:8082/actuator/health
wait_http watchparty-pod-a http://localhost:8081/actuator/health
[[ "${SINGLE_POD:-0}" == "1" ]] || wait_http watchparty-pod-b http://localhost:8083/actuator/health
wait_http api-gateway http://localhost:8080/actuator/health
wait_http frontend http://localhost:5173

cat <<MSG

All up.
  App:       http://localhost:5173          (WebSocket -> pod A :8081)
  Pod B tab: http://localhost:5173/?pod=8083 (WebSocket -> pod B :8083)
  Kafka UI:  http://localhost:8090          (topic elapsed_timestamp)
Stop with:   ./scripts/stop-all.sh
MSG
