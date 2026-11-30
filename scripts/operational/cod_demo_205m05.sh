#!/usr/bin/env bash
# =============================================================================
# Demo de la consola del COD en 205m05: monolito con PostgreSQL (contenedor
# propio), topología REAL del dataset y simuladores enviando datagramas con
# alarmas. La consola queda en 127.0.0.1:38091 para verla por túnel SSH:
#   ssh -L 8081:127.0.0.1:38091 swarch@10.147.20.65   →   http://localhost:8081
# Uso (en 205m05, desde cualquier carpeta; salidas en runtime/cod_demo/):
#   bash cod_demo_205m05.sh start   (admin / admin123; otra con AMI_COD_ADMIN_PASSWORD=...)
#   bash cod_demo_205m05.sh stop
# =============================================================================
set -uo pipefail
# Carpeta del equipo en 205m05: se busca hacia arriba la que tiene dist/ y config/ (o se da con AMI_TEAM_DIR).
team_dir() { local d; d="$(cd "$(dirname "$0")" && pwd)"; while [ "$d" != / ]; do [ -d "$d/dist" ] && [ -d "$d/config" ] && { echo "$d"; return 0; }; d="$(dirname "$d")"; done; return 1; }
TEAM="${AMI_TEAM_DIR:-$(team_dir)}" || { echo "No se encontró la carpeta del equipo (con dist/ y config/); defina AMI_TEAM_DIR" >&2; exit 1; }
DIST_R7="$TEAM/dist/distribuida-r7"; DIST_OP="$TEAM/dist/operacional"; MONOJARS="$TEAM/dist/monojars"; R7_STACK="$TEAM/scripts/r7/r7_stack.sh"
RUN="$TEAM/runtime/cod_demo"; mkdir -p "$RUN"
DATASET=~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo
case "${1:-}" in
  start)
    PG=$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')
    # Credencial de DEMO acordada por el equipo: admin / admin123 (la consola solo escucha en 127.0.0.1 y se ve por
    # túnel SSH). Se puede cambiar con AMI_COD_ADMIN_PASSWORD=... bash cod_demo_205m05.sh start.
    ADMIN="${AMI_COD_ADMIN_PASSWORD:-admin123}"
    [ "${#ADMIN}" -ge 8 ] || { echo "La contraseña debe tener al menos 8 caracteres"; exit 1; }
    docker rm -f ami-cod-db >/dev/null 2>&1
    docker run -d --name ami-cod-db --cpus 1 -m 512m -p 127.0.0.1:35433:5432 \
      -e POSTGRES_DB=smartgrid -e POSTGRES_USER=smartgrid -e POSTGRES_PASSWORD="$PG" postgres:16-alpine >/dev/null
    for i in $(seq 1 60); do docker exec ami-cod-db pg_isready -h 127.0.0.1 -U smartgrid >/dev/null 2>&1 && break; sleep 2; done
    sleep 2
    AMI_DB_URL=jdbc:postgresql://127.0.0.1:35433/smartgrid AMI_DB_USER=smartgrid AMI_DB_PASSWORD="$PG" \
    AMI_TOPOLOGY_DIR="$DATASET" AMI_COD_ADMIN_PASSWORD="$ADMIN" AMI_HTTP_PORT=38090 AMI_COD_PORT=38091 \
      setsid nohup java -cp "$MONOJARS/*" co.edu.icesi.smartgrid.monolith.MonolithMain > "$RUN/cod_demo_monolito.out" 2>&1 < /dev/null &
    echo $! > "$RUN/cod_demo.pids"
    for i in $(seq 1 60); do curl -fs http://127.0.0.1:38091/ >/dev/null && break; sleep 1; done
    cat "$RUN/cod_demo_monolito.out"
    rm -rf "$RUN/journal"
    setsid nohup java -jar "$DIST_OP/sm-sim.jar" http://127.0.0.1:38090/telemetry 40 15 "$RUN/journal/sm/pending.journal" alarms > "$RUN/cod_demo_sm.out" 2>&1 < /dev/null &
    echo $! >> "$RUN/cod_demo.pids"
    setsid nohup java -jar "$DIST_OP/mm-sim.jar" http://127.0.0.1:38090/telemetry 40 15 "$RUN/journal/mm/pending.journal" > "$RUN/cod_demo_mm.out" 2>&1 < /dev/null &
    echo $! >> "$RUN/cod_demo.pids"
    if [ -n "${AMI_COD_ADMIN_PASSWORD:-}" ]; then echo "consola: http://127.0.0.1:38091/  usuario: admin  contraseña: la de AMI_COD_ADMIN_PASSWORD"; else echo "consola: http://127.0.0.1:38091/  usuario: admin  contraseña: admin123"; fi
    ;;
  stop)
    # Solo los procesos que lanzó esta demo (PID guardados al arrancar).
    [ -f "$RUN/cod_demo.pids" ] && while read -r p; do kill "$p" 2>/dev/null; done < "$RUN/cod_demo.pids"
    rm -f "$RUN/cod_demo.pids"
    docker rm -f ami-cod-db >/dev/null 2>&1
    rm -rf "$RUN/journal"
    echo "demo detenida"
    ;;
  *) echo "Uso: bash cod_demo_205m05.sh start|stop"; exit 2;;
esac
