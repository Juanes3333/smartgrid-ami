# Análisis del dataset anual (R7) — Persona 2

> **Estado: INSPECCIONADO en 205m05 el 2026-11-25** (usuario `swarch`, vía ZeroTier).
> La inspección fue de solo lectura: muestras con `head`/`tail` y una pasada completa con el
> analizador R7. Nada se copió fuera del servidor.

## 1. Ubicación y archivos

`/home/swarch/ingesoft_iv_proyecto_final_datos/dataset_anual_completo/`

| Archivo | Tamaño | Filas (sin encabezado) | Contenido |
|---|---|---|---|
| `telemetria_ami_piloto.csv` | 47 345 864 645 B (44,1 GiB) | ver §6 | Lecturas cada 30 s de smart meters y macromedidores, todo 2025 |
| `medidores.csv` | 30 KB | 640 | Medidor inteligente → transformador |
| `transformadores.csv` | 5,4 KB | 80 | Transformador → circuito, macromedidor |
| `circuitos.csv` | 419 B | 4 | Circuitos MT-01…MT-04 |
| `balance_mensual_referencia.csv` | 88 KB | 960 (80 × 12) | **Balance de referencia** con %pérdidas y clasificación |
| `eventos_cuadrillas.csv` | 880 B | 7 | Reportes de campo (fraude, fallas) |
| `s` | 8 KB | — | Copia de `transformadores.csv` alineada por espacios, creada el 10-nov (probablemente una salida accidental de alguien). **No se usa.** |

Formato común: CSV, separador `,`, encabezado, ASCII/UTF-8, fin de línea `\n`, sin comillas.

## 2. Diccionario de datos

### telemetria_ami_piloto.csv
| Columna | Tipo | Unidad | Ejemplo | Uso en R7 |
|---|---|---|---|---|
| `meter_id` | texto | — | `SM-0001`, `MACRO-T-420` | Id del dispositivo (smart meter o macromedidor) |
| `transformer_id` | texto | — | `T-101` | No se usa: la topología oficial viene de los CSV |
| `timestamp` | `yyyy-MM-dd HH:mm:ss`, **sin zona** | — | `2025-01-01 00:00:30` | Se interpreta literalmente (`time.zone=UTC`, sin conversión) |
| `voltaje_rms` | decimal | V | `122.9` | No se usa en R7 |
| `potencia_activa_kw` | decimal | kW | `0.818` | No se usa en R7 |
| `energia_acumulada_kwh` | decimal (2 decimales) | **kWh** | `4411.12` | **Contador acumulado** → energía = diferencias |
| `codigo_evento` | texto | — | `NORMAL` | No se usa en R7 (es de tiempo real) |

Es la estructura R12 del PDF con los nombres en español.

### medidores.csv
`meter_id, transformer_id, tipo_usuario (Residencial/Comercial/Industrial), latitud, longitud, estrato`

### transformadores.csv
`transformer_id, circuit_id, macromedidor_id, capacidad_kva, latitud, longitud, barrio`. Hay un macromedidor por transformador (`MACRO-T-101`, …) y ningún id repetido.

### circuitos.csv
`circuit_id, nombre, subestacion_id, zona, tension_nominal_kv`. Son 4 circuitos de 13,2 kV en la subestación `SUB-MUNICIPAL-01`.

### balance_mensual_referencia.csv
`mes (1–12), nombre_mes, circuit_id, transformer_id, energia_inyectada_kwh, energia_registrada_medidores_kwh, perdidas_totales_kwh, porcentaje_perdidas, clasificacion_analitica`

### eventos_cuadrillas.csv
`id_reporte, fecha_hora, tecnico_id, transformer_id, meter_id, tipo_evento, prioridad, estado_atencion`. Un registro usa `MACRO-T101`, sin el guion que lleva el id de la topología (`MACRO-T-101`).

## 3. Relaciones verificadas

- Hay 4 circuitos, 80 transformadores (20 por circuito) con 1 macromedidor cada uno, y 640 smart meters (8 por transformador).
- La telemetría contiene **los 720 dispositivos**, macromedidores incluidos, en el mismo archivo.
- **Orden del archivo:** bloques por **mes**; dentro de cada mes, por **dispositivo**; dentro del dispositivo, por **tiempo**. Una muestra de 2,1 M filas tenía 24 dispositivos, todos de enero. Así, las lecturas de cada dispositivo quedan en orden cronológico a lo largo del archivo, que es lo que necesita el streaming. La corrida completa lo confirma con `OUT_OF_ORDER` (ver §6).

## 4. Semántica y reglas aplicadas

- `energia_acumulada_kwh` crece de forma monótona (4411.12 → 4411.13 → …), así que el modo es `CUMULATIVE` y la energía del periodo es la diferencia entre lecturas consecutivas.
- La resolución es de 0,01 kWh. En 30 s, un medidor residencial avanza de 0 a 0,01 kWh.
- El muestreo nominal es de 30 s, es decir 2 880 lecturas por dispositivo y día. Los huecos mayores a 5 min se reportan como `LONG_GAP`.
- El mes es el mes calendario del timestamp tal como viene escrito.

## 5. Referencia de clasificación (`balance_mensual_referencia.csv`)

| Clasificación | Meses | % mín | % máx |
|---|---|---|---|
| NORMAL (Pérdidas técnicas operativas) | 918 | 3,01 | 3,64 |
| ALTO RIESGO (Pérdidas no técnicas / Fraude severo) | 42 | 16,71 | 25,24 |

Los transformadores en ALTO RIESGO, con el mes en que empieza la pérdida, coinciden con `eventos_cuadrillas.csv`:

| Transformador | Circuito | Meses en ALTO RIESGO | % aprox. | Reporte de cuadrilla |
|---|---|---|---|---|
| T-412 | MT-04 | feb–dic (11) | ~19 % | REP-2025-0211 (18-feb) |
| T-102 | MT-01 | mar–dic (10) | ~22 % | REP-2025-0322 (20-mar) |
| T-308 | MT-03 | abr–dic (9) | ~19,5 % | REP-2025-0415 (12-abr) |
| T-115 | MT-01 | jun–dic (7) | ~25 % | REP-2025-0605 (02-jun) |
| T-205 | MT-02 | ago–dic (5) | ~16,8 % | REP-2025-0814 (04-ago) |

**El archivo no indica el umbral.** Cualquier umbral entre 3,64 % y 16,71 % reproduce la clasificación
de la referencia. El valor oficial sigue pendiente (BLOCKERS B4).

## 6. Corrida anual completa y validación (2026-11-25, 205m05)

Salidas versionadas en `resultados/r7/anual_2025/`: CSV, `data_quality.txt`, `run_metadata.properties` y el log `full_run.out`.

**Ejecución** (implementación secuencial, un hilo; es la que corresponde al **monolito**):

| Métrica | Valor |
|---|---|
| Comando | `nice -n 10 ionice -c2 -n7 /usr/bin/time -v java -Xmx4g -jar analitica-r7.jar r7-205m05.properties` |
| Filas procesadas | 756 864 000 = 720 dispositivos × 365 días × 2 880 lecturas/día. **No falta ninguna lectura** |
| Bytes leídos | 47 345 864 645 |
| Tiempo total (pared) | **461,8 s (7 min 42 s)**, unos 1,64 M filas/s, unos 102 MB/s |
| CPU del proceso | 448,6 s (97 % de un núcleo) |
| Heap pico / RSS máx. | 328 MB / 397 MB |
| GC | 2 057 colecciones, 1,2 s |
| Carga del servidor antes | 0,12 (casi ocioso; Nexus y Jenkins en reposo) |

**Calidad de datos:** 0 anomalías en todas las categorías. No hubo filas inválidas, duplicados,
desorden, reinicios de contador, huecos mayores a 5 min ni dispositivos fuera de la topología. Ningún
transformador-mes tiene banderas.

**Validación contra `balance_mensual_referencia.csv`:** las 960 filas tienen par en R7.

| Comparación | Diferencia máxima |
|---|---|
| Energía de macromedidor | 0,51 kWh (relativa 0,0018 %) |
| Suma de medidores | 0,35 kWh |
| % de pérdidas | **0,0061 pp** (promedio 0,0025 pp). Las 960/960 filas difieren ≤ 0,01 pp |

Las pequeñas diferencias se explican por el intervalo de 30 s que cruza cada cambio de mes. R7 lo reparte
proporcionalmente entre los dos meses; la referencia probablemente usa la última lectura menos la primera
de cada mes. Esta explicación no está confirmada.

**Ranking anual de transformadores** (% anual = Σ pérdida / Σ macro):

| # | Transformador | Circuito | % anual | % mensual máx. |
|---|---|---|---|---|
| 1 | T-102 | MT-01 | 18,95 | 22,27 |
| 2 | T-412 | MT-04 | 17,63 | 19,22 |
| 3 | T-115 | MT-01 | 15,94 | 25,24 |
| 4 | T-308 | MT-03 | 15,48 | 19,69 |
| 5 | T-205 | MT-02 | 9,06 | 16,97 |
| 6 | T-104 | MT-01 | 3,64 | 3,64 |
| … | los 75 restantes | | 3,0–3,64 | |

Son los mismos 5 transformadores ALTO RIESGO de la referencia. T-205 aparece más abajo en el % anual
porque su pérdida empieza en agosto: el % anual diluye los fraudes que empiezan tarde. Para clasificar
conviene usar el % **mensual** con meses consecutivos (`CriticalityClassifier`).

**Circuitos** (% anual y % por mes):

| Circuito | % anual | ene | feb | mar | abr | may | jun | jul | ago | sep | oct | nov | dic |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| MT-01 | 4,73 | 3,33 | 3,33 | 4,29 | 4,28 | 4,29 | 5,31 | 5,29 | 5,32 | 5,29 | 5,29 | 5,33 | 5,29 |
| MT-04 | 4,05 | 3,36 | 4,11 | 4,12 | 4,11 | 4,12 | 4,12 | 4,11 | 4,12 | 4,11 | 4,11 | 4,13 | 4,11 |
| MT-03 | 3,92 | 3,27 | 3,27 | 3,27 | 4,13 | 4,13 | 4,14 | 4,13 | 4,14 | 4,13 | 4,13 | 4,14 | 4,13 |
| MT-02 | 3,67 | 3,35 | 3,35 | 3,35 | 3,35 | 3,35 | 3,35 | 3,35 | 4,11 | 4,10 | 4,10 | 4,11 | 4,10 |

En el circuito, el fraude de un solo transformador se diluye entre sus 20 transformadores: el salto es de
unas 0,8–1 pp por cada transformador fraudulento. Un umbral único sirve para transformadores, pero **no
para circuitos**. Esto se agrega a la decisión pendiente B4.

## 7. Servidor 205m05

Java 17.0.21 (OpenJDK) y Maven en `/usr/bin/mvn`; 8 núcleos; 31 GiB de RAM; 699 GB libres en `/`.
**Es una máquina compartida:** también ejecuta Nexus y Jenkins. Las corridas usan `nice`/`ionice`.
El área de trabajo de Persona 2 es `~/persona2_r7/` (jar, configuración, salidas y logs), fuera del dataset.
