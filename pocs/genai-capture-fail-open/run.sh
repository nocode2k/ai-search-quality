#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
java src/GenAiCaptureExperiment.java data/workload.tsv results/latest.json
