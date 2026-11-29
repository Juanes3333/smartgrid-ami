#!/usr/bin/env bash
# =============================================================================
# Inspección del dataset anual R7 en 205m05 — SOLO LECTURA.
# No modifica, mueve ni copia el dataset. Lee muestras pequeñas (head/tail).
# Escribe el reporte en $HOME/r7_inspection_<fecha>.txt (fuera del dataset).
#
# Uso (en 205m05):
#   bash inspect_dataset.sh [DIR_DATASET]
# Si no se pasa DIR_DATASET se prueba ~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo
# y luego ~swarch/ingesoft_iv_proyecto_final_datos/dataset_anual_completo.
# =============================================================================
set -u

CANDIDATES=("${1:-}" "$HOME/ingesoft_iv_proyecto_final_datos/dataset_anual_completo"
            "$(eval echo ~swarch 2>/dev/null)/ingesoft_iv_proyecto_final_datos/dataset_anual_completo")
DATA=""
for c in "${CANDIDATES[@]}"; do
  if [ -n "$c" ] && [ -d "$c" ]; then DATA="$c"; break; fi
done
if [ -z "$DATA" ]; then
  echo "No se encontró el directorio del dataset. Pásalo como argumento." >&2
  exit 1
fi

OUT="$HOME/r7_inspection_$(date +%Y%m%d_%H%M%S).txt"
# Prioridad baja para no afectar a otros equipos que comparten la máquina.
NICE="nice -n 19"
command -v ionice >/dev/null 2>&1 && NICE="$NICE ionice -c3"

SAMPLE_LINES=8          # líneas mostradas por archivo
ORDER_LINES=20000       # líneas usadas para analizar orden/semántica en 1 archivo
MAX_FILES_DETAIL=15     # archivos de lecturas a detallar

section() { printf '\n==================== %s ====================\n' "$1"; }

{
section "CONTEXTO"
echo "fecha: $(date -Is)"; echo "host: $(hostname)"; echo "usuario: $(whoami)"; echo "dataset: $DATA"
echo "--- java / maven"; (java -version 2>&1; command -v mvn && mvn -v 2>&1 | head -3) || true
echo "--- CPU / memoria / carga"; nproc; free -h 2>/dev/null; uptime
echo "--- disco HOME"; df -h "$HOME" | tail -1
echo "--- permisos dataset"; ls -ld "$DATA"

section "TAMAÑO Y ESTRUCTURA"
$NICE du -sh "$DATA" 2>/dev/null
echo "--- directorios (profundidad 3)"; find "$DATA" -maxdepth 3 -type d | head -100
echo "--- número de archivos por extensión"
find "$DATA" -type f | sed -E 's/.*\.([^./]+)$/\1/' | sort | uniq -c | sort -rn | head -20
echo "--- total archivos: $(find "$DATA" -type f | wc -l)"
echo "--- 60 primeros archivos (tamaño, ruta)"
find "$DATA" -type f -printf '%s\t%p\n' | sort -k2 | head -60
echo "--- 20 archivos más grandes"
find "$DATA" -type f -printf '%s\t%p\n' | sort -rn | head -20
echo "--- 10 archivos más pequeños (posible topología)"
find "$DATA" -type f -printf '%s\t%p\n' | sort -n | head -10

section "ENCABEZADOS Y MUESTRAS"
# Agrupa por encabezado para ver cuántos "tipos" de archivo existen.
echo "--- encabezados distintos (conteo de archivos con ese encabezado)"
find "$DATA" -type f \( -iname '*.csv' -o -iname '*.txt' -o -iname '*.tsv' \) -print0 \
  | xargs -0 -I{} sh -c 'head -1 "{}" | tr -d "\r"' | sort | uniq -c | sort -rn | head -20
for f in $(find "$DATA" -type f \( -iname '*.gz' -o -iname '*.zip' -o -iname '*.parquet' \) | head -5); do
  echo "--- archivo comprimido/binario: $f"; file "$f"
done

echo "--- muestras por archivo (los ${MAX_FILES_DETAIL} primeros y los más pequeños)"
{ find "$DATA" -type f -iname '*.csv' | sort | head -"$MAX_FILES_DETAIL";
  find "$DATA" -type f -iname '*.csv' -printf '%s\t%p\n' | sort -n | head -5 | cut -f2; } | sort -u | while read -r f; do
  echo; echo "### $f"
  echo "tamaño: $(stat -c %s "$f") bytes | tipo: $(file -b "$f")"
  echo "head:"; head -n "$SAMPLE_LINES" "$f"
  echo "tail:"; tail -n 3 "$f"
  # estimación de filas: tamaño / bytes promedio de las primeras 1000 líneas
  avg=$(head -n 1000 "$f" | wc -c); n=$(head -n 1000 "$f" | wc -l)
  [ "$n" -gt 0 ] && echo "filas estimadas: $(( $(stat -c %s "$f") * n / avg ))"
  echo "CR (\\r) presentes en head: $(head -n 50 "$f" | grep -c $'\r')"
done

section "ORDEN Y SEMÁNTICA (primer archivo grande)"
BIG=$(find "$DATA" -type f -iname '*.csv' -printf '%s\t%p\n' | sort -rn | head -1 | cut -f2)
echo "archivo: $BIG"
echo "encabezado: $(head -1 "$BIG")"
echo "--- primeras $ORDER_LINES líneas: valores distintos por columna (cardinalidad)"
head -n "$ORDER_LINES" "$BIG" | awk -F',' 'NR==1{for(i=1;i<=NF;i++)h[i]=$i; nf=NF; next}
  {for(i=1;i<=NF;i++) if(!seen[i,$i]++) c[i]++}
  END{for(i=1;i<=nf;i++) printf "%s: %d distintos\n", h[i], c[i]}'
echo "--- primeras $ORDER_LINES líneas: ¿agrupado por la 1a columna o intercalado?"
head -n "$ORDER_LINES" "$BIG" | awk -F',' 'NR>1{ if($1!=prev) changes++; prev=$1 } END{print "cambios de valor en columna 1:", changes+0}'
echo "--- serie de un mismo dispositivo (1a columna) dentro de las primeras $ORDER_LINES líneas"
FIRSTID=$(sed -n 2p "$BIG" | cut -d',' -f1)
echo "dispositivo: $FIRSTID"
head -n "$ORDER_LINES" "$BIG" | awk -F',' -v id="$FIRSTID" 'NR==1 || $1==id' | head -25
echo "(revisar manualmente: ¿la columna de energía crece monótonamente (acumulado) o fluctúa (intervalo)?)"

section "FIN"
echo "reporte: $OUT"
} > "$OUT" 2>&1

echo "Listo. Reporte en: $OUT"
echo "Cópialo a tu equipo con:  scp <usuario>@<host>:$OUT ."
