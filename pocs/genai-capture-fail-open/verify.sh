#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
./run.sh >/dev/null
grep -q '"servingSuccessRate": 1.000' results/latest.json
grep -q '"analyticalRecordRate": 1.000' results/latest.json
echo "PASS: fail-open capture isolates serving and always emits an analytical record."
