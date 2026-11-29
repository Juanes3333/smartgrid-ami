# Aportes de Persona 2 al informe (capítulo 5)

Texto para pegar en el DOCX del equipo (`Informe_Arquitectura_SmartGrid_AMI_v4.docx`), en las secciones que el informe asigna a Persona 2:

- §5.1, completa;
- la parte del histórico de §5.2;
- la parte de R7 de §5.4.

**Origen de las cifras.** Todas salen de ejecuciones reales en 205m05. Su evidencia está en `resultados/r7/`, y las fuentes están citadas en cada tabla.

**Marcadores.** Los marcadores ⟨PENDIENTE⟩ señalan lo que depende de mediciones o decisiones que aún no existen. **No deben reemplazarse con valores estimados.**

---

## 5.1. Dataset y procesamiento histórico

### Archivos y formato

El dataset anual está en la máquina 205m05 del laboratorio, en `~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo/`. Por indicación del profesor, se procesa en esa máquina y no se copia fuera de ella. Todos los archivos son CSV separados por comas, con encabezado, sin comillas y con fin de línea `\n`.

| Archivo | Tamaño | Filas | Contenido |
|---|---|---|---|
| `telemetria_ami_piloto.csv` | 47,3 GB (44,1 GiB) | 756 864 000 | Una lectura cada 30 s de cada smart meter y macromedidor, del 1 de enero al 31 de diciembre de 2025 |
| `medidores.csv` | 30 KB | 640 | Medidor inteligente → transformador, tipo de usuario, estrato y ubicación |
| `transformadores.csv` | 5,4 KB | 80 | Transformador → circuito y macromedidor; capacidad, ubicación y barrio |
| `circuitos.csv` | 419 B | 4 | Circuitos MT-01 a MT-04, de 13,2 kV, en la subestación SUB-MUNICIPAL-01 |
| `balance_mensual_referencia.csv` | 88 KB | 960 | Balance mensual de referencia por transformador, con su clasificación |
| `eventos_cuadrillas.csv` | 880 B | 7 | Reportes de campo de las cuadrillas |

La telemetría tiene los siete campos del datagrama R12, con nombres en español:

- `meter_id`;
- `transformer_id`;
- `timestamp`;
- `voltaje_rms` (V);
- `potencia_activa_kw` (kW);
- `energia_acumulada_kwh` (kWh);
- `codigo_evento`.

R7 usa tres de ellos: `meter_id`, `timestamp` y `energia_acumulada_kwh`. La topología oficial sale de los archivos de medidores y transformadores, no del `transformer_id` de cada lectura.

### Topología y período

- **Composición.** La red tiene 4 circuitos con 20 transformadores cada uno. Cada transformador tiene un macromedidor en cabecera y 8 smart meters. En total hay 720 dispositivos: 640 smart meters y 80 macromedidores.
- **Período.** Las lecturas van del 1 de enero al 31 de diciembre de 2025, cada 30 s: 720 dispositivos × 365 días × 2 880 lecturas por día = 756 864 000 filas. El conteo completo confirmó que **no falta ninguna lectura**.
- **Orden del archivo.** Está ordenado por mes; dentro de cada mes, por dispositivo; y dentro de cada dispositivo, por tiempo. Así, las lecturas de cada dispositivo aparecen en orden cronológico. Esto permite procesar el año en una sola pasada, sin cargar el archivo en memoria. También hace que cada mes ocupe un tramo contiguo del archivo, que es la base de la partición del distribuido.

### Limpieza y reglas de cálculo

`energia_acumulada_kwh` es un **contador acumulado**: crece de forma monótona, con resolución de 0,01 kWh. Por eso nunca se suman lecturas. La energía de un periodo es la diferencia entre lecturas consecutivas válidas del mismo dispositivo.

| Situación | Regla aplicada | Ocurrencias en el año real |
|---|---|---|
| Intervalo que cruza el cambio de mes | Su energía se reparte entre los dos meses en proporción al tiempo, interpolando el contador | 11 cambios de mes × 720 dispositivos |
| Primera lectura de un dispositivo | Solo fija la base; no aporta energía | 720 |
| Contador que disminuye (reinicio) | Se descarta ese intervalo, se reporta, y la lectura nueva pasa a ser la base | 0 |
| Lectura duplicada (mismo instante) | Se ignora si coincide; si no coincide, se conserva la primera. En ambos casos se reporta | 0 |
| Lectura fuera de orden | Se descarta y se reporta | 0 |
| Valor nulo, negativo, no numérico o fila mal formada | Se descarta y se reporta | 0 |
| Hueco mayor a 5 min entre lecturas | La diferencia del contador cubre el hueco, así que la energía se conserva; se reporta el hueco | 0 |
| Dispositivo fuera de la topología | No entra al balance; se reporta | 0 |
| Macromedidor sin datos en el mes | La pérdida y el porcentaje quedan vacíos, con su bandera; no se inventa valor | 0 |
| Macromedidor con energía 0 (denominador cero) | Se calcula la pérdida absoluta, pero el porcentaje queda vacío y marcado, nunca infinito ni NaN | 0 |
| Suma de medidores mayor que el macromedidor | La pérdida negativa se reporta con su bandera, sin atribuirle un significado físico | 0 |

**El dataset no tiene anomalías.** Todas las reglas de limpieza están implementadas y cubiertas por 38 pruebas unitarias con datos sintéticos, pero en el año real ninguna se activó.

Las fórmulas son las del enunciado:

- PérdidaMensual(Tk, mes) = E_Macromedidor(Tk, mes) − Σ_{m ∈ Medidores(Tk)} E_SmartMeter(m, mes)
- %Pérdidas(Tk, mes) = PérdidaMensual(Tk, mes) / E_Macromedidor(Tk, mes) × 100

El balance de un circuito es la suma de las energías de sus transformadores: el porcentaje se calcula sobre la suma y no como promedio de porcentajes. El dataset no trae un medidor de cabecera por circuito.

### Validación contra la referencia del profesor

Se compararon las 960 filas, transformador por mes, con `balance_mensual_referencia.csv`:

| Magnitud | Diferencia máxima |
|---|---|
| Energía del macromedidor | 0,51 kWh (0,0018 %) |
| Suma de los medidores | 0,35 kWh |
| % de pérdidas | 0,0061 pp (promedio 0,0025 pp). Las 960 filas quedan dentro de 0,01 pp |

Las diferencias vienen del intervalo de 30 s que cruza cada cambio de mes: R7 lo reparte entre los dos meses. La referencia probablemente toma la última lectura menos la primera de cada mes, pero no está confirmado.

### Resultados: balance anual y transformadores con mayores pérdidas

Totales de 2025:

- energía inyectada (macromedidores): 24 307 170,53 kWh;
- energía registrada (medidores): 23 312 618,14 kWh;
- pérdidas: 994 552,39 kWh, es decir **4,09 %**.

Los cinco transformadores con mayores pérdidas acumulan 236 349,80 kWh, el 23,8 % del total.

| # | Transformador | Circuito | % anual | % mensual máximo | Meses sobre 16 % | Inicio | Reporte de cuadrilla |
|---|---|---|---|---|---|---|---|
| 1 | T-102 | MT-01 | 18,95 | 22,27 | 10 (mar–dic) | marzo | REP-2025-0322 (20-mar) |
| 2 | T-412 | MT-04 | 17,63 | 19,22 | 11 (feb–dic) | febrero | REP-2025-0211 (18-feb) |
| 3 | T-115 | MT-01 | 15,94 | 25,24 | 7 (jun–dic) | junio | REP-2025-0605 (02-jun) |
| 4 | T-308 | MT-03 | 15,48 | 19,69 | 9 (abr–dic) | abril | REP-2025-0415 (12-abr) |
| 5 | T-205 | MT-02 | 9,06 | 16,97 | 5 (ago–dic) | agosto | REP-2025-0814 (04-ago) |
| 6–80 | los 75 restantes | | 3,01–3,64 | ≤ 3,64 | 0 | — | — |

Fuente: `resultados/r7/anual_2025/transformer_summary.csv` y `transformer_monthly.csv`. Las fechas de los reportes son de `eventos_cuadrillas.csv`.

**Separación de los porcentajes mensuales.** Los 960 valores mensuales se dividen en dos grupos sin solaparse:

- 918 transformador-mes están entre 3,01 % y 3,64 %. Esto es compatible con pérdidas técnicas.
- 42 están entre 16,71 % y 25,24 %, y corresponden a esos cinco transformadores.

La pérdida de cada uno empieza en el mes del reporte de cuadrilla y se mantiene hasta diciembre. Es decir, es **continua**, como describe el requisito.

**El % anual no basta para clasificar.** Diluye los fraudes que empiezan tarde: T-205 tiene 9,06 % anual, pero llega a 16,97 % en sus meses con fraude.

**Circuitos:**

| Circuito | % anual | % mensual máximo | Transformadores con fraude |
|---|---|---|---|
| MT-01 | 4,73 | 5,33 | T-102, T-115 |
| MT-04 | 4,05 | 4,13 | T-412 |
| MT-03 | 3,92 | 4,14 | T-308 |
| MT-02 | 3,67 | 4,11 | T-205 |

En el circuito el fraude se diluye entre 20 transformadores: cada transformador con fraude sube el % del circuito apenas entre 0,8 y 1 pp.

### Criterio de criticidad

⟨PENDIENTE: decisión del equipo o del profesor, issue #15⟩

El enunciado pide identificar automáticamente los transformadores y circuitos críticos, pero no fija un umbral. El analizador calcula siempre el ranking. Además, permite configurar el criterio sin cambiar el código:

- `criticality.thresholdPct`: porcentaje mensual mínimo;
- `criticality.minConsecutiveMonths`: número de meses consecutivos sobre ese porcentaje.

Datos para la decisión:

- **Transformadores.** Cualquier umbral entre 3,64 % y 16,71 % reproduce exactamente la clasificación de la referencia: 42 meses en ALTO RIESGO y 918 en NORMAL.
- **Circuitos.** Un umbral de ese rango no marcaría ningún circuito, porque el máximo mensual es 5,33 %. Hace falta un criterio aparte.

Al decidirlo, se completa esta subsección con el criterio elegido y la lista de críticos que resulte.

### Implementación

**Módulo y entrada.** El analizador está en `src/analitica-r7`, en Java 17, sin dependencias de ejecución. `EnergyLossAnalysisService` es la entrada para el monolito, que lo invoca directamente y de forma síncrona.

**Lectura.** Se lee el CSV en streaming, en una sola pasada, con un estado de tamaño fijo por dispositivo (720 entradas). La memoria no depende del tamaño del archivo: el heap pico fue de 328 MB para 47 GB de entrada.

**Partición por mes para el distribuido** (Coordinator-Worker):
- **Coordinador.** Ubica el tramo de bytes de cada mes con una búsqueda binaria sobre el archivo.
- **Worker.** Procesa un mes y devuelve la energía de ese mes, más la primera y la última lectura de cada dispositivo.
- **Agregador.** Descarta los resultados repetidos por identificador de tarea. Luego une las tareas en orden y calcula el intervalo que cruza cada frontera entre meses con las mismas reglas de la versión secuencial.

---

## 5.2. Protocolo experimental: procesamiento histórico (parte R7)

| Elemento | Valor |
|---|---|
| Máquina | 205m05: Intel Xeon E3-1240 v6, 3,70 GHz, 4 núcleos y 8 hilos; 31 GiB de RAM |
| Almacenamiento del dataset | Disco **mecánico** HGST HTS721010A9E630, 1 TB |
| Sistema operativo | Ubuntu 24.04.5 LTS, kernel 7.0.0 |
| Java | OpenJDK 17.0.21 (primera corrida secuencial: 17.0.21.0.3; las siguientes: 17.0.21.1, porque el servidor se actualizó). Cada `run_metadata.properties` registra su versión |
| Parámetros de la JVM | `-Xmx4g`, con el recolector por defecto |
| Prioridad | `nice -n 10` e `ionice -c2 -n7`, porque la máquina es compartida (también corre Nexus y Jenkins) |
| Medición | Tiempo total y de procesamiento, CPU del proceso y heap pico (`run_metadata.properties`); RSS máximo con `/usr/bin/time -v`; carga del servidor antes y después de cada corrida (`r7_run_*.log`) |
| Entrada | El mismo `telemetria_ami_piloto.csv` y la misma topología para todas las corridas. Configuración versionada en `src/analitica-r7/config/r7-205m05.properties` |
| Repeticiones | QAW-06 pide 3 por versión; se hicieron 4 limpias por versión (una de reserva). Se corrieron la madrugada del 2026-11-29, entre la 1:00 y las 2:36, en franjas cada 20 min. En cada franja corrió un par secuencial + partida por mes, con el orden alternado entre franjas y nunca dos corridas a la vez. Cada corrida empezó solo cuando la carga de 1 minuto del servidor era menor que 3 (`scripts/r7/run_qaw06_series.sh`) |
| Corrida limpia | Durante la corrida se registra la carga cada 30 s. Una corrida es limpia si la carga de 1 minuto nunca llegó a 4. Sola en el servidor, la propia corrida llega a una carga de 1,7–3,4. Es un criterio técnico provisional, y las corridas descartadas se reportan |
| Equivalencia de resultados | Se comparan con `cmp` los 4 CSV de cada corrida contra la corrida secuencial de control. La tolerancia de QAW-06 es de 0,01 kWh y 0,01 pp |
| Resumen | `scripts/r7/summarize_qaw06.sh`: mediana, mínimo y máximo por versión, solo con corridas limpias. Evidencia completa en `resultados/r7/qaw06_madrugada/` |

**Riesgo para la meta de QAW-06 (reducir 20 % la mediana).** La corrida secuencial ya lee el disco a unos 102 MB/s, con el 97 % de un núcleo ocupado.
- **Por qué es un riesgo.** Ese ritmo está cerca de lo que suele sostener un disco mecánico en lectura secuencial. Varios workers leyendo meses distintos del mismo disco obligan al cabezal a saltar entre zonas del archivo, así que pueden no acelerar o incluso hacer más lento el análisis.
- **Qué falta para concluir.** Solo se sabrá midiéndolo con el número de workers que se acuerde (issue #12). El resultado debe reportarse tal como salga, aunque no se cumpla la meta.

---

## 5.4. Resultados analíticos comparativos (parte R7)

### Coincidencia de resultados

| Comparación | Resultado |
|---|---|
| Secuencial vs. `balance_mensual_referencia.csv` (960 filas) | Máx. 0,51 kWh y 0,0061 pp; 960/960 dentro de 0,01 pp |
| Partido por mes (12 tareas) vs. secuencial | **Idéntico byte a byte** en los 4 CSV de resultados: 0 kWh y 0 pp de diferencia |
| Las 9 corridas de la serie del 2026-11-29 (5 secuenciales y 4 partidas por mes), entre sí y frente a `resultados/r7/anual_2025/` | **Idénticas byte a byte** (`cmp`), incluida la corrida descartada por carga |
| Distribuido con RabbitMQ vs. secuencial | ⟨PENDIENTE: issue #21⟩ |

### Tiempo y recursos

| Versión | Corridas | Mediana total | Mín.–máx. | CPU del proceso | Heap pico | RSS máx. |
|---|---|---|---|---|---|---|
Medianas de las corridas limpias (`resultados/r7/qaw06_madrugada/resumen_modos.csv`):

| Versión | Corridas limpias | Mediana total | Mín.–máx. | CPU del proceso (mediana) | Heap pico | RSS máx. (mediana) |
|---|---|---|---|---|---|---|
| Secuencial (lógica R7, un proceso) | 4 (3 exigidas + 1) | **480,4 s** (8 min 0 s) | 458,3–513,8 s | 445,1 s | 327–328 MB | 395 MB |
| Partido por mes, 12 tareas en serie en un proceso (no distribuido) | 4 (3 exigidas + 1) | **483,8 s** (8 min 4 s) | 454,5–509,9 s | 442,3 s | 331 MB | 403,5 MB |
| Monolito integrado (R7 dentro de `src/monolito-base`) | 0 de 3 | ⟨PENDIENTE: issue #19⟩ | | | | |
| Distribuido (N workers con RabbitMQ) | 0 de 3 | ⟨PENDIENTE: issue #21⟩ | | | | |

Corridas de la serie del 2026-11-29 (todas con Java 17.0.21.1):

| Corrida | Hora | Versión | Total | CPU | Carga máx. durante | ¿Limpia? |
|---|---|---|---|---|---|---|
| 3 | 1:00 | Secuencial | 539,3 s | 455,2 s | 4,03 | **No**: empezó minutos después de terminar el análisis anual de otro equipo, con la carga promedio de 15 min todavía en ~19 |
| 4 | 1:20 | Secuencial | 458,3 s | 441,6 s | 1,68 | Sí |
| 5 | 1:27 | Partido por mes | 485,6 s | 452,4 s | 2,36 | Sí |
| 6 | 1:40 | Partido por mes | 454,5 s | 436,0 s | 2,09 | Sí |
| 7 | 1:47 | Secuencial | 460,5 s | 443,0 s | 2,12 | Sí |
| 8 | 2:00 | Secuencial | 500,3 s | 447,2 s | 3,42 | Sí |
| 9 | 2:08 | Partido por mes | 509,9 s | 445,9 s | 3,31 | Sí |
| 10 | 2:20 | Partido por mes | 481,9 s | 438,7 s | 2,97 | Sí |
| 11 | 2:28 | Secuencial | 513,8 s | 450,7 s | 3,22 | Sí |

Las corridas anteriores (secuencial del 2026-11-25: 461,8 s; partida por mes del 2026-11-28: 465,9 s) quedan como antecedente, pero no entran en las medianas.

**Lo que muestran las corridas:**
- **Partir el año en 12 tareas no cambia el costo:** las medianas son 483,8 s frente a 480,4 s (+0,7 %), y los rangos se solapan casi por completo. La CPU es prácticamente la misma (442 s frente a 445 s). Así, cualquier ganancia del distribuido vendrá del paralelismo y no de la partición en sí.
- **Entre corridas iguales hay una variación de hasta 13 %** (454,5–513,8 s). La CPU de cada corrida casi no cambia (436–455 s), así que la diferencia está en la espera de disco.
  - Las corridas de las 2:00 a las 2:36 fueron más lentas que las de la 1:20 a la 1:56, y coinciden con una carga algo mayor (3,0–3,4).
  - No hay ningún sesgo por ir primera o segunda en el par.
  - Por eso conviene comparar medianas y rangos, no una sola corrida.
- Cada tarea mensual tardó entre 35,2 s y 42,5 s. Con N workers en paralelo, el mejor caso teórico sería de unos 484 s / N, más el costo de transmitir los resultados. Ese costo es pequeño, porque cada resultado tiene unos 720 dispositivos, no las lecturas.
- Este es solo un límite teórico, **no un resultado**. El disco compartido (§5.2) puede impedir que se alcance.
