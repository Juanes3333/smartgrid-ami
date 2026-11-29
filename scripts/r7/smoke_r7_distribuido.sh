#!/usr/bin/env bash
# =============================================================================
# Prueba corta de punta a punta del R7 distribuido en 205m05 con contenedores:
# levanta el stack (broker + BD histórica), corre un análisis con N workers sobre
# la configuración dada (p. ej. un mes y pocas filas), consulta la API, compara los
# archivos con el análisis secuencial (mismo .properties) y baja el stack.
# Credenciales al azar, solo en memoria de este proceso.
#
# Uso (en ~/persona2_r7): bash smoke_r7_distribuido.sh <dist_dir> <config> <N> <jar_r7_secuencial>
# =============================================================================
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
DIST="$(cd "$1" && pwd)"; CFG="$(cd "$(dirname "$2")" && pwd)/$(basename "$2")"; N="$3"; SEQJAR="$4"
export AMI_RABBIT_USER=ami_r7
export AMI_RABBIT_PASSWORD="$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')"
export AMI_HISTDB_PASSWORD="$(head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f')"
export R7_WORKDIR="$(dirname "$CFG")"
trap 'DIST_DIR="$DIST" bash "$HERE/r7_stack.sh" down >/dev/null 2>&1; echo "stack abajo"' EXIT

echo "== stack"; DIST_DIR="$DIST" bash "$HERE/r7_stack.sh" up || exit 1
echo "== corrida distribuida ($N workers)"
(cd "$(dirname "$CFG")" && bash "$HERE/run_r7_distributed_remote.sh" "$DIST" "$CFG" "$N" > smoke_dist.out 2>&1); echo "rc=$?"
grep -E "solicitud|estado final|críticos" "$(dirname "$CFG")/smoke_dist.out" | cut -c1-300
OUT="$(sed -n 's/^output.dir=//p' "$CFG")"
echo "== balance guardado en PostgreSQL (monthly_balance)"
docker exec ami-r7-historical-db psql -U ami_r7 -d ami_r7 -Atc \
  "select level, count(*) from monthly_balance.balance group by level order by level; select count(*) from monthly_balance.entity_summary;"
echo "== secuencial con el mismo .properties"
SEQOUT="${OUT}_secuencial"
sed "s|^output.dir=.*|output.dir=$SEQOUT|" "$CFG" > "${CFG%.properties}_secuencial.properties"
java -jar "$SEQJAR" "${CFG%.properties}_secuencial.properties" > /dev/null 2>&1
for f in transformer_monthly.csv circuit_monthly.csv transformer_summary.csv circuit_summary.csv data_quality.txt; do
  cmp -s "$OUT/$f" "$SEQOUT/$f" && echo "igual $f" || echo "DISTINTO $f"
done
grep -E "^(time.totalMs|time.allResultsReceivedMs|run.entryPoint|distributed.workers|distributed.tasks|input.rows)=" "$OUT/run_metadata.properties"
