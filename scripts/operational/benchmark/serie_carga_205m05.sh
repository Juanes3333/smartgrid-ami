#!/usr/bin/env bash
# =============================================================================
# Serie de pruebas de carga del tiempo real en 205m05 (QAW-01): levanta el
# monolito de benchmark (compose.mono.yml) y el distribuido (r7_stack + stack
# operativo), corre run_benchmark.sh para mono, dist1 y dist2 con cada ritmo de
# RATES (dg/s) durante BENCH_SECONDS s, resume con analyze_results.py y lo baja
# todo. Entre corridas del distribuido espera a que se vacíe TelemetryQueue
# (máx. DRAIN_S s); si no se vacía, purga lo que queda y lo anota, para que el
# atraso de una corrida no contamine la siguiente. Las gráficas se hacen en el PC.
# Credenciales al azar, solo en memoria de este proceso.
#
# Uso (en 205m05, desde cualquier carpeta):
#   RATES="100 250 500 1000" BENCH_SECONDS=30 bash scripts/operacional/benchmark/serie_carga_205m05.sh <salida>
# =============================================================================
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
# Carpeta del equipo en 205m05: se busca hacia arriba la que tiene dist/ y config/ (o se da con AMI_TEAM_DIR).
team_dir() { local d; d="$(cd "$(dirname "$0")" && pwd)"; while [ "$d" != / ]; do [ -d "$d/dist" ] && [ -d "$d/config" ] && { echo "$d"; return 0; }; d="$(dirname "$d")"; done; return 1; }
TEAM="${AMI_TEAM_DIR:-$(team_dir)}" || { echo "No se encontró la carpeta del equipo (con dist/ y config/); defina AMI_TEAM_DIR" >&2; exit 1; }
DIST_R7="$TEAM/dist/distribuida-r7"; DIST_OP="$TEAM/dist/operacional"; MONOJARS="$TEAM/dist/monojars"; R7_STACK="$TEAM/scripts/r7/r7_stack.sh"
OUT="${1:?carpeta de salida nueva}"; RATES="${RATES:-100 250 500 1000}"; DRAIN_S="${DRAIN_S:-180}"; export BENCH_SECONDS="${BENCH_SECONDS:-30}"
mkdir -p "$OUT"; OUT="$(cd "$OUT" && pwd)"
rnd() { head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f'; }
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD="$(rnd)" AMI_HISTDB_PASSWORD="$(rnd)" AMI_OP_DB_PASSWORD="$(rnd)" BENCH_DB_PASSWORD="$(rnd)"
export AMI_OP_COMPOSE="$DIST_R7/compose.operational.yml" AMI_OP_DIST="$DIST_OP" DIST_DIR="$DIST_R7" BENCH_MONO_JARS="$MONOJARS"
export R7_DIST_DIR="$DIST_R7" R7_UID="$(id -u)" R7_GID="$(id -g)"
OPC=(docker compose -p ami-r7 -f "$DIST_R7/compose.r7.yml" -f "$DIST_R7/compose.operational.yml")
MONO=(docker compose -f "$HERE/compose.mono.yml")
step() { echo; echo "================ $* ($(date +%T))"; }
cleanup() {
  step "Bajar todo"
  "${MONO[@]}" down -v 2>&1 | tail -2
  "${OPC[@]}" down -v 2>&1 | tail -2
  docker ps -a --format '{{.Names}}' | grep -E 'ami-r7|ami-bench' || echo "sin contenedores de la prueba"
}
trap cleanup EXIT

step "Carga del servidor"; uptime
step "1. Monolito de benchmark (PostgreSQL propio, puerto 38083)"
"${MONO[@]}" up -d 2>&1 | tail -3
for i in $(seq 1 90); do curl -fs http://127.0.0.1:38083/health >/dev/null && break; sleep 2; done
echo "monolito /health: $(curl -s http://127.0.0.1:38083/health)"

step "2. Distribuido: RabbitMQ + BD histórica + stack operativo"
bash "$R7_STACK" up || exit 1
"${OPC[@]}" up -d operational-db operational-persistence gateway telemetry-worker critical-event-worker field-report-worker 2>&1 | grep -v -E "Running|Waiting" | tail -4
for i in $(seq 1 90); do curl -fs http://127.0.0.1:38081/health >/dev/null && curl -fs http://127.0.0.1:38082/metrics >/dev/null && break; sleep 2; done
echo "gateway: $(curl -s http://127.0.0.1:38081/health); persistencia: $(curl -s http://127.0.0.1:38082/metrics)"
"${OPC[@]}" ps --format 'table {{.Name}}\t{{.Status}}'

queue_len() { docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages | awk '$1=="TelemetryQueue"{print $2}'; }
drain() {
  local t=0
  while [ "$(queue_len)" != 0 ] && [ "$t" -lt "$DRAIN_S" ]; do sleep 5; t=$((t + 5)); done
  local left; left=$(queue_len)
  if [ "$left" != 0 ]; then
    echo "TelemetryQueue con $left mensajes tras ${DRAIN_S} s: se purgan para no contaminar la siguiente corrida" | tee -a "$OUT/purgas.txt"
    docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q purge_queue TelemetryQueue
  else
    echo "TelemetryQueue vacía tras $t s"
  fi
}
for mode in mono dist1 dist2; do
  if [ "$mode" = dist2 ]; then step "Escalar a 2 telemetry-worker"; bash "$HERE/scale_workers.sh" 2 2>&1 | tail -3; sleep 5; fi
  for RATE in $RATES; do
    step "3. run_benchmark.sh $mode $RATE dg/s × ${BENCH_SECONDS} s (carga 1 min: $(cut -d' ' -f1 /proc/loadavg))"
    bash "$HERE/run_benchmark.sh" "$mode" "$RATE" "$OUT/$mode-$RATE" 2>&1 | tail -3
    [ "$mode" = mono ] || drain
  done
done

step "4. Resumen (analyze_results.py --root)"
python3 "$HERE/analyze_results.py" --root "$OUT" && column -s, -t < "$OUT/resumen.csv" | cut -c1-400
step "Carga del servidor"; uptime
