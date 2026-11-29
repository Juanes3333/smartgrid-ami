#!/usr/bin/env bash
# =============================================================================
# Resume la serie QAW-06 producida por run_qaw06_series.sh (en 205m05).
# Por corrida: tiempo total, CPU del proceso, heap pico, RSS máximo, carga
# antes de empezar, carga máxima registrada mientras corría (<corrida>.carga.txt),
# si fue "limpia" (esa carga nunca llegó a CLEAN_MAX_LOAD, def. 6: criterio
# técnico provisional; la corrida sola llega a ~3-4) y si sus 4 CSV de resultados son idénticos (cmp) a los de
# la corrida de control. Al final, mediana, mínimo y máximo por modo, calculados
# SOLO con las corridas limpias (las contaminadas quedan listadas aparte).
#
# Uso: bash summarize_qaw06.sh [carpeta_serie] [carpeta_control]
# =============================================================================
set -euo pipefail
SERIE="${1:-qaw06}"; CTRL="${2:-}"; CLEAN_MAX_LOAD="${CLEAN_MAX_LOAD:-6}"
# Control por defecto: la primera corrida secuencial terminada (las franjas
# saltadas dejan huecos en la numeración, así que puede no existir 1_seq).
if [ -z "$CTRL" ]; then
  CTRL=$(ls -d "$SERIE"/*_seq 2>/dev/null | sort -t/ -k2 -n | while read -r c; do [ -f "$c/run_metadata.properties" ] && { echo "$c"; break; }; done || true)
fi
echo "control: ${CTRL:-ninguno}; corrida limpia = carga máx. durante < $CLEAN_MAX_LOAD"
FILES="transformer_monthly.csv circuit_monthly.csv transformer_summary.csv circuit_summary.csv"

prop() { sed -n "s/^$2=//p" "$1/run_metadata.properties" | head -1; }

{
  echo "corrida,modo,total_s,cpu_s,heap_pico_MB,rss_max_MB,carga_1min_antes,carga_max_durante,limpia,identico_al_control"
  for d in $(ls -d "$SERIE"/*_*/ 2>/dev/null | sed 's|/$||' | sort -t/ -k2 -n); do
    [ -f "$d/run_metadata.properties" ] || continue
    name=$(basename "$d"); mode="${name#*_}"
    total=$(prop "$d" time.totalMs); cpu=$(prop "$d" resources.processCpuMs); heap=$(prop "$d" resources.peakHeapUsedBytes)
    log=$(ls "$d"/r7_run_*.log "$d"/r7_dist_*.log 2>/dev/null | head -1 || true)
    rss=""; load=""
    if [ -n "$log" ]; then
      rss=$(sed -n 's/.*Maximum resident set size (kbytes): //p' "$log" | head -1)
      load=$(sed -n 's/.*carga antes:.*load average: \([0-9.,]*\),.*/\1/p' "$log" | head -1 | tr ',' '.')
    fi
    cmax=""
    if [ -f "$d.carga.txt" ]; then cmax=$(awk '{if (m == "" || $2 + 0 > m + 0) m = $2} END{print m}' "$d.carga.txt"); fi
    same="si"
    for f in $FILES; do cmp -s "$d/$f" "$CTRL/$f" || same="NO"; done
    awk -v n="$name" -v m="$mode" -v t="$total" -v c="$cpu" -v h="$heap" -v r="$rss" -v l="$load" \
        -v x="$cmax" -v lim="$CLEAN_MAX_LOAD" -v s="$same" 'BEGIN{
      clean = (x == "" ? "sin_registro" : (x + 0 < lim + 0 ? "si" : "NO"))
      printf "%s,%s,%.1f,%.1f,%.0f,%s,%s,%s,%s,%s\n", n, m, t/1000, c/1000, h/1048576,
             (r == "" ? "" : sprintf("%.0f", r/1024)), l, x, clean, s }'
  done
} | tee "$SERIE/resumen_corridas.csv"

echo
{
  echo "modo,corridas_limpias,mediana_total_s,min_total_s,max_total_s,corridas_descartadas"
  tail -n +2 "$SERIE/resumen_corridas.csv" | awk -F, '
    { seen[$2] = 1; if ($9 == "si") t[$2] = t[$2] " " $3; else bad[$2] = bad[$2] " " $1 }
    END {
      for (m in seen) {
        n = (m in t) ? split(substr(t[m], 2), a, " ") : 0
        for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++) if (a[j] + 0 < a[i] + 0) { x = a[i]; a[i] = a[j]; a[j] = x }
        if (n == 0) { printf "%s,0,,,,%s\n", m, substr(bad[m], 2); continue }
        med = (n % 2) ? a[(n + 1) / 2] : (a[n / 2] + a[n / 2 + 1]) / 2
        printf "%s,%d,%.1f,%.1f,%.1f,%s\n", m, n, med, a[1], a[n], substr(bad[m], 2)
      }
    }'
} | tee "$SERIE/resumen_modos.csv"
