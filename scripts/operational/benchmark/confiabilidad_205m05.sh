#!/usr/bin/env bash
# =============================================================================
# QAW-02 en 205m05: levanta el distribuido (r7_stack + stack operativo), corre
# reliability_test.sh de Persona 3 (100 alarmas LAST_GASP en el journal del
# simulador, gateway apagado 10 s, reenvío al volver) y lo baja todo.
# Credenciales al azar, solo en memoria.
# Uso (en 205m05): bash scripts/operacional/benchmark/confiabilidad_205m05.sh <salida>
# =============================================================================
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
# Carpeta del equipo en 205m05: se busca hacia arriba la que tiene dist/ y config/ (o se da con AMI_TEAM_DIR).
team_dir() { local d; d="$(cd "$(dirname "$0")" && pwd)"; while [ "$d" != / ]; do [ -d "$d/dist" ] && [ -d "$d/config" ] && { echo "$d"; return 0; }; d="$(dirname "$d")"; done; return 1; }
TEAM="${AMI_TEAM_DIR:-$(team_dir)}" || { echo "No se encontró la carpeta del equipo (con dist/ y config/); defina AMI_TEAM_DIR" >&2; exit 1; }
DIST_R7="$TEAM/dist/distribuida-r7"; DIST_OP="$TEAM/dist/operacional"; MONOJARS="$TEAM/dist/monojars"; R7_STACK="$TEAM/scripts/r7/r7_stack.sh"
OUT="${1:?carpeta de salida nueva}"
rnd() { head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f'; }
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD="$(rnd)" AMI_HISTDB_PASSWORD="$(rnd)" AMI_OP_DB_PASSWORD="$(rnd)"
export AMI_OP_COMPOSE="$DIST_R7/compose.operational.yml" AMI_OP_DIST="$DIST_OP" DIST_DIR="$DIST_R7" R7_DIST_DIR="$DIST_R7" R7_UID="$(id -u)" R7_GID="$(id -g)"
OPC=(docker compose -p ami-r7 -f "$DIST_R7/compose.r7.yml" -f "$DIST_R7/compose.operational.yml")
trap '"${OPC[@]}" down -v 2>&1 | tail -2; docker ps -a --format "{{.Names}}" | grep ami-r7 || echo "sin contenedores ami-r7"' EXIT
echo "== carga: $(uptime)"
bash "$R7_STACK" up || exit 1
"${OPC[@]}" up -d operational-db operational-persistence gateway telemetry-worker critical-event-worker field-report-worker 2>&1 | tail -2
for i in $(seq 1 90); do curl -fs http://127.0.0.1:38081/health >/dev/null && curl -fs http://127.0.0.1:38082/metrics >/dev/null && break; sleep 2; done
echo "== gateway: $(curl -s http://127.0.0.1:38081/health); persistencia: $(curl -s http://127.0.0.1:38082/metrics)"
echo "== reliability_test.sh (QAW-02)"
BENCH_ALLOW_OUTAGE=yes bash "$HERE/reliability_test.sh" "$OUT"; echo "rc=$?"
echo "== conteos finales (telemetría, mensajes únicos, alertas) con el prefijo de la prueba:"; cat "$OUT/final_counts.txt"
echo "== colas"; docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages consumers
echo "== carga: $(uptime)"
