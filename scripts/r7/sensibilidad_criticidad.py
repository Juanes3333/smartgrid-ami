"""Sensibilidad del criterio de criticidad R7 (issue #15). NO elige un umbral.

Para cada combinación (umbral % de pérdidas, meses consecutivos mínimos) cuenta
cuántos transformadores y circuitos serían críticos con la misma regla de
CriticalityClassifier: racha máxima de meses calendario consecutivos con
% mensual > umbral, y crítico si la racha >= meses mínimos.

Uso: python -I sensibilidad_criticidad.py <carpeta_resultados> <salida.csv>
Lee transformer_monthly.csv y circuit_monthly.csv (salida del CLI de R7).
"""
import csv
import sys
from collections import defaultdict

THRESHOLDS = [3, 3.5, 3.64, 4, 5, 5.33, 6, 8, 10, 12, 15, 16.71, 18, 20, 22, 25]
MIN_MONTHS = [1, 2, 3, 6, 12]


def month_index(ym):
    y, m = ym.split("-")
    return int(y) * 12 + int(m) - 1


def load(path):
    series = defaultdict(dict)
    with open(path, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            if row["loss_pct"]:
                series[row["entity_id"]][month_index(row["month"])] = float(row["loss_pct"])
    return series


def max_streak(months, threshold):
    best = run = 0
    prev = None
    for mi in sorted(months):
        if months[mi] > threshold:
            run = run + 1 if prev is not None and mi == prev + 1 and months[prev] > threshold else 1
            best = max(best, run)
        else:
            run = 0
        prev = mi
    return best


def main(folder, out):
    levels = {
        "TRANSFORMER": load(f"{folder}/transformer_monthly.csv"),
        "CIRCUIT": load(f"{folder}/circuit_monthly.csv"),
    }
    with open(out, "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["nivel", "umbral_pct", "meses_consecutivos_min", "entidades", "criticas", "ids_criticos"])
        for level, series in levels.items():
            for t in THRESHOLDS:
                for k in MIN_MONTHS:
                    crit = sorted(e for e, months in series.items() if max_streak(months, t) >= k)
                    w.writerow([level, t, k, len(series), len(crit), " ".join(crit)])


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
