#!/usr/bin/env bash
# =============================================================================
# Ejecuta UNA corrida del histórico R7 distribuido en 205m05: lanza N workers
# (AnalyticsWorkerNode) y el coordinador con agregador (AnalyticsCoordinatorNode),
# todos con nice/ionice y /usr/bin/time -v, y al terminar detiene los workers.
# Registra el comando, los sha256 de los jars y el uso de recursos de cada proceso.
#
# Uso (en 205m05, en una carpeta propia, NO dentro del dataset):
#   bash run_r7_distributed_remote.sh <dir_dist> r7.properties <N_workers> [XMX]
#   <dir_dist> = carpeta con arquitectura-distribuida-0.1.0-SNAPSHOT.jar y lib/
# Requiere el broker accesible y AMI_RABBIT_HOST/PORT/USER/PASSWORD/VHOST en el
# entorno (las credenciales nunca se escriben en archivos).
# =============================================================================
set -euo pipefail
DIST="$1"; CFG="$2"; N="$3"; XMX="${4:-4g}"
: "${AMI_RABBIT_USER:?Falta AMI_RABBIT_USER}"; : "${AMI_RABBIT_PASSWORD:?Falta AMI_RABBIT_PASSWORD}"
CP="$DIST/arquitectura-distribuida-0.1.0-SNAPSHOT.jar:$DIST/lib/*"
PKG=co.edu.icesi.smartgrid.distributed.analytics
STAMP=$(date +%Y%m%d_%H%M%S)
LOG="r7_dist_${STAMP}.log"

NICE="nice -n 10"
command -v ionice >/dev/null 2>&1 && NICE="$NICE ionice -c2 -n7"
TIME=""
[ -x /usr/bin/time ] && TIME="/usr/bin/time -v"

{
  echo "fecha=$(date -Is) host=$(hostname) usuario=$(whoami)"
  for j in "$DIST"/arquitectura-distribuida-0.1.0-SNAPSHOT.jar "$DIST"/lib/*.jar; do
    echo "jar=$(basename "$j") sha256=$(sha256sum "$j" | cut -d' ' -f1)"
  done
  echo "broker=${AMI_RABBIT_HOST:-localhost}:${AMI_RABBIT_PORT:-5672}${AMI_RABBIT_VHOST:-/} workers=$N xmx=$XMX"
  echo "config=$CFG"; echo "----- config -----"; cat "$CFG"; echo "------------------"
  echo "carga antes: $(uptime)"
} | tee "$LOG"

PIDS=()
# Cada PID es el de /usr/bin/time (nice e ionice hacen exec); java es su hijo. Se le manda TERM a java
# para que time alcance a escribir el uso de recursos del worker.
stop_workers() {
  for p in "${PIDS[@]:-}"; do [ -n "$p" ] && { pkill -TERM -P "$p" 2>/dev/null || kill -TERM "$p" 2>/dev/null || true; }; done
  for p in "${PIDS[@]:-}"; do [ -n "$p" ] && wait "$p" 2>/dev/null || true; done
}
trap stop_workers EXIT

for i in $(seq 1 "$N"); do
  echo "worker $i: $NICE $TIME java -Xmx$XMX -cp $CP $PKG.AnalyticsWorkerNode $CFG w$i" | tee -a "$LOG"
  $NICE $TIME java -Xmx"$XMX" -cp "$CP" $PKG.AnalyticsWorkerNode "$CFG" "w$i" > "${LOG%.log}.w$i.log" 2>&1 &
  PIDS+=("$!")
done
sleep 3   # que los workers estén suscritos antes de publicar (no afecta el resultado, solo el reparto)

echo "coordinador: $NICE $TIME java -Xmx$XMX -cp $CP $PKG.AnalyticsCoordinatorNode $CFG --purge --workers=$N" | tee -a "$LOG"
set +e
$NICE $TIME java -Xmx"$XMX" -cp "$CP" $PKG.AnalyticsCoordinatorNode "$CFG" --purge --workers="$N" 2>&1 | tee -a "$LOG"
rc=${PIPESTATUS[0]}
set -e
stop_workers; trap - EXIT
for i in $(seq 1 "$N"); do
  echo "----- worker $i -----" >> "$LOG"; cat "${LOG%.log}.w$i.log" >> "$LOG"; rm -f "${LOG%.log}.w$i.log"
done
echo "carga después: $(uptime)" | tee -a "$LOG"
echo "Log: $LOG"
exit "$rc"
