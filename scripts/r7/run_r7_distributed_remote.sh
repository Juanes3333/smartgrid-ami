#!/usr/bin/env bash
# =============================================================================
# Ejecuta UNA corrida del histórico R7 distribuido en 205m05 con contenedores
# (docker/compose.r7.yml): levanta energy-analysis-service y N energy-analysis-worker,
# solicita el análisis por HTTP (POST /api/analyses, como el caso de uso
# "Request Energy Analysis"), espera a que termine y detiene servicio y workers.
# El servicio escribe en output.dir los mismos archivos que el monolito, con el
# tiempo de punta a punta en run_metadata.properties, y guarda el balance en
# PostgreSQL (monthly_balance).
#
# Uso (en 205m05, con el stack arriba: r7_stack.sh up):
#   bash run_r7_distributed_remote.sh <dist_dir> r7.properties <N_workers>
# Presupuesto de recursos (DP-11, igual para 1 y N workers): R7_TOTAL_CPUS
# (def. 2) y R7_TOTAL_MEM_MB (def. 4096) se reparten en partes iguales entre los
# N workers. Valores provisionales hasta que Persona 3 fije DP-11.
# Requiere AMI_RABBIT_USER/PASSWORD y AMI_HISTDB_PASSWORD en el entorno.
# =============================================================================
set -euo pipefail
DIST="$(cd "$1" && pwd)"; CFG="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"; N="$3"
: "${AMI_RABBIT_USER:?}"; : "${AMI_RABBIT_PASSWORD:?}"; : "${AMI_HISTDB_PASSWORD:?}"
TOTAL_CPUS="${R7_TOTAL_CPUS:-2}"; TOTAL_MEM_MB="${R7_TOTAL_MEM_MB:-4096}"
YEAR="${R7_YEAR:-2025}"; PORT="${R7_HTTP_PORT:-38080}"; TIMEOUT_S="${R7_TIMEOUT_S:-5400}"
DATASET_DIR="$(dirname "$(sed -n 's/^readings.paths=//p' "$CFG" | cut -d, -f1)")"

export R7_DIST_DIR="$DIST" R7_UID="$(id -u)" R7_GID="$(id -g)" R7_CONFIG="$CFG" R7_WORKERS="$N"
export R7_DATASET_DIR="$DATASET_DIR" R7_WORKDIR="${R7_WORKDIR:-$(dirname "$CFG")}" R7_HTTP_PORT="$PORT"
export R7_WORKER_CPUS="$(awk -v t="$TOTAL_CPUS" -v n="$N" 'BEGIN { printf "%.2f", t / n }')"
export R7_WORKER_MEM="$((TOTAL_MEM_MB / N))m"
COMPOSE=(docker compose -p ami-r7 -f "$DIST/compose.r7.yml")
APP=(energy-analysis-service energy-analysis-worker)
STAMP=$(date +%Y%m%d_%H%M%S)
LOG="r7_dist_${STAMP}.log"

{
  echo "fecha=$(date -Is) host=$(hostname) usuario=$(whoami)"
  for j in energy-analysis-service.jar energy-analysis-worker.jar; do
    echo "jar=$j sha256=$(sha256sum "$DIST/$j" | cut -d' ' -f1)"
  done
  echo "workers=$N cpus_por_worker=$R7_WORKER_CPUS mem_por_worker=$R7_WORKER_MEM (presupuesto total $TOTAL_CPUS CPU, $TOTAL_MEM_MB MB)"
  echo "imagen=$(docker image inspect -f '{{index .RepoTags 0}} {{.Id}}' eclipse-temurin:17-jre)"
  echo "config=$CFG"; echo "----- config -----"; cat "$CFG"; echo "------------------"
  echo "carga antes: $(uptime)"
} | tee "$LOG"

cleanup() {
  "${COMPOSE[@]}" stop -t 20 "${APP[@]}" >/dev/null 2>&1 || true
  { echo "----- logs de servicio y workers -----"; "${COMPOSE[@]}" logs --no-color "${APP[@]}" 2>&1; } >> "$LOG" || true
  "${COMPOSE[@]}" rm -f "${APP[@]}" >/dev/null 2>&1 || true
  [ -n "${SAMPLER:-}" ] && kill "$SAMPLER" 2>/dev/null || true
}
trap cleanup EXIT

"${COMPOSE[@]}" up -d --force-recreate --scale energy-analysis-worker="$N" "${APP[@]}" 2>&1 | tee -a "$LOG"
for _ in $(seq 1 60); do curl -fs "http://127.0.0.1:$PORT/health" >/dev/null && break; sleep 1; done
curl -fs "http://127.0.0.1:$PORT/health" >/dev/null || { echo "el servicio no respondió" | tee -a "$LOG"; exit 1; }
sleep 3   # que los workers estén suscritos antes de publicar (solo afecta el reparto, no el resultado)

# Uso de CPU y memoria de los contenedores cada 10 s.
( while true; do docker stats --no-stream --format '{{.Name}} {{.CPUPerc}} {{.MemUsage}}' \
      $("${COMPOSE[@]}" ps -q "${APP[@]}") 2>/dev/null | sed "s/^/$(date +%T) /"; sleep 10; done ) > "${LOG%.log}.stats.txt" &
SAMPLER=$!

resp=$(curl -fs -X POST -H 'Content-Type: application/json' -d "{\"year\":$YEAR}" "http://127.0.0.1:$PORT/api/analyses")
echo "solicitud: $resp" | tee -a "$LOG"
id=$(echo "$resp" | sed -n 's/.*"analysisId":"\([^"]*\)".*/\1/p')
[ -n "$id" ] || exit 1
status=""; waited=0
while [ "$waited" -lt "$TIMEOUT_S" ]; do
  st=$(curl -fs "http://127.0.0.1:$PORT/api/analyses/$id" || true)
  status=$(echo "$st" | sed -n 's/.*"status":"\([A-Z]*\)".*/\1/p')
  [ "$status" = "COMPLETED" ] || [ "$status" = "FAILED" ] && break
  sleep 5; waited=$((waited + 5))
done
echo "estado final: $st" | tee -a "$LOG"
if [ "$status" = "COMPLETED" ]; then
  echo "críticos (transformadores): $(curl -fs "http://127.0.0.1:$PORT/api/ranking?level=TRANSFORMER&criticalOnly=true&analysisId=$id" | head -c 400)" >> "$LOG"
fi
cleanup; trap - EXIT
cat "${LOG%.log}.stats.txt" >> "$LOG"; rm -f "${LOG%.log}.stats.txt"
echo "carga después: $(uptime)" | tee -a "$LOG"
echo "Log: $LOG"
[ "$status" = "COMPLETED" ]
