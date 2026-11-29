#!/usr/bin/env bash
# =============================================================================
# Serie de corridas QAW-06 del histórico R7 en 205m05, repartida en franjas
# horarias (p. ej. de madrugada). En cada franja corre un par: secuencial y
# partida por mes, alternando el orden entre franjas. Las corridas van siempre
# una tras otra (nunca en paralelo) con run_r7_remote.sh (nice/ionice), y solo
# empiezan si el servidor está descargado, para no afectar a otros usuarios ni
# contaminar las mediciones.
#
# Uso (en 205m05, en la carpeta de trabajo, NO dentro del dataset):
#   SLOTS="01:00 02:00 03:00 04:00" SERIE_DIR=qaw06_madrugada \
#   setsid nohup bash run_qaw06_series.sh analitica-r7.jar r7-205m05.properties \
#         > qaw06_madrugada/serie.out 2>&1 < /dev/null &
# Variables opcionales:
#   SLOTS       horas HH:MM de inicio de cada franja (def.: una franja inmediata)
#   PAIR        modos de cada franja (def. "seq month"; se invierte en franjas pares)
#               "mono" = análisis R7 dentro del monolito (MonolithMain r7); requiere
#               MONO_CP=monolito-base.jar:analitica-r7.jar
#               "dist1", "dist2", ... = distribuido con 1, 2, ... workers por RabbitMQ;
#               requiere DIST_DIR (jar + lib/) y AMI_RABBIT_* en el entorno
#   MAX_LOAD    carga de 1 min máxima para empezar una corrida (def. 3)
#   SLOT_WAIT_S espera máxima por carga antes de cada corrida; si se supera,
#               se salta el resto de la franja (def. 2400 = 40 min)
#   END_AT      hora HH:MM después de la cual no se empieza ninguna franja
#   TARGET_OK   detenerse al completar este número de pares limpios (def. 0 = no)
#   CLEAN_MAX_LOAD un par es limpio si la carga de 1 min registrada durante sus
#               corridas nunca llega a este valor (def. 6). Criterio técnico
#               provisional: la propia corrida, sola en el servidor, llega a ~3-4
#               (medido en 205m05 el 2026-11-29); 6 deja ~2 núcleos de margen.
#   FORCE_AT    hora HH:MM desde la cual, si aún hay menos de REQUIRED pares
#               limpios, las corridas empiezan sin esperar a que baje la carga
#               (siguen con nice/ionice y quedan marcadas si salen contaminadas)
#   REQUIRED    pares limpios mínimos que exige QAW-06 (def. 3)
#   SERIE_DIR   carpeta de la serie (def. qaw06)
# Cada corrida escribe en <SERIE_DIR>/<n>_<modo>/, deja su log junto a ella y
# registra la carga cada 30 s mientras corre (<n>_<modo>.carga.txt).
# =============================================================================
set -euo pipefail
JAR="$1"; BASE_CFG="$2"
SLOTS="${SLOTS:-now}"; PAIR="${PAIR:-seq month}"
MAX_LOAD="${MAX_LOAD:-3}"; SLOT_WAIT_S="${SLOT_WAIT_S:-2400}"
S="${SERIE_DIR:-qaw06}"
END_AT="${END_AT:-}"; TARGET_OK="${TARGET_OK:-0}"; CLEAN_MAX_LOAD="${CLEAN_MAX_LOAD:-6}"
HERE="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "$S"; S_ABS="$(cd "$S" && pwd)"

load1() { cut -d' ' -f1 /proc/loadavg; }
log() { echo "[$(date -Is)] $*"; }

# Espera a la hora HH:MM; si ya pasó hoy (por ejemplo porque la franja anterior
# se alargó) y fue hace menos de 12 h, empieza de inmediato.
wait_until() {
  [ "$1" = "now" ] && return 0
  local t now; t=$(date -d "$1" +%s); now=$(date +%s)
  if [ "$t" -le "$now" ]; then
    [ $((now - t)) -lt 43200 ] && return 0
    t=$(date -d "tomorrow $1" +%s)
  fi
  log "esperando hasta $(date -d "@$t" -Is)"
  sleep $((t - now))
}

# Carga máxima registrada durante una corrida (vacío si no hay registro).
max_load() { if [ -f "$1" ]; then awk '{if (m == "" || $2 + 0 > m + 0) m = $2} END{print m}' "$1"; fi; }

# Próxima ocurrencia de HH:MM como epoch (vacío si no se dio la hora).
next_ts() {
  [ -z "$1" ] && return 0
  local t; t=$(date -d "$1" +%s)
  [ "$t" -le "$(date +%s)" ] && t=$(date -d "tomorrow $1" +%s)
  echo "$t"
}
end_ts=$(next_ts "$END_AT"); force_ts=$(next_ts "${FORCE_AT:-}"); REQUIRED="${REQUIRED:-3}"

# La numeración sigue desde la última corrida existente (permite relanzar).
n=$(ls -d "$S"/[0-9]*_* 2>/dev/null | sed 's|.*/||; s|_.*||' | sort -n | tail -1 || true); n=${n:-0}
# Modos distN: el stack de contenedores (broker y BD histórica) vive lo que dura la serie. Si no se dan
# credenciales, se generan al azar solo en memoria de este proceso y el stack se borra al terminar.
case " $PAIR " in *" dist"*)
  : "${DIST_DIR:?DIST_DIR requerido para los modos dist}"
  export AMI_RABBIT_USER="${AMI_RABBIT_USER:-ami_r7}"
  export AMI_RABBIT_PASSWORD="${AMI_RABBIT_PASSWORD:-$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')}"
  export AMI_HISTDB_PASSWORD="${AMI_HISTDB_PASSWORD:-$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')}"
  export R7_WORKDIR="${R7_WORKDIR:-$(pwd)}"
  stack_down() { DIST_DIR="$DIST_DIR" bash "$HERE/r7_stack.sh" down >/dev/null 2>&1 || true; log "stack ami-r7 detenido"; }
  stack_up() { DIST_DIR="$DIST_DIR" bash "$HERE/r7_stack.sh" up 2>&1 | while read -r l; do log "$l"; done; }
  trap stack_down EXIT
  STACK=1;;
esac
slot=0; pairs=0; ok=0
for at in $SLOTS; do
  slot=$((slot + 1))
  if [ "$TARGET_OK" -gt 0 ] && [ "$ok" -ge "$TARGET_OK" ]; then log "ya hay $ok pares limpios (meta $TARGET_OK); no se corren más"; break; fi
  modes="$PAIR"
  [ $((pairs % 2)) -eq 1 ] && modes=$(echo "$PAIR" | awk '{for (i = NF; i > 0; i--) printf "%s%s", $i, (i > 1 ? " " : "")}')
  wait_until "$at"
  if [ -n "$end_ts" ] && [ "$(date +%s)" -ge "$end_ts" ]; then log "son más de las $END_AT; no se empiezan más franjas"; break; fi
  log "franja $slot ($at): $modes"
  slot_start=$(date +%s); skip=0; slot_dirs=""; force=0
  if [ -n "$force_ts" ] && [ "$slot_start" -ge "$force_ts" ] && [ "$ok" -lt "$REQUIRED" ]; then
    force=1; log "franja $slot: solo hay $ok de $REQUIRED pares limpios; se corre sin esperar a que baje la carga"
  fi
  for mode in $modes; do
    n=$((n + 1))
    dir="$S/${n}_${mode}"
    if [ "$skip" -eq 1 ]; then log "corrida $n ($mode) omitida: franja $slot saltada"; continue; fi
    if [ -f "$dir/run_metadata.properties" ]; then log "$dir ya existe, se omite"; continue; fi
    wait_start=$(date +%s)
    while [ "$force" -eq 0 ] && awk -v l="$(load1)" -v m="$MAX_LOAD" 'BEGIN{exit !(l >= m)}'; do
      if [ $(( $(date +%s) - wait_start )) -ge "$SLOT_WAIT_S" ]; then
        log "carga $(load1) >= $MAX_LOAD durante más de ${SLOT_WAIT_S}s; se salta la franja $slot"
        skip=1; break
      fi
      sleep 60
    done
    if [ "$skip" -eq 1 ]; then log "corrida $n ($mode) omitida: franja $slot saltada"; continue; fi
    log "corrida $n ($mode), carga 1 min = $(load1)"
    cfg="$S/${n}_${mode}.properties"
    # Ruta absoluta: el CLI resuelve las rutas relativas desde la carpeta del .properties.
    sed "s|^output.dir=.*|output.dir=$S_ABS/${n}_${mode}|" "$BASE_CFG" > "$cfg"
    arg=""; jar="$JAR"
    [ "$mode" = "month" ] && arg="--partition=month"
    [ "$mode" = "mono" ] && { arg="--monolith"; jar="${MONO_CP:?MONO_CP=monolito.jar:analitica-r7.jar requerido para el modo mono}"; }
    runner="run_r7_remote.sh"
    case "$mode" in dist[0-9]*)
      runner="run_r7_distributed_remote.sh"; jar="${DIST_DIR:?DIST_DIR=carpeta del distribuido requerida para el modo $mode}"
      arg="${mode#dist}"
      [ "${STACK_UP:-0}" = 1 ] || { stack_up || log "no se pudo levantar el stack ami-r7"; STACK_UP=1; };;
    esac
    ps -eo user,pcpu,pmem,etime,comm --sort=-pcpu | head -6 > "$S/${n}_${mode}.procesos_antes.txt" || true
    ( while true; do echo "$(date +%T) $(cut -d' ' -f1-3 /proc/loadavg)"; sleep 30; done ) > "$S/${n}_${mode}.carga.txt" &
    mon=$!
    if [ "$runner" = "run_r7_remote.sh" ]; then
      bash "$HERE/run_r7_remote.sh" "$jar" "$cfg" 4g $arg > "$S/${n}_${mode}.out" 2>&1 || true
    else
      bash "$HERE/$runner" "$jar" "$cfg" "$arg" 4g > "$S/${n}_${mode}.out" 2>&1 || true
    fi
    kill "$mon" 2>/dev/null || true
    rlog=$(sed -n 's/^Log: //p' "$S/${n}_${mode}.out" | tail -1)
    [ -n "$rlog" ] && [ -f "$rlog" ] && [ -d "$dir" ] && mv "$rlog" "$dir/"
    slot_dirs="$slot_dirs $dir"
    log "corrida $n terminada (carga máx. durante: $(max_load "$S/${n}_${mode}.carga.txt"))"
  done
  # Par completo y limpio: todas sus corridas terminaron y la carga nunca llegó a CLEAN_MAX_LOAD.
  if [ "$skip" -eq 0 ] && [ -n "$slot_dirs" ]; then
    pairs=$((pairs + 1)); clean=1
    for d in $slot_dirs; do
      m=$(max_load "$d.carga.txt")
      [ -f "$d/run_metadata.properties" ] || clean=0
      [ -n "$m" ] && awk -v l="$m" -v c="$CLEAN_MAX_LOAD" 'BEGIN{exit !(l >= c)}' && clean=0
    done
    [ "$clean" -eq 1 ] && ok=$((ok + 1))
    log "franja $slot: par $( [ "$clean" -eq 1 ] && echo limpio || echo CONTAMINADO ); pares limpios = $ok"
  fi
done
log "serie completa"
