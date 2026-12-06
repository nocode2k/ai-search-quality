#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./run.sh >/dev/null
grep -q '"criticalFactRetentionRate": 1.000' results/latest.json
grep -q '"historyRecoverabilityRate": 1.000' results/latest.json
echo "PASS: compacted view preserves all synthetic critical facts and the full event log."
