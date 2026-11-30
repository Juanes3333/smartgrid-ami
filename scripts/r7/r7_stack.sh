#!/usr/bin/env bash
# =============================================================================
# Infraestructura del R7 distribuido en 205m05 (Docker Compose, proyecto ami-r7):
# MessageBrokerNode (RabbitMQ) y HistoricalDataNode (PostgreSQL). El servicio y
# los workers los levanta cada corrida (run_r7_distributed_remote.sh).
#
# Uso: DIST_DIR=<carpeta con compose.r7.yml, jars y rabbitmq-definitions.json> \
#        bash r7_stack.sh up|down|status
# 'up' requiere AMI_RABBIT_USER, AMI_RABBIT_PASSWORD y AMI_HISTDB_PASSWORD en el
# entorno (nunca en archivos). 'down' borra solo los contenedores del R7 (y RabbitMQ si nadie más lo usa).
# =============================================================================
set -euo pipefail
DIST="$(cd "${DIST_DIR:?Falta DIST_DIR}" && pwd)"
export R7_DIST_DIR="$DIST" R7_UID="$(id -u)" R7_GID="$(id -g)"
COMPOSE=(docker compose -p ami-r7 -f "$DIST/compose.r7.yml")

wait_healthy() {
  for _ in $(seq 1 120); do
    [ "$(docker inspect -f '{{.State.Health.Status}}' "$1" 2>/dev/null)" = "healthy" ] && return 0
    sleep 2
  done
  echo "$1 no quedó saludable" >&2; return 1
}

case "${1:-}" in
  up)
    : "${AMI_RABBIT_USER:?}"; : "${AMI_RABBIT_PASSWORD:?}"; : "${AMI_HISTDB_PASSWORD:?}"
    # Restos de una corrida anterior que Docker todavía no terminó de borrar (con el servidor cargado tarda).
    for c in ami-r7-rabbitmq ami-r7-historical-db; do
      if docker inspect "$c" >/dev/null 2>&1 && [ "$(docker inspect -f '{{.State.Status}}' "$c")" != running ]; then
        docker rm -f "$c" >/dev/null 2>&1 || true
      fi
    done
    "${COMPOSE[@]}" up -d rabbitmq historical-db
    wait_healthy ami-r7-rabbitmq || { docker logs --tail 30 ami-r7-rabbitmq 2>&1 | cut -c1-200; exit 1; }
    wait_healthy ami-r7-historical-db
    # Topología de Persona 3 (exchange, 6 colas, DLQ y bindings).
    for i in $(seq 1 30); do   # la app 'rabbit' puede tardar unos segundos más que el chequeo de salud
      docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q import_definitions /etc/rabbitmq/ami-definitions.json         >/dev/null 2>&1 && break
      [ "$i" = 30 ] && { echo "no se pudo importar rabbitmq-definitions.json" >&2; exit 1; }
      sleep 2
    done
    echo "stack ami-r7 arriba: $(docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name | tr '\n' ' ')"
    ;;
  down)
    # Solo lo del corredor R7. El proyecto ami-r7 lo comparte compose.operational.yml (Persona 3):
    # nunca 'down -v --remove-orphans', que borraría sus contenedores y su BD operativa.
    OURS=(energy-analysis-service energy-analysis-worker historical-db)
    others=$(docker ps -a --filter label=com.docker.compose.project=ami-r7 --format '{{.Label "com.docker.compose.service"}}' \
      | grep -v -x -E 'rabbitmq|historical-db|energy-analysis-service|energy-analysis-worker' | sort -u | tr '\n' ' ')
    if [ -z "$others" ]; then OURS+=(rabbitmq); else echo "RabbitMQ sigue arriba: lo usan $others"; fi
    "${COMPOSE[@]}" stop "${OURS[@]}" >/dev/null 2>&1 || true
    "${COMPOSE[@]}" rm -f "${OURS[@]}" >/dev/null 2>&1 || true
    echo "detenido: ${OURS[*]}"
    ;;
  status)
    "${COMPOSE[@]}" ps
    ;;
  *)
    echo "Uso: DIST_DIR=... bash r7_stack.sh up|down|status" >&2; exit 2;;
esac
