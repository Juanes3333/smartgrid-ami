# Sensibilidad del criterio de criticidad (insumo para el issue #15)

**Este documento no elige un umbral.** El PDF pide identificar transformadores y circuitos críticos
"con fugas o hurtos continuos", pero no fija el umbral ni cuántos meses cuentan como "continuo"
(B4 en `docs/coordinacion/BLOCKERS_PERSONA2.md`). Aquí se muestra qué saldría crítico con cada
combinación, para que el equipo o el profesor decidan con datos.

- **Datos:** resultados reales del año 2025 en 205m05 (`resultados/r7/anual_2025/transformer_monthly.csv`
  y `circuit_monthly.csv`): 80 transformadores, 4 circuitos y 12 meses.
- **Regla:** es la misma de `CriticalityClassifier`. Una entidad es crítica si su racha máxima de meses
  calendario consecutivos con % mensual **>** umbral es ≥ N meses.
- **Reproducción:** `python -I scripts/r7/sensibilidad_criticidad.py resultados/r7/anual_2025 resultados/r7/anual_2025/sensibilidad_criticidad.csv`.
  La tabla completa (16 umbrales × 5 valores de N × 2 niveles, con los ids) está en ese CSV.

## 1. Transformadores

Cantidad de transformadores críticos (de 80):

| Umbral % \ N meses | 1 | 2 | 3 | 6 | 12 |
|---|---|---|---|---|---|
| 3,5 | 23 | — | — | — | 18 |
| 3,64 | 7 | — | — | — | 1 |
| 4 a 16,71 (cualquier valor) | **5** | **5** | **5** | **4** | **0** |
| 18 | 4 | — | — | — | 0 |
| 20 | 2 | — | — | — | 0 |
| 25 | 1 | — | — | — | 0 |

"—" significa que esa combinación está en el CSV pero no se repite aquí.

**Los 5 transformadores** que salen con cualquier umbral entre 4 % y 16,71 %:

| Transformador | Circuito | Meses con % > 10 | Desde |
|---|---|---|---|
| T-412 | MT-04 | 11 | febrero |
| T-102 | MT-01 | 10 | marzo |
| T-308 | MT-03 | 9 | abril |
| T-115 | MT-01 | 7 | junio |
| T-205 | MT-02 | 5 | agosto |

Hechos observados:
- Los meses "normales" (918 transformador-meses: los 75 restantes todo el año, más los meses previos al hurto de los 5) están entre 3,0111 % y 3,6422 %. Los meses altos van de 16,7101 % a 25,2392 %. **No hay ningún transformador-mes en el intervalo (3,6422 %; 16,7101 %)**, así que cualquier umbral en [3,6422; 16,7101) da la misma clasificación.
- Con umbral exactamente 3,64 salen 7 en vez de 5: T-104 y T-117 tienen meses en 3,6401–3,6422 %, que al redondear a dos decimales se ven como 3,64.
- En los 5 casos, el % alto empieza en un mes y **sigue sin interrupción hasta diciembre**. Esto coincide con la idea de "hurto continuo" del PDF. Suman 42 transformador-meses altos (11 + 10 + 9 + 7 + 5), las mismas cifras de `docs/informe/SECCIONES_PERSONA2.md`.
- **N = 12 no detecta a ninguno**, porque ningún hurto dura todo el año.
- Con N = 6 se pierde T-205, que solo tiene 5 meses altos (agosto a diciembre).
- Con N entre 1 y 5 salen los 5.

## 2. Circuitos

% mensual por circuito:

| Circuito | Antes del salto | Mes del salto | Después del salto |
|---|---|---|---|
| MT-01 | 3,33 (ene–feb) | marzo → 4,28–4,29; junio → 5,29–5,33 | 5,29–5,33 |
| MT-02 | 3,35 (ene–jul) | agosto | 4,10–4,11 |
| MT-03 | 3,27 (ene–mar) | abril | 4,13–4,14 |
| MT-04 | 3,36 (ene) | febrero | 4,11–4,13 |

Hechos observados:
- Cada salto coincide con el mes en que empieza un transformador crítico de ese circuito. MT-01 tiene dos saltos porque tiene dos transformadores críticos, T-102 y T-115.
- En el circuito el hurto **se diluye**: el máximo es 5,33 %. Por eso un umbral pensado para transformadores (≥ 4 %, como los de §1) da resultados muy distintos en circuitos:

| Umbral % \ N meses | 1 | 6 | 12 |
|---|---|---|---|
| 3,5 o 4 | 4 | 3 | 0 |
| 5 | 1 (MT-01) | 1 | 0 |
| ≥ 5,33 | 0 | 0 | 0 |

- **Opciones que tendría que decidir el equipo** (ninguna está aplicada):
  1. Usar umbrales distintos para transformador y circuito.
  2. Declarar crítico un circuito si contiene al menos un transformador crítico.
  3. Usar un criterio de cambio frente a la línea base del propio circuito, en lugar de un % absoluto.

  La configuración actual solo permite la primera sin cambiar código, porque `criticality.thresholdPct` hoy es uno solo para ambos niveles. Las otras dos requerirían código nuevo.

## 3. Qué se necesita del equipo

1. **Umbral % para transformadores.** Con este dataset, cualquier valor en [3,6422; 16,7101) da los mismos 5.
2. **N** (meses consecutivos para "continuo").
3. **Criterio para circuitos** (opciones del §2).

Con esos valores se configura `criticality.thresholdPct` y `criticality.minConsecutiveMonths` y se regeneran
los resúmenes, sin tocar el cálculo (B4).
