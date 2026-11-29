#!/usr/bin/env bash
# Compara transformer_monthly.csv (salida R7) con balance_mensual_referencia.csv (entregado con el dataset).
# Uso: bash compare_reference.sh <transformer_monthly.csv> <balance_mensual_referencia.csv>
set -euo pipefail
OURS="$1"; REF="$2"
awk -F, '
  FNR==NR { if (FNR>1) { split($4, ym, "-"); k=$2 "|" (ym[2]+0); macro[k]=$5; meters[k]=$6; loss[k]=$9; pct[k]=$10 } next }
  FNR==1 { next }
  {
    k=$4 "|" $1; n++
    if (!(k in pct)) { missing++; next }
    dm=macro[k]-$5;  if (dm<0) dm=-dm
    ds=meters[k]-$6; if (ds<0) ds=-ds
    dp=pct[k]-$8;    if (dp<0) dp=-dp
    rm = $5>0 ? dm/$5*100 : 0
    if (dm>maxdm) {maxdm=dm; kdm=k}
    if (rm>maxrm) maxrm=rm
    if (ds>maxds) {maxds=ds; kds=k}
    if (dp>maxdp) {maxdp=dp; kdp=k}
    sdp+=dp
    if (dp<=0.01) ok001++
    if (dp<=0.1)  ok01++
  }
  END {
    printf "filas referencia: %d | sin par en R7: %d\n", n, missing+0
    printf "max |dif| energía macro: %.4f kWh (%s), max dif relativa: %.5f %%\n", maxdm, kdm, maxrm
    printf "max |dif| suma medidores: %.4f kWh (%s)\n", maxds, kds
    printf "max |dif| %%pérdidas: %.4f pp (%s) | promedio: %.5f pp\n", maxdp, kdp, sdp/(n-missing)
    printf "filas con |dif %%| <= 0.01 pp: %d/%d | <= 0.1 pp: %d/%d\n", ok001, n-missing, ok01, n-missing
  }' "$OURS" "$REF"
