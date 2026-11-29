#!/usr/bin/env bash
# =============================================================================
# Espera a que termine la serie del monolito (u otra serie nuestra) y lanza la
# serie del distribuido: pares "dist1 dist2" (1 y 2 workers en contenedores,
# mismo presupuesto total), franjas cada 20 min desde que empieza, meta de 4
# pares limpios. Nunca corre a la vez que otra serie nuestra.
# Uso (en ~/persona2_r7): setsid nohup bash encadenar_distribuido.sh > qaw06_distribuido/encadenar.out 2>&1 &
# =============================================================================
set -euo pipefail
cd "$(dirname "$0")"
echo "[$(date -Is)] esperando a que termine la serie en curso"
while pgrep -f '^bash run_qaw06_series.sh' >/dev/null; do sleep 30; done
t=$(date +%s)
S=""; for k in 0 1 2 3 4 5 6 7; do S="$S $(date -d @$((t + 60 + k * 1200)) +%H:%M)"; done
F=$(date -d @$((t + 3600)) +%H:%M); E=$(date -d @$((t + 3 * 3600)) +%H:%M)
echo "[$(date -Is)] lanzando la serie del distribuido: franjas$S, forzar desde $F, última franja antes de $E"
mkdir -p qaw06_distribuido
SLOTS="$S" PAIR="dist1 dist2" DIST_DIR=dist2 MAX_LOAD=3 SLOT_WAIT_S=600 TARGET_OK=4 REQUIRED=3 \
  FORCE_AT="$F" END_AT="$E" CLEAN_MAX_LOAD=6 SERIE_DIR=qaw06_distribuido \
  bash run_qaw06_series.sh analitica-r7-final.jar r7-205m05.properties > qaw06_distribuido/serie.out 2>&1 < /dev/null
echo "[$(date -Is)] serie del distribuido terminada"
