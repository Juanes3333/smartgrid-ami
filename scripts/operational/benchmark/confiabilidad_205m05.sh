#!/usr/bin/env bash
# =============================================================================
# QAW-02 en 205m05: levanta el distribuido (r7_stack + stack operativo), corre
# reliability_test.sh de Persona 3 (100 alarmas LAST_GASP en el journal del
# simulador, gateway apagado 10 s, reenvío al volver) y lo baja todo.
# Credenciales al azar, solo en memoria.
# Uso (en la carpeta del equipo): bash repo/scripts/operational/benchmark/confiabilidad_205m05.sh <salida>
# =============================================================================
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; TEAM="$(cd "$HERE/../../../.." && pwd)"
OUT="${1:?carpeta de salida nueva}"
rnd() { head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f'; }
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD="$(rnd)" AMI_HISTDB_PASSWORD="$(rnd)" AMI_OP_DB_PASSWORD="$(rnd)"
export AMI_OP_DIST="$TEAM/op" DIST_DIR="$TEAM/dist2" R7_DIST_DIR="$TEAM/dist2" R7_UID="$(id -u)" R7_GID="$(id -g)"
OPC=(docker compose -p ami-r7 -f "$TEAM/dist2/compose.r7.yml" -f "$TEAM/repo/src/arquitectura-distribuida/docker/compose.operational.yml")
trap '"${OPC[@]}" down -v 2>&1 | tail -2; docker ps -a --format "{{.Names}}" | grep ami-r7 || echo "sin contenedores ami-r7"' EXIT
echo "== carga: $(uptime)"
bash "$TEAM/r7_stack.sh" up || exit 1
"${OPC[@]}" up -d operational-db operational-persistence gateway telemetry-worker critical-event-worker field-report-worker 2>&1 | tail -2
for i in $(seq 1 90); do curl -fs http://127.0.0.1:38081/health >/dev/null && curl -fs http://127.0.0.1:38082/metrics >/dev/null && break; sleep 2; done
echo "== gateway: $(curl -s http://127.0.0.1:38081/health); persistencia: $(curl -s http://127.0.0.1:38082/metrics)"
echo "== reliability_test.sh (QAW-02)"
BENCH_ALLOW_OUTAGE=yes bash "$HERE/reliability_test.sh" "$OUT"; echo "rc=$?"
echo "== conteos finales (telemetría, mensajes únicos, alertas) con el prefijo de la prueba:"; cat "$OUT/final_counts.txt"
echo "== colas"; docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages consumers
echo "== carga: $(uptime)"
