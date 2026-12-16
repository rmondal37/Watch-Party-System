#!/usr/bin/env bash
# Demo helper: hard-kills one WatchParty Service pod (kill -9, no clean shutdown) to show that its
# sessions are detected as dead via stale presence rows. Usage: scripts/kill-pod.sh a|b
set -euo pipefail
cd "$(dirname "$0")/.."
pid=$(cat ".run/watchparty-pod-$1.pid")
kill -9 "$pid" && rm -f ".run/watchparty-pod-$1.pid" && echo "killed pod $1 (pid $pid)"
