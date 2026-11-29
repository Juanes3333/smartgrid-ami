# Respuestas de Persona 1 a las preguntas de Persona 2 (R7)

Fecha: 2026-11-28

Fuente: el Deployment propuesto (`docs/arquitectura/deployment/DECISIONES_ARQUITECTONICAS.md`, `GUIA_VISUAL_PARADIGM.md`). Ese Deployment es una **propuesta del equipo pendiente de acuerdo**, sin código ni mediciones detrás. Cada respuesta indica si es lo que dice el diagrama, un supuesto o un punto abierto. Los puntos abiertos que dependen de tus datos del dataset los marco como decisión tuya (DP-06, DP-10) o del equipo.

## Resumen

| Pregunta | Qué dice el diagrama hoy | Estado |
|---|---|---|
| P1 Nodo | Workers en `AnalyticsWorkerNode [1..*]`; el dataset está en `DatasetHost205m05` | **Conflicto abierto con la restricción de 205m05** (ver P1) |
| P2 Partición | Propuesta: por grupo de transformadores (DP-06) | Tú decides; tus datos favorecen partir por mes |
| P3 Patrón | P09 Coordinator-Worker + P10 Competing Consumers + P04 Idempotent Receiver | Definido |
| P4 Contrato | Asíncrono por colas AMQP | Definido en el diagrama; Slice/Ice no existe |
| P5 Lectura | Workers leen de `HistoricalDataNode` vía `IHistoricalRead`, no el CSV | **Difiere de tu implementación** |
| P6 Tiempo real | R7 solo usa el histórico | Definido por omisión |
| P7 Interfaces | Ver tabla en P7 | Definido |
| P8 Críticos | `EnergyReportService` los entrega ordenados; no hay alerta push de críticos R7 | Parcial |
| P9 Módulo común | No modelado | Abierto |
| P10 Monolito | **No está diagramado** | Pendiente mío |
| P11 QAW | QAW-06 | Definido |
| P12 Fallos | Reintento por cola y `taskId`; sin driver específico | Parcial |

## Prioridad 1

### P1. ¿En qué nodo corre el análisis?
- Diagrama: `AnalyticsCoordinatorNode` (coordinador, agregador, repositorio, reportes), `AnalyticsWorkerNode [1..*]` (`EnergyAnalysisWorker`), `HistoricalDataNode` (PostgreSQL 16), `MessageBrokerNode` (colas).
- `DatasetHost205m05` aloja el `HistoricalDataLoader`, que carga el histórico a `HistoricalDataNode`. El dataset no se copia a equipos personales (DA-11, DP-08).
- **Conflicto:** el diagrama no dice dónde se ejecutan físicamente `HistoricalDataNode` y `AnalyticsWorkerNode`. Si el CSV de 47 GB solo puede leerse en 205m05, los workers (o el loader) tienen que correr ahí. Propongo, sin imponerlo: workers como contenedores en 205m05. Eso exige que yo mueva `AnalyticsWorkerNode` a ese host en el diagrama, o aclare que es un entorno lógico. **Decisión pendiente del equipo** (¿cargar a PostgreSQL o leer el CSV directo? ver P5).
- Los computadores del equipo por ZeroTier no figuran en el Deployment.

### P2. ¿Se reparte el año o lo hace un solo proceso?
- Diagrama: se reparte. El coordinador divide en tareas independientes, los workers las toman de `AnalyticsTaskQueue`, y `ResultAggregator` une los parciales.
- Criterio: mi propuesta (DP-06) era **por grupo de transformadores, todos los meses**, porque `cumulative_kwh` exige diferencias entre meses. Esa propuesta se hizo **sin inspeccionar el dataset**.
- Tus datos cambian el cálculo: el CSV viene ordenado mes → dispositivo → tiempo, así que partir por transformador obliga a cada worker a recorrer o filtrar todo el archivo. DP-06 está asignada a ti como responsable. Si eliges **por mes**, el diagrama no cambia de estructura (solo el criterio de las tareas), pero hay que resolver la lectura de frontera: el consumo del primer intervalo de un mes depende de la última lectura del mes anterior.
- Número de workers: `[1..*]`; el diagrama no fija un valor. El prototipo para QAW-01 usa 1 y 2 consumidores de telemetría; para analítica no hay cifra acordada. Lo define Persona 3 con el presupuesto de recursos (DP-11).
- Quién une: `ResultAggregator`, en `AnalyticsCoordinatorNode`. Suma las energías del circuito antes de dividir, y descarta resultados repetidos por `taskId`.

### P3. ¿Qué patrón?
- **P09 Coordinator-Worker** (Coordinator = `EnergyAnalysisCoordinator`, Task queue = `AnalyticsTaskQueue`, Worker = `EnergyAnalysisWorker`, Aggregator = `ResultAggregator`).
- **P10 Competing Consumers** sobre `AnalyticsTaskQueue`, y **P04 Idempotent Receiver** en el agregador por `taskId`.
- No usamos Pipes & Filters (sustituido por Strategy en el flujo de eventos) ni MapReduce/Spark (fuera de alcance).
- Master-Worker es el nombre equivalente de P09; usa los nombres de componentes de arriba para que el código corresponda al diagrama.

### P4. ¿Cómo se pide el análisis y se entrega el resultado?
- Diagrama: **asíncrono por colas AMQP**. Interfaces `IAnalyticsTaskQueue` y `IAnalyticsResultQueue` (DA-12). El resultado queda en `monthly_balance` y se consulta por `IBalanceQuery`.
- Lo que el diagrama **no** define: cómo se dispara un análisis ni cómo se consulta su estado (polling o aviso). Ese contrato y la interfaz Slice son de Persona 3 y no existe Slice/ZeroC en lo que revisé (DP-02). Tu dato de 8 min respalda el modo asíncrono; lo anoto como argumento.

## Prioridad 2

### P5. ¿Lee el CSV o pasa por un componente de datos?
- Diagrama: los workers leen de `HistoricalDataNode` por `IHistoricalRead`; el `HistoricalDataLoader` carga antes el dataset. **Tu implementación actual (CSV directo en una pasada) difiere del diagrama.**
- Opciones, a decidir por el equipo:
  1. Mantener CSV directo: hay que modificar el diagrama (el worker lee en 205m05, sin `HistoricalDataNode` para el cálculo) y justificar el cambio.
  2. Cargar a PostgreSQL: respeta el diagrama, pero cargar 47 GB tiene un costo que no medimos.
- El cálculo (R7) no cambia en ninguna opción; solo el lector. Si eliges (1), avísame y actualizo el Deployment, no al revés.

### P6. ¿Las lecturas en tiempo real entran a R7?
- No en el diagrama. La telemetría en vivo va a `OperationalDataNode`; R7 usa solo `HistoricalDataNode`. Si el análisis debe leer también lo que guarda la ingesta, hay que añadir esa conexión.

### P7. Componente analítico e interfaces
| Componente | Nodo | Provee | Requiere |
|---|---|---|---|
| `EnergyAnalysisCoordinator` | `AnalyticsCoordinatorNode` | (inicia análisis; interfaz no definida) | `IAnalyticsTaskQueue`, `IMonthlyBalance` (topología) |
| `EnergyAnalysisWorker [1..*]` | `AnalyticsWorkerNode` | — | `IAnalyticsTaskQueue`, `IHistoricalRead`, `IAnalyticsResultQueue` |
| `ResultAggregator` | `AnalyticsCoordinatorNode` | — | `IAnalyticsResultQueue`, `IMonthlyBalance` |
| `MonthlyBalanceRepository` | `AnalyticsCoordinatorNode` | `IMonthlyBalance` | — |
| `EnergyReportService` | `AnalyticsCoordinatorNode` | `IBalanceQuery` | `IMonthlyBalance` |

Consumidores del resultado: `CODController` (vista, K43) y `ExternalQueryService` (API R14, K58), ambos por `IBalanceQuery`. No hay archivo de informe modelado.

### P8. ¿Quién detecta y notifica críticos?
- `EnergyReportService` entrega balances y críticos **ordenados con umbral configurable** (umbral pendiente, DP-07).
- No hay componente que empuje alertas de críticos R7. El Observer (P05) cubre el estado operativo en tiempo real, no el análisis histórico. Conectarlo sería una decisión nueva del equipo; no la asumo.

### P9. ¿Módulo compartido?
- El diagrama modela el artefacto `energy-analysis-service.jar` en `AnalyticsCoordinatorNode`. No modela un módulo común para el monolito.
- Propuesta mía, pendiente de confirmación: una librería de cálculo común (`src/analitica-r7/`), empaquetada como dependencia por ambas implementaciones. Para el informe conviene mostrarla como artefacto compartido. Tiene el riesgo de que el PDF pide código dentro de `src/monolito-base/` y `src/arquitectura-distribuida/`; confírmalo con el equipo.

## Prioridad 3

### P10. Monolito
- **No está diagramado.** Mi Deployment cubre solo el distribuido. Falta el diagrama del monolito (un nodo, R7 incluido, sin colas). Lo dejo como pendiente de Persona 1. Nodo propuesto: 205m05; nombre de componente por definir, no te doy uno inventado.

### P11. Escenario QAW y métrica
- QAW-06 (DOCX v4, meta, no resultado): coincidencia con el control secuencial dentro de 0,01 kWh y 0,01 p.p.; 3 corridas por versión con el mismo dataset y hardware; registrar tiempo, CPU y memoria. Meta de reducción ≥ 20 % de la mediana.
- Tus métricas (tiempo, CPU, memoria pico, RSS, filas/s, bytes leídos) cubren eso. Añadiría la tolerancia de comparación contra el monolito. "No degradar la ingesta mientras corre el histórico" no es un QAW del DOCX; si lo quieren, es un escenario nuevo.

### P12. Tolerancia a fallos del histórico
- Lo que sí da el diseño: reintento de tareas por la cola, descarte de resultados repetidos por `taskId`, y `DeadLetterQueue`.
- No hay driver específico para la caída de un worker a mitad del año. Tu criterio de no implementarla sin driver es coherente.

## Qué queda por decidir
1. Dónde corre el worker (P1) y si se carga a PostgreSQL o se lee el CSV (P5). Con tu restricción de 205m05, esto puede obligarme a **modificar el Deployment**.
2. Criterio de partición (P2/DP-06): tuyo.
3. Contrato y disparo asíncrono (P4): con Persona 3.
4. Diagrama del monolito (P10): mío.
5. Alertas de críticos R7 (P8) y módulo compartido (P9): equipo.

## Segunda ronda (2026-11-28)

Respuestas de Persona 1 a la lista de pendientes:

| Tema | Respuesta |
|---|---|
| CSV vs. PostgreSQL (B9) | **Lectura directa del CSV**, como ya está implementada y validada. Los workers analíticos y el acceso al dataset del prototipo quedan en **205m05**. El PostgreSQL del Deployment se mantiene como parte de la **arquitectura objetivo**, y la documentación justifica por qué el prototipo lee el CSV. **Confirmado por Alejo el 2026-11-28.** |
| DP-06 (partición por mes) | Persona 1 la documenta en `DECISIONES_ARQUITECTONICAS.md`: su relación con Coordinator-Worker y la validación, usando `docs/r7/ANALYTICS_DESIGN.md` §8–9. |
| Deployment del monolito | El enunciado no lo pide como diagrama independiente. Persona 1 propone que lo haga **Persona 2**, que conoce la implementación. |
| Deployment distribuido y CUC | Terminados. Falta consolidarlos en Visual Paradigm y subir el `.vpp` definitivo. |
| Análisis del VPP de otro equipo | **Quitarlo.** Solo se publican las decisiones, justificaciones y trade-offs propios; la referencia académica se reconoce donde corresponda. Aplicado el mismo día en `docs/arquitectura/`: se quitaron el análisis del VPP y del CUC de referencia, la comparación con ellos y la columna "Estado vs VPP" del inventario, y se renumeraron las secciones. |
