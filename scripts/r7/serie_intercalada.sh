#!/usr/bin/env bash
# =============================================================================
# Serie QAW-06 intercalada en 205m05: corre una lista fija de corridas, una tras
# otra (nunca en paralelo), alternando monolito y distribuido para que todas
# vivan condiciones parecidas del servidor compartido.
#   mono  -> MonolithMain r7 (run_r7_remote.sh --monolith)      en qaw06_monolito/
#   distN -> N workers en contenedores (run_r7_distributed_remote.sh) en qaw06_distribuido/
# Antes de cada corrida espera a que la carga de 1 min baje de MAX_LOAD (máx.
# WAIT_S s; desde FORCE_AT ya no espera). Registra la carga cada 30 s y marca la
# corrida limpia si nunca llegó a CLEAN_MAX_LOAD. Al final, si a algún modo le
# faltan corridas limpias para llegar a REQUIRED, repite ese modo (máx. EXTRA
# corridas extra en total). El stack del distribuido vive solo durante la serie,
# con credenciales al azar en memoria.
#
# Uso (en ~/persona2_r7):
#   MODES="dist1 dist2 mono ..." FORCE_AT=18:30 setsid nohup bash serie_intercalada.sh > serie_intercalada.out 2>&1 &
# Si hay una corrida nuestra en curso (lanzada por otra serie), primero espera a
# que termine, detiene esa serie y guarda su log.
# =============================================================================
set -uo pipefail
# Carpeta del equipo en 205m05: se busca hacia arriba la que tiene dist/ y config/ (o se da con AMI_TEAM_DIR).
team_dir() { local d; d="$(cd "$(dirname "$0")" && pwd)"; while [ "$d" != / ]; do [ -d "$d/dist" ] && [ -d "$d/config" ] && { echo "$d"; return 0; }; d="$(dirname "$d")"; done; return 1; }
TEAM="${AMI_TEAM_DIR:-$(team_dir)}" || { echo "No se encontró la carpeta del equipo (con dist/ y config/); defina AMI_TEAM_DIR" >&2; exit 1; }
DIST_R7="$TEAM/dist/distribuida-r7"; DIST_OP="$TEAM/dist/operacional"; MONOJARS="$TEAM/dist/monojars"; R7_STACK="$TEAM/scripts/r7/r7_stack.sh"
SERIE_ROOT="${SERIE_ROOT:-$TEAM/resultados/r7/qaw06_comparativa}"; mkdir -p "$SERIE_ROOT"; cd "$SERIE_ROOT"
MODES="${MODES:-dist1 dist2 mono dist2 dist1 dist1 dist2}"
MAX_LOAD="${MAX_LOAD:-3}"; WAIT_S="${WAIT_S:-600}"; CLEAN_MAX_LOAD="${CLEAN_MAX_LOAD:-6}"
REQUIRED="${REQUIRED:-3}"; EXTRA="${EXTRA:-3}"; FORCE_AT="${FORCE_AT:-}"
BASE_CFG="${BASE_CFG:-$TEAM/config/r7-205m05.properties}"
MONO_CP="${MONO_CP:-$TEAM/dist/monolito-base.jar:$TEAM/dist/analitica-r7-final.jar}"; DIST_DIR="${DIST_DIR:-$DIST_R7}"
log() { echo "[$(date -Is)] $*"; }
load1() { cut -d' ' -f1 /proc/loadavg; }
max_load() { awk 'BEGIN { m = 0 } { if ($2 + 0 > m) m = $2 + 0 } END { print m }' "$1" 2>/dev/null || echo 0; }
force_ts=""; [ -n "$FORCE_AT" ] && force_ts=$(date -d "$FORCE_AT" +%s)

# 1. Corrida en curso de otra serie nuestra: dejarla terminar y cerrar esa serie.
if pgrep -f '^java .*(MonolithMain r7|analitica-r7)' >/dev/null; then
  log "hay una corrida nuestra en curso; espero a que termine"
  while pgrep -f '^java .*(MonolithMain r7|analitica-r7)' >/dev/null; do sleep 15; done
  sleep 5
fi
pkill -f '^bash run_qaw06_series.sh' 2>/dev/null && log "serie anterior detenida (y su registro de carga)"
for d in qaw06_monolito; do
  for o in "$d"/*_mono.out; do
    [ -f "$o" ] || continue
    r=$(sed -n 's/^Log: //p' "$o" | tail -1); dir="${o%.out}"
    [ -n "$r" ] && [ -f "$r" ] && [ -d "$dir" ] && mv "$r" "$dir/" && log "log $r guardado en $dir"
  done
done

# 2. Stack del distribuido (solo si hay modos dist).
case " $MODES " in *" dist"*)
  export AMI_RABBIT_USER=ami_r7
  export AMI_RABBIT_PASSWORD="$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')"
  export AMI_HISTDB_PASSWORD="$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')"
  export R7_WORKDIR="$(pwd)"
  trap 'DIST_DIR="$DIST_DIR" bash "$R7_STACK" down >/dev/null 2>&1; log "stack ami-r7 detenido"' EXIT
  DIST_DIR="$DIST_DIR" bash "$R7_STACK" up 2>&1 | while read -r l; do log "$l"; done;;
esac

clean_count() {   # corridas limpias de un modo en su carpeta
  local m="$1" s c=0; s=$([ "$m" = mono ] && echo qaw06_monolito || echo qaw06_distribuido)
  for d in "$s"/*_"$m"; do
    [ -f "$d/run_metadata.properties" ] || continue
    awk -v x="$(max_load "$d.carga.txt")" -v t="$CLEAN_MAX_LOAD" 'BEGIN { exit !(x < t) }' && c=$((c + 1))
  done
  echo "$c"
}

run_one() {
  local mode="$1" S n cfg mon waited=0 rlog
  S=$([ "$mode" = mono ] && echo qaw06_monolito || echo qaw06_distribuido); mkdir -p "$S"
  n=$(ls -d "$S"/[0-9]*_* 2>/dev/null | sed 's|.*/||; s|_.*||' | sort -n | tail -1); n=$(( ${n:-0} + 1 ))
  while awk -v l="$(load1)" -v m="$MAX_LOAD" 'BEGIN { exit !(l >= m) }'; do
    if [ -n "$force_ts" ] && [ "$(date +%s)" -ge "$force_ts" ]; then log "carga $(load1): se corre igual (desde $FORCE_AT)"; break; fi
    if [ "$waited" -ge "$WAIT_S" ]; then log "carga $(load1) tras $WAIT_S s de espera: se corre igual"; break; fi
    sleep 30; waited=$((waited + 30))
  done
  log "corrida $n ($mode), carga 1 min = $(load1)"
  cfg="$S/${n}_${mode}.properties"
  sed "s|^output.dir=.*|output.dir=$(pwd)/$S/${n}_${mode}|" "$BASE_CFG" > "$cfg"
  ps -eo user,pcpu,pmem,etime,comm --sort=-pcpu | head -6 > "$S/${n}_${mode}.procesos_antes.txt" || true
  ( while true; do echo "$(date +%T) $(cut -d' ' -f1-3 /proc/loadavg)"; sleep 30; done ) > "$S/${n}_${mode}.carga.txt" &
  mon=$!
  if [ "$mode" = mono ]; then
    bash "$TEAM/scripts/r7/run_r7_remote.sh" "$MONO_CP" "$cfg" 4g --monolith > "$S/${n}_${mode}.out" 2>&1
  else
    bash "$TEAM/scripts/r7/run_r7_distributed_remote.sh" "$DIST_DIR" "$cfg" "${mode#dist}" > "$S/${n}_${mode}.out" 2>&1
  fi
  local rc=$?
  kill "$mon" 2>/dev/null
  rlog=$(sed -n 's/^Log: //p' "$S/${n}_${mode}.out" | tail -1)
  [ -n "$rlog" ] && [ -f "$rlog" ] && [ -d "$S/${n}_${mode}" ] && mv "$rlog" "$S/${n}_${mode}/"
  local ml; ml=$(max_load "$S/${n}_${mode}.carga.txt")
  local ok=no; awk -v x="$ml" -v t="$CLEAN_MAX_LOAD" 'BEGIN { exit !(x < t) }' && ok=sí
  log "corrida $n ($mode) terminada rc=$rc, $(sed -n 's/^time.totalMs=//p' "$S/${n}_${mode}/run_metadata.properties" 2>/dev/null) ms, carga máx. $ml, limpia=$ok"
}

for m in $MODES; do run_one "$m"; done
extra=0
for m in mono dist1 dist2; do
  case " $MODES " in *" $m "*) ;; *) continue;; esac
  while [ "$(clean_count "$m")" -lt "$REQUIRED" ] && [ "$extra" -lt "$EXTRA" ]; do
    log "$m tiene $(clean_count "$m") corridas limpias de $REQUIRED: se repite"
    run_one "$m"; extra=$((extra + 1))
  done
done
log "serie intercalada completa: limpias mono=$(clean_count mono) dist1=$(clean_count dist1) dist2=$(clean_count dist2)"
