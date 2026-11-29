#!/usr/bin/env bash
# =============================================================================
# Serie de corridas QAW-06 del histórico R7 en 205m05 (3 por modo).
# Espera a que el servidor esté descargado antes de cada corrida, para no
# afectar a otros usuarios ni contaminar las mediciones, y las ejecuta una
# tras otra (nunca en paralelo) con run_r7_remote.sh (nice/ionice).
#
# Uso (en 205m05, en la carpeta de trabajo, NO dentro del dataset):
#   nohup bash run_qaw06_series.sh analitica-r7.jar r7-205m05.properties \
#         "seq seq seq month month" > qaw06/serie.out 2>&1 &
# Variables opcionales: MAX_LOAD (carga 1 min máxima para empezar, def. 3),
#                       MAX_WAIT_S (espera máxima por corrida, def. 21600).
# Cada corrida escribe en qaw06/<n>_<modo>/ y deja su log junto a ella.
# =============================================================================
set -euo pipefail
JAR="$1"; BASE_CFG="$2"; MODES="${3:-seq seq seq month month}"
MAX_LOAD="${MAX_LOAD:-3}"; MAX_WAIT_S="${MAX_WAIT_S:-21600}"
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p qaw06

load1() { cut -d' ' -f1 /proc/loadavg; }

n=0
for mode in $MODES; do
  n=$((n + 1))
  dir="qaw06/${n}_${mode}"
  if [ -f "$dir/run_metadata.properties" ]; then echo "[$(date -Is)] $dir ya existe, se omite"; continue; fi
  waited=0
  while awk -v l="$(load1)" -v m="$MAX_LOAD" 'BEGIN{exit !(l >= m)}'; do
    if [ "$waited" -ge "$MAX_WAIT_S" ]; then
      echo "[$(date -Is)] carga $(load1) >= $MAX_LOAD durante ${MAX_WAIT_S}s; se detiene la serie"; exit 2
    fi
    sleep 60; waited=$((waited + 60))
  done
  echo "[$(date -Is)] corrida $n ($mode), carga 1 min = $(load1), esperó ${waited}s"
  cfg="qaw06/${n}_${mode}.properties"
  sed "s|^output.dir=.*|output.dir=$dir|" "$BASE_CFG" > "$cfg"
  arg=""; [ "$mode" = "month" ] && arg="--partition=month"
  ( cd qaw06 && ps -eo user,pcpu,pmem,etime,comm --sort=-pcpu | head -6 > "${n}_${mode}.procesos_antes.txt" )
  bash "$HERE/run_r7_remote.sh" "$JAR" "$cfg" 4g $arg > "qaw06/${n}_${mode}.out" 2>&1
  log=$(sed -n 's/^Log: //p' "qaw06/${n}_${mode}.out" | tail -1)
  [ -n "$log" ] && [ -f "$log" ] && mv "$log" "$dir/"
  echo "[$(date -Is)] corrida $n terminada"
done
echo "[$(date -Is)] serie completa"
