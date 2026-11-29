# Guía para construir el Deployment en Visual Paradigm

Estado: **propuesta de diseño**. Nada de lo que aparece aquí es código implementado ni resultado medido. Los archivos `.puml` y `.drawio` no reemplazan el `.vpp` definitivo. Se incluye además un `.vpp` **generado sin abrirlo en Visual Paradigm** (`salidas/vpp/SmartGrid_Deployment_generado.vpp`, y la variante `_sin_manifest`); ábrelo, revísalo y guárdalo con otro nombre si lo adoptas (detalles y riesgos en `DECISIONES_ARQUITECTONICAS.md §10`). Esta guía sirve para completarlo o rehacerlo a mano.

Archivos relacionados: `SmartGrid_Deployment.drawio` (editable, 2 páginas: global y nodos; misma topología y coordenadas), `SmartGrid_Deployment.puml` (2 bloques), `SmartGrid_Deployment.svg/.png` (vista previa global) y `SmartGrid_Deployment_Nodos.svg/.png` (vista de nodos) y `DECISIONES_ARQUITECTONICAS.md` (justificación, patrones, trazabilidad).

## 1. Resumen del modelo

- 16 nodos «device», 19 entornos de ejecución, 43 componentes (incluye exchange y colas), 28 artefactos y 1 nota.
- 49 conectores de interfaz, 6 dependencias «use», 14 manifestaciones visibles y 6 bindings de exchange (total 75 conectores en el diagrama).
- 21 caminos de comunicación nodo→nodo distintos (sección 5).

Zonas de izquierda a derecha: **Edge** (simuladores) → **Ingesta** → **Mensajería** → **Procesamiento operativo** → **Datos operativos** → **Notificación · COD · API externa**. El **corredor analítico R7** va en una banda inferior separada: ninguna conexión analítica pasa por los workers operativos ni por el almacén operativo.

## 2. Pasos en Visual Paradigm

1. **Proyecto nuevo.** `File › New Project`, nombre `SmartGrid AMI Architecture`. Parte de un proyecto vacío.
2. **Diagrama.** `Diagram › New › Deployment Diagram`, nombre `SmartGrid-Deployment-Distributed`. Activa la rejilla de 10 px: todas las coordenadas de la sección 7 son múltiplos de 10.
3. **Nodos.** Crea los 16 `Node` con estereotipo `«device»` (herramienta *Node*; en *Specification › Stereotypes* escribe `device`). Nómbralos tal cual aparecen en el inventario (inglés). Coloca cada uno en la columna y fila de la sección 7.
4. **Entornos.** Dentro de cada nodo crea `Execution Environment` con el nombre del inventario (arrastra el entorno **dentro** del nodo para que quede anidado). Los entornos PostgreSQL son `Execution Environment` independientes dentro de su nodo, no componentes.
5. **Artefactos.** Crea los `Artifact` dentro del entorno que los ejecuta. Los que tienen estereotipo adicional (`«file»`, `«schema»`) agrégalo en *Stereotypes*. Los nombres de JAR/WAR/CSV son **propuestos**: confírmalos con el código real antes de fijarlos.
6. **Componentes.** Crea los `Component` dentro del mismo entorno que su artefacto. Un componente no se despliega solo: añade la relación `Manifestation` (barra de herramientas *Manifestation*, línea discontinua con triángulo hueco) del artefacto al componente. El diagrama dibuja la manifestación hacia el componente adyacente; la tabla de inventario (columna *Artefacto que lo manifiesta*) lista **todas** las manifestaciones que debes crear.
7. **Interfaces.** Para cada interfaz de la matriz (sección 6): en el componente **proveedor** usa *Provided Interface* (bola/lollipop) con el nombre exacto; en el **requirente** añade *Required Interface* (socket) y conéctalos con un *Assembly connector*. Usa `Interface` real de UML. En el modelo de referencia las "interfaces" eran clases con nombres de operación (`dbDriver`, `persistBatch`…); aquí cada nombre es un contrato (`ITelemetryIngest`, `IGridQuery`…) con operaciones que se definen en la especificación de la interfaz.
8. **Conectores.** Dibuja cada fila de la matriz como conector con ruta ortogonal (*Connector style › Rectilinear*). Rotula con interfaz, protocolo y patrón (como en la vista previa). Las **multiplicidades** van en los extremos del conector (`1`, `1..*`, `1..30`, `1..2`) y en los nombres `[1..N]`.
9. **Flynn y notas.** Agrega las notas de Flynn sobre los nodos indicados (SISD en edge, MIMD en workers operativos y analíticos, SIMD **no aplicado**) y las notas de la leyenda del diagrama.
10. **Vista de nodos.** Crea un segundo diagrama de despliegue con los 16 nodos y los caminos de la sección 5 (ver `SmartGrid_Deployment_Nodos.png`).
11. **Verificación visual.** Exporta a PNG/SVG y compara con `SmartGrid_Deployment.png`: sin líneas sobre cajas, sin etiquetas montadas y con los nodos en el orden de lectura izquierda→derecha. Si el diagrama global se satura al detallar interfaces, crea vistas por zona (Ingesta+Mensajería, Operativo+Datos, COD+Notificación+API, Analítica) copiando los mismos elementos; no elimines conexiones del global.
12. **Exportación.** Guarda como `model/SmartGrid AMI Architecture.vpp` y exporta las imágenes a `docs/diagramas/`, según el PDF final.

## 3. Camino de comunicación vs conector de interfaz

UML 2.5 define los *communication paths* entre **nodos**. Aquí cada línea del diagrama es un **conector de interfaz entre componentes** que viaja sobre el camino entre sus nodos. Para no confundirlos, se entrega una **vista complementaria de nodos** (`SmartGrid_Deployment_Nodos.png/.svg` y la segunda página del `.drawio`) con los 21 caminos nodo→nodo, cada uno rotulado con su protocolo, las interfaces que transporta y las multiplicidades de extremo; la sección 5 los lista. En Visual Paradigm dibújala como un segundo diagrama de despliegue con los mismos 16 nodos y `Communication Path` entre ellos (estereotipo = protocolo). El switch de red del VPP de referencia se retiró: añadía un nodo central con `«eth»` en todas las asociaciones y ocultaba el protocolo real. Si el equipo o el profesor prefieren verlos también en el global, se puede añadir sin cambiar los conectores (decisión pendiente **DP-12**).

## 4. Elementos fuera de la rejilla (no UML)

Los rectángulos de zona (Edge, Ingesta, …) son agrupaciones visuales de lectura; en VP pueden ser `Package`/`Frame` sin semántica de despliegue, o simplemente omitirse. La leyenda y las notas "Prototipo vs objetivo" son comentarios (`Note`).

## 5. Caminos de comunicación entre nodos

| Camino de comunicación (nodo → nodo) | Protocolo(s) | Interfaces que transporta | Conectores |
|---|---|---|---|
| SmartMeterSimNode → IngestionNode | HTTP/REST | ITelemetryIngest | K04 |
| MacroMeterSimNode → IngestionNode | HTTP/REST | ITelemetryIngest | K05 |
| FieldTerminalSimNode → IngestionNode | HTTP/REST | IFieldReportIngest | K06 |
| SmartMeterSimNode → DatasetHost205m05 | acceso por definir | «use» chunks | K07 |
| MacroMeterSimNode → DatasetHost205m05 | acceso por definir | «use» chunks | K08 |
| IngestionNode → MessageBrokerNode | AMQP | IAMIPublish | K12 |
| OperationWorkerNode → MessageBrokerNode | AMQP | ITelemetryQueue, IFieldReportQueue, ICriticalEventQueue | K19, K20, K21 |
| OperationWorkerNode → OperationalDataNode | HTTP/REST | IOperationalPersistence | K25, K26 |
| NotificationNode → OperationalDataNode | HTTP/REST | IStateOutbox | K30 |
| CODNode → NotificationNode | SSE/HTTP(S) | IGridStateStream | K33 |
| OperatorWorkstation → CODNode | HTTPS + SSE | IOperatorUI | K40 |
| CODNode → OperationalDataNode | HTTP/REST | IGridQuery | K41 |
| CODNode → AnalyticsCoordinatorNode | HTTP/REST | IAnalysisJob, IBalanceQuery | K42, K43 |
| ExternalClientNode → ExternalApiNode | HTTPS/REST (JSON) | IExternalQuery | K44 |
| ExternalApiNode → AnalyticsCoordinatorNode | HTTP/REST | IBalanceQuery | K58 |
| ExternalApiNode → OperationalDataNode | HTTP/REST | IGridQuery | K46 |
| DatasetHost205m05 → HistoricalDataNode | JDBC/COPY · PostgreSQL/TCP | IBulkLoad | K48 |
| AnalyticsCoordinatorNode → MessageBrokerNode | AMQP | IAnalyticsTaskQueue, IAnalyticsResultQueue | K49, K52 |
| AnalyticsWorkerNode → MessageBrokerNode | AMQP | IAnalyticsTaskQueue, IAnalyticsResultQueue | K50, K51 |
| AnalyticsWorkerNode → HistoricalDataNode | JDBC · PostgreSQL/TCP | IHistoricalRead | K53 |
| AnalyticsCoordinatorNode → HistoricalDataNode | PostgreSQL/TCP | JDBC | K54 |

## 6. Matriz de conexiones

Origen = componente que **requiere** la interfaz; destino = proveedor. `Protocolo` cruza nodos solo cuando los extremos están en nodos distintos. TLS: no se afirma; solo se rotula HTTPS donde el equipo decida configurarlo (prototipo: HTTP). Entrega de mensajes: **al menos una vez** con idempotencia.

| ID | Origen (requirente) | Destino (proveedor) | Interfaz | Protocolo | Relación UML | Multiplicidad (origen → destino) | Camino de comunicación (nodo origen → nodo destino) | Patrón | Propósito |
|---|---|---|---|---|---|---|---|---|---|
| K01 | SmartMeterSimulator [1..*] | TelemetrySender | IDatagramSink | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a SmartMeterSimNode) |  | Entrega datagramas al sender local |
| K02 | MacroMeterSimulator [1..*] | TelemetrySender | IDatagramSink | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a MacroMeterSimNode) |  | Entrega datagramas al sender local |
| K03 | FieldTerminalSimulator | TelemetrySender | IDatagramSink | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a FieldTerminalSimNode) |  | Entrega reportes al sender local |
| K04 | TelemetrySender | TelemetryGateway | ITelemetryIngest | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | SmartMeterSimNode → IngestionNode | P03 | Envío de lotes; 202 solo tras publisher confirm |
| K05 | TelemetrySender | TelemetryGateway | ITelemetryIngest | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | MacroMeterSimNode → IngestionNode | P03 | Envío de lotes del macromedidor |
| K06 | TelemetrySender | TelemetryGateway | IFieldReportIngest | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | FieldTerminalSimNode → IngestionNode | P03 | Envío de reportes de campo |
| K07 | SmartMeterSimulator [1..*] | dataset_anual_completo/*.csv | «use» chunks | acceso por definir | Dependencia «use» | — → — | SmartMeterSimNode → DatasetHost205m05 |  | Lectura por chunks del dataset (mecanismo de acceso pendiente) |
| K08 | MacroMeterSimulator [1..*] | dataset_anual_completo/*.csv | «use» chunks | acceso por definir | Dependencia «use» | — → — | MacroMeterSimNode → DatasetHost205m05 |  | Lectura por chunks del dataset (mecanismo de acceso pendiente) |
| K09 | TelemetryGateway | DatagramValidator | IDatagramValidation | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a IngestionNode) |  | Valida lote |
| K10 | DatagramValidator | MessageRouter | IMessageRouting | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a IngestionNode) |  | Enruta lectura/evento |
| K11 | MessageRouter | EventPublisher | IEventPublishing | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a IngestionNode) |  | Publica mensajes con messageId por efecto |
| K12 | EventPublisher | AMIExchange | IAMIPublish | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1..2 → 1 | IngestionNode → MessageBrokerNode | P01 P02 P03 | Publicación durable con confirms |
| K13 | AMIExchange | TelemetryQueue | rk telemetry | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P02 | Binding exchange→cola |
| K14 | AMIExchange | FieldReportQueue | rk field | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P02 | Binding exchange→cola |
| K15 | AMIExchange | CriticalEventQueue | rk critical | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P02 | Binding exchange→cola |
| K16 | AMIExchange | AnalyticsTaskQueue | rk task | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P09 | Binding exchange→cola |
| K17 | AMIExchange | AnalyticsResultQueue (opcional) | rk result | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P09 | Binding exchange→cola |
| K18 | AMIExchange | DeadLetterQueue | x-dead-letter | AMQP (declarado en rabbitmq-definitions.json) | Binding de exchange (configuración AMQP) | — → — | (interno a MessageBrokerNode) | P03 | Dead-letter exchange → DLQ |
| K19 | TelemetryWorker [1..*] | TelemetryQueue | ITelemetryQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | OperationWorkerNode → MessageBrokerNode | P10 P03 | Consumo competidor; ACK tras persistir |
| K20 | FieldReportWorker | FieldReportQueue | IFieldReportQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1 → 1 | OperationWorkerNode → MessageBrokerNode | P02 | Consumo de reportes de campo |
| K21 | CriticalEventWorker | CriticalEventQueue | ICriticalEventQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1..2 → 1 | OperationWorkerNode → MessageBrokerNode | P02 P03 | Consumo de eventos críticos; ACK tras persistir |
| K22 | FieldReportWorker | EventProcessor | IEventProcessing | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationWorkerNode) | P08 | Delegar al Context |
| K23 | CriticalEventWorker | EventProcessor | IEventProcessing | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationWorkerNode) | P08 | Delegar al Context |
| K24 | EventProcessor | StrategyRegistry | IStrategyLookup | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationWorkerNode) | P08 | Selecciona la estrategia por event_code |
| K25 | TelemetryWorker [1..*] | OperationalPersistenceService | IOperationalPersistence | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | OperationWorkerNode → OperationalDataNode | P04 | Persistir lote de lecturas (dedupe + efecto transaccional) |
| K26 | EventProcessor | OperationalPersistenceService | IOperationalPersistence | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1..2 → 1 | OperationWorkerNode → OperationalDataNode | P04 | Persistir alarma/estado con versión |
| K27 | OperationalPersistenceService | IdempotencyGuard | IIdempotency | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationalDataNode) | P04 | Chequeo de messageId |
| K28 | IdempotencyGuard | OperationalRepositories | IRepositories | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationalDataNode) | P04 | Escritura transaccional |
| K29 | OperationalRepositories | PostgreSQL 16 (partición por tiempo) | JDBC | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a OperationalDataNode) |  | Acceso a esquemas operativos |
| K30 | GridStatePublisher | OperationalPersistenceService | IStateOutbox | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | — → — | NotificationNode → OperationalDataNode | P05 | Lee el outbox y marca publicados |
| K31 | GridStatePublisher | SubscriptionManager | ISubscriptions | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a NotificationNode) | P05 | Resuelve suscriptores por zona |
| K32 | SubscriptionManager | NotificationDispatcher | IDispatch | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a NotificationNode) | P05 | Entrega a suscriptores |
| K33 | CODMonitoringObserver | NotificationDispatcher | IGridStateStream | SSE/HTTP(S) | Conector de ensamblaje (interfaz requerida→provista) | 1 → 1..* | CODNode → NotificationNode | P05 | Suscripción por zona; Last-Event-ID al reconectar |
| K34 | CODMonitoringObserver | CODModel | IGridModel | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) | P06 | Actualiza el Model |
| K35 | CODView | CODModel | IGridModel | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) | P06 | Lee el Model |
| K36 | CODController | CODView | IRender | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) | P06 | Pide render de la vista |
| K37 | CODController | CODModel | IGridModel | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) | P06 | Modifica el Model |
| K38 | CODController | UserManagement | IUserManagement | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) |  | Sesiones, roles y zonas |
| K39 | UserManagement | PostgreSQL 16 · OrganizationDB | JDBC | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a CODNode) |  | Acceso a OrganizationDB |
| K40 | DashboardClient | CODController | IOperatorUI | HTTPS + SSE | Conector de ensamblaje (interfaz requerida→provista) | 1..30 → 1 | OperatorWorkstation → CODNode | P05 P06 | Operador: comandos REST y flujo SSE por zona autorizada |
| K41 | CODController | OperationalPersistenceService | IGridQuery | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | 1 → 1 | CODNode → OperationalDataNode | P06 | Mapa georreferenciado, estados y transición de alarma |
| K42 | CODController | EnergyAnalysisCoordinator | IAnalysisJob | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | — → — | CODNode → AnalyticsCoordinatorNode | P09 | Solicita/consulta análisis R7 |
| K43 | CODController | EnergyReportService | IBalanceQuery | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | — → — | CODNode → AnalyticsCoordinatorNode | P09 | Consulta de balances para la vista |
| K44 | ExternalAPIClient | ExternalQueryProxy | IExternalQuery | HTTPS/REST (JSON) | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | ExternalClientNode → ExternalApiNode | P07 | Consulta autenticada de calidad/continuidad/consumo |
| K45 | ExternalQueryProxy | ExternalQueryService | IExternalQuery | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a ExternalApiNode) | P07 | Delegación tras autorizar |
| K58 | ExternalQueryService | EnergyReportService | IBalanceQuery | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | — → — | ExternalApiNode → AnalyticsCoordinatorNode | P07 | Historial de consumo (R14) desde balances mensuales, sin acceso directo a la BD |
| K46 | ExternalQueryService | OperationalPersistenceService | IGridQuery | HTTP/REST | Conector de ensamblaje (interfaz requerida→provista) | — → — | ExternalApiNode → OperationalDataNode | P07 | Lectura sin acceso directo a la BD |
| K47 | HistoricalDataLoader | dataset_anual_completo/*.csv | «use» chunks | acceso local (mismo nodo) | Dependencia «use» | — → — | (interno a DatasetHost205m05) |  | Lectura por streaming del CSV |
| K48 | HistoricalDataLoader | PostgreSQL 16 (partición por tiempo) | IBulkLoad | JDBC/COPY · PostgreSQL/TCP | Conector de ensamblaje (interfaz requerida→provista) | — → — | DatasetHost205m05 → HistoricalDataNode |  | Carga masiva al histórico |
| K49 | EnergyAnalysisCoordinator | AnalyticsTaskQueue | IAnalyticsTaskQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1 → 1 | AnalyticsCoordinatorNode → MessageBrokerNode | P09 | Publica tareas por grupo de transformadores |
| K50 | EnergyAnalysisWorker [1..*] | AnalyticsTaskQueue | IAnalyticsTaskQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | AnalyticsWorkerNode → MessageBrokerNode | P09 P10 | Consume tareas (competidores) |
| K51 | EnergyAnalysisWorker [1..*] | AnalyticsResultQueue (opcional) | IAnalyticsResultQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | AnalyticsWorkerNode → MessageBrokerNode | P09 | Publica resultado parcial |
| K52 | ResultAggregator | AnalyticsResultQueue (opcional) | IAnalyticsResultQueue | AMQP | Conector de ensamblaje (interfaz requerida→provista) | — → — | AnalyticsCoordinatorNode → MessageBrokerNode | P09 | Consume resultados parciales |
| K53 | EnergyAnalysisWorker [1..*] | PostgreSQL 16 (partición por tiempo) | IHistoricalRead | JDBC · PostgreSQL/TCP | Conector de ensamblaje (interfaz requerida→provista) | 1..* → 1 | AnalyticsWorkerNode → HistoricalDataNode | P09 | Lee lecturas del grupo asignado |
| K54 | MonthlyBalanceRepository | PostgreSQL 16 (partición por tiempo) | JDBC | PostgreSQL/TCP | Conector de ensamblaje (interfaz requerida→provista) | — → — | AnalyticsCoordinatorNode → HistoricalDataNode |  | Lee topología y guarda balance |
| K55 | ResultAggregator | MonthlyBalanceRepository | IMonthlyBalance | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a AnalyticsCoordinatorNode) | P09 | Escribe balance consolidado |
| K56 | EnergyReportService | MonthlyBalanceRepository | IMonthlyBalance | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a AnalyticsCoordinatorNode) |  | Lee balance |
| K57 | EnergyAnalysisCoordinator | MonthlyBalanceRepository | IMonthlyBalance | llamada local (mismo entorno/nodo) | Conector de ensamblaje (interfaz requerida→provista) | — → — | (interno a AnalyticsCoordinatorNode) | P09 | Lee topología para dividir tareas |
| M01 | sm-sim.jar | SmartMeterSimulator [1..*] | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a SmartMeterSimNode) |  |  |
| M02 | mm-sim.jar | MacroMeterSimulator [1..*] | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a MacroMeterSimNode) |  |  |
| M03 | ft-sim.jar | FieldTerminalSimulator | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a FieldTerminalSimNode) |  |  |
| M04 | TelemetrySender | pending.journal | «use» | acceso local (mismo nodo) | Dependencia «use» | — → — | (interno a SmartMeterSimNode) |  |  |
| M05 | TelemetrySender | pending.journal | «use» | acceso local (mismo nodo) | Dependencia «use» | — → — | (interno a MacroMeterSimNode) |  |  |
| M06 | TelemetrySender | pending.journal | «use» | acceso local (mismo nodo) | Dependencia «use» | — → — | (interno a FieldTerminalSimNode) |  |  |
| M07 | telemetry-gateway.jar | TelemetryGateway | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a IngestionNode) |  |  |
| M08 | telemetry-worker.jar | TelemetryWorker [1..*] | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a OperationWorkerNode) |  |  |
| M09 | event-worker.jar | FieldReportWorker | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a OperationWorkerNode) |  |  |
| M10 | operational-persistence.jar | OperationalPersistenceService | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a OperationalDataNode) |  |  |
| M11 | notification-service.jar | GridStatePublisher | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a NotificationNode) |  |  |
| M12 | cod-web.war | CODMonitoringObserver | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a CODNode) |  |  |
| M13 | cod-dashboard (HTML/JS) | DashboardClient | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a OperatorWorkstation) |  |  |
| M14 | external-api.jar | ExternalQueryProxy | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a ExternalApiNode) |  |  |
| M15 | historical-loader.jar | HistoricalDataLoader | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a DatasetHost205m05) |  |  |
| M16 | energy-analysis-worker.jar | EnergyAnalysisWorker [1..*] | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a AnalyticsWorkerNode) |  |  |
| M17 | energy-analysis-service.jar | EnergyAnalysisCoordinator | «manifest» | acceso local (mismo nodo) | Manifestación «manifest» | — → — | (interno a AnalyticsCoordinatorNode) |  |  |

## 7. Coordenadas de los nodos (rejilla de 10 px, esquina superior izquierda de la cara frontal)

Coinciden con `SmartGrid_Deployment.drawio` (el `.drawio` usa y−10 para el borde superior del cubo).

| Nodo | x | y | ancho | alto |
|---|---|---|---|---|
| SmartMeterSimNode | 140 | 150 | 380 | 490 |
| MacroMeterSimNode | 140 | 690 | 380 | 490 |
| FieldTerminalSimNode | 140 | 1230 | 380 | 490 |
| IngestionNode | 690 | 500 | 380 | 610 |
| MessageBrokerNode | 1240 | 150 | 620 | 810 |
| OperationWorkerNode | 2030 | 150 | 380 | 970 |
| OperationalDataNode | 2580 | 150 | 380 | 980 |
| NotificationNode | 3130 | 150 | 380 | 510 |
| CODNode | 3680 | 150 | 380 | 860 |
| OperatorWorkstation | 4230 | 150 | 380 | 310 |
| ExternalApiNode | 3130 | 740 | 380 | 410 |
| ExternalClientNode | 4230 | 860 | 380 | 230 |
| DatasetHost205m05 | 140 | 1900 | 380 | 390 |
| HistoricalDataNode | 690 | 1900 | 380 | 370 |
| AnalyticsWorkerNode | 1240 | 1900 | 380 | 310 |
| AnalyticsCoordinatorNode | 2580 | 1900 | 380 | 610 |

## 8. Inventario de elementos


| ID | Tipo UML | Nombre | Nodo › entorno | Responsabilidad | Interfaces | Artefacto que lo manifiesta | Patrón |
|---|---|---|---|---|---|---|---|
| N_SM | Node «device» | SmartMeterSimNode | — | Host del simulador SmartMeterSimulator (dispositivo simulado, no hardware real) [[1..N] instancias simuladas · Flynn: SISD (dispositivo lógico)] |  |  |  |
| E_SM | ExecutionEnvironment | JVM 17 | SmartMeterSimNode |  |  |  |  |
| A_SM_jar | Artifact | sm-sim.jar | SmartMeterSimNode › JVM 17 | Artefacto ejecutable del simulador (propuesto; no hay código confirmado) |  | manifiesta: SmartMeterSimulator [1..*], TelemetrySender |  |
| C_SM_sim | Component | SmartMeterSimulator [1..*] | SmartMeterSimNode › JVM 17 | Genera datagramas R12 por medidor lógico a partir del dataset | requiere IDatagramSink | sm-sim.jar |  |
| C_SM_snd | Component | TelemetrySender | SmartMeterSimNode › JVM 17 | Envía lotes por HTTP, espera 202 tras confirm durable, reintenta desde el journal (P03) | provee IDatagramSink; requiere ITelemetryIngest/IFieldReportIngest | sm-sim.jar | P03 |
| A_SM_jrn | Artifact «file» | pending.journal | SmartMeterSimNode › JVM 17 | Almacén local durable de mensajes pendientes (PendingMessageStore, propuesto) |  |  |  |
| N_MM | Node «device» | MacroMeterSimNode | — | Host del simulador MacroMeterSimulator (dispositivo simulado, no hardware real) [[1..N] instancias simuladas · Flynn: SISD (dispositivo lógico)] |  |  |  |
| E_MM | ExecutionEnvironment | JVM 17 | MacroMeterSimNode |  |  |  |  |
| A_MM_jar | Artifact | mm-sim.jar | MacroMeterSimNode › JVM 17 | Artefacto ejecutable del simulador (propuesto; no hay código confirmado) |  | manifiesta: MacroMeterSimulator [1..*], TelemetrySender |  |
| C_MM_sim | Component | MacroMeterSimulator [1..*] | MacroMeterSimNode › JVM 17 | Genera datagramas del macromedidor por transformador a partir del dataset | requiere IDatagramSink | mm-sim.jar |  |
| C_MM_snd | Component | TelemetrySender | MacroMeterSimNode › JVM 17 | Envía lotes por HTTP, espera 202 tras confirm durable, reintenta desde el journal (P03) | provee IDatagramSink; requiere ITelemetryIngest/IFieldReportIngest | mm-sim.jar | P03 |
| A_MM_jrn | Artifact «file» | pending.journal | MacroMeterSimNode › JVM 17 | Almacén local durable de mensajes pendientes (PendingMessageStore, propuesto) |  |  |  |
| N_FT | Node «device» | FieldTerminalSimNode | — | Host del simulador FieldTerminalSimulator (dispositivo simulado, no hardware real) [[1..N] instancias simuladas · Flynn: SISD (dispositivo lógico)] |  |  |  |
| E_FT | ExecutionEnvironment | JVM 17 | FieldTerminalSimNode |  |  |  |  |
| A_FT_jar | Artifact | ft-sim.jar | FieldTerminalSimNode › JVM 17 | Artefacto ejecutable del simulador (propuesto; no hay código confirmado) |  | manifiesta: FieldTerminalSimulator, TelemetrySender |  |
| C_FT_sim | Component | FieldTerminalSimulator | FieldTerminalSimNode › JVM 17 | Genera reportes de campo (R1/R2); simula la terminal física sin construir hardware | requiere IDatagramSink | ft-sim.jar |  |
| C_FT_snd | Component | TelemetrySender | FieldTerminalSimNode › JVM 17 | Envía lotes por HTTP, espera 202 tras confirm durable, reintenta desde el journal (P03) | provee IDatagramSink; requiere ITelemetryIngest/IFieldReportIngest | ft-sim.jar | P03 |
| A_FT_jrn | Artifact «file» | pending.journal | FieldTerminalSimNode › JVM 17 | Almacén local durable de mensajes pendientes (PendingMessageStore, propuesto) |  |  |  |
| N_ING | Node «device» | IngestionNode | — | Nodo de ingesta; se replica detrás de un balanceador solo si QAW-01 lo exige (pendiente) [[1..2] objetivo · 1 prototipo] |  |  |  |
| E_ING | ExecutionEnvironment | JVM 17 + contenedor servlet (versión pendiente) | IngestionNode |  |  |  |  |
| A_ING_jar | Artifact | telemetry-gateway.jar | IngestionNode › JVM 17 + contenedor servlet (versión pendiente) | Artefacto del gateway (propuesto) |  | manifiesta: TelemetryGateway, DatagramValidator, MessageRouter, EventPublisher |  |
| C_GW | Component | TelemetryGateway | IngestionNode › JVM 17 + contenedor servlet (versión pendiente) | Punto único HTTP de entrada; responde 202 solo tras publisher confirm | provee ITelemetryIngest, IFieldReportIngest; requiere IDatagramValidation | telemetry-gateway.jar | P01 |
| C_VAL | Component | DatagramValidator | IngestionNode › JVM 17 + contenedor servlet (versión pendiente) | Valida y extrae campos R12; rechaza lotes inválidos | provee IDatagramValidation | telemetry-gateway.jar |  |
| C_RTR | Component | MessageRouter | IngestionNode › JVM 17 + contenedor servlet (versión pendiente) | Asigna messageId por efecto; separa lectura y evento para no perder una rama | provee IMessageRouting | telemetry-gateway.jar |  |
| C_PUB | Component | EventPublisher | IngestionNode › JVM 17 + contenedor servlet (versión pendiente) | Publica en el exchange con confirms; coordina lectura+evento | provee IEventPublishing; requiere IAMIPublish | telemetry-gateway.jar | P02 |
| N_BRK | Node «device» | MessageBrokerNode | — | Un solo broker en el prototipo: NO tolera pérdida del nodo sin redundancia real (decisión pendiente) [[3] objetivo (clúster) · 1 prototipo] |  |  |  |
| E_BRK | ExecutionEnvironment | RabbitMQ (AMQP 0-9-1, versión pendiente) | MessageBrokerNode |  |  |  |  |
| A_BRK_def | Artifact | rabbitmq-definitions.json | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Topología declarativa de exchange, colas, bindings y DLX (propuesto) |  |  |  |
| C_EX | Component «exchange» | AMIExchange | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Exchange durable; enruta por routing key a las colas | provee IAMIPublish |  | P01 |
| Q_TEL | Component «queue» | TelemetryQueue | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Lecturas; consumida por TelemetryWorker [1..*] (Competing Consumers) | provee ITelemetryQueue |  | P10 |
| Q_FLD | Component «queue» | FieldReportQueue | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Reportes de campo | provee IFieldReportQueue |  | P02 |
| Q_CRT | Component «queue» | CriticalEventQueue | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Eventos críticos (Last Gasp, tamper, caída de tensión, sobrecarga) | provee ICriticalEventQueue |  | P02 |
| Q_ATK | Component «queue» | AnalyticsTaskQueue | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Tareas R7 por grupo de transformadores | provee IAnalyticsTaskQueue |  | P09 |
| Q_ARS | Component «queue» | AnalyticsResultQueue (opcional) | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Resultados parciales R7 | provee IAnalyticsResultQueue |  | P09 |
| Q_DLQ | Component «queue» | DeadLetterQueue | MessageBrokerNode › RabbitMQ (AMQP 0-9-1, versión pendiente) | Mensajes rechazados o vencidos tras reintentos |  |  | P03 |
| N_OPS | Node «device» | OperationWorkerNode | — | Procesamiento operativo; la replicación del worker de telemetría implementa Competing Consumers [[1..N] objetivo · contenedores en prototipo · Flynn: MIMD] |  |  |  |
| E_TW | ExecutionEnvironment | JVM 17 · TelemetryWorkerRuntime [1..*] | OperationWorkerNode |  |  |  |  |
| A_TW_jar | Artifact | telemetry-worker.jar | OperationWorkerNode › JVM 17 · TelemetryWorkerRuntime [1..*] | Artefacto del worker de telemetría (propuesto) |  | manifiesta: TelemetryWorker [1..*] |  |
| C_TW | Component | TelemetryWorker [1..*] | OperationWorkerNode › JVM 17 · TelemetryWorkerRuntime [1..*] | Consumidor competidor: persiste lecturas y hace ACK después de confirmar la persistencia | requiere ITelemetryQueue, IOperationalPersistence | telemetry-worker.jar | P10 |
| E_EW | ExecutionEnvironment | JVM 17 · EventWorkerRuntime [1..2] | OperationWorkerNode |  |  |  |  |
| A_EW_jar | Artifact | event-worker.jar | OperationWorkerNode › JVM 17 · EventWorkerRuntime [1..2] | Artefacto con workers y estrategias concretas (propuesto) |  | manifiesta: FieldReportWorker, CriticalEventWorker, EventProcessor, StrategyRegistry |  |
| C_FW | Component | FieldReportWorker | OperationWorkerNode › JVM 17 · EventWorkerRuntime [1..2] | Consume reportes de campo | requiere IFieldReportQueue, IEventProcessing | event-worker.jar | P02 |
| C_CW | Component | CriticalEventWorker | OperationWorkerNode › JVM 17 · EventWorkerRuntime [1..2] | Consume eventos críticos; prioridad sobre telemetría | requiere ICriticalEventQueue, IEventProcessing | event-worker.jar | P02 |
| C_EP | Component | EventProcessor | OperationWorkerNode › JVM 17 · EventWorkerRuntime [1..2] | Context de Strategy: elige la estrategia por event_code y actualiza estado/alarma | provee IEventProcessing; requiere IStrategyLookup, IOperationalPersistence | event-worker.jar | P08 |
| C_SR | Component | StrategyRegistry | OperationWorkerNode › JVM 17 · EventWorkerRuntime [1..2] | Registro event_code → EventProcessingStrategy (configuración, QAW-05) | provee IStrategyLookup | event-worker.jar | P08 |
| N_DAT | Node «device» | OperationalDataNode | — | Almacenamiento operativo; separado del histórico analítico [objetivo: primario+réplica · 1 prototipo] |  |  |  |
| E_PER | ExecutionEnvironment | JVM 17 · PersistenceRuntime | OperationalDataNode |  |  |  |  |
| A_PER_jar | Artifact | operational-persistence.jar | OperationalDataNode › JVM 17 · PersistenceRuntime | Artefacto del servicio de persistencia (propuesto) |  | manifiesta: OperationalPersistenceService, IdempotencyGuard, OperationalRepositories |  |
| C_PS | Component | OperationalPersistenceService | OperationalDataNode › JVM 17 · PersistenceRuntime | Única puerta a la BD operativa; transacción: dedupe + efecto + outbox | provee IOperationalPersistence, IGridQuery, IStateOutbox | operational-persistence.jar |  |
| C_IG | Component | IdempotencyGuard | OperationalDataNode › JVM 17 · PersistenceRuntime | Rechaza messageId ya procesado dentro de la misma transacción | provee IIdempotency | operational-persistence.jar | P04 |
| C_REP | Component | OperationalRepositories | OperationalDataNode › JVM 17 · PersistenceRuntime | Telemetry/Alert/GridTopology/ProcessedMessage/StateOutbox repositories | provee IRepositories | operational-persistence.jar |  |
| E_PG | ExecutionEnvironment | PostgreSQL 16 (partición por tiempo) | OperationalDataNode | Prototipo: una instancia con particionado declarativo (NO físicamente distribuido) |  |  |  |
| S_TEL | Artifact «schema» | telemetry (RANGE mensual) | OperationalDataNode › PostgreSQL 16 (partición por tiempo) | Lecturas particionadas por mes |  |  |  |
| S_ALR | Artifact «schema» | alerts · grid_state (version) | OperationalDataNode › PostgreSQL 16 (partición por tiempo) | Alarmas y estado con versión/tiempo contra desorden |  |  |  |
| S_TOP | Artifact «schema» | grid_topology | OperationalDataNode › PostgreSQL 16 (partición por tiempo) | Catálogo de red (circuito→transformador→medidor) |  |  |  |
| S_PRC | Artifact «schema» | processed_messages | OperationalDataNode › PostgreSQL 16 (partición por tiempo) | IDs procesados por efecto/consumidor |  |  |  |
| S_OUT | Artifact «schema» | state_outbox | OperationalDataNode › PostgreSQL 16 (partición por tiempo) | Cambios de estado pendientes de publicar |  |  |  |
| N_NOT | Node «device» | NotificationNode | — | Nodo propio de notificaciones: separa la difusión de estados del procesamiento de telemetría [1] |  |  |  |
| E_NOT | ExecutionEnvironment | JVM 17 | NotificationNode |  |  |  |  |
| A_NOT_jar | Artifact | notification-service.jar | NotificationNode › JVM 17 | Artefacto del servicio de notificación (propuesto) |  | manifiesta: GridStatePublisher, SubscriptionManager, NotificationDispatcher |  |
| C_GSP | Component | GridStatePublisher | NotificationNode › JVM 17 | Subject: lee el outbox y notifica cambios de estado | requiere IStateOutbox | notification-service.jar | P05 |
| C_SUB | Component | SubscriptionManager | NotificationNode › JVM 17 | Suscripciones por zona autorizada | provee ISubscriptions | notification-service.jar | P05 |
| C_DSP | Component | NotificationDispatcher | NotificationNode › JVM 17 | Entrega SSE; recupera estado con Last-Event-ID al reconectar | provee IDispatch, IGridStateStream | notification-service.jar | P05 |
| N_COD | Node «device» | CODNode | — | Centro de operación; sirve la UI a 30 operadores [1] |  |  |  |
| E_COD | ExecutionEnvironment | JVM 17 / Apache Tomcat | CODNode |  |  |  |  |
| A_COD_war | Artifact | cod-web.war | CODNode › JVM 17 / Apache Tomcat | Artefacto web del COD (propuesto) |  | manifiesta: CODMonitoringObserver, CODModel, CODView, CODController, UserManagement |  |
| C_OBS | Component | CODMonitoringObserver | CODNode › JVM 17 / Apache Tomcat | Observer: una suscripción SSE por zona; actualiza el Model | requiere IGridStateStream, IGridModel | cod-web.war | P05 |
| C_MOD | Component | CODModel | CODNode › JVM 17 / Apache Tomcat | Model: estado, alarmas y asignaciones | provee IGridModel | cod-web.war | P06 |
| C_VW | Component | CODView | CODNode › JVM 17 / Apache Tomcat | View: dashboard, alarmas y balances R7 | provee IRender; requiere IGridModel | cod-web.war | P06 |
| C_CTL | Component | CODController | CODNode › JVM 17 / Apache Tomcat | Controller: monitoreo, alarmas, analítica; decide qué zonas ve cada operador | provee IOperatorUI; requiere IGridQuery, IAnalysisJob, IBalanceQuery, IUserManagement | cod-web.war | P06 |
| C_USR | Component | UserManagement | CODNode › JVM 17 / Apache Tomcat | Usuarios, roles, sesiones y asignación zona/circuito (R3, R8, R10) | provee IUserManagement | cod-web.war |  |
| E_ORG | ExecutionEnvironment | PostgreSQL 16 · OrganizationDB | CODNode |  |  |  |  |
| S_ORG | Artifact «schema» | organization (users, roles, zones) | CODNode › PostgreSQL 16 · OrganizationDB | Usuarios, roles y asignaciones de zona |  |  |  |
| N_WS | Node «device» | OperatorWorkstation | — | Estación del operador [[1..30] operadores simultáneos (R9)] |  |  |  |
| E_WS | ExecutionEnvironment | Web browser | OperatorWorkstation |  |  |  |  |
| A_WS_bundle | Artifact | cod-dashboard (HTML/JS) | OperatorWorkstation › Web browser | Bundle servido por el COD (propuesto) |  | manifiesta: DashboardClient |  |
| C_DASH | Component | DashboardClient | OperatorWorkstation › Web browser | Cliente web del operador (mapa de Cali, alarmas) | requiere IOperatorUI | cod-dashboard (HTML/JS) |  |
| N_API | Node «device» | ExternalApiNode | — | API R14: los clientes externos no tocan las BD [1] |  |  |  |
| E_API | ExecutionEnvironment | JVM 17 | ExternalApiNode |  |  |  |  |
| A_API_jar | Artifact | external-api.jar | ExternalApiNode › JVM 17 | Artefacto de la API externa (propuesto) |  | manifiesta: ExternalQueryProxy, ExternalQueryService |  |
| C_PRX | Component | ExternalQueryProxy | ExternalApiNode › JVM 17 | Proxy: autenticación, autorización y límites antes del servicio real | provee IExternalQuery; requiere IExternalQuery | external-api.jar | P07 |
| C_ESV | Component | ExternalQueryService | ExternalApiNode › JVM 17 | RealSubject: arma respuestas JSON estables (calidad, continuidad, consumo) | provee IExternalQuery; requiere IGridQuery, IBalanceQuery | external-api.jar | P07 |
| N_EXT | Node «device» | ExternalClientNode | — | Consumidor externo [[1..*]] |  |  |  |
| E_EXT | ExecutionEnvironment | HTTP client | ExternalClientNode |  |  |  |  |
| C_EXC | Component | ExternalAPIClient | ExternalClientNode › HTTP client | Cliente externo autorizado (ciudadano, empresa, ente regulador) | requiere IExternalQuery |  |  |
| N_DS | Node «device» | DatasetHost205m05 | — | Máquina del dataset; el procesamiento ocurre aquí, no en equipos personales [1 (máquina 205m05)] |  |  |  |
| E_DS | ExecutionEnvironment | JVM 17 | DatasetHost205m05 |  |  |  |  |
| A_DS_jar | Artifact | historical-loader.jar | DatasetHost205m05 › JVM 17 | Artefacto del cargador histórico (propuesto) |  | manifiesta: HistoricalDataLoader |  |
| C_LDR | Component | HistoricalDataLoader | DatasetHost205m05 › JVM 17 | ETL por streaming/chunks; corre junto al dato para no copiar 45 GB | requiere IBulkLoad | historical-loader.jar |  |
| A_DS_csv | Artifact «file» | dataset_anual_completo/*.csv | DatasetHost205m05 › JVM 17 | Dataset anual (solo lectura; estructura aún sin inspeccionar) |  |  |  |
| N_HST | Node «device» | HistoricalDataNode | — | HistoricalDataStore separado del almacén operativo [objetivo: primario+réplica · 1 prototipo] |  |  |  |
| E_HST | ExecutionEnvironment | PostgreSQL 16 (partición por tiempo) | HistoricalDataNode | Prototipo: instancia única, particionada; no físicamente distribuida |  |  |  |
| S_HIS | Artifact «schema» | historical_readings (RANGE mensual) | HistoricalDataNode › PostgreSQL 16 (partición por tiempo) | Lecturas históricas particionadas por mes |  |  |  |
| S_HTP | Artifact «schema» | topology_catalog | HistoricalDataNode › PostgreSQL 16 (partición por tiempo) | Circuito→transformador→macromedidor→medidores |  |  |  |
| S_BAL | Artifact «schema» | monthly_balance | HistoricalDataNode › PostgreSQL 16 (partición por tiempo) | Balance y % de pérdidas por transformador/circuito/mes |  |  |  |
| N_AW | Node «device» | AnalyticsWorkerNode | — | Réplicas independientes, cada una con su tarea y datos; sin vectorización explícita [[1..N] objetivo · contenedores en prototipo · Flynn: MIMD (SIMD no aplicado)] |  |  |  |
| E_AW | ExecutionEnvironment | JVM 17 · [1..*] | AnalyticsWorkerNode |  |  |  |  |
| A_AW_jar | Artifact | energy-analysis-worker.jar | AnalyticsWorkerNode › JVM 17 · [1..*] | Artefacto del worker analítico (propuesto) |  | manifiesta: EnergyAnalysisWorker [1..*] |  |
| C_AW | Component | EnergyAnalysisWorker [1..*] | AnalyticsWorkerNode › JVM 17 · [1..*] | Calcula energía mensual y pérdidas de su grupo de transformadores | requiere IAnalyticsTaskQueue, IAnalyticsResultQueue, IHistoricalRead | energy-analysis-worker.jar | P09 |
| N_ACO | Node «device» | AnalyticsCoordinatorNode | — | Coordinación, agregación y reportes R7 [1 · Flynn: coordinación (no clasificado)] |  |  |  |
| E_ACO | ExecutionEnvironment | JVM 17 | AnalyticsCoordinatorNode |  |  |  |  |
| A_ACO_jar | Artifact | energy-analysis-service.jar | AnalyticsCoordinatorNode › JVM 17 | Artefacto del servicio analítico (propuesto) |  | manifiesta: EnergyAnalysisCoordinator, ResultAggregator, MonthlyBalanceRepository, EnergyReportService |  |
| C_COO | Component | EnergyAnalysisCoordinator | AnalyticsCoordinatorNode › JVM 17 | Divide el año en tareas por grupo de transformadores y las publica | provee IAnalysisJob; requiere IAnalyticsTaskQueue | energy-analysis-service.jar | P09 |
| C_AGG | Component | ResultAggregator | AnalyticsCoordinatorNode › JVM 17 | Consolida resultados parciales antes de dividir (circuito = suma de energías) | requiere IAnalyticsResultQueue, IMonthlyBalance | energy-analysis-service.jar | P09 |
| C_MBR | Component | MonthlyBalanceRepository | AnalyticsCoordinatorNode › JVM 17 | Acceso al balance mensual y topología históricos | provee IMonthlyBalance | energy-analysis-service.jar |  |
| C_ERS | Component | EnergyReportService | AnalyticsCoordinatorNode › JVM 17 | Entrega balances y críticos ordenados (umbral configurable; decisión pendiente) | provee IBalanceQuery; requiere IMonthlyBalance | energy-analysis-service.jar |  |

## 9. Validación y límites

Ver `DECISIONES_ARQUITECTONICAS.md §9`. Resumen: el trazado se verificó geométricamente con un script propio; el `.drawio` se validó como XML y contra el modelo; el `.puml` **no pudo renderizarse** en esta sesión (sin PlantUML ni Graphviz) y el `.drawio` no se abrió en la aplicación; el `.vpp` generado no se abrió en Visual Paradigm.
