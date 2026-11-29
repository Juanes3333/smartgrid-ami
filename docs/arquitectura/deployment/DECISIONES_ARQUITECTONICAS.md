# Decisiones arquitectónicas — Deployment distribuido Smart Grid AMI

Estado: **propuesta de diseño del equipo, pendiente de acuerdo**. No hay código implementado, mediciones ni retroalimentación docente específica detrás de este documento. Las metas QAW son las del DOCX v4 (metas, no resultados). Los patrones, tecnologías y cifras de prototipo se marcan como *propuesta* hasta que el equipo los confirme con el código real.

Diagrama: `SmartGrid_Deployment.png/.svg` (vista previa global), `SmartGrid_Deployment_Nodos.png/.svg` (vista complementaria de nodos y caminos), `.drawio` (editable, 2 páginas), `.puml` (editable, 2 bloques). Cómo construirlo en Visual Paradigm y tablas completas de inventario y conexiones: `GUIA_VISUAL_PARADIGM.md`.

## 0. Insumos usados y ausentes

| Insumo | Uso |
|---|---|
| `Proyecto_Final_SmartGrid_AMI.pdf` | Autoridad sobre alcance: Deployment UML 2.5 multinodo con Flynn, nodos de borde/simuladores (SISD), clústeres de ingesta/colas y procesamiento analítico paralelo (MIMD/SIMD), almacenamiento distribuido/particionado, artefactos y protocolos. |
| `Parcial_2_SmartGrid_AMI.pdf`, `CONTEXTO_PROYECTO.md` | Requerimientos R1–R15 y cifras del enunciado. |
| `Informe_Arquitectura_SmartGrid_AMI_v4.docx` | Drivers D1–D6, QAW-01…06, 8 patrones de partida, ajustes propuestos al Deployment. No se modificó. |
| **Ausentes** | `PROMPT.md` (citado por `CLAUDE.md`) y `SmartGrid_Deployment_refinado.puml/.drawio` (iteración preliminar opcional): no estaban en la carpeta; no se inventó su contenido. |

Conflicto a tener presente: el PDF pide "MIMD / SIMD" en el procesamiento analítico; este diseño declara **MIMD y no SIMD** porque no hay vectorización real que lo respalde (§6).

## 1. Estilos arquitectónicos (propuesta)

1. **Distribuida basada en servicios**: ingesta, mensajería, procesamiento operativo, datos operativos, notificación/COD/API y analítica son unidades de despliegue separadas; solo se replica lo que lo justifica (workers). Dirige D2, D6.
2. **Orientada a eventos con mensajería asíncrona**: colas por tipo entre ingesta y procesamiento. D1, D2, D3.
3. **Separación operación / analítica / presentación**: el corredor R7 tiene su propio almacén histórico, coordinador y workers; el COD no consulta datos analíticos directamente sino a través de `EnergyReportService`. D4 frente a D3.
4. **Procesamiento paralelo (MIMD)** en consumidores competidores y workers analíticos.
5. **Capas dentro de servicios** (MVC en COD, Strategy en el procesador de eventos, Proxy en la API externa), sin convertir cada clase en un microservicio.

Viabilidad para tres personas: 16 nodos lógicos se colapsan en un prototipo de **Docker Compose** de unos 14 contenedores (más réplicas) (ver §4.3). Propuesta de reparto (a confirmar): Persona 3 → edge, ingesta, broker, workers y pruebas de carga; Persona 2 → corredor analítico, dataset y almacén histórico; Persona 1 → arquitectura, UML, COD/notificación/API según capacidad. Es una propuesta, no una asignación acordada.

## 2. Decisiones de diseño y alternativas

| ID | Decisión | Alternativa descartada | Motivo | Riesgo / costo |
|---|---|---|---|---|
| DA-01 | Sin switch en el modelo; conectores con protocolo explícito | Mantener `NetDevice-Switch` con `«eth»` | El switch no es una decisión de arquitectura y ocultaba el protocolo. | Si se exige un camino por par de nodos hay que agregarlo (DP-12). |
| DA-02 | Un `TelemetryGateway` único que valida, enruta y publica | `IngestionProxy` + `TelemetryIngestor` + `IdempotentReceiver` separados | Menos saltos y un solo punto de *publisher confirm*. | El gateway concentra la entrada; replicable detrás de un balanceador (DP-15). |
| DA-03 | Idempotencia en el servicio de persistencia (`IdempotencyGuard`), dentro de la transacción | Idempotencia en ingesta | Dedupe y efecto de negocio deben ser atómicos; los reintentos reaparecen en el consumidor, no en la ingesta. | El servicio de persistencia es parte de la ruta crítica. |
| DA-04 | Colas por tipo: `TelemetryQueue`, `FieldReportQueue`, `CriticalEventQueue`, `AnalyticsTaskQueue`, `AnalyticsResultQueue` (opcional) y `DeadLetterQueue` | Una cola única | Aisla alarmas de telemetría masiva (D1/D3) y permite escalar cada consumidor. | Más topología que mantener. |
| DA-05 | `TelemetryWorker [1..*]` replicable; `CriticalEventWorker`/`FieldReportWorker` en otro entorno | Un solo pipeline | Competing Consumers solo donde hay volumen; alarmas con recursos propios. | Orden entre mensajes de un mismo medidor no está garantizado: se controla con versión (§4). |
| DA-06 | Strategy en `EventProcessor` (no Pipes and Filters) | Pipeline fijo | Nuevo código de evento = nueva estrategia + registro (QAW-05). | Registro y configuración adicionales. |
| DA-07 | `OperationalPersistenceService` como única puerta a la BD operativa | Cada worker con JDBC directo | Transacción única (dedupe+efecto+outbox) y acceso controlado para COD/API. | Salto HTTP adicional; evaluar en QAW-01 (DP-03). |
| DA-08 | `NotificationNode` propio alimentado por **outbox** | Publicar desde el worker | Evita perder notificaciones si el worker falla entre commit y publicación. | Latencia de sondeo del outbox; medir en QAW-03. |
| DA-09 | `CODMonitoringObserver` en el servidor COD (una suscripción SSE por zona) y fan-out a 30 navegadores | Cada navegador suscrito directo a `NotificationNode` | La autorización por zona vive en el COD (`UserManagement`/`OrganizationDB`). | Dos saltos SSE; alternativa en DP-05. |
| DA-10 | `ExternalApiNode` con `ExternalQueryProxy` → `ExternalQueryService` | Exponer `PersistenceAPI` | R14: clientes externos sin acceso directo a BD y con contrato estable. | Un salto más. |
| DA-11 | Almacén histórico separado y particionado por mes; `HistoricalDataLoader` en la máquina del dataset (205m05) | ETL desde el nodo analítico | No mover 45 GB; procesar donde está el dato. | Acoplamiento con 205m05 y su disponibilidad (DP-08). |
| DA-12 | Analítica por colas AMQP (`AnalyticsTaskQueue`/`AnalyticsResultQueue`) | Llamadas directas `getTask/addPartialResult` | Reutiliza el broker y Competing Consumers; reintento de tareas. | El broker pasa a ser parte de la ruta analítica. |
| DA-13 | `pending.journal` como almacén local durable en cada simulador (`PendingMessageStore`) | `Outbox` como componente | Es un artefacto de datos, no lógica de negocio. | Formato por definir. |

## 3. Fichas de los 10 patrones (propuestos)

Convenciones: *Drivers/QAW* según DOCX v4. "Prueba" es la prueba verificable a ejecutar; **no hay resultados**. Se conservan ocho patrones del DOCX; P08 sustituye a Pipes and Filters y P10 es nuevo.

### P01 — Broker

| Campo | Contenido |
|---|---|
| Problema | El gateway y los workers no pueden depender de la disponibilidad ni del número de los demás; agregar un consumidor no debería tocar al productor. |
| Drivers | D2 (escalabilidad), D6 (modificabilidad). |
| QAW | QAW-01, QAW-05. |
| Fuerzas | Desacople y reparto de carga vs dependencia de un componente intermedio y su operación. |
| Participantes canónicos | Producer, Broker, Consumer. |
| Mapeo a componentes | Producer = `EventPublisher` (en `TelemetryGateway`); Broker = `AMIExchange` + colas en RabbitMQ; Consumers = `TelemetryWorker`, `CriticalEventWorker`, `FieldReportWorker`, `EnergyAnalysisWorker`. |
| Ubicación | `MessageBrokerNode › RabbitMQ`; artefacto `rabbitmq-definitions.json`. |
| Funcionamiento | El publisher entrega al exchange con una routing key; el exchange enruta a la cola; el consumidor la lee. Bindings declarados en `rabbitmq-definitions.json`. |
| Ventajas | Productor y consumidores evolucionan por separado; permite replicar consumidores. |
| Limitaciones | En el prototipo hay un solo broker: su caída detiene el flujo y no tolera la pérdida del nodo. |
| Trade-offs | Escalabilidad/modificabilidad vs complejidad operativa y un salto de red adicional. |
| Alternativas | Llamadas REST directas gateway→worker; cola en memoria (pierde mensajes); Kafka (más pesado para el alcance). |
| Prueba verificable | Agregar un consumidor y medir cuántos módulos productivos cambian (QAW-05: ≤ 2); throughput de QAW-01 con y sin broker intermedio si el equipo quiere cuantificar el costo. |

### P02 — Asynchronous Queuing

| Campo | Contenido |
|---|---|
| Problema | Las ráfagas de telemetría superan momentáneamente la capacidad de persistencia, y las alarmas no deben esperar detrás de lecturas masivas. |
| Drivers | D2, D3. |
| QAW | QAW-01, QAW-03. |
| Fuerzas | Absorber picos vs acumular espera; prioridad de alarmas vs complejidad de más colas. |
| Participantes canónicos | Productor, cola, consumidor. |
| Mapeo a componentes | `EventPublisher` → `TelemetryQueue` / `FieldReportQueue` / `CriticalEventQueue` → workers. |
| Ubicación | `MessageBrokerNode`; consumidores en `OperationWorkerNode`. |
| Funcionamiento | El gateway acepta (202) tras publicar con confirm y se libera; el procesamiento ocurre de forma asíncrona. Colas separadas por tipo. |
| Ventajas | Suaviza ráfagas; aísla alarmas de telemetría. |
| Limitaciones | Puede crecer el backlog; hay latencia entre aceptar y persistir. |
| Trade-offs | Escalabilidad vs complejidad (más colas, serialización, gestión de backlog). |
| Alternativas | Procesamiento síncrono (monolito); una única cola con prioridades. |
| Prueba verificable | Ráfaga de 1000 dg/s por 60 s: medir profundidad de cola, tiempo hasta persistir y distinguir "aceptado" de "procesado". |

### P03 — Reliable Messaging

| Campo | Contenido |
|---|---|
| Problema | Una caída de red o de un consumidor no puede perder alarmas ni lecturas ya aceptadas. |
| Drivers | D1, D3. |
| QAW | QAW-02, QAW-03. |
| Fuerzas | Durabilidad y reintento vs latencia e I/O extra. |
| Participantes canónicos | Sender, almacén de pendientes, broker, receptor; confirms, ACK, reintentos, dead-letter. |
| Mapeo a componentes | `TelemetrySender` + `pending.journal`; `AMIExchange` y colas durables; workers con ACK manual; `DeadLetterQueue`. |
| Ubicación | Edge (sender y journal), `MessageBrokerNode`, `OperationWorkerNode`. |
| Funcionamiento | Journal antes de enviar; publisher confirm antes del 202; ACK del consumidor tras persistir; reentrega si no hay ACK; DLQ tras agotar reintentos. Semántica **al menos una vez**, nunca "exactamente una vez". |
| Ventajas | Recuperación tras fallos sin perder mensajes aceptados. |
| Limitaciones | Genera duplicados (se compensan con P04); un solo broker sigue siendo punto único de falla; el journal local depende del disco del simulador. |
| Trade-offs | Fiabilidad vs latencia y escrituras adicionales (D1 vs D3). |
| Alternativas | Mensajería sin confirmaciones; reintentos solo en memoria. |
| Prueba verificable | Cortar el consumidor o la red 10 s con 100 alarmas únicas: comprobar 100 persistidas en 30 s tras la recuperación, 0 faltantes, 0 duplicados; registrar reintentos y rechazos aparte. |

### P04 — Idempotent Receiver

| Campo | Contenido |
|---|---|
| Problema | Reintentos y reentregas pueden aplicar dos veces la misma lectura o alarma. |
| Drivers | D1, D4. |
| QAW | QAW-02, QAW-06. |
| Fuerzas | Evitar efectos duplicados vs coste de la verificación de unicidad en cada mensaje. |
| Participantes canónicos | Message ID, receptor idempotente (guard), repositorio de mensajes procesados, transacción de negocio. |
| Mapeo a componentes | `MessageRouter` asigna `messageId` por efecto; `IdempotencyGuard` + `processed_messages` (clave única) dentro de `OperationalPersistenceService`. |
| Ubicación | `OperationalDataNode › PersistenceRuntime` y esquema `processed_messages`. |
| Funcionamiento | En una transacción: insertar `messageId` en `processed_messages` y aplicar el efecto; si la clave ya existe, se omite el efecto y se responde éxito para que el worker haga ACK. |
| Ventajas | Convierte "al menos una vez" en efectos únicos; protege los conteos de QAW-02. |
| Limitaciones | La tabla crece (requiere política de limpieza); añade una escritura por mensaje. |
| Trade-offs | Consistencia vs rendimiento de escritura. |
| Alternativas | Dedupe en el broker; claves naturales (`meter_id+timestamp`) sin tabla de procesados. |
| Prueba verificable | Reenviar los mismos lotes y forzar reentregas: contar filas y comparar con el número de mensajes únicos (0 duplicados). |

### P05 — Observer

| Campo | Contenido |
|---|---|
| Problema | Los operadores deben ver cambios de estado de transformadores y circuitos sin sondear, y solo los de su zona. |
| Drivers | D3, D6. |
| QAW | QAW-03, QAW-05. |
| Fuerzas | Latencia baja y autorización por zona vs gestión de suscripciones y reconexión. |
| Participantes canónicos | Subject, Observer, suscripciones. |
| Mapeo a componentes | Subject = `GridStatePublisher`; gestión = `SubscriptionManager`; entrega = `NotificationDispatcher`; Observer = `CODMonitoringObserver` (por zona); el fan-out a navegadores pasa por `CODController`. |
| Ubicación | `NotificationNode` y `CODNode`. |
| Funcionamiento | El publisher lee `state_outbox`, el administrador elige suscriptores por zona y el dispatcher emite SSE con id de evento; al reconectar, el observador usa `Last-Event-ID` y recupera el estado por `IGridQuery`. |
| Ventajas | Empuje en tiempo real; desacopla quien cambia el estado de quien lo muestra. |
| Limitaciones | Manejo de reconexión; conexiones SSE abiertas; dos saltos SSE hasta el navegador. |
| Trade-offs | Latencia vs complejidad de suscripciones. |
| Alternativas | Polling REST (más latencia y carga); WebSockets (más complejos); navegadores suscritos directo al `NotificationNode` (DP-05). |
| Prueba verificable | 100 cambios de estado con 30 operadores y 500 dg/s de fondo: p95 extremo a extremo ≤ 2 s, ≥ 99 % de notificaciones, 0 entregas a zonas no autorizadas; reconexión sin pérdida de estado. |

### P06 — MVC

| Campo | Contenido |
|---|---|
| Problema | La interfaz del COD mezcla estado, presentación y control, lo que complica cambios locales. |
| Drivers | D3, D6. |
| QAW | QAW-03, QAW-05. |
| Fuerzas | Separación de responsabilidades vs más estructura. |
| Participantes canónicos | Model, View, Controller. |
| Mapeo a componentes | Model = `CODModel` (estado, alarmas, asignaciones); View = `CODView` (dashboard, alarmas, balances); Controller = `CODController` (monitoreo, alarmas, analítica); `UserManagement` apoya R3/R8/R10. |
| Ubicación | `CODNode › JVM 17 / Apache Tomcat` (`cod-web.war`); cliente `DashboardClient` en `OperatorWorkstation [1..30]`. |
| Funcionamiento | El Observer actualiza el Model; el Controller atiende comandos del operador y modifica el Model; la View renderiza desde el Model. |
| Ventajas | Cambios de vista o de reglas sin tocar el modelo. |
| Limitaciones | Más clases y contratos internos. |
| Trade-offs | Modificabilidad vs simplicidad. |
| Alternativas | Servidor COD monolítico sin separación; SPA con lógica en el navegador. |
| Prueba verificable | Cambiar el diseño de una vista o agregar una alarma en pantalla tocando solo View/Controller; pruebas de regresión de dashboard. |

### P07 — Proxy

| Campo | Contenido |
|---|---|
| Problema | Clientes externos no deben llegar a las bases de datos ni a servicios internos, y necesitan un contrato estable con control de acceso. |
| Drivers | D5, D6. |
| QAW | QAW-04, QAW-05. |
| Fuerzas | Seguridad y estabilidad de contrato vs un salto adicional y validaciones. |
| Participantes canónicos | Subject, Proxy, RealSubject. |
| Mapeo a componentes | Subject = `IExternalQuery`; Proxy = `ExternalQueryProxy`; RealSubject = `ExternalQueryService`, que consulta datos operativos (`IGridQuery`) e históricos (`IBalanceQuery`). |
| Ubicación | `ExternalApiNode` (`external-api.jar`). |
| Funcionamiento | El proxy autentica, autoriza y limita; delega al servicio real, que consulta `IGridQuery` sin acceso directo a la BD y devuelve JSON estable. |
| Ventajas | Aísla datos internos; permite evolucionar el backend sin romper el contrato. |
| Limitaciones | Latencia adicional; el mecanismo de autenticación está sin definir (DP-13). |
| Trade-offs | Interoperabilidad vs rendimiento y seguridad. |
| Alternativas | Exponer directamente el servicio de persistencia; API gateway comercial. |
| Prueba verificable | 50 consultas válidas conformes al contrato con p95 ≤ 2 s; 10 consultas sin permiso rechazadas sin exponer datos. |

### P08 — Strategy (nuevo; reemplaza Pipes and Filters)

| Campo | Contenido |
|---|---|
| Problema | Cada código de evento (caída de tensión, sobrecarga, Last Gasp, tamper, reporte de campo) requiere una regla distinta y aparecen reglas nuevas. |
| Drivers | D6. |
| QAW | QAW-05. |
| Fuerzas | Reglas intercambiables y cambio localizado vs registro y configuración adicionales. |
| Participantes canónicos | Context, Strategy (interfaz), ConcreteStrategy. |
| Mapeo a componentes | Context = `EventProcessor`; Strategy = `EventProcessingStrategy`; ConcreteStrategy = `VoltageDrop`, `Overload`, `LastGasp`, `Tamper`, `FieldReport` (dentro de `event-worker.jar`); selección por `StrategyRegistry`. Las estrategias **no** se despliegan por separado. |
| Ubicación | `OperationWorkerNode › EventWorkerRuntime`. |
| Funcionamiento | El worker entrega el evento al Context; este pide al registro la estrategia por `event_code` y la ejecuta; la estrategia actualiza estado y alarma vía `IOperationalPersistence`. |
| Ventajas | Nueva regla = nueva clase + entrada de registro sin tocar ingesta, broker ni dashboard. |
| Limitaciones | Más clases; configuración del registro; no es un pipeline formal. |
| Trade-offs | Modificabilidad vs simplicidad. |
| Alternativas | Pipes and Filters (reemplazado: no modela selección de comportamiento); `switch` sobre `event_code` (rígido). |
| Prueba verificable | Agregar un nuevo `event_code` y su regla: ≤ 2 módulos productivos, ≤ 2 horas, regresión seleccionada al 100 % (QAW-05). |

### P09 — Coordinator-Worker

| Campo | Contenido |
|---|---|
| Problema | El balance anual por transformador y circuito es largo si se calcula secuencialmente. |
| Drivers | D4, D2. |
| QAW | QAW-06. |
| Fuerzas | Reducir tiempo con paralelismo vs coordinación, consolidación correcta y desfase respecto a la operación. |
| Participantes canónicos | Coordinator, Task queue, Worker, Aggregator. |
| Mapeo a componentes | `EnergyAnalysisCoordinator`, `AnalyticsTaskQueue`, `EnergyAnalysisWorker [1..*]`, `AnalyticsResultQueue` (opcional), `ResultAggregator`, `MonthlyBalanceRepository`, `EnergyReportService`. |
| Ubicación | Corredor analítico: `AnalyticsCoordinatorNode`, `MessageBrokerNode` (colas), `AnalyticsWorkerNode`, `HistoricalDataNode`. |
| Funcionamiento | El coordinador divide en tareas independientes (propuesta: por grupo de transformadores, ver DP-06) y las publica; los workers leen su partición del histórico, calculan energía y pérdidas y publican parciales; el agregador consolida (circuito = suma de energías antes de dividir), ignora resultados repetidos de una misma tarea (`taskId`) y guarda `monthly_balance`. |
| Ventajas | Paralelismo medible; separación de la operación; resultado reproducible contra el control secuencial. |
| Limitaciones | Coordinación y agregación; riesgo de errores en bordes de mes por contadores acumulados; la analítica depende del broker. |
| Trade-offs | Analítica vs operación (recursos y desfase). |
| Alternativas | Un único proceso secuencial (es el monolito); MapReduce/Spark (fuera de alcance). |
| Prueba verificable | Comparar con el control secuencial dentro de 0,01 kWh y 0,01 p.p.; 3 corridas por versión con mismo dataset y hardware; registrar tiempo, CPU y memoria (meta ≥ 20 % de reducción de la mediana; no es un resultado). |

### P10 — Competing Consumers (nuevo)

| Campo | Contenido |
|---|---|
| Problema | Un solo consumidor no alcanza el throughput necesario sobre `TelemetryQueue`. |
| Drivers | D2, D1. |
| QAW | QAW-01, QAW-02. |
| Fuerzas | Reparto de carga vs orden, concurrencia y estado compartido. |
| Participantes canónicos | Cola compartida, consumidores equivalentes, broker que entrega cada mensaje a uno solo. |
| Mapeo a componentes | `TelemetryQueue` ← `TelemetryWorker [1..*]`; en el corredor analítico `AnalyticsTaskQueue` ← `EnergyAnalysisWorker [1..*]`. |
| Ubicación | `OperationWorkerNode › TelemetryWorkerRuntime [1..*]`; `AnalyticsWorkerNode [1..*]`. |
| Funcionamiento | N workers idénticos consumen la misma cola con ACK manual; el broker reparte las entregas; si uno cae, los mensajes sin ACK se reentregan a otro. |
| Ventajas | Escala horizontal sin cambiar el productor; tolera la caída de un consumidor (no del broker). |
| Limitaciones | No hay orden global; las reentregas generan duplicados (P04); el control de versión por entidad es obligatorio. |
| Trade-offs | Escalabilidad vs consistencia/orden y concurrencia. |
| Alternativas | Una cola por partición (orden por medidor, más colas); más hilos en un solo worker. |
| Prueba verificable | 1 vs 2 consumidores con el mismo presupuesto total de recursos (4 opcional): throughput, p95 y mejora (meta ≥ 20 %, sin asumirla); matar un consumidor y verificar reentrega sin duplicados. |


## 4. Mensajería, consistencia y almacenamiento

### 4.1 Flujo fiable (al menos una vez + idempotencia)

1. El simulador escribe el lote en `pending.journal` antes de enviarlo (P03).
2. `TelemetrySender` → `TelemetryGateway` (HTTP). El gateway valida, asigna `messageId` **por efecto** (`<id>:reading`, `<id>:event`) y publica en el exchange con **publisher confirm** y mensajes persistentes en colas durables.
3. Solo con el confirm del broker responde **HTTP 202**; entonces el sender marca el lote como confirmado. Si no hay confirm, no hay 202 y el sender reintenta con el mismo `messageId`.
4. Una lectura con alarma genera **dos** mensajes (lectura → `TelemetryQueue`, evento → `CriticalEventQueue`) publicados en la misma ronda de confirms; si falta uno, el lote no se confirma y se reenvía completo. Los `messageId` por efecto evitan duplicar la rama que sí llegó.
5. El worker consume con ACK manual. Llama a `OperationalPersistenceService`; `IdempotencyGuard` inserta el `messageId` en `processed_messages` (clave única) **en la misma transacción** que el efecto. El worker hace ACK **después** del commit.
6. Fallos: sin ACK el broker reentrega (puede haber duplicados → el guard los absorbe); tras N reintentos el mensaje va a `DeadLetterQueue`. Los mensajes quedan en la cola durante una caída del consumidor.
7. Estados fuera de orden: `alerts · grid_state` guarda versión/tiempo de evento por entidad y rechaza actualizaciones con versión menor (idempotente y monótono).
8. Nota: "entregado" ≠ "procesado": la métrica de QAW-01 debe medir persistencia completada, no aceptación en cola.

### 4.2 Almacenamiento

| Almacén | Prototipo | Objetivo (pendiente) |
|---|---|---|
| Operativo (`PostgreSQL 16`, esquemas `telemetry`, `alerts · grid_state`, `grid_topology`, `processed_messages`, `state_outbox`) | Una instancia, **particionado declarativo por tiempo** (RANGE mensual en `telemetry`). Es almacenamiento **particionado, no distribuido físicamente**. | Réplica de lectura/standby o shards en nodos distintos; requiere decisión sobre mecanismo y recursos. |
| Histórico (`historical_readings` RANGE mensual, `topology_catalog`, `monthly_balance`) | Una instancia separada del operativo. | Igual que arriba. |
| Organización (`organization`) | Esquema en PostgreSQL del COD. | Sin cambio. |
| Broker | Un solo RabbitMQ: **no tolera la pérdida del nodo**. | Clúster/colas replicadas (DP-09). |

### 4.3 Prototipo (Docker Compose) vs diagrama objetivo

| Contenedor | Nodo(s) lógico(s) |
|---|---|
| `ami-simulator` (1 proceso, 3 roles lógicos) | SmartMeterSimNode, MacroMeterSimNode, FieldTerminalSimNode |
| `gateway` | IngestionNode |
| `rabbitmq` | MessageBrokerNode |
| `telemetry-worker` (×1, ×2 para QAW-01; ×4 opcional) | OperationWorkerNode › TelemetryWorkerRuntime |
| `event-worker` | OperationWorkerNode › EventWorkerRuntime |
| `persistence` + `postgres-operational` | OperationalDataNode |
| `notification` | NotificationNode |
| `cod` + `postgres-org` | CODNode (+ navegador del operador) |
| `external-api` | ExternalApiNode |
| `analytics-coordinator`, `analytics-worker` (×N), `postgres-historical` | AnalyticsCoordinatorNode, AnalyticsWorkerNode, HistoricalDataNode |
| Máquina 205m05 | DatasetHost205m05 (el dataset no se copia a equipos personales) |

Las réplicas son contenedores, no máquinas físicas. Para QAW-01 el presupuesto total de recursos debe ser el mismo con 1 y con 2 consumidores (DP-11).

## 5. Trazabilidad requisito → driver → QAW → patrón → componente → prueba

| Requisito | Driver | QAW | Patrón | Componentes | Prueba verificable |
|---|---|---|---|---|---|
| R6, R12 (ingesta, extracción de campos) | D2 | QAW-01 | P01, P02, P10 | TelemetryGateway, DatagramValidator, AMIExchange, TelemetryQueue, TelemetryWorker [1..*] | 60.000 datagramas únicos en 60 s; contar persistidos a los 90 s; 1 vs 2 consumidores con el mismo presupuesto |
| R1, R6, R11 (fiabilidad) | D1 | QAW-02 | P03, P04 | TelemetrySender, pending.journal, CriticalEventQueue, IdempotencyGuard, processed_messages | 100 alarmas únicas con fallo de 10 s; 0 faltantes y 0 duplicados |
| R4, R8, R9 (estado en tiempo real, por zona) | D3 | QAW-03 | P05, P06 | state_outbox, GridStatePublisher, SubscriptionManager, NotificationDispatcher, CODMonitoringObserver, CODModel/View/Controller | p95 ≤ 2 s con 30 operadores y 500 dg/s; 0 entregas fuera de zona |
| R14, R3, R10 (API y acceso) | D5 | QAW-04 | P07 | ExternalQueryProxy, ExternalQueryService, UserManagement | 50 consultas válidas conformes; 10 sin permiso rechazadas |
| R11, R13, R14 (cambio) | D6 | QAW-05 | P08, P01 | EventProcessor, StrategyRegistry, estrategias | Alta de un nuevo `event_code` en ≤ 2 módulos; regresión verde |
| R7, R11 (balance mensual y pérdidas) | D4 | QAW-06 | P09, P10, P04 | HistoricalDataLoader, EnergyAnalysisCoordinator, EnergyAnalysisWorker [1..*], ResultAggregator, MonthlyBalanceRepository, EnergyReportService | Coincidencia con control secuencial dentro de 0,01 kWh y 0,01 p.p.; tiempo y CPU/memoria en 3 corridas |
| R2 (terminal de campo) | D1 | QAW-02 | P03 | FieldTerminalSimulator (simulada; no se construye hardware) | Reportes de campo persistidos tras reintento |
| R5 (UML 2.5) | — | — | — | Todo el diagrama | Revisión de estereotipos y relaciones contra la guía |
| R13 (escala horizontal) | D2 | QAW-01 | P10 | TelemetryWorker [1..*], EnergyAnalysisWorker [1..*] | Comparar 1/2 consumidores (4 opcional) |

## 6. Flynn

| Nodo | Clasificación declarada | Justificación |
|---|---|---|
| Simuladores (SmartMeter/MacroMeter/FieldTerminal) | **SISD por dispositivo lógico** | Cada dispositivo simulado ejecuta una sola secuencia de instrucciones sobre su dato. El proceso que los simula es concurrente: no se etiqueta el proceso como SISD. |
| OperationWorkerNode | **MIMD** | Réplicas y roles distintos ejecutan instrucciones distintas sobre mensajes distintos. |
| AnalyticsWorkerNode | **MIMD** | Cada réplica procesa su grupo de transformadores de forma independiente. |
| Ingesta, broker, datos, COD | No clasificado | No aporta valor y evita afirmaciones sin sustento. |
| **SIMD** | **No aplicado** | No hay vectorización explícita ni uso de GPU/SIMD en el diseño; etiquetarlo sería falso. Si el equipo vectoriza el cálculo energético, documentarlo con evidencia y reabrir esta decisión. |

## 7. Cambios futuros al DOCX (no ejecutados)

0. Divergencias detectadas entre este diseño y el DOCX v4 (§3.1–3.4), a resolver al actualizarlo:
   - Reliable Messaging: el DOCX nombra como emisor "simulador/servicio de ingesta con almacenamiento de pendientes"; aquí los pendientes viven solo en el simulador (`pending.journal`) y la ingesta **rechaza** (no responde 202) si no hay confirm del broker, lo que cumple la alternativa "rechazar de forma explícita" de la ficha de Broker.
   - Idempotent Receiver: el DOCX pone el receptor en el procesador de telemetría; aquí el guard está en el servicio de persistencia para que dedupe y efecto compartan transacción.
   - Asynchronous Queuing: el DOCX separa lecturas y eventos críticos; aquí además hay `FieldReportQueue` y colas analíticas.
   - Proxy: el DOCX describe un servicio de consultas "operativas e históricas"; el diseño conecta `ExternalQueryService` con `IGridQuery` (operativo) e `IBalanceQuery` (balances históricos). El acceso a lecturas históricas crudas no está modelado.
   - Trazabilidad §3.4: QAW-01 y QAW-05 citan Pipes and Filters (pasan a Competing Consumers y Strategy); QAW-06 cita Coordinator-Worker e Idempotent Receiver (consistente: P09 + P04 + P10).
   - Procesamiento paralelo: el DOCX §3.1 propone dividir por grupos de transformadores y §3.2 particionar el histórico por período; el diseño usa ambos (tareas por grupo, partición mensual) y deja DP-06 abierto.
   - Observer: coincide en que se notifica al COD y este distribuye a los operadores de la zona (DA-09).
1. §3 (patrones): sustituir Pipes and Filters por Strategy (P08) y añadir Competing Consumers (P10); actualizar fichas y mapeo de componentes.
2. §1.3: reemplazar "ajustes propuestos al Deployment" por los aplicados (artefactos, protocolos, multiplicidad, Flynn, almacenamiento).
3. §4.2/4.3: insertar el diagrama global y las vistas por zona; explicar P01–P10 sobre el diagrama y Flynn (SISD/MIMD; SIMD no aplicado).
4. Matriz de trazabilidad de §3: reflejar P08 y P10 en D2/D6 y QAW-01/05/06.
5. Mensajería: documentar "al menos una vez + idempotencia" y confirms antes del 202.
6. Contrastar las metas QAW con medidas reales solo cuando existan; no cambiar metas por este encargo.
7. Anexo IAG: registrar este encargo (generación de los archivos).

## 8. Supuestos y decisiones pendientes

| ID | Pendiente | Responsable sugerido | Supuesto actual |
|---|---|---|---|
| DP-01 | Aprobar los 10 patrones, en particular P08 y P10 | Equipo | Se aprueban tal como se proponen. |
| DP-02 | Tecnologías y versiones (Java 17, RabbitMQ, PostgreSQL 16, servlet/Tomcat, framework REST) | Equipo, con el código real | Las etiquetas son propuestas; no hay Slice/ZeroC ni código verificado. |
| DP-03 | ¿`OperationalPersistenceService` o repositorios en el worker? | Equipo | Servicio (por la transacción única); puede medirse con QAW-01. |
| DP-04 | Esquema de `messageId` por efecto/consumidor | Persona 3 + Persona 1 | `<id>:<efecto>`. |
| DP-05 | Observer en servidor COD vs navegadores directos a `NotificationNode` | Persona 1 | Servidor COD. |
| DP-06 | Partición de tareas R7: por grupo de transformadores (todos los meses) vs por mes | Persona 2 | Por grupo de transformadores, porque `cumulative_kwh` exige diferencias entre meses; pendiente de inspeccionar el dataset. |
| DP-07 | Umbral de criticidad | Equipo/profesor | No hay umbral; se entrega ranking y umbral configurable. |
| DP-08 | Acceso de simuladores y loader a `dataset_anual_completo` en 205m05 | Persona 2/3 | Procesamiento en 205m05; no se copia el dataset. Estructura sin inspeccionar. |
| DP-09 | Redundancia objetivo del broker (rótulo `[3]` = propuesta de clúster/quórum de 3 nodos) y de las BD (primario+réplica) | Equipo | Prototipo sin redundancia; el PDF pide "clústeres de ingesta/colas", así que el objetivo declara un clúster, no el prototipo. |
| DP-10 | `AnalyticsResultQueue` opcional vs llamada directa al agregador | Persona 2 | Cola presente como opcional. |
| DP-11 | Presupuesto de recursos igual para 1 y 2 consumidores | Persona 3 | Límites de CPU/memoria por contenedor. |
| DP-12 | ¿El diagrama global debe mostrar caminos de comunicación nodo→nodo en lugar de (o además de) conectores por interfaz? | Persona 1/profesor | Se entrega una **vista complementaria de nodos** (16 nodos, 21 caminos, `SmartGrid_Deployment_Nodos.*` y segunda página del `.drawio`); el global muestra los conectores por interfaz. |
| DP-13 | Autenticación/autorización y TLS (REST, SSE, API) | Persona 1 | No se afirma TLS ni mecanismo; HTTP en prototipo. |
| DP-14 | Contrato de reportes de campo (R1) frente al contrato R12 | Persona 3 | `IFieldReportIngest` separado de `ITelemetryIngest`. |
| DP-15 | Balanceador y réplicas del gateway | Persona 3 | 1 instancia en prototipo. |
| DP-16 | Nombre de artefactos y paquetes (JAR/WAR) | Equipo | Nombres propuestos. |
| DP-17 | `PROMPT.md` y archivos `.puml/.drawio` preliminares no disponibles | Usuario | No se usaron. |

## 9. Verificación realizada y limitaciones

Ejecutado en esta sesión:

- `fuentes/validar.py` sobre el trazado: segmentos ortogonales (0 oblicuos), 0 líneas sobre componentes/artefactos/notas/leyenda, 0 solapes colineales, 0 etiquetas sobre cajas o entre sí. **Quedan 16 cruces de líneas** (entre los pares K05×K06, K21×K49, K22×K26, K40×K42, K42×K43, K42×K44, K42×K58, K43×K44, K43×K58, K49×K52, K50×K51, K50×K52, K58×K46), concentrados en los canales de las colas y de la analítica; no se eliminaron del todo.
- `fuentes/verificar_exportes.py`: el `.drawio` es XML bien formado, cada elemento y cada conexión del modelo existe con el origen y destino correctos, no hay referencias rotas; el `.puml` contiene todos los elementos y conexiones y las llaves están balanceadas.
- `0 segmentos dentro de nodos o entornos ajenos` (se contó contra todos los contenedores que no son ancestros de origen ni destino).
- Vista de nodos: 16 nodos y 21 caminos derivados del modelo; el `.drawio` tiene 2 páginas (global y nodos) y el `.puml` 2 bloques `@startuml`; ambas vistas verificadas contra el modelo.
- Vista previa PNG/SVG dibujada con el mismo modelo y trazado, inspeccionada visualmente (global por recortes; la vista de nodos tiene etiquetas que cruzan los bordes de zona y puertos algo juntos en `OperationWorkerNode`/`CODNode`).

**No** ejecutado / limitaciones:

- **El `.puml` no se renderizó**: no había `plantuml.jar` ni Graphviz y la descarga del jar fue denegada por el entorno. Su sintaxis **no está validada**: solo se comprobó por inspección que contiene todos los elementos y conexiones y que las llaves cuadran. PlantUML dispone el diseño automáticamente; su figura no será idéntica al PNG. Para renderizarlo: `curl -L -o plantuml.jar https://github.com/plantuml/plantuml/releases/latest/download/plantuml.jar` y `java -jar plantuml.jar -tpng salidas/SmartGrid_Deployment.puml` (usar `!pragma layout smetana` si no hay Graphviz).
- **El `.drawio` no se abrió en draw.io**. Los marcadores de interfaz usan los estilos `halfCircle` (socket) y `oval` (bola); si la versión instalada no reconoce `halfCircle`, se verá una línea sin socket.
- **No se abrió Visual Paradigm.** Sí se generó un `.vpp` nuevo desde el proyecto vacío del skill (`salidas/vpp/`); pasó la verificación de integridad SQLite, referencias y elementos raíz del script del skill, pero **no se comprobó que Visual Paradigm lo abra ni cómo lo dibuja** (ver §10).
- La vista previa PNG/SVG **no es** una exportación de PlantUML ni de draw.io: es un dibujo del mismo modelo.
- No se midió ningún QAW. Las pruebas listadas son planes, no resultados.
- El dataset no se inspeccionó; las decisiones de partición y de acceso a 205m05 dependen de ello.

Reproducción: `python fuentes/generar.py` (usa el trazado guardado en `fuentes/rutas.json`; `--reroute` lo recalcula en ~1 min) y luego `python fuentes/verificar_exportes.py`. Las tablas se regeneran con `python fuentes/docs_gen.py`. Requiere Python 3 con `numpy` y `Pillow`.

## 10. El `.vpp` generado (`salidas/vpp/`)

Archivos: `SmartGrid_Deployment_generado.vpp` y `SmartGrid_Deployment_generado_sin_manifest.vpp` (igual, sin las 14 relaciones «manifest»; úsalo si el primero no abre). Se generan con `fuentes/vpp_propio.py`, que parte de `assets/blank.vpp` del skill `vpp-diagrams` (proyecto vacío creado por Visual Paradigm).

Estructura nativa: `Node «device»` que contiene `Node «executionEnvironment»` que contiene `Component`/`Artifact`; cada interfaz es una `Class` con estereotipo `Interface` dibujada con el shape `StructuredInterface` (bola), unida al proveedor por `Realization` y a cada consumidor por `Association`; las dependencias de lectura son `Usage` con estereotipo `use`; las notas son `NOTE`. Los conectores usan los mismos trazados ortogonales del `.drawio` (puntos relativos al origen absoluto de la forma de origen; el último, al de la forma destino).

Qué contiene: 16 nodos, 19 entornos, 43 componentes, 28 artefactos, 33 interfaces, 55 asociaciones, 6 `Usage`, 14 manifestaciones y 3 notas (leyenda, notas de diseño y estrategias).

Lo que **no** se comprobó y puede fallar al abrirlo:

- Que Visual Paradigm abra el archivo (no estaba instalado aquí).
- Las manifestaciones se modelaron como `Dependency` con estereotipo `manifest` (el proyecto vacío trae ese estereotipo). Si falla, usa la variante `_sin_manifest`.
- Los nodos de VP tienen un borde 3D; los hijos se colocaron con las mismas coordenadas del `.drawio`, por lo que puede haber desajustes de unos píxeles.
- Las multiplicidades y el patrón van **en el texto** de la asociación (`[1..*→1]`), no como multiplicidad nativa de extremo de asociación.
- Los nombres se escribieron en ASCII (sin tildes ni «») por precaución.
- Quedan `Interface` como `Class` con estereotipo no como `Interface` UML nativa.
- No incluye los rectángulos de zona, el diagrama de nodos ni el diagrama CRC vacío que trae la plantilla.
- Regenerar el archivo reemplaza el contenido: edita el `.vpp` en Visual Paradigm solo después de decidir que no se volverá a generar.
