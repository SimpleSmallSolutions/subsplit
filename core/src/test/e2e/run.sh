#!/usr/bin/env bash
# End-to-end test of the core (Linux): local VLESS "providers" (127.0.0.2-4) that exit to
# mock geo services (GE/DE/RU), plus a mock of subscriptions and the network list on 127.0.0.9:8000.
# Usage: XRAY_BIN=/path/to/xray core/src/test/e2e/run.sh
set -euo pipefail
cd "$(dirname "$0")"
: "${XRAY_BIN:?set XRAY_BIN to the Linux Xray binary}"
python3 mock.py & M=$!
"$XRAY_BIN" run -c provider.json >/dev/null 2>&1 & P=$!
trap 'kill $M $P 2>/dev/null' EXIT
sleep 1.5
cd ../../../..
E2E_BASE=http://127.0.0.9:8000 XRAY_BIN="$XRAY_BIN" ./gradlew :core:test --rerun-tasks
