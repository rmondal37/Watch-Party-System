#!/usr/bin/env bash
# Stops the processes started by start-all.sh. Pass --infra to also stop the Docker containers.
set -uo pipefail
cd "$(dirname "$0")/.."
for f in .run/*.pid; do
  [[ -e "$f" ]] || continue
  pid=$(cat "$f")
  name=$(basename "$f" .pid)
  if kill -0 "$pid" 2>/dev/null; then
    pkill -TERM -P "$pid" 2>/dev/null
    kill "$pid" && echo "stopped $name"
  fi
  rm -f "$f"
done
if [[ "${1:-}" == "--infra" ]]; then
  docker compose down
fi
