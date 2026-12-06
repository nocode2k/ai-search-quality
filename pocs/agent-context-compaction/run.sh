#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
java src/AgentContextCompactionExperiment.java data/scenarios.tsv results/latest.json
