#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DIST=$(cd "${DIST_DIR:?}" && pwd); export R7_DIST_DIR="$DIST" R7_UID=$(id -u) R7_GID=$(id -g)
case "${1:-}" in 1) export AMI_TELEMETRY_CPUS=1 AMI_TELEMETRY_MEM=512m;; 2) export AMI_TELEMETRY_CPUS=0.5 AMI_TELEMETRY_MEM=256m;; *) exit 2;;esac
# Only when queues are drained and no other tests are running.
C=(docker compose -p ami-r7 -f "$DIST/compose.r7.yml" -f "${AMI_OP_COMPOSE:-$ROOT/src/arquitectura-distribuida/docker/compose.operational.yml}")
"${C[@]}" up -d --no-deps --force-recreate --scale telemetry-worker="$1" telemetry-worker
"${C[@]}" ps telemetry-worker
