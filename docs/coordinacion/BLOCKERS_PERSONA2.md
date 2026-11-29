# Bloqueos y dependencias — Persona 2 (R7)

Última actualización: 2026-11-28

| # | Decisión / insumo necesario | Responsable | Motivo | Impacto si no llega | Artefacto esperado | Solicitado |
|---|---|---|---|---|---|---|
| B0 | ~~Acceso SSH a 205m05~~ **RESUELTO 2026-11-25**: acceso por ZeroTier con llave SSH | Usuario | — | — | — | 2026-11-24 |
| B1 | Deployment: **mayormente resuelto 2026-11-28** (`docs/coordinacion/RESPUESTAS_PERSONA1_A_PERSONA2_R7.md`): P09 Coordinator-Worker + P10 Competing Consumers + P04 Idempotent Receiver; componentes `EnergyAnalysisCoordinator`, `EnergyAnalysisWorker [1..*]`, `ResultAggregator`, `MonthlyBalanceRepository`, `EnergyReportService`. Partición (DP-06) delegada a Persona 2 → **por mes**. Host: workers y dataset del prototipo en **205m05** (Persona 1 y Alejo, 2026-11-28). El diagrama del monolito es opcional y de Persona 1; Persona 2 solo aporta la información de R7. **Abierto:** reflejarlo en el Deployment | Persona 1 | — | — | Deployment actualizado | 2026-11-24 |
| B2 | Contrato: **parcialmente resuelto 2026-11-28** (Persona 3): RabbitMQ (AMQP) con mensajes JSON; monolito invoca `EnergyLossAnalysisService` en Java, síncrono. **Falta:** esquema JSON de tarea y resultado, nombres de colas/exchanges, cómo se dispara un análisis y cómo se consulta su estado, host y versión de RabbitMQ, y el código de `src/monolito-base/` donde integrar | Persona 3 | No se inventan mensajes compartidos | El worker y el agregador existen como lógica sin transporte | Esquema JSON acordado + repositorio del monolito | 2026-11-24 |
| B3 | ~~Versión de Ice~~ **RESUELTO 2026-11-28**: Java 17 + Maven; ZeroC Ice **no** se usa en la propuesta actual (Persona 3 y Persona 1) | — | — | — | — | 2026-11-24 |
| B4 | **Umbral de criticidad** (% y meses consecutivos que cuentan como "continuo") | Equipo / profesor | El PDF no lo fija. `balance_mensual_referencia.csv` clasifica NORMAL (3,01–3,64 %) y ALTO RIESGO (16,71–25,24 %) sin indicar el umbral: cualquier valor en [3,6422; 16,7101) reproduce esa clasificación. En circuitos el fraude se diluye (máx. 5,33 %), así que hace falta un criterio aparte. Tabla de sensibilidad completa en `docs/r7/SENSIBILIDAD_CRITICIDAD.md` | Solo se entrega el ranking; `critical` queda vacío | Valor acordado → `criticality.thresholdPct`, `criticality.minConsecutiveMonths` | 2026-11-24 |
| B5 | **Ubicación del módulo compartido** `src/analitica-r7` y groupId `co.edu.icesi.smartgrid` | Equipo | El PDF exige `src/monolito-base`, `src/arquitectura-distribuida` y `src/simulador-ami`; un módulo común evita duplicar la lógica | Puede requerir mover el código o copiarlo como dependencia en ambos módulos | Confirmación (o una ubicación alternativa) | 2026-11-24 |
| B6 | ~~Semántica del dataset~~ **RESUELTO 2026-11-25**: `energia_acumulada_kwh` es un contador acumulado en kWh, muestreo de 30 s, timestamps sin zona (se leen literalmente). Ver DATASET_ANALYSIS.md | — | — | — | — | 2026-11-24 |
| B7 | Interpretación de **pérdidas negativas** y si existe medidor de cabecera por circuito | Profesor / equipo | Hoy se reportan sin interpretación y el circuito es la suma de sus transformadores | Afecta las conclusiones del informe | Respuesta del profesor | 2026-11-24 |
| B8 | Ventana de uso intensivo de 205m05 (para no afectar a otros equipos) | Equipo / profesor | Ejecución anual sobre 44 GiB; además el servidor corre Nexus y Jenkins | Mediciones contaminadas o conflicto con otros grupos | Horario acordado | 2026-11-24 |
| B9 | ~~¿CSV o PostgreSQL para el histórico?~~ **Acordado (Persona 1 y Alejo, 2026-11-28):** el prototipo lee el CSV directo en 205m05 por rangos de bytes de cada mes (ya implementado); PostgreSQL (`HistoricalDataNode`) queda como arquitectura objetivo, con su justificación en la documentación | Equipo | — | — | — | 2026-11-28 |

## Qué ya está hecho sin depender de nadie
- **Corrida anual completa en 205m05 (2026-11-25):** 756,9 M filas en 7 min 42 s; coincide con `balance_mensual_referencia.csv` (960/960 filas con diferencia ≤ 0,01 pp). Ver `docs/r7/DATASET_ANALYSIS.md` §6 y `resultados/r7/anual_2025/`.
- Núcleo de cálculo, lector en streaming, CLI con métricas y 38 pruebas: `src/analitica-r7`.
- Script de inspección de solo lectura: `scripts/r7/inspect_dataset.sh`.
- Script de ejecución con prioridad baja y registro de recursos: `scripts/r7/run_r7_remote.sh`.

## Qué se hará al recibir cada insumo
- **B0 / B6** → completar `DATASET_ANALYSIS.md`, crear `r7.properties` real, ejecutar primero una muestra (`readings.maxRows`), luego un mes y por último el año.
- **B1 / B2 / B3** → adaptar `EnergyLossAnalysisService` al punto de invocación del monolito y al servicio distribuido, sin cambiar la lógica de cálculo.
- **B4** → configurar el umbral y volver a generar los resúmenes, sin cambiar código.
