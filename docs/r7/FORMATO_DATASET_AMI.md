# Formato de los datagramas AMI (verificado en el dataset de 205m05)

Fuente: `telemetria_ami_piloto.csv` (47,3 GB, 756 864 000 filas, todo 2025), inspeccionado el
2026-11-25. Úsalo para que el **simulador** emita datos con la misma forma y los mismos IDs que el
dataset histórico. Así el monolito y el distribuido procesan los dos con el mismo código.

## 1. Campos (orden del CSV)

| # | Campo dataset | Campo R12 (PDF) | Tipo | Unidad | Ejemplo |
|---|---|---|---|---|---|
| 1 | `meter_id` | meter_id | texto | — | `SM-0001`, `MACRO-T-101` |
| 2 | `transformer_id` | transformer_id | texto | — | `T-101` |
| 3 | `timestamp` | timestamp | `yyyy-MM-dd HH:mm:ss`, **sin zona** | — | `2025-01-01 00:00:30` |
| 4 | `voltaje_rms` | voltage_rms | decimal (1 dec.) | V | `122.9` |
| 5 | `potencia_activa_kw` | active_power | decimal (3 dec.) | kW | `0.818` |
| 6 | `energia_acumulada_kwh` | cumulative_kwh | decimal (2 dec.) | kWh, **contador acumulado** | `4411.12` |
| 7 | `codigo_evento` | event_code | texto | — | `NORMAL` |

CSV con separador `,`, encabezado, sin comillas y fin de línea `\n`. Los archivos del dataset no se publican en este repositorio; están en 205m05.

> **Acordado con Persona 3 (2026-11-28):** el simulador emite los siete campos con los nombres originales
> del dataset (columna 2), para que tiempo real e histórico compartan el mismo parser.

## 2. Dispositivos e IDs (de `medidores.csv`, `transformadores.csv` y `circuitos.csv` del dataset)

| Tipo | Cantidad | Patrón de ID | Relación |
|---|---|---|---|
| Circuito | 4 | `MT-01` … `MT-04` | `circuitos.csv` |
| Transformador | 80 (20 por circuito) | `T-101…T-120`, `T-201…`, `T-301…`, `T-401…T-420` | `transformadores.csv` → `circuit_id` |
| Macromedidor | 80 (1 por transformador) | `MACRO-T-101` | `transformadores.csv` → `macromedidor_id` |
| Smart meter | 640 (8 por transformador) | `SM-0001` … `SM-0640` | `medidores.csv` → `transformer_id`, `tipo_usuario` |

`eventos_cuadrillas.csv` contiene 7 reportes de **terminales de campo**: técnico, transformador,
medidor, tipo de evento y estado. Un registro usa `MACRO-T101`, sin el guion del ID oficial `MACRO-T-101`.

## 3. Cadencia y valores típicos (para un simulador realista)

Cadencia: **1 lectura cada 30 s por dispositivo** (2 880 por día). El año completo tiene 720
dispositivos × 365 días × 2 880 lecturas, sin huecos.

Valores medidos en una muestra de 6 M filas (inicio y fin del archivo):

| Tipo | Voltaje V (mín / prom / máx) | Potencia kW (mín / prom / máx) | kWh por lectura de 30 s (prom.) |
|---|---|---|---|
| Residencial | 94 / 120 / 126 | 0,28 / 1,55 / 4,86 | 0,013 |
| Comercial | 94 / 120 / 126 | 0,48 / 4,40 / 12,27 | 0,037 |
| Industrial | 94 / **208** / 214 | 4,3 / 17,9 / 37,2 | 0,149 |
| Macromedidor | 116 / 120 / 124 | 9,2 / 35,6 / 66,4 | 0,296 |

- `energia_acumulada_kwh` **nunca disminuye** en el dataset (0 reinicios en 756 M filas). El simulador debe incrementarla con potencia × Δt.
- En operación normal, el macromedidor registra un **~3 % más** que la suma de sus 8 medidores (pérdidas técnicas).

## 4. Códigos de evento (conteo sobre el archivo completo)

| `codigo_evento` | Filas | Patrón observado |
|---|---|---|
| `NORMAL` | 756 825 555 | — |
| `VOLTAGE_SAG` | 38 400 | Solo smart meters: los 640, **5 por mes cada uno** (60 en el año), a horas aleatorias, con voltaje entre 94,0 y 104,0 V |
| `TAMPER_ALARM` | 45 | 3 medidores × 3 lecturas (primeros 90 s) el **día 1 del mes en que empieza un fraude**, en los 5 transformadores con pérdidas no técnicas (ver tabla) |

| Transformador | Medidores con TAMPER_ALARM | Inicio |
|---|---|---|
| T-412 | SM-0570, SM-0572, SM-0575 | 2025-02-01 |
| T-102 | SM-0010, SM-0012, SM-0015 | 2025-03-01 |
| T-308 | SM-0378, SM-0380, SM-0383 | 2025-04-01 |
| T-115 | SM-0114, SM-0116, SM-0119 | 2025-06-01 |
| T-205 | SM-0194, SM-0196, SM-0199 | 2025-08-01 |

Desde ese mes, esos transformadores pasan de unas pérdidas de ~3 % a **17–25 %**: los medidores
manipulados registran menos energía de la que consumen.

**El dataset NO contiene eventos de sobrecarga ni de Last Gasp.** El PDF (§2.4.3) exige que el
simulador dispare *caída de tensión, sobrecarga, Last Gasp y fraude/tamper*. Los dos últimos códigos
hay que definirlos en equipo, por ejemplo `OVERLOAD` y `LAST_GASP`. Yo no los invento.
