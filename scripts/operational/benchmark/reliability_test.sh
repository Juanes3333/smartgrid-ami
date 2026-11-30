#!/usr/bin/env bash
# QAW-02 gateway outage. Explicit authorization required; never run alongside other tests.
set -euo pipefail
[[ ${BENCH_ALLOW_OUTAGE:-} == yes ]] || { echo 'Set BENCH_ALLOW_OUTAGE=yes after coordinating a test window';exit 1; }
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
OUT=${1:?new output directory}; [[ ! -e "$OUT" ]];mkdir -p "$OUT";OUT=$(cd "$OUT" && pwd)
DIST=$(cd "${DIST_DIR:?}" && pwd);export R7_DIST_DIR="$DIST" R7_UID=$(id -u) R7_GID=$(id -g)
JAR="${AMI_OP_DIST:?}/sm-sim.jar"; GW=http://127.0.0.1:38081; DB=${OP_DB_CONTAINER:-ami-r7-operational-db-1}
C=(docker compose -p ami-r7 -f "$DIST/compose.r7.yml" -f "${AMI_OP_COMPOSE:-$ROOT/src/arquitectura-distribuida/docker/compose.operational.yml}")
mkdir "$OUT/classes";javac -cp "$JAR" -d "$OUT/classes" "$HERE/ReliabilityProbe.java"
CP="$OUT/classes:$JAR"; prefix="rel-$(python3 -c 'import uuid;print(uuid.uuid4().hex)')-";J="$OUT/pending.journal"
probe(){ java -cp "$CP" co.edu.icesi.smartgrid.simulator.ReliabilityProbe "$1" "$GW/telemetry" "$J" "$prefix"; }
count(){ docker exec "$DB" psql -X -U smartgrid -d smartgrid -Atc "SELECT count(*) FROM alerts WHERE id LIKE '$prefix%'"; }
curl -fsS "$GW/health" >/dev/null
trap '"${C[@]}" start gateway >/dev/null 2>&1 || true' EXIT
"${C[@]}" stop gateway > "$OUT/stop.log" 2>&1; start=$(date +%s)
probe prepare > "$OUT/prepare.log" 2>&1
probe flush > "$OUT/outage_send.log" 2>&1 & sender=$!
# Ensure a full ten-second interval from confirmed stop; note actual duration including startup.
while (( $(date +%s)-start < 10 ));do sleep .2;done
"${C[@]}" start gateway > "$OUT/start.log" 2>&1
for i in $(seq 1 60);do if curl -fsS --max-time 1 "$GW/health" >/dev/null;then break;fi;sleep 1;done
curl -fsS --max-time 2 "$GW/health" >/dev/null; recovery=$(date +%s)
wait "$sender" || true
# Replay through the real TelemetrySender; no new IDs.
probe flush > "$OUT/replay.log" 2>&1 & replay=$!
while (( $(date +%s)-recovery < 30 ));do sleep .2;done
at=$(date +%s);n=$(count);wait "$replay" || true
# Primary keys enforce one row per message ID; compare telemetry and alert effects.
docker exec "$DB" psql -X -U smartgrid -d smartgrid -Atc "SELECT (SELECT count(*) FROM telemetry WHERE id LIKE '$prefix%'),(SELECT count(*) FROM processed_messages WHERE id LIKE '$prefix%'),(SELECT count(*) FROM alerts WHERE id LIKE '$prefix%')" > "$OUT/final_counts.txt"
printf 'prefix=%s\nexpected=100\noutage_until_health_s=%s\nrecovery_observation_s=%s\nalerts_at_deadline=%s\nmissing_at_deadline=%s\n' "$prefix" "$((recovery-start))" "$((at-recovery))" "$n" "$((100-n))" | tee "$OUT/result.txt"
trap - EXIT
