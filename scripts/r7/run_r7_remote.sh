#!/usr/bin/env bash
# =============================================================================
# Ejecuta el análisis R7 en 205m05 con prioridad baja y registra el comando,
# la versión del código y el uso de recursos (/usr/bin/time -v si existe).
#
# Uso (en 205m05, en una carpeta propia, NO dentro del dataset):
#   bash run_r7_remote.sh analitica-r7.jar r7.properties [XMX] [--partition=month]
# Ejemplo: bash run_r7_remote.sh analitica-r7.jar r7-muestra.properties 2g
# Monolito: bash run_r7_remote.sh monolito-base.jar:analitica-r7.jar r7.properties 4g --monolith
#   (JAR es entonces un classpath y se ejecuta MonolithMain r7 <config>)
# =============================================================================
set -euo pipefail
JAR="$1"; CFG="$2"; XMX="${3:-4g}"; MODE="${4:-}"
STAMP=$(date +%Y%m%d_%H%M%S)
LOG="r7_run_${STAMP}.log"
if [ "$MODE" = "--monolith" ]; then
  CMD=(-cp "$JAR" co.edu.icesi.smartgrid.monolith.MonolithMain r7 "$CFG")
else
  CMD=(-jar "$JAR" "$CFG")
  [ -n "$MODE" ] && CMD+=("$MODE")
fi

NICE="nice -n 10"
command -v ionice >/dev/null 2>&1 && NICE="$NICE ionice -c2 -n7"
TIME=""
[ -x /usr/bin/time ] && TIME="/usr/bin/time -v"

{
  echo "fecha=$(date -Is) host=$(hostname) usuario=$(whoami)"
  IFS=':' read -ra JARS <<< "$JAR"
  for j in "${JARS[@]}"; do echo "jar=$j sha256=$(sha256sum "$j" | cut -d' ' -f1)"; done
  echo "config=$CFG"; echo "----- config -----"; cat "$CFG"; echo "------------------"
  echo "carga antes: $(uptime)"
  echo "comando: $NICE $TIME java -Xmx$XMX ${CMD[*]}"
} | tee "$LOG"

$NICE $TIME java -Xmx"$XMX" "${CMD[@]}" 2>&1 | tee -a "$LOG"
echo "carga después: $(uptime)" | tee -a "$LOG"
echo "Log: $LOG"
