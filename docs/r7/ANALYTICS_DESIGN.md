# Diseño analítico R7: balance energético y pérdidas no técnicas (Persona 2)

Código: `src/analitica-r7` (Java 17 y solo el JDK). Estado: **núcleo implementado y probado con
datos sintéticos** (38 pruebas) y **validado sobre el año real en 205m05**: coincide con
`balance_mensual_referencia.csv` en 960/960 filas con diferencia ≤ 0,01 pp (`DATASET_ANALYSIS.md` §6 y §9 aquí).

Convención: **[PDF]** = requisito explícito · **[PROV]** = propuesta técnica provisional ·
**[VERIF]** = verificado en el dataset real · **[PEND]** = supuesto o decisión pendiente.

## 1. Fórmulas [PDF]

```
PérdidaMensual(Tk, mes) = E_Macromedidor(Tk, mes) − Σ_{m ∈ Medidores(Tk)} E_SmartMeter(m, mes)
%Pérdidas(Tk, mes)      = PérdidaMensual(Tk, mes) / E_Macromedidor(Tk, mes) × 100
```

Implementación: `balance/EnergyBalanceCalculator.java`.

## 2. Energía del periodo por dispositivo (`energy/MonthlyEnergyAggregator.java`)

| Regla | Detalle | Estado |
|---|---|---|
| Semántica acumulada | Consumo del intervalo = `valor_t − valor_{t−1}`. Nunca se suman lecturas acumuladas. | [VERIF] `energia_acumulada_kwh` es un contador acumulado monótono (`DATASET_ANALYSIS.md` §4) |
| Semántica por intervalo | Se suma el valor al mes de su marca de tiempo | [PROV], seleccionable |
| Primera lectura | Solo fija la base y no aporta energía | [PROV] |
| Cruce de mes | La energía del intervalo se reparte proporcionalmente al tiempo en cada mes (interpolación lineal del contador). Una lectura justo en `00:00` del día 1 cierra el mes anterior. | [PROV] |
| Huecos | En modo acumulado la energía se conserva, porque la diferencia cubre todo el hueco y se prorratea. Si `maxGap` está configurado, se reporta `LONG_GAP`. | [PROV] |
| Contador que disminuye | Por defecto `SKIP_INTERVAL`: se descarta el intervalo, se reporta y la lectura nueva pasa a ser la base. Alternativa: `ASSUME_RESET_FROM_ZERO`. No se modela rollover a un máximo porque se desconoce. | [PROV] En el año real no ocurre ninguno (`COUNTER_DECREASE=0`) |
| Duplicado exacto (mismo ts y valor) | Se ignora y se cuenta | [PROV] |
| Duplicado en conflicto (mismo ts, distinto valor) | Se conserva el primero y se cuenta | [PROV] |
| Desorden temporal | Se descarta y se cuenta (`OUT_OF_ORDER`). El streaming supone orden por dispositivo. | [VERIF] El archivo está ordenado mes → dispositivo → tiempo (`OUT_OF_ORDER=0`) |
| Nulos, NaN, negativos, filas mal formadas | Se descartan y se cuentan | [PROV] En el año real no hay ninguno |
| Unidades | Todo se convierte a kWh al leer (`readings.energy.unit`) | [VERIF] kWh |
| Mes | Se define en `time.zone` | [VERIF] Los timestamps no traen zona y se leen tal cual (`time.zone=UTC`, sin conversión) |

## 3. Balance (`balance/EnergyBalanceCalculator.java`)

| Caso | Tratamiento | Bandera |
|---|---|---|
| Macro sin datos en el mes o transformador sin macro | `macro`, `pérdida` y `%` vacíos; no se inventa valor | `MACRO_MISSING` |
| Macro = 0 | Se calcula la pérdida, pero el `%` queda vacío (no hay ∞ ni NaN) | `MACRO_NON_POSITIVE` |
| Medidores > macro | Pérdida y % negativos, **sin interpretación física** | `NEGATIVE_LOSS` [PEND] |
| Medidores sin datos en el mes | Se suma lo disponible, se informa `con datos / esperados` | `METERS_MISSING_DATA` |
| Transformador sin medidores | % = 100 según la fórmula, señalado | `NO_METERS_IN_TOPOLOGY` |
| Medidor sin transformador (no está en la topología) | No entra al balance; se lista en `data_quality.txt` | `DEVICE_NOT_IN_TOPOLOGY` |
| Hijo asociado a dos padres en la topología | Se conserva la primera relación y se reporta el conflicto | — |
| Varios macromedidores por transformador | Se suman | [PEND] confirmar si ocurre |

**Circuito [PROV]:** Σ macro y Σ medidores de los transformadores del circuito cuyo % es calculable
ese mes. Los excluidos se señalan con `INCOMPLETE_TRANSFORMERS`. Si el dataset tiene un medidor de
cabecera por circuito, habría que revisar esta regla [PEND].

## 4. Criticidad (`balance/CriticalityClassifier.java`) [PEND]

El PDF pide "clasificar e identificar automáticamente los transformadores y circuitos críticos con
fugas o hurtos continuos", pero **no fija un umbral**. Por eso:

- Siempre se entrega un ranking por **% anual ponderado por energía** (Σ pérdida / Σ macro), junto con el % mensual máximo.
- Si se configura `criticality.thresholdPct`, se cuentan los meses por encima del umbral y la racha máxima de **meses calendario consecutivos** ("continuos"). La entidad es crítica si esa racha es ≥ `criticality.minConsecutiveMonths`.
- Los umbrales que aparecen en las pruebas (30 %, 2 meses) son **solo de prueba**.

## 5. Trazabilidad y salidas

En `output.dir` se generan:

- `transformer_monthly.csv` y `circuit_monthly.csv`: una fila por entidad y mes, ordenadas de mayor a menor %, con entidad, circuito, mes, kWh, cobertura de medidores, pérdida, % y banderas.
- `transformer_summary.csv` y `circuit_summary.csv`: ranking anual y criticidad.
- `data_quality.txt`: conteo y ejemplos de cada anomalía, conflictos de topología y transformadores sin circuito.
- `run_metadata.properties`: host, versión de Java, tiempos, CPU del proceso, heap pico (suma de los picos por pool, así que es una cota superior), GC, archivos, bytes, filas y la configuración completa usada.

## 6. Pruebas (`src/test`), todas con datos sintéticos

38 pruebas en verde (`mvn test`). Cubren: pérdida positiva, cero y negativa; macro cero y faltante;
medidores faltantes; duplicados (exactos y en conflicto); desorden temporal; reinicio de contador con
las dos políticas; cruce de mes y lectura justo en el límite; hueco de varios meses; zona horaria;
semántica por intervalo; transformador sin medidores; medidor sin transformador; conflicto de
topología; agregación por circuito; ranking; criticidad por meses consecutivos; parseo de CSV y
fechas, y una prueba de extremo a extremo con CSV.

## 7. Integración

`app/EnergyLossAnalysisService` es el punto de entrada Java:
- `run(AnalysisConfig, progress)`: lee de archivos y calcula en una sola pasada secuencial. Es lo que usa el **monolito**: invocación directa y síncrona, confirmada por Persona 3 el 2026-11-28.
- `runPartitionedByMonth(AnalysisConfig, log)`: el mismo análisis dividido en tareas por mes. Las tareas se ejecutan una tras otra en el mismo proceso, para verificar la equivalencia y medir cada tarea.
- `analyze(topology, energyTable, …)`: solo calcula. Sirve si las lecturas llegan por otra vía, por ejemplo una BD.

## 8. Histórico partido por mes (distribuido, DP-06)

Corresponde al Deployment de Persona 1 (P09 Coordinator-Worker, P10 Competing Consumers y P04 Idempotent Receiver). El paquete `distributed/` implementa **la lógica de cada rol, sin transporte**. El adaptador de RabbitMQ se escribe cuando esté acordado el esquema JSON (B2).

| Componente del Deployment | Clase | Qué hace |
|---|---|---|
| `EnergyAnalysisCoordinator` | `distributed/MonthPartitionPlanner` | Crea una `MonthPartitionTask` por mes y archivo, con el rango de bytes del mes |
| `EnergyAnalysisWorker` | `distributed/MonthPartitionWorker` | Procesa una tarea y devuelve `PartialEnergy` con la energía mensual, más la primera y la última lectura de cada dispositivo |
| `ResultAggregator` | `distributed/PartitionResultAggregator` + `energy/PartialEnergyMerger` | Descarta repetidos por `taskId`, espera todas las tareas y une en orden cronológico |

**Criterio de partición: por mes.** Es decisión de Persona 2 (DP-06), delegada por Persona 1.
- El CSV está ordenado mes → dispositivo → tiempo, así que cada mes ocupa un tramo contiguo del archivo.
- `io/MonthOffsetIndex` encuentra ese tramo por búsqueda binaria, con unas 40 lecturas de línea por mes. Cada worker lee solo su tramo, unos 4 GB, y no los 47 GB completos.
- La alternativa de Persona 1, por grupo de transformadores, obligaría a cada worker a recorrer todo el archivo.

**Frontera entre meses.** Ningún worker puede calcular por sí solo el intervalo entre la última lectura de un mes y la primera del siguiente. El agregador lo calcula con las mismas reglas del secuencial (§2): diferencia, reparto por tiempo entre meses, huecos y disminuciones del contador. Por eso el resultado es el mismo que en el secuencial.

**Validación:**
- `PartitionedByMonthTest` compara la ejecución partida con la secuencial: misma energía por dispositivo y mes (tolerancia 1e-9), mismas lecturas, mismos conteos de anomalías y mismos balances. Los datos de prueba incluyen intervalos que cruzan el cambio de mes, un dispositivo ausente un mes entero, un reinicio del contador y un dispositivo fuera de la topología.
- La misma prueba cubre resultados repetidos y desordenados, y verifica que no se una nada mientras falte una tarea.
- La comparación sobre el año real está en §9.

**Limitaciones:**
- Las particiones no deben solaparse en el tiempo. Si se solapan, se registra la anomalía y no se suma el intervalo de frontera.
- La lectura por rango no admite `.gz`.
- Si el histórico pasa a PostgreSQL (B9), cambia solo la forma en que el worker obtiene las filas de su mes; `PartialEnergy` y la unión no cambian.

## 9. Corrida del año real partida por mes (205m05, 2026-11-28)
- **Comando:** `bash run_r7_remote.sh analitica-r7-part.jar r7-205m05-bymonth.properties 4g --partition=month`, con nice/ionice. Evidencia en `resultados/r7/anual_2025_por_mes/`.
- **Tareas:** 12, **ejecutadas una tras otra en un solo proceso**. Esto verifica partición y unión. **No es una medición del distribuido.**
- **Lectura:** 756 864 000 filas, todas aceptadas; 0 anomalías; `OUTSIDE_PARTITION=0`. Este último dato confirma que cada mes es un tramo contiguo del archivo.
- **Por tarea:** entre 35,2 s (febrero) y 42,5 s (octubre). Cada tarea lee de 3,6 a 4,0 GB.
- **Total:** 7 min 46 s, 95 % de CPU, heap pico 331 MB y RSS de 400 MB. La secuencial tardó 7 min 42 s, así que partir no agrega costo apreciable.
- **Equivalencia:** `transformer_monthly.csv`, `circuit_monthly.csv` y los dos resúmenes son **idénticos byte a byte** a los de la corrida secuencial (`cmp`). Frente a `balance_mensual_referencia.csv` da 960/960 filas con diferencia ≤ 0,01 pp (máxima 0,0061 pp), igual que la secuencial.
- **Serie repetida (2026-11-29, madrugada):** 4 corridas limpias por versión. Las medianas son 480,4 s para la secuencial y 483,8 s para la partida por mes (+0,7 %); los rangos se solapan y entre corridas iguales hay hasta 13 % de variación por el disco. Las 9 corridas dieron resultados idénticos byte a byte. Detalle en `docs/informe/SECCIONES_PERSONA2.md` §5.4 y evidencia en `resultados/r7/qaw06_madrugada/`.
- **Pendiente:** el tiempo con varios workers en paralelo no se ha medido. Depende del número de workers (DP-11) y del disco de 205m05, que es compartido. Se mide cuando exista el adaptador RabbitMQ (QAW-06: 3 corridas por versión).
