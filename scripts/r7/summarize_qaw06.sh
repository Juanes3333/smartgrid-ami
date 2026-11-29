#!/usr/bin/env bash
# =============================================================================
# Resume la serie QAW-06 producida por run_qaw06_series.sh (en 205m05).
# Por corrida: tiempo total, CPU del proceso, heap pico, RSS máximo, carga
# antes de empezar y si sus 4 CSV de resultados son idénticos (cmp) a los de
# la corrida de control (por defecto qaw06/1_seq), y la carga máxima registrada
# mientras corría (si existe <corrida>.carga.txt). Al final, mediana, mínimo y
# máximo por modo.
#
# Uso: bash summarize_qaw06.sh [carpeta_serie] [carpeta_control]
# =============================================================================
set -euo pipefail
SERIE="${1:-qaw06}"; CTRL="${2:-$SERIE/1_seq}"
FILES="transformer_monthly.csv circuit_monthly.csv transformer_summary.csv circuit_summary.csv"

prop() { sed -n "s/^$2=//p" "$1/run_metadata.properties" | head -1; }

printf "corrida,modo,total_s,cpu_s,heap_pico_MB,rss_max_MB,carga_1min_antes,carga_max_durante,identico_al_control\n"
for d in "$SERIE"/*_*/; do
  d="${d%/}"; [ -f "$d/run_metadata.properties" ] || continue
  name=$(basename "$d"); mode="${name#*_}"
  total=$(prop "$d" time.totalMs); cpu=$(prop "$d" resources.processCpuMs); heap=$(prop "$d" resources.peakHeapUsedBytes)
  log=$(ls "$d"/r7_run_*.log 2>/dev/null | head -1 || true)
  rss=""; load=""
  if [ -n "$log" ]; then
    rss=$(sed -n 's/.*Maximum resident set size (kbytes): //p' "$log" | head -1)
    load=$(sed -n 's/.*carga antes:.*load average: \([0-9.,]*\),.*/\1/p' "$log" | head -1 | tr ',' '.')
  fi
  cmax=""
  [ -f "$d.carga.txt" ] && cmax=$(awk 'BEGIN{m=""} {if (m == "" || $2 + 0 > m + 0) m = $2} END{print m}' "$d.carga.txt")
  same="si"
  for f in $FILES; do cmp -s "$d/$f" "$CTRL/$f" || same="NO"; done
  awk -v n="$name" -v m="$mode" -v t="$total" -v c="$cpu" -v h="$heap" -v r="$rss" -v l="$load" -v x="$cmax" -v s="$same" 'BEGIN{
    printf "%s,%s,%.1f,%.1f,%.0f,%s,%s,%s,%s\n", n, m, t/1000, c/1000, h/1048576, (r==""?"":sprintf("%.0f", r/1024)), l, x, s }'
done | tee "$SERIE/resumen_corridas.csv"

echo
echo "modo,corridas,mediana_total_s,min_total_s,max_total_s"
tail -n +1 "$SERIE/resumen_corridas.csv" | awk -F, '
  { t[$2] = t[$2] " " $3 }
  END {
    for (m in t) {
      n = split(substr(t[m], 2), a, " ")
      for (i = 1; i <= n; i++) for (j = i + 1; j <= n; j++) if (a[j] + 0 < a[i] + 0) { x = a[i]; a[i] = a[j]; a[j] = x }
      med = (n % 2) ? a[(n + 1) / 2] : (a[n / 2] + a[n / 2 + 1]) / 2
      printf "%s,%d,%.1f,%.1f,%.1f\n", m, n, med, a[1], a[n]
    }
  }' | tee "$SERIE/resumen_modos.csv"
