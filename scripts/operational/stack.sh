#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DIST="$(cd "${DIST_DIR:?Set DIST_DIR to R7 deployment directory}" && pwd)"
export R7_DIST_DIR="$DIST" R7_UID="$(id -u)" R7_GID="$(id -g)"
: "${AMI_OP_DIST:?}" "${AMI_RABBIT_USER:?}" "${AMI_RABBIT_PASSWORD:?}" "${AMI_HISTDB_PASSWORD:?}" "${AMI_OP_DB_PASSWORD:?}"
C=(docker compose -p ami-r7 -f "$DIST/compose.r7.yml" -f "$ROOT/src/arquitectura-distribuida/docker/compose.operational.yml")
case "${1:-}" in
 up) "${C[@]}" up -d --no-recreate operational-db operational-persistence gateway telemetry-worker critical-event-worker field-report-worker;;
 status) "${C[@]}" ps;;
 logs) "${C[@]}" logs --tail 100 gateway telemetry-worker critical-event-worker field-report-worker operational-persistence;;
 stop) "${C[@]}" stop gateway telemetry-worker critical-event-worker field-report-worker operational-persistence operational-db;;
 *) echo 'Usage: stack.sh up|status|logs|stop';exit 2;;
esac
